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

import android.net.Uri
import androidx.core.net.toUri
import de.lemke.commonutils.coroutines.runCatchingContained
import de.lemke.commonutils.ui.utils.BitmapExporter
import de.lemke.geticon.data.IconArchive
import de.lemke.geticon.data.IconArchives
import de.lemke.geticon.data.IconRenderer
import de.lemke.geticon.data.PackageLookup
import de.lemke.geticon.data.UserSettings
import de.lemke.geticon.domain.model.IconLook
import de.lemke.geticon.domain.model.IconStyle
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.withContext

/**
 * The icons of several packages, all in [style]. [activityNames] holds for each package the activity whose icon the app list shows.
 * A package without an entry in [looks] gets the automatic look.
 */
data class IconsExportRequest(
    val activityNames: Map<String, String>,
    val style: IconStyle,
    val looks: Map<String, IconLook> = emptyMap(),
)

sealed interface IconsExportResult {
    /** The document holds [saved] icons; [failed] ones are missing. */
    data class Saved(
        val saved: Int,
        val failed: Int,
    ) : IconsExportResult

    /** No icon was saved, and the document is deleted. */
    data object Failed : IconsExportResult
}

/**
 * Exports the icons of several apps as the app list shows them into one document, one export at a time in the whole process.
 *
 * The settings name the document while it is written, so that [deleteUnfinished] finds it after the process died.
 */
@Singleton
class ExportIconsUseCase @Inject constructor(
    private val packageLookup: PackageLookup,
    private val renderer: IconRenderer,
    private val archives: IconArchives,
    private val exporter: BitmapExporter,
    private val userSettings: UserSettings,
) {
    private val mutex = Mutex()

    /**
     * Writes the icons of [request] to [target], a document the picker created, and reports the number of icons it is done with to
     * [onProgress].
     *
     * Skips an icon that fails. A cancellation deletes the document, also while this waits for [request] or for another export.
     */
    suspend operator fun invoke(
        target: Uri,
        onProgress: (done: Int) -> Unit,
        request: suspend () -> IconsExportRequest,
    ): IconsExportResult {
        val icons = deletingOnCancel(target) { request().also { mutex.lock() } }
        try {
            userSettings.unfinishedExport = target.toString()
            val result =
                deletingOnCancel(target) {
                    runCatchingContained { archives.write(target) { it.addIcons(icons, onProgress) } }
                        .getOrDefault(IconsExportResult.Failed)
                }
            if (result == IconsExportResult.Failed) delete(target)
            return result
        } finally {
            userSettings.unfinishedExport = ""
            mutex.unlock()
        }
    }

    /** Deletes the document of an export that ended with its process. Returns whether there was one. */
    suspend fun deleteUnfinished(): Boolean {
        if (!mutex.tryLock()) return false
        try {
            val target = userSettings.unfinishedExport
            if (target.isNotEmpty()) delete(target.toUri())
            userSettings.unfinishedExport = ""
            return target.isNotEmpty()
        } finally {
            mutex.unlock()
        }
    }

    private suspend fun <T> deletingOnCancel(
        target: Uri,
        block: suspend () -> T,
    ): T =
        try {
            block()
        } catch (e: CancellationException) {
            delete(target)
            throw e
        }

    private suspend fun delete(target: Uri) = withContext(NonCancellable) { exporter.deleteCreatedDocument(target) }

    private suspend fun IconArchive.addIcons(
        request: IconsExportRequest,
        onProgress: (done: Int) -> Unit,
    ): IconsExportResult {
        var saved = 0
        request.activityNames.entries.forEachIndexed { index, (packageName, activityName) ->
            val style = request.style.copy(look = request.looks[packageName] ?: IconLook.AUTOMATIC)
            val icon = runCatchingContained { generate(packageName, activityName, style) }.getOrNull()
            if (icon != null && add("${icon.fileName}.png", icon.bitmap)) saved++
            onProgress(index + 1)
            currentCoroutineContext().ensureActive()
        }
        return if (saved == 0) IconsExportResult.Failed else IconsExportResult.Saved(saved, request.activityNames.size - saved)
    }

    private suspend fun generate(
        packageName: String,
        activityName: String,
        style: IconStyle,
    ): GeneratedIcon? {
        val applicationInfo = packageLookup.applicationInfo(packageName) ?: return null
        val icon = renderer.load(applicationInfo, activityName, withOthers = false)
        return GenerateIconUseCase(applicationInfo, icon, icon.sources.first(), style).takeUnless { it.isPlaceholder }
    }
}
