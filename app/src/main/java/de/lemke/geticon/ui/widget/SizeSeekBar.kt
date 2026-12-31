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

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.os.Bundle
import android.util.AttributeSet
import android.view.HapticFeedbackConstants
import android.view.View
import android.view.accessibility.AccessibilityNodeInfo
import androidx.appcompat.widget.SeslSeekBar
import androidx.core.view.ViewCompat
import de.lemke.geticon.R
import de.lemke.geticon.data.UserSettings.Companion.MIN_ICON_SIZE
import de.lemke.geticon.ui.SizeScale

/** A slider for the icon size. A drag catches at common sizes, which carry a dot. */
class SizeSeekBar(
    context: Context,
    attrs: AttributeSet?,
) : SeslSeekBar(context, attrs) {
    private val dotPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val dotRadius = resources.getDimension(R.dimen.size_dot_radius)
    private var isTracking = false

    /** Receives each size that the user picks here. */
    var onSizeChanged: (size: Int) -> Unit = {}

    var size: Int
        get() = shownSize
        set(value) {
            progress = SizeScale.positionOf(value)
            shownSize = value
        }

    private var shownSize = MIN_ICON_SIZE
        set(value) {
            field = value
            describeSize()
        }

    init {
        max = SizeScale.MAX_POSITION
        // Setting the maximum resets the increment.
        keyProgressIncrement = KEY_STEP
        describeSize()
        setOnSeekBarChangeListener(
            object : OnSeekBarChangeListener {
                override fun onProgressChanged(
                    seekBar: SeslSeekBar,
                    progress: Int,
                    fromUser: Boolean,
                ) {
                    if (fromUser) onUserMovedTo(progress)
                }

                override fun onStartTrackingTouch(seekBar: SeslSeekBar) {
                    isTracking = true
                }

                override fun onStopTrackingTouch(seekBar: SeslSeekBar) {
                    isTracking = false
                }
            },
        )
    }

    override fun performAccessibilityAction(
        action: Int,
        arguments: Bundle?,
    ): Boolean =
        when (action) {
            AccessibilityNodeInfo.ACTION_SCROLL_FORWARD -> stepTo(SizeScale.nextAbove(size))
            AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD -> stepTo(SizeScale.nextBelow(size))
            else -> super.performAccessibilityAction(action, arguments)
        }

    @SuppressLint("RestrictedApi")
    override fun drawTickMarks(canvas: Canvas) {
        val trackWidth = width - paddingLeft - paddingRight
        for (position in SizeScale.slowPositions) {
            val distance =
                (trackWidth * position / SizeScale.MAX_POSITION.toFloat()).coerceAtMost(
                    trackWidth - dotRadius * DOT_END_DISTANCE,
                )
            val x = if (layoutDirection == View.LAYOUT_DIRECTION_RTL) width - paddingRight - distance else paddingLeft + distance
            dotPaint.color = context.getColor(if (position <= progress) R.color.size_dot_filled else R.color.size_dot)
            canvas.drawCircle(x, height / 2f, dotRadius, dotPaint)
        }
    }

    private fun stepTo(target: Int): Boolean {
        if (!isEnabled || target == size) return false
        size = target
        onSizeChanged(target)
        return true
    }

    private fun onUserMovedTo(position: Int) {
        val target = if (isTracking) SizeScale.snap(position) else position
        if (target != position) progress = target
        val newSize = SizeScale.sizeAt(target)
        if (newSize == size) return
        if (isTracking && target in SizeScale.slowPositions) performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
        shownSize = newSize
        onSizeChanged(newSize)
    }

    private fun describeSize() {
        ViewCompat.setStateDescription(this, resources.getQuantityString(R.plurals.size_pixels, shownSize, shownSize))
    }

    private companion object {
        const val KEY_STEP = 10

        /** The least distance of a dot from the end of the track, in dot radii. */
        const val DOT_END_DISTANCE = 3
    }
}
