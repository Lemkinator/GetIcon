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

import android.view.View
import android.view.animation.PathInterpolator

/** Lets [view] glide to its new place after an expected move. Every other move shows at once. */
internal class PictureGlide(
    private val view: View,
) {
    private var isMoveExpected = false
    private val forgetMove = Runnable { isMoveExpected = false }

    init {
        view.addOnLayoutChangeListener { _, _, top, _, _, _, oldTop, _, _ -> if (isMoveExpected && top != oldTop) glide(oldTop - top) }
    }

    /** Announces that the next layouts can move the view. */
    fun expectMove() {
        isMoveExpected = true
        view.removeCallbacks(forgetMove)
        view.postDelayed(forgetMove, MOVE_TIMEOUT_MS)
    }

    private fun glide(distance: Int) {
        isMoveExpected = false
        view.translationY += distance
        view
            .animate()
            .translationY(0f)
            .setDuration(DURATION_MS)
            .setInterpolator(INTERPOLATOR)
    }

    private companion object {
        const val MOVE_TIMEOUT_MS = 500L
        const val DURATION_MS = 250L
        private val INTERPOLATOR = PathInterpolator(0.22f, 0.25f, 0f, 1f)
    }
}
