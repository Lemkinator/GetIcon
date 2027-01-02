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

import android.content.Intent
import android.content.pm.ApplicationInfo
import android.graphics.BlendMode
import android.graphics.Color
import android.graphics.Paint
import android.graphics.drawable.AdaptiveIconDrawable
import android.graphics.drawable.Drawable
import androidx.core.graphics.applyCanvas
import androidx.core.graphics.createBitmap
import androidx.core.graphics.drawable.toDrawable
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
import de.lemke.commonutils.idleMainLooper
import de.lemke.commonutils.startColorOnPrimaryCheck
import de.lemke.geticon.data.AppIcon
import de.lemke.geticon.data.DefaultAppIcon
import de.lemke.geticon.data.IconArtwork
import de.lemke.geticon.data.IconRenderer
import de.lemke.geticon.data.UserSettings
import de.lemke.geticon.data.layeredArtworkOf
import de.lemke.geticon.di.IconRendererModule
import de.lemke.geticon.domain.model.IconShape
import de.lemke.geticon.domain.model.IconSource
import javax.inject.Inject
import kotlinx.coroutines.Dispatchers
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** The icon page with every row it can have. */
@HiltAndroidTest
@RunWith(AndroidJUnit4::class)
@Config(application = HiltTestApplication::class, sdk = [36])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@UninstallModules(IconRendererModule::class)
class IconPageScreenshotTest {
    @get:Rule(order = 0)
    val hiltRule = HiltTestRule(this)

    @BindValue
    @JvmField
    val iconRenderer: IconRenderer = DrawnIconRenderer()

    @Inject
    lateinit var userSettings: UserSettings

    @Before
    fun setUp() {
        hiltRule.inject()
        ApplicationProvider.getApplicationContext<HiltTestApplication>().startColorOnPrimaryCheck()
        userSettings.colorEnabled = true
    }

    @Test
    fun allRows() = capture("icon_all_rows")

    @Test
    @Config(qualifiers = "+night")
    fun allRows_dark() = capture("icon_all_rows_dark")

    @Test
    @Config(qualifiers = "+w891dp-h411dp-land")
    fun allRows_landscape() = capture("icon_all_rows_landscape")

    @Test
    @Config(qualifiers = "+w360dp-h640dp")
    fun allRows_smallScreen() = capture("icon_all_rows_small_screen")

    @Test
    @Config(qualifiers = "+sw800dp-w800dp-h1280dp")
    fun allRows_tablet() = capture("icon_all_rows_tablet")

    @Test
    @Config(qualifiers = "+sw800dp-w1280dp-h800dp-land")
    fun allRows_tabletLandscape() = capture("icon_all_rows_tablet_landscape")

    private fun capture(name: String) {
        val context = ApplicationProvider.getApplicationContext<HiltTestApplication>()
        val appInfo = context.packageManager.getApplicationInfo(context.packageName, 0)
        val intent = Intent(context, IconActivity::class.java).putExtra(IconActivity.KEY_APPLICATION_INFO, appInfo)
        ActivityScenario.launch<IconActivity>(intent).use {
            idleMainLooper()
            onView(isRoot()).captureRoboImage("src/test/screenshots/$name.png")
        }
    }
}

/** Loads ten icons with two looks each for every app. */
internal class DrawnIconRenderer : IconRenderer {
    override val shapes: List<IconShape> = IconShape.entries

    override fun label(applicationInfo: ApplicationInfo): String = "Example App"

    override suspend fun load(
        applicationInfo: ApplicationInfo,
        activityName: String,
        withOthers: Boolean,
    ): AppIcon {
        val original = AdaptiveIconDrawable(Color.RED.toDrawable(), ring(ground = Color.TRANSPARENT, mark = Color.WHITE))
        val homeScreen = AdaptiveIconDrawable(Color.WHITE.toDrawable(), ring(ground = Color.TRANSPARENT, mark = Color.BLUE))
        val themedLayer = ring(ground = Color.BLACK, mark = Color.TRANSPARENT)
        val default = IconSource.Original to layeredArtworkOf(original, themedLayer, DENSITY)
        val others = mapOf<IconSource, () -> IconArtwork?>(IconSource.HomeScreen to { layeredArtworkOf(homeScreen, themedLayer, DENSITY) })
        val alternatives: Map<IconSource, () -> IconArtwork?> =
            (1..ALTERNATIVES).associate { number ->
                val color = Color.HSVToColor(floatArrayOf(number * HUE_STEP, 1f, 0.6f))
                val drawable = AdaptiveIconDrawable(color.toDrawable(), ring(ground = Color.TRANSPARENT, mark = Color.WHITE))
                IconSource.Alternative(number) to { layeredArtworkOf(drawable, themedLayer, DENSITY) }
            }
        return DefaultAppIcon(default, PREVIEW_SIZE, isPlaceholder = false, Dispatchers.Main, others + alternatives)
    }

    private fun ring(
        ground: Int,
        mark: Int,
    ): Drawable =
        createBitmap(LAYER_SIDE, LAYER_SIDE)
            .applyCanvas {
                val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { blendMode = BlendMode.SRC }
                val middle = LAYER_SIDE / 2f
                drawColor(ground)
                drawCircle(middle, middle, LAYER_SIDE / 4f, paint.apply { color = mark })
                drawCircle(middle, middle, LAYER_SIDE / 8f, paint.apply { color = ground })
            }.toDrawable(ApplicationProvider.getApplicationContext<HiltTestApplication>().resources)

    private companion object {
        const val DENSITY = 4f
        const val LAYER_SIDE = 432
        const val PREVIEW_SIZE = 725
        const val ALTERNATIVES = 8
        const val HUE_STEP = 40f
    }
}
