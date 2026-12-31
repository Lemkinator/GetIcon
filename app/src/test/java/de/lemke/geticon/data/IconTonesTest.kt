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

import io.kotest.assertions.withClue
import io.kotest.core.spec.style.ShouldSpec
import io.kotest.matchers.floats.plusOrMinus
import io.kotest.matchers.shouldBe

class IconTonesTest : ShouldSpec(
    {
        context("source of the mark") {
            should("take the themed layer of any icon that has one") {
                iconTonesOf(layer(RED), layer(WHITE, MARK), hasThemedLayer = true) shouldBe IconTones.Themed
            }

            should("take a foreground that is a mark of one color") {
                iconTonesOf(layer(RED), layer(WHITE, MARK), hasThemedLayer = false) shouldBe IconTones.Plain
            }
        }

        context("contrast") {
            should("leave out a hole in the color of the ground") {
                val foreground = layer(WHITE, HOLE, layer(RED, MARK))
                contrast(layer(WHITE), foreground) shouldBeOpacity listOf(0f, 1f, 0f, 0f)
            }

            should("find the mark in the background of an empty foreground") {
                contrast(layer(RED, MARK, layer(WHITE)), layer(CLEAR)) shouldBeOpacity listOf(0f, 1f, 1f, 0f)
            }

            should("find a half transparent mark") {
                contrast(layer(RED), layer(0x80FFFFFF.toInt(), MARK)) shouldBeOpacity listOf(0f, 1f, 1f, 0f)
            }

            should("find a mark of two colors") {
                val foreground = layer(BLACK, Box(72, 36, 108, 108), layer(WHITE, MARK))
                contrast(layer(RED), foreground) shouldBeOpacity listOf(0f, 1f, 1f, 0f)
            }

            should("find a mark in a foreground that fills the icon") {
                contrast(layer(RED), layer(WHITE, MARK, layer(RED))) shouldBeOpacity listOf(0f, 1f, 1f, 0f)
            }

            should("find the background inside a frame") {
                contrast(layer(RED), layer(CLEAR, FRAME, layer(WHITE))) shouldBeOpacity listOf(0f, 1f, 1f, 0f)
            }
        }

        context("brightness") {
            should("follow the chosen colors when the rim has no single color") {
                val foreground = layer(WHITE, Box(72, 0, 144, 144), layer(BLACK))
                brightness(layer(RED), foreground) shouldBeOpacity listOf(0f, 0f, 1f, 1f)
                brightness(layer(RED), foreground, isMarkDark = true) shouldBeOpacity listOf(1f, 1f, 0f, 0f)
            }

            should("draw an icon of one color evenly") {
                brightness(layer(RED), layer(RED)) shouldBeOpacity listOf(0.333f, 0.333f, 0.333f, 0.333f)
            }

            should("keep a tiny mark") {
                brightness(layer(RED), layer(WHITE, Box(68, 68, 76, 76))) shouldBeOpacity listOf(0f, 0f, 1f, 0f)
            }

            should("keep a tiny mark in a foreground that fills the icon") {
                brightness(layer(RED), layer(WHITE, Box(70, 70, 74, 74), layer(RED))) shouldBeOpacity listOf(0f, 0f, 1f, 0f)
            }

            should("keep a small mark in a foreground that fills the icon") {
                brightness(layer(RED), layer(WHITE, Box(61, 61, 83, 83), layer(RED))) shouldBeOpacity listOf(0f, 0f, 1f, 0f)
            }

            should("keep a mark that covers most of the icon") {
                brightness(layer(CLEAR), layer(WHITE, Box(16, 16, 128, 128), layer(RED))) shouldBeOpacity listOf(0f, 1f, 1f, 0f)
            }

            should("keep a mark that hardly differs from its ground") {
                brightness(layer(CLEAR), layer(0xFFF50000.toInt(), MARK, layer(RED))) shouldBeOpacity listOf(0f, 1f, 1f, 0f)
            }

            should("draw the dark parts of a picture on a bright ground, whatever the chosen colors") {
                val foreground = layer(BLACK, Box(72, 14, 130, 130), layer(RED, Box(14, 14, 130, 130)))
                listOf(false, true).forEach { isMarkDark ->
                    brightness(layer(WHITE), foreground, isMarkDark) shouldBeOpacity listOf(0f, 0.779f, 1f, 0f)
                }
            }

            should("stay in the range for a color outside the analyzed ones") {
                val tones = iconTonesOf(layer(CLEAR), layer(0xFFF50000.toInt(), MARK, layer(RED)), hasThemedLayer = false)
                (tones as IconTones.Brightness).opacity(CLEAR, WHITE, isMarkDark = false) shouldBe 0f
                tones.opacity(CLEAR, BLACK, isMarkDark = false) shouldBe 1f
            }
        }
    },
)

internal const val WHITE = 0xFFFFFFFF.toInt()
internal const val BLACK = 0xFF000000.toInt()
internal const val RED = 0xFFFF0000.toInt()
internal const val CLEAR = 0
internal val ALL = Box(0, 0, 144, 144)
internal val MARK = Box(36, 36, 108, 108)
internal val HOLE = Box(60, 60, 84, 84)
internal val FRAME = Box(24, 24, 120, 120)
private val points = listOf(4, 40, 72, 140).map { x -> 72 * 144 + x }

internal data class Box(
    val left: Int,
    val top: Int,
    val right: Int,
    val bottom: Int,
)

internal fun layer(
    color: Int,
    box: Box = ALL,
    base: IntArray = IntArray(144 * 144),
): IntArray =
    base.copyOf().also { pixels ->
        for (y in box.top until box.bottom) pixels.fill(color, y * 144 + box.left, y * 144 + box.right)
    }

private fun contrast(
    background: IntArray,
    foreground: IntArray,
): List<Float> = (iconTonesOf(background, foreground, hasThemedLayer = false) as IconTones.Contrast).at(background, foreground, false)

private fun brightness(
    background: IntArray,
    foreground: IntArray,
    isMarkDark: Boolean = false,
): List<Float> {
    val tones = iconTonesOf(background, foreground, hasThemedLayer = false) as IconTones.Brightness
    return tones.at(background, foreground, isMarkDark)
}

private fun IconTones.OfPixels.at(
    background: IntArray,
    foreground: IntArray,
    isMarkDark: Boolean,
): List<Float> = points.map { opacity(background[it], foreground[it], isMarkDark) }

private infix fun List<Float>.shouldBeOpacity(expected: List<Float>) {
    withClue(this) { zip(expected).forEach { (actual, value) -> actual shouldBe (value plusOrMinus 0.005f) } }
}
