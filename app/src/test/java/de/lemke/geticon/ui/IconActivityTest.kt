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
import android.text.Spanned
import android.text.style.TextAppearanceSpan
import android.view.View
import android.view.ViewGroup
import android.view.WindowInsets
import android.widget.Button
import android.widget.CheckBox
import android.widget.EditText
import android.widget.ImageView
import android.widget.PopupMenu
import android.widget.TextView
import androidx.appcompat.widget.SeslSeekBar
import androidx.core.content.IntentCompat
import androidx.core.view.drawToBitmap
import androidx.core.widget.NestedScrollView
import androidx.lifecycle.ViewModelProvider
import androidx.picker3.app.SeslColorPickerDialog
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import androidx.test.espresso.Espresso.onView
import androidx.test.espresso.action.ViewActions.click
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
import de.lemke.geticon.domain.model.IconKind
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
import javax.inject.Inject
import kotlin.math.roundToInt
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
            ViewModelProvider(stopped)[IconViewModel::class.java].onMaskChanged(false)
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
            ViewModelProvider(activity)[IconViewModel::class.java].onMaskChanged(false)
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
                activity.findViewById<SeslSeekBar>(R.id.size_seekbar).progress = 256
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
                activity.findViewById<SeslSeekBar>(R.id.size_seekbar).progress = 256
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
                activity.findViewById<SeslSeekBar>(R.id.size_seekbar).progress = 256
                val item = RoboMenuItem(android.R.id.home)
                activity.onOptionsItemSelected(item) shouldBe false
            }
        }
    }

    @Test
    fun maskedCheckbox_click_togglesMask() {
        launchWithAppInfo().use { scenario ->
            scenario.onActivity { activity ->
                // performClick() calls toggle() before the enabled check, firing the listener
                // with isRendering=false regardless of whether the checkbox is enabled.
                activity.findViewById<CheckBox>(R.id.masked_checkbox).performClick()
            }
            idleMainLooper()
            scenario.onActivity { activity ->
                ViewModelProvider(activity)[IconViewModel::class.java]
                    .state.value.style.maskEnabled shouldBe false
            }
        }
    }

    @Test
    fun colorCheckbox_click_togglesColor() {
        launchWithAppInfo().use { scenario ->
            idleMainLooper()
            onView(withId(R.id.color_checkbox)).perform(click())
            idleMainLooper()
            scenario.onActivity { activity ->
                ViewModelProvider(activity)[IconViewModel::class.java]
                    .state.value.style.colorEnabled shouldBe true
            }
        }
    }

    @Test
    fun colorCheckbox_programmaticUncheck_doesNotCallViewModel() {
        appIcon.kind = IconKind.MASKABLE
        launchWithAppInfo().use { scenario ->
            scenario.onActivity { activity ->
                activity.findViewById<CheckBox>(R.id.color_checkbox).performClick()
            }
            idleMainLooper()
            scenario.onActivity { activity ->
                ViewModelProvider(activity)[IconViewModel::class.java]
                    .state.value.style.colorEnabled shouldBe true
                activity.findViewById<CheckBox>(R.id.color_checkbox).isChecked shouldBe false
                listOf(R.id.colorButtonBackground, R.id.colorButtonForeground).forEach { id ->
                    val button = activity.findViewById<Button>(id)
                    button.isEnabled shouldBe false
                    button.disabledTint() shouldBe 0x66E4E4E7
                    button.currentTextColor shouldBe 0xFF8C8C8C.toInt()
                }
            }
        }
    }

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
                activity.findViewById<SeslSeekBar>(R.id.size_seekbar).progress = 256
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
        launchWithAppInfo().use { scenario ->
            idleMainLooper()
            scenario.onActivity { activity -> activity.findViewById<SeslSeekBar>(R.id.size_seekbar).progress = 1024 }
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
        launchWithAppInfo().use { scenario ->
            idleMainLooper()
            scenario.onActivity { activity -> activity.findViewById<SeslSeekBar>(R.id.size_seekbar).progress = 16 }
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
    fun seekbar_movedAwayAndBack_showsEachSizeAndKeepsThePicture() {
        launchWithAppInfo().use { scenario ->
            idleMainLooper()
            for (progress in listOf(100, 200, 100)) {
                scenario.onActivity { activity -> activity.findViewById<SeslSeekBar>(R.id.size_seekbar).progress = progress }
                idleMainLooper()
                scenario.onActivity { it.sizeInfo() shouldBe "$progress × $progress px · sharp" }
            }
            scenario.onActivity { activity ->
                ViewModelProvider(activity)[IconViewModel::class.java]
                    .state.value.style.size shouldBe 100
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
            scenario.onActivity { activity -> activity.findViewById<SeslSeekBar>(R.id.size_seekbar).progress = 288 }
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
            for (size in listOf(16, 1024)) {
                scenario.onActivity { activity -> activity.findViewById<SeslSeekBar>(R.id.size_seekbar).progress = size }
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
    fun colorButtons_colorDisabled_showDisabledPresentation() {
        launchWithAppInfo().use { scenario ->
            idleMainLooper()
            scenario.onActivity { activity ->
                listOf(R.id.colorButtonBackground, R.id.colorButtonForeground).forEach { id ->
                    val button = activity.findViewById<Button>(id)
                    button.isEnabled shouldBe false
                    button.disabledTint() shouldBe 0x66E4E4E7
                    button.currentTextColor shouldBe 0xFF8C8C8C.toInt()
                }
            }
        }
    }

    @Test
    fun backgroundColorButton_brightColorPicked_showsColorWithBlackText() {
        userSettings.recentBackgroundColors = listOf(DEFAULT_BACKGROUND_COLOR, Color.WHITE)
        launchWithAppInfo().use { scenario ->
            scenario.onActivity { activity ->
                activity.findViewById<CheckBox>(R.id.color_checkbox).performClick()
            }
            idleMainLooper()
            scenario.onActivity { activity ->
                pickRecentColor(activity, R.id.colorButtonBackground)
            }
            idleMainLooper()
            scenario.onActivity { activity ->
                val button = activity.findViewById<Button>(R.id.colorButtonBackground)
                button.isEnabled shouldBe true
                button.backgroundTintList?.defaultColor shouldBe Color.WHITE
                button.currentTextColor shouldBe Color.BLACK
            }
        }
    }

    @Test
    fun foregroundColorButton_darkColorPicked_showsColorWithWhiteText() {
        userSettings.recentForegroundColors = listOf(Color.WHITE, Color.BLACK)
        launchWithAppInfo().use { scenario ->
            scenario.onActivity { activity ->
                activity.findViewById<CheckBox>(R.id.color_checkbox).performClick()
            }
            idleMainLooper()
            scenario.onActivity { activity ->
                pickRecentColor(activity, R.id.colorButtonForeground)
            }
            idleMainLooper()
            scenario.onActivity { activity ->
                val button = activity.findViewById<Button>(R.id.colorButtonForeground)
                button.isEnabled shouldBe true
                button.backgroundTintList?.defaultColor shouldBe Color.BLACK
                button.currentTextColor shouldBe Color.WHITE
            }
        }
    }

    @Test
    fun foregroundColorButton_translucentDarkColorPicked_usesBlackTextOverLightWindow() {
        val translucentBlack = Color.argb(0x42, 0, 0, 0)
        userSettings.recentForegroundColors = listOf(Color.WHITE, translucentBlack)
        launchWithAppInfo().use { scenario ->
            scenario.onActivity { activity ->
                activity.findViewById<CheckBox>(R.id.color_checkbox).performClick()
            }
            idleMainLooper()
            scenario.onActivity { activity ->
                pickRecentColor(activity, R.id.colorButtonForeground)
            }
            idleMainLooper()
            scenario.onActivity { activity ->
                val button = activity.findViewById<Button>(R.id.colorButtonForeground)
                button.isEnabled shouldBe true
                button.backgroundTintList?.defaultColor shouldBe translucentBlack
                button.currentTextColor shouldBe Color.BLACK
            }
        }
    }

    @Test
    @Config(qualifiers = "night")
    fun foregroundColorButton_translucentDarkColorPicked_usesWhiteTextOverDarkWindow() {
        val translucentBlack = Color.argb(0x42, 0, 0, 0)
        userSettings.recentForegroundColors = listOf(Color.WHITE, translucentBlack)
        launchWithAppInfo().use { scenario ->
            scenario.onActivity { activity ->
                activity.findViewById<CheckBox>(R.id.color_checkbox).performClick()
            }
            idleMainLooper()
            scenario.onActivity { activity ->
                pickRecentColor(activity, R.id.colorButtonForeground)
            }
            idleMainLooper()
            scenario.onActivity { activity ->
                val button = activity.findViewById<Button>(R.id.colorButtonForeground)
                button.isEnabled shouldBe true
                button.backgroundTintList?.defaultColor shouldBe translucentBlack
                button.currentTextColor shouldBe Color.WHITE
            }
        }
    }

    @Test
    fun colorButtons_haveOutlineAroundEveryColor() {
        colorButtonOutlines(colorEnabled = true) shouldBe listOf(0xFF999999.toInt(), 0xFF999999.toInt())
    }

    @Test
    fun colorButtons_disabled_haveFaintOutline() {
        val outline = colorButtonOutlines(colorEnabled = false)
        outline.distinct().size shouldBe 1
        outline.first() shouldNotBe 0xFF999999.toInt()
        Color.alpha(outline.first()) shouldNotBe 0
    }

    private fun colorButtonOutlines(colorEnabled: Boolean): List<Int> {
        userSettings.colorEnabled = colorEnabled
        return launchWithAppInfo().use { scenario ->
            idleMainLooper()
            var outlines = emptyList<Int>()
            scenario.onActivity { activity ->
                outlines =
                    listOf(R.id.colorButtonBackground, R.id.colorButtonForeground).map {
                        val button = activity.findViewById<View>(it)
                        button.isEnabled shouldBe colorEnabled
                        button.drawToBitmap().getPixel(button.width / 2, 0)
                    }
            }
            outlines
        }
    }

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
    fun landscape_colorButtonsAboveNavigationBar() {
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
                listOf(R.id.colorButtonBackground, R.id.colorButtonForeground).forEach {
                    activity.findViewById<View>(it).boundsInWindow().bottom shouldBeLessThanOrEqual navigationBarTop
                }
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
    fun panel_onTabletInLandscape_isCenteredInItsHalf() = assertPanelCentered(R.id.sidePanel, widthDp = 410)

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
        launchWithAppInfo().use { scenario ->
            idleMainLooper()
            scenario.onActivity { activity ->
                assertStartsRightOf(activity, R.id.size_seekbar, R.id.size_edittext)
                assertStartsRightOf(activity, R.id.masked_checkbox, R.id.color_checkbox)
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
        launchWithAppInfo().use { scenario ->
            idleMainLooper()
            scenario.onActivity { activity ->
                panelControls.map { id ->
                    val node = activity.findViewById<View>(id).createAccessibilityNodeInfo()
                    (node.contentDescription ?: node.hintText ?: node.text)?.toString()
                } shouldBe listOf("Size", "Size", "Masked", "Color", "Background", "Foreground")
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
                R.id.masked_checkbox,
                R.id.color_checkbox,
                R.id.colorButtonBackground,
                R.id.colorButtonForeground,
            )
    }
}

private fun View.boundsInWindow(): Rect {
    val (left, top) = IntArray(2).also(::getLocationInWindow)
    return Rect(left, top, left + width, top + height)
}

private fun Button.disabledTint() = backgroundTintList?.getColorForState(intArrayOf(-android.R.attr.state_enabled), Color.TRANSPARENT)
