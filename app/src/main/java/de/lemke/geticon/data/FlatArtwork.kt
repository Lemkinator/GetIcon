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

import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Rect
import android.graphics.drawable.Drawable
import androidx.core.graphics.drawable.toDrawable
import de.lemke.geticon.domain.model.IconLook
import de.lemke.geticon.domain.model.IconShape
import de.lemke.geticon.domain.model.IconStyle

/**
 * An icon without layers. It keeps its size in a shape that it fills. In every other shape it stands smaller on a white
 * ground. The colors take the ground and the picture as two layers.
 */
internal class FlatArtwork(
    drawable: Drawable,
) : IconArtwork {
    private val ground = layerOf(Color.WHITE.toDrawable(), margin = 0)
    private val picture = layerOf(drawable, margin = 0)
    private val large = LayeredArtwork(SIDE, ground, picture)
    private val small = LayeredArtwork(SIDE, ground, layerOf(drawable, MARGIN))
    private val filledShapes by lazy { shapesFilledBy(picture) }

    override fun looks(style: IconStyle): List<IconLook> = layersFor(style).looks(style)

    override fun detailedSize(style: IconStyle): Int = minOf(FULL_DETAIL_SIZE, sharpUpTo(style) ?: FULL_DETAIL_SIZE)

    override fun sharpUpTo(style: IconStyle): Int? = if (isRaw(style)) picture.sharpUpTo else layersFor(style).sharpUpTo(style)

    override fun draw(
        canvas: Canvas,
        style: IconStyle,
    ) {
        if (isRaw(style)) {
            canvas.scaleToSize(style.size, SIDE)
            picture.draw(canvas)
        } else {
            layersFor(style).draw(canvas, style)
        }
    }

    private fun isRaw(style: IconStyle) = !style.colorEnabled && (style.shape == IconShape.SQUARE || style.shape in filledShapes)

    private fun layersFor(style: IconStyle) = if (style.shape in filledShapes) large else small

    private companion object {
        const val SIDE = 1024

        /** Leaves 70 % for the picture, as One UI does. */
        const val MARGIN = 153

        fun layerOf(
            drawable: Drawable,
            margin: Int,
        ): IconLayer {
            val bounds = Rect(margin, margin, SIDE - margin, SIDE - margin)
            val naturalSide = maxOf(drawable.intrinsicWidth, drawable.intrinsicHeight).takeIf { it > 0 } ?: SIDE
            return IconLayer(drawable, bounds, visibleWidth = SIDE.toFloat(), naturalSide)
        }

        fun shapesFilledBy(picture: IconLayer): List<IconShape> {
            val opacity =
                opacityOf { side ->
                    scaleToSize(side, SIDE)
                    picture.draw(this)
                }
            return IconShape.entries.filter { it.isFilledBy(opacity) }
        }
    }
}
