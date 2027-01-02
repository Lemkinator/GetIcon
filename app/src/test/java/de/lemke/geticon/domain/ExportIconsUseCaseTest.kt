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

package de.lemke.geticon.domain

import android.app.Application
import android.content.Context
import android.content.pm.ApplicationInfo
import android.net.Uri
import androidx.core.graphics.createBitmap
import androidx.core.net.toUri
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import de.lemke.commonutils.freshTestPreferences
import de.lemke.commonutils.ui.utils.FakeBitmapExporter
import de.lemke.geticon.data.FakeAppIcon
import de.lemke.geticon.data.FakeIconArchives
import de.lemke.geticon.data.FakeIconRenderer
import de.lemke.geticon.data.FakePackageLookup
import de.lemke.geticon.data.UserSettings
import de.lemke.geticon.data.ZipIconArchives
import de.lemke.geticon.domain.model.IconLook
import de.lemke.geticon.domain.model.IconShape
import de.lemke.geticon.domain.model.IconSource
import de.lemke.geticon.domain.model.IconStyle
import io.kotest.matchers.shouldBe
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.util.zip.ZipInputStream
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(AndroidJUnit4::class)
@Config(application = Application::class, sdk = [36])
class ExportIconsUseCaseTest {
    private val target: Uri = "content://test/zip".toUri()
    private val icon = FakeAppIcon(createBitmap(1, 1))
    private val renderer = FakeIconRenderer(icon)
    private val lookup = FakePackageLookup(app("com.a"), app("com.b"))
    private val archives = FakeIconArchives()
    private val exporter = FakeBitmapExporter()
    private val settings = UserSettings(freshTestPreferences())
    private val exportIcons = ExportIconsUseCase(lookup, renderer, archives, exporter, settings)
    private val request =
        IconsExportRequest(
            mapOf("com.a" to "com.a.Main", "com.b" to "com.b.Main"),
            IconStyle(256, IconShape.PHONE, colorEnabled = false, -1, 0xFF0381FE.toInt()),
        )
    private val progress = mutableListOf<Int>()

    private fun app(name: String) = ApplicationInfo().apply { packageName = name }

    private suspend fun export(request: IconsExportRequest = this.request) = exportIcons(target, { progress += it }) { request }

    private fun shouldHaveDeletedTheDocument() {
        exporter.deletedDocuments shouldBe listOf(target)
        settings.unfinishedExport shouldBe ""
    }

    @Test
    fun `saves each icon under its package name and reports the progress`() =
        runTest {
            export() shouldBe IconsExportResult.Saved(saved = 2, failed = 0)
            archives.entries.getValue(target).keys shouldBe setOf("com.a_mask.png", "com.b_mask.png")
            icon.renders shouldBe listOf(request.style, request.style)
            progress shouldBe listOf(1, 2)
            exporter.deletedDocuments shouldBe emptyList()
            settings.unfinishedExport shouldBe ""
        }

    @Test
    fun `names the icons after their shape`() =
        runTest {
            export(request.copy(activityNames = mapOf("com.a" to "com.a.Main"), style = request.style.copy(shape = IconShape.CIRCLE)))
            archives.entries.getValue(target).keys shouldBe setOf("com.a_circle.png")
        }

    @Test
    fun `saves only the default icon of the chosen entry`() =
        runTest {
            icon.sources = listOf(IconSource.Current(3))
            export()
            renderer.loadedActivities shouldBe listOf("com.a.Main", "com.b.Main")
            renderer.loadedWithOthers shouldBe listOf(false, false)
            archives.entries.getValue(target).keys shouldBe setOf("com.a_mask_icon3.png", "com.b_mask_icon3.png")
        }

    @Test
    fun `draws only the named app in another look`() =
        runTest {
            export(request.copy(looks = mapOf("com.b" to IconLook.BRIGHTNESS)))
            icon.renders.map { it.look } shouldBe listOf(IconLook.AUTOMATIC, IconLook.BRIGHTNESS)
        }

    @Test
    fun `counts a missing app and goes on`() =
        runTest {
            lookup.applicationInfos -= "com.a"
            export() shouldBe IconsExportResult.Saved(saved = 1, failed = 1)
            archives.entries.getValue(target).keys shouldBe setOf("com.b_mask.png")
            progress shouldBe listOf(1, 2)
        }

    @Test
    fun `counts an icon that did not load`() =
        runTest {
            renderer.onLoad = { icon.isPlaceholder = renderer.loaded.last().packageName == "com.b" }
            export() shouldBe IconsExportResult.Saved(saved = 1, failed = 1)
            archives.entries.getValue(target).keys shouldBe setOf("com.a_mask.png")
        }

    @Test
    fun `counts an icon that throws`() =
        runTest {
            renderer.onLoad = { if (renderer.loaded.last().packageName == "com.a") error("broken icon") }
            export() shouldBe IconsExportResult.Saved(saved = 1, failed = 1)
        }

    @Test
    fun `fails and deletes the document if no icon can be encoded`() =
        runTest {
            archives.notEncodable += icon.bitmap
            export() shouldBe IconsExportResult.Failed
            shouldHaveDeletedTheDocument()
        }

    @Test
    fun `fails and deletes the document if the storage is full`() =
        runTest {
            archives.failure = IOException("No space left on device")
            export() shouldBe IconsExportResult.Failed
            shouldHaveDeletedTheDocument()
        }

    @Test
    fun `a cancellation stops before the next icon and deletes the document`() =
        runTest {
            archives.onAdd = { fileName ->
                settings.unfinishedExport shouldBe "content://test/zip"
                if (fileName == "com.b_mask.png") awaitCancellation()
            }
            val export = launch { export() }
            runCurrent()
            export.cancel()
            runCurrent()
            archives.entries.getValue(target).keys shouldBe setOf("com.a_mask.png")
            progress shouldBe listOf(1)
            shouldHaveDeletedTheDocument()
        }

    @Test
    fun `deletes the document of an export that a dead process left`() =
        runTest {
            settings.unfinishedExport = "content://test/zip"
            exportIcons.deleteUnfinished() shouldBe true
            shouldHaveDeletedTheDocument()
            exportIcons.deleteUnfinished() shouldBe false
        }

    @Test
    fun `an export waits for the running one and both write their zip file`() =
        runTest {
            val context = ApplicationProvider.getApplicationContext<Context>()
            val documents = List(2) { ByteArrayOutputStream() }
            val targets = List(2) { "content://test/zip$it".toUri() }
            targets.zip(documents).forEach { (uri, stream) -> shadowOf(context.contentResolver).registerOutputStream(uri, stream) }
            val zipArchives = ZipIconArchives(context, StandardTestDispatcher(testScheduler))
            val export = ExportIconsUseCase(lookup, renderer, zipArchives, exporter, settings)
            val gate = CompletableDeferred<Unit>()
            renderer.gate = gate
            val results = targets.map { uri -> async { export(uri, {}) { request } } }
            runCurrent()
            settings.unfinishedExport shouldBe "content://test/zip0"
            gate.complete(Unit)
            results.awaitAll() shouldBe List(2) { IconsExportResult.Saved(saved = 2, failed = 0) }
            documents.map { it.entryNames() } shouldBe List(2) { listOf("com.a_mask.png", "com.b_mask.png") }
            exporter.deletedDocuments shouldBe emptyList()
            settings.unfinishedExport shouldBe ""
        }

    private fun ByteArrayOutputStream.entryNames(): List<String> =
        ZipInputStream(toByteArray().inputStream()).use { zip -> generateSequence { zip.nextEntry }.map { it.name }.toList() }

    @Test
    fun `leaves the document of a running export alone`() =
        runTest {
            val gate = CompletableDeferred<Unit>()
            archives.onAdd = { gate.await() }
            val export = launch { export() }
            runCurrent()
            exportIcons.deleteUnfinished() shouldBe false
            gate.complete(Unit)
            export.join()
            exporter.deletedDocuments shouldBe emptyList()
        }
}
