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

import android.content.pm.ApplicationInfo
import androidx.recyclerview.widget.RecyclerView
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
import de.lemke.geticon.R
import de.lemke.geticon.data.FakePackageLookup
import de.lemke.geticon.data.IconRenderer
import de.lemke.geticon.data.PackageLookup
import de.lemke.geticon.data.UserSettings
import de.lemke.geticon.di.AppCoroutinesModule
import de.lemke.geticon.di.IconRendererModule
import de.lemke.geticon.di.PackageLookupModule
import javax.inject.Inject
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** The preview page with colored icons of two looks, one of them in its second look. */
@HiltAndroidTest
@RunWith(AndroidJUnit4::class)
@Config(application = HiltTestApplication::class, sdk = [36])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@UninstallModules(AppCoroutinesModule::class, IconRendererModule::class, PackageLookupModule::class)
class BatchPreviewScreenshotTest {
    @get:Rule(order = 0)
    val hiltRule = HiltTestRule(this)

    private val packageNames = List(12) { "com.test.app$it" }

    @BindValue
    @JvmField
    val iconRenderer: IconRenderer = DrawnIconRenderer()

    @BindValue
    @JvmField
    val packageLookup: PackageLookup =
        FakePackageLookup(*packageNames.map { ApplicationInfo().apply { packageName = it } }.toTypedArray())

    @BindValue
    @IoDispatcher
    @JvmField
    val ioDispatcher: CoroutineDispatcher = Dispatchers.Main

    @BindValue
    @DefaultDispatcher
    @JvmField
    val defaultDispatcher: CoroutineDispatcher = Dispatchers.Main

    @Inject
    lateinit var userSettings: UserSettings

    @Before
    fun setUp() {
        hiltRule.inject()
        ApplicationProvider.getApplicationContext<HiltTestApplication>().startColorOnPrimaryCheck()
        userSettings.colorEnabled = true
    }

    @Test
    fun preview() = capture("batch_preview")

    @Test
    @Config(qualifiers = "+night")
    fun preview_dark() = capture("batch_preview_dark")

    @Test
    @Config(qualifiers = "+w891dp-h411dp-land")
    fun preview_landscape() = capture("batch_preview_landscape")

    @Test
    @Config(qualifiers = "+sw800dp-w800dp-h1280dp")
    fun preview_tablet() = capture("batch_preview_tablet")

    @Test
    fun preview_longNames() = capture("batch_preview_long_names", LONG_NAMES)

    private fun capture(
        name: String,
        labels: List<String> = packageNames.map { "Example App" },
    ) {
        val context = ApplicationProvider.getApplicationContext<HiltTestApplication>()
        val intent = BatchPreviewActivity.intent(context, packageNames.zip(labels) { app, label -> BatchApp(app, "$app.Main", label) })
        ActivityScenario.launch<BatchPreviewActivity>(intent).use { scenario ->
            idleMainLooper()
            scenario.onActivity {
                it
                    .findViewById<RecyclerView>(R.id.icons)
                    .getChildAt(1)
                    .performClick()
            }
            idleMainLooper()
            onView(isRoot()).captureRoboImage("src/test/screenshots/$name.png")
        }
    }

    private companion object {
        val LONG_NAMES =
            listOf(
                "Google Play Services for AR",
                "Samsung Internet Browser",
                "Microsoft Authenticator",
                "Files",
                "OneUI Sample App (Debug)",
                "Deutsche Bahn Navigator",
                "Device Personalization Services",
                "Maps",
                "Einstellungssicherung",
                "Digital Wellbeing and parental controls",
                "Accessibility Suite",
                "Calculator",
            )
    }
}
