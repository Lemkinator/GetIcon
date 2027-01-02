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

    /** The icons of the app, the one that the app list shows first. An [IconSource.Alternative] can still look like another one. */
    val sources: List<IconSource>

    /** Draws each of the [sources] that differs from the ones before it in the shape of the phone, [size] pixels wide. */
    suspend fun pictures(size: Int): Map<IconSource, Bitmap>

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
 * Draws [artworks], which differ, and [alternatives] on [dispatcher], one bitmap at a time, because drawables are not thread-safe.
 * It loads an alternative when it needs it and keeps only the last one: an app can have dozens, each of several megabytes.
 */
internal class DefaultAppIcon(
    private val artworks: Map<IconSource, IconArtwork>,
    private val previewSize: Int,
    override val isPlaceholder: Boolean,
    private val dispatcher: CoroutineDispatcher,
    private val alternatives: Map<IconSource, () -> IconArtwork?> = emptyMap(),
) : AppIcon {
    private val mutex = Mutex()
    private var lastAlternative: Pair<IconSource, IconArtwork>? = null

    override val sources: List<IconSource> = (artworks.keys + alternatives.keys).toList()

    override suspend fun pictures(size: Int): Map<IconSource, Bitmap> {
        val style = IconStyle(size, IconShape.PHONE, colorEnabled = false, foregroundColor = 0, backgroundColor = 0)
        val drawn =
            artworks
                .mapValues { (_, artwork) ->
                    locked { ComparedPicture(artwork) to artwork.toBitmap(style.supported()) }
                }.toMutableMap()
        for ((source, load) in alternatives) {
            val picture =
                locked {
                    val artwork = load()
                    val compared = artwork?.let(::ComparedPicture)
                    val isNew = compared != null && drawn.values.all { (other) -> compared.differsFrom(other, SAME_DENSITY_SHARE) }
                    if (isNew) compared to artwork.toBitmap(style) else null
                }
            if (picture != null) drawn[source] = picture
        }
        return drawn.mapValues { (_, picture) -> picture.second }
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

    private suspend fun draw(
        source: IconSource,
        style: IconStyle,
        showsTransparency: Boolean,
    ): Bitmap = locked { artworkOf(source).toBitmap(style.supported(), showsTransparency) }

    private suspend fun <T> locked(block: () -> T): T = withContext(dispatcher) { mutex.withLock { block() } }

    private fun artworkOf(source: IconSource): IconArtwork {
        val loaded = artworks[source] ?: lastAlternative?.takeIf { it.first == source }?.second
        return loaded ?: checkNotNull(alternatives.getValue(source)()) { "The icon $source does not load" }
            .also { lastAlternative = source to it }
    }

    private fun IconStyle.supported() = if (isPlaceholder) copy(shape = IconShape.SQUARE, colorEnabled = false) else this
}
