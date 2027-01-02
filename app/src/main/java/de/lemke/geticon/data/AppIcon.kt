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
import de.lemke.commonutils.coroutines.runCatchingContained
import de.lemke.geticon.domain.model.IconLook
import de.lemke.geticon.domain.model.IconShape
import de.lemke.geticon.domain.model.IconSource
import de.lemke.geticon.domain.model.IconStyle
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/** One loaded app icon. */
interface AppIcon {
    /** Whether this is the generic file picture of an app whose icon did not load. It takes no shape and no colors. */
    val isPlaceholder: Boolean

    /** The icons that the app can have, the default one first. Another one can fail to load or look like one before it. */
    val sources: List<IconSource>

    /** Whether at least two of the [sources] look different. */
    suspend fun hasSeveral(): Boolean

    /**
     * Draws each of the [sources] that looks different from the ones before it in the shape of the phone, [size] pixels wide, and
     * emits it at once. It leaves out an icon that fails, but not the default one.
     */
    fun pictures(size: Int): Flow<Pair<IconSource, Bitmap>>

    /** The looks whose colored pictures differ in the shape of [style], the automatic one first. */
    suspend fun looks(
        source: IconSource,
        style: IconStyle,
    ): List<IconLook>

    /** The largest size at which the icon stays sharp in [style], or null when it is sharp at every size. */
    suspend fun sharpUpTo(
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

/**
 * Draws the [default] icon and the [others] on [dispatcher], one bitmap at a time, because drawables are not thread-safe.
 * It loads another icon when it needs it and keeps only the last one: an app can have dozens, each of several megabytes.
 */
internal class DefaultAppIcon(
    private val default: Pair<IconSource, IconArtwork>,
    private val previewSize: Int,
    override val isPlaceholder: Boolean,
    private val dispatcher: CoroutineDispatcher,
    private val others: Map<IconSource, () -> IconArtwork?> = emptyMap(),
) : AppIcon {
    private val mutex = Mutex()
    private var lastOther: Pair<IconSource, IconArtwork>? = null
    private val different by lazy { mutableListOf(default.first to ComparedPicture(default.second)) }
    private val notCompared = others.keys.toMutableList()

    override val sources: List<IconSource> = listOf(default.first) + others.keys

    override suspend fun hasSeveral(): Boolean = locked { differentAt(1) } != null

    override fun pictures(size: Int): Flow<Pair<IconSource, Bitmap>> =
        flow {
            val style = IconStyle(size, IconShape.PHONE, colorEnabled = false, foregroundColor = 0, backgroundColor = 0)
            emit(default.first to render(default.first, style))
            var index = 1
            while (true) {
                val source = locked { differentAt(index) } ?: break
                runCatchingContained { render(source, style) }.onSuccess { emit(source to it) }
                index++
            }
        }

    override suspend fun looks(
        source: IconSource,
        style: IconStyle,
    ): List<IconLook> = locked { artworkOf(source).looks(style.supported()) }

    override suspend fun sharpUpTo(
        source: IconSource,
        style: IconStyle,
    ): Int? = locked { artworkOf(source).sharpUpTo(style.supported()) }

    override suspend fun preview(
        source: IconSource,
        style: IconStyle,
    ): Bitmap = draw(source, style.copy(size = previewSize), showsTransparency = true)

    override suspend fun render(
        source: IconSource,
        style: IconStyle,
    ): Bitmap = draw(source, style, showsTransparency = false)

    /** Returns the different icon at [index] and compares no more icons than that needs. */
    private fun differentAt(index: Int): IconSource? {
        while (different.size <= index && notCompared.isNotEmpty()) addIfDifferent(notCompared.removeAt(0))
        return different.getOrNull(index)?.first
    }

    private fun addIfDifferent(source: IconSource) {
        runCatching { ComparedPicture(artworkOf(source)) }.onSuccess { picture ->
            if (different.all { (other, otherPicture) -> picture.differsFrom(otherPicture, shareOf(source, other)) }) {
                different += source to picture
            }
        }
    }

    private fun shareOf(
        source: IconSource,
        other: IconSource,
    ): Double = if (IconSource.HomeScreen in setOf(source, other)) OTHER_DENSITY_SHARE else SAME_DENSITY_SHARE

    private suspend fun draw(
        source: IconSource,
        style: IconStyle,
        showsTransparency: Boolean,
    ): Bitmap = locked { artworkOf(source).toBitmap(style.supported(), showsTransparency) }

    private suspend fun <T> locked(block: () -> T): T = withContext(dispatcher) { mutex.withLock { block() } }

    private fun artworkOf(source: IconSource): IconArtwork {
        if (source == default.first) return default.second
        val loaded = lastOther?.takeIf { it.first == source }?.second
        return loaded ?: checkNotNull(others.getValue(source)()) { "The icon $source does not load" }.also { lastOther = source to it }
    }

    private fun IconStyle.supported() = if (isPlaceholder) copy(shape = IconShape.SQUARE, colorEnabled = false) else this
}
