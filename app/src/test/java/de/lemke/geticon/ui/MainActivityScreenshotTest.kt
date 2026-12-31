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

import android.app.Application
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ApplicationInfo
import android.content.pm.PackageInfo
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.drawable.BitmapDrawable
import android.view.ViewGroup
import android.widget.EditText
import androidx.annotation.DrawableRes
import androidx.appcompat.content.res.AppCompatResources
import androidx.core.graphics.createBitmap
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import androidx.test.espresso.Espresso.onView
import androidx.test.espresso.action.ViewActions.replaceText
import androidx.test.espresso.matcher.ViewMatchers.isRoot
import androidx.test.espresso.matcher.ViewMatchers.withId
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.github.takahirom.roborazzi.captureRoboImage
import dagger.hilt.android.testing.BindValue
import dagger.hilt.android.testing.HiltAndroidTest
import dagger.hilt.android.testing.HiltTestApplication
import dagger.hilt.android.testing.UninstallModules
import de.lemke.commonutils.HiltTestRule
import de.lemke.commonutils.SynchronousLottieRule
import de.lemke.commonutils.bypassOobe
import de.lemke.commonutils.data.SettingsRepository
import de.lemke.commonutils.idleMainLooper
import de.lemke.commonutils.pinLottieAnimations
import de.lemke.commonutils.startColorOnPrimaryCheck
import de.lemke.commonutils.tapHomeSearchPill
import de.lemke.geticon.R
import de.lemke.geticon.di.ClockModule
import java.time.Clock
import java.time.Instant
import java.time.ZoneOffset
import javax.inject.Inject
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.fakes.RoboMenuItem
import androidx.appcompat.R as appcompatR
import dev.oneuiproject.oneui.R as ouiR

// sdk = [36]: Robolectric's SDK 37 shadows lack InputManager.getInstance().
@HiltAndroidTest
@RunWith(AndroidJUnit4::class)
@Config(application = HiltTestApplication::class, sdk = [36])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@UninstallModules(ClockModule::class)
class MainActivityScreenshotTest {
    @get:Rule(order = 0)
    val hiltRule = HiltTestRule(this)

    @get:Rule(order = 1)
    val synchronousLottie = SynchronousLottieRule()

    @BindValue
    @JvmField
    val clock: Clock =
        Clock.fixed(
            Instant.parse(if ("night" in RuntimeEnvironment.getQualifiers().split("-")) "2026-12-30T22:00:00Z" else "2026-12-30T12:00:00Z"),
            ZoneOffset.UTC,
        )

    @Inject
    lateinit var settings: SettingsRepository

    @Before
    fun setup() {
        hiltRule.inject()
        ApplicationProvider.getApplicationContext<HiltTestApplication>().startColorOnPrimaryCheck()
        settings.bypassOobe()
        installFakeApps()
    }

    @Test
    fun mainActivity_default() = capture("main_default")

    @Test
    @Config(qualifiers = "+night")
    fun mainActivity_default_dark() = capture("main_default_dark")

    @Test
    @Config(qualifiers = "+sw600dp-w960dp-h600dp-land")
    fun mainActivity_tablet() = capture("main_tablet")

    @Test
    @Config(qualifiers = "+sw600dp-w960dp-h600dp-land-night")
    fun mainActivity_tablet_dark() = capture("main_tablet_dark")

    @Test
    fun mainActivity_search() = capture("main_search") { search("cl") }

    @Test
    @Config(qualifiers = "+night")
    fun mainActivity_search_dark() = capture("main_search_dark") { search("cl") }

    @Test
    fun mainActivity_searchEmpty() = capture("main_search_empty") { search("no such app") }

    @Test
    @Config(qualifiers = "+night")
    fun mainActivity_searchEmpty_dark() = capture("main_search_empty_dark") { search("no such app") }

    @Test
    fun mainActivity_selection() = capture("main_selection") { selectTwoApps() }

    @Test
    @Config(qualifiers = "+night")
    fun mainActivity_selection_dark() = capture("main_selection_dark") { selectTwoApps() }

    private fun capture(
        name: String,
        prepare: ActivityScenario<MainActivity>.() -> Unit = {},
    ) {
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            idleMainLooper()
            scenario.prepare()
            onView(isRoot()).captureRoboImage("src/test/screenshots/$name.png")
        }
    }

    private fun ActivityScenario<MainActivity>.search(query: String) {
        onActivity { it.tapHomeSearchPill() }
        onView(withId(appcompatR.id.search_src_text)).perform(replaceText(query))
        idleMainLooper()
        onActivity { activity ->
            activity.findViewById<EditText>(appcompatR.id.search_src_text).isCursorVisible = false
            activity.findViewById<ViewGroup>(R.id.noEntryView).pinLottieAnimations()
        }
        idleMainLooper()
    }

    private fun ActivityScenario<MainActivity>.selectTwoApps() {
        onActivity { it.onNavigationItemSelected(RoboMenuItem(R.id.select_apps_dest)) }
        idleMainLooper()
        repeat(2) { position ->
            onActivity { it.findViewById<ViewGroup>(R.id.appPicker).getChildAt(position).performClick() }
            idleMainLooper()
        }
        // The check marks fade in on the render thread, which stands still here.
        onActivity { it.window.decorView.jumpDrawablesToCurrentState() }
    }

    private data class FakeApp(val label: String, val packageName: String, val bgColor: Int, val iconRes: Int)

    companion object {
        private const val ICON_SIZE = 192

        private val FAKE_APPS =
            listOf(
                FakeApp("OneURL", "de.lemke.oneurl", 0xFF8766C5.toInt(), ouiR.drawable.ic_oui_open_split_view),
                FakeApp("Sudoku", "de.lemke.sudoku", 0xFFCF7200.toInt(), ouiR.drawable.ic_oui_list_grid),
                FakeApp("NAKBuch", "de.lemke.nakbuch", 0xFF6F9DD1.toInt(), ouiR.drawable.ic_oui_audio_outline),
                FakeApp("OneUI Sample", "de.lemke.oneui.sample", 0xFF0381FE.toInt(), ouiR.drawable.ic_oui_labs_outline),
                FakeApp("WhatZap", "com.whatzap.android", 0xFF25D366.toInt(), ouiR.drawable.ic_oui_message_outline),
                FakeApp("Faceplant", "io.faceplant.app", 0xFF1877F2.toInt(), ouiR.drawable.ic_oui_biometric_type_face),
                FakeApp("Instasham", "co.instasham", 0xFFC13584.toInt(), ouiR.drawable.ic_oui_image),
                FakeApp("SnackChat", "com.snackchat.android", 0xFFD1BB15.toInt(), ouiR.drawable.ic_oui_creatures_outline),
                FakeApp("Xitter", "com.xitter.android", 0xFF050505.toInt(), ouiR.drawable.ic_oui_share),
                FakeApp("LinkedOut", "com.linkedout.droid", 0xFF0A66C2.toInt(), ouiR.drawable.ic_oui_contact_outline),
                FakeApp("YouToob", "com.youtoob.android", 0xFFFF0000.toInt(), ouiR.drawable.ic_oui_control_play_circle_filled),
                FakeApp("Glitch", "tv.glitch.android", 0xFF9146FF.toInt(), ouiR.drawable.ic_oui_game),
                FakeApp("Spotifly", "com.spotifly.music", 0xFF1DB954.toInt(), ouiR.drawable.ic_oui_sound_outline),
                FakeApp("HomeResist", "io.homeresist.companion", 0xFF38B2D8.toInt(), ouiR.drawable.ic_oui_home_outline),
                FakeApp("Clod", "com.clod.ai", 0xFFD97C4B.toInt(), ouiR.drawable.ic_oui_message_bot),
                FakeApp("Calculator", "com.android.calculator2", 0xFF4CAF50.toInt(), ouiR.drawable.ic_oui_calculation),
                FakeApp("Files", "com.android.documentsui", 0xFFFF9800.toInt(), ouiR.drawable.ic_oui_file_type_folder),
                FakeApp("Camera", "com.android.camera2", 0xFF212121.toInt(), ouiR.drawable.ic_oui_camera),
                FakeApp("Browser", "com.android.chrome", 0xFF1565C0.toInt(), ouiR.drawable.ic_oui_internet_website),
                FakeApp("Phone", "com.android.dialer", 0xFF00BCD4.toInt(), ouiR.drawable.ic_oui_during_call_outline),
                FakeApp("Contacts", "com.android.contacts", 0xFF009688.toInt(), ouiR.drawable.ic_oui_contact),
                FakeApp("Clock", "com.android.deskclock", 0xFFFF5722.toInt(), ouiR.drawable.ic_oui_time),
                FakeApp("Gallery", "com.android.gallery3d", 0xFF9C27B0.toInt(), ouiR.drawable.ic_oui_image_visual),
                FakeApp("Messages", "com.android.mms", 0xFF3F51B5.toInt(), ouiR.drawable.ic_oui_message_all_read),
                FakeApp("Email", "com.android.email", 0xFFF44336.toInt(), ouiR.drawable.ic_oui_email),
                FakeApp("Maps", "com.google.android.apps.maps", 0xFF00C853.toInt(), ouiR.drawable.ic_oui_location),
                FakeApp("Settings", "com.android.settings", 0xFF607D8B.toInt(), ouiR.drawable.ic_oui_settings_outline),
            )
    }

    private fun installFakeApps() {
        val context = ApplicationProvider.getApplicationContext<Application>()
        val shadowPm = shadowOf(context.packageManager)
        val launcherFilter = IntentFilter(Intent.ACTION_MAIN).apply { addCategory(Intent.CATEGORY_LAUNCHER) }
        FAKE_APPS.forEach { app ->
            val component = ComponentName(app.packageName, "${app.packageName}.MainActivity")
            shadowPm.installPackage(
                PackageInfo().apply {
                    packageName = app.packageName
                    applicationInfo =
                        ApplicationInfo().apply {
                            packageName = app.packageName
                            nonLocalizedLabel = app.label
                        }
                },
            )
            shadowPm.addActivityIfNotPresent(component)
            shadowPm.addIntentFilterForActivity(component, launcherFilter)
            shadowPm.addActivityIcon(component, BitmapDrawable(context.resources, makeIcon(context, app.bgColor, app.iconRes)))
        }
    }

    private fun makeIcon(
        context: Context,
        bgColor: Int,
        @DrawableRes iconResId: Int,
    ): Bitmap {
        val size = ICON_SIZE
        val bitmap = createBitmap(size, size)
        val canvas = Canvas(bitmap)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = bgColor }
        canvas.drawPath(squirclePath(), paint)
        val iconPad = size / 4
        // Without mutate() the drawer scales down the bitmap that this larger drawing leaves in the shared state.
        AppCompatResources.getDrawable(context, iconResId)?.mutate()?.apply {
            setBounds(iconPad, iconPad, size - iconPad, size - iconPad)
            setTint(Color.WHITE)
            draw(canvas)
        }
        return bitmap
    }

    private fun squirclePath(): Path {
        // Squircle cubic bezier from ic_splash.xml (100×100 viewport), scaled to bitmap size.
        val s = ICON_SIZE / 100f
        return Path().apply {
            moveTo(99f * s, 50f * s)
            cubicTo(99f * s, 6.935f * s, 77.063f * s, 1f * s, 50f * s, 1f * s)
            cubicTo(22.935f * s, 1f * s, 1f * s, 6.935f * s, 1f * s, 50f * s)
            cubicTo(1f * s, 93.063f * s, 22.935f * s, 99f * s, 50f * s, 99f * s)
            cubicTo(77.063f * s, 99f * s, 99f * s, 93.063f * s, 99f * s, 50f * s)
            close()
        }
    }
}
