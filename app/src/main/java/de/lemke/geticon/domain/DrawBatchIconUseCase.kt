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

import android.graphics.Bitmap
import de.lemke.commonutils.coroutines.runCatchingContained
import de.lemke.commonutils.di.DefaultDispatcher
import de.lemke.geticon.data.IconRenderer
import de.lemke.geticon.data.PackageLookup
import de.lemke.geticon.domain.model.IconLook
import de.lemke.geticon.domain.model.IconStyle
import javax.inject.Inject
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.withContext

/** The icon that the app list shows for an app. [picture] is null if the icon cannot be drawn. */
data class BatchIcon(
    val picture: Bitmap? = null,
    val looks: List<IconLook> = listOf(IconLook.AUTOMATIC),
)

/** Loads and draws one icon at a time and keeps nothing of it: a loaded icon can hold several megabytes. */
class DrawBatchIconUseCase @Inject constructor(
    private val packageLookup: PackageLookup,
    private val renderer: IconRenderer,
    @param:DefaultDispatcher private val dispatcher: CoroutineDispatcher,
) {
    /**
     * Draws the icon that the app list shows for [activityName] of [packageName] in [style].
     * An icon without colors has only the automatic look.
     */
    suspend operator fun invoke(
        packageName: String,
        activityName: String,
        style: IconStyle,
    ): BatchIcon =
        withContext(dispatcher) {
            runCatchingContained { draw(packageName, activityName, style) }.getOrNull() ?: BatchIcon()
        }

    private suspend fun draw(
        packageName: String,
        activityName: String,
        style: IconStyle,
    ): BatchIcon? {
        val applicationInfo = packageLookup.applicationInfo(packageName) ?: return null
        val icon = renderer.load(applicationInfo, activityName, withOthers = false)
        val source = icon.sources.first()
        val looks = if (style.colorEnabled) icon.looks(source, style) else listOf(IconLook.AUTOMATIC)
        return BatchIcon(icon.render(source, style), looks)
    }
}
