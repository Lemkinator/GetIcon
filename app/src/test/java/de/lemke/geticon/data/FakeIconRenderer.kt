/*
 * Copyright 2022-2026 Leonard Lemke
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *     https://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */

package de.lemke.geticon.data

import android.content.pm.ApplicationInfo
import android.graphics.Bitmap
import de.lemke.geticon.domain.model.IconLook
import de.lemke.geticon.domain.model.IconShape
import de.lemke.geticon.domain.model.IconSource
import de.lemke.geticon.domain.model.IconStyle
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow

/**
 * Labels every app [label] and loads [icon] for it, or runs [onLoad], waits for [gate] and then throws [failure] once set;
 * records each call.
 */
internal class FakeIconRenderer(
    val icon: FakeAppIcon,
) : IconRenderer {
    override var shapes: List<IconShape> = IconShape.entries
    var label: String = "Example App"
    var failure: Throwable? = null
    var gate: CompletableDeferred<Unit>? = null
    var onLoad: () -> Unit = {}
    val labeled = mutableListOf<ApplicationInfo>()
    val loaded = mutableListOf<ApplicationInfo>()
    val loadedActivities = mutableListOf<String>()
    val loadedWithOthers = mutableListOf<Boolean>()

    override fun label(applicationInfo: ApplicationInfo): String {
        labeled += applicationInfo
        return label
    }

    override suspend fun load(
        applicationInfo: ApplicationInfo,
        activityName: String,
        withOthers: Boolean,
    ): AppIcon {
        loaded += applicationInfo
        loadedActivities += activityName
        loadedWithOthers += withOthers
        onLoad()
        gate?.await()
        failure?.let { throw it }
        return icon
    }
}

/**
 * Draws every preview as [preview] and every render as [bitmap]; waits for [gate] and throws [failure] once set, for [failingSource]
 * only if that is set too; records each source and style. [looks] counts for each shape without an entry in [looksOfShapes].
 */
internal class FakeAppIcon(
    val bitmap: Bitmap,
    val preview: Bitmap = bitmap,
) : AppIcon {
    override var isPlaceholder: Boolean = false
    override var sources: List<IconSource> = listOf(IconSource.Original)
    var looks: List<IconLook> = listOf(IconLook.AUTOMATIC)
    val looksOfShapes = mutableMapOf<IconShape, List<IconLook>>()
    var sharpUpTo: Int? = null
    var failure: Throwable? = null
    var failingSource: IconSource? = null
    var gate: CompletableDeferred<Unit>? = null
    val previews = mutableListOf<IconStyle>()
    val renders = mutableListOf<IconStyle>()
    val previewSources = mutableListOf<IconSource>()
    val renderSources = mutableListOf<IconSource>()

    /** Drawn for the [sources], or for these instead, but not for [missingPicture]; each but the first waits for [picturesGate]. */
    var differentSources: List<IconSource>? = null
    var picturesGate: CompletableDeferred<Unit>? = null
    var picturesFailure: Throwable? = null
    var missingPicture: IconSource? = null
    val pictureSizes = mutableListOf<Int>()

    override suspend fun hasSeveral(): Boolean = (differentSources ?: sources).size > 1

    override fun pictures(size: Int): Flow<Pair<IconSource, Bitmap>> =
        flow {
            pictureSizes += size
            picturesFailure?.let { throw it }
            (differentSources ?: sources).forEachIndexed { index, source ->
                if (index > 0) picturesGate?.await()
                if (source != missingPicture) emit(source to bitmap)
            }
        }

    override suspend fun looks(
        source: IconSource,
        style: IconStyle,
    ): List<IconLook> = looksOfShapes[style.shape] ?: looks

    override suspend fun sharpUpTo(
        source: IconSource,
        style: IconStyle,
    ): Int? = sharpUpTo

    override suspend fun preview(
        source: IconSource,
        style: IconStyle,
    ): Bitmap {
        previewSources += source
        previews += style
        return drawn(preview, source)
    }

    override suspend fun render(
        source: IconSource,
        style: IconStyle,
    ): Bitmap {
        renderSources += source
        renders += style
        return drawn(bitmap, source)
    }

    private suspend fun drawn(
        result: Bitmap,
        source: IconSource,
    ): Bitmap {
        gate?.await()
        failure?.takeIf { failingSource in setOf(null, source) }?.let { throw it }
        return result
    }
}
