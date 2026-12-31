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
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.drawable.AdaptiveIconDrawable
import androidx.core.graphics.PathParser
import androidx.core.graphics.applyCanvas
import androidx.core.graphics.createBitmap
import androidx.core.graphics.drawable.toDrawable
import de.lemke.geticon.domain.model.IconShape
import kotlin.math.abs

/** The side of the square that holds each [outline]. */
internal const val OUTLINE_SIDE = 100

private const val ROUNDED_CORNER = 20f

/** The icon shape of One UI, as `config_icon_mask` holds it on Samsung devices. */
private const val SQUIRCLE = "M99,50C99,6.935,77.063,1,50,1C22.935,1,1,6.935,1,50c0,43.063,21.935,49,49,49C77.063,99,99,93.063,99,50z"

private const val COMPARED_SIDE = 48
private const val SAME_SHAPE_DIFFERENCE = 0.02
private const val FILLED_SHARE = 0.95
private const val OPAQUE = 255.0

/** The outline of this shape in a square of [side] pixels. */
internal fun IconShape.outline(side: Int = OUTLINE_SIDE): Path {
    val full = OUTLINE_SIDE.toFloat()
    val outline =
        when (this) {
            IconShape.PHONE -> phoneOutline()
            IconShape.CIRCLE -> Path().apply { addOval(0f, 0f, full, full, Path.Direction.CW) }
            IconShape.ROUNDED -> Path().apply { addRoundRect(0f, 0f, full, full, ROUNDED_CORNER, ROUNDED_CORNER, Path.Direction.CW) }
            IconShape.SQUARE -> Path().apply { addRect(0f, 0f, full, full, Path.Direction.CW) }
            IconShape.SQUIRCLE -> PathParser.createPathFromPathData(SQUIRCLE)
        }
    return outline.scaledTo(side)
}

/** The shapes to offer on a phone whose own shape has the outline [phoneOutline]: those that look different from it. */
internal fun offeredShapes(phoneOutline: Path): List<IconShape> {
    val phoneCoverage = phoneOutline.coverage()
    return IconShape.entries.filter { shape ->
        when (shape) {
            IconShape.PHONE, IconShape.ROUNDED, IconShape.SQUARE -> true
            IconShape.CIRCLE, IconShape.SQUIRCLE -> difference(phoneCoverage, shape.outline().coverage()) >= SAME_SHAPE_DIFFERENCE
        }
    }
}

private fun phoneOutline(): Path =
    AdaptiveIconDrawable(Color.TRANSPARENT.toDrawable(), Color.TRANSPARENT.toDrawable())
        .apply { setBounds(0, 0, OUTLINE_SIDE, OUTLINE_SIDE) }
        .iconMask

private fun Path.scaledTo(side: Int): Path {
    val scale = side / OUTLINE_SIDE.toFloat()
    return Path().also { transform(Matrix().apply { setScale(scale, scale) }, it) }
}

/** The opacity of each pixel, 0 to 255, that [draw] gives a small square. */
internal fun opacityOf(draw: Canvas.(side: Int) -> Unit): IntArray {
    val pixels = IntArray(COMPARED_SIDE * COMPARED_SIDE)
    createBitmap(COMPARED_SIDE, COMPARED_SIDE)
        .applyCanvas { draw(COMPARED_SIDE) }
        .getPixels(pixels, 0, COMPARED_SIDE, 0, 0, COMPARED_SIDE, COMPARED_SIDE)
    return IntArray(pixels.size) { Color.alpha(pixels[it]) }
}

/** Whether a picture with this [opacity], measured by [opacityOf], covers nearly the whole shape. */
internal fun IconShape.isFilledBy(opacity: IntArray): Boolean {
    val coverage = outline().coverage()
    return coverage.indices.sumOf { coverage[it] * opacity[it] / OPAQUE } >= FILLED_SHARE * coverage.sum()
}

private fun Path.coverage(): IntArray = opacityOf { drawPath(scaledTo(it), Paint(Paint.ANTI_ALIAS_FLAG)) }

private fun difference(
    coverage: IntArray,
    other: IntArray,
): Double = coverage.indices.sumOf { abs(coverage[it] - other[it]) } / OPAQUE / coverage.size
