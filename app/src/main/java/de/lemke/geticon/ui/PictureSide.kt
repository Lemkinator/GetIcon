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

import android.content.res.Configuration
import android.content.res.Configuration.ORIENTATION_LANDSCAPE

private const val MIN_SIDE_DP = 144
private const val MAX_SIDE_DP = 276
private const val HORIZONTAL_SPACE_DP = 48
private const val PORTRAIT_HEIGHT_SHARE = 0.3f

/** The toolbar, the size text and the space around the picture group. */
private const val LANDSCAPE_VERTICAL_SPACE_DP = 148

/** The side of the picture on the icon page in dp. It depends on the window only, so the picture never changes its size on a page. */
internal val Configuration.pictureSideDp: Int
    get() {
        val side =
            if (orientation == ORIENTATION_LANDSCAPE) {
                minOf(screenWidthDp / 2 - HORIZONTAL_SPACE_DP, screenHeightDp - LANDSCAPE_VERTICAL_SPACE_DP)
            } else {
                minOf((screenHeightDp * PORTRAIT_HEIGHT_SHARE).toInt(), screenWidthDp - HORIZONTAL_SPACE_DP)
            }
        return side.coerceIn(MIN_SIDE_DP, MAX_SIDE_DP)
    }
