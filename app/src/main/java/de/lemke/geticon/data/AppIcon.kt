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

import android.graphics.Bitmap
import de.lemke.geticon.domain.model.IconLook
import de.lemke.geticon.domain.model.IconShape
import de.lemke.geticon.domain.model.IconSource
import de.lemke.geticon.domain.model.IconStyle
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/** One loaded app icon. */
interface AppIcon {
    /** Whether this is the generic file picture of an app whose icon did not load. It takes no shape and no colors. */
    val isPlaceholder: Boolean

    /** The sources whose pictures differ, the original first. */
    val sources: List<IconSource>

    /** The looks whose colored pictures differ in the shape of [style], the automatic one first. */
    fun looks(
        source: IconSource,
        style: IconStyle,
    ): List<IconLook>

    /** The largest size at which the icon stays sharp in [style], or null when it is sharp at every size. */
    fun sharpUpTo(
        source: IconSource,
        style: IconStyle,
    ): Int?

    /** Draws the icon in [style] for the screen, on a checkerboard where it is transparent; the size of [style] plays no part. */
    suspend fun preview(
        source: IconSource,
        style: IconStyle,
    ): Bitmap

    /** Draws the icon in [style] at its size. */
    suspend fun render(
        source: IconSource,
        style: IconStyle,
    ): Bitmap
}

/** Draws [artworks] on [dispatcher], one bitmap at a time, because drawables are not thread-safe. */
internal class DefaultAppIcon(
    private val artworks: Map<IconSource, IconArtwork>,
    private val previewSize: Int,
    override val isPlaceholder: Boolean,
    private val dispatcher: CoroutineDispatcher,
) : AppIcon {
    private val mutex = Mutex()

    override val sources: List<IconSource> = artworks.keys.toList()

    override fun looks(
        source: IconSource,
        style: IconStyle,
    ): List<IconLook> = artworks.getValue(source).looks(style.supported())

    override fun sharpUpTo(
        source: IconSource,
        style: IconStyle,
    ): Int? = artworks.getValue(source).sharpUpTo(style.supported())

    override suspend fun preview(
        source: IconSource,
        style: IconStyle,
    ): Bitmap = draw(source, style.copy(size = previewSize), showsTransparency = true)

    override suspend fun render(
        source: IconSource,
        style: IconStyle,
    ): Bitmap = draw(source, style, showsTransparency = false)

    private suspend fun draw(
        source: IconSource,
        style: IconStyle,
        showsTransparency: Boolean,
    ): Bitmap =
        withContext(dispatcher) {
            mutex.withLock { artworks.getValue(source).toBitmap(style.supported(), showsTransparency) }
        }

    private fun IconStyle.supported() = if (isPlaceholder) copy(shape = IconShape.SQUARE, colorEnabled = false) else this
}
