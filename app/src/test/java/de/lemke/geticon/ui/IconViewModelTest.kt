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

import android.content.ClipData
import android.content.pm.ApplicationInfo
import android.graphics.Bitmap
import android.net.Uri
import androidx.lifecycle.SavedStateHandle
import app.cash.turbine.test
import de.lemke.commonutils.clearForTest
import de.lemke.commonutils.data.FakeSharedPreferences
import de.lemke.commonutils.data.SaveLocation
import de.lemke.commonutils.ui.utils.BitmapExport
import de.lemke.commonutils.ui.utils.BitmapSaveResult
import de.lemke.commonutils.ui.utils.BitmapShareFile
import de.lemke.commonutils.ui.utils.DocumentPick
import de.lemke.commonutils.ui.utils.FakeBitmapExporter
import de.lemke.commonutils.ui.utils.FakeBitmapExporter.Call
import de.lemke.geticon.data.FakeApkImporter
import de.lemke.geticon.data.FakeAppIcon
import de.lemke.geticon.data.FakeIconRenderer
import de.lemke.geticon.data.UserSettings
import de.lemke.geticon.data.UserSettings.Companion.MAX_ICON_SIZE
import de.lemke.geticon.data.UserSettings.Companion.MIN_ICON_SIZE
import de.lemke.geticon.domain.model.IconLook
import de.lemke.geticon.domain.model.IconShape
import de.lemke.geticon.domain.model.IconSource
import de.lemke.geticon.domain.model.IconStyle
import io.kotest.assertions.withClue
import io.kotest.core.spec.style.ShouldSpec
import io.kotest.matchers.shouldBe
import io.kotest.matchers.types.shouldBeSameInstanceAs
import io.mockk.mockk
import io.mockk.spyk
import io.mockk.verify
import java.io.File
import java.io.IOException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.setMain

@OptIn(ExperimentalCoroutinesApi::class)
class IconViewModelTest : ShouldSpec(
    {
        lateinit var userSettings: UserSettings
        lateinit var exporter: FakeBitmapExporter
        lateinit var appIcon: FakeAppIcon
        lateinit var renderer: FakeIconRenderer
        lateinit var apkImporter: FakeApkImporter

        val defaultForegroundColors = listOf(UserSettings.DEFAULT_FOREGROUND_COLOR)
        val defaultBackgroundColors = listOf(UserSettings.DEFAULT_BACKGROUND_COLOR)
        val icon = mockk<Bitmap>()
        val preview = mockk<Bitmap>()
        val defaultStyle =
            IconStyle(
                size = 512,
                shape = IconShape.PHONE,
                colorEnabled = false,
                foregroundColor = -1,
                backgroundColor = 0xFF0381FE.toInt(),
            )
        val previewStyle = defaultStyle.copy(size = 0)

        beforeEach {
            userSettings = UserSettings(FakeSharedPreferences())
            exporter = FakeBitmapExporter()
            appIcon = FakeAppIcon(icon, preview)
            renderer = FakeIconRenderer(appIcon)
            apkImporter = FakeApkImporter()
        }

        afterEach { apkImporter.cacheDir.deleteRecursively() }

        fun appInfoAt(sourceFile: File) =
            ApplicationInfo().also {
                it.packageName = "com.example.test"
                it.sourceDir = sourceFile.absolutePath
            }

        fun handleOf(appInfo: ApplicationInfo?): SavedStateHandle =
            if (appInfo != null) SavedStateHandle(mapOf(IconActivity.KEY_APPLICATION_INFO to appInfo)) else SavedStateHandle()

        fun buildViewModel(
            appInfo: ApplicationInfo? = null,
            settings: UserSettings = userSettings,
            handle: SavedStateHandle = handleOf(appInfo),
        ) = IconViewModel(handle, settings, renderer, exporter, apkImporter)

        context("null applicationInfo") {
            should("exit with AppNotFound immediately") {
                val viewModel = buildViewModel(appInfo = null)
                viewModel.exit.value shouldBe IconExit.AppNotFound
            }

            should("onExitHandled returns the exit to None") {
                val viewModel = buildViewModel(appInfo = null)
                viewModel.exit.test {
                    awaitItem() shouldBe IconExit.AppNotFound
                    viewModel.onExitHandled(IconExit.AppNotFound)
                    awaitItem() shouldBe IconExit.None
                }
            }

            should("onExitHandled keeps an exit other than the handled one") {
                val viewModel = buildViewModel(appInfo = null)
                viewModel.onExitHandled(IconExit.GenerateFailed)
                viewModel.exit.value shouldBe IconExit.AppNotFound
            }

            should("not read from userSettings") {
                val spyPreferences = spyk(FakeSharedPreferences())
                val viewModel = buildViewModel(appInfo = null, settings = UserSettings(spyPreferences))
                viewModel.state.value shouldBe IconUiState()
                verify(exactly = 0) { spyPreferences.getInt(any(), any()) }
                verify(exactly = 0) { spyPreferences.getBoolean(any(), any()) }
                verify(exactly = 0) { spyPreferences.getString(any(), any()) }
            }

            should("onShapeSelected renders nothing when applicationInfo is null") {
                val viewModel = buildViewModel(appInfo = null)
                viewModel.onShapeSelected(IconShape.SQUARE)
                renderer.loaded shouldBe emptyList()
                appIcon.previews shouldBe emptyList()
            }

            should("onCleared does nothing when applicationInfo is null") {
                buildViewModel(appInfo = null).clearForTest()
            }

            should("onSave, onCopy and onShare export nothing without an icon") {
                val viewModel = buildViewModel(appInfo = null)
                viewModel.onSave()
                viewModel.onCopy()
                viewModel.onShare()
                exporter.calls shouldBe emptyList()
                viewModel.export.value shouldBe BitmapExport.Idle
            }
        }

        context("valid applicationInfo") {
            val appInfo = ApplicationInfo().also { it.packageName = "com.example.test" }

            should("load the initial style from userSettings and preview the app in it") {
                val viewModel = buildViewModel(appInfo)
                viewModel.state.value.style shouldBe defaultStyle
                renderer.loaded shouldBe listOf(appInfo)
                renderer.loadedActivities shouldBe listOf("")
                renderer.loadedWithOthers shouldBe listOf(true)
                appIcon.previews shouldBe listOf(previewStyle)
                appIcon.renders shouldBe emptyList()
            }

            should("hold the placeholder mark, the preview and the sharp size of the icon after init") {
                appIcon.isPlaceholder = true
                appIcon.sharpUpTo = 288
                val viewModel = buildViewModel(appInfo)
                viewModel.state.value.isPlaceholder shouldBe true
                viewModel.state.value.preview shouldBe preview
                viewModel.state.value.sharpUpTo shouldBe 288
            }

            should("name the size above which the icon gets blurry only while the chosen size is larger") {
                appIcon.sharpUpTo = 288
                val viewModel = buildViewModel(appInfo)
                viewModel.state.value.blurryAbove shouldBe 288
                viewModel.onSizeChanged(289)
                viewModel.state.value.blurryAbove shouldBe 288
                viewModel.onSizeChanged(288)
                viewModel.state.value.blurryAbove shouldBe null
            }

            should("show name and stored settings and take changes while the icon loads") {
                renderer.gate = CompletableDeferred()
                renderer.label = "Example"
                userSettings.colorEnabled = true
                userSettings.iconSize = 192
                val viewModel = buildViewModel(appInfo)
                viewModel.state.value.appName shouldBe "Example"
                viewModel.state.value.preview shouldBe null
                viewModel.state.value.style shouldBe defaultStyle.copy(size = 192, colorEnabled = true)
                viewModel.onShapeSelected(IconShape.SQUARE)
                renderer.gate?.complete(Unit)
                viewModel.state.value.style shouldBe defaultStyle.copy(size = 192, colorEnabled = true, shape = IconShape.SQUARE)
                appIcon.previews shouldBe listOf(previewStyle.copy(colorEnabled = true, shape = IconShape.SQUARE))
            }

            should("offer the shapes of this phone") {
                renderer.shapes = listOf(IconShape.PHONE, IconShape.SQUARE)
                buildViewModel(appInfo).state.value.shapes shouldBe listOf(IconShape.PHONE, IconShape.SQUARE)
            }

            should("show the shape of the phone for a stored shape it does not offer, and keep the stored one") {
                renderer.shapes = listOf(IconShape.PHONE, IconShape.SQUARE)
                userSettings.iconShape = IconShape.CIRCLE
                buildViewModel(appInfo).state.value.style shouldBe defaultStyle
                userSettings.iconShape shouldBe IconShape.CIRCLE
            }

            should("start with the original icon and offer the sources that the icon has") {
                appIcon.sources = listOf(IconSource.Original, IconSource.HomeScreen)
                val state = buildViewModel(appInfo).state.value
                state.source shouldBe IconSource.Original
                state.sources shouldBe listOf(SourceChoice(IconSource.Original, icon), SourceChoice(IconSource.HomeScreen, icon))
                appIcon.pictureSizes shouldBe listOf(156)
                state.showsSources shouldBe true
            }

            should("show no row for one different source or before the first picture") {
                buildViewModel(appInfo).state.value.showsSources shouldBe false
                appIcon.sources = listOf(IconSource.Original, IconSource.HomeScreen)
                appIcon.differentSources = listOf(IconSource.Original)
                buildViewModel(appInfo).state.value.showsSources shouldBe false
                appIcon.differentSources = null
                appIcon.gate = CompletableDeferred()
                buildViewModel(appInfo).state.value.showsSources shouldBe false
            }

            should("draw and export the home screen icon after its choice") {
                appIcon.sources = listOf(IconSource.Original, IconSource.HomeScreen)
                val viewModel = buildViewModel(appInfo)
                viewModel.onSourceSelected(IconSource.HomeScreen)
                viewModel.onSave()
                appIcon.previewSources shouldBe listOf(IconSource.Original, IconSource.HomeScreen)
                appIcon.renderSources shouldBe listOf(IconSource.HomeScreen)
            }

            should("keep the source in the saved state of the page only") {
                appIcon.sources = listOf(IconSource.Original, IconSource.HomeScreen)
                val handle = handleOf(appInfo)
                buildViewModel(handle = handle).onSourceSelected(IconSource.HomeScreen)
                buildViewModel(handle = handle).state.value.source shouldBe IconSource.HomeScreen
                buildViewModel(appInfo).state.value.source shouldBe IconSource.Original
                appIcon.sources = listOf(IconSource.Original)
                buildViewModel(handle = handle).state.value.source shouldBe IconSource.Original
            }

            should("load the icon of the tapped entry and start with the first source") {
                appIcon.sources = listOf(IconSource.Current(3), IconSource.Original)
                val handle =
                    SavedStateHandle(
                        mapOf(
                            IconActivity.KEY_APPLICATION_INFO to appInfo,
                            IconActivity.KEY_ACTIVITY_NAME to "com.example.Entry",
                        ),
                    )
                buildViewModel(handle = handle).state.value.source shouldBe IconSource.Current(3)
                renderer.loadedActivities shouldBe listOf("com.example.Entry")
                appIcon.previewSources shouldBe listOf(IconSource.Current(3))
            }

            should("show the row with the first picture and add each icon once it is drawn") {
                appIcon.sources = listOf(IconSource.Original, IconSource.HomeScreen)
                appIcon.picturesGate = CompletableDeferred()
                val viewModel = buildViewModel(appInfo)
                viewModel.state.value.showsSources shouldBe true
                viewModel.state.value.sources shouldBe listOf(SourceChoice(IconSource.Original, icon))
                appIcon.picturesGate?.complete(Unit)
                viewModel.state.value.sources shouldBe
                    listOf(SourceChoice(IconSource.Original, icon), SourceChoice(IconSource.HomeScreen, icon))
            }

            should("go back to the first icon when the restored one looks like another icon") {
                appIcon.sources = listOf(IconSource.Original, IconSource.HomeScreen, IconSource.Alternative(4))
                val handle = handleOf(appInfo)
                buildViewModel(handle = handle).onSourceSelected(IconSource.Alternative(4))
                appIcon.differentSources = listOf(IconSource.Original, IconSource.HomeScreen)
                buildViewModel(handle = handle).state.value.source shouldBe IconSource.Original
                appIcon.differentSources = null
                buildViewModel(handle = handle).state.value.source shouldBe IconSource.Original
            }

            should("drop an alternative that cannot be drawn and keep the page") {
                appIcon.sources = listOf(IconSource.Original, IconSource.HomeScreen, IconSource.Alternative(4))
                val viewModel = buildViewModel(appInfo)
                appIcon.failure = OutOfMemoryError("test")
                appIcon.failingSource = IconSource.Alternative(4)
                viewModel.onSourceSelected(IconSource.Alternative(4))
                viewModel.exit.value shouldBe IconExit.None
                viewModel.state.value.source shouldBe IconSource.Original
                viewModel.state.value.sources
                    .map { it.source } shouldBe listOf(IconSource.Original, IconSource.HomeScreen)
            }

            should("hide the row when the only other icon cannot be drawn") {
                appIcon.sources = listOf(IconSource.Original, IconSource.Alternative(1))
                appIcon.missingPicture = IconSource.Alternative(1)
                val state = buildViewModel(appInfo).state.value
                state.showsSources shouldBe false
                state.source shouldBe IconSource.Original
            }

            should("keep the icon that is chosen while the one before fails") {
                appIcon.sources = listOf(IconSource.Original, IconSource.Alternative(3), IconSource.Alternative(5))
                val handle = handleOf(appInfo)
                val viewModel = buildViewModel(handle = handle)
                appIcon.failure = OutOfMemoryError("test")
                appIcon.failingSource = IconSource.Alternative(3)
                appIcon.gate = CompletableDeferred()
                viewModel.onSourceSelected(IconSource.Alternative(3))
                viewModel.onSourceSelected(IconSource.Alternative(5))
                appIcon.gate?.complete(Unit)
                viewModel.state.value.source shouldBe IconSource.Alternative(5)
                viewModel.state.value.sources
                    .map { it.source } shouldBe listOf(IconSource.Original, IconSource.Alternative(5))
                appIcon.previewSources.last() shouldBe IconSource.Alternative(5)
                buildViewModel(handle = handle).state.value.source shouldBe IconSource.Alternative(5)
            }

            should("hide the row when the only other icon fails after its small picture") {
                appIcon.sources = listOf(IconSource.Original, IconSource.Alternative(1))
                val viewModel = buildViewModel(appInfo)
                viewModel.state.value.showsSources shouldBe true
                appIcon.failure = OutOfMemoryError("test")
                appIcon.failingSource = IconSource.Alternative(1)
                viewModel.onSourceSelected(IconSource.Alternative(1))
                viewModel.state.value.showsSources shouldBe false
            }

            should("hide the row when the only other icon fails before its small picture") {
                appIcon.sources = listOf(IconSource.Original, IconSource.Alternative(1))
                val handle = handleOf(appInfo)
                buildViewModel(handle = handle).onSourceSelected(IconSource.Alternative(1))
                appIcon.failure = OutOfMemoryError("test")
                appIcon.failingSource = IconSource.Alternative(1)
                val state = buildViewModel(handle = handle).state.value
                state.source shouldBe IconSource.Original
                state.showsSources shouldBe false
            }

            should("number the alternatives of the row without gaps") {
                appIcon.sources =
                    listOf(IconSource.Current(2), IconSource.Original, IconSource.Alternative(3), IconSource.Alternative(7))
                val cells = buildViewModel(appInfo).state.value.sourceCells()
                cells.map { it.number } shouldBe listOf(0, 0, 1, 2)
                cells.map { it.isSelected } shouldBe listOf(true, false, false, false)
            }

            should("drop an alternative that looks like another icon once the small pictures are drawn") {
                appIcon.sources = listOf(IconSource.Original, IconSource.Alternative(1), IconSource.Alternative(2))
                appIcon.differentSources = listOf(IconSource.Original, IconSource.Alternative(2))
                appIcon.gate = CompletableDeferred()
                val viewModel = buildViewModel(appInfo)
                appIcon.pictureSizes shouldBe emptyList()
                appIcon.gate?.complete(Unit)
                viewModel.state.value.sources shouldBe
                    listOf(SourceChoice(IconSource.Original, icon), SourceChoice(IconSource.Alternative(2), icon))
            }

            should("draw no small pictures of the sources for one source") {
                buildViewModel(appInfo).state.value.sources shouldBe listOf(SourceChoice(IconSource.Original))
                appIcon.pictureSizes shouldBe emptyList()
            }

            should("exit with GenerateFailed when the small picture of the default icon cannot be drawn") {
                appIcon.sources = listOf(IconSource.Original, IconSource.Round)
                appIcon.picturesFailure = IOException("test")
                buildViewModel(appInfo).exit.value shouldBe IconExit.GenerateFailed
            }

            should("draw one small picture for each look only with color") {
                appIcon.looks = listOf(IconLook.AUTOMATIC, IconLook.CONTRAST)
                val viewModel = buildViewModel(appInfo)
                viewModel.state.value.styles shouldBe listOf(StyleChoice(IconLook.AUTOMATIC), StyleChoice(IconLook.CONTRAST))
                viewModel.onColorChanged(true)
                viewModel.state.value.styles shouldBe listOf(StyleChoice(IconLook.AUTOMATIC, icon), StyleChoice(IconLook.CONTRAST, icon))
                val small = defaultStyle.copy(size = 156, colorEnabled = true)
                appIcon.renders shouldBe listOf(small, small.copy(look = IconLook.CONTRAST))
            }

            should("draw the small pictures again only for another shape or color") {
                appIcon.looks = listOf(IconLook.AUTOMATIC, IconLook.CONTRAST)
                userSettings.colorEnabled = true
                val viewModel = buildViewModel(appInfo)
                viewModel.onLookSelected(IconLook.CONTRAST)
                viewModel.onSizeChanged(300)
                viewModel.onColorChanged(false)
                viewModel.onColorChanged(true)
                appIcon.renders.size shouldBe 2
                viewModel.onShapeSelected(IconShape.CIRCLE)
                appIcon.renders.size shouldBe 4
                viewModel.onForegroundColorChanged(0xFF00FF00.toInt())
                appIcon.renders.size shouldBe 6
            }

            should("keep the styles with their pictures until the pictures of another shape are drawn") {
                appIcon.looks = listOf(IconLook.AUTOMATIC, IconLook.CONTRAST, IconLook.BRIGHTNESS)
                appIcon.looksOfShapes[IconShape.CIRCLE] = listOf(IconLook.AUTOMATIC, IconLook.BRIGHTNESS)
                userSettings.colorEnabled = true
                val viewModel = buildViewModel(appInfo)
                val previewGate = CompletableDeferred<Unit>()
                val pictureGate = CompletableDeferred<Unit>()
                appIcon.gate = previewGate
                viewModel.onShapeSelected(IconShape.CIRCLE)
                appIcon.gate = pictureGate
                previewGate.complete(Unit)
                appIcon.renders.last().shape shouldBe IconShape.CIRCLE
                viewModel.state.value.styles shouldBe
                    listOf(
                        StyleChoice(IconLook.AUTOMATIC, icon),
                        StyleChoice(IconLook.CONTRAST, icon),
                        StyleChoice(IconLook.BRIGHTNESS, icon),
                    )
                pictureGate.complete(Unit)
                viewModel.state.value.styles shouldBe listOf(StyleChoice(IconLook.AUTOMATIC, icon), StyleChoice(IconLook.BRIGHTNESS, icon))
            }

            should("offer the first styles together with the preview, before their pictures are drawn") {
                appIcon.looks = listOf(IconLook.AUTOMATIC, IconLook.CONTRAST)
                userSettings.colorEnabled = true
                val previewGate = CompletableDeferred<Unit>()
                val pictureGate = CompletableDeferred<Unit>()
                appIcon.gate = previewGate
                val viewModel = buildViewModel(appInfo)
                appIcon.gate = pictureGate
                previewGate.complete(Unit)
                viewModel.state.value.preview shouldBe preview
                viewModel.state.value.styles shouldBe listOf(StyleChoice(IconLook.AUTOMATIC), StyleChoice(IconLook.CONTRAST))
                pictureGate.complete(Unit)
                viewModel.state.value.styles shouldBe listOf(StyleChoice(IconLook.AUTOMATIC, icon), StyleChoice(IconLook.CONTRAST, icon))
            }

            should("draw no small pictures for one look") {
                userSettings.colorEnabled = true
                buildViewModel(appInfo).state.value.styles shouldBe listOf(StyleChoice(IconLook.AUTOMATIC))
                appIcon.renders shouldBe emptyList()
            }

            should("keep the chosen look while another shape does not offer it") {
                appIcon.looks = listOf(IconLook.AUTOMATIC, IconLook.CONTRAST)
                appIcon.looksOfShapes[IconShape.CIRCLE] = listOf(IconLook.AUTOMATIC)
                userSettings.colorEnabled = true
                val viewModel = buildViewModel(appInfo)
                viewModel.onLookSelected(IconLook.CONTRAST)
                viewModel.onShapeSelected(IconShape.CIRCLE)
                viewModel.state.value.styles shouldBe listOf(StyleChoice(IconLook.AUTOMATIC))
                viewModel.onShapeSelected(IconShape.SQUARE)
                viewModel.state.value.styles shouldBe listOf(StyleChoice(IconLook.AUTOMATIC, icon), StyleChoice(IconLook.CONTRAST, icon))
                viewModel.state.value.style.look shouldBe IconLook.CONTRAST
            }

            should("keep the look in the saved state of the page only") {
                val handle = handleOf(appInfo)
                buildViewModel(handle = handle).onLookSelected(IconLook.BRIGHTNESS)
                buildViewModel(handle = handle)
                    .state.value.style.look shouldBe IconLook.BRIGHTNESS
                buildViewModel(appInfo)
                    .state.value.style.look shouldBe IconLook.AUTOMATIC
            }

            should("load the icon once for several changes") {
                val viewModel = buildViewModel(appInfo)
                viewModel.onShapeSelected(IconShape.SQUARE)
                viewModel.onColorChanged(true)
                viewModel.onForegroundColorChanged(0xFF00FF00.toInt())
                renderer.loaded shouldBe listOf(appInfo)
                appIcon.previews.size shouldBe 4
            }

            should("draw no new preview when only the size changes") {
                val viewModel = buildViewModel(appInfo)
                listOf(300, 301, 302).forEach(viewModel::onSizeChanged)
                appIcon.previews shouldBe listOf(previewStyle)
                viewModel.state.value.style.size shouldBe 302
            }

            should("draw only the first and the last of the changes made during a drawing") {
                val gate = CompletableDeferred<Unit>()
                appIcon.gate = gate
                val viewModel = buildViewModel(appInfo)
                val colors = listOf(0xFFFF0000.toInt(), 0xFF00FF00.toInt(), 0xFF0000FF.toInt())
                colors.forEach(viewModel::onForegroundColorChanged)
                gate.complete(Unit)
                appIcon.previews shouldBe listOf(previewStyle, previewStyle.copy(foregroundColor = 0xFF0000FF.toInt()))
                viewModel.state.value.preview shouldBe preview
                viewModel.state.value.recentForegroundColors shouldBe colors.reversed() + defaultForegroundColors
            }

            should("hold the label of the app as the app name") {
                renderer.label = "Example"
                val viewModel = buildViewModel(appInfo)
                viewModel.state.value.appName shouldBe "Example"
            }

            should("load the label once and keep it across a new preview") {
                renderer.label = "Example"
                val viewModel = buildViewModel(appInfo)
                renderer.label = "Renamed"
                viewModel.onShapeSelected(IconShape.SQUARE)
                renderer.labeled shouldBe listOf(appInfo)
                viewModel.state.value.appName shouldBe "Example"
            }

            should("set recentForegroundColors from settings") {
                val viewModel = buildViewModel(appInfo)
                viewModel.state.value.recentForegroundColors shouldBe defaultForegroundColors
            }

            should("set recentBackgroundColors from settings") {
                val viewModel = buildViewModel(appInfo)
                viewModel.state.value.recentBackgroundColors shouldBe defaultBackgroundColors
            }

            should("onShapeSelected previews the icon in the shape") {
                val viewModel = buildViewModel(appInfo)
                viewModel.onShapeSelected(IconShape.SQUARE)
                viewModel.state.value.style shouldBe defaultStyle.copy(shape = IconShape.SQUARE)
                appIcon.previews.last() shouldBe previewStyle.copy(shape = IconShape.SQUARE)
            }

            should("onColorChanged previews the icon tinted") {
                val viewModel = buildViewModel(appInfo)
                viewModel.onColorChanged(true)
                viewModel.state.value.style shouldBe defaultStyle.copy(colorEnabled = true)
                appIcon.previews.last() shouldBe previewStyle.copy(colorEnabled = true)
            }

            should("onSizeChanged keeps the state for the current size") {
                val viewModel = buildViewModel(appInfo)
                val state = viewModel.state.value
                viewModel.onSizeChanged(512)
                viewModel.state.value shouldBeSameInstanceAs state
            }

            should("onSizeChanged clamps value below MIN_ICON_SIZE to MIN_ICON_SIZE") {
                val viewModel = buildViewModel(appInfo)
                viewModel.onSizeChanged(MIN_ICON_SIZE - 1)
                viewModel.state.value.style.size shouldBe MIN_ICON_SIZE
            }

            should("onSizeChanged clamps value above MAX_ICON_SIZE to MAX_ICON_SIZE") {
                val viewModel = buildViewModel(appInfo)
                viewModel.onSizeChanged(MAX_ICON_SIZE + 1)
                viewModel.state.value.style.size shouldBe MAX_ICON_SIZE
            }

            should("onSizeChanged accepts MIN_ICON_SIZE and MAX_ICON_SIZE as boundary values") {
                val viewModel = buildViewModel(appInfo)
                viewModel.onSizeChanged(MIN_ICON_SIZE)
                viewModel.state.value.style.size shouldBe MIN_ICON_SIZE
                viewModel.onSizeChanged(MAX_ICON_SIZE)
                viewModel.state.value.style.size shouldBe MAX_ICON_SIZE
            }

            should("onForegroundColorChanged prepends color to recent list") {
                val viewModel = buildViewModel(appInfo)
                val newColor = 0xFFFF0000.toInt()
                viewModel.onForegroundColorChanged(newColor)
                viewModel.state.value.recentForegroundColors shouldBe listOf(newColor, -1)
                appIcon.previews.last() shouldBe previewStyle.copy(foregroundColor = newColor)
            }

            should("onForegroundColorChanged deduplicates recent colors") {
                val existingColor = defaultForegroundColors.first()
                val viewModel = buildViewModel(appInfo)
                viewModel.onForegroundColorChanged(existingColor)
                val colors = viewModel.state.value.recentForegroundColors
                withClue("duplicate color should not appear twice") {
                    colors.count { it == existingColor } shouldBe 1
                }
            }

            should("onBackgroundColorChanged prepends color to recent list") {
                val viewModel = buildViewModel(appInfo)
                val newColor = 0xFF00FF00.toInt()
                viewModel.onBackgroundColorChanged(newColor)
                viewModel.state.value.recentBackgroundColors shouldBe listOf(newColor, 0xFF0381FE.toInt())
                appIcon.previews.last() shouldBe previewStyle.copy(backgroundColor = newColor)
            }

            should("onShapeSelected writes the shape to userSettings") {
                val viewModel = buildViewModel(appInfo)
                viewModel.onShapeSelected(IconShape.SQUARE)
                userSettings.iconShape shouldBe IconShape.SQUARE
            }

            should("onColorChanged writes colorEnabled to userSettings") {
                val viewModel = buildViewModel(appInfo)
                viewModel.onColorChanged(true)
                userSettings.colorEnabled shouldBe true
            }

            should("onSizeChanged writes iconSize to userSettings") {
                val viewModel = buildViewModel(appInfo)
                viewModel.onSizeChanged(256)
                userSettings.iconSize shouldBe 256
            }

            should("onCleared does nothing when sourceDir is null") {
                val infoWithNullSourceDir = ApplicationInfo().also { it.packageName = "com.example.test" }
                buildViewModel(appInfo = infoWithNullSourceDir).clearForTest()
            }

            should("onCleared keeps an installed APK outside the cache") {
                val installedApk = File.createTempFile("installed", ".apk")
                try {
                    buildViewModel(appInfoAt(installedApk)).clearForTest()
                    installedApk.exists() shouldBe true
                } finally {
                    installedApk.delete()
                }
            }

            should("onCleared deletes the cached APK") {
                val cachedApk = apkImporter.createCacheFile()
                buildViewModel(appInfoAt(cachedApk)).clearForTest()
                cachedApk.exists() shouldBe false
            }

            should("exit with GenerateFailed when loading throws IOException") {
                renderer.failure = IOException("io error")
                val viewModel = buildViewModel(appInfo)
                viewModel.exit.value shouldBe IconExit.GenerateFailed
            }

            should("exit with GenerateFailed when loading throws OutOfMemoryError") {
                renderer.failure = OutOfMemoryError("oom")
                val viewModel = buildViewModel(appInfo)
                viewModel.exit.value shouldBe IconExit.GenerateFailed
            }

            should("exit with GenerateFailed when loading throws RuntimeException") {
                renderer.failure = RuntimeException("crash")
                val viewModel = buildViewModel(appInfo)
                viewModel.exit.value shouldBe IconExit.GenerateFailed
            }

            listOf(OutOfMemoryError("oom"), RuntimeException("crash")).forEach { failure ->
                should("exit with GenerateFailed when a preview throws ${failure::class.simpleName}") {
                    val viewModel = buildViewModel(appInfo)
                    appIcon.failure = failure
                    viewModel.exit.test {
                        awaitItem() shouldBe IconExit.None
                        viewModel.onShapeSelected(IconShape.SQUARE)
                        awaitItem() shouldBe IconExit.GenerateFailed
                    }
                }
            }

            should("exit with AppNotFound when temp APK file was deleted before the icon loads (process death)") {
                val viewModel = buildViewModel(appInfoAt(File(apkImporter.cacheDir, "deleted.apk")))
                viewModel.exit.value shouldBe IconExit.AppNotFound
            }

            should("preview an app whose missing APK lies outside the cache") {
                val viewModel = buildViewModel(appInfoAt(File(apkImporter.cacheDir.parentFile, "missing_${System.nanoTime()}.apk")))
                viewModel.state.value.preview shouldBe preview
                viewModel.exit.value shouldBe IconExit.None
            }

            should("exit with GenerateFailed when loading throws a foreign CancellationException") {
                renderer.failure = CancellationException("cancelled")
                val viewModel = buildViewModel(appInfo)
                viewModel.exit.value shouldBe IconExit.GenerateFailed
            }

            listOf(CancellationException("cancelled"), RuntimeException("crash")).forEach { failure ->
                should("not exit when the view model is cleared while the icon loads and throws ${failure::class.simpleName}") {
                    val main = StandardTestDispatcher()
                    Dispatchers.setMain(main)
                    try {
                        lateinit var viewModel: IconViewModel
                        renderer.onLoad = {
                            viewModel.clearForTest()
                            throw failure
                        }
                        viewModel = buildViewModel(appInfo)
                        main.scheduler.advanceUntilIdle()
                        viewModel.exit.value shouldBe IconExit.None
                    } finally {
                        Dispatchers.setMain(UnconfinedTestDispatcher())
                    }
                }
            }

            should("a failure after the handled exit exits again") {
                appIcon.failure = RuntimeException("crash")
                val viewModel = buildViewModel(appInfo)
                viewModel.onExitHandled(IconExit.GenerateFailed)
                viewModel.onShapeSelected(IconShape.SQUARE)
                viewModel.exit.value shouldBe IconExit.GenerateFailed
            }

            should("a successful load leaves the exit at None") {
                val viewModel = buildViewModel(appInfo)
                viewModel.exit.value shouldBe IconExit.None
            }

            should("onForegroundColorChanged caps recent colors to the six newest") {
                val viewModel = buildViewModel(appInfo)
                repeat(7) { i -> viewModel.onForegroundColorChanged(0xFF000000.toInt() + i + 1) }
                viewModel.state.value.recentForegroundColors shouldBe
                    listOf(-16777209, -16777210, -16777211, -16777212, -16777213, -16777214)
            }

            should("onBackgroundColorChanged caps recent colors to the six newest") {
                val viewModel = buildViewModel(appInfo)
                repeat(7) { i -> viewModel.onBackgroundColorChanged(0xFF000000.toInt() + i + 1) }
                viewModel.state.value.recentBackgroundColors shouldBe
                    listOf(-16777209, -16777210, -16777211, -16777212, -16777213, -16777214)
            }

            context("export") {
                val fileName = "com.example.test_mask"

                should("onSave asks the exporter for the stored location and holds OpenPicker with the file name") {
                    val viewModel = buildViewModel(appInfo)
                    viewModel.onSave()
                    exporter.calls shouldBe listOf(Call.SaveToDirectory(SaveLocation.CUSTOM, icon, fileName))
                    viewModel.export.value shouldBe BitmapExport.OpenPicker(fileName)
                }

                should("onSave draws the icon once at the chosen size and saves that bitmap") {
                    val viewModel = buildViewModel(appInfo)
                    viewModel.onSizeChanged(302)
                    viewModel.onSave()
                    appIcon.renders shouldBe listOf(defaultStyle.copy(size = 302))
                    exporter.calls shouldBe listOf(Call.SaveToDirectory(SaveLocation.CUSTOM, icon, fileName))
                }

                should("a second tap while the icon is drawn does nothing") {
                    val viewModel = buildViewModel(appInfo)
                    val gate = CompletableDeferred<Unit>()
                    appIcon.gate = gate
                    viewModel.onSave()
                    viewModel.onSave()
                    viewModel.onShare()
                    exporter.calls shouldBe emptyList()
                    gate.complete(Unit)
                    appIcon.renders shouldBe listOf(defaultStyle)
                    exporter.calls shouldBe listOf(Call.SaveToDirectory(SaveLocation.CUSTOM, icon, fileName))
                }

                should("exit with GenerateFailed and export nothing when the drawing for an export fails") {
                    val viewModel = buildViewModel(appInfo)
                    appIcon.failure = OutOfMemoryError("oom")
                    viewModel.onShare()
                    viewModel.exit.value shouldBe IconExit.GenerateFailed
                    exporter.calls shouldBe emptyList()
                    viewModel.export.value shouldBe BitmapExport.Idle
                }

                should("an export is Running until its work returns, and a second tap meanwhile does nothing") {
                    val gate = CompletableDeferred<Unit>()
                    exporter.gate = gate
                    val viewModel = buildViewModel(appInfo)
                    viewModel.export.test {
                        awaitItem() shouldBe BitmapExport.Idle
                        viewModel.onSave()
                        awaitItem() shouldBe BitmapExport.Running
                        viewModel.onSave()
                        viewModel.onCopy()
                        viewModel.onShare()
                        exporter.calls.size shouldBe 1
                        appIcon.renders.size shouldBe 1
                        gate.complete(Unit)
                        awaitItem() shouldBe BitmapExport.OpenPicker(fileName)
                    }
                }

                should("onExportHandled returns to Idle and admits the next export") {
                    val viewModel = buildViewModel(appInfo)
                    viewModel.onSave()
                    viewModel.onExportHandled(BitmapExport.OpenPicker(fileName))
                    viewModel.export.value shouldBe BitmapExport.Idle
                    viewModel.onShare()
                    exporter.calls.size shouldBe 2
                }

                should("onCopy holds the written clip") {
                    val clip = mockk<ClipData>()
                    exporter.clip = clip
                    val viewModel = buildViewModel(appInfo)
                    viewModel.onCopy()
                    exporter.calls shouldBe listOf(Call.CreateClip(icon))
                    viewModel.export.value shouldBe BitmapExport.Copy(clip)
                }

                should("onCopy holds CopyFailed when no clip could be written") {
                    val viewModel = buildViewModel(appInfo)
                    viewModel.onCopy()
                    viewModel.export.value shouldBe BitmapExport.CopyFailed
                }

                should("onShare holds the written share file") {
                    val file = BitmapShareFile.Written(mockk<Uri>())
                    exporter.shareFile = file
                    val viewModel = buildViewModel(appInfo)
                    viewModel.onShare()
                    exporter.calls shouldBe listOf(Call.CreateShareFile(icon))
                    viewModel.export.value shouldBe BitmapExport.Share(file)
                }

                should("onShare holds ShareFailed when the share file could not be written") {
                    exporter.shareFile = BitmapShareFile.Failed
                    val viewModel = buildViewModel(appInfo)
                    viewModel.onShare()
                    viewModel.export.value shouldBe BitmapExport.ShareFailed
                }

                should("onDocumentPicked writes the icon into the created document") {
                    val uri = mockk<Uri>()
                    val viewModel = buildViewModel(appInfo)
                    viewModel.onDocumentPicked(DocumentPick.Created(uri))
                    exporter.calls shouldBe listOf(Call.SaveToCreatedDocument(uri, icon))
                    viewModel.export.value shouldBe BitmapExport.SaveFinished(BitmapSaveResult.Saved(SaveLocation.CUSTOM))
                }

                should("onDocumentPicked hands the missing icon of a failed load to the write, which reports WriteFailed") {
                    renderer.failure = IOException("generation failed")
                    exporter.documentResult = BitmapSaveResult.WriteFailed
                    val uri = mockk<Uri>()
                    val viewModel = buildViewModel(appInfo)
                    viewModel.onDocumentPicked(DocumentPick.Created(uri))
                    exporter.calls shouldBe listOf(Call.SaveToCreatedDocument(uri, null))
                    viewModel.export.value shouldBe BitmapExport.SaveFinished(BitmapSaveResult.WriteFailed)
                }

                should("onDocumentPicked deletes the document when the drawing fails") {
                    val uri = mockk<Uri>()
                    val viewModel = buildViewModel(appInfo)
                    appIcon.failure = OutOfMemoryError("oom")
                    viewModel.onDocumentPicked(DocumentPick.Created(uri))
                    exporter.deletedDocuments shouldBe listOf(uri)
                    viewModel.export.value shouldBe BitmapExport.SaveFinished(BitmapSaveResult.WriteFailed)
                }

                should("onDocumentPicked deletes the document when there is no app") {
                    val uri = mockk<Uri>()
                    buildViewModel(appInfo = null).onDocumentPicked(DocumentPick.Created(uri))
                    exporter.deletedDocuments shouldBe listOf(uri)
                }

                should("onDocumentPicked before the icon is loaded writes the icon in the stored style (process death)") {
                    val handle = handleOf(appInfo)
                    buildViewModel(handle = handle).run {
                        onSizeChanged(1024)
                        onColorChanged(true)
                        onSave()
                        clearForTest()
                    }
                    appIcon.renders.clear()
                    exporter = FakeBitmapExporter()
                    val gate = CompletableDeferred<Unit>()
                    renderer.gate = gate
                    val uri = mockk<Uri>()
                    val viewModel = buildViewModel(handle = handle)
                    viewModel.onDocumentPicked(DocumentPick.Created(uri))
                    exporter.calls shouldBe emptyList()
                    gate.complete(Unit)
                    appIcon.renders shouldBe listOf(defaultStyle.copy(size = 1024, colorEnabled = true))
                    exporter.calls shouldBe listOf(Call.SaveToCreatedDocument(uri, icon))
                }

                should("onDocumentPicked before a load that fails deletes the document") {
                    val gate = CompletableDeferred<Unit>()
                    renderer.gate = gate
                    renderer.failure = IOException("load failed")
                    val uri = mockk<Uri>()
                    val viewModel = buildViewModel(appInfo)
                    viewModel.onDocumentPicked(DocumentPick.Created(uri))
                    gate.complete(Unit)
                    exporter.deletedDocuments shouldBe listOf(uri)
                    viewModel.exit.value shouldBe IconExit.GenerateFailed
                }

                should("onDocumentPicked during the drawing for an export still writes the document") {
                    val gate = CompletableDeferred<Unit>()
                    val uri = mockk<Uri>()
                    val viewModel = buildViewModel(appInfo)
                    appIcon.gate = gate
                    viewModel.onDocumentPicked(DocumentPick.Created(uri))
                    viewModel.onSave()
                    gate.complete(Unit)
                    exporter.calls.first() shouldBe Call.SaveToCreatedDocument(uri, icon)
                    exporter.deletedDocuments shouldBe emptyList()
                }

                should("leaving while the icon is drawn for a picked document deletes that document") {
                    val uri = mockk<Uri>()
                    val viewModel = buildViewModel(appInfo)
                    appIcon.gate = CompletableDeferred()
                    viewModel.onDocumentPicked(DocumentPick.Created(uri))
                    viewModel.clearForTest()
                    exporter.calls shouldBe listOf(Call.DeleteCreatedDocument(uri))
                    exporter.deletedDocuments shouldBe listOf(uri)
                }

                should("onDocumentPicked holds WriteFailed for a result without a URI") {
                    val viewModel = buildViewModel(appInfo)
                    viewModel.onDocumentPicked(DocumentPick.MissingUri)
                    exporter.calls shouldBe emptyList()
                    viewModel.export.value shouldBe BitmapExport.SaveFinished(BitmapSaveResult.WriteFailed)
                }

                should("onDocumentPicked stays silent for a canceled picker") {
                    val viewModel = buildViewModel(appInfo)
                    viewModel.onDocumentPicked(DocumentPick.Canceled)
                    appIcon.renders shouldBe emptyList()
                    exporter.calls shouldBe emptyList()
                    viewModel.export.value shouldBe BitmapExport.Idle
                }

                should("a changed size keeps the running export") {
                    exporter.gate = CompletableDeferred()
                    val viewModel = buildViewModel(appInfo)
                    viewModel.onShare()
                    viewModel.onSizeChanged(300)
                    viewModel.export.value shouldBe BitmapExport.Running
                }
            }
        }
    },
)
