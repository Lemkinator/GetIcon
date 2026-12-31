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
import de.lemke.geticon.data.FakeIconRenderer
import de.lemke.geticon.data.FakePackageLookup
import de.lemke.geticon.domain.model.IconLook
import de.lemke.geticon.domain.model.IconShape
import de.lemke.geticon.domain.model.IconSource
import de.lemke.geticon.domain.model.IconStyle
import io.kotest.core.spec.style.ShouldSpec
import io.kotest.matchers.shouldBe
import io.mockk.mockk
import java.io.IOException
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.UnconfinedTestDispatcher

@OptIn(ExperimentalCoroutinesApi::class)
class DrawBatchIconUseCaseTest : ShouldSpec(
    {
        val picture = mockk<Bitmap>()
        val bothLooks = listOf(IconLook.AUTOMATIC, IconLook.BRIGHTNESS)
        val style = IconStyle(size = 96, IconShape.CIRCLE, colorEnabled = true, foregroundColor = -1, backgroundColor = 0xFF0381FE.toInt())
        lateinit var icon: FakeAppIcon
        lateinit var drawIcon: DrawBatchIconUseCase

        beforeEach {
            icon = FakeAppIcon(picture).apply { looks = bothLooks }
            val lookup = FakePackageLookup(ApplicationInfo().apply { packageName = "com.a" })
            drawIcon = DrawBatchIconUseCase(lookup, FakeIconRenderer(icon), UnconfinedTestDispatcher())
        }

        should("draw the original icon in the style and name its looks") {
            drawIcon("com.a", style) shouldBe BatchIcon("Example App", picture, bothLooks)
            icon.renders shouldBe listOf(style)
            icon.renderSources shouldBe listOf(IconSource.ORIGINAL)
        }

        should("name only the automatic look without colors") {
            drawIcon("com.a", style.copy(colorEnabled = false)) shouldBe BatchIcon("Example App", picture, listOf(IconLook.AUTOMATIC))
        }

        should("name an app that is gone by its package") {
            drawIcon("com.gone", style) shouldBe BatchIcon("com.gone", picture = null, listOf(IconLook.AUTOMATIC))
        }

        should("return no picture for an icon that cannot be drawn") {
            icon.failure = IOException("test")
            drawIcon("com.a", style) shouldBe BatchIcon("com.a", picture = null, listOf(IconLook.AUTOMATIC))
        }
    },
)
