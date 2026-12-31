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

package de.lemke.geticon.data

import android.content.SharedPreferences
import de.lemke.commonutils.data.SettingsRepository
import de.lemke.commonutils.data.delegates
import de.lemke.commonutils.data.mapped
import de.lemke.commonutils.data.sanitized
import de.lemke.geticon.domain.model.IconShape
import de.lemke.geticon.domain.model.IconStyle

/** GetIcon-specific settings, layered on top of common-utils [SettingsRepository]. */
class UserSettings(
    preferences: SharedPreferences,
) : SettingsRepository(preferences) {
    var iconSize: Int by preferences.delegates.int(DEFAULT_ICON_SIZE).sanitized { it.coerceIn(MIN_ICON_SIZE, MAX_ICON_SIZE) }

    /** Until the user picks a shape, the check box that came before the shapes decides. */
    var iconShape: IconShape by preferences.delegates.string().mapped(
        to = { key -> IconShape.entries.find { it.key == key } ?: if (maskEnabled) IconShape.PHONE else IconShape.SQUARE },
        from = { it.key },
    )
    private val maskEnabled: Boolean by preferences.delegates.boolean(true)
    var colorEnabled: Boolean by preferences.delegates.boolean(false)
    var recentForegroundColors: List<Int> by preferences.delegates.recentColors(DEFAULT_FOREGROUND_COLOR)
    var recentBackgroundColors: List<Int> by preferences.delegates.recentColors(DEFAULT_BACKGROUND_COLOR)

    /** The address of the document that an export of several icons writes to, or empty while none runs. */
    var unfinishedExport: String by preferences.delegates.string()

    /** The last used style, with the automatic look. */
    val iconStyle: IconStyle
        get() = IconStyle(iconSize, iconShape, colorEnabled, recentForegroundColors.first(), recentBackgroundColors.first())

    companion object {
        const val DEFAULT_FOREGROUND_COLOR = -1
        const val DEFAULT_BACKGROUND_COLOR = 0xFF0381FE.toInt()
        const val DEFAULT_ICON_SIZE = 512
        const val MIN_ICON_SIZE = 16
        const val MAX_ICON_SIZE = 1024
    }
}
