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
import de.lemke.geticon.domain.model.IconLook.AUTOMATIC
import de.lemke.geticon.domain.model.IconLook.BRIGHTNESS
import de.lemke.geticon.domain.model.IconLook.CONTRAST
import io.kotest.core.spec.style.ShouldSpec
import io.kotest.matchers.shouldBe
import io.kotest.matchers.types.shouldBeInstanceOf

class IconLooksTest : ShouldSpec(
    {
        should("offer one look for an icon without a themed layer") {
            looks(layer(RED), layer(WHITE, MARK)) shouldBe listOf(AUTOMATIC)
            looks(layer(WHITE), layer(WHITE, HOLE, layer(RED, MARK))) shouldBe listOf(AUTOMATIC)
            looks(layer(RED, MARK, layer(WHITE)), layer(CLEAR)) shouldBe listOf(AUTOMATIC)
            looks(layer(RED), layer(WHITE, Box(72, 0, 144, 144), layer(BLACK))) shouldBe listOf(AUTOMATIC)
            looks(layer(RED), layer(RED)) shouldBe listOf(AUTOMATIC)
        }

        should("offer one look for a themed layer like the mark") {
            looks(layer(RED), layer(WHITE, MARK), layer(BLACK, MARK)) shouldBe listOf(AUTOMATIC)
        }

        should("offer the mark of an icon with a reversed themed layer") {
            looks(layer(RED), layer(WHITE, MARK), layer(CLEAR, MARK, layer(BLACK))) shouldBe listOf(AUTOMATIC, CONTRAST)
        }

        should("leave out a look that differs from a small themed layer only in size") {
            looks(layer(WHITE, Box(72, 0, 144, 144), layer(BLACK)), layer(CLEAR), layer(BLACK, HOLE)) shouldBe listOf(AUTOMATIC)
        }

        should("offer the brightness of a mark with two tones") {
            val corner = layer(WHITE, Box(24, 24, 48, 120), layer(WHITE, Box(24, 24, 120, 48), layer(0xFFFF8000.toInt(), FRAME)))
            looks(layer(0xFF101820.toInt()), corner, layer(BLACK, HOLE)) shouldBe listOf(AUTOMATIC, BRIGHTNESS)
        }

        should("offer a mark that hardly differs from its ground") {
            looks(layer(RED), layer(0xFFE00000.toInt(), MARK), layer(CLEAR, MARK, layer(BLACK))) shouldBe listOf(AUTOMATIC, CONTRAST)
        }

        should("offer the mark of an icon whose themed layer is nearly empty") {
            looks(layer(RED), layer(WHITE, MARK), layer(BLACK, Box(70, 70, 74, 74))) shouldBe listOf(AUTOMATIC, CONTRAST)
        }

        should("leave out a look that loses most of the drawing") {
            val stripes = (0 until 144 step 24).fold(layer(WHITE)) { picture, x -> layer(BLACK, Box(x, 0, x + 12, 144), picture) }
            looks(stripes, layer(RED, MARK), layer(BLACK, HOLE)) shouldBe listOf(AUTOMATIC, BRIGHTNESS)
        }

        should("leave out a look that is nearly empty or nearly full") {
            looks(layer(RED), layer(WHITE, Box(70, 70, 74, 74)), layer(BLACK, MARK)) shouldBe listOf(AUTOMATIC)
            looks(layer(WHITE), layer(BLACK, Box(0, 20, 14, 124), layer(WHITE)), layer(BLACK, MARK)) shouldBe listOf(AUTOMATIC)
        }

        should("take each look from its own source") {
            val tones = iconLooksOf(layer(RED), layer(WHITE, MARK), layer(CLEAR, MARK, layer(BLACK)))
            tones.getValue(AUTOMATIC) shouldBe IconTones.Themed
            tones.getValue(CONTRAST).shouldBeInstanceOf<IconTones.Contrast>()
        }
    },
)

private fun looks(
    background: IntArray,
    foreground: IntArray,
    themedLayer: IntArray? = null,
): List<IconLook> = iconLooksOf(background, foreground, themedLayer).keys.toList()
