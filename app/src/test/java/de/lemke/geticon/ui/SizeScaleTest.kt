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

import io.kotest.assertions.withClue
import io.kotest.core.spec.style.ShouldSpec
import io.kotest.matchers.shouldBe

class SizeScaleTest : ShouldSpec(
    {
        val positions = mapOf(16 to 0, 48 to 264, 192 to 597, 200 to 607, 300 to 705, 512 to 833, 1024 to 1000)

        should("give each size its position and each position its size") {
            for ((size, position) in positions) {
                withClue("size $size") {
                    SizeScale.positionOf(size) shouldBe position
                    SizeScale.sizeAt(position) shouldBe size
                }
            }
        }

        should("catch within 15 positions of a common size") {
            listOf(582, 597, 612).map(SizeScale::snap) shouldBe listOf(597, 597, 597)
            listOf(581, 613).map(SizeScale::snap) shouldBe listOf(581, 613)
            listOf(264, 833, 990).map(SizeScale::snap) shouldBe listOf(264, 833, 1000)
            SizeScale.snap(0) shouldBe 0
        }

        should("step from any size to the next common one") {
            listOf(16, 48, 200, 1023, 1024).map(SizeScale::nextAbove) shouldBe listOf(48, 192, 512, 1024, 1024)
            listOf(16, 48, 200, 192, 1024).map(SizeScale::nextBelow) shouldBe listOf(16, 16, 192, 48, 512)
        }
    },
)
