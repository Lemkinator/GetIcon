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

package de.lemke.geticon

import android.content.Context
import androidx.appcompat.view.ContextThemeWrapper
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.google.android.material.color.MaterialColors
import dagger.hilt.android.testing.HiltTestApplication
import de.lemke.commonutils.HiltTestRule
import io.kotest.matchers.shouldBe
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import androidx.appcompat.R as appcompatR

@RunWith(AndroidJUnit4::class)
@Config(application = HiltTestApplication::class, sdk = [36])
class AppColorsTest {
    @get:Rule
    val closeTestResources = HiltTestRule.closeResourcesRule()

    private val context = ApplicationProvider.getApplicationContext<Context>()

    @Test
    fun lightTheme_usesBerry() {
        primaryColor() shouldBe 0xFF94517F.toInt()
        context.getColor(R.color.primary_color) shouldBe 0xFF94517F.toInt()
    }

    @Test
    @Config(qualifiers = "+night")
    fun darkTheme_usesLightBerry_andLauncherIconKeepsBerry() {
        primaryColor() shouldBe 0xFFD49BC4.toInt()
        context.getColor(R.color.primary_color) shouldBe 0xFF94517F.toInt()
    }

    private fun primaryColor() =
        MaterialColors.getColor(
            ContextThemeWrapper(context, context.applicationInfo.theme),
            appcompatR.attr.colorPrimary,
            "The theme has no colorPrimary",
        )
}
