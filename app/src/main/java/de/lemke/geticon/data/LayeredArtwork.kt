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
import android.graphics.PorterDuff
import android.graphics.Rect
import android.graphics.drawable.AdaptiveIconDrawable
import android.graphics.drawable.Drawable
import androidx.core.graphics.ColorUtils
import androidx.core.graphics.applyCanvas
import androidx.core.graphics.createBitmap
import androidx.core.graphics.drawable.toDrawable
import de.lemke.geticon.domain.model.IconLook
import de.lemke.geticon.domain.model.IconStyle
import kotlin.math.roundToInt

private const val LAYER_DP = 108
private const val VISIBLE_SIDE_DP = 72

/** The artwork of [icon] whose layers were made for a screen with [density]; a missing layer counts as transparent. */
internal fun layeredArtworkOf(
    icon: AdaptiveIconDrawable,
    themedLayer: Drawable?,
    density: Float,
): LayeredArtwork {
    val side = (VISIBLE_SIDE_DP * density).roundToInt()
    val middle = side / 2
    val halfWidth = side * LAYER_DP / VISIBLE_SIDE_DP / 2
    val bounds = Rect(middle - halfWidth, middle - halfWidth, middle + halfWidth, middle + halfWidth)

    val visibleWidth = bounds.width() * VISIBLE_SIDE_DP / LAYER_DP.toFloat()

    fun layerOf(drawable: Drawable?) = IconLayer(drawable ?: Color.TRANSPARENT.toDrawable(), bounds, visibleWidth)
    return LayeredArtwork(side, layerOf(icon.background), layerOf(icon.foreground), themedLayer?.let(::layerOf))
}

/** Scales the canvas instead of the layers: apps set margins in dp, which fit only the natural size of an icon. */
internal fun Canvas.scaleToSize(
    size: Int,
    naturalSize: Int,
) {
    val scale = size / naturalSize.toFloat()
    scale(scale, scale)
}

/** An icon of a background and a foreground, laid out in a picture with a side of [side] pixels. */
internal class LayeredArtwork(
    private val side: Int,
    private val background: IconLayer,
    private val foreground: IconLayer,
    themedLayer: IconLayer? = null,
) : IconArtwork {
    private val untinted by lazy { foreground.withoutTint() }
    private val mark by lazy { if (themedLayer == null) untinted else themedLayer.withoutTint() }
    private val tones by lazy {
        iconLooksOf(background.analysisPixels(), untinted.analysisPixels(), themedLayer?.let { mark.analysisPixels() })
    }
    private val pictureSharpUpTo by lazy {
        (if (foreground.analysisPixels().all { it == Color.TRANSPARENT }) background else foreground).sharpUpTo
    }

    override fun looks(style: IconStyle): List<IconLook> = tones.keys.toList()

    override fun sharpUpTo(style: IconStyle): Int? =
        when {
            !style.colorEnabled -> pictureSharpUpTo
            tonesOf(style) is IconTones.OfPixels -> listOfNotNull(background.sharpUpTo, untinted.sharpUpTo).minOrNull()
            else -> mark.sharpUpTo
        }

    override fun draw(
        canvas: Canvas,
        style: IconStyle,
    ) {
        canvas.scaleToSize(style.size, side)
        if (style.colorEnabled) {
            canvas.drawColor(style.backgroundColor)
            when (val tones = tonesOf(style)) {
                IconTones.Themed, IconTones.Plain -> canvas.drawMark(style.foregroundColor)
                is IconTones.OfPixels -> canvas.drawBitmap(tones.markBitmap(style), null, Rect(0, 0, side, side), null)
            }
        } else {
            background.draw(canvas)
            foreground.draw(canvas)
        }
    }

    private fun tonesOf(style: IconStyle): IconTones = tones[style.look] ?: tones.getValue(IconLook.AUTOMATIC)

    private fun Canvas.drawMark(color: Int) {
        saveLayer(null, null)
        mark.draw(this)
        drawColor(color, PorterDuff.Mode.SRC_IN)
        restore()
    }

    private fun IconTones.OfPixels.markBitmap(style: IconStyle): Bitmap {
        val size = style.size
        val isMarkDark = Color.luminance(style.foregroundColor) < Color.luminance(style.backgroundColor)
        val backgroundBitmap = background.toLayerBitmap(size)
        val bitmap = untinted.toLayerBitmap(size)
        val backgroundRow = IntArray(size)
        val row = IntArray(size)
        for (y in 0 until size) {
            backgroundBitmap.getPixels(backgroundRow, 0, size, 0, y, size, 1)
            bitmap.getPixels(row, 0, size, 0, y, size, 1)
            for (x in 0 until size) {
                val alpha = Color.alpha(style.foregroundColor) * opacity(backgroundRow[x], row[x], isMarkDark)
                row[x] = ColorUtils.setAlphaComponent(style.foregroundColor, alpha.roundToInt())
            }
            bitmap.setPixels(row, 0, size, 0, y, size, 1)
        }
        return bitmap
    }

    private fun IconLayer.toLayerBitmap(size: Int): Bitmap =
        createBitmap(size, size).applyCanvas {
            scaleToSize(size, side)
            draw(this)
        }

    private fun IconLayer.analysisPixels(): IntArray =
        IntArray(TONES_SIZE * TONES_SIZE).also { toLayerBitmap(TONES_SIZE).getPixels(it, 0, TONES_SIZE, 0, 0, TONES_SIZE, TONES_SIZE) }
}
