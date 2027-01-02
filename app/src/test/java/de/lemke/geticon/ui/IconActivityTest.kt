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
import android.content.ClipboardManager
import android.content.DialogInterface
import android.content.Intent
import android.content.res.Configuration
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.Insets
import android.graphics.Rect
import android.net.Uri
import android.os.Environment
import android.os.Looper
import android.provider.Settings
import android.text.Spanned
import android.text.style.TextAppearanceSpan
import android.view.HapticFeedbackConstants
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.WindowInsets
import android.view.accessibility.AccessibilityNodeInfo
import android.widget.Button
import android.widget.EditText
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.PopupMenu
import android.widget.TextView
import androidx.appcompat.widget.SwitchCompat
import androidx.core.content.IntentCompat
import androidx.core.graphics.drawable.toBitmap
import androidx.core.os.bundleOf
import androidx.core.view.children
import androidx.core.view.drawToBitmap
import androidx.core.widget.NestedScrollView
import androidx.lifecycle.ViewModelProvider
import androidx.picker3.app.SeslColorPickerDialog
import androidx.recyclerview.widget.RecyclerView
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import androidx.test.espresso.Espresso.onView
import androidx.test.espresso.action.ViewActions.pressImeActionButton
import androidx.test.espresso.action.ViewActions.replaceText
import androidx.test.espresso.matcher.ViewMatchers.withId
import androidx.test.ext.junit.runners.AndroidJUnit4
import dagger.hilt.android.testing.BindValue
import dagger.hilt.android.testing.HiltAndroidTest
import dagger.hilt.android.testing.HiltTestApplication
import dagger.hilt.android.testing.UninstallModules
import de.lemke.commonutils.HiltTestRule
import de.lemke.commonutils.PausableDispatcher
import de.lemke.commonutils.RecordingDocumentsProvider
import de.lemke.commonutils.ShadowFileProvider
import de.lemke.commonutils.cacheFileOf
import de.lemke.commonutils.cacheWriteUriPattern
import de.lemke.commonutils.data.SaveLocation
import de.lemke.commonutils.data.SettingsRepository
import de.lemke.commonutils.di.DefaultDispatcher
import de.lemke.commonutils.di.IoDispatcher
import de.lemke.commonutils.hasPngSignature
import de.lemke.commonutils.idleMainLooper
import de.lemke.commonutils.receivePickerResult
import de.lemke.commonutils.returnFromLaunchedScreen
import de.lemke.commonutils.ui.activity.CommonUtilsAboutActivity
import de.lemke.commonutils.ui.utils.BitmapExport
import de.lemke.commonutils.ui.utils.DocumentPick
import de.lemke.commonutils.ui.utils.FakeInAppReview
import de.lemke.commonutils.ui.utils.singleLaunchActivity
import de.lemke.geticon.R
import de.lemke.geticon.data.FakeAppIcon
import de.lemke.geticon.data.FakeIconRenderer
import de.lemke.geticon.data.IconRenderer
import de.lemke.geticon.data.UserSettings
import de.lemke.geticon.data.UserSettings.Companion.DEFAULT_BACKGROUND_COLOR
import de.lemke.geticon.di.AppCoroutinesModule
import de.lemke.geticon.di.IconRendererModule
import de.lemke.geticon.domain.model.IconLook
import de.lemke.geticon.domain.model.IconShape
import de.lemke.geticon.domain.model.IconSource
import de.lemke.geticon.ui.widget.SizeSeekBar
import io.kotest.matchers.floats.shouldBeGreaterThan
import io.kotest.matchers.floats.shouldBeLessThan
import io.kotest.matchers.ints.shouldBeGreaterThanOrEqual
import io.kotest.matchers.ints.shouldBeInRange
import io.kotest.matchers.ints.shouldBeLessThanOrEqual
import io.kotest.matchers.longs.shouldBeGreaterThan
import io.kotest.matchers.shouldBe
import io.kotest.matchers.shouldNotBe
import io.kotest.matchers.string.shouldMatch
import io.kotest.matchers.types.shouldBeInstanceOf
import io.kotest.matchers.types.shouldBeSameInstanceAs
import io.kotest.matchers.types.shouldNotBeSameInstanceAs
import java.io.File
import java.io.IOException
import java.time.Duration
import javax.inject.Inject
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlinx.coroutines.CompletableDeferred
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
import org.robolectric.shadows.ShadowChoreographer
import org.robolectric.shadows.ShadowDialog
import org.robolectric.shadows.ShadowToast
import de.lemke.commonutils.android.R as commonutilsAndroidR

@HiltAndroidTest
@RunWith(AndroidJUnit4::class)
@Config(application = HiltTestApplication::class, sdk = [36], shadows = [ShadowFileProvider::class])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@UninstallModules(AppCoroutinesModule::class, IconRendererModule::class)
class IconActivityTest {
    @get:Rule(order = 0)
    val hiltRule = HiltTestRule(this)

    private val appIcon = FakeAppIcon(testBitmap)
    private val renderer = FakeIconRenderer(appIcon)

    @BindValue
    @JvmField
    val iconRenderer: IconRenderer = renderer

    private val pausableIoDispatcher = PausableDispatcher(Dispatchers.Main)

    @BindValue
    @IoDispatcher
    @JvmField
    val ioDispatcher: CoroutineDispatcher = pausableIoDispatcher

    @BindValue
    @DefaultDispatcher
    @JvmField
    val defaultDispatcher: CoroutineDispatcher = Dispatchers.Main

    @Inject
    lateinit var settings: SettingsRepository

    @Inject
    lateinit var userSettings: UserSettings

    @Inject
    lateinit var inAppReview: FakeInAppReview

    @Before
    fun setup() {
        hiltRule.inject()
    }

    private fun pickDocument(
        activity: IconActivity,
        pick: DocumentPick,
    ) = ViewModelProvider(activity)[IconViewModel::class.java].onDocumentPicked(pick)

    private fun confirmRecentColor(slot: Int) {
        val dialog = ShadowDialog.getLatestDialog() as SeslColorPickerDialog
        dialog
            .requireViewById<ViewGroup>(androidx.picker.R.id.sesl_color_picker_used_color_item_list_layout)
            .getChildAt(slot)
            .performClick()
        dialog.getButton(DialogInterface.BUTTON_POSITIVE).performClick()
        idleMainLooper()
    }

    private fun pickRecentColor(
        activity: IconActivity,
        buttonId: Int,
    ) {
        val button = activity.findViewById<Button>(buttonId)
        button.isEnabled shouldBe true
        button.performClick()
        confirmRecentColor(slot = 1)
    }

    private fun appInfoIntent(): Intent {
        val context = ApplicationProvider.getApplicationContext<HiltTestApplication>()
        val appInfo = context.packageManager.getApplicationInfo(context.packageName, 0)
        return Intent(context, IconActivity::class.java).putExtra(IconActivity.KEY_APPLICATION_INFO, appInfo)
    }

    private fun launchWithAppInfo(): ActivityScenario<IconActivity> = ActivityScenario.launch(appInfoIntent())

    private fun launchWithoutAppInfo(): ActivityScenario<IconActivity> {
        val context = ApplicationProvider.getApplicationContext<HiltTestApplication>()
        return ActivityScenario.launch(Intent(context, IconActivity::class.java))
    }

    @Test
    fun back_inAppReviewAvailable_showsReviewAndFinishes() {
        launchWithAppInfo().use { scenario ->
            idleMainLooper()
            scenario.onActivity { activity ->
                activity.onBackPressedDispatcher.hasEnabledCallbacks() shouldBe true
                activity.onBackPressedDispatcher.onBackPressed()
                activity.onBackPressedDispatcher.hasEnabledCallbacks() shouldBe false
                inAppReview.calls shouldBe listOf(FakeInAppReview.Call.ShowOrFinish(activity))
            }
        }
    }

    @Test
    fun exit_noAppInfo_showsAppNotFoundAndFinishes() {
        launchWithoutAppInfo().use { scenario ->
            idleMainLooper()
            scenario.onActivity { activity ->
                ShadowToast.shownToastCount() shouldBe 1
                ShadowToast.getTextOfLatestToast() shouldBe "App not found"
                activity.isFinishing shouldBe true
                ViewModelProvider(activity)[IconViewModel::class.java].exit.value shouldBe IconExit.None
            }
        }
    }

    @Test
    fun exit_generateFailed_showsGenerationErrorAndFinishes() {
        failIconRendering()
        launchWithAppInfo().use { scenario ->
            idleMainLooper()
            scenario.onActivity { activity ->
                ShadowToast.shownToastCount() shouldBe 1
                ShadowToast.getTextOfLatestToast() shouldBe activity.getString(R.string.error_icon_generation_failed)
                activity.isFinishing shouldBe true
                ViewModelProvider(activity)[IconViewModel::class.java].exit.value shouldBe IconExit.None
            }
        }
    }

    @Test
    fun exit_regenerationFailsWhileStopped_showsErrorOnceAfterRecreationAndFinishes() {
        val controller = Robolectric.buildActivity(IconActivity::class.java, appInfoIntent()).setup()
        try {
            idleMainLooper()
            controller.pause().stop()
            failIconRendering()
            val stopped = controller.get()
            ViewModelProvider(stopped)[IconViewModel::class.java].onShapeSelected(IconShape.SQUARE)
            idleMainLooper()
            ShadowToast.shownToastCount() shouldBe 0
            controller.recreate()
            idleMainLooper()
            controller.restart().start().resume()
            idleMainLooper()
            val recreated = controller.get()
            recreated shouldNotBeSameInstanceAs stopped
            ShadowToast.shownToastCount() shouldBe 1
            ShadowToast.getTextOfLatestToast() shouldBe recreated.getString(R.string.error_icon_generation_failed)
            stopped.isFinishing shouldBe false
            recreated.isFinishing shouldBe true
            ViewModelProvider(recreated)[IconViewModel::class.java].exit.value shouldBe IconExit.None
        } finally {
            controller.destroy()
        }
    }

    @Test
    fun exit_regenerationFailsWhilePaused_waitsForResumeThenFinishes() {
        val controller = Robolectric.buildActivity(IconActivity::class.java, appInfoIntent()).setup()
        try {
            idleMainLooper()
            controller.pause()
            failIconRendering()
            val activity = controller.get()
            ViewModelProvider(activity)[IconViewModel::class.java].onShapeSelected(IconShape.SQUARE)
            idleMainLooper()
            ShadowToast.shownToastCount() shouldBe 0
            activity.isFinishing shouldBe false
            ViewModelProvider(activity)[IconViewModel::class.java].exit.value shouldBe IconExit.GenerateFailed
            controller.resume()
            idleMainLooper()
            ShadowToast.shownToastCount() shouldBe 1
            ShadowToast.getTextOfLatestToast() shouldBe activity.getString(R.string.error_icon_generation_failed)
            activity.isFinishing shouldBe true
            ViewModelProvider(activity)[IconViewModel::class.java].exit.value shouldBe IconExit.None
        } finally {
            controller.destroy()
        }
    }

    private fun failIconRendering() {
        appIcon.failure = IOException("test")
    }

    @Test
    fun onOptionsItemSelected_saveAsImage() {
        settings.imageSaveLocation = SaveLocation.CUSTOM
        launchWithAppInfo().use { scenario ->
            idleMainLooper()
            scenario.onActivity { activity ->
                val item = RoboMenuItem(R.id.menu_item_icon_save_as_image)
                activity.onOptionsItemSelected(item) shouldBe true
                val startedIntent = shadowOf(activity).nextStartedActivityForResult?.intent
                startedIntent?.action shouldBe Intent.ACTION_CREATE_DOCUMENT
                startedIntent?.type shouldBe "image/png"
            }
        }
    }

    @Test
    fun onOptionsItemSelected_share() {
        launchWithAppInfo().use { scenario ->
            idleMainLooper()
            scenario.onActivity { activity ->
                val item = RoboMenuItem(R.id.menu_item_icon_share)
                activity.onOptionsItemSelected(item) shouldBe true
            }
            idleMainLooper()
            scenario.onActivity { activity ->
                val startedIntent = shadowOf(activity).nextStartedActivity
                startedIntent?.action shouldBe Intent.ACTION_CHOOSER
                val innerIntent = IntentCompat.getParcelableExtra(startedIntent!!, Intent.EXTRA_INTENT, Intent::class.java)!!
                innerIntent.type shouldBe "image/png"
                val stream = IntentCompat.getParcelableExtra(innerIntent, Intent.EXTRA_STREAM, Uri::class.java)!!
                stream.toString() shouldMatch activity.cacheWriteUriPattern("icons", "share", "icon.png")
                activity.cacheFileOf(stream).length() shouldBeGreaterThan 0L
                innerIntent.flags and Intent.FLAG_GRANT_READ_URI_PERMISSION shouldBe Intent.FLAG_GRANT_READ_URI_PERMISSION
            }
        }
    }

    @Test
    fun saveAsImage_doubleTap_launchesDocumentPickerOnce() {
        launchWithAppInfo().use { scenario ->
            idleMainLooper()
            scenario.onActivity { activity ->
                val item = RoboMenuItem(R.id.menu_item_icon_save_as_image)
                activity.onOptionsItemSelected(item) shouldBe true
                activity.onOptionsItemSelected(item) shouldBe true
                val shadowActivity = shadowOf(activity)
                shadowActivity.nextStartedActivityForResult?.intent?.action shouldBe Intent.ACTION_CREATE_DOCUMENT
                shadowActivity.nextStartedActivityForResult shouldBe null
            }
        }
    }

    @Test
    fun share_doubleTap_opensShareSheetOnce() {
        launchWithAppInfo().use { scenario ->
            idleMainLooper()
            scenario.onActivity { activity ->
                val item = RoboMenuItem(R.id.menu_item_icon_share)
                activity.onOptionsItemSelected(item) shouldBe true
                activity.onOptionsItemSelected(item) shouldBe true
            }
            idleMainLooper()
            scenario.onActivity { activity ->
                val shadowActivity = shadowOf(activity)
                shadowActivity.nextStartedActivity?.action shouldBe Intent.ACTION_CHOOSER
                shadowActivity.nextStartedActivity shouldBe null
                File(activity.cacheDir, "share").walk().count { it.isFile } shouldBe 1
            }
        }
    }

    @Test
    fun share_whileCopyWrites_startsNothingAndShowsNoToast() {
        launchWithAppInfo().use { scenario ->
            idleMainLooper()
            pausableIoDispatcher.pause()
            scenario.onActivity { activity ->
                activity.findViewById<ImageView>(R.id.icon).performLongClick() shouldBe true
                activity.onOptionsItemSelected(RoboMenuItem(R.id.menu_item_icon_share)) shouldBe true
            }
            pausableIoDispatcher.resume()
            idleMainLooper()
            scenario.onActivity { activity ->
                shadowOf(activity).nextStartedActivity shouldBe null
                File(activity.cacheDir, "share").exists() shouldBe false
            }
            ShadowToast.shownToastCount() shouldBe 1
            ShadowToast.getTextOfLatestToast() shouldBe "Copied to clipboard"
        }
    }

    @Test
    fun share_rotationDuringWrite_opensShareSheetOnceInRecreatedActivity() {
        launchWithAppInfo().use { scenario ->
            idleMainLooper()
            pausableIoDispatcher.pause()
            scenario.onActivity { activity ->
                activity.onOptionsItemSelected(RoboMenuItem(R.id.menu_item_icon_share)) shouldBe true
            }
            scenario.recreate()
            pausableIoDispatcher.resume()
            idleMainLooper()
            scenario.onActivity { activity ->
                val shadowActivity = shadowOf(activity)
                shadowActivity.nextStartedActivity?.action shouldBe Intent.ACTION_CHOOSER
                shadowActivity.nextStartedActivity shouldBe null
            }
        }
    }

    @Test
    fun saveAsImage_fixedLocation_rotationDuringWrite_showsToastInRecreatedActivity() {
        settings.imageSaveLocation = SaveLocation.DOWNLOADS
        launchWithAppInfo().use { scenario ->
            idleMainLooper()
            pausableIoDispatcher.pause()
            scenario.onActivity { activity ->
                activity.onOptionsItemSelected(RoboMenuItem(R.id.menu_item_icon_save_as_image)) shouldBe true
            }
            scenario.recreate()
            pausableIoDispatcher.resume()
            idleMainLooper()
            ShadowToast.shownToastCount() shouldBe 1
            ShadowToast.getTextOfLatestToast() shouldBe "Image saved: Downloads"
        }
    }

    @Test
    fun share_latchDropsLaunch_keepsResultAndOpensShareSheetOnNextResume() {
        launchWithAppInfo().use { scenario ->
            idleMainLooper()
            pausableIoDispatcher.pause()
            scenario.onActivity { activity ->
                activity.onOptionsItemSelected(RoboMenuItem(R.id.menu_item_icon_share)) shouldBe true
                activity.singleLaunchActivity(Intent(activity, CommonUtilsAboutActivity::class.java)) shouldBe true
            }
            pausableIoDispatcher.resume()
            idleMainLooper()
            scenario.onActivity { activity ->
                val shadowActivity = shadowOf(activity)
                shadowActivity.nextStartedActivity?.component?.className shouldBe CommonUtilsAboutActivity::class.java.name
                shadowActivity.nextStartedActivity shouldBe null
                ViewModelProvider(activity)[IconViewModel::class.java]
                    .export.value
                    .shouldBeInstanceOf<BitmapExport.Share>()
            }
            scenario.returnFromLaunchedScreen()
            idleMainLooper()
            scenario.onActivity { activity ->
                shadowOf(activity).nextStartedActivity?.action shouldBe Intent.ACTION_CHOOSER
                ViewModelProvider(activity)[IconViewModel::class.java].export.value shouldBe BitmapExport.Idle
            }
        }
    }

    @Test
    fun saveAsImage_noDocumentPicker_showsSavingErrorOnceAcrossResume() {
        launchWithAppInfo().use { scenario ->
            idleMainLooper()
            shadowOf(ApplicationProvider.getApplicationContext<HiltTestApplication>()).checkActivities(true)
            scenario.onActivity { activity ->
                activity.onOptionsItemSelected(RoboMenuItem(R.id.menu_item_icon_save_as_image)) shouldBe true
            }
            idleMainLooper()
            ShadowToast.shownToastCount() shouldBe 1
            ShadowToast.getTextOfLatestToast() shouldBe "Error: Saving content is not supported on your device."
            scenario.returnFromLaunchedScreen()
            idleMainLooper()
            ShadowToast.shownToastCount() shouldBe 1
            scenario.onActivity { activity ->
                shadowOf(activity).nextStartedActivityForResult shouldBe null
                ViewModelProvider(activity)[IconViewModel::class.java].export.value shouldBe BitmapExport.Idle
            }
        }
    }

    @Test
    fun saveAsImage_latchDropsPickerLaunch_keepsResultAndOpensPickerOnNextResume() {
        launchWithAppInfo().use { scenario ->
            idleMainLooper()
            scenario.onActivity { activity ->
                activity.singleLaunchActivity(Intent(activity, CommonUtilsAboutActivity::class.java)) shouldBe true
                ViewModelProvider(activity)[IconViewModel::class.java].onSave()
            }
            idleMainLooper()
            scenario.onActivity { activity ->
                val shadowActivity = shadowOf(activity)
                shadowActivity.nextStartedActivityForResult
                    ?.intent
                    ?.component
                    ?.className shouldBe
                    CommonUtilsAboutActivity::class.java.name
                shadowActivity.nextStartedActivityForResult shouldBe null
                ViewModelProvider(activity)[IconViewModel::class.java]
                    .export.value
                    .shouldBeInstanceOf<BitmapExport.OpenPicker>()
            }
            scenario.returnFromLaunchedScreen()
            idleMainLooper()
            scenario.onActivity { activity ->
                shadowOf(activity).nextStartedActivityForResult?.intent?.action shouldBe Intent.ACTION_CREATE_DOCUMENT
                ViewModelProvider(activity)[IconViewModel::class.java].export.value shouldBe BitmapExport.Idle
            }
            ShadowToast.shownToastCount() shouldBe 0
        }
    }

    @Test
    fun share_noShareSheet_showsShareErrorOnceAcrossResume() {
        launchWithAppInfo().use { scenario ->
            idleMainLooper()
            shadowOf(ApplicationProvider.getApplicationContext<HiltTestApplication>()).checkActivities(true)
            scenario.onActivity { activity ->
                activity.onOptionsItemSelected(RoboMenuItem(R.id.menu_item_icon_share)) shouldBe true
            }
            idleMainLooper()
            ShadowToast.shownToastCount() shouldBe 1
            ShadowToast.getTextOfLatestToast() shouldBe "Error: Sharing content is not supported on your device."
            scenario.returnFromLaunchedScreen()
            idleMainLooper()
            ShadowToast.shownToastCount() shouldBe 1
            scenario.onActivity { activity ->
                shadowOf(activity).nextStartedActivity shouldBe null
                File(activity.cacheDir, "share").walk().count { it.isFile } shouldBe 1
                ViewModelProvider(activity)[IconViewModel::class.java].export.value shouldBe BitmapExport.Idle
            }
        }
    }

    @Test
    fun exportControls_disabledWhileWorkRuns() {
        launchWithAppInfo().use { scenario ->
            idleMainLooper()
            pausableIoDispatcher.pause()
            scenario.onActivity { activity ->
                activity.onOptionsItemSelected(RoboMenuItem(R.id.menu_item_icon_share)) shouldBe true
            }
            idleMainLooper()
            scenario.onActivity { activity ->
                activity.findViewById<ImageView>(R.id.icon).isLongClickable shouldBe false
                activity.preparedExportMenuItemsEnabled() shouldBe listOf(false, false)
            }
            pausableIoDispatcher.resume()
            idleMainLooper()
            scenario.onActivity { activity ->
                activity.findViewById<ImageView>(R.id.icon).isLongClickable shouldBe true
                activity.preparedExportMenuItemsEnabled() shouldBe listOf(true, true)
            }
        }
    }

    @Test
    fun share_shareFileCannotBeWritten_showsShareError() {
        launchWithAppInfo().use { scenario ->
            idleMainLooper()
            scenario.onActivity { activity ->
                File(activity.cacheDir, "share").createNewFile() shouldBe true
                activity.onOptionsItemSelected(RoboMenuItem(R.id.menu_item_icon_share)) shouldBe true
            }
            idleMainLooper()
            scenario.onActivity { activity ->
                shadowOf(activity).nextStartedActivity shouldBe null
                ShadowToast.getTextOfLatestToast() shouldBe
                    activity.getString(commonutilsAndroidR.string.commonutils_error_share_content_not_supported_on_device)
            }
        }
    }

    @Test
    fun saveAsImage_fixedLocation_doubleTap_writesOneFileAndShowsOneToast() {
        settings.imageSaveLocation = SaveLocation.DOWNLOADS
        launchWithAppInfo().use { scenario ->
            idleMainLooper()
            scenario.onActivity { activity ->
                val item = RoboMenuItem(R.id.menu_item_icon_save_as_image)
                activity.onOptionsItemSelected(item) shouldBe true
                activity.onOptionsItemSelected(item) shouldBe true
            }
            idleMainLooper()
            Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS).listFiles()?.size shouldBe 1
            ShadowToast.shownToastCount() shouldBe 1
            ShadowToast.getTextOfLatestToast() shouldBe "Image saved: Downloads"
        }
    }

    @Test
    @Config(sdk = [29])
    fun saveAsImage_api29WithStoredDownloads_savesThroughDocumentPicker() {
        settings.imageSaveLocation = SaveLocation.DOWNLOADS
        val file = File(ApplicationProvider.getApplicationContext<HiltTestApplication>().cacheDir, "icon_export_test.png")
        launchWithAppInfo().use { scenario ->
            idleMainLooper()
            scenario.onActivity { activity ->
                activity.onOptionsItemSelected(RoboMenuItem(R.id.menu_item_icon_save_as_image)) shouldBe true
            }
            idleMainLooper()
            scenario.onActivity { activity ->
                val picker = activity.receivePickerResult(Activity.RESULT_OK, Intent().setData(Uri.fromFile(file)))
                picker.action shouldBe Intent.ACTION_CREATE_DOCUMENT
                picker.getStringExtra(Intent.EXTRA_TITLE)!! shouldMatch """de_lemke_geticon_debug_mask_\d{4}(_\d{2}){5}\.png"""
            }
            idleMainLooper()
            val downloads = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS)
            downloads.list().orEmpty().toList() shouldBe emptyList()
            file.length() shouldBeGreaterThan 0L
            ShadowToast.shownToastCount() shouldBe 1
            ShadowToast.getTextOfLatestToast() shouldBe "Image saved"
        }
    }

    @Test
    fun onOptionsItemSelected_nullIcon_callsSuper() {
        launchWithoutAppInfo().use { scenario ->
            scenario.onActivity { activity ->
                val item = RoboMenuItem(R.id.menu_item_icon_save_as_image)
                activity.onOptionsItemSelected(item) shouldBe false
            }
        }
    }

    @Test
    fun onOptionsItemSelected_unknownItem_callsSuper() {
        launchWithAppInfo().use { scenario ->
            idleMainLooper()
            scenario.onActivity { activity ->
                val item = RoboMenuItem(android.R.id.home)
                activity.onOptionsItemSelected(item) shouldBe false
            }
        }
    }

    @Test
    fun shapeRow_click_selectsAndStoresTheShape() {
        launchWithAppInfo().use { scenario ->
            idleMainLooper()
            scenario.onActivity { activity ->
                activity.selectedShapes() shouldBe listOf("Phone shape")
                activity.shapePicture("Square").performClick()
            }
            idleMainLooper()
            scenario.onActivity { activity ->
                activity.selectedShapes() shouldBe listOf("Square")
                userSettings.iconShape shouldBe IconShape.SQUARE
            }
        }
    }

    @Test
    fun shapeRow_reactsToALongPress() {
        launchWithAppInfo().use { scenario ->
            idleMainLooper()
            scenario.onActivity { activity ->
                activity.shapePictures().map { it.isLongClickable } shouldBe List(5) { true }
            }
        }
    }

    @Test
    @Config(qualifiers = "de")
    fun shapeRow_inGerman() = assertShapeNames("Form des Telefons", "Kreis", "Abgerundetes Quadrat", "Quadrat", "Squircle")

    @Test
    @Config(qualifiers = "sw600dp-w600dp-h900dp")
    fun shapeRow_onTablet() = assertShapeNames("Tablet shape", "Circle", "Rounded square", "Square", "Squircle")

    @Test
    @Config(qualifiers = "de-sw600dp-w600dp-h900dp")
    fun shapeRow_onTabletInGerman() = assertShapeNames("Form des Tablets", "Kreis", "Abgerundetes Quadrat", "Quadrat", "Squircle")

    private fun assertShapeNames(vararg names: String) {
        launchWithAppInfo().use { scenario ->
            idleMainLooper()
            scenario.onActivity { activity -> activity.shapePictures().map { it.contentDescription } shouldBe names.toList() }
        }
    }

    @Test
    @Config(qualifiers = "w412dp-h915dp")
    fun shapeRow_enoughSpace_standsBesideItsName() {
        launchWithAppInfo().use { scenario ->
            idleMainLooper()
            scenario.onActivity { activity ->
                val name = activity.findViewById<View>(R.id.shapeRow).findViewById<View>(R.id.name)
                name.boundsInWindow().bottom shouldBeGreaterThanOrEqual activity.shapePicture("Circle").boundsInWindow().top
            }
        }
    }

    @Test
    @Config(qualifiers = "w320dp-h640dp")
    fun shapeRow_littleSpace_standsCompletelyBelowItsName() {
        launchWithAppInfo().use { scenario ->
            idleMainLooper()
            scenario.onActivity { activity ->
                val row = activity.findViewById<View>(R.id.shapeRow)
                val top = row.findViewById<View>(R.id.name).boundsInWindow().bottom
                activity.shapePictures().forEach {
                    it.boundsInWindow().top shouldBeGreaterThanOrEqual top
                    it.boundsInWindow().right shouldBeLessThanOrEqual row.boundsInWindow().right
                }
            }
        }
    }

    @Test
    fun colorSwitch_click_togglesColorAndShowsTheColorButtons() {
        launchWithAppInfo().use { scenario ->
            idleMainLooper()
            var pictureWidth = 0
            scenario.onActivity { activity ->
                activity.colorButtonsVisibility() shouldBe View.GONE
                pictureWidth = activity.findViewById<View>(R.id.icon).width
            }
            for ((colorEnabled, visibility) in listOf(true to View.VISIBLE, false to View.GONE)) {
                scenario.onActivity { it.colorSwitch().performClick() }
                idleMainLooper()
                scenario.onActivity { activity ->
                    ViewModelProvider(activity)[IconViewModel::class.java]
                        .state.value.style.colorEnabled shouldBe colorEnabled
                    activity.colorButtonsVisibility() shouldBe visibility
                    activity.findViewById<View>(R.id.colorButtons).alpha shouldBe 1f
                    activity.findViewById<View>(R.id.icon).width shouldBe pictureWidth
                }
            }
        }
    }

    @Test
    fun panel_iconThatDidNotLoad_isDisabledAndKeepsTheStoredChoice() {
        appIcon.isPlaceholder = true
        userSettings.colorEnabled = true
        launchWithAppInfo().use { scenario ->
            idleMainLooper()
            scenario.onActivity { activity ->
                activity.shapePictures().map { it.isEnabled } shouldBe List(5) { false }
                listOf(R.id.color_switch, R.id.size_edittext, R.id.size_seekbar).map { activity.findViewById<View>(it).isEnabled } shouldBe
                    listOf(false, false, false)
                activity.colorSwitch().isChecked shouldBe false
                activity.colorButtonsVisibility() shouldBe View.GONE
                userSettings.colorEnabled shouldBe true
            }
        }
    }

    @Test
    fun picture_glidesWhenARowComes() {
        val positions = picturePositionsWhileColorTurnsOn()
        positions.first() shouldBeGreaterThan positions.last()
        positions.toSet().size shouldBeGreaterThanOrEqual 5
        val longestStep = positions.zipWithNext { before, after -> before - after }.max()
        longestStep shouldBeLessThan (positions.first() - positions.last()) / 2
    }

    @Test
    fun picture_withoutAnimations_movesAtOnce() {
        val resolver = ApplicationProvider.getApplicationContext<HiltTestApplication>().contentResolver
        Settings.Global.putFloat(resolver, Settings.Global.ANIMATOR_DURATION_SCALE, 0f)
        val positions = picturePositionsWhileColorTurnsOn()
        positions.first() shouldBeGreaterThan positions.last()
        positions.toSet().size shouldBe 2
    }

    private fun picturePositionsWhileColorTurnsOn(): List<Float> {
        val positions = mutableListOf<Float>()
        launchWithAppInfo().use { scenario ->
            idleMainLooper()
            scenario.onActivity { activity ->
                positions += activity.findViewById<View>(R.id.pictureGroup).y
                ShadowChoreographer.setPaused(true)
                ShadowChoreographer.setFrameDelay(Duration.ofMillis(20))
                activity.colorSwitch().performClick()
            }
            repeat(30) {
                shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(20))
                scenario.onActivity { activity -> positions += activity.findViewById<View>(R.id.pictureGroup).y }
            }
            ShadowChoreographer.setPaused(false)
            scenario.onActivity { activity ->
                val picture = activity.findViewById<View>(R.id.pictureGroup)
                picture.translationY shouldBe 0f
                positions += picture.y
            }
        }
        return positions
    }

    private fun IconActivity.colorSwitch() = findViewById<SwitchCompat>(R.id.color_switch)

    private fun IconActivity.colorButtonsVisibility(): Int = findViewById<View>(R.id.colorButtons).visibility

    private fun IconActivity.shapePictures(): List<View> =
        findViewById<View>(R.id.shapeRow).findViewById<ViewGroup>(R.id.pictures).children.toList()

    private fun IconActivity.shapePicture(name: String): View = shapePictures().single { it.contentDescription == name }

    private fun IconActivity.selectedShapes() = shapePictures().filter { it.isSelected }.map { it.contentDescription }

    @Test
    fun icon_longClick_nullIcon_returnsFalse() {
        launchWithoutAppInfo().use { scenario ->
            scenario.onActivity { activity ->
                activity.findViewById<ImageView>(R.id.icon).performLongClick() shouldBe false
            }
        }
    }

    @Test
    fun icon_longClick_copiesClipboard() {
        launchWithAppInfo().use { scenario ->
            idleMainLooper()
            scenario.onActivity { activity ->
                activity.findViewById<ImageView>(R.id.icon).performLongClick() shouldBe true
            }
            idleMainLooper()
            scenario.onActivity { activity ->
                ShadowToast.getTextOfLatestToast() shouldBe activity.getString(commonutilsAndroidR.string.commonutils_copied_to_clipboard)
                val clip = activity.getSystemService(ClipboardManager::class.java).primaryClip!!
                val uri = clip.getItemAt(0).uri
                clip.description.label shouldBe "icon"
                clip.description.getMimeType(0) shouldBe "image/png"
                uri.toString() shouldMatch activity.cacheWriteUriPattern("icons", "clipboard", "icon.png")
                activity.contentResolver.getType(uri) shouldBe "image/png"
            }
        }
    }

    @Test
    fun icon_doubleLongClick_copiesOneClipWithOneToast() {
        launchWithAppInfo().use { scenario ->
            var clipChanges = 0
            idleMainLooper()
            scenario.onActivity { activity ->
                activity.getSystemService(ClipboardManager::class.java).addPrimaryClipChangedListener { clipChanges++ }
                val icon = activity.findViewById<ImageView>(R.id.icon)
                icon.performLongClick() shouldBe true
                icon.performLongClick() shouldBe true
            }
            idleMainLooper()
            clipChanges shouldBe 1
            ShadowToast.shownToastCount() shouldBe 1
            ShadowToast.getTextOfLatestToast() shouldBe "Copied to clipboard"
        }
    }

    @Test
    fun icon_longClick_clipCannotBeWritten_showsShareError() {
        launchWithAppInfo().use { scenario ->
            idleMainLooper()
            scenario.onActivity { activity ->
                File(activity.cacheDir, "clipboard").createNewFile() shouldBe true
                activity.findViewById<ImageView>(R.id.icon).performLongClick() shouldBe true
            }
            idleMainLooper()
            scenario.onActivity { activity ->
                activity.getSystemService(ClipboardManager::class.java).hasPrimaryClip() shouldBe false
                ShadowToast.getTextOfLatestToast() shouldBe
                    activity.getString(commonutilsAndroidR.string.commonutils_error_share_content_not_supported_on_device)
            }
        }
    }

    @Test
    fun icon_longClickWhileShareSheetPending_copiesNothing() {
        launchWithAppInfo().use { scenario ->
            idleMainLooper()
            scenario.onActivity { activity ->
                activity.onOptionsItemSelected(RoboMenuItem(R.id.menu_item_icon_share)) shouldBe true
                activity.findViewById<ImageView>(R.id.icon).performLongClick() shouldBe true
            }
            idleMainLooper()
            scenario.onActivity { activity ->
                activity.getSystemService(ClipboardManager::class.java).hasPrimaryClip() shouldBe false
            }
            ShadowToast.shownToastCount() shouldBe 0
        }
    }

    @Test
    fun sizeEdittext_editorAction_updatesSize() {
        launchWithAppInfo().use { scenario ->
            idleMainLooper()
            onView(withId(R.id.size_edittext)).perform(replaceText("256"), pressImeActionButton())
            idleMainLooper()
            scenario.onActivity { activity ->
                ViewModelProvider(activity)[IconViewModel::class.java]
                    .state.value.style.size shouldBe 256
            }
        }
    }

    @Test
    fun sizeEdittext_showsDefaultSize() {
        launchWithAppInfo().use { scenario ->
            idleMainLooper()
            scenario.onActivity { activity ->
                activity.findViewById<EditText>(R.id.size_edittext).text.toString() shouldBe "512"
            }
        }
    }

    @Test
    @Config(qualifiers = "ar-rEG")
    fun sizeEdittext_arabicLocale_showsLocaleDigitsAndParsesThemBack() {
        launchWithAppInfo().use { scenario ->
            idleMainLooper()
            scenario.onActivity { activity ->
                activity.findViewById<EditText>(R.id.size_edittext).text.toString() shouldBe "٥١٢"
            }
            onView(withId(R.id.size_edittext)).perform(replaceText("٢٥٦"), pressImeActionButton())
            idleMainLooper()
            scenario.onActivity { activity ->
                ViewModelProvider(activity)[IconViewModel::class.java]
                    .state.value.style.size shouldBe 256
            }
        }
    }

    @Test
    @Config(qualifiers = "ar-rEG")
    fun sizeEdittext_arabicLocale_mixedDigitsForCurrentSize_reformatsWithLocaleDigits() {
        launchWithAppInfo().use { scenario ->
            idleMainLooper()
            scenario.onActivity { activity ->
                activity.findViewById<EditText>(R.id.size_edittext).text.toString() shouldBe "٥١٢"
            }
            onView(withId(R.id.size_edittext)).perform(replaceText("٥١2"), pressImeActionButton())
            idleMainLooper()
            scenario.onActivity { activity ->
                activity.findViewById<EditText>(R.id.size_edittext).text.toString() shouldBe "٥١٢"
                ViewModelProvider(activity)[IconViewModel::class.java]
                    .state.value.style.size shouldBe 512
            }
        }
    }

    @Test
    @Config(qualifiers = "ar-rEG")
    fun sizeEdittext_arabicLocale_mixedDigitsForNewSize_reformatsWithLocaleDigits() {
        launchWithAppInfo().use { scenario ->
            idleMainLooper()
            onView(withId(R.id.size_edittext)).perform(replaceText("٢٥6"), pressImeActionButton())
            idleMainLooper()
            scenario.onActivity { activity ->
                activity.findViewById<EditText>(R.id.size_edittext).text.toString() shouldBe "٢٥٦"
                ViewModelProvider(activity)[IconViewModel::class.java]
                    .state.value.style.size shouldBe 256
            }
        }
    }

    @Test
    fun sizeEdittext_editorAction_aboveMaxAtMaxSize_showsClampedSizeWithCursorAtEnd() {
        userSettings.iconSize = 1024
        launchWithAppInfo().use { scenario ->
            idleMainLooper()
            onView(withId(R.id.size_edittext)).perform(replaceText("5000"), pressImeActionButton())
            idleMainLooper()
            scenario.onActivity { activity ->
                val field = activity.findViewById<EditText>(R.id.size_edittext)
                field.text.toString() shouldBe "1024"
                field.selectionStart shouldBe 4
                ViewModelProvider(activity)[IconViewModel::class.java]
                    .state.value.style.size shouldBe 1024
            }
        }
    }

    @Test
    fun sizeEdittext_editorAction_belowMinAtMinSize_showsClampedSize() {
        userSettings.iconSize = 16
        launchWithAppInfo().use { scenario ->
            idleMainLooper()
            onView(withId(R.id.size_edittext)).perform(replaceText("3"), pressImeActionButton())
            idleMainLooper()
            scenario.onActivity { activity ->
                activity.findViewById<EditText>(R.id.size_edittext).text.toString() shouldBe "16"
                ViewModelProvider(activity)[IconViewModel::class.java]
                    .state.value.style.size shouldBe 16
            }
        }
    }

    @Test
    fun sizeEdittext_editorAction_sameSizeSubmitted_keepsTextAndCursorAtEnd() {
        launchWithAppInfo().use { scenario ->
            idleMainLooper()
            onView(withId(R.id.size_edittext)).perform(replaceText("512"))
            scenario.onActivity { activity -> activity.findViewById<EditText>(R.id.size_edittext).setSelection(3) }
            onView(withId(R.id.size_edittext)).perform(pressImeActionButton())
            idleMainLooper()
            scenario.onActivity { activity ->
                val field = activity.findViewById<EditText>(R.id.size_edittext)
                field.text.toString() shouldBe "512"
                field.selectionStart shouldBe 3
                ViewModelProvider(activity)[IconViewModel::class.java]
                    .state.value.style.size shouldBe 512
            }
        }
    }

    @Test
    fun sizeEdittext_editorAction_nonNumericText_doesNotUpdateSize() {
        launchWithAppInfo().use { scenario ->
            idleMainLooper()
            onView(withId(R.id.size_edittext)).perform(replaceText("abc"), pressImeActionButton())
            idleMainLooper()
            scenario.onActivity { activity ->
                ViewModelProvider(activity)[IconViewModel::class.java]
                    .state.value.style.size shouldBe 512
            }
        }
    }

    @Test
    fun seekbar_touchNearACommonSize_picksThatSize() {
        launchWithAppInfo().use { scenario ->
            idleMainLooper()
            scenario.onActivity { activity ->
                activity.sizeSlider().run {
                    touch(MotionEvent.ACTION_DOWN, position = 590)
                    touch(MotionEvent.ACTION_UP, position = 590)
                    progress shouldBe 597
                    stateDescription shouldBe "192 pixels"
                }
            }
            idleMainLooper()
            scenario.onActivity { activity ->
                activity.findViewById<EditText>(R.id.size_edittext).text.toString() shouldBe "192"
                activity.sizeInfo() shouldBe "192 × 192 px · sharp"
                userSettings.iconSize shouldBe 192
            }
        }
    }

    @Test
    fun seekbar_drag_ticksOnceWhenItReachesACommonSize() {
        launchWithAppInfo().use { scenario ->
            idleMainLooper()
            scenario.onActivity { activity ->
                activity.sizeSlider().run {
                    touch(MotionEvent.ACTION_DOWN, position = 400)
                    touch(MotionEvent.ACTION_MOVE, position = 500)
                    size shouldBeInRange 126..130
                    shadowOf(this).lastHapticFeedbackPerformed() shouldNotBe HapticFeedbackConstants.CLOCK_TICK
                    touch(MotionEvent.ACTION_MOVE, position = 590)
                    size shouldBe 192
                    shadowOf(this).lastHapticFeedbackPerformed() shouldBe HapticFeedbackConstants.CLOCK_TICK
                    performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
                    touch(MotionEvent.ACTION_MOVE, position = 605)
                    size shouldBe 192
                    touch(MotionEvent.ACTION_UP, position = 605)
                    shadowOf(this).lastHapticFeedbackPerformed() shouldBe HapticFeedbackConstants.LONG_PRESS
                }
            }
        }
    }

    @Test
    fun seekbar_sizeFromTheField_staysExact() {
        launchWithAppInfo().use { scenario ->
            idleMainLooper()
            onView(withId(R.id.size_edittext)).perform(replaceText("200"), pressImeActionButton())
            idleMainLooper()
            scenario.onActivity { activity ->
                activity.findViewById<EditText>(R.id.size_edittext).text.toString() shouldBe "200"
                activity.sizeSlider().progress shouldBe 607
                activity.sizeSlider().stateDescription shouldBe "200 pixels"
                userSettings.iconSize shouldBe 200
            }
        }
    }

    @Test
    fun seekbar_accessibilitySteps_goToTheNextCommonSize() {
        userSettings.iconSize = 200
        launchWithAppInfo().use { scenario ->
            idleMainLooper()
            scenario.onActivity { activity ->
                activity.sizeSlider().run {
                    performAccessibilityAction(AccessibilityNodeInfo.ACTION_SCROLL_FORWARD, null) shouldBe true
                    size shouldBe 512
                    performAccessibilityAction(AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD, null) shouldBe true
                    userSettings.iconSize shouldBe 192
                    size = 1024
                    performAccessibilityAction(AccessibilityNodeInfo.ACTION_SCROLL_FORWARD, null) shouldBe false
                    isEnabled = false
                    performAccessibilityAction(AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD, null) shouldBe false
                    size shouldBe 1024
                }
            }
        }
    }

    @Test
    fun seekbar_arrowKey_leavesACommonSize() {
        userSettings.iconSize = 192
        launchWithAppInfo().use { scenario ->
            idleMainLooper()
            scenario.onActivity { activity ->
                activity.sizeSlider().run {
                    onKeyDown(KeyEvent.KEYCODE_DPAD_RIGHT, KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_RIGHT)) shouldBe true
                    size shouldBe 200
                }
            }
        }
    }

    @Test
    fun seekbar_marksTheCommonSizes() {
        userSettings.iconSize = 16
        launchWithAppInfo().use { scenario ->
            idleMainLooper()
            scenario.onActivity { activity ->
                val slider = activity.sizeSlider()
                val dots = slider.dotsAt(listOf(264, 597, 833))
                dots shouldBe List(3) { slider.context.getColor(R.color.size_dot) }
            }
        }
    }

    @Test
    @Config(qualifiers = "+ar-ldrtl")
    fun seekbar_rightToLeft_mirrorsTheMarks() {
        userSettings.iconSize = 16
        launchWithAppInfo().use { scenario ->
            idleMainLooper()
            scenario.onActivity { activity ->
                val slider = activity.sizeSlider()
                slider.dotsAt(listOf(1000 - 264, 1000 - 597, 1000 - 833)) shouldBe List(3) { slider.context.getColor(R.color.size_dot) }
            }
        }
    }

    private fun IconActivity.sizeSlider() = findViewById<SizeSeekBar>(R.id.size_seekbar)

    private fun SizeSeekBar.xOf(position: Int): Float = paddingLeft + (width - paddingLeft - paddingRight) * position / 1000f

    private fun SizeSeekBar.dotsAt(positions: List<Int>): List<Int> {
        val bitmap = drawToBitmap()
        return positions.map { bitmap.getPixel(xOf(it).toInt(), height / 2) }
    }

    private fun SizeSeekBar.touch(
        action: Int,
        position: Int,
    ) {
        val event = MotionEvent.obtain(0L, 0L, action, xOf(position), height / 2f, 0)
        onTouchEvent(event)
        event.recycle()
    }

    /** Moves the thumb as a service does that sets the position directly. */
    private fun SizeSeekBar.setPosition(position: Int) {
        val arguments = bundleOf(AccessibilityNodeInfo.ACTION_ARGUMENT_PROGRESS_VALUE to position.toFloat())
        performAccessibilityAction(android.R.id.accessibilityActionSetProgress, arguments) shouldBe true
    }

    @Test
    fun sources_oneSource_areGone() {
        launchWithAppInfo().use { scenario ->
            idleMainLooper()
            scenario.onActivity { it.sources().visibility shouldBe View.GONE }
        }
    }

    @Test
    fun sources_click_showsTheIconAndSurvivesRecreation() {
        appIcon.sources = listOf(IconSource.Original, IconSource.HomeScreen)
        launchWithAppInfo().use { scenario ->
            idleMainLooper()
            scenario.onActivity { activity ->
                activity.sources().visibility shouldBe View.VISIBLE
                activity.selectedSources() shouldBe listOf("Original")
                activity.source("Home screen").performClick()
            }
            idleMainLooper()
            scenario.onActivity { it.selectedSources() shouldBe listOf("Home screen") }
            scenario.recreate()
            idleMainLooper()
            scenario.onActivity { activity ->
                activity.selectedSources() shouldBe listOf("Home screen")
                activity.source("Original").performClick()
            }
            idleMainLooper()
            scenario.onActivity { it.selectedSources() shouldBe listOf("Original") }
            appIcon.previewSources shouldBe listOf(IconSource.Original, IconSource.HomeScreen, IconSource.Original)
        }
    }

    @Test
    fun sources_ofAnAppWithManyIcons_haveNamesAndShowTheChosenOneInTheMiddle() {
        appIcon.sources =
            listOf(IconSource.Current(2), IconSource.Original, IconSource.Round) + List(40) { IconSource.Alternative(it + 3) }
        launchWithAppInfo().use { scenario ->
            idleMainLooper()
            scenario.onActivity { activity ->
                activity.sourceNames().take(4) shouldBe listOf("Current", "Original", "Round", "Icon 1")
                activity.sources().scrollToPosition(20)
            }
            idleMainLooper()
            scenario.onActivity { it.source("Icon 18").performClick() }
            idleMainLooper()
            scenario.onActivity { it.assertInTheMiddle("Icon 18") }
            scenario.recreate()
            idleMainLooper()
            scenario.onActivity { activity ->
                activity.selectedSources() shouldBe listOf("Icon 18")
                activity.assertInTheMiddle("Icon 18")
            }
        }
    }

    private fun IconActivity.assertInTheMiddle(name: String) {
        val cell = source(name)
        abs((cell.left + cell.right - sources().width) / 2) shouldBeLessThanOrEqual 1
    }

    @Test
    fun sources_appearWithoutMovingThePicture() {
        appIcon.sources = listOf(IconSource.Original, IconSource.HomeScreen)
        appIcon.picturesGate = CompletableDeferred()
        launchWithAppInfo().use { scenario ->
            idleMainLooper()
            var before = Rect()
            scenario.onActivity { activity ->
                activity.sourceNames() shouldBe listOf("Original")
                before = activity.findViewById<View>(R.id.icon).boundsInWindow()
                appIcon.picturesGate?.complete(Unit)
            }
            idleMainLooper()
            scenario.onActivity { activity ->
                activity.sourceNames() shouldBe listOf("Original", "Home screen")
                activity.findViewById<View>(R.id.icon).boundsInWindow() shouldBe before
            }
        }
    }

    @Test
    fun sources_restoredChoice_isShownInTheMiddleOnceItIsDrawn() {
        appIcon.sources = listOf(IconSource.Original) + List(20) { IconSource.Alternative(it + 1) }
        appIcon.picturesGate = CompletableDeferred()
        ActivityScenario.launch<IconActivity>(appInfoIntent().putExtra("source", IconSource.Alternative(10).key)).use { scenario ->
            idleMainLooper()
            scenario.onActivity { activity ->
                activity.selectedSources() shouldBe emptyList()
                appIcon.picturesGate?.complete(Unit)
            }
            idleMainLooper()
            scenario.onActivity { it.assertInTheMiddle("Icon 10") }
        }
    }

    @Test
    fun sources_choiceGoneBeforeItsLayout_asksForNoMoreLayouts() {
        appIcon.sources = listOf(IconSource.Original) + List(20) { IconSource.Alternative(it + 1) }
        appIcon.picturesGate = CompletableDeferred()
        ActivityScenario.launch<IconActivity>(appInfoIntent().putExtra("source", IconSource.Alternative(20).key)).use { scenario ->
            idleMainLooper()
            var layoutsAfterwards = 0
            scenario.onActivity { activity ->
                val adapter = activity.sources().adapter as SourceAdapter
                activity.sources().addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ ->
                    if (adapter.itemCount > 20) {
                        adapter.submitList(null)
                    } else if (adapter.itemCount == 0) {
                        layoutsAfterwards++
                    }
                    check(layoutsAfterwards < 10) { "The row asks for a layout again and again" }
                }
                appIcon.picturesGate?.complete(Unit)
            }
            repeat(20) { idleMainLooper() }
            scenario.onActivity { it.sources().adapter?.itemCount shouldBe 0 }
            layoutsAfterwards shouldBeLessThanOrEqual 2
        }
    }

    @Test
    fun sources_areRadioButtonsInANamedRow() {
        appIcon.sources = listOf(IconSource.Original, IconSource.HomeScreen)
        launchWithAppInfo().use { scenario ->
            idleMainLooper()
            scenario.onActivity { activity ->
                activity.sources().contentDescription shouldBe "Icons of the app"
                val nodes = listOf("Original", "Home screen").map { activity.source(it).createAccessibilityNodeInfo() }
                nodes.map { it.className } shouldBe List(2) { "android.widget.RadioButton" }
                nodes.map { it.isCheckable } shouldBe listOf(true, true)
                nodes.map { it.isChecked } shouldBe listOf(true, false)
            }
        }
    }

    @Test
    @Config(qualifiers = "de", fontScale = 1.5f)
    fun sources_longText_isNotCut() {
        appIcon.sources = listOf(IconSource.HomeScreen, IconSource.Original)
        launchWithAppInfo().use { scenario ->
            idleMainLooper()
            scenario.onActivity { activity ->
                activity.sourceNames() shouldBe listOf("Startbildschirm", "Original")
                val name = activity.source("Startbildschirm").findViewById<TextView>(R.id.name)
                name.layout.getEllipsisCount(0) shouldBe 0
                name.layout.getLineWidth(0).roundToInt() shouldBeLessThanOrEqual name.width
            }
        }
    }

    @Test
    @Config(qualifiers = "w640dp-h360dp-land")
    fun picture_inLandscapeWithSeveralSources_isSmaller() {
        appIcon.sources = listOf(IconSource.Original, IconSource.HomeScreen)
        assertPictureSide(144)
    }

    private fun IconActivity.sources(): RecyclerView = findViewById(R.id.sources)

    private fun IconActivity.sourceNames(): List<String> =
        sources().children.map { it.findViewById<TextView>(R.id.name).text.toString() }.toList()

    private fun IconActivity.source(name: String): View =
        sources().children.single { it.findViewById<TextView>(R.id.name).text.toString() == name }

    private fun IconActivity.selectedSources(): List<String> =
        sources()
            .children
            .filter { it.isSelected }
            .map { it.findViewById<TextView>(R.id.name).text.toString() }
            .toList()

    @Test
    fun styleRow_click_selectsTheStyleAndSurvivesRecreation() {
        appIcon.looks = listOf(IconLook.AUTOMATIC, IconLook.CONTRAST)
        userSettings.colorEnabled = true
        launchWithAppInfo().use { scenario ->
            idleMainLooper()
            scenario.onActivity { activity ->
                activity.stylePictures().map { it.contentDescription } shouldBe listOf("Style 1 of 2, automatic", "Style 2 of 2")
                activity.selectedStyles() shouldBe listOf("Style 1 of 2, automatic")
                activity.stylePictures().last().performClick()
            }
            idleMainLooper()
            scenario.onActivity { it.selectedStyles() shouldBe listOf("Style 2 of 2") }
            scenario.recreate()
            idleMainLooper()
            scenario.onActivity { activity ->
                activity.selectedStyles() shouldBe listOf("Style 2 of 2")
                activity.colorSwitch().performClick()
            }
            idleMainLooper()
            scenario.onActivity { it.styleRow().visibility shouldBe View.GONE }
        }
    }

    @Test
    fun styleRow_fewerStyles_removesTheOthers() {
        appIcon.looks = IconLook.entries
        userSettings.colorEnabled = true
        launchWithAppInfo().use { scenario ->
            idleMainLooper()
            scenario.onActivity { activity ->
                activity.stylePictures().size shouldBe 3
                appIcon.looks = listOf(IconLook.AUTOMATIC, IconLook.BRIGHTNESS)
                activity.shapePictures().last().performClick()
            }
            idleMainLooper()
            scenario.onActivity { activity ->
                activity.stylePictures().map { it.contentDescription } shouldBe listOf("Style 1 of 2, automatic", "Style 2 of 2")
            }
        }
    }

    @Test
    fun styleRow_shapeWithoutTheChosenStyle_selectsTheAutomaticOne() {
        appIcon.looks = IconLook.entries
        appIcon.looksOfShapes[IconShape.SQUIRCLE] = listOf(IconLook.AUTOMATIC, IconLook.BRIGHTNESS)
        userSettings.colorEnabled = true
        launchWithAppInfo().use { scenario ->
            idleMainLooper()
            scenario.onActivity { activity ->
                activity.stylePictures()[1].performClick()
                activity.shapePictures().last().performClick()
            }
            idleMainLooper()
            scenario.onActivity { activity ->
                activity.selectedStyles() shouldBe listOf("Style 1 of 2, automatic")
                activity.shapePictures().first().performClick()
            }
            idleMainLooper()
            scenario.onActivity { it.selectedStyles() shouldBe listOf("Style 2 of 3") }
        }
    }

    @Test
    @Config(qualifiers = "de")
    fun styleRow_inGerman() {
        appIcon.looks = listOf(IconLook.AUTOMATIC, IconLook.CONTRAST)
        userSettings.colorEnabled = true
        launchWithAppInfo().use { scenario ->
            idleMainLooper()
            scenario.onActivity { activity ->
                activity.stylePictures().map { it.contentDescription } shouldBe listOf("Stil 1 von 2, automatisch", "Stil 2 von 2")
            }
        }
    }

    @Test
    @Config(qualifiers = "w360dp-h640dp")
    fun smallScreen_withEveryRow_keepsThePictureGroupFree() {
        appIcon.looks = listOf(IconLook.AUTOMATIC, IconLook.CONTRAST)
        appIcon.sources = listOf(IconSource.Original, IconSource.HomeScreen)
        userSettings.colorEnabled = true
        launchWithAppInfo().use { scenario ->
            idleMainLooper()
            scenario.onActivity { activity ->
                val panel = activity.findViewById<View>(R.id.sizePanel).boundsInWindow()
                activity.findViewById<View>(R.id.sources).boundsInWindow().bottom shouldBeLessThanOrEqual panel.top
            }
        }
    }

    @Test
    fun styleRow_oneLook_isGone() {
        userSettings.colorEnabled = true
        launchWithAppInfo().use { scenario ->
            idleMainLooper()
            scenario.onActivity { it.styleRow().visibility shouldBe View.GONE }
        }
    }

    private fun IconActivity.styleRow() = findViewById<View>(R.id.styleRow)

    private fun IconActivity.stylePictures(): List<View> = styleRow().findViewById<ViewGroup>(R.id.pictures).children.toList()

    private fun IconActivity.selectedStyles() = stylePictures().filter { it.isSelected }.map { it.contentDescription }

    @Test
    fun seekbar_movedAwayAndBack_showsEachSizeAndKeepsThePicture() {
        launchWithAppInfo().use { scenario ->
            idleMainLooper()
            for ((position, size) in listOf(500 to 128, 750 to 362, 500 to 128)) {
                scenario.onActivity { it.sizeSlider().setPosition(position) }
                idleMainLooper()
                scenario.onActivity { it.sizeInfo() shouldBe "$size × $size px · sharp" }
            }
            scenario.onActivity { activity ->
                ViewModelProvider(activity)[IconViewModel::class.java]
                    .state.value.style.size shouldBe 128
            }
            appIcon.previews.size shouldBe 1
        }
    }

    @Test
    fun sizeInfo_sharpIcon_namesSizeInTheNormalTextColor() {
        launchWithAppInfo().use { scenario ->
            idleMainLooper()
            scenario.onActivity { activity ->
                activity.sizeInfo() shouldBe "512 × 512 px · sharp"
                val text = activity.findViewById<TextView>(R.id.sizeInfo).text as Spanned
                val span = text.getSpans(0, text.length, TextAppearanceSpan::class.java).single()
                text.substring(text.getSpanStart(span), text.getSpanEnd(span)) shouldBe "512 × 512 px"
            }
        }
    }

    @Test
    fun sizeInfo_blurryIcon_namesTheLargestSharpSize() {
        appIcon.sharpUpTo = 288
        launchWithAppInfo().use { scenario ->
            idleMainLooper()
            scenario.onActivity { it.sizeInfo() shouldBe "512 × 512 px · blurry above 288 px" }
        }
    }

    @Test
    @Config(qualifiers = "de")
    fun sizeInfo_inGerman() {
        appIcon.sharpUpTo = 288
        userSettings.iconSize = 1024
        launchWithAppInfo().use { scenario ->
            idleMainLooper()
            scenario.onActivity { it.sizeInfo() shouldBe "1024 × 1024 px · unscharf über 288 px" }
            onView(withId(R.id.size_edittext)).perform(replaceText("288"), pressImeActionButton())
            idleMainLooper()
            scenario.onActivity { it.sizeInfo() shouldBe "288 × 288 px · scharf" }
        }
    }

    @Test
    fun sizeInfo_withoutIcon_isEmpty() {
        launchWithoutAppInfo().use { scenario ->
            scenario.onActivity { it.sizeInfo() shouldBe "" }
        }
    }

    @Test
    fun picture_keepsItsSizeForEveryExportSize() {
        launchWithAppInfo().use { scenario ->
            for (position in listOf(0, 1000)) {
                scenario.onActivity { it.sizeSlider().setPosition(position) }
                idleMainLooper()
                scenario.onActivity { it.pictureSideDp() shouldBe 276 }
            }
        }
    }

    @Test
    @Config(qualifiers = "w360dp-h640dp")
    fun picture_onSmallScreen() = assertPictureSide(192)

    @Test
    @Config(qualifiers = "w320dp-h400dp")
    fun picture_onVeryLowScreen() = assertPictureSide(144)

    @Test
    @Config(qualifiers = "w320dp-h240dp-land")
    fun picture_fitsTheColumnOfANarrowLandscapeWindow() = assertPictureSide(140)

    @Test
    @Config(qualifiers = "w160dp-h400dp")
    fun picture_fitsTheColumnOfANarrowPortraitWindow() = assertPictureSide(140)

    @Test
    @Config(qualifiers = "w640dp-h360dp-land")
    fun picture_onSmallScreenInLandscape() = assertPictureSide(212)

    @Test
    @Config(qualifiers = "w360dp-h640dp")
    fun picture_followsTheWindowSize() {
        val controller = Robolectric.buildActivity(IconActivity::class.java, appInfoIntent()).setup()
        try {
            val activity = controller.get()
            activity.pictureLayoutSideDp() shouldBe 192
            val lowWindow = Configuration(activity.resources.configuration).apply { screenHeightDp = 400 }
            controller.configurationChange(lowWindow)
            controller.get() shouldBeSameInstanceAs activity
            activity.pictureLayoutSideDp() shouldBe 144
        } finally {
            controller.destroy()
        }
    }

    @Test
    @Config(qualifiers = "w640dp-h360dp-land")
    fun landscape_panelShareFollowsTheWindowWidth() {
        val controller = Robolectric.buildActivity(IconActivity::class.java, appInfoIntent()).setup()
        try {
            val activity = controller.get()
            activity.panelWeight() shouldBe 1.2f
            listOf(1280 to 1.6f, 560 to 1f).forEach { (widthDp, weight) ->
                val window = Configuration(activity.resources.configuration).apply { screenWidthDp = widthDp }
                controller.configurationChange(window)
                controller.get() shouldBeSameInstanceAs activity
                activity.panelWeight() shouldBe weight
            }
        } finally {
            controller.destroy()
        }
    }

    private fun IconActivity.panelWeight(): Float = (findViewById<View>(R.id.sidePanel).layoutParams as LinearLayout.LayoutParams).weight

    private fun IconActivity.pictureLayoutSideDp(): Int =
        (findViewById<View>(R.id.icon).layoutParams.width / resources.displayMetrics.density).roundToInt()

    private fun assertPictureSide(expectedDp: Int) {
        launchWithAppInfo().use { scenario ->
            idleMainLooper()
            scenario.onActivity { it.pictureSideDp() shouldBe expectedDp }
        }
    }

    private fun IconActivity.sizeInfo(): String = findViewById<TextView>(R.id.sizeInfo).text.toString()

    private fun IconActivity.pictureSideDp(): Int {
        val picture = findViewById<View>(R.id.icon)
        picture.height shouldBe picture.width
        return (picture.width / resources.displayMetrics.density).roundToInt()
    }

    @Test
    fun colorButtons_click_showColorPicker() {
        userSettings.colorEnabled = true
        launchWithAppInfo().use { scenario ->
            idleMainLooper()
            scenario.onActivity { activity ->
                activity.findViewById<Button>(R.id.colorButtonBackground).also { it.isEnabled shouldBe true }.performClick()
                val backgroundDialog = ShadowDialog.getLatestDialog()
                backgroundDialog?.isShowing shouldBe true
                backgroundDialog.dismiss()
                idleMainLooper()
                activity.findViewById<Button>(R.id.colorButtonForeground).also { it.isEnabled shouldBe true }.performClick()
                val foregroundDialog = ShadowDialog.getLatestDialog()
                foregroundDialog?.isShowing shouldBe true
                foregroundDialog shouldNotBe backgroundDialog
            }
        }
    }

    @Test
    fun colorPicker_confirmRecentColor_changesBackgroundColor() {
        userSettings.colorEnabled = true
        userSettings.recentBackgroundColors = listOf(Color.GREEN, Color.RED, DEFAULT_BACKGROUND_COLOR)
        launchWithAppInfo().use { scenario ->
            idleMainLooper()
            scenario.onActivity { activity ->
                pickRecentColor(activity, R.id.colorButtonBackground)
                val state = ViewModelProvider(activity)[IconViewModel::class.java].state.value
                state.style.backgroundColor shouldBe Color.RED
                state.recentBackgroundColors shouldBe listOf(Color.RED, Color.GREEN, 0xFF0381FE.toInt())
            }
        }
    }

    @Test
    fun colorPicker_confirmRecentColor_changesForegroundColor() {
        userSettings.colorEnabled = true
        userSettings.recentForegroundColors = listOf(Color.GREEN, Color.RED, Color.WHITE)
        launchWithAppInfo().use { scenario ->
            idleMainLooper()
            scenario.onActivity { activity ->
                pickRecentColor(activity, R.id.colorButtonForeground)
                val state = ViewModelProvider(activity)[IconViewModel::class.java].state.value
                state.style.foregroundColor shouldBe Color.RED
                state.recentForegroundColors shouldBe listOf(Color.RED, Color.GREEN, Color.WHITE)
            }
        }
    }

    @Test
    fun colorButton_doubleTap_showsOneColorPicker() {
        userSettings.colorEnabled = true
        launchWithAppInfo().use { scenario ->
            idleMainLooper()
            scenario.onActivity { activity ->
                val button = activity.findViewById<Button>(R.id.colorButtonBackground)
                button.isEnabled shouldBe true
                button.performClick()
                button.performClick()
                ShadowDialog.getShownDialogs().size shouldBe 1
                ShadowDialog.getLatestDialog().isShowing shouldBe true
            }
        }
    }

    @Test
    fun documentPicked_afterGenerationFailed_deletesDocumentAndShowsCreateError() {
        renderer.failure = IOException("generation failed")
        val provider = RecordingDocumentsProvider.create(ApplicationProvider.getApplicationContext<HiltTestApplication>())
        launchWithAppInfo().use { scenario ->
            idleMainLooper()
            scenario.onActivity { activity ->
                pickDocument(activity, DocumentPick.Created(provider.uri))
            }
            idleMainLooper()
            provider.deleted shouldBe listOf(provider.uri)
            provider.file.exists() shouldBe false
            ShadowToast.shownToastCount() shouldBe 2
            ShadowToast.getTextOfLatestToast() shouldBe "Error creating file"
        }
    }

    @Test
    fun documentPicked_resultOk_savesIcon() {
        launchWithAppInfo().use { scenario ->
            idleMainLooper()
            val file = File(ApplicationProvider.getApplicationContext<HiltTestApplication>().cacheDir, "icon_export_test.png")
            scenario.onActivity { activity ->
                pickDocument(activity, DocumentPick.Created(Uri.fromFile(file)))
            }
            idleMainLooper()
            ShadowToast.getTextOfLatestToast() shouldBe "Image saved"
            file.length() shouldBeGreaterThan 0L
        }
    }

    @Test
    fun documentPicked_rotationDuringWrite_finishesWriteAndAdmitsNextSave() {
        val document = createPickedDocument()
        launchWithAppInfo().use { scenario ->
            idleMainLooper()
            pausableIoDispatcher.pause()
            scenario.onActivity { activity ->
                pickDocument(activity, DocumentPick.Created(Uri.fromFile(document)))
            }
            idleMainLooper()
            document.length() shouldBe 0L
            scenario.recreate()
            pausableIoDispatcher.resume()
            idleMainLooper()
            document.hasPngSignature() shouldBe true
            ShadowToast.shownToastCount() shouldBe 1
            ShadowToast.getTextOfLatestToast() shouldBe "Image saved"
            scenario.onActivity { activity ->
                activity.onOptionsItemSelected(RoboMenuItem(R.id.menu_item_icon_save_as_image)) shouldBe true
            }
            idleMainLooper()
            scenario.onActivity { activity ->
                shadowOf(activity).nextStartedActivityForResult.intent.action shouldBe Intent.ACTION_CREATE_DOCUMENT
            }
        }
    }

    @Test
    fun documentPicked_resultCanceled_showsNoToast() {
        launchWithAppInfo().use { scenario ->
            idleMainLooper()
            scenario.onActivity { activity ->
                pickDocument(activity, DocumentPick.Canceled)
            }
            idleMainLooper()
            ShadowToast.shownToastCount() shouldBe 0
        }
    }

    @Test
    fun documentPicked_resultOkWithoutUri_showsCreateError() {
        launchWithAppInfo().use { scenario ->
            idleMainLooper()
            scenario.onActivity { activity ->
                pickDocument(activity, DocumentPick.MissingUri)
            }
            idleMainLooper()
            ShadowToast.shownToastCount() shouldBe 1
            ShadowToast.getTextOfLatestToast() shouldBe "Error creating file"
        }
    }

    @Test
    fun colorPicker_backgroundSlotPicked_changesOnlyThatColor() {
        userSettings.colorEnabled = true
        userSettings.recentBackgroundColors = listOf(DEFAULT_BACKGROUND_COLOR, Color.RED)
        launchWithAppInfo().use { scenario ->
            idleMainLooper()
            scenario.onActivity { activity ->
                pickRecentColor(activity, R.id.colorButtonBackground)
                val state = ViewModelProvider(activity)[IconViewModel::class.java].state.value
                state.style.backgroundColor shouldBe Color.RED
                state.style.foregroundColor shouldBe Color.WHITE
                state.recentBackgroundColors shouldBe listOf(Color.RED, 0xFF0381FE.toInt())
                state.recentForegroundColors shouldBe listOf(Color.WHITE)
            }
        }
    }

    @Test
    fun colorPicker_foregroundSlotPicked_changesOnlyThatColor() {
        userSettings.colorEnabled = true
        userSettings.recentForegroundColors = listOf(Color.WHITE, Color.BLUE)
        launchWithAppInfo().use { scenario ->
            idleMainLooper()
            scenario.onActivity { activity ->
                pickRecentColor(activity, R.id.colorButtonForeground)
                val state = ViewModelProvider(activity)[IconViewModel::class.java].state.value
                state.style.foregroundColor shouldBe Color.BLUE
                state.style.backgroundColor shouldBe 0xFF0381FE.toInt()
                state.recentForegroundColors.first() shouldBe Color.BLUE
                state.recentBackgroundColors shouldBe listOf(0xFF0381FE.toInt())
            }
        }
    }

    @Test
    fun colorButtons_showTheirColorInACircleWithARing() {
        userSettings.colorEnabled = true
        userSettings.recentBackgroundColors = listOf(Color.RED)
        launchWithAppInfo().use { scenario ->
            idleMainLooper()
            scenario.onActivity { activity ->
                val circles = listOf(R.id.colorButtonBackground, R.id.colorButtonForeground).map { activity.colorCircle(it) }
                circles.map { it.getPixel(it.width / 2, it.height / 2) } shouldBe listOf(Color.RED, Color.WHITE)
                circles.map { it.getPixel(it.width / 2, 1) } shouldBe listOf(0xFF999999.toInt(), 0xFF999999.toInt())
                circles.map { it.getPixel(0, 0) } shouldBe listOf(Color.TRANSPARENT, Color.TRANSPARENT)
                val names = listOf(R.id.colorButtonBackground, R.id.colorButtonForeground, R.id.name)
                names.map { activity.findViewById<TextView>(it).currentTextColor }.toSet().size shouldBe 1
            }
        }
    }

    @Test
    fun colorButton_transparentColor_showsACheckerboard() {
        userSettings.colorEnabled = true
        userSettings.recentBackgroundColors = listOf(Color.TRANSPARENT)
        launchWithAppInfo().use { scenario ->
            idleMainLooper()
            scenario.onActivity { activity ->
                val circle = activity.colorCircle(R.id.colorButtonBackground)
                val row = (circle.width / 4 until circle.width * 3 / 4).map { circle.getPixel(it, circle.height / 2) }
                row.toSet() shouldBe setOf(Color.WHITE, 0xFFD9D9D9.toInt())
            }
        }
    }

    private fun IconActivity.colorCircle(buttonId: Int): Bitmap =
        findViewById<Button>(buttonId).compoundDrawablesRelative.first().let { it.toBitmap(it.bounds.width(), it.bounds.height()) }

    @Test
    @Config(qualifiers = "w411dp-h891dp")
    fun preview_scrolledDown_endsAbovePanel() = assertPreviewEndsAbovePanel()

    @Test
    @Config(qualifiers = "w320dp-h480dp")
    fun preview_scrolledDown_endsAbovePanel_onSmallScreen() = assertPreviewEndsAbovePanel()

    private fun assertPreviewEndsAbovePanel() {
        launchWithAppInfo().use { scenario ->
            idleMainLooper()
            scenario.onActivity { it.findViewById<NestedScrollView>(R.id.preview).fullScroll(View.FOCUS_DOWN) }
            idleMainLooper()
            scenario.onActivity { activity ->
                val textBottom = activity.findViewById<View>(R.id.sizeInfo).boundsInWindow().bottom
                textBottom shouldBeLessThanOrEqual activity.findViewById<View>(R.id.sizePanel).boundsInWindow().top
            }
        }
    }

    @Test
    @Config(qualifiers = "w891dp-h411dp-land")
    fun landscape_panelAboveNavigationBar() {
        launchWithAppInfo().use { scenario ->
            idleMainLooper()
            scenario.onActivity { activity ->
                val content = activity.findViewById<View>(android.R.id.content)
                val insets = Insets.of(0, 0, 0, NAVIGATION_BAR_HEIGHT)
                content.dispatchApplyWindowInsets(
                    WindowInsets.Builder().setInsets(WindowInsets.Type.navigationBars(), insets).build(),
                )
            }
            idleMainLooper()
            scenario.onActivity { activity ->
                val navigationBarTop = activity.window.decorView.height - NAVIGATION_BAR_HEIGHT
                activity.findViewById<View>(R.id.sizePanel).boundsInWindow().bottom shouldBeLessThanOrEqual navigationBarTop
            }
        }
    }

    @Test
    @Config(qualifiers = "w412dp-h915dp")
    fun panel_onTallScreen_doesNotScroll() {
        launchWithAppInfo().use { scenario ->
            idleMainLooper()
            scenario.onActivity { activity ->
                val panel = activity.findViewById<View>(R.id.panelScroll)
                panel.canScrollVertically(1) shouldBe false
                panel.canScrollVertically(-1) shouldBe false
            }
        }
    }

    @Test
    @Config(qualifiers = "sw600dp-w800dp-h1280dp")
    fun panel_onTablet_isCentered() = assertPanelCentered(R.id.preview, widthDp = 560)

    @Test
    @Config(qualifiers = "sw600dp-w1280dp-h800dp-land")
    fun panel_onTabletInLandscape_isCenteredInItsHalf() = assertPanelCentered(R.id.sidePanel, widthDp = 510)

    private fun assertPanelCentered(
        columnId: Int,
        widthDp: Int,
    ) {
        launchWithAppInfo().use { scenario ->
            idleMainLooper()
            scenario.onActivity { activity ->
                val panel = activity.findViewById<View>(R.id.sizePanel)
                (panel.width / activity.resources.displayMetrics.density).roundToInt() shouldBe widthDp
                panel.boundsInWindow().centerX() shouldBeInRange
                    activity
                        .findViewById<View>(columnId)
                        .boundsInWindow()
                        .centerX()
                        .let { it - 1..it + 1 }
            }
        }
    }

    @Test
    @Config(qualifiers = "w360dp-h640dp")
    fun smallScreen_everyPanelControlCanBeReached() = assertEveryPanelControlCanBeReached()

    @Test
    @Config(qualifiers = "w480dp-h200dp-land")
    fun landscape_lowWindow_everyPanelControlCanBeReached() = assertEveryPanelControlCanBeReached()

    private fun assertEveryPanelControlCanBeReached() {
        userSettings.colorEnabled = true
        launchWithAppInfo().use { scenario ->
            idleMainLooper()
            panelControls.forEach { id ->
                scenario.onActivity { activity ->
                    val control = activity.findViewById<View>(id)
                    control.requestRectangleOnScreen(Rect(0, 0, control.width, control.height), true)
                }
                idleMainLooper()
                scenario.onActivity { activity ->
                    val control = activity.findViewById<View>(id)
                    val visible = Rect()
                    control.getGlobalVisibleRect(visible) shouldBe true
                    visible.height() shouldBe control.height
                    (control as? Button)?.let { it.height shouldBeGreaterThanOrEqual it.minHeight }
                }
            }
        }
    }

    @Test
    @Config(qualifiers = "ar-rEG-ldrtl-w411dp-h891dp")
    fun panel_rightToLeft_isMirrored() {
        userSettings.colorEnabled = true
        launchWithAppInfo().use { scenario ->
            idleMainLooper()
            scenario.onActivity { activity ->
                assertStartsRightOf(activity, R.id.name, R.id.pictures)
                assertStartsRightOf(activity, R.id.colorButtonBackground, R.id.colorButtonForeground)
            }
        }
    }

    @Test
    @Config(qualifiers = "ar-rEG-ldrtl-w891dp-h411dp-land")
    fun landscape_rightToLeft_panelIsLeftOfPreview() {
        launchWithAppInfo().use { scenario ->
            idleMainLooper()
            scenario.onActivity { assertStartsRightOf(it, R.id.preview, R.id.sidePanel) }
        }
    }

    private fun assertStartsRightOf(
        activity: IconActivity,
        first: Int,
        second: Int,
    ) {
        activity.findViewById<View>(second).boundsInWindow().right shouldBeLessThanOrEqual
            activity.findViewById<View>(first).boundsInWindow().left
    }

    @Test
    fun panelControls_haveNamesForAccessibility() = assertPanelControlNames()

    @Test
    @Config(qualifiers = "land")
    fun panelControls_haveNamesForAccessibility_inLandscape() = assertPanelControlNames()

    private fun assertPanelControlNames() {
        userSettings.colorEnabled = true
        launchWithAppInfo().use { scenario ->
            idleMainLooper()
            scenario.onActivity { activity ->
                panelControls.map { id ->
                    val node = activity.findViewById<View>(id).createAccessibilityNodeInfo()
                    (node.contentDescription ?: node.hintText ?: node.text)?.toString()
                } shouldBe listOf("Size", "Size", "Color", "Background", "Foreground")
            }
        }
    }

    @Test
    fun icon_contentDescription_namesApp() {
        launchWithAppInfo().use { scenario ->
            idleMainLooper()
            scenario.onActivity { activity ->
                activity.findViewById<ImageView>(R.id.icon).contentDescription shouldBe "Example App icon"
            }
        }
    }

    @Test
    @Config(qualifiers = "de")
    fun icon_contentDescription_namesApp_inGerman() {
        launchWithAppInfo().use { scenario ->
            idleMainLooper()
            scenario.onActivity { activity ->
                activity.findViewById<ImageView>(R.id.icon).contentDescription shouldBe "Icon von Example App"
            }
        }
    }

    @Test
    @Config(qualifiers = "land")
    fun icon_contentDescription_namesApp_inLandscape() {
        launchWithAppInfo().use { scenario ->
            idleMainLooper()
            scenario.onActivity { activity ->
                activity.findViewById<ImageView>(R.id.icon).contentDescription shouldBe "Example App icon"
            }
        }
    }

    @Test
    @Config(qualifiers = "de-land")
    fun icon_contentDescription_namesApp_inGermanLandscape() {
        launchWithAppInfo().use { scenario ->
            idleMainLooper()
            scenario.onActivity { activity ->
                activity.findViewById<ImageView>(R.id.icon).contentDescription shouldBe "Icon von Example App"
            }
        }
    }

    @Test
    fun icon_contentDescription_withoutAppName_keepsGenericFallback() {
        launchWithoutAppInfo().use { scenario ->
            idleMainLooper()
            scenario.onActivity { activity ->
                activity.findViewById<ImageView>(R.id.icon).contentDescription shouldBe "App icon"
            }
        }
    }

    @Test
    @Config(qualifiers = "de")
    fun icon_contentDescription_withoutAppName_keepsGermanGenericFallback() {
        launchWithoutAppInfo().use { scenario ->
            idleMainLooper()
            scenario.onActivity { activity ->
                activity.findViewById<ImageView>(R.id.icon).contentDescription shouldBe "App-Icon"
            }
        }
    }

    private fun IconActivity.preparedExportMenuItemsEnabled(): List<Boolean> {
        val menu = PopupMenu(this, findViewById(R.id.icon)).menu
        menuInflater.inflate(R.menu.menu_icon, menu)
        onPrepareOptionsMenu(menu)
        return listOf(R.id.menu_item_icon_save_as_image, R.id.menu_item_icon_share).map { menu.findItem(it).isEnabled }
    }

    private fun createPickedDocument(): File =
        File(ApplicationProvider.getApplicationContext<HiltTestApplication>().cacheDir, "icon_export_test.png").apply { createNewFile() }

    companion object {
        private const val NAVIGATION_BAR_HEIGHT = 48
        private val testBitmap: Bitmap = Bitmap.createBitmap(64, 64, Bitmap.Config.ARGB_8888)

        private val panelControls =
            listOf(
                R.id.size_seekbar,
                R.id.size_edittext,
                R.id.color_switch,
                R.id.colorButtonBackground,
                R.id.colorButtonForeground,
            )
    }
}

private fun View.boundsInWindow(): Rect {
    val (left, top) = IntArray(2).also(::getLocationInWindow)
    return Rect(left, top, left + width, top + height)
}
