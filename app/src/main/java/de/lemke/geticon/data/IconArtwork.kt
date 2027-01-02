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
import android.graphics.Color
import android.graphics.Paint
import androidx.core.graphics.applyCanvas
import androidx.core.graphics.createBitmap
import androidx.core.graphics.scale
import de.lemke.geticon.domain.model.IconLook
import de.lemke.geticon.domain.model.IconShape
import de.lemke.geticon.domain.model.IconStyle
import kotlin.math.abs

/** The visible side of a layered icon on a screen with the highest density. */
internal const val FULL_DETAIL_SIZE = 288

/** The pictures an app icon consists of. Its analysis runs when something needs it, so no member is safe while another one runs. */
internal sealed interface IconArtwork {
    /** The looks whose colored pictures differ in the shape of [style], the automatic one first. */
    fun looks(style: IconStyle): List<IconLook>

    /** From this size on, a drawing in [style] in one step loses no visible detail. */
    fun detailedSize(style: IconStyle): Int = FULL_DETAIL_SIZE

    fun sharpUpTo(style: IconStyle): Int?

    /** Draws the icon in [style] as a full square at the size of [style]. */
    fun draw(
        canvas: Canvas,
        style: IconStyle,
    )
}

private const val CHECKERBOARD_CELLS = 24
private const val COMPARED_SIDE = 48

/** Tells an icon of the app from the picture of the phone, which has another density. */
internal const val OTHER_DENSITY_SHARE = 0.03

/** Tells two icons of one app apart that are loaded for the same density, where even a small difference is meant. */
internal const val SAME_DENSITY_SHARE = 0.005
private const val MAX_VALUE = 255.0

/** Draws a small size larger and halves it: one large step down skips pixels of the bitmaps, which leaves hard edges. */
internal fun IconArtwork.toBitmap(
    style: IconStyle,
    showsTransparency: Boolean = false,
): Bitmap {
    var size = style.size
    val detailedSize = detailedSize(style)
    while (size < detailedSize) size *= 2
    var bitmap = drawnInShape(style.copy(size = size), showsTransparency)
    while (bitmap.width > style.size) bitmap = bitmap.scale(bitmap.width / 2, bitmap.height / 2)
    return bitmap
}

private fun IconArtwork.drawnInShape(
    style: IconStyle,
    showsTransparency: Boolean,
): Bitmap =
    createBitmap(style.size, style.size).applyCanvas {
        clipPath(style.shape.outline(style.size))
        // One layer for everything: the clip smooths the edge of each drawing, so the edges of several add up.
        saveLayer(null, null)
        if (showsTransparency) drawPaint(Paint().apply { shader = checkerboardShader(style.size / CHECKERBOARD_CELLS) })
        draw(this, style)
        restore()
    }

/** Whether the pictures differ in more than [share], on a white or on a black ground: one ground alone hides a part. */
internal fun IconArtwork.differsFrom(
    other: IconArtwork,
    share: Double,
): Boolean = ComparedPicture(this).differsFrom(ComparedPicture(other), share)

/** The pixels of an icon to compare with those of another one. */
internal class ComparedPicture(artwork: IconArtwork) {
    private val pixels = artwork.comparedPicture().let { picture -> listOf(Color.WHITE, Color.BLACK).map(picture::pixelsOver) }

    fun differsFrom(
        other: ComparedPicture,
        share: Double,
    ): Boolean = pixels.zip(other.pixels).any { (own, others) -> colorDifference(own, others) > share }
}

private fun colorDifference(
    pixels: IntArray,
    otherPixels: IntArray,
): Double {
    val difference =
        pixels.indices.sumOf { index ->
            val pixel = pixels[index]
            val otherPixel = otherPixels[index]
            abs(Color.red(pixel) - Color.red(otherPixel)) + abs(Color.green(pixel) - Color.green(otherPixel)) +
                abs(Color.blue(pixel) - Color.blue(otherPixel))
        }
    return difference / (pixels.size * CHANNELS * MAX_VALUE)
}

private fun IconArtwork.comparedPicture(): Bitmap =
    toBitmap(IconStyle(COMPARED_SIDE, IconShape.SQUARE, colorEnabled = false, foregroundColor = 0, backgroundColor = 0))

private fun Bitmap.pixelsOver(ground: Int): IntArray {
    val pixels = IntArray(COMPARED_SIDE * COMPARED_SIDE)
    createBitmap(COMPARED_SIDE, COMPARED_SIDE)
        .applyCanvas {
            drawColor(ground)
            drawBitmap(this@pixelsOver, 0f, 0f, null)
        }.getPixels(pixels, 0, COMPARED_SIDE, 0, 0, COMPARED_SIDE, COMPARED_SIDE)
    return pixels
}
