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

package de.lemke.geticon.ui

import android.content.Context
import android.graphics.Color
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.LayerDrawable
import android.graphics.drawable.ShapeDrawable
import android.graphics.drawable.shapes.OvalShape
import de.lemke.geticon.R
import de.lemke.geticon.data.checkerboardShader
import dev.oneuiproject.oneui.ktx.dpToPx

private const val OPAQUE = 255
private const val DIAMETER_DP = 32
private const val CHECKERBOARD_CELL_DP = 4

/** A circle in [color] with a thin ring, on a checkerboard if [color] is not opaque. */
internal fun Context.colorCircle(color: Int): Drawable {
    val circle =
        GradientDrawable().apply {
            shape = GradientDrawable.OVAL
            setColor(color)
            setStroke(1.dpToPx(resources), getColor(R.color.color_circle_ring))
        }
    val layers = if (Color.alpha(color) == OPAQUE) arrayOf<Drawable>(circle) else arrayOf(checkerboardCircle(), circle)
    val diameter = DIAMETER_DP.dpToPx(resources)
    return LayerDrawable(layers).apply { setBounds(0, 0, diameter, diameter) }
}

private fun Context.checkerboardCircle() =
    ShapeDrawable(OvalShape()).apply { paint.shader = checkerboardShader(CHECKERBOARD_CELL_DP.dpToPx(resources)) }
