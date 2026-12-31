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

import android.app.Application
import androidx.test.ext.junit.runners.AndroidJUnit4
import de.lemke.geticon.domain.model.IconShape
import de.lemke.geticon.domain.model.IconShape.CIRCLE
import de.lemke.geticon.domain.model.IconShape.PHONE
import de.lemke.geticon.domain.model.IconShape.ROUNDED
import de.lemke.geticon.domain.model.IconShape.SQUARE
import de.lemke.geticon.domain.model.IconShape.SQUIRCLE
import io.kotest.matchers.shouldBe
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(AndroidJUnit4::class)
@Config(application = Application::class, sdk = [36])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class IconOutlinesTest {
    private fun offeredOnPhoneWith(shape: IconShape) = offeredShapes(shape.outline())

    @Test
    fun `a phone with round icons offers no circle`() {
        offeredOnPhoneWith(CIRCLE) shouldBe listOf(PHONE, ROUNDED, SQUARE, SQUIRCLE)
    }

    @Test
    fun `a phone with the shape of One UI offers no squircle`() {
        offeredOnPhoneWith(SQUIRCLE) shouldBe listOf(PHONE, CIRCLE, ROUNDED, SQUARE)
    }

    @Test
    fun `a phone with another shape offers all five`() {
        offeredOnPhoneWith(SQUARE) shouldBe listOf(PHONE, CIRCLE, ROUNDED, SQUARE, SQUIRCLE)
    }
}
