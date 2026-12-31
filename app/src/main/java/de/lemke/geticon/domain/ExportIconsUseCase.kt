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
import de.lemke.geticon.domain.model.IconSource
import de.lemke.geticon.domain.model.IconStyle
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/** The icons of [packageNames], all in [style]. A package without an entry in [looks] gets the automatic look. */
data class IconsExportRequest(
    val packageNames: Set<String>,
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
 * Exports the original icons of several apps into one document, one export at a time in the whole process.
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
     * Writes the icons to [target], a document the picker created, and reports the number of icons it is done with to [onProgress].
     *
     * Skips an icon that fails. A cancellation deletes the document.
     */
    suspend operator fun invoke(
        request: IconsExportRequest,
        target: Uri,
        onProgress: (done: Int) -> Unit,
    ): IconsExportResult =
        mutex.withLock {
            userSettings.unfinishedExport = target.toString()
            val result =
                try {
                    runCatchingContained { archives.write(target) { it.addIcons(request, onProgress) } }
                        .getOrDefault(IconsExportResult.Failed)
                } catch (e: CancellationException) {
                    delete(target)
                    throw e
                }
            if (result == IconsExportResult.Failed) delete(target) else userSettings.unfinishedExport = ""
            result
        }

    /** Deletes the document of an export that ended with its process. Returns whether there was one. */
    suspend fun deleteUnfinished(): Boolean {
        if (!mutex.tryLock()) return false
        try {
            val target = userSettings.unfinishedExport
            if (target.isNotEmpty()) delete(target.toUri())
            return target.isNotEmpty()
        } finally {
            mutex.unlock()
        }
    }

    private suspend fun delete(target: Uri) =
        withContext(NonCancellable) {
            exporter.deleteCreatedDocument(target)
            userSettings.unfinishedExport = ""
        }

    private suspend fun IconArchive.addIcons(
        request: IconsExportRequest,
        onProgress: (done: Int) -> Unit,
    ): IconsExportResult {
        var saved = 0
        request.packageNames.forEachIndexed { index, packageName ->
            val style = request.style.copy(look = request.looks[packageName] ?: IconLook.AUTOMATIC)
            val icon = runCatchingContained { generate(packageName, style) }.getOrNull()
            if (icon != null && add("${icon.fileName}.png", icon.bitmap)) saved++
            onProgress(index + 1)
            currentCoroutineContext().ensureActive()
        }
        return if (saved == 0) IconsExportResult.Failed else IconsExportResult.Saved(saved, request.packageNames.size - saved)
    }

    private suspend fun generate(
        packageName: String,
        style: IconStyle,
    ): GeneratedIcon? {
        val applicationInfo = packageLookup.applicationInfo(packageName) ?: return null
        return GenerateIconUseCase(
            applicationInfo,
            renderer.load(applicationInfo),
            IconSource.ORIGINAL,
            style,
        ).takeUnless { it.isPlaceholder }
    }
}
