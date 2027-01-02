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

import android.app.Activity
import android.app.SearchManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ApplicationInfo
import android.content.res.Configuration
import android.graphics.Color
import android.graphics.Rect
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Bundle
import android.os.Looper
import android.speech.RecognizerIntent
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.EditorInfo
import android.widget.ImageView
import android.widget.TextView
import androidx.appcompat.view.menu.MenuItemImpl
import androidx.core.content.IntentCompat
import androidx.core.view.children
import androidx.core.view.drawToBitmap
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.ViewModelProvider
import androidx.picker.model.AppData.GridAppDataBuilder
import androidx.picker.model.AppInfo
import androidx.recyclerview.widget.RecyclerView
import androidx.reflect.DeviceInfo
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import androidx.test.espresso.Espresso.onView
import androidx.test.espresso.action.ViewActions.replaceText
import androidx.test.espresso.matcher.ViewMatchers.withId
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
import de.lemke.commonutils.returnFromLaunchedScreen
import de.lemke.commonutils.shouldBePlainStartTo
import de.lemke.commonutils.shouldBePopOverTo
import de.lemke.commonutils.tapHomeSearchPill
import de.lemke.commonutils.ui.activity.CommonUtilsAboutActivity
import de.lemke.commonutils.ui.activity.CommonUtilsAboutMeActivity
import de.lemke.commonutils.ui.activity.CommonUtilsSettingsActivity
import de.lemke.commonutils.ui.utils.COMMONUTILS_KEY_IS_SEARCH_MODE
import de.lemke.commonutils.ui.utils.onAppUpdateAvailable
import de.lemke.commonutils.ui.utils.singleLaunchActivity
import de.lemke.commonutils.ui.widget.HomeBackgroundView
import de.lemke.commonutils.ui.widget.NoEntryView
import de.lemke.geticon.R
import de.lemke.geticon.data.ApkImporter
import de.lemke.geticon.data.FakeApkImporter
import de.lemke.geticon.data.FakePackageLookup
import de.lemke.geticon.data.PackageLookup
import de.lemke.geticon.di.ApkImporterModule
import de.lemke.geticon.di.AppCoroutinesModule
import de.lemke.geticon.di.ClockModule
import de.lemke.geticon.di.PackageLookupModule
import dev.oneuiproject.oneui.layout.NavDrawerLayout
import dev.oneuiproject.oneui.navigation.widget.DrawerNavigationView
import io.kotest.matchers.ints.shouldBeGreaterThan
import io.kotest.matchers.ints.shouldBeLessThanOrEqual
import io.kotest.matchers.shouldBe
import io.kotest.matchers.shouldNotBe
import io.kotest.matchers.string.shouldContain
import io.kotest.matchers.types.shouldBeInstanceOf
import io.kotest.matchers.types.shouldNotBeSameInstanceAs
import io.mockk.every
import io.mockk.mockkStatic
import io.mockk.unmockkStatic
import java.time.Clock
import java.time.Instant
import java.time.ZoneOffset
import javax.inject.Inject
import kotlin.math.abs
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import leakcanary.AppWatcher
import org.junit.After
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.fakes.RoboMenuItem
import org.robolectric.shadows.ShadowActivity.IntentForResult
import org.robolectric.shadows.ShadowChoreographer
import org.robolectric.shadows.ShadowLog
import org.robolectric.shadows.ShadowToast
import androidx.appcompat.R as appcompatR
import de.lemke.commonutils.android.R as commonutilsAndroidR
import dev.oneuiproject.oneui.design.R as oneuiDesignR

@HiltAndroidTest
@RunWith(AndroidJUnit4::class)
@Config(application = HiltTestApplication::class, sdk = [36])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@UninstallModules(AppCoroutinesModule::class, ApkImporterModule::class, ClockModule::class, PackageLookupModule::class)
class MainActivityTest {
    @get:Rule(order = 0)
    val hiltRule = HiltTestRule(this)

    private val importer = FakeApkImporter()

    @BindValue
    @JvmField
    val apkImporter: ApkImporter = importer

    private val context = ApplicationProvider.getApplicationContext<HiltTestApplication>()

    private val lookup =
        FakePackageLookup(context.applicationInfo).apply {
            val entry = AppInfo(context.packageName, MainActivity::class.java.name)
            installedAppsResult = Result.success(listOf(GridAppDataBuilder(entry).build()))
        }

    @BindValue
    @JvmField
    val packageLookup: PackageLookup = lookup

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
    val clock: Clock = Clock.fixed(Instant.parse("2026-12-30T12:00:00Z"), ZoneOffset.UTC)

    @Inject
    lateinit var settings: SettingsRepository

    @Before
    fun setup() {
        hiltRule.inject()
        settings.bypassOobe()
        if (!AppWatcher.isInstalled) {
            AppWatcher.manualInstall(ApplicationProvider.getApplicationContext<HiltTestApplication>())
        }
    }

    private fun addMissingApp() {
        lookup.installedAppsResult =
            Result.success(lookup.installedAppsResult.getOrThrow() + GridAppDataBuilder(AppInfo(MISSING_PACKAGE, "")).build())
    }

    private fun addApps(count: Int) {
        lookup.installedAppsResult =
            Result.success(List(count) { GridAppDataBuilder(AppInfo("com.test.app$it", "")).build() })
    }

    private val MainActivity.appPicker: RecyclerView get() = findViewById(R.id.appPicker)

    private val MainActivity.activeScrollable get() = findViewById<NavDrawerLayout>(R.id.drawerLayout).activeScrollable

    private fun clickApp(
        activity: MainActivity,
        packageName: String,
    ) {
        activity
            .findViewById<ViewGroup>(R.id.appPicker)
            .children
            .first {
                (it.findViewById<ImageView>(androidx.picker.R.id.icon)?.tag as? AppInfo)?.packageName == packageName
            }.performClick()
    }

    private fun drawerItem(
        activity: MainActivity,
        itemId: Int,
    ) = activity.findViewById<DrawerNavigationView>(R.id.navigationView).findMenuItem(itemId) as MenuItemImpl

    private fun optionsMenu(activity: MainActivity) = activity.findViewById<NavDrawerLayout>(R.id.drawerLayout).toolbar.menu

    private fun menuEntry(
        activity: MainActivity,
        itemId: Int,
    ) = optionsMenu(activity).findItem(itemId) as MenuItemImpl

    private fun menuTitles(activity: MainActivity) =
        optionsMenu(activity)
            .children
            .filter { it.isVisible && it.itemId != R.id.leaks_dest }
            .map { it.title.toString() }
            .toList()

    private fun searchPill(activity: MainActivity) = activity.findViewById<View>(oneuiDesignR.id.oui_des_home_search_view_container)

    private fun searchPlate(activity: MainActivity) = activity.findViewById<View>(appcompatR.id.search_plate).background as GradientDrawable

    private fun searchField(activity: MainActivity) = activity.findViewById<TextView>(appcompatR.id.search_src_text)

    // While the keep condition holds, the splash-screen library cancels the first draw from a pre-draw listener on the content view.
    private fun MainActivity.isSplashKept(): Boolean = findViewById<View>(android.R.id.content).viewTreeObserver.dispatchOnPreDraw()

    private fun holdLookups(): CompletableDeferred<Unit> = CompletableDeferred<Unit>().also { lookup.gate = it }

    @After
    fun unmockStatics() {
        unmockkStatic(DeviceInfo::class)
        unmockkStatic(Context::onAppUpdateAvailable)
    }

    @After
    fun deleteCachedApks() {
        importer.cacheDir.deleteRecursively()
    }

    @Test
    fun onCreate_onboardingRequired_returnsEarly() {
        settings.lastVersionCode = -1
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            scenario.state shouldBe Lifecycle.State.DESTROYED
        }
    }

    @Test
    fun onSaveInstanceState_ready_savesState() {
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            scenario.onActivity { activity ->
                activity.tapHomeSearchPill()
            }
            scenario.recreate()
            scenario.onActivity { activity ->
                activity.findViewById<NavDrawerLayout>(R.id.drawerLayout).isSearchMode shouldBe true
            }
        }
    }

    @Test
    fun onSaveInstanceState_ready_bundleContainsSearchModeKey() {
        // onSaveInstanceState is a protected override; ActivityScenario has no public entry point
        // to inspect the bundle it builds, so drive the lifecycle via ActivityController instead.
        val controller = Robolectric.buildActivity(MainActivity::class.java).setup()
        try {
            controller.get().tapHomeSearchPill()
            idleMainLooper()
            val outState = Bundle()
            controller.pause().saveInstanceState(outState)
            outState.getBoolean(COMMONUTILS_KEY_IS_SEARCH_MODE) shouldBe true
        } finally {
            controller.destroy()
        }
    }

    @Test
    fun onNewIntent_actionSearch_setsQuery() {
        val controller = Robolectric.buildActivity(MainActivity::class.java).setup()
        try {
            val activity = controller.get()
            activity.tapHomeSearchPill()
            idleMainLooper()
            controller.newIntent(Intent(Intent.ACTION_SEARCH).putExtra(SearchManager.QUERY, "sometext"))
            idleMainLooper()
            activity.findViewById<TextView>(appcompatR.id.search_src_text).text.toString() shouldBe "sometext"
        } finally {
            controller.destroy()
        }
    }

    @Test
    fun onNewIntent_actionSearchOutsideSearch_opensSearchWithQuery() {
        settings.search = "old"
        openWithSearchIntent(Intent(Intent.ACTION_SEARCH).putExtra(SearchManager.QUERY, "sometext")) shouldBe "sometext"
        settings.search shouldBe "sometext"
    }

    @Test
    fun onNewIntent_actionSearchWithoutQueryOutsideSearch_opensSearchWithLastQuery() {
        settings.search = "old"
        openWithSearchIntent(Intent(Intent.ACTION_SEARCH)) shouldBe "old"
    }

    private fun openWithSearchIntent(intent: Intent): String {
        val controller = Robolectric.buildActivity(MainActivity::class.java).setup()
        return try {
            idleMainLooper()
            controller.newIntent(intent)
            idleMainLooper()
            controller.get().findViewById<NavDrawerLayout>(R.id.drawerLayout).isSearchMode shouldBe true
            searchField(controller.get()).text.toString()
        } finally {
            controller.destroy()
        }
    }

    @Test
    fun onNewIntent_nonSearch_doesNothing() {
        val controller = Robolectric.buildActivity(MainActivity::class.java).setup()
        try {
            val activity = controller.get()
            controller.newIntent(Intent("some.other.action"))
            idleMainLooper()
            activity.findViewById<NavDrawerLayout>(R.id.drawerLayout).isSearchMode shouldBe false
        } finally {
            controller.destroy()
        }
    }

    @Test
    fun startPage_backdropFillsPage_andGridHasNoBackground() {
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            scenario.onActivity { activity ->
                val backdrop = activity.findViewById<View>(R.id.homeBackground)
                val page = activity.findViewById<ViewGroup>(R.id.drawerLayout)
                backdrop.isImportantForAccessibility shouldBe false
                generateSequence(activity.appPicker as View) { it.parent as? View }
                    .takeWhile { it != backdrop.parent }
                    .forEach { ((it.background as? ColorDrawable)?.color ?: Color.TRANSPARENT) shouldBe Color.TRANSPARENT }
                page.height shouldBe backdrop.height
            }
        }
    }

    @Test
    fun startPage_drawsGridOverBackdrop() {
        addApps(1)
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            idleMainLooper()
            scenario.onActivity { activity ->
                activity.findViewById<View>(R.id.homeBackground).setBackgroundColor(Color.RED)
                activity.appPicker.setBackgroundColor(Color.GREEN)
                val page = activity.findViewById<View>(R.id.drawerLayout).drawToBitmap()
                page.getPixel(page.width / 2, page.height / 2) shouldBe Color.GREEN
            }
        }
    }

    @Test
    @Config(qualifiers = "ar-rEG-ldrtl")
    fun startPage_rightToLeft_startsGridAtTheRight_andKeepsPillInside() {
        addApps(2)
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            idleMainLooper()
            scenario.onActivity { activity ->
                val (first, second) = List(2) { activity.appPicker.findViewHolderForAdapterPosition(it)!!.itemView }
                second.right shouldBeLessThanOrEqual first.left
                val pill = Rect().also { searchPill(activity).getGlobalVisibleRect(it) }
                pill.width() shouldBe searchPill(activity).width
            }
        }
    }

    @Test
    fun startPage_gridPaintsNothingOverBackdrop() {
        addApps(1)
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            idleMainLooper()
            scenario.onActivity { activity ->
                val grid = activity.appPicker.drawToBitmap()
                val points =
                    listOf(
                        0 to 0,
                        grid.width - 1 to 0,
                        0 to grid.height - 1,
                        grid.width - 1 to grid.height - 1,
                        grid.width / 2 to grid.height / 2,
                    )
                points.map { (x, y) -> grid.getPixel(x, y) } shouldBe List(points.size) { Color.TRANSPARENT }
            }
        }
    }

    @Test
    fun emptySearch_paintsNothingOverBackdropCorners() {
        settings.search = "no such app"
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            scenario.onActivity { it.tapHomeSearchPill() }
            idleMainLooper()
            scenario.onActivity { activity ->
                val emptyState = activity.findViewById<View>(R.id.noEntryView).drawToBitmap()
                val right = emptyState.width - 1
                val bottom = emptyState.height - 1
                listOf(0 to 0, right to 0, 0 to bottom, right to bottom).map { (x, y) -> emptyState.getPixel(x, y) } shouldBe
                    List(4) { Color.TRANSPARENT }
            }
        }
    }

    @Test
    fun startPage_usesInjectedClock() {
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            scenario.onActivity { it.findViewById<HomeBackgroundView>(R.id.homeBackground).clock shouldBe clock }
        }
    }

    @Test
    fun lastRow_staysAboveSearchPill() {
        addApps(APPS_BEYOND_ONE_SCREEN)
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            idleMainLooper()
            scenario.onActivity { it.appPicker.scrollToPosition(APPS_BEYOND_ONE_SCREEN) }
            idleMainLooper()
            scenario.onActivity { it.appPicker.scrollBy(0, Int.MAX_VALUE) }
            idleMainLooper()
            scenario.onActivity { activity ->
                val lastRow = activity.appPicker.children.maxOf { it.bottomInWindow() }
                lastRow shouldBeLessThanOrEqual searchPill(activity).topInWindow()
            }
        }
    }

    @Test
    fun emptySearch_faceIsCenteredAbovePill() {
        settings.search = "no such app"
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            scenario.onActivity { it.tapHomeSearchPill() }
            idleMainLooper()
            scenario.onActivity { activity ->
                val emptyState = activity.findViewById<NoEntryView>(R.id.noEntryView)
                val face = emptyState.lottieAnimationView
                val drawerLayout = activity.findViewById<NavDrawerLayout>(R.id.drawerLayout)
                val fieldTop = searchField(activity).topInWindow()
                val top = drawerLayout.appBarLayout.bottomInWindow()
                emptyState.textView.bottomInWindow() shouldBeLessThanOrEqual fieldTop
                val spaceAbove = face.topInWindow() - top
                val spaceBelow = fieldTop - emptyState.textView.bottomInWindow()
                abs(spaceAbove - spaceBelow) shouldBeLessThanOrEqual (fieldTop - top) / 10
            }
        }
    }

    @Test
    fun emptySearchThenCleared_boundViewFollows() {
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            scenario.onActivity { activity ->
                activity.activeScrollable shouldBe activity.appPicker
                activity.tapHomeSearchPill()
            }
            onView(withId(appcompatR.id.search_src_text)).perform(replaceText("no such app"))
            idleMainLooper()
            scenario.onActivity { activity ->
                activity.activeScrollable shouldBe activity.findViewById<NoEntryView>(R.id.noEntryView).scrollingView
            }
            onView(withId(appcompatR.id.search_src_text)).perform(replaceText(""))
            idleMainLooper()
            scenario.onActivity { activity -> activity.activeScrollable shouldBe activity.appPicker }
        }
    }

    @Test
    fun searchPill_visibleAtStart_showsHint() {
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            idleMainLooper()
            scenario.onActivity { activity ->
                searchPill(activity).isShown shouldBe true
                activity.findViewById<TextView>(oneuiDesignR.id.oui_des_search_src_text).text.toString() shouldBe "Search Apps"
            }
        }
    }

    @Test
    fun searchPill_tap_opensSearchWithLastQuery() {
        settings.search = "sometext"
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            scenario.onActivity { activity ->
                activity.tapHomeSearchPill()
                activity.findViewById<NavDrawerLayout>(R.id.drawerLayout).isSearchMode shouldBe true
                searchField(activity).text.toString() shouldBe "sometext"
                searchField(activity).hint.toString() shouldContain "Search Apps"
            }
        }
    }

    @Test
    @Config(qualifiers = "+night")
    fun searchPill_tap_givesTheSearchFieldItsSolidColor() {
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            scenario.onActivity { activity ->
                activity.tapHomeSearchPill()
                searchPlate(activity).setColor(Color.RED)
                activity.findViewById<NavDrawerLayout>(R.id.drawerLayout).endSearchMode()
            }
            idleMainLooper()
            scenario.onActivity { activity ->
                activity.tapHomeSearchPill()
                searchPlate(activity).color?.defaultColor shouldBe 0xFF3A3A3D.toInt()
            }
        }
    }

    @Test
    fun searchPill_tapThenBack_endsSearchAtOnceAndKeepsQuery() {
        settings.search = "no such app"
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            scenario.onActivity { it.tapHomeSearchPill() }
            idleMainLooper()
            scenario.onActivity { activity ->
                activity.findViewById<View>(R.id.noEntryView).visibility shouldBe View.VISIBLE
                activity.onBackPressedDispatcher.onBackPressed()
            }
            idleMainLooper()
            scenario.onActivity { activity ->
                activity.findViewById<NavDrawerLayout>(R.id.drawerLayout).isSearchMode shouldBe false
                activity.findViewById<View>(R.id.noEntryView).visibility shouldBe View.GONE
                searchPill(activity).isShown shouldBe true
                settings.search shouldBe "no such app"
            }
        }
    }

    @Test
    fun recreateDuringSearch_keepsQueryAndHidesPill() {
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            scenario.onActivity { it.tapHomeSearchPill() }
            onView(withId(appcompatR.id.search_src_text)).perform(replaceText("sometext"))
            scenario.recreate()
            idleMainLooper()
            scenario.onActivity { activity ->
                searchField(activity).text.toString() shouldBe "sometext"
                activity.findViewById<View>(oneuiDesignR.id.oui_des_home_search_view_container)?.isShown shouldNotBe true
                activity.findViewById<NavDrawerLayout>(R.id.drawerLayout).endSearchMode()
            }
            idleMainLooper()
            scenario.onActivity { activity -> searchPill(activity).isShown shouldBe true }
        }
    }

    @Test
    fun search_submit_keepsFilterAndLeavesField() {
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            scenario.onActivity { activity ->
                activity.tapHomeSearchPill()
                searchField(activity).hasFocus() shouldBe true
                searchField(activity).text = "no such app"
                searchField(activity).onEditorAction(EditorInfo.IME_ACTION_SEARCH)
            }
            idleMainLooper()
            scenario.onActivity { activity ->
                searchField(activity).hasFocus() shouldBe false
                activity.findViewById<View>(R.id.noEntryView).visibility shouldBe View.VISIBLE
                settings.search shouldBe "no such app"
            }
        }
    }

    @Test
    fun searchPill_noSpeechApp_hasNoVoiceButton() {
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            idleMainLooper()
            scenario.onActivity { activity ->
                activity.findViewById<View>(oneuiDesignR.id.oui_des_search_voice_btn).visibility shouldBe View.GONE
            }
        }
    }

    @Test
    fun searchPill_speechApp_hasVoiceButton() {
        val recognizer = ComponentName("com.speech", "com.speech.Recognizer")
        shadowOf(context.packageManager).run {
            addActivityIfNotPresent(recognizer)
            addIntentFilterForActivity(
                recognizer,
                IntentFilter(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply { addCategory(Intent.CATEGORY_DEFAULT) },
            )
        }
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            idleMainLooper()
            scenario.onActivity { activity ->
                activity.findViewById<View>(oneuiDesignR.id.oui_des_search_voice_btn).isShown shouldBe true
            }
        }
    }

    @Test
    fun searchPill_isNamedButtonForAccessibility() {
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            idleMainLooper()
            scenario.onActivity { activity ->
                val node = searchPill(activity).createAccessibilityNodeInfo()
                node.isClickable shouldBe true
                node.contentDescription.toString() shouldBe "Search"
            }
        }
    }

    @Test
    fun toolbar_hasNoMagnifier() {
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            scenario.onActivity { activity -> optionsMenu(activity).children.none { it.title == "Search" } shouldBe true }
        }
    }

    @Test
    fun onOptionsItemSelected_unknownItem_returnsFalseWithoutSearch() {
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            scenario.onActivity { activity ->
                val item = RoboMenuItem(android.R.id.home)
                activity.onOptionsItemSelected(item) shouldBe false
                activity.findViewById<NavDrawerLayout>(R.id.drawerLayout).isSearchMode shouldBe false
            }
        }
    }

    @Test
    fun search_queryWithoutMatch_showsNoEntryViewAndStoresQuery() {
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            scenario.onActivity { activity ->
                activity.tapHomeSearchPill()
            }
            onView(withId(appcompatR.id.search_src_text)).perform(replaceText("test"))
            idleMainLooper()
            scenario.onActivity { activity ->
                activity.findViewById<NoEntryView>(R.id.noEntryView).visibility shouldBe View.VISIBLE
                settings.search shouldBe "test"
            }
        }
    }

    @Test
    fun appList_empty_showsNoResultsFoundInsteadOfList() {
        lookup.installedAppsResult = Result.success(emptyList())
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            idleMainLooper()
            scenario.onActivity { activity ->
                activity.findViewById<NoEntryView>(R.id.noEntryView).visibility shouldBe View.VISIBLE
                activity.findViewById<NoEntryView>(R.id.noEntryView).text shouldBe "No results found"
                activity.findViewById<View>(R.id.appPicker).visibility shouldBe View.GONE
            }
        }
    }

    @Test
    fun appList_failed_showsNoResultsFoundInsteadOfList() {
        lookup.installedAppsResult = Result.failure(RuntimeException("test"))
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            idleMainLooper()
            scenario.onActivity { activity ->
                activity.findViewById<NoEntryView>(R.id.noEntryView).visibility shouldBe View.VISIBLE
                activity.findViewById<NoEntryView>(R.id.noEntryView).text shouldBe "No results found"
                activity.findViewById<View>(R.id.appPicker).visibility shouldBe View.GONE
            }
        }
    }

    @Test
    fun apkImport_invalid_showsToastOnce() {
        importer.addDocument(Uri.parse("content://test"), "not an apk")
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            scenario.onActivity { activity ->
                ViewModelProvider(activity)[MainViewModel::class.java].onApkPicked(Uri.parse("content://test"))
            }
            idleMainLooper()
            scenario.onActivity { activity ->
                ShadowToast.shownToastCount() shouldBe 1
                ShadowToast.getTextOfLatestToast() shouldBe "No valid file selected"
                ViewModelProvider(activity)[MainViewModel::class.java].apkImport.value shouldBe ApkImport.Idle
            }
        }
    }

    @Test
    fun apkImport_imported_startsIconActivity() {
        importer.addApk(Uri.parse("content://test"), "com.test")
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            scenario.onActivity { activity ->
                ViewModelProvider(activity)[MainViewModel::class.java]
                    .onApkPicked(Uri.parse("content://test"))
            }
            idleMainLooper()
            scenario.onActivity { activity ->
                val started = shadowOf(activity).nextStartedActivityForResult!!
                started.shouldBePlainStart(IconActivity::class.java)
                val extra =
                    IntentCompat.getParcelableExtra(
                        started.intent,
                        IconActivity.KEY_APPLICATION_INFO,
                        ApplicationInfo::class.java,
                    )!!
                extra.packageName shouldBe "com.test"
                started.intent.getStringExtra(IconActivity.KEY_ACTIVITY_NAME) shouldBe ""
                ViewModelProvider(activity)[MainViewModel::class.java].apkImport.value shouldBe ApkImport.Idle
            }
        }
    }

    @Test
    fun apkImport_invalidWhilePaused_showsToastOnceAfterRecreation() {
        importer.addDocument(Uri.parse("content://test"), "not an apk")
        val controller = Robolectric.buildActivity(MainActivity::class.java).setup().pause()
        try {
            val paused = controller.get()
            ViewModelProvider(paused)[MainViewModel::class.java].onApkPicked(Uri.parse("content://test"))
            idleMainLooper()
            ShadowToast.shownToastCount() shouldBe 0
            controller.recreate()
            idleMainLooper()
            controller.resume()
            idleMainLooper()
            val recreated = controller.get()
            recreated shouldNotBeSameInstanceAs paused
            ShadowToast.shownToastCount() shouldBe 1
            ShadowToast.getTextOfLatestToast() shouldBe "No valid file selected"
            ViewModelProvider(recreated)[MainViewModel::class.java].apkImport.value shouldBe ApkImport.Idle
        } finally {
            controller.destroy()
        }
    }

    @Test
    fun apkImport_importedWhilePaused_startsIconActivityOnceAfterRecreation() {
        importer.addApk(Uri.parse("content://test"), "com.test")
        val controller = Robolectric.buildActivity(MainActivity::class.java).setup().pause()
        try {
            val paused = controller.get()
            ViewModelProvider(paused)[MainViewModel::class.java].onApkPicked(Uri.parse("content://test"))
            idleMainLooper()
            shadowOf(paused).nextStartedActivity shouldBe null
            controller.recreate()
            idleMainLooper()
            controller.resume()
            idleMainLooper()
            val recreated = controller.get()
            recreated shouldNotBeSameInstanceAs paused
            val shadowActivity = shadowOf(recreated)
            shadowActivity.nextStartedActivity?.component?.className shouldBe IconActivity::class.java.name
            shadowActivity.nextStartedActivity shouldBe null
            ViewModelProvider(recreated)[MainViewModel::class.java].apkImport.value shouldBe ApkImport.Idle
        } finally {
            controller.destroy()
        }
    }

    @Test
    fun apkImport_latchDropsLaunch_opensIconActivityOnNextResume() {
        importer.addApk(Uri.parse("content://test"), "com.test")
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            scenario.moveToState(Lifecycle.State.STARTED)
            scenario.onActivity { activity ->
                ViewModelProvider(activity)[MainViewModel::class.java].onApkPicked(Uri.parse("content://test"))
                activity.singleLaunchActivity(Intent(activity, CommonUtilsAboutActivity::class.java)) shouldBe true
            }
            scenario.moveToState(Lifecycle.State.RESUMED)
            idleMainLooper()
            scenario.onActivity { activity ->
                val shadowActivity = shadowOf(activity)
                shadowActivity.nextStartedActivity?.component?.className shouldBe CommonUtilsAboutActivity::class.java.name
                shadowActivity.nextStartedActivity shouldBe null
                ViewModelProvider(activity)[MainViewModel::class.java]
                    .apkImport.value
                    .shouldBeInstanceOf<ApkImport.Imported>()
                    .applicationInfo.packageName shouldBe "com.test"
            }
            scenario.returnFromLaunchedScreen()
            idleMainLooper()
            scenario.onActivity { activity ->
                shadowOf(activity).nextStartedActivity?.component?.className shouldBe IconActivity::class.java.name
                ViewModelProvider(activity)[MainViewModel::class.java].apkImport.value shouldBe ApkImport.Idle
            }
        }
    }

    @Test
    fun phone_threeDotMenu_hasItsEntriesInOrder() {
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            scenario.onActivity { activity ->
                menuTitles(activity) shouldBe listOf("Select apps", "Extract icon from APK", "About GetIcon", "About me", "Settings")
            }
        }
    }

    @Test
    @Config(qualifiers = "+de")
    fun phone_threeDotMenu_hasGermanTitles() {
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            scenario.onActivity { activity ->
                menuTitles(activity) shouldBe
                    listOf("Apps auswählen", "Icon aus APK extrahieren", "Über GetIcon", "Über mich", "Einstellungen")
            }
        }
    }

    @Test
    fun phone_drawer_isDisabled() {
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            idleMainLooper()
            scenario.onActivity { activity ->
                val drawerLayout = activity.findViewById<NavDrawerLayout>(R.id.drawerLayout)
                drawerLayout.isDrawerLocked() shouldBe true
                drawerLayout.showNavigationButton shouldBe false
            }
        }
    }

    @Test
    @Config(qualifiers = "sw600dp")
    fun tablet_drawer_isEnabled_andMenuHasNoEntries() {
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            idleMainLooper()
            scenario.onActivity { activity ->
                activity.findViewById<NavDrawerLayout>(R.id.drawerLayout).isDrawerLocked() shouldBe false
                menuTitles(activity) shouldBe emptyList()
            }
        }
    }

    @Test
    @Config(qualifiers = "sw600dp")
    fun tablet_drawer_startsClosedWithSettingsOnTop() {
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            idleMainLooper()
            scenario.onActivity { activity ->
                activity.findViewById<NavDrawerLayout>(R.id.drawerLayout).isOpen shouldBe false
                val settingsRow = activity.findViewById<View>(R.id.commonutils_settings_dest)
                val otherRows =
                    listOf(
                        R.id.select_apps_dest,
                        R.id.extract_icon_from_apk_dest,
                        R.id.commonutils_about_dest,
                        R.id.commonutils_about_me_dest,
                    ).map { activity.findViewById<View>(it) }
                otherRows.forEach { it.topInWindow() shouldBeGreaterThan settingsRow.topInWindow() }
            }
        }
    }

    @Test
    fun phone_updateAvailable_aboutEntryHasBadge() {
        mockkStatic(Context::onAppUpdateAvailable)
        every { any<Context>().onAppUpdateAvailable(any()) } answers { secondArg<() -> Unit>()() }
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            scenario.onActivity { activity ->
                menuEntry(activity, R.id.commonutils_about_dest).badgeText shouldBe ""
                menuEntry(activity, R.id.commonutils_settings_dest).badgeText shouldBe null
            }
        }
    }

    @Test
    fun recreatedFromTablet_drawerIsClosed() {
        val saved = Bundle()
        RuntimeEnvironment.setQualifiers("sw600dp")
        val tablet = Robolectric.buildActivity(MainActivity::class.java).setup()
        try {
            tablet.get().findViewById<NavDrawerLayout>(R.id.drawerLayout).setDrawerOpen(true, animate = false)
            idleMainLooper()
            tablet.get().findViewById<NavDrawerLayout>(R.id.drawerLayout).isOpen shouldBe true
            tablet.saveInstanceState(saved)
        } finally {
            tablet.destroy()
        }
        RuntimeEnvironment.setQualifiers("sw411dp-w411dp-h923dp")
        val phone = Robolectric.buildActivity(MainActivity::class.java).setup(saved)
        try {
            idleMainLooper()
            phone.get().findViewById<NavDrawerLayout>(R.id.drawerLayout).isOpen shouldBe false
        } finally {
            phone.destroy()
        }
    }

    @Test
    fun menuItem_extractApk_launchesFilePicker() {
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            scenario.onActivity { activity ->
                menuEntry(activity, R.id.extract_icon_from_apk_dest).invoke() shouldBe true
                shadowOf(activity).nextStartedActivityForResult?.intent?.type shouldBe
                    "application/vnd.android.package-archive"
            }
        }
    }

    @Test
    fun menuItem_extractApkTwice_launchesFilePickerOnce() {
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            scenario.onActivity { activity ->
                val extractItem = menuEntry(activity, R.id.extract_icon_from_apk_dest)
                extractItem.invoke()
                extractItem.invoke()
                val shadowActivity = shadowOf(activity)
                shadowActivity.nextStartedActivityForResult?.intent?.type shouldBe "application/vnd.android.package-archive"
                shadowActivity.nextStartedActivityForResult shouldBe null
            }
        }
    }

    @Test
    fun pickedApk_resultWhilePaused_startsIconActivityOnResume() {
        importer.addApk(Uri.parse("content://test.apk"), "com.test")
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            lateinit var pickerIntent: Intent
            scenario.onActivity { activity ->
                menuEntry(activity, R.id.extract_icon_from_apk_dest).invoke()
                pickerIntent = shadowOf(activity).nextStartedActivity
            }
            scenario.moveToState(Lifecycle.State.STARTED)
            scenario.onActivity { activity ->
                shadowOf(activity).receiveResult(pickerIntent, Activity.RESULT_OK, Intent().setData(Uri.parse("content://test.apk")))
            }
            idleMainLooper()
            scenario.onActivity { activity -> shadowOf(activity).nextStartedActivity shouldBe null }
            scenario.moveToState(Lifecycle.State.RESUMED)
            idleMainLooper()
            scenario.onActivity { activity ->
                shadowOf(activity).nextStartedActivity?.component?.className shouldBe IconActivity::class.java.name
            }
        }
    }

    @Test
    @Config(qualifiers = "sw600dp")
    fun drawerItem_doubleTap_navigatesOnce() {
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            scenario.onActivity { activity ->
                val aboutItem = drawerItem(activity, R.id.commonutils_about_dest)
                aboutItem.invoke() shouldBe true
                aboutItem.invoke() shouldBe false
                val shadowActivity = shadowOf(activity)
                shadowActivity.nextStartedActivity?.component?.className shouldBe CommonUtilsAboutActivity::class.java.name
                shadowActivity.nextStartedActivity shouldBe null
            }
        }
    }

    @Test
    fun menuItem_settings_doubleTap_startsOnce() {
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            scenario.onActivity { activity ->
                val settingsItem = menuEntry(activity, R.id.commonutils_settings_dest)
                settingsItem.invoke()
                settingsItem.invoke()
                val shadowActivity = shadowOf(activity)
                shadowActivity.nextStartedActivity?.component?.className shouldBe CommonUtilsSettingsActivity::class.java.name
                shadowActivity.nextStartedActivity shouldBe null
            }
        }
    }

    @Test
    fun menuItem_about_navigates() {
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            scenario.onActivity { activity ->
                menuEntry(activity, R.id.commonutils_about_dest).invoke() shouldBe true
                shadowOf(activity).nextStartedActivity?.component?.className shouldBe CommonUtilsAboutActivity::class.java.name
            }
        }
    }

    @Test
    fun menuItem_aboutMe_navigates() {
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            scenario.onActivity { activity ->
                menuEntry(activity, R.id.commonutils_about_me_dest).invoke() shouldBe true
                shadowOf(activity).nextStartedActivity?.component?.className shouldBe CommonUtilsAboutMeActivity::class.java.name
            }
        }
    }

    @Test
    fun menuItem_settings_navigates() {
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            scenario.onActivity { activity ->
                menuEntry(activity, R.id.commonutils_settings_dest).invoke() shouldBe true
                shadowOf(activity).nextStartedActivity?.component?.className shouldBe CommonUtilsSettingsActivity::class.java.name
            }
        }
    }

    private fun navigate(
        itemId: Int,
        isOneUi: Boolean,
        entry: (MainActivity, Int) -> MenuItemImpl = ::drawerItem,
    ): IntentForResult {
        mockkStatic(DeviceInfo::class)
        every { DeviceInfo.isOneUI() } returns isOneUi
        var started: IntentForResult? = null
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            scenario.onActivity { activity ->
                entry(activity, itemId).invoke() shouldBe true
                started = shadowOf(activity).nextStartedActivityForResult
            }
        }
        return started!!
    }

    private fun IntentForResult.shouldBePopOver(cls: Class<*>) = intent.shouldBePopOverTo(cls, options)

    private fun IntentForResult.shouldBePlainStart(cls: Class<*>) = intent.shouldBePlainStartTo(cls, options)

    @Test
    @Config(qualifiers = "sw600dp")
    fun navItem_about_oneUiTablet_popsOver() {
        navigate(R.id.commonutils_about_dest, isOneUi = true)
            .shouldBePopOver(CommonUtilsAboutActivity::class.java)
    }

    @Test
    @Config(qualifiers = "sw600dp")
    fun navItem_aboutMe_oneUiTablet_popsOver() {
        navigate(R.id.commonutils_about_me_dest, isOneUi = true)
            .shouldBePopOver(CommonUtilsAboutMeActivity::class.java)
    }

    @Test
    @Config(qualifiers = "sw600dp")
    fun navItem_settings_oneUiTablet_popsOver() {
        navigate(R.id.commonutils_settings_dest, isOneUi = true)
            .shouldBePopOver(CommonUtilsSettingsActivity::class.java)
    }

    @Test
    @Config(qualifiers = "sw600dp")
    fun navItem_settings_nonOneUiTablet_startsPlainly() {
        navigate(R.id.commonutils_settings_dest, isOneUi = false)
            .shouldBePlainStart(CommonUtilsSettingsActivity::class.java)
    }

    @Test
    @Config(qualifiers = "sw599dp")
    fun menuItem_settings_oneUiPhone_startsPlainly() {
        navigate(R.id.commonutils_settings_dest, isOneUi = true, entry = ::menuEntry)
            .shouldBePlainStart(CommonUtilsSettingsActivity::class.java)
    }

    @Test
    fun menuItem_leaks_opensLeakCanary() {
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            scenario.onActivity { activity ->
                menuEntry(activity, R.id.leaks_dest).invoke() shouldBe true
                shadowOf(activity)
                    .nextStartedActivity
                    ?.component
                    ?.className
                    ?.contains("leakcanary", ignoreCase = true) shouldBe true
            }
        }
    }

    @Test
    fun navItem_unknown_returnsFalse() {
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            scenario.onActivity { activity ->
                activity.onNavigationItemSelected(RoboMenuItem(-1)) shouldBe false
                shadowOf(activity).nextStartedActivity shouldBe null
            }
        }
    }

    @Test
    fun appTap_installedApp_startsIconActivityPlainly() {
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            idleMainLooper()
            scenario.onActivity { activity -> clickApp(activity, activity.packageName) }
            idleMainLooper()
            scenario.onActivity { activity ->
                shadowOf(activity).nextStartedActivityForResult!!.shouldBePlainStart(IconActivity::class.java)
            }
        }
    }

    @Test
    fun appTap_activityStoppedBeforeLookupEnds_opensIconActivityAfterRestart() {
        val controller = Robolectric.buildActivity(MainActivity::class.java).setup()
        try {
            idleMainLooper()
            val activity = controller.get()
            val lookupGate = holdLookups()
            clickApp(activity, activity.packageName)
            controller.pause().stop()
            lookupGate.complete(Unit)
            idleMainLooper()
            controller.restart().start().resume()
            idleMainLooper()
            shadowOf(activity).nextStartedActivity?.component?.className shouldBe IconActivity::class.java.name
        } finally {
            controller.destroy()
        }
    }

    @Test
    fun appTap_doubleTap_startsIconActivityOnce() {
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            idleMainLooper()
            val lookupGate = holdLookups()
            scenario.onActivity { activity ->
                clickApp(activity, activity.packageName)
                clickApp(activity, activity.packageName)
            }
            lookupGate.complete(Unit)
            idleMainLooper()
            scenario.onActivity { activity ->
                val shadowActivity = shadowOf(activity)
                shadowActivity.nextStartedActivity?.component?.className shouldBe IconActivity::class.java.name
                shadowActivity.nextStartedActivity shouldBe null
            }
        }
    }

    @Test
    fun appTap_secondAppTappedDuringLookup_opensFirstApp() {
        addMissingApp()
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            idleMainLooper()
            val lookupGate = holdLookups()
            scenario.onActivity { activity ->
                clickApp(activity, activity.packageName)
                clickApp(activity, MISSING_PACKAGE)
            }
            lookupGate.complete(Unit)
            idleMainLooper()
            scenario.onActivity { activity ->
                val started = shadowOf(activity).nextStartedActivity
                val applicationInfo =
                    IntentCompat.getParcelableExtra(
                        started,
                        IconActivity.KEY_APPLICATION_INFO,
                        ApplicationInfo::class.java,
                    )
                applicationInfo?.packageName shouldBe activity.packageName
                started.getStringExtra(IconActivity.KEY_ACTIVITY_NAME) shouldBe MainActivity::class.java.name
            }
            ShadowToast.shownToastCount() shouldBe 0
        }
    }

    @Test
    fun appTap_latchDropsLaunch_opensIconActivityOnNextResume() {
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            idleMainLooper()
            val lookupGate = holdLookups()
            scenario.onActivity { activity ->
                clickApp(activity, activity.packageName)
                activity.singleLaunchActivity(Intent(activity, CommonUtilsAboutActivity::class.java)) shouldBe true
            }
            lookupGate.complete(Unit)
            idleMainLooper()
            scenario.onActivity { activity ->
                val shadowActivity = shadowOf(activity)
                shadowActivity.nextStartedActivity?.component?.className shouldBe CommonUtilsAboutActivity::class.java.name
                shadowActivity.nextStartedActivity shouldBe null
                ViewModelProvider(activity)[MainViewModel::class.java].appLookup.value.shouldBeInstanceOf<AppLookup.Found>()
            }
            scenario.returnFromLaunchedScreen()
            idleMainLooper()
            scenario.onActivity { activity ->
                shadowOf(activity).nextStartedActivity?.component?.className shouldBe IconActivity::class.java.name
                ViewModelProvider(activity)[MainViewModel::class.java].appLookup.value shouldBe AppLookup.Idle
            }
        }
    }

    @Test
    fun appTap_rotationDuringLookup_opensIconActivityFromRecreatedActivity() {
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            idleMainLooper()
            val lookupGate = holdLookups()
            scenario.onActivity { activity -> clickApp(activity, activity.packageName) }
            scenario.recreate()
            lookupGate.complete(Unit)
            idleMainLooper()
            scenario.onActivity { activity ->
                val shadowActivity = shadowOf(activity)
                shadowActivity.nextStartedActivity?.component?.className shouldBe IconActivity::class.java.name
                shadowActivity.nextStartedActivity shouldBe null
            }
        }
    }

    @Test
    fun appTap_doubleTapOnMissingPackage_showsOneToast() {
        addMissingApp()
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            idleMainLooper()
            val lookupGate = holdLookups()
            scenario.onActivity { activity ->
                clickApp(activity, MISSING_PACKAGE)
                clickApp(activity, MISSING_PACKAGE)
            }
            lookupGate.complete(Unit)
            idleMainLooper()
            ShadowToast.shownToastCount() shouldBe 1
        }
    }

    @Test
    fun appTap_packageNotFound_showsToast() {
        addMissingApp()
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            idleMainLooper()
            scenario.onActivity { activity -> clickApp(activity, MISSING_PACKAGE) }
            idleMainLooper()
            scenario.onActivity { activity ->
                ShadowToast.getTextOfLatestToast() shouldBe "App not found"
            }
        }
    }

    @Test
    fun splash_appListLoading_staysOnScreen() {
        holdLookups()
        val controller =
            Robolectric
                .buildActivity(MainActivity::class.java)
                .create()
                .start()
                .resume()
        try {
            idleMainLooper()
            controller.get().isSplashKept() shouldBe true
        } finally {
            controller.destroy()
        }
    }

    @Test
    fun splash_appListSettled_leaves() {
        val controller =
            Robolectric
                .buildActivity(MainActivity::class.java)
                .create()
                .start()
                .resume()
        try {
            idleMainLooper()
            controller.get().isSplashKept() shouldBe false
        } finally {
            controller.destroy()
        }
    }

    @Test
    fun splash_appListEmpty_leaves() {
        lookup.installedAppsResult = Result.success(emptyList())
        val controller =
            Robolectric
                .buildActivity(MainActivity::class.java)
                .create()
                .start()
                .resume()
        try {
            idleMainLooper()
            controller.get().isSplashKept() shouldBe false
        } finally {
            controller.destroy()
        }
    }

    @Test
    fun splash_appListFailed_leaves() {
        lookup.installedAppsResult = Result.failure(RuntimeException("test"))
        val controller =
            Robolectric
                .buildActivity(MainActivity::class.java)
                .create()
                .start()
                .resume()
        try {
            idleMainLooper()
            controller.get().isSplashKept() shouldBe false
        } finally {
            controller.destroy()
        }
    }

    @Test
    fun fullyDrawn_appListSettled_reported() {
        val controller =
            Robolectric
                .buildActivity(MainActivity::class.java)
                .create()
                .start()
                .resume()
                .visible()
        try {
            idleMainLooper()
            controller.get().fullyDrawnReporter.isFullyDrawnReported shouldBe true
        } finally {
            controller.destroy()
        }
    }

    @Test
    fun fullyDrawn_appListLoading_notReportedUntilSettled() {
        val gate = holdLookups()
        // The splash pre-draw listener cancels every frame while the list loads; an unpaused choreographer
        // queues each next frame as already due, so idle() never ends. Paused, idleFor(frame) steps one vsync.
        ShadowChoreographer.setPaused(true)
        val controller =
            Robolectric
                .buildActivity(MainActivity::class.java)
                .create()
                .start()
                .resume()
                .visible()
        val looper = shadowOf(Looper.getMainLooper())
        val frame = ShadowChoreographer.getFrameDelay()
        try {
            idleMainLooper()
            looper.idleFor(frame)
            controller.get().fullyDrawnReporter.isFullyDrawnReported shouldBe false
            gate.complete(Unit)
            idleMainLooper()
            looper.idleFor(frame)
            controller.get().fullyDrawnReporter.isFullyDrawnReported shouldBe true
        } finally {
            controller.destroy()
            ShadowChoreographer.setPaused(false)
        }
    }

    @Test
    fun fullyDrawn_appListEmpty_reported() {
        lookup.installedAppsResult = Result.success(emptyList())
        val controller =
            Robolectric
                .buildActivity(MainActivity::class.java)
                .create()
                .start()
                .resume()
                .visible()
        try {
            idleMainLooper()
            controller.get().fullyDrawnReporter.isFullyDrawnReported shouldBe true
        } finally {
            controller.destroy()
        }
    }

    @Test
    fun fullyDrawn_appListFailed_reported() {
        lookup.installedAppsResult = Result.failure(RuntimeException("test"))
        val controller =
            Robolectric
                .buildActivity(MainActivity::class.java)
                .create()
                .start()
                .resume()
                .visible()
        try {
            idleMainLooper()
            controller.get().fullyDrawnReporter.isFullyDrawnReported shouldBe true
        } finally {
            controller.destroy()
        }
    }

    @Test
    fun splash_restoredSearchWithoutHits_leaves() {
        settings.search = "no such app"
        val saved = Bundle()
        val first = Robolectric.buildActivity(MainActivity::class.java).setup()
        try {
            idleMainLooper()
            first.get().tapHomeSearchPill()
            first.saveInstanceState(saved)
        } finally {
            first.destroy()
        }
        val gate = holdLookups()
        val second =
            Robolectric
                .buildActivity(MainActivity::class.java)
                .create(saved)
                .start()
                .resume()
        try {
            idleMainLooper()
            second.get().isSplashKept() shouldBe true
            gate.complete(Unit)
            idleMainLooper()
            second.get().isSplashKept() shouldBe false
        } finally {
            second.destroy()
        }
    }

    @Test
    fun splash_restoredDuringLoad_staysThenLeaves() {
        val gate = holdLookups()
        val saved = Bundle()
        val first =
            Robolectric
                .buildActivity(MainActivity::class.java)
                .create()
                .start()
                .resume()
        try {
            idleMainLooper()
            first.get().isSplashKept() shouldBe true
            first.saveInstanceState(saved)
        } finally {
            first.destroy()
        }
        val second =
            Robolectric
                .buildActivity(MainActivity::class.java)
                .create(saved)
                .start()
                .resume()
        try {
            idleMainLooper()
            second.get().isSplashKept() shouldBe true
            gate.complete(Unit)
            idleMainLooper()
            second.get().isSplashKept() shouldBe false
        } finally {
            second.destroy()
        }
    }

    @Test
    fun splash_rotationDuringLoad_staysThenLeaves() {
        val gate = holdLookups()
        val controller =
            Robolectric
                .buildActivity(MainActivity::class.java)
                .create()
                .start()
                .resume()
        try {
            idleMainLooper()
            controller.get().isSplashKept() shouldBe true
            controller.configurationChange(
                Configuration(controller.get().resources.configuration).apply { orientation = Configuration.ORIENTATION_LANDSCAPE },
            )
            idleMainLooper()
            controller.get().isSplashKept() shouldBe true
            gate.complete(Unit)
            idleMainLooper()
            controller.get().isSplashKept() shouldBe false
        } finally {
            controller.destroy()
        }
    }

    @Test
    fun splash_recreatedAfterLoad_leaves() {
        val controller =
            Robolectric
                .buildActivity(MainActivity::class.java)
                .create()
                .start()
                .resume()
        try {
            idleMainLooper()
            controller.get().isSplashKept() shouldBe false
            controller.recreate()
            idleMainLooper()
            controller.get().isSplashKept() shouldBe false
        } finally {
            controller.destroy()
        }
    }

    @Test
    fun splash_returnFromIconScreen_leaves() {
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            idleMainLooper()
            scenario.onActivity { activity -> clickApp(activity, activity.packageName) }
            idleMainLooper()
            scenario.moveToState(Lifecycle.State.CREATED)
            scenario.moveToState(Lifecycle.State.RESUMED)
            idleMainLooper()
            scenario.onActivity { activity -> activity.isSplashKept() shouldBe false }
        }
    }

    private fun pickerSubmitCount(): Int =
        ShadowLog.getLogsForTag("SeslAppPicker.SeslAppPickerGridView").count { it.msg.startsWith("submitList=") }

    private fun MainActivity.pickerRowCount(): Int = findViewById<RecyclerView>(R.id.appPicker).adapter!!.itemCount

    @Test
    fun appList_sameListRedeliveredAfterRestart_isNotSubmittedAgain() {
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            idleMainLooper()
            scenario.onActivity { activity -> activity.pickerRowCount() shouldBe 1 }
            pickerSubmitCount() shouldBe 1
            scenario.moveToState(Lifecycle.State.CREATED)
            scenario.moveToState(Lifecycle.State.RESUMED)
            idleMainLooper()
            pickerSubmitCount() shouldBe 1
        }
    }

    @Test
    fun appList_sameListInRecreatedActivity_isSubmitted() {
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            idleMainLooper()
            pickerSubmitCount() shouldBe 1
            scenario.recreate()
            idleMainLooper()
            pickerSubmitCount() shouldBe 2
            scenario.onActivity { activity ->
                activity.pickerRowCount() shouldBe 1
            }
        }
    }

    @Test
    fun appList_loadedAfterLoading_isSubmitted() {
        val gate = holdLookups()
        val controller =
            Robolectric
                .buildActivity(MainActivity::class.java)
                .create()
                .start()
                .resume()
        try {
            idleMainLooper()
            controller.get().pickerRowCount() shouldBe 0
            gate.complete(Unit)
            idleMainLooper()
            controller.get().pickerRowCount() shouldBe 1
        } finally {
            controller.destroy()
        }
    }

    @Test
    fun loadInstalledApps_onError_showsErrorOnceAcrossRecreation() {
        lookup.installedAppsResult = Result.failure(RuntimeException("test"))
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            idleMainLooper()
            scenario.state shouldBe Lifecycle.State.RESUMED
            scenario.onActivity { activity ->
                ShadowToast.shownToastCount() shouldBe 1
                ShadowToast.getTextOfLatestToast() shouldBe activity.getString(commonutilsAndroidR.string.commonutils_error)
                ViewModelProvider(activity)[MainViewModel::class.java].installedApps.value shouldBe
                    InstalledApps.Failed(handled = true)
            }
            scenario.recreate()
            idleMainLooper()
            ShadowToast.shownToastCount() shouldBe 1
        }
    }

    @Test
    fun loadInstalledApps_errorBeforeResume_showsErrorOnceAfterRecreation() {
        lookup.installedAppsResult = Result.failure(RuntimeException("test"))
        val controller = Robolectric.buildActivity(MainActivity::class.java).create().start()
        try {
            idleMainLooper()
            controller.stop()
            ShadowToast.shownToastCount() shouldBe 0
            controller.recreate()
            idleMainLooper()
            controller.restart().start().resume()
            idleMainLooper()
            ShadowToast.shownToastCount() shouldBe 1
            ShadowToast.getTextOfLatestToast() shouldBe controller.get().getString(commonutilsAndroidR.string.commonutils_error)
        } finally {
            controller.destroy()
        }
    }

    @Test
    fun loadInstalledApps_foreignCancellationException_showsErrorToast() {
        lookup.installedAppsResult = Result.failure(CancellationException("cancelled"))
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            idleMainLooper()
            scenario.state shouldBe Lifecycle.State.RESUMED
            ShadowToast.shownToastCount() shouldBe 1
            ShadowToast.getTextOfLatestToast() shouldBe "Error"
            scenario.onActivity { activity ->
                ViewModelProvider(activity)[MainViewModel::class.java].installedApps.value shouldBe
                    InstalledApps.Failed(handled = true)
            }
        }
    }

    private companion object {
        const val MISSING_PACKAGE = "com.nonexistent.pkg.test"
        const val APPS_BEYOND_ONE_SCREEN = 80
    }
}

private fun View.topInWindow(): Int = IntArray(2).also(::getLocationInWindow)[1]

private fun View.bottomInWindow(): Int = topInWindow() + height
