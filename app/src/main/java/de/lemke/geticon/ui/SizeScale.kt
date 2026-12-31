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

import de.lemke.geticon.data.UserSettings.Companion.MAX_ICON_SIZE
import de.lemke.geticon.data.UserSettings.Companion.MIN_ICON_SIZE
import kotlin.math.abs
import kotlin.math.log
import kotlin.math.pow
import kotlin.math.roundToInt

/** Maps the positions of the size slider to icon sizes. Equal ways multiply the size by the same factor, so small sizes get their space. */
internal object SizeScale {
    const val MAX_POSITION = 1000

    /** The common sizes at which the slider catches. */
    private val slowSizes = listOf(LAUNCHER_SIZE, LARGE_LAUNCHER_SIZE, STORE_SIZE, MAX_ICON_SIZE)

    private const val LAUNCHER_SIZE = 48
    private const val LARGE_LAUNCHER_SIZE = 192
    private const val STORE_SIZE = 512
    private const val SNAP_DISTANCE = 15
    private const val RANGE = MAX_ICON_SIZE / MIN_ICON_SIZE.toDouble()

    /** The position of each common size with that size. */
    private val slowPoints = slowSizes.associateBy(::positionOf)

    val slowPositions: Set<Int> = slowPoints.keys

    fun sizeAt(position: Int): Int = slowPoints[position] ?: (MIN_ICON_SIZE * RANGE.pow(position / MAX_POSITION.toDouble())).roundToInt()

    fun positionOf(size: Int): Int = (MAX_POSITION * log(size / MIN_ICON_SIZE.toDouble(), RANGE)).roundToInt()

    /** The position of a common size close to [position], else [position] itself. */
    fun snap(position: Int): Int = slowPositions.find { abs(it - position) <= SNAP_DISTANCE } ?: position

    /** The next common size above [size], or the largest one. */
    fun nextAbove(size: Int): Int = slowSizes.find { it > size } ?: MAX_ICON_SIZE

    /** The next common size below [size], or the smallest size. */
    fun nextBelow(size: Int): Int = slowSizes.findLast { it < size } ?: MIN_ICON_SIZE
}
