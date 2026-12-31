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

package de.lemke.geticon.ui.widget

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.util.AttributeSet
import android.view.View
import de.lemke.geticon.R

/** Small dots like those of pages, one of them darker. It keeps its height without any dot. */
class StyleDots(
    context: Context,
    attrs: AttributeSet?,
) : View(context, attrs) {
    private val diameter = resources.getDimension(R.dimen.style_dot_size)
    private val gap = resources.getDimension(R.dimen.style_dot_gap)
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val color = context.getColor(R.color.style_dot)
    private val selectedColor = context.getColor(R.color.style_dot_selected)

    var count: Int = 0
        private set
    var selected: Int = 0
        private set

    override fun onDraw(canvas: Canvas) {
        val isRtl = layoutDirection == LAYOUT_DIRECTION_RTL
        val start = (width - count * diameter - (count - 1) * gap) / 2
        repeat(count) { place ->
            val index = if (isRtl) count - 1 - place else place
            paint.color = if (index == selected) selectedColor else color
            canvas.drawCircle(start + place * (diameter + gap) + diameter / 2, height / 2f, diameter / 2, paint)
        }
    }

    /** Shows [count] dots with the one at [selected] darker. */
    fun setDots(
        count: Int,
        selected: Int,
    ) {
        this.count = count
        this.selected = selected
        invalidate()
    }
}
