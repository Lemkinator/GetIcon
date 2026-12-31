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
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.Drawable
import androidx.core.graphics.applyCanvas
import androidx.core.graphics.createBitmap
import de.lemke.geticon.domain.model.IconKind
import de.lemke.geticon.domain.model.IconStyle
import kotlin.math.roundToInt

/** An icon of a background and a foreground layer; a missing layer counts as transparent. */
internal class LayeredArtwork(
    icon: AdaptiveIconDrawable,
    themedLayer: Drawable?,
    density: Float,
) : IconArtwork {
    private val side = (VISIBLE_SIDE_DP * density).roundToInt()
    private val layerBounds = layerBoundsAround(side / 2, side * LAYER_DP / VISIBLE_SIDE_DP / 2)
    private val mask = icon.apply { setBounds(0, 0, side, side) }.iconMask
    private val background = (icon.background ?: ColorDrawable(Color.TRANSPARENT)).placed()
    private val foreground = (icon.foreground ?: ColorDrawable(Color.TRANSPARENT)).placed()
    private val mark = (themedLayer ?: foreground).placed().withoutTint()
    private val pictureSharpUpTo = (if (foreground.isBlank()) background else foreground).sharpUpTo()
    private val markSharpUpTo = mark.sharpUpTo()

    override val kind = IconKind.ADAPTIVE

    override fun sharpUpTo(style: IconStyle): Int? = if (style.colorEnabled) markSharpUpTo else pictureSharpUpTo

    override fun draw(style: IconStyle): Bitmap =
        createBitmap(style.size, style.size).applyCanvas {
            scaleToSize(style.size)
            if (style.maskEnabled) clipPath(mask)
            if (style.colorEnabled) {
                drawColor(style.backgroundColor)
                saveLayer(null, null)
                mark.draw(this)
                drawColor(style.foregroundColor, PorterDuff.Mode.SRC_IN)
                restore()
            } else {
                background.draw(this)
                foreground.draw(this)
            }
        }

    /** Scales the canvas instead of the layers: apps set margins in dp, which fit only the natural size of an icon. */
    private fun Canvas.scaleToSize(size: Int) {
        val scale = size / side.toFloat()
        scale(scale, scale)
    }

    private fun layerBoundsAround(
        middle: Int,
        halfWidth: Int,
    ) = Rect(middle - halfWidth, middle - halfWidth, middle + halfWidth, middle + halfWidth)

    private fun Drawable.placed(): Drawable = apply { bounds = layerBounds }

    /** A copy, so that this drawable keeps the tint its app gave it. */
    private fun Drawable.withoutTint(): Drawable {
        val state = constantState ?: return this
        val copy = state.newDrawable().mutate()
        copy.setTintList(null)
        return copy.placed()
    }

    private fun Drawable.sharpUpTo(): Int? = sharpUpTo(visibleWidth = layerBounds.width() * VISIBLE_SIDE_DP / LAYER_DP.toFloat())

    private fun Drawable.isBlank(): Boolean {
        val bitmap =
            createBitmap(ANALYSIS_SIZE, ANALYSIS_SIZE).applyCanvas {
                scaleToSize(ANALYSIS_SIZE)
                draw(this)
            }
        val pixels = IntArray(ANALYSIS_SIZE * ANALYSIS_SIZE)
        bitmap.getPixels(pixels, 0, ANALYSIS_SIZE, 0, 0, ANALYSIS_SIZE, ANALYSIS_SIZE)
        return pixels.all { it == Color.TRANSPARENT }
    }

    private companion object {
        const val LAYER_DP = 108
        const val VISIBLE_SIDE_DP = 72
        const val ANALYSIS_SIZE = 144
    }
}
