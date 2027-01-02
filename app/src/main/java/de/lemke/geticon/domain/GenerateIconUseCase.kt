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

import android.content.pm.ApplicationInfo
import android.graphics.Bitmap
import de.lemke.geticon.data.AppIcon
import de.lemke.geticon.domain.model.IconSource
import de.lemke.geticon.domain.model.IconStyle

data class GeneratedIcon(
    val bitmap: Bitmap,
    val fileName: String,
    val isPlaceholder: Boolean,
)

object GenerateIconUseCase {
    /** Renders [icon] of [applicationInfo] in [style], with the name of the file it exports to. */
    suspend operator fun invoke(
        applicationInfo: ApplicationInfo,
        icon: AppIcon,
        source: IconSource,
        style: IconStyle,
    ): GeneratedIcon = GeneratedIcon(icon.render(source, style), fileName(applicationInfo.packageName, source, style), icon.isPlaceholder)

    private fun fileName(
        packageName: String,
        source: IconSource,
        style: IconStyle,
    ): String {
        val color = if (style.colorEnabled) "_mono" else ""
        val icon = if (source == IconSource.Original) "" else "_${source.key}"
        return "${packageName}_${style.shape.fileSuffix}$color$icon"
    }
}
