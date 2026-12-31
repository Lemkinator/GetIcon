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
import android.graphics.Rect
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.Drawable
import android.graphics.drawable.DrawableContainer
import android.graphics.drawable.DrawableWrapper
import android.graphics.drawable.LayerDrawable
import android.view.Gravity
import kotlin.math.roundToInt

/**
 * The largest size at which every bitmap in this drawable keeps its pixels when [visibleWidth] pixels of its bounds fill
 * the icon, or null when it holds no bitmap.
 */
internal fun Drawable.sharpUpTo(visibleWidth: Float): Int? = bitmapScales().minOrNull()?.let { (it * visibleWidth).roundToInt() }

/** The bitmap pixels per pixel of the bounds, for each bitmap in this drawable. */
private fun Drawable?.bitmapScales(): List<Float> =
    when (this) {
        is BitmapDrawable -> listOfNotNull(bitmap?.let { pixelsPerBoundsPixel(it) })
        is DrawableWrapper -> drawable.bitmapScales()
        is LayerDrawable -> (0 until numberOfLayers).flatMap { getDrawable(it).bitmapScales() }
        is DrawableContainer -> current.bitmapScales()
        else -> emptyList()
    }

private fun BitmapDrawable.pixelsPerBoundsPixel(bitmap: Bitmap): Float {
    val drawn = Rect().also { Gravity.apply(gravity, intrinsicWidth, intrinsicHeight, bounds, it) }
    return minOf(bitmap.width / drawn.width().toFloat(), bitmap.height / drawn.height().toFloat())
}
