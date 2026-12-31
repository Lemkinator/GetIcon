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
import android.util.AttributeSet
import androidx.core.content.res.use
import dev.oneuiproject.oneui.widget.RoundedLinearLayout

/** A rounded card that is at most `android:maxWidth` wide and [maxHeight] high. */
class PanelCard(
    context: Context,
    attrs: AttributeSet?,
) : RoundedLinearLayout(context, attrs) {
    private val maxWidth =
        context.obtainStyledAttributes(attrs, intArrayOf(android.R.attr.maxWidth)).use { it.getDimensionPixelSize(0, MEASURED_SIZE_MASK) }

    var maxHeight: Int = MEASURED_SIZE_MASK
        set(value) {
            if (field == value) return
            field = value
            requestLayout()
        }

    override fun onMeasure(
        widthMeasureSpec: Int,
        heightMeasureSpec: Int,
    ) = super.onMeasure(widthMeasureSpec.limitedTo(maxWidth), heightMeasureSpec.limitedTo(maxHeight))

    private fun Int.limitedTo(maxSize: Int): Int {
        val mode = MeasureSpec.getMode(this)
        return if (mode == MeasureSpec.UNSPECIFIED) {
            MeasureSpec.makeMeasureSpec(maxSize, MeasureSpec.AT_MOST)
        } else {
            MeasureSpec.makeMeasureSpec(minOf(MeasureSpec.getSize(this), maxSize), mode)
        }
    }
}
