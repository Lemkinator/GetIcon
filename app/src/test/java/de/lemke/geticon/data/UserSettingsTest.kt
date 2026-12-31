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
import android.content.SharedPreferences
import androidx.core.content.edit
import androidx.test.ext.junit.runners.AndroidJUnit4
import de.lemke.commonutils.data.assertDelegatedKeys
import de.lemke.commonutils.freshTestPreferences
import de.lemke.geticon.data.UserSettings.Companion.DEFAULT_BACKGROUND_COLOR
import de.lemke.geticon.data.UserSettings.Companion.DEFAULT_FOREGROUND_COLOR
import de.lemke.geticon.data.UserSettings.Companion.DEFAULT_ICON_SIZE
import de.lemke.geticon.data.UserSettings.Companion.MAX_ICON_SIZE
import de.lemke.geticon.data.UserSettings.Companion.MIN_ICON_SIZE
import de.lemke.geticon.domain.model.IconLook
import de.lemke.geticon.domain.model.IconShape
import de.lemke.geticon.domain.model.IconStyle
import io.kotest.matchers.booleans.shouldBeFalse
import io.kotest.matchers.booleans.shouldBeTrue
import io.kotest.matchers.shouldBe
import io.kotest.property.Arb
import io.kotest.property.arbitrary.int
import io.kotest.property.checkAll
import kotlinx.coroutines.test.runTest
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/** Pins GetIcon's own settings invariants (defaults, clamping, capping, malformed-input fallback) against the real [UserSettings]. */
@RunWith(AndroidJUnit4::class)
@Config(application = Application::class, sdk = [36])
class UserSettingsTest {
    private lateinit var prefs: SharedPreferences
    private lateinit var settings: UserSettings

    private fun reload() = UserSettings(prefs)

    @Before
    fun setUp() {
        prefs = freshTestPreferences()
        settings = UserSettings(prefs)
    }

    @Test
    fun `defaults on fresh store`() {
        settings.iconSize shouldBe DEFAULT_ICON_SIZE
        settings.iconShape shouldBe IconShape.PHONE
        settings.colorEnabled.shouldBeFalse()
        settings.recentForegroundColors shouldBe listOf(DEFAULT_FOREGROUND_COLOR)
        settings.recentBackgroundColors shouldBe listOf(DEFAULT_BACKGROUND_COLOR)
    }

    @Test
    fun `iconSize round-trips a value within range`() {
        val mid = (MIN_ICON_SIZE + MAX_ICON_SIZE) / 2
        settings.iconSize = mid
        reload().iconSize shouldBe mid
    }

    @Test
    fun `iconSize clamps to MIN_ICON_SIZE when written below range`() {
        settings.iconSize = MIN_ICON_SIZE - 1
        settings.iconSize shouldBe MIN_ICON_SIZE
    }

    @Test
    fun `iconSize clamps to MAX_ICON_SIZE when written above range`() {
        settings.iconSize = MAX_ICON_SIZE + 1
        settings.iconSize shouldBe MAX_ICON_SIZE
    }

    @Test
    fun `iconSize persists the clamped value rather than the raw write`() {
        settings.iconSize = MAX_ICON_SIZE + 500
        prefs.getInt("iconSize", -1) shouldBe MAX_ICON_SIZE
    }

    @Test
    fun `iconSize round-trips any value within range`() =
        runTest {
            checkAll(Arb.int(MIN_ICON_SIZE..MAX_ICON_SIZE)) { value ->
                settings.iconSize = value
                settings.iconSize shouldBe value
            }
        }

    @Test
    fun `iconSize clamps any value below range to MIN_ICON_SIZE`() =
        runTest {
            checkAll(Arb.int(Int.MIN_VALUE until MIN_ICON_SIZE)) { value ->
                settings.iconSize = value
                settings.iconSize shouldBe MIN_ICON_SIZE
            }
        }

    @Test
    fun `iconSize clamps any value above range to MAX_ICON_SIZE`() =
        runTest {
            val firstValueAboveRange = MAX_ICON_SIZE + 1
            checkAll(Arb.int(firstValueAboveRange..Int.MAX_VALUE)) { value ->
                settings.iconSize = value
                settings.iconSize shouldBe MAX_ICON_SIZE
            }
        }

    @Test
    fun `iconShape round-trips every shape`() {
        IconShape.entries.forEach { shape ->
            settings.iconShape = shape
            reload().iconShape shouldBe shape
        }
        prefs.getString("iconShape", null) shouldBe "squircle"
    }

    @Test
    fun `iconShape follows the old mask choice until a known shape is stored`() {
        prefs.edit { putBoolean("maskEnabled", false) }
        settings.iconShape shouldBe IconShape.SQUARE
        prefs.edit { putString("iconShape", "nonsense") }
        settings.iconShape shouldBe IconShape.SQUARE
        prefs.edit { putBoolean("maskEnabled", true) }
        settings.iconShape shouldBe IconShape.PHONE
        prefs.edit { putString("iconShape", "circle") }
        settings.iconShape shouldBe IconShape.CIRCLE
        prefs.edit { putBoolean("maskEnabled", false) }
        settings.iconShape shouldBe IconShape.CIRCLE
    }

    @Test
    fun `colorEnabled round-trips true`() {
        settings.colorEnabled = true
        reload().colorEnabled.shouldBeTrue()
    }

    @Test
    fun `recentForegroundColors round-trips`() {
        val colors = listOf(0xFF0000FF.toInt(), 0xFF00FF00.toInt())
        settings.recentForegroundColors = colors
        reload().recentForegroundColors shouldBe colors
    }

    @Test
    fun `recentForegroundColors persists the capped value rather than the raw write`() {
        val colors = (1..7).map { 0xFF000000.toInt() + it }
        settings.recentForegroundColors = colors
        prefs.getString("recentForegroundColors", null) shouldBe "-16777215,-16777214,-16777213,-16777212,-16777211,-16777210"
    }

    @Test
    fun `recentBackgroundColors round-trips`() {
        val colors = listOf(0xFFFF0000.toInt(), 0xFF0000FF.toInt())
        settings.recentBackgroundColors = colors
        reload().recentBackgroundColors shouldBe colors
    }

    @Test
    fun `recentBackgroundColors persists the capped value rather than the raw write`() {
        val colors = (1..7).map { 0xFF000000.toInt() + it }
        settings.recentBackgroundColors = colors
        prefs.getString("recentBackgroundColors", null) shouldBe "-16777215,-16777214,-16777213,-16777212,-16777211,-16777210"
    }

    @Test
    fun `iconStyle of a fresh store holds the defaults`() {
        settings.iconStyle shouldBe IconStyle(512, IconShape.PHONE, false, -1, 0xFF0381FE.toInt(), IconLook.AUTOMATIC)
    }

    @Test
    fun `iconStyle holds the stored values`() {
        settings.iconSize = 256
        settings.iconShape = IconShape.CIRCLE
        settings.colorEnabled = true
        settings.recentForegroundColors = listOf(0xFFFF0000.toInt(), -1)
        settings.recentBackgroundColors = listOf(0xFF000000.toInt(), -1)
        reload().iconStyle shouldBe IconStyle(256, IconShape.CIRCLE, true, 0xFFFF0000.toInt(), 0xFF000000.toInt())
    }

    @Test
    fun `delegated keys are pinned`() {
        assertDelegatedKeys(
            UserSettings::class.java,
            setOf(
                "iconSize",
                "iconShape",
                "maskEnabled",
                "colorEnabled",
                "recentForegroundColors",
                "recentBackgroundColors",
                "unfinishedExport",
            ),
        )
    }
}
