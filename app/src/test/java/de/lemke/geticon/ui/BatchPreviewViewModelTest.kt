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
import android.content.pm.ApplicationInfo
import android.net.Uri
import androidx.core.graphics.createBitmap
import androidx.core.net.toUri
import androidx.lifecycle.SavedStateHandle
import androidx.test.ext.junit.runners.AndroidJUnit4
import de.lemke.commonutils.clearForTest
import de.lemke.commonutils.freshTestPreferences
import de.lemke.commonutils.ui.utils.DocumentPick
import de.lemke.commonutils.ui.utils.FakeBitmapExporter
import de.lemke.geticon.data.FakeAppIcon
import de.lemke.geticon.data.FakeIconArchives
import de.lemke.geticon.data.FakeIconRenderer
import de.lemke.geticon.data.FakePackageLookup
import de.lemke.geticon.data.UserSettings
import de.lemke.geticon.domain.DrawBatchIconUseCase
import de.lemke.geticon.domain.ExportIconsUseCase
import de.lemke.geticon.domain.model.IconLook
import de.lemke.geticon.domain.model.IconShape
import io.kotest.matchers.collections.shouldContain
import io.kotest.matchers.collections.shouldNotContain
import io.kotest.matchers.shouldBe
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import kotlinx.coroutines.withContext
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(AndroidJUnit4::class)
@Config(application = Application::class, sdk = [36])
class BatchPreviewViewModelTest {
    private val target: Uri = "content://test/zip".toUri()
    private val icon = FakeAppIcon(createBitmap(1, 1))
    private val renderer = FakeIconRenderer(icon)
    private val lookup = FakePackageLookup(app("com.a"), app("com.b"))
    private val archives = FakeIconArchives()
    private val exporter = FakeBitmapExporter()
    private val settings = UserSettings(freshTestPreferences())
    private val exportIcons = ExportIconsUseCase(lookup, renderer, archives, exporter, settings)
    private val handle = handleOf("com.a", "com.b")
    private val viewModels = mutableListOf<BatchPreviewViewModel>()

    private val BatchPreviewViewModel.packageNames get() = state.value.apps?.map { it.packageName }
    private val BatchPreviewViewModel.looks get() = state.value.cells.map { it.look }

    private fun app(name: String) = ApplicationInfo().apply { packageName = name }

    private fun handleOf(vararg packageNames: String) =
        SavedStateHandle(
            mapOf(
                BatchPreviewActivity.KEY_PACKAGE_NAMES to arrayListOf(*packageNames),
                BatchPreviewActivity.KEY_ACTIVITY_NAMES to ArrayList(packageNames.map { "$it.Main" }),
                BatchPreviewActivity.KEY_LABELS to ArrayList(packageNames.map { "Label of $it" }),
            ),
        )

    private fun viewModel(handle: SavedStateHandle = this.handle): BatchPreviewViewModel {
        val drawIcon = DrawBatchIconUseCase(lookup, renderer, UnconfinedTestDispatcher())
        return BatchPreviewViewModel(handle, settings, lookup, drawIcon, exportIcons, renderer).also { viewModels += it }
    }

    /** A page that shows both apps, whose icons have two looks. */
    private fun colorfulViewModel(): BatchPreviewViewModel {
        settings.colorEnabled = true
        icon.looks = listOf(IconLook.AUTOMATIC, IconLook.BRIGHTNESS)
        return viewModel().apply { onCellsShown(0..1, iconSize = 96) }
    }

    @Before
    fun setMain() = Dispatchers.setMain(UnconfinedTestDispatcher())

    @After
    fun clear() {
        viewModels.forEach { it.clearForTest() }
        Dispatchers.resetMain()
    }

    @Test
    fun `shows the installed apps in the last used style`() {
        settings.iconSize = 256
        settings.iconShape = IconShape.CIRCLE
        val state = viewModel(handleOf("com.b", "com.gone", "com.a")).state.value
        state.style.size shouldBe 256
        state.style.shape shouldBe IconShape.CIRCLE
        state.shapes shouldBe IconShape.entries
        state.cells shouldBe
            listOf(
                BatchCell(BatchApp("com.b", "com.b.Main", "Label of com.b"), null, IconLook.AUTOMATIC),
                BatchCell(BatchApp("com.a", "com.a.Main", "Label of com.a"), null, IconLook.AUTOMATIC),
            )
    }

    @Test
    fun `shows no app without a request`() {
        viewModel(SavedStateHandle()).packageNames shouldBe emptyList()
    }

    @Test
    fun `draws only the cells on the screen in their size`() {
        val viewModel = viewModel()
        renderer.loaded shouldBe emptyList()
        viewModel.onCellsShown(1..1, iconSize = 96)
        renderer.loaded.map { it.packageName } shouldBe listOf("com.b")
        renderer.loadedActivities shouldBe listOf("com.b.Main")
        icon.renders.single().size shouldBe 96
        viewModel.state.value.cells
            .map { it.icon?.picture } shouldBe listOf(null, icon.bitmap)
    }

    @Test
    fun `draws an icon that fails only once`() {
        icon.failure = IllegalStateException("test")
        val viewModel = viewModel()
        viewModel.onCellsShown(0..0, iconSize = 96)
        icon.renders.size shouldBe 1
        viewModel.state.value.cells
            .first()
            .icon
            ?.picture shouldBe null
    }

    @Test
    fun `keeps the old picture until the new one is drawn`() {
        val viewModel = viewModel()
        viewModel.onCellsShown(0..0, iconSize = 96)
        icon.gate = CompletableDeferred()
        viewModel.onShapeSelected(IconShape.SQUARE)
        viewModel.state.value.cells
            .first()
            .icon
            ?.picture shouldBe icon.bitmap
        viewModel.state.value.drawn
            .getValue("com.a")
            .style.shape shouldBe IconShape.PHONE
        icon.gate?.complete(Unit)
        viewModel.state.value.drawn
            .getValue("com.a")
            .style.shape shouldBe IconShape.SQUARE
    }

    @Test
    fun `keeps at most 64 pictures and drops the oldest off the screen`() {
        val names = List(70) { "com.app$it" }
        names.forEach { lookup.applicationInfos[it] = app(it) }
        val viewModel = viewModel(handleOf(*names.toTypedArray()))
        viewModel.onCellsShown(0..63, iconSize = 96)
        viewModel.onCellsShown(60..69, iconSize = 96)
        val drawn = viewModel.state.value.drawn.keys
        drawn.size shouldBe 64
        drawn shouldNotContain "com.app5"
        drawn shouldContain "com.app6"
        drawn shouldContain "com.app69"
    }

    @Test
    fun `another size draws no picture and is stored within the limits`() {
        val viewModel = viewModel()
        viewModel.onCellsShown(0..1, iconSize = 96)
        viewModel.onSizeChanged(256)
        icon.renders.size shouldBe 2
        settings.iconSize shouldBe 256
        viewModel.onSizeChanged(5000)
        viewModel.state.value.style.size shouldBe 1024
        settings.iconSize shouldBe 1024
    }

    @Test
    fun `color and shape redraw both cells and are stored`() {
        val viewModel = viewModel()
        viewModel.onCellsShown(0..1, iconSize = 96)
        viewModel.onColorChanged(true)
        icon.renders.drop(2).map { it.colorEnabled } shouldBe listOf(true, true)
        viewModel.onShapeSelected(IconShape.CIRCLE)
        icon.renders.drop(4).map { it.shape } shouldBe listOf(IconShape.CIRCLE, IconShape.CIRCLE)
        settings.colorEnabled shouldBe true
        settings.iconShape shouldBe IconShape.CIRCLE
    }

    @Test
    fun `picked colors are used and stored as the most recent ones`() {
        val viewModel = viewModel()
        viewModel.onForegroundColorChanged(0xFF111111.toInt())
        viewModel.onBackgroundColorChanged(0xFF222222.toInt())
        val state = viewModel.state.value
        state.style.foregroundColor shouldBe 0xFF111111.toInt()
        state.style.backgroundColor shouldBe 0xFF222222.toInt()
        state.recentForegroundColors.first() shouldBe 0xFF111111.toInt()
        settings.recentForegroundColors.first() shouldBe 0xFF111111.toInt()
        settings.recentBackgroundColors.first() shouldBe 0xFF222222.toInt()
    }

    @Test
    fun `a tap gives the next look and after the last one the automatic look`() {
        val viewModel = colorfulViewModel()
        viewModel.onCellClicked("com.a")
        viewModel.looks shouldBe listOf(IconLook.BRIGHTNESS, IconLook.AUTOMATIC)
        icon.renders.last().look shouldBe IconLook.BRIGHTNESS
        viewModel.onCellClicked("com.a")
        viewModel.looks shouldBe listOf(IconLook.AUTOMATIC, IconLook.AUTOMATIC)
        viewModel.state.value.looks shouldBe emptyMap()
    }

    @Test
    fun `a tap on an icon that is not drawn changes nothing`() {
        val viewModel = viewModel()
        viewModel.onCellClicked("com.a")
        viewModel.state.value.looks shouldBe emptyMap()
    }

    @Test
    fun `a look that the shape lacks comes back with the old shape`() {
        icon.looksOfShapes[IconShape.SQUARE] = listOf(IconLook.AUTOMATIC)
        val viewModel = colorfulViewModel()
        viewModel.onCellClicked("com.a")
        viewModel.onShapeSelected(IconShape.SQUARE)
        viewModel.looks.first() shouldBe IconLook.AUTOMATIC
        viewModel.onShapeSelected(IconShape.PHONE)
        viewModel.looks.first() shouldBe IconLook.BRIGHTNESS
    }

    @Test
    fun `color off and on again brings back the look`() {
        val viewModel = colorfulViewModel()
        viewModel.onCellClicked("com.a")
        viewModel.onColorChanged(false)
        viewModel.state.value.cells
            .first()
            .icon
            ?.looks shouldBe listOf(IconLook.AUTOMATIC)
        viewModel.onColorChanged(true)
        viewModel.looks.first() shouldBe IconLook.BRIGHTNESS
    }

    @Test
    fun `a new view model keeps the apps and the looks`() {
        colorfulViewModel().onCellClicked("com.b")
        val restored = viewModel()
        restored.packageNames shouldBe listOf("com.a", "com.b")
        restored.state.value.looks shouldBe mapOf("com.b" to IconLook.BRIGHTNESS)
        restored.looks shouldBe listOf(IconLook.AUTOMATIC, IconLook.AUTOMATIC)
        restored.onCellsShown(0..1, iconSize = 96)
        restored.looks shouldBe listOf(IconLook.AUTOMATIC, IconLook.BRIGHTNESS)
    }

    @Test
    fun `saving asks for a document named after the number of icons`() {
        val viewModel = viewModel()
        viewModel.onSave()
        viewModel.export.value shouldBe IconsExport.PickTarget("GetIcon_2_icons")
    }

    @Test
    fun `saving does nothing without an app`() {
        val withoutApps = viewModel(SavedStateHandle())
        withoutApps.onSave()
        withoutApps.export.value shouldBe IconsExport.Idle
    }

    @Test
    fun `saving does nothing before the apps are known`() {
        lookup.gate = CompletableDeferred()
        val loading = viewModel()
        loading.state.value.cells shouldBe emptyList()
        loading.onSave()
        loading.export.value shouldBe IconsExport.Idle
    }

    @Test
    fun `exports each icon in its look and the chosen size`() {
        settings.iconSize = 256
        val viewModel = colorfulViewModel()
        viewModel.onCellClicked("com.a")
        icon.renders.clear()
        viewModel.onTargetPicked(DocumentPick.Created(target))
        icon.renders.map { it.size to it.look } shouldBe listOf(256 to IconLook.BRIGHTNESS, 256 to IconLook.AUTOMATIC)
        viewModel.export.value shouldBe IconsExport.Saved(saved = 2, failed = 0)
        viewModel.onExportHandled(IconsExport.Failed)
        viewModel.export.value shouldBe IconsExport.Saved(saved = 2, failed = 0)
        viewModel.onExportHandled(IconsExport.Saved(saved = 2, failed = 0))
        viewModel.export.value shouldBe IconsExport.Idle
    }

    @Test
    fun `a document picked before the apps are known waits for them`() {
        val gate = CompletableDeferred<Unit>()
        lookup.gate = gate
        val viewModel = viewModel()
        viewModel.onTargetPicked(DocumentPick.Created(target))
        viewModel.export.value shouldBe IconsExport.Idle
        gate.complete(Unit)
        viewModel.export.value shouldBe IconsExport.Saved(saved = 2, failed = 0)
    }

    @Test
    fun `reports the progress`() {
        val gate = CompletableDeferred<Unit>()
        archives.onAdd = { if (it.startsWith("com.b")) gate.await() }
        val viewModel = viewModel()
        viewModel.onTargetPicked(DocumentPick.Created(target))
        viewModel.export.value shouldBe IconsExport.Running(done = 1, total = 2)
        gate.complete(Unit)
        viewModel.export.value shouldBe IconsExport.Saved(saved = 2, failed = 0)
    }

    @Test
    fun `a cancel deletes the document`() {
        archives.onAdd = { CompletableDeferred<Unit>().await() }
        val viewModel = viewModel()
        viewModel.onTargetPicked(DocumentPick.Created(target))
        viewModel.cancelExport()
        viewModel.export.value shouldBe IconsExport.Idle
        exporter.deletedDocuments shouldBe listOf(target)
    }

    @Test
    fun `a cancel during the last icon stays a cancel once the icon is done`() {
        val gate = CompletableDeferred<Unit>()
        archives.onAdd = { if (it.startsWith("com.b")) withContext(NonCancellable) { gate.await() } }
        val viewModel = viewModel()
        viewModel.onTargetPicked(DocumentPick.Created(target))
        viewModel.cancelExport()
        gate.complete(Unit)
        viewModel.export.value shouldBe IconsExport.Idle
        exporter.deletedDocuments shouldBe listOf(target)
    }

    @Test
    fun `a cancel before the apps are known deletes the document`() {
        lookup.gate = CompletableDeferred()
        val viewModel = viewModel()
        viewModel.onTargetPicked(DocumentPick.Created(target))
        viewModel.cancelExport()
        exporter.deletedDocuments shouldBe listOf(target)
        settings.unfinishedExport shouldBe ""
    }

    @Test
    fun `a cancel while another export runs deletes only its own document`() {
        val gate = CompletableDeferred<Unit>()
        val waitingTarget = "content://test/waiting".toUri()
        archives.onAdd = { gate.await() }
        val running = viewModel()
        running.onTargetPicked(DocumentPick.Created(target))
        val waiting = viewModel()
        waiting.onTargetPicked(DocumentPick.Created(waitingTarget))
        waiting.cancelExport()
        exporter.deletedDocuments shouldBe listOf(waitingTarget)
        settings.unfinishedExport shouldBe "content://test/zip"
        gate.complete(Unit)
        running.export.value shouldBe IconsExport.Saved(saved = 2, failed = 0)
        exporter.deletedDocuments shouldBe listOf(waitingTarget)
        settings.unfinishedExport shouldBe ""
    }

    @Test
    fun `a cancel without an export changes nothing`() {
        val viewModel = viewModel()
        viewModel.cancelExport()
        viewModel.export.value shouldBe IconsExport.Idle
    }

    @Test
    fun `no icon saved is a failure`() {
        archives.notEncodable += icon.bitmap
        val viewModel = viewModel()
        viewModel.onTargetPicked(DocumentPick.Created(target))
        viewModel.export.value shouldBe IconsExport.Failed
    }

    @Test
    fun `a pick without a document fails and a canceled one changes nothing`() {
        val viewModel = viewModel()
        viewModel.onTargetPicked(DocumentPick.Canceled)
        viewModel.export.value shouldBe IconsExport.Idle
        viewModel.onTargetPicked(DocumentPick.MissingUri)
        viewModel.export.value shouldBe IconsExport.Failed
    }

    @Test
    fun `an export that a dead process left fails at the start`() {
        settings.unfinishedExport = "content://test/zip"
        viewModel().export.value shouldBe IconsExport.Failed
        exporter.deletedDocuments shouldBe listOf(target)
    }

    @Test
    fun `a second view model leaves a running export alone`() {
        archives.onAdd = { CompletableDeferred<Unit>().await() }
        viewModel().onTargetPicked(DocumentPick.Created(target))
        viewModel().export.value shouldBe IconsExport.Idle
        exporter.deletedDocuments shouldBe emptyList()
    }
}
