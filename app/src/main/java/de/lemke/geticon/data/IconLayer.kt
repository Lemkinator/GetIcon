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
import android.graphics.Rect
import android.graphics.drawable.Drawable
import androidx.core.graphics.withTranslation

/**
 * [drawable] at the place [bounds] of a picture, of which [visibleWidth] pixels show. It is laid out in a square with a side of
 * [naturalSide] and then scaled, because a gravity and margins in dp fit only the natural size. Layers can share a drawable.
 */
internal class IconLayer(
    private val drawable: Drawable,
    private val bounds: Rect,
    private val visibleWidth: Float,
    private val naturalSide: Int = bounds.width(),
) {
    private val scale = bounds.width() / naturalSide.toFloat()

    /** The largest size of the whole picture at which this layer stays sharp, or null when it is sharp at every size. */
    val sharpUpTo: Int? = laidOut().sharpUpTo(visibleWidth / scale)

    fun draw(canvas: Canvas) {
        canvas.withTranslation(bounds.left.toFloat(), bounds.top.toFloat()) {
            scale(scale, scale)
            laidOut().draw(this)
        }
    }

    /** A copy, so that this layer keeps the tint its app gave it. */
    fun withoutTint(): IconLayer {
        val copy = (drawable.constantState ?: return this).newDrawable().mutate()
        copy.setTintList(null)
        return IconLayer(copy, bounds, visibleWidth, naturalSide)
    }

    private fun laidOut(): Drawable = drawable.also { it.setBounds(0, 0, naturalSide, naturalSide) }
}
