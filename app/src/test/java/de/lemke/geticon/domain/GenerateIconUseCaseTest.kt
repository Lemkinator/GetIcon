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

package de.lemke.geticon.domain

import android.content.pm.ApplicationInfo
import android.graphics.Bitmap
import de.lemke.geticon.data.FakeAppIcon
import de.lemke.geticon.domain.model.IconShape
import de.lemke.geticon.domain.model.IconSource
import de.lemke.geticon.domain.model.IconStyle
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.core.spec.style.ShouldSpec
import io.kotest.matchers.shouldBe
import io.mockk.mockk
import java.io.IOException

class GenerateIconUseCaseTest : ShouldSpec(
    {
        val bitmap = mockk<Bitmap>()
        val app = ApplicationInfo().apply { packageName = "com.example.app" }
        val style = IconStyle(size = 256, shape = IconShape.PHONE, colorEnabled = false, foregroundColor = -1, backgroundColor = -16547330)
        val generateIcon = GenerateIconUseCase

        should("return the rendered icon with its export file name") {
            val icon = FakeAppIcon(bitmap, preview = mockk())
            generateIcon(app, icon, IconSource.Original, style) shouldBe
                GeneratedIcon(bitmap, "com.example.app_mask", isPlaceholder = false)
            icon.renders shouldBe listOf(style)
        }

        mapOf(
            IconShape.PHONE to "mask",
            IconShape.CIRCLE to "circle",
            IconShape.ROUNDED to "rounded",
            IconShape.SQUARE to "default",
            IconShape.SQUIRCLE to "squircle",
        ).forEach { (shape, suffix) ->
            should("name the export file of the shape $shape with $suffix") {
                val named = style.copy(shape = shape)
                generateIcon(app, FakeAppIcon(bitmap), IconSource.Original, named).fileName shouldBe "com.example.app_$suffix"
                generateIcon(app, FakeAppIcon(bitmap), IconSource.Original, named.copy(colorEnabled = true)).fileName shouldBe
                    "com.example.app_${suffix}_mono"
            }
        }

        should("mark the home screen icon at the end of the file name") {
            val icon = FakeAppIcon(bitmap)
            generateIcon(app, icon, IconSource.HomeScreen, style).fileName shouldBe "com.example.app_mask_home"
            generateIcon(app, icon, IconSource.HomeScreen, style.copy(colorEnabled = true)).fileName shouldBe
                "com.example.app_mask_mono_home"
            icon.renderSources shouldBe listOf(IconSource.HomeScreen, IconSource.HomeScreen)
        }

        should("name the round icon and the other icons of an app at the end of the file name") {
            generateIcon(app, FakeAppIcon(bitmap), IconSource.Round, style).fileName shouldBe "com.example.app_mask_round"
            generateIcon(app, FakeAppIcon(bitmap), IconSource.Current(12), style).fileName shouldBe "com.example.app_mask_icon12"
            generateIcon(app, FakeAppIcon(bitmap), IconSource.Alternative(12), style).fileName shouldBe "com.example.app_mask_icon12"
        }

        should("mark the picture of an icon that did not load") {
            val icon = FakeAppIcon(bitmap).apply { isPlaceholder = true }
            generateIcon(app, icon, IconSource.Original, style).isPlaceholder shouldBe true
        }

        should("propagate a render failure") {
            val icon = FakeAppIcon(bitmap).apply { failure = IOException("render failed") }
            shouldThrow<IOException> { generateIcon(app, icon, IconSource.Original, style) }.message shouldBe "render failed"
        }
    },
)
