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
import android.content.DialogInterface.BUTTON_NEGATIVE
import android.content.DialogInterface.BUTTON_POSITIVE
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.content.res.Configuration
import android.graphics.Color
import android.net.Uri
import android.view.View
import android.view.ViewGroup
import android.view.accessibility.AccessibilityNodeInfo
import android.view.inputmethod.EditorInfo
import android.widget.Button
import android.widget.EditText
import android.widget.ImageView
import android.widget.TextView
import androidx.appcompat.widget.SwitchCompat
import androidx.core.graphics.createBitmap
import androidx.core.net.toUri
import androidx.core.view.drawToBitmap
import androidx.core.view.isVisible
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.ViewModelProvider
import androidx.picker3.app.SeslColorPickerDialog
import androidx.recyclerview.widget.GridLayoutManager
import androidx.recyclerview.widget.RecyclerView
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import dagger.hilt.android.testing.BindValue
import dagger.hilt.android.testing.HiltAndroidTest
import dagger.hilt.android.testing.HiltTestApplication
import dagger.hilt.android.testing.UninstallModules
import de.lemke.commonutils.HiltTestRule
import de.lemke.commonutils.di.DefaultDispatcher
import de.lemke.commonutils.di.IoDispatcher
import de.lemke.commonutils.idleMainLooper
import de.lemke.commonutils.receivePickerResult
import de.lemke.commonutils.returnFromLaunchedScreen
import de.lemke.commonutils.ui.utils.singleLaunchActivity
import de.lemke.geticon.R
import de.lemke.geticon.data.FakeAppIcon
import de.lemke.geticon.data.FakeIconArchives
import de.lemke.geticon.data.FakeIconRenderer
import de.lemke.geticon.data.FakePackageLookup
import de.lemke.geticon.data.IconArchives
import de.lemke.geticon.data.IconRenderer
import de.lemke.geticon.data.PackageLookup
import de.lemke.geticon.data.UserSettings
import de.lemke.geticon.di.AppCoroutinesModule
import de.lemke.geticon.di.IconArchivesModule
import de.lemke.geticon.di.IconRendererModule
import de.lemke.geticon.di.PackageLookupModule
import de.lemke.geticon.domain.model.IconLook
import de.lemke.geticon.domain.model.IconShape
import de.lemke.geticon.ui.widget.PanelCard
import de.lemke.geticon.ui.widget.PictureChoiceRow
import de.lemke.geticon.ui.widget.StyleDots
import dev.oneuiproject.oneui.dialog.ProgressDialog
import dev.oneuiproject.oneui.layout.ToolbarLayout
import io.kotest.matchers.ints.shouldBeGreaterThan
import io.kotest.matchers.ints.shouldBeLessThanOrEqual
import io.kotest.matchers.shouldBe
import io.kotest.matchers.types.shouldBeInstanceOf
import javax.inject.Inject
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.fakes.RoboMenuItem
import org.robolectric.shadows.ShadowDialog
import org.robolectric.shadows.ShadowToast

@HiltAndroidTest
@RunWith(AndroidJUnit4::class)
@Config(application = HiltTestApplication::class, sdk = [36])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@UninstallModules(AppCoroutinesModule::class, IconArchivesModule::class, IconRendererModule::class, PackageLookupModule::class)
class BatchPreviewActivityTest {
    @get:Rule(order = 0)
    val hiltRule = HiltTestRule(this)

    private val target: Uri = "content://test/zip".toUri()
    private val icon = FakeAppIcon(createBitmap(8, 8))
    private val archives = FakeIconArchives()

    @BindValue
    @JvmField
    val iconArchives: IconArchives = archives

    @BindValue
    @JvmField
    val iconRenderer: IconRenderer = FakeIconRenderer(icon)

    @BindValue
    @JvmField
    val packageLookup: PackageLookup = FakePackageLookup(app("com.a"), app("com.b"))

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

    private val BatchPreviewActivity.icons: RecyclerView get() = findViewById(R.id.icons)
    private val BatchPreviewActivity.layout: ToolbarLayout get() = layoutOf(findViewById(R.id.sizePanel))

    @Before
    fun setup() = hiltRule.inject()

    private fun app(name: String) = ApplicationInfo().apply { packageName = name }

    private fun layoutOf(view: View): ToolbarLayout = generateSequence(view.parent) { it.parent }.filterIsInstance<ToolbarLayout>().first()

    private fun withPage(
        vararg packageNames: String = arrayOf("com.a", "com.b"),
        block: ActivityScenario<BatchPreviewActivity>.() -> Unit,
    ) {
        val context = ApplicationProvider.getApplicationContext<HiltTestApplication>()
        val intent = BatchPreviewActivity.intent(context, packageNames.map { BatchApp(it, "$it.Main", "Example App") })
        ActivityScenario.launchActivityForResult<BatchPreviewActivity>(intent).use { scenario ->
            idleMainLooper()
            scenario.block()
        }
    }

    /** Runs [block] and then everything that it posted. */
    private fun ActivityScenario<BatchPreviewActivity>.act(block: (BatchPreviewActivity) -> Unit) {
        onActivity(block)
        idleMainLooper()
    }

    private fun BatchPreviewActivity.cell(position: Int): View = icons.findViewHolderForAdapterPosition(position)!!.itemView

    private fun BatchPreviewActivity.dots(position: Int): StyleDots = cell(position).findViewById(R.id.dots)

    private fun useTwoLooks() {
        userSettings.colorEnabled = true
        icon.looks = listOf(IconLook.AUTOMATIC, IconLook.BRIGHTNESS)
    }

    /** Taps "Save" and picks [target] in the picker. Returns the intent of the picker. */
    private fun ActivityScenario<BatchPreviewActivity>.save(): Intent {
        lateinit var picker: Intent
        act { it.onOptionsItemSelected(RoboMenuItem(R.id.menu_item_batch_save)) shouldBe true }
        act { picker = it.receivePickerResult(RESULT_OK, Intent().setData(target)) }
        return picker
    }

    @Test
    fun `shows each app with its icon and the number of icons`() =
        withPage {
            act { activity ->
                activity.icons.adapter!!.itemCount shouldBe 2
                activity.cell(0).findViewById<TextView>(R.id.name).text shouldBe "Example App"
                activity.cell(0).contentDescription shouldBe "Example App"
                activity.layout.collapsedSubtitle shouldBe "2 icons"
                activity.findViewById<View>(R.id.styleRow).isVisible shouldBe false
            }
        }

    @Test
    fun `the grid has as many columns as fit`() =
        withPage {
            act { activity ->
                val layoutManager = activity.icons.layoutManager.shouldBeInstanceOf<GridLayoutManager>()
                val width = activity.icons.width - activity.icons.paddingLeft - activity.icons.paddingRight
                layoutManager.spanCount shouldBe width / activity.resources.getDimensionPixelSize(R.dimen.batch_cell_min_width)
            }
        }

    @Test
    fun `the panel leaves the upper half of the page free`() =
        withPage {
            act { activity ->
                val panel = activity.findViewById<PanelCard>(R.id.sizePanel)
                panel.maxHeight shouldBe activity.layout.height / 2
                panel.height shouldBeLessThanOrEqual panel.maxHeight
            }
        }

    @Test
    fun `an icon with one look has no dots and no action`() =
        withPage {
            act { activity ->
                activity.dots(0).count shouldBe 0
                activity.cell(0).isClickable shouldBe false
                activity.cell(0).isFocusable shouldBe false
            }
        }

    @Test
    fun `a tap shows the next look and names it`() {
        useTwoLooks()
        withPage {
            act { activity ->
                activity.dots(0).count shouldBe 2
                activity.dots(0).selected shouldBe 0
                activity.cell(0).contentDescription shouldBe "Example App, Style 1 of 2, automatic"
                val node = activity.cell(0).createAccessibilityNodeInfo()
                node.actionList.first { it.id == AccessibilityNodeInfo.ACTION_CLICK }.label shouldBe "Next style"
                activity.cell(0).performClick()
            }
            act { activity ->
                activity.dots(0).selected shouldBe 1
                activity.cell(0).contentDescription shouldBe "Example App, Style 2 of 2"
                activity.dots(1).selected shouldBe 0
            }
        }
    }

    @Test
    fun `the darker dot is at the start in left to right`() = checkDots(darkerDotIsLeft = true)

    @Test
    @Config(qualifiers = "ar-rEG-ldrtl")
    fun `the darker dot is at the start in right to left`() = checkDots(darkerDotIsLeft = false)

    private fun checkDots(darkerDotIsLeft: Boolean) {
        useTwoLooks()
        withPage {
            act { activity ->
                val dots = activity.dots(0)
                val picture = dots.drawToBitmap()
                val step = activity.resources.getDimension(R.dimen.style_dot_size) + activity.resources.getDimension(R.dimen.style_dot_gap)
                val colors = listOf(-step / 2, step / 2).map { picture.getPixel((dots.width / 2 + it).toInt(), dots.height / 2) }
                val expected = listOf(activity.getColor(R.color.style_dot_selected), activity.getColor(R.color.style_dot))
                colors shouldBe if (darkerDotIsLeft) expected else expected.reversed()
                picture.getPixel(0, dots.height / 2) shouldBe Color.TRANSPARENT
            }
        }
    }

    @Test
    fun `the panel changes the style of all icons`() =
        withPage {
            act { it.findViewById<PictureChoiceRow>(R.id.shapeRow).onSelected(1) }
            act { it.findViewById<SwitchCompat>(R.id.color_switch).isChecked = true }
            act { activity ->
                activity.findViewById<EditText>(R.id.size_edittext).apply {
                    setText("256")
                    onEditorAction(EditorInfo.IME_ACTION_DONE)
                }
            }
            userSettings.iconShape shouldBe IconShape.entries[1]
            userSettings.colorEnabled shouldBe true
            userSettings.iconSize shouldBe 256
            icon.renders.takeLast(2).map { it.shape to it.colorEnabled } shouldBe List(2) { IconShape.entries[1] to true }
        }

    @Test
    fun `picked colors are used for all icons`() {
        userSettings.colorEnabled = true
        userSettings.recentBackgroundColors = listOf(Color.RED, Color.GREEN)
        userSettings.recentForegroundColors = listOf(Color.WHITE, Color.BLACK)
        withPage {
            act { it.pickSecondRecentColor(R.id.colorButtonBackground) }
            act { it.pickSecondRecentColor(R.id.colorButtonForeground) }
            icon.renders.last().backgroundColor shouldBe Color.GREEN
            icon.renders.last().foregroundColor shouldBe Color.BLACK
        }
    }

    private fun BatchPreviewActivity.pickSecondRecentColor(buttonId: Int) {
        findViewById<Button>(buttonId).performClick()
        val dialog = ShadowDialog.getLatestDialog() as SeslColorPickerDialog
        dialog
            .requireViewById<ViewGroup>(androidx.picker.R.id.sesl_color_picker_used_color_item_list_layout)
            .getChildAt(1)
            .performClick()
        dialog.getButton(BUTTON_POSITIVE).performClick()
    }

    @Test
    fun `Save writes a zip file and ends the page`() =
        withPage {
            val picker = save()
            picker.action shouldBe Intent.ACTION_CREATE_DOCUMENT
            picker.type shouldBe "application/zip"
            picker.getStringExtra(Intent.EXTRA_TITLE)!!.startsWith("GetIcon_2_icons") shouldBe true
            archives.entries.getValue(target).keys shouldBe setOf("com.a_mask.png", "com.b_mask.png")
            ShadowToast.getTextOfLatestToast() shouldBe "2 icons saved"
            result.resultCode shouldBe RESULT_OK
        }

    @Test
    @Config(qualifiers = "+de")
    fun `the German page names the saved icons`() =
        withPage {
            act { it.layout.collapsedSubtitle shouldBe "2 Icons" }
            save()
            ShadowToast.getTextOfLatestToast() shouldBe "2 Icons gespeichert"
        }

    @Test
    fun `names the number of icons that failed`() =
        withPage {
            (packageLookup as FakePackageLookup).applicationInfos -= "com.b"
            save()
            ShadowToast.getTextOfLatestToast() shouldBe "1 icon saved, 1 failed"
        }

    @Test
    fun `a failed export shows an error and keeps the page`() =
        withPage {
            archives.failure = IllegalStateException("test")
            save()
            ShadowToast.getTextOfLatestToast() shouldBe "Error creating file"
            state shouldBe Lifecycle.State.RESUMED
        }

    @Test
    fun `a canceled picker keeps the page and Save works again`() =
        withPage {
            act { it.onOptionsItemSelected(RoboMenuItem(R.id.menu_item_batch_save)) }
            act { it.receivePickerResult(RESULT_CANCELED, null) }
            save().action shouldBe Intent.ACTION_CREATE_DOCUMENT
        }

    @Test
    fun `the progress survives a recreation and a cancel stops the export`() =
        withPage {
            val gate = CompletableDeferred<Unit>()
            archives.onAdd = { if (it.startsWith("com.b")) gate.await() }
            save()
            shownProgress().progress shouldBe 1
            shownProgress().max shouldBe 2
            recreate()
            idleMainLooper()
            shownProgress().progress shouldBe 1
            act { shownProgress().getButton(BUTTON_NEGATIVE).performClick() }
            ShadowDialog.getLatestDialog().isShowing shouldBe false
            act { it.isFinishing shouldBe false }
        }

    @Test
    fun `the screen stays on only while the export runs`() =
        withPage {
            archives.onAdd = { CompletableDeferred<Unit>().await() }
            act { it.keepsScreenOn shouldBe false }
            save()
            act { it.keepsScreenOn shouldBe true }
            recreate()
            idleMainLooper()
            act { it.keepsScreenOn shouldBe true }
            act { shownProgress().getButton(BUTTON_NEGATIVE).performClick() }
            act { it.keepsScreenOn shouldBe false }
        }

    private val BatchPreviewActivity.keepsScreenOn: Boolean get() = layout.keepScreenOn

    @Test
    fun `the dialog follows the progress`() {
        (packageLookup as FakePackageLookup).applicationInfos["com.c"] = app("com.c")
        withPage("com.a", "com.b", "com.c") {
            val gates =
                mapOf(
                    "com.a_mask.png" to null,
                    "com.b_mask.png" to CompletableDeferred<Unit>(),
                    "com.c_mask.png" to CompletableDeferred(),
                )
            archives.onAdd = { gates.getValue(it)?.await() }
            save()
            val dialog = shownProgress()
            dialog.progress shouldBe 1
            gates.getValue("com.b_mask.png")?.complete(Unit)
            idleMainLooper()
            shownProgress() shouldBe dialog
            dialog.progress shouldBe 2
        }
    }

    @Test
    fun `an icon that cannot be drawn has no picture`() {
        icon.failure = IllegalStateException("test")
        withPage {
            act { activity ->
                activity.cell(0).findViewById<TextView>(R.id.name).text shouldBe "Example App"
                activity.cell(0).findViewById<ImageView>(R.id.picture).drawable shouldBe null
            }
        }
    }

    @Test
    fun `a cell has its name before its picture`() {
        icon.gate = CompletableDeferred()
        withPage {
            act { activity ->
                activity.cell(0).findViewById<ImageView>(R.id.picture).drawable shouldBe null
                activity.cell(0).findViewById<TextView>(R.id.name).text shouldBe "Example App"
                activity.cell(0).contentDescription shouldBe "Example App"
            }
        }
    }

    @Test
    fun `the page has no subtitle until the installed apps are known`() {
        val gate = CompletableDeferred<Unit>()
        (packageLookup as FakePackageLookup).gate = gate
        withPage {
            act { it.layout.collapsedSubtitle shouldBe null }
            gate.complete(Unit)
            idleMainLooper()
            act { it.layout.collapsedSubtitle shouldBe "2 icons" }
        }
    }

    @Test
    fun `a picker that the launch latch drops opens on the next resume`() =
        withPage {
            act { activity ->
                activity.singleLaunchActivity(Intent(activity, IconActivity::class.java)) shouldBe true
                ViewModelProvider(activity)[BatchPreviewViewModel::class.java].onSave()
            }
            act { shadowOf(it).nextStartedActivity.component?.className shouldBe IconActivity::class.java.name }
            act { shadowOf(it).nextStartedActivity shouldBe null }
            returnFromLaunchedScreen()
            idleMainLooper()
            act { shadowOf(it).nextStartedActivityForResult.intent.action shouldBe Intent.ACTION_CREATE_DOCUMENT }
        }

    private fun shownProgress(): ProgressDialog =
        ShadowDialog.getLatestDialog().shouldBeInstanceOf<ProgressDialog>().also { it.isShowing shouldBe true }

    @Test
    fun `an unknown menu entry is not handled`() =
        withPage {
            act { it.onOptionsItemSelected(RoboMenuItem(0)) shouldBe false }
        }

    @Test
    @Config(qualifiers = "+w891dp-h411dp-land")
    fun `landscape shows the panel beside the icons`() =
        withPage {
            act { activity ->
                val panel = activity.findViewById<View>(R.id.sidePanel)
                panel.width shouldBeGreaterThan 0
                panel.left shouldBe activity.icons.right
                activity.onConfigurationChanged(Configuration(activity.resources.configuration))
            }
        }

    @Test
    fun `a configuration change in portrait keeps the page`() =
        withPage {
            act { it.onConfigurationChanged(Configuration(it.resources.configuration)) }
            act { it.icons.adapter!!.itemCount shouldBe 2 }
        }
}
