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

import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import androidx.test.espresso.Espresso.onView
import androidx.test.espresso.matcher.ViewMatchers.isRoot
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.github.takahirom.roborazzi.captureRoboImage
import dagger.hilt.android.testing.BindValue
import dagger.hilt.android.testing.HiltAndroidTest
import dagger.hilt.android.testing.HiltTestApplication
import dagger.hilt.android.testing.UninstallModules
import de.lemke.commonutils.HiltTestRule
import de.lemke.commonutils.di.DefaultDispatcher
import de.lemke.commonutils.di.IoDispatcher
import de.lemke.commonutils.idleMainLooper
import de.lemke.commonutils.startColorOnPrimaryCheck
import de.lemke.geticon.data.AppIcon
import de.lemke.geticon.data.DefaultApkImporter
import de.lemke.geticon.data.DefaultIconRenderer
import de.lemke.geticon.data.IconRenderer
import de.lemke.geticon.data.OriginalIconLoader
import de.lemke.geticon.data.UserSettings
import de.lemke.geticon.di.AppCoroutinesModule
import de.lemke.geticon.di.IconRendererModule
import de.lemke.geticon.domain.model.IconShape
import javax.inject.Inject
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@HiltAndroidTest
@RunWith(AndroidJUnit4::class)
@Config(application = HiltTestApplication::class, sdk = [36])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@UninstallModules(AppCoroutinesModule::class, IconRendererModule::class)
class IconActivityScreenshotTest {
    @get:Rule(order = 0)
    val hiltRule = HiltTestRule(this)

    @BindValue
    @IoDispatcher
    @JvmField
    val ioDispatcher: CoroutineDispatcher = Dispatchers.Main

    @BindValue
    @DefaultDispatcher
    @JvmField
    val defaultDispatcher: CoroutineDispatcher = Dispatchers.Main

    @BindValue
    @JvmField
    val iconRenderer: IconRenderer = FirstIconRenderer()

    @Inject
    lateinit var userSettings: UserSettings

    @Before
    fun resetSettings() {
        hiltRule.inject()
        ApplicationProvider.getApplicationContext<HiltTestApplication>().startColorOnPrimaryCheck()
    }

    private fun captureIconScreenshot(fileName: String) {
        val context = ApplicationProvider.getApplicationContext<HiltTestApplication>()
        val appInfo = context.packageManager.getApplicationInfo(context.packageName, 0)
        val intent = Intent(context, IconActivity::class.java).putExtra(IconActivity.KEY_APPLICATION_INFO, appInfo)
        ActivityScenario.launch<IconActivity>(intent).use {
            idleMainLooper()
            onView(isRoot()).captureRoboImage(fileName)
        }
    }

    @Test
    fun iconActivity_default() {
        captureIconScreenshot("src/test/screenshots/icon_default.png")
    }

    @Test
    fun iconActivity_shapeSquare() {
        userSettings.iconShape = IconShape.SQUARE
        captureIconScreenshot("src/test/screenshots/icon_shape_square.png")
    }

    @Test
    fun iconActivity_shapeCircle() {
        userSettings.iconShape = IconShape.CIRCLE
        captureIconScreenshot("src/test/screenshots/icon_shape_circle.png")
    }

    @Test
    @Config(qualifiers = "+w360dp-h640dp")
    fun iconActivity_smallScreen() {
        userSettings.colorEnabled = true
        captureIconScreenshot("src/test/screenshots/icon_small_screen.png")
    }

    @Test
    @Config(qualifiers = "+sw800dp-w1280dp-h800dp-land-night")
    fun iconActivity_tabletLandscape_dark() {
        userSettings.colorEnabled = true
        captureIconScreenshot("src/test/screenshots/icon_tablet_landscape_dark.png")
    }

    @Test
    fun iconActivity_colorEnabled() {
        userSettings.colorEnabled = true
        captureIconScreenshot("src/test/screenshots/icon_color_enabled.png")
    }

    @Test
    fun iconActivity_sizeSmall() {
        userSettings.iconSize = UserSettings.MIN_ICON_SIZE
        captureIconScreenshot("src/test/screenshots/icon_size_small.png")
    }

    @Test
    @Config(qualifiers = "+night")
    fun iconActivity_default_dark() {
        captureIconScreenshot("src/test/screenshots/icon_default_dark.png")
    }

    @Test
    @Config(qualifiers = "+night")
    fun iconActivity_shapeSquare_dark() {
        userSettings.iconShape = IconShape.SQUARE
        captureIconScreenshot("src/test/screenshots/icon_shape_square_dark.png")
    }

    @Test
    @Config(qualifiers = "+night")
    fun iconActivity_colorEnabled_dark() {
        userSettings.colorEnabled = true
        captureIconScreenshot("src/test/screenshots/icon_color_enabled_dark.png")
    }

    @Test
    @Config(qualifiers = "+night")
    fun iconActivity_sizeSmall_dark() {
        userSettings.iconSize = UserSettings.MIN_ICON_SIZE
        captureIconScreenshot("src/test/screenshots/icon_size_small_dark.png")
    }

    @Test
    @Config(qualifiers = "+w891dp-h411dp-land")
    fun iconActivity_landscape() {
        captureIconScreenshot("src/test/screenshots/icon_landscape.png")
    }

    @Test
    @Config(qualifiers = "+w891dp-h411dp-land-night")
    fun iconActivity_landscape_dark() {
        captureIconScreenshot("src/test/screenshots/icon_landscape_dark.png")
    }
}

/** Loads only the first icon of an app: the debug app has others, which come from its libraries and tests. */
private class FirstIconRenderer(
    private val renderer: IconRenderer = rendererOf(ApplicationProvider.getApplicationContext()),
) : IconRenderer by renderer {
    override suspend fun load(
        applicationInfo: ApplicationInfo,
        activityName: String,
        withOthers: Boolean,
    ): AppIcon = renderer.load(applicationInfo, activityName, withOthers = false)

    private companion object {
        fun rendererOf(context: Context) =
            DefaultIconRenderer(context, OriginalIconLoader(context), DefaultApkImporter(context), Dispatchers.Main)
    }
}
