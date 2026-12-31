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
import androidx.core.graphics.createBitmap
import androidx.core.net.toUri
import androidx.lifecycle.SavedStateHandle
import androidx.picker.model.AppInfo
import androidx.test.ext.junit.runners.AndroidJUnit4
import de.lemke.commonutils.clearForTest
import de.lemke.commonutils.freshTestPreferences
import de.lemke.commonutils.ui.utils.FakeBitmapExporter
import de.lemke.geticon.data.FakeAppIcon
import de.lemke.geticon.data.FakeIconArchives
import de.lemke.geticon.data.FakeIconRenderer
import de.lemke.geticon.data.FakePackageLookup
import de.lemke.geticon.data.UserSettings
import de.lemke.geticon.domain.ExportIconsUseCase
import dev.oneuiproject.oneui.layout.ToolbarLayout.AllSelectorState
import io.kotest.matchers.shouldBe
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(AndroidJUnit4::class)
@Config(application = Application::class, sdk = [36])
class AppSelectionViewModelTest {
    private val appA = AppInfo("com.a", "")
    private val appB = AppInfo("com.b", "")
    private val exporter = FakeBitmapExporter()
    private val settings = UserSettings(freshTestPreferences())
    private val handle = SavedStateHandle()
    private val viewModels = mutableListOf<AppSelectionViewModel>()

    private fun viewModel(): AppSelectionViewModel {
        val renderer = FakeIconRenderer(FakeAppIcon(createBitmap(1, 1)))
        val exportIcons = ExportIconsUseCase(FakePackageLookup(), renderer, FakeIconArchives(), exporter, settings)
        return AppSelectionViewModel(handle, exportIcons).also { viewModels += it }
    }

    @Before
    fun setMain() = Dispatchers.setMain(UnconfinedTestDispatcher())

    @After
    fun clear() {
        viewModels.forEach { it.clearForTest() }
        Dispatchers.resetMain()
    }

    @Test
    fun `counts the selected apps and checks All once each shown app is selected`() {
        val viewModel = viewModel()
        viewModel.onShownAppsChanged(listOf(appA, appB))
        viewModel.start()
        viewModel.allSelector.value shouldBe AllSelectorState(totalSelected = 0, isChecked = false)
        viewModel.onSelectionChanged(appA, isSelected = true)
        viewModel.selection.value shouldBe setOf(appA)
        viewModel.allSelector.value shouldBe AllSelectorState(totalSelected = 1, isChecked = false)
        viewModel.onSelectionChanged(appB, isSelected = true)
        viewModel.allSelector.value shouldBe AllSelectorState(totalSelected = 2, isChecked = true)
        viewModel.onSelectionChanged(appA, isSelected = false)
        viewModel.selection.value shouldBe setOf(appB)
    }

    @Test
    fun `All is not checked without a shown app`() {
        val viewModel = viewModel()
        viewModel.start()
        viewModel.allSelector.value shouldBe AllSelectorState(totalSelected = 0, isChecked = false)
    }

    @Test
    fun `All changes only the given apps`() {
        val viewModel = viewModel()
        viewModel.start()
        viewModel.onSelectionChanged(appA, isSelected = true)
        viewModel.onAllChanged(listOf(appB), isSelected = true)
        viewModel.selection.value shouldBe setOf(appA, appB)
        viewModel.onAllChanged(listOf(appB), isSelected = false)
        viewModel.selection.value shouldBe setOf(appA)
    }

    @Test
    fun `selects nothing outside a selection`() {
        val viewModel = viewModel()
        viewModel.onSelectionChanged(appA, isSelected = true)
        viewModel.onAllChanged(listOf(appA), isSelected = true)
        viewModel.onAppsLoaded(listOf(appA))
        viewModel.selection.value shouldBe null
    }

    @Test
    fun `drops a selected app that is gone`() {
        val viewModel = viewModel()
        viewModel.start()
        viewModel.onAllChanged(listOf(appA, appB), isSelected = true)
        viewModel.onAppsLoaded(listOf(appB))
        viewModel.selection.value shouldBe setOf(appB)
    }

    @Test
    fun `a new view model keeps the selection until it ends`() {
        val viewModel = viewModel()
        viewModel.start()
        viewModel.onSelectionChanged(appA, isSelected = true)
        viewModel().selection.value shouldBe setOf(appA)
        viewModel.end()
        viewModel().selection.value shouldBe null
    }

    @Test
    fun `reports an export that a dead process left once and deletes its document`() {
        settings.unfinishedExport = "content://test/zip"
        val viewModel = viewModel()
        viewModel.isExportBroken.value shouldBe true
        exporter.deletedDocuments shouldBe listOf("content://test/zip".toUri())
        viewModel.onBrokenExportHandled()
        viewModel.isExportBroken.value shouldBe false
    }

    @Test
    fun `reports nothing without an unfinished export`() {
        viewModel().isExportBroken.value shouldBe false
        exporter.deletedDocuments shouldBe emptyList()
    }
}
