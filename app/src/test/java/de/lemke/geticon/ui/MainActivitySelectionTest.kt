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

import android.app.Activity.RESULT_CANCELED
import android.app.Activity.RESULT_OK
import android.os.Bundle
import android.os.Looper
import android.os.SystemClock
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.ViewGroup
import android.view.accessibility.AccessibilityNodeInfo
import android.widget.CheckBox
import android.widget.TextView
import androidx.core.view.ViewCompat
import androidx.core.view.descendants
import androidx.core.view.isVisible
import androidx.picker.model.AppData.GridAppDataBuilder
import androidx.picker.model.AppInfo
import androidx.picker.widget.SeslAppPickerGridView
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import dagger.hilt.android.testing.BindValue
import dagger.hilt.android.testing.HiltAndroidTest
import dagger.hilt.android.testing.HiltTestApplication
import dagger.hilt.android.testing.UninstallModules
import de.lemke.commonutils.HiltTestRule
import de.lemke.commonutils.bypassOobe
import de.lemke.commonutils.data.SettingsRepository
import de.lemke.commonutils.di.DefaultDispatcher
import de.lemke.commonutils.di.IoDispatcher
import de.lemke.commonutils.idleMainLooper
import de.lemke.commonutils.receivePickerResult
import de.lemke.commonutils.tapHomeSearchPill
import de.lemke.geticon.R
import de.lemke.geticon.data.FakePackageLookup
import de.lemke.geticon.data.PackageLookup
import de.lemke.geticon.data.UserSettings
import de.lemke.geticon.di.AppCoroutinesModule
import de.lemke.geticon.di.PackageLookupModule
import dev.oneuiproject.oneui.layout.NavDrawerLayout
import io.kotest.matchers.shouldBe
import java.io.IOException
import java.util.concurrent.TimeUnit
import javax.inject.Inject
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.fakes.RoboMenuItem
import org.robolectric.shadows.ShadowToast
import androidx.appcompat.R as appcompatR
import androidx.picker.R as pickerR
import dev.oneuiproject.oneui.design.R as oneuiDesignR

@HiltAndroidTest
@RunWith(AndroidJUnit4::class)
@Config(application = HiltTestApplication::class, sdk = [36])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@UninstallModules(AppCoroutinesModule::class, PackageLookupModule::class)
class MainActivitySelectionTest {
    @get:Rule(order = 0)
    val hiltRule = HiltTestRule(this)

    @BindValue
    @JvmField
    val packageLookup: PackageLookup =
        FakePackageLookup().apply {
            val apps = listOf("com.a" to "Camera", "com.b" to "Browser", "com.c" to "Clock")
            installedAppsResult =
                Result.success(apps.map { (name, label) -> GridAppDataBuilder(AppInfo(name, "$name.Main")).setLabel(label).build() })
        }

    @BindValue
    @IoDispatcher
    @JvmField
    val ioDispatcher: CoroutineDispatcher = Dispatchers.Main

    @BindValue
    @DefaultDispatcher
    @JvmField
    val defaultDispatcher: CoroutineDispatcher = Dispatchers.Main

    @Inject
    lateinit var settings: SettingsRepository

    @Inject
    lateinit var userSettings: UserSettings

    private val MainActivity.appPicker: SeslAppPickerGridView get() = findViewById(R.id.appPicker)
    private val MainActivity.drawerLayout: NavDrawerLayout get() = findViewById(R.id.drawerLayout)

    /** What TalkBack says about each app, in the order of the labels: Browser, Camera, Clock. */
    private val MainActivity.states: List<String?>
        get() = List(appPicker.adapter!!.itemCount) { ViewCompat.getStateDescription(cell(it))?.toString() }

    private val MainActivity.checkMarks: List<Boolean>
        get() =
            List(appPicker.adapter!!.itemCount) {
                val checkBox = cell(it).findViewById<CheckBox>(pickerR.id.check_widget)
                checkBox.isVisible && checkBox.isChecked
            }

    @Before
    fun setup() {
        hiltRule.inject()
        settings.bypassOobe()
    }

    private fun withActivity(block: ActivityScenario<MainActivity>.() -> Unit) {
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            idleMainLooper()
            scenario.block()
        }
    }

    /** Runs [block] and then everything that it posted. */
    private fun ActivityScenario<MainActivity>.act(block: (MainActivity) -> Unit) {
        onActivity(block)
        idleMainLooper()
    }

    private fun MainActivity.cell(position: Int): View = appPicker.findViewHolderForAdapterPosition(position)!!.itemView

    private fun MainActivity.longClickWithoutFinger(position: Int) {
        cell(position).performAccessibilityAction(AccessibilityNodeInfo.ACTION_LONG_CLICK, null) shouldBe true
    }

    private fun MainActivity.touch(
        action: Int,
        position: Int,
        downTime: Long,
    ) {
        val cell = cell(position)
        val x = cell.left + cell.width / 2f
        val y = cell.top + cell.height / 2f
        val event = MotionEvent.obtain(downTime, SystemClock.uptimeMillis(), action, x, y, 0)
        appPicker.dispatchTouchEvent(event)
        event.recycle()
    }

    private fun MainActivity.clickView(id: Int) {
        (window.decorView as ViewGroup).descendants.first { it.id == id && it.isShown }.performClick() shouldBe true
    }

    @Test
    fun `a long click without a finger starts the selection with this app and opens no page`() =
        withActivity {
            act { it.states shouldBe listOf(null, null, null) }
            act { it.longClickWithoutFinger(1) }
            act { activity ->
                activity.drawerLayout.isActionMode shouldBe true
                activity.states shouldBe listOf("Not selected", "Selected", "Not selected")
                activity.checkMarks shouldBe listOf(false, true, false)
                shadowOf(activity).nextStartedActivity shouldBe null
            }
        }

    @Test
    fun `a long press and drag with a finger selects the dragged apps`() =
        withActivity {
            onActivity { activity ->
                val downTime = SystemClock.uptimeMillis()
                activity.touch(MotionEvent.ACTION_DOWN, 0, downTime)
                val timeout = ViewConfiguration.getTapTimeout() + ViewConfiguration.getLongPressTimeout()
                shadowOf(Looper.getMainLooper()).idleFor(timeout.toLong(), TimeUnit.MILLISECONDS)
                activity.touch(MotionEvent.ACTION_MOVE, 1, downTime)
                activity.touch(MotionEvent.ACTION_UP, 1, downTime)
                idleMainLooper()
                activity.states shouldBe listOf("Selected", "Selected", "Not selected")
            }
        }

    @Test
    fun `a tap toggles an app during the selection and opens it after the end`() =
        withActivity {
            act { it.longClickWithoutFinger(0) }
            act { it.cell(2).performClick() }
            act { it.states shouldBe listOf("Selected", "Not selected", "Selected") }
            act { it.checkMarks shouldBe listOf(true, false, true) }
            act { it.cell(2).performClick() }
            act { it.states shouldBe listOf("Selected", "Not selected", "Not selected") }
            act { it.onBackPressedDispatcher.onBackPressed() }
            act { activity ->
                activity.drawerLayout.isActionMode shouldBe false
                activity.states shouldBe listOf(null, null, null)
                activity.cell(2).performClick()
            }
            (packageLookup as FakePackageLookup).lookedUpPackages shouldBe listOf("com.c")
        }

    @Test
    fun `the menu entry starts an empty selection once`() =
        withActivity {
            act { it.onOptionsItemSelected(RoboMenuItem(R.id.select_apps_dest)) shouldBe true }
            act { it.states shouldBe listOf("Not selected", "Not selected", "Not selected") }
            act { it.cell(0).performClick() }
            act { it.onNavigationItemSelected(RoboMenuItem(R.id.select_apps_dest)) }
            act { it.states shouldBe listOf("Selected", "Not selected", "Not selected") }
        }

    @Test
    @Config(qualifiers = "sw600dp")
    fun `the drawer entry of a tablet closes the drawer and starts the selection`() =
        withActivity {
            act { it.drawerLayout.setDrawerOpen(true, animate = false) }
            act { it.onNavigationItemSelected(RoboMenuItem(R.id.select_apps_dest)) }
            act { activity ->
                activity.drawerLayout.isOpen shouldBe false
                activity.drawerLayout.isActionMode shouldBe true
            }
        }

    @Test
    fun `All selects and deselects every app`() =
        withActivity {
            act { it.longClickWithoutFinger(0) }
            act { it.clickView(oneuiDesignR.id.tbl_action_mode_selectall) }
            act { it.states shouldBe listOf("Selected", "Selected", "Selected") }
            act { it.checkMarks shouldBe listOf(true, true, true) }
            act { it.clickView(oneuiDesignR.id.tbl_action_mode_selectall) }
            act { it.states shouldBe listOf("Not selected", "Not selected", "Not selected") }
        }

    @Test
    fun `All during a search selects only the shown app and saving takes the hidden one too`() =
        withActivity {
            act { it.tapHomeSearchPill() }
            act { it.findViewById<TextView>(appcompatR.id.search_src_text).text = "Clock" }
            act { it.longClickWithoutFinger(0) }
            act { it.findViewById<TextView>(appcompatR.id.search_src_text).text = "Browser" }
            act { it.clickView(oneuiDesignR.id.tbl_action_mode_selectall) }
            act { it.clickView(R.id.menu_item_save_icons) }
            act { it.previewedPackages() shouldBe listOf("com.b", "com.c") }
        }

    @Test
    fun `the picker's own select all changes nothing in the selection`() =
        withActivity {
            act { it.longClickWithoutFinger(0) }
            act { it.appPicker.setStateAll(true) }
            act { it.clickView(R.id.menu_item_save_icons) }
            act { it.previewedPackages() shouldBe listOf("com.b") }
        }

    @Test
    fun `Save icons opens the preview in the order of the list and saved icons end the selection`() =
        withActivity {
            act { it.longClickWithoutFinger(1) }
            act { it.cell(0).performClick() }
            act { it.clickView(R.id.menu_item_save_icons) }
            act { it.previewedPackages(RESULT_OK) shouldBe listOf("com.b", "com.a") }
            act { activity ->
                activity.drawerLayout.isActionMode shouldBe false
                activity.states shouldBe listOf(null, null, null)
            }
        }

    @Test
    fun `back from the preview keeps the selection`() =
        withActivity {
            act { it.longClickWithoutFinger(1) }
            act { it.clickView(R.id.menu_item_save_icons) }
            act { it.previewedPackages(RESULT_CANCELED) shouldBe listOf("com.a") }
            act { it.states shouldBe listOf("Not selected", "Selected", "Not selected") }
        }

    private fun MainActivity.previewedPackages(resultCode: Int = RESULT_CANCELED): List<String>? =
        receivePickerResult(resultCode, null).getStringArrayListExtra(BatchPreviewActivity.KEY_PACKAGE_NAMES)

    @Test
    fun `a recreated page keeps the selection`() =
        withActivity {
            act { it.longClickWithoutFinger(1) }
            recreate()
            idleMainLooper()
            act { activity ->
                activity.drawerLayout.isActionMode shouldBe true
                activity.states shouldBe listOf("Not selected", "Selected", "Not selected")
                activity.checkMarks shouldBe listOf(false, true, false)
            }
        }

    /** Selects the app at [position], opens its preview and returns the saved state with the request code of the preview. */
    private fun selectAndLeave(position: Int): Pair<Bundle, Int> {
        val controller = Robolectric.buildActivity(MainActivity::class.java).setup()
        try {
            idleMainLooper()
            controller.get().longClickWithoutFinger(position)
            idleMainLooper()
            controller.get().clickView(R.id.menu_item_save_icons)
            val requestCode = shadowOf(controller.get()).nextStartedActivityForResult.requestCode
            val saved = Bundle()
            controller.pause().stop().saveInstanceState(saved)
            return saved to requestCode
        } finally {
            controller.destroy()
        }
    }

    @Test
    fun `Save icons does nothing if the list fails to load after a process death`() {
        val (saved, _) = selectAndLeave(position = 1)
        (packageLookup as FakePackageLookup).installedAppsResult = Result.failure(IOException("test"))
        val controller = Robolectric.buildActivity(MainActivity::class.java).setup(saved)
        try {
            idleMainLooper()
            val activity = controller.get()
            activity.drawerLayout.isActionMode shouldBe true
            activity.clickView(R.id.menu_item_save_icons)
            idleMainLooper()
            shadowOf(activity).nextStartedActivityForResult shouldBe null
        } finally {
            controller.destroy()
        }
    }

    @Test
    fun `an app without a label in a restored selection goes to the preview with its package as the name`() {
        val (saved, _) = selectAndLeave(position = 1)
        (packageLookup as FakePackageLookup).installedAppsResult =
            Result.success(listOf(GridAppDataBuilder(AppInfo("com.a", "com.a.Main")).build()))
        val controller = Robolectric.buildActivity(MainActivity::class.java).setup(saved)
        try {
            idleMainLooper()
            controller.get().clickView(R.id.menu_item_save_icons)
            val preview = shadowOf(controller.get()).nextStartedActivityForResult.intent
            preview.getStringArrayListExtra(BatchPreviewActivity.KEY_LABELS) shouldBe listOf("com.a")
            preview.getStringArrayListExtra(BatchPreviewActivity.KEY_ACTIVITY_NAMES) shouldBe listOf("com.a.Main")
        } finally {
            controller.destroy()
        }
    }

    @Test
    fun `icons saved before the selection is back end it`() {
        val (saved, requestCode) = selectAndLeave(position = 1)
        val controller = Robolectric.buildActivity(MainActivity::class.java)
        try {
            controller.create(saved).start()
            controller.get().activityResultRegistry.dispatchResult(requestCode, RESULT_OK, null) shouldBe true
            controller
                .restoreInstanceState(saved)
                .postCreate(saved)
                .resume()
                .visible()
            idleMainLooper()
            controller.get().drawerLayout.isActionMode shouldBe false
            controller.get().states shouldBe listOf(null, null, null)
            controller.get().checkMarks shouldBe listOf(false, false, false)
        } finally {
            controller.destroy()
        }
    }

    @Test
    fun `an export that a dead process left shows one error`() {
        userSettings.unfinishedExport = "content://test/zip"
        withActivity {
            recreate()
            idleMainLooper()
            ShadowToast.shownToastCount() shouldBe 1
            ShadowToast.getTextOfLatestToast() shouldBe "Error creating file"
        }
        userSettings.unfinishedExport shouldBe ""
    }
}
