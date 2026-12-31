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

import kotlin.math.floor
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sqrt

/** The side of the square layer pictures that [iconTonesOf] takes. */
internal const val TONES_SIZE = 144

/** Where the opacity of the one-colour mark of a layered icon comes from. */
internal sealed interface IconTones {
    /** The layer the app ships for themed icons. */
    data object Themed : IconTones

    /** The foreground, a mark of one colour on a transparent ground. */
    data object Plain : IconTones

    /** The colours of both layers, pixel by pixel. */
    sealed interface OfPixels : IconTones {
        /**
         * The opacity of the mark, 0 to 1, where the layers have the colours [background] and [foreground]. [isMarkDark] says
         * whether the mark is drawn in the darker one of the two chosen colours.
         */
        fun opacity(
            background: Int,
            foreground: Int,
            isMarkDark: Boolean,
        ): Float
    }

    /** What differs from the ground, which is [groundColor] or, if that is null, the background layer at the same pixel. */
    class Contrast(
        private val groundColor: FloatArray?,
        private val fullDistance: Float,
    ) : OfPixels {
        override fun opacity(
            background: Int,
            foreground: Int,
            isMarkDark: Boolean,
        ): Float {
            val share = groundDistance(background, foreground, groundColor) / fullDistance
            val step = ((share - CONTRAST_START) / CONTRAST_RANGE).coerceIn(0f, 1f)
            return step * step * (SMOOTH_STEP - 2 * step)
        }
    }

    /** The grey of the picture, stretched from [darkest]..[brightest] to the full range. */
    class Brightness(
        private val darkest: Int,
        private val brightest: Int,
        /** Whether the dark parts are the mark, or null if the chosen colours decide that. */
        private val isInverted: Boolean?,
    ) : OfPixels {
        override fun opacity(
            background: Int,
            foreground: Int,
            isMarkDark: Boolean,
        ): Float {
            val grey = greyOf(background, foreground)
            return when {
                darkest == brightest -> grey / MAX_VALUE
                isInverted ?: isMarkDark -> 1 - stretched(grey, darkest, brightest)
                else -> stretched(grey, darkest, brightest)
            }
        }
    }
}

/** Picks the source of the mark from both layers, given as [TONES_SIZE] x [TONES_SIZE] pictures of the visible part of the icon. */
internal fun iconTonesOf(
    background: IntArray,
    foreground: IntArray,
    hasThemedLayer: Boolean,
): IconTones =
    when {
        hasThemedLayer -> IconTones.Themed
        isPlainMark(foreground) -> IconTones.Plain
        else -> LayerPicture(background, foreground).run { contrast() ?: brightness() }
    }

internal const val CHANNELS = 3
private const val BITS_PER_CHANNEL = 8
private const val RED_SHIFT = 16
private const val ALPHA_SHIFT = 24
private const val CHANNEL_MASK = 0xFF
private const val MAX_VALUE = 255f

private const val SQUIRCLE_POWER = 4
private const val RIM_START = 0.86
private const val RIM_END = 0.98
private const val HALF = 0.5

private const val SOLID_ALPHA = 0.6f
private const val PLAIN_MAX_RIM = 0.35
private const val PLAIN_COLOR_DISTANCE = 0.25f
private const val PLAIN_MAX_OTHER_COLORS = 0.06
private const val PLAIN_MIN_COVERAGE = 0.02
private const val PLAIN_MAX_COVERAGE = 0.75

private const val RIM_COLOR_DISTANCE = 0.3f
private const val FREE_RIM = 0.10
private const val EVEN_RIM = 0.10
private const val UNEVEN_RIM = 0.30
private const val EMPTY_COVERAGE = 0.02
private const val PARTIAL_COVERAGE = 0.6
private const val FULL_COVERAGE = 0.97
private const val FULL_DISTANCE_RANK = 0.98
private const val MIN_FULL_DISTANCE = 0.06f
private const val CONTRAST_START = 0.12f
private const val CONTRAST_RANGE = 0.5f
private const val SMOOTH_STEP = 3
private const val MIN_CONTRAST_COVERAGE = 0.03
private const val MAX_CONTRAST_COVERAGE = 0.6

private const val MIDDLE_GREY = 128
private const val GREY_ROUNDING = 1e-3f

/** The pixels whose centre lies from [start] to [end] of the way to the edge of the squircle that touches all four sides. */
private fun squircleRing(
    start: Double,
    end: Double,
): IntArray {
    fun fromMiddle(position: Int) = (position + HALF) / TONES_SIZE * 2 - 1

    return IntArray(TONES_SIZE * TONES_SIZE) { it }
        .filter {
            val distance = fromMiddle(it % TONES_SIZE).pow(SQUIRCLE_POWER) + fromMiddle(it / TONES_SIZE).pow(SQUIRCLE_POWER)
            distance in start.pow(SQUIRCLE_POWER)..end.pow(SQUIRCLE_POWER)
        }.toIntArray()
}

/** The pixels inside the squircle that touches all four sides. */
internal val inside = squircleRing(0.0, 1.0)
private val rim = squircleRing(RIM_START, RIM_END)

internal fun Int.alpha(): Float = (this ushr ALPHA_SHIFT) / MAX_VALUE

/** The red, green or blue part of this colour over a ground with the value [ground]. */
private fun Int.channelOver(
    ground: Float,
    channel: Int,
): Float {
    val value = (this shr RED_SHIFT - channel * BITS_PER_CHANNEL and CHANNEL_MASK) / MAX_VALUE
    return value * alpha() + ground * (1 - alpha())
}

/** The red, green or blue part of both layers on top of each other. */
internal fun pictureChannel(
    background: Int,
    foreground: Int,
    channel: Int,
): Float = foreground.channelOver(background.channelOver(0f, channel), channel)

private inline fun sumOfChannels(value: (channel: Int) -> Float): Float {
    var sum = 0f
    for (channel in 0 until CHANNELS) sum += value(channel)
    return sum
}

private fun groundDistance(
    background: Int,
    foreground: Int,
    groundColor: FloatArray?,
): Float =
    sqrt(
        sumOfChannels { channel ->
            val ground = if (groundColor == null) background.channelOver(0f, channel) else groundColor[channel]
            val difference = pictureChannel(background, foreground, channel) - ground
            difference * difference
        },
    )

private fun greyOf(
    background: Int,
    foreground: Int,
): Int = floor(sumOfChannels { pictureChannel(background, foreground, it) } / CHANNELS * MAX_VALUE + GREY_ROUNDING).toInt()

private fun stretched(
    grey: Int,
    darkest: Int,
    brightest: Int,
): Float {
    val value = ((grey - darkest) * MAX_VALUE / (brightest - darkest)).roundToInt().toFloat().coerceIn(0f, MAX_VALUE)
    val pushed =
        if (value > MIDDLE_GREY) {
            MAX_VALUE - (1 - (value - MIDDLE_GREY) / MIDDLE_GREY) * (MAX_VALUE - value)
        } else {
            value / MIDDLE_GREY * value
        }
    return pushed / MAX_VALUE
}

private fun rank(
    values: FloatArray,
    share: Double,
): Float = values.sortedArray()[(share * (values.size - 1)).toInt()]

/** Colours as one array of values per channel. */
private class Colors(
    size: Int,
    value: (index: Int, channel: Int) -> Float,
) {
    private val channels = Array(CHANNELS) { channel -> FloatArray(size) { value(it, channel) } }

    val middle = FloatArray(CHANNELS) { rank(channels[it], HALF) }

    /** The share of colours farther than [limit] from [middle]. */
    fun farShare(limit: Float): Double =
        channels.first().indices.count { index -> distanceToMiddle(index) > limit } / channels.first().size.toDouble()

    private fun distanceToMiddle(index: Int): Float =
        sqrt(
            sumOfChannels { channel ->
                val difference = channels[channel][index] - middle[channel]
                difference * difference
            },
        )
}

private fun isPlainMark(foreground: IntArray): Boolean {
    val solid = foreground.filter { it.alpha() > SOLID_ALPHA }
    return solid.isNotEmpty() &&
        inside.map { foreground[it].alpha() }.average() in PLAIN_MIN_COVERAGE..PLAIN_MAX_COVERAGE &&
        rim.map { foreground[it].alpha() }.average() <= PLAIN_MAX_RIM &&
        Colors(solid.size) { index, channel -> (solid[index] or OPAQUE).channelOver(0f, channel) }.farShare(PLAIN_COLOR_DISTANCE) <
        PLAIN_MAX_OTHER_COLORS
}

private const val OPAQUE = CHANNEL_MASK shl ALPHA_SHIFT

/** Both layers on top of each other. */
internal class LayerPicture(
    private val background: IntArray,
    private val foreground: IntArray,
) {
    private val rimColors = Colors(rim.size) { index, channel -> pictureChannel(background[rim[index]], foreground[rim[index]], channel) }
    private val rimUnevenness = rimColors.farShare(RIM_COLOR_DISTANCE)

    fun contrast(): IconTones.Contrast? {
        val coverage = inside.map { foreground[it].alpha() }.average()
        val isRimFree = rim.map { foreground[it].alpha() }.average() < FREE_RIM
        val hasGround = isRimFree || rimUnevenness < UNEVEN_RIM
        val hasGaps = coverage > PARTIAL_COVERAGE && coverage < FULL_COVERAGE
        if (!hasGround || hasGaps) return null
        val groundColor = if (isRimFree && coverage > EMPTY_COVERAGE) null else rimColors.middle
        val distances = FloatArray(inside.size) { groundDistance(background[inside[it]], foreground[inside[it]], groundColor) }
        val fullDistance = rank(distances, FULL_DISTANCE_RANK)
        val contrast = IconTones.Contrast(groundColor, fullDistance)
        return contrast.takeIf { fullDistance >= MIN_FULL_DISTANCE && it.isMark() }
    }

    fun brightness(): IconTones.Brightness {
        val greys = IntArray(background.size) { greyOf(background[it], foreground[it]) }
        val darkest = greys.min()
        val brightest = greys.max()
        if (darkest == brightest) return IconTones.Brightness(darkest, brightest, isInverted = false)
        val isRimBright = rank(FloatArray(rim.size) { stretched(greys[rim[it]], darkest, brightest) }, HALF) > HALF
        return IconTones.Brightness(darkest, brightest, isRimBright.takeIf { rimUnevenness < EVEN_RIM })
    }

    private fun IconTones.Contrast.isMark(): Boolean {
        val coverage = inside.map { opacity(background[it], foreground[it], isMarkDark = false) }.average()
        return coverage > MIN_CONTRAST_COVERAGE && coverage < MAX_CONTRAST_COVERAGE
    }
}
