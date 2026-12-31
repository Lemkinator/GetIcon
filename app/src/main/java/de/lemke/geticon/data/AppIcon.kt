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
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.drawable.Drawable
import androidx.core.graphics.applyCanvas
import androidx.core.graphics.createBitmap
import androidx.core.graphics.scale
import de.lemke.geticon.domain.model.IconKind
import de.lemke.geticon.domain.model.IconShape
import de.lemke.geticon.domain.model.IconStyle
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/** One loaded app icon. */
interface AppIcon {
    val kind: IconKind

    /** The largest size at which the icon stays sharp in [style], or null when it is sharp at every size. */
    fun sharpUpTo(style: IconStyle): Int?

    /** Draws the icon in [style] for the screen, on a checkerboard where it is transparent; the size of [style] plays no part. */
    suspend fun preview(style: IconStyle): Bitmap

    /** Draws the icon in [style] at its size. */
    suspend fun render(style: IconStyle): Bitmap
}

/** Draws [artwork] on [dispatcher], one bitmap at a time, because drawables are not thread-safe. */
internal class DefaultAppIcon(
    private val artwork: IconArtwork,
    private val previewSize: Int,
    private val dispatcher: CoroutineDispatcher,
) : AppIcon {
    private val mutex = Mutex()

    override val kind: IconKind = artwork.kind

    override fun sharpUpTo(style: IconStyle): Int? = artwork.sharpUpTo(style)

    override suspend fun preview(style: IconStyle): Bitmap = drawSafely(style.copy(size = previewSize), showsTransparency = true)

    override suspend fun render(style: IconStyle): Bitmap = drawSafely(style, showsTransparency = false)

    private suspend fun drawSafely(
        style: IconStyle,
        showsTransparency: Boolean,
    ): Bitmap = withContext(dispatcher) { mutex.withLock { drawSmoothly(style, showsTransparency) } }

    /** Draws a small size larger and halves it: one large step down skips pixels of the bitmaps, which leaves hard edges. */
    private fun drawSmoothly(
        style: IconStyle,
        showsTransparency: Boolean,
    ): Bitmap {
        var size = style.size
        val detailedSize = artwork.detailedSize(style)
        while (size < detailedSize) size *= 2
        var bitmap = draw(style.copy(size = size), showsTransparency)
        while (bitmap.width > style.size) bitmap = bitmap.scale(bitmap.width / 2, bitmap.height / 2)
        return bitmap
    }

    private fun draw(
        style: IconStyle,
        showsTransparency: Boolean,
    ): Bitmap =
        createBitmap(style.size, style.size).applyCanvas {
            if (artwork.kind == IconKind.ADAPTIVE) clipPath(style.shape.outline(style.size))
            // One layer for everything: the clip smooths the edge of each drawing, so the edges of several add up.
            saveLayer(null, null)
            if (showsTransparency) drawPaint(Paint().apply { shader = checkerboardShader(style.size / CHECKERBOARD_CELLS) })
            artwork.draw(this, style)
            restore()
        }

    private companion object {
        const val CHECKERBOARD_CELLS = 24
    }
}

/** The visible side of a layered icon on a screen with the highest density. */
private const val FULL_DETAIL_SIZE = 288

/** The pictures an app icon consists of. [sharpUpTo] never touches a drawable, so it is safe while [draw] runs. */
internal sealed interface IconArtwork {
    val kind: IconKind

    /** From this size on, a drawing in [style] in one step loses no visible detail. */
    fun detailedSize(style: IconStyle): Int = FULL_DETAIL_SIZE

    fun sharpUpTo(style: IconStyle): Int?

    /** Draws the icon in [style] as a full square at the size of [style]. */
    fun draw(
        canvas: Canvas,
        style: IconStyle,
    )
}

/** An icon without layers, and its version in the shape of the icon tray if the phone has one. */
internal class FlatArtwork(
    private val drawable: Drawable,
    private val trayIcon: Drawable?,
) : IconArtwork {
    private val sharpUpTo = drawable.sharpUpTo()
    private val trayIconSharpUpTo = trayIcon?.sharpUpTo()

    override val kind = if (trayIcon == null) IconKind.LEGACY else IconKind.MASKABLE

    override fun detailedSize(style: IconStyle): Int = minOf(FULL_DETAIL_SIZE, sharpUpTo(style) ?: FULL_DETAIL_SIZE)

    override fun sharpUpTo(style: IconStyle): Int? =
        if (style.shape == IconShape.SQUARE ||
            trayIcon == null
        ) {
            sharpUpTo
        } else {
            trayIconSharpUpTo
        }

    override fun draw(
        canvas: Canvas,
        style: IconStyle,
    ) {
        val icon = trayIcon?.takeIf { style.shape != IconShape.SQUARE } ?: drawable
        icon.setBounds(0, 0, style.size, style.size)
        icon.draw(canvas)
    }

    private fun Drawable.sharpUpTo(): Int? {
        setBounds(0, 0, MEASURED_SIDE, MEASURED_SIDE)
        return sharpUpTo(visibleWidth = MEASURED_SIDE.toFloat())
    }

    private companion object {
        const val MEASURED_SIDE = 1024
    }
}
