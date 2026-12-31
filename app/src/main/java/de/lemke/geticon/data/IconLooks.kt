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

import de.lemke.geticon.domain.model.IconLook
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sqrt

private const val SMALL_SIZE = 48
private const val CELL = TONES_SIZE / SMALL_SIZE
private const val HALF = 0.5f

private const val MIN_COVERAGE = 0.03f
private const val MAX_COVERAGE = 0.90f
private const val MIN_DEVIATION = 0.10f

private const val PICTURE_EDGE = 0.25f
private const val MARK_EDGE = 0.15f
private const val MIN_EDGES = 5
private const val MIN_KEPT_EDGES = 0.45f

private const val MIN_DIFFERENCE = 0.09f
private const val FIT_SIZE = 32
private const val MIN_FIT_OPACITY = 0.2f
private const val MIN_FIT_PIXELS = 8

/**
 * The ways to draw the mark of an icon, the automatic one first. Every other one is a readable mark that keeps the drawing of the
 * icon and differs from those before it. All pictures have [TONES_SIZE] x [TONES_SIZE] pixels.
 */
internal fun iconLooksOf(
    background: IntArray,
    foreground: IntArray,
    themedLayer: IntArray?,
): Map<IconLook, IconTones> {
    val automatic = iconTonesOf(background, foreground, hasThemedLayer = themedLayer != null)

    fun markOf(tones: IconTones): SmallPicture =
        when (tones) {
            IconTones.Themed, IconTones.Plain -> SmallPicture { (themedLayer ?: foreground)[it].alpha() }
            is IconTones.OfPixels -> SmallPicture { tones.opacity(background[it], foreground[it], isMarkDark = false) }
        }

    val looks = mutableMapOf(IconLook.AUTOMATIC to automatic)
    val marks = mutableListOf(markOf(automatic))
    val picture = LayerPicture(background, foreground)
    val edges = edgesOf(background, foreground)
    for ((look, tones) in listOf(IconLook.CONTRAST to picture.contrast(), IconLook.BRIGHTNESS to picture.brightness())) {
        val mark = markOf(tones ?: continue)
        if (mark.isReadable() && mark.keeps(edges) && marks.all { it.differenceTo(mark) > MIN_DIFFERENCE }) {
            looks[look] = tones
            marks += mark
        }
    }
    return looks
}

/** The pixels of a small picture that lie mostly inside the squircle. */
private val insideSmall =
    inside
        .groupBy { it / TONES_SIZE / CELL * SMALL_SIZE + it % TONES_SIZE / CELL }
        .filterValues { it.size > CELL * CELL / 2 }
        .keys
        .toIntArray()

/** The pixels at which the picture of both layers changes its color. */
private fun edgesOf(
    background: IntArray,
    foreground: IntArray,
): List<Int> {
    val slopes = List(CHANNELS) { channel -> SmallPicture { pictureChannel(background[it], foreground[it], channel) }.slopes() }
    return insideSmall.filter { index -> slopes.any { it[index] > PICTURE_EDGE } }
}

/** One value for each of [SMALL_SIZE] x [SMALL_SIZE] pixels, the mean of [value] at the pixels of the large picture. */
private class SmallPicture(value: (index: Int) -> Float) {
    private val values =
        FloatArray(SMALL_SIZE * SMALL_SIZE).also { sums ->
            for (index in 0 until TONES_SIZE * TONES_SIZE) {
                sums[index / TONES_SIZE / CELL * SMALL_SIZE + index % TONES_SIZE / CELL] += value(index) / (CELL * CELL)
            }
        }

    /** The mark, cut to its bounds and stretched, so that a moved or scaled mark counts as the same. */
    private val fitted: FloatArray by lazy { fit() }

    fun isReadable(): Boolean {
        val mean = insideSmall.meanOf { values[it] }
        val deviation = sqrt(insideSmall.meanOf { (values[it] - mean).pow(2) })
        return mean > MIN_COVERAGE && mean < MAX_COVERAGE && deviation > MIN_DEVIATION
    }

    fun keeps(edges: List<Int>): Boolean {
        if (edges.size < MIN_EDGES) return true
        val slopes = slopes()
        return edges.count { hasEdgeNear(slopes, it) } >= edges.size * MIN_KEPT_EDGES
    }

    fun differenceTo(other: SmallPicture): Float =
        min(
            insideSmall.meanOf { abs(values[it] - other.values[it]) },
            fitted.indices.sumOf { abs(fitted[it] - other.fitted[it]).toDouble() }.toFloat() / fitted.size,
        )

    /** How much the value changes at each pixel; the outermost pixels count as even. */
    fun slopes(): FloatArray {
        val slopes = FloatArray(values.size)
        for (y in 1 until SMALL_SIZE - 1) {
            for (x in 1 until SMALL_SIZE - 1) {
                val index = y * SMALL_SIZE + x
                slopes[index] = hypot(values[index + 1] - values[index - 1], values[index + SMALL_SIZE] - values[index - SMALL_SIZE])
            }
        }
        return slopes
    }

    /** Edges lie inside the outermost pixels, so all neighbors exist. */
    private fun hasEdgeNear(
        slopes: FloatArray,
        index: Int,
    ): Boolean = (-1..1).any { row -> (-1..1).any { column -> slopes[index + row * SMALL_SIZE + column] > MARK_EDGE } }

    private fun fit(): FloatArray {
        val limit = max(insideSmall.map { values[it] }.max() * HALF, MIN_FIT_OPACITY)
        val mark = insideSmall.filter { values[it] > limit }
        if (mark.size < MIN_FIT_PIXELS) return FloatArray(FIT_SIZE * FIT_SIZE)
        val rows = stretched(mark.map { it / SMALL_SIZE })
        val columns = stretched(mark.map { it % SMALL_SIZE })
        return FloatArray(FIT_SIZE * FIT_SIZE) { valueAt(rows[it / FIT_SIZE], columns[it % FIT_SIZE]) }
    }

    /** The positions of [FIT_SIZE] points spread evenly from the first to the last of [pixels]. */
    private fun stretched(pixels: List<Int>): FloatArray {
        val first = pixels.min()
        val step = (pixels.max() + 1 - first) / FIT_SIZE.toFloat()
        return FloatArray(FIT_SIZE) { (first + (it + HALF) * step - HALF).coerceIn(0f, SMALL_SIZE - 1f) }
    }

    private fun valueAt(
        y: Float,
        x: Float,
    ): Float {
        val row = min(y.toInt(), SMALL_SIZE - 2)
        val column = min(x.toInt(), SMALL_SIZE - 2)

        fun valueInRow(row: Int): Float {
            val index = row * SMALL_SIZE + column
            return values[index] + (values[index + 1] - values[index]) * (x - column)
        }
        return valueInRow(row) + (valueInRow(row + 1) - valueInRow(row)) * (y - row)
    }
}

private fun IntArray.meanOf(value: (index: Int) -> Float): Float = sumOf { value(it).toDouble() }.toFloat() / size
