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

import de.lemke.commonutils.ui.utils.bindColorSwatch
import de.lemke.commonutils.ui.utils.onSingleLaunchClick
import de.lemke.geticon.data.UserSettings.Companion.MAX_ICON_SIZE
import de.lemke.geticon.data.UserSettings.Companion.MIN_ICON_SIZE
import de.lemke.geticon.databinding.ViewIconPanelBinding
import de.lemke.geticon.domain.model.IconKind
import de.lemke.geticon.domain.model.IconStyle
import dev.oneuiproject.oneui.ktx.onProgressChanged
import java.util.Locale

/** What the icon panel shows. */
data class IconPanelState(
    val style: IconStyle,
    val kind: IconKind,
)

/** Receives what the user changes in the icon panel. */
interface IconPanelListener {
    fun onMaskChanged(enabled: Boolean)

    fun onColorChanged(enabled: Boolean)

    fun onSizeChanged(size: Int)

    /** The user confirmed the size field with the keyboard. */
    fun onSizeSubmitted()

    fun onBackgroundColorClicked()

    fun onForegroundColorClicked()
}

/** Shows an [IconPanelState] in the controls of the icon panel and reports their changes to [listener]. */
internal class IconPanelBinder(
    private val panel: ViewIconPanelBinding,
    private val listener: IconPanelListener,
) {
    private var isRendering = false

    init {
        panel.maskedCheckbox.setOnCheckedChangeListener { _, isChecked -> if (!isRendering) listener.onMaskChanged(isChecked) }
        panel.colorCheckbox.setOnCheckedChangeListener { _, isChecked -> if (!isRendering) listener.onColorChanged(isChecked) }
        panel.sizeEdittext.setOnEditorActionListener { _, _, _ ->
            submitSize()
            listener.onSizeSubmitted()
            true
        }
        panel.sizeSeekbar.min = MIN_ICON_SIZE
        panel.sizeSeekbar.max = MAX_ICON_SIZE
        panel.sizeSeekbar.onProgressChanged { listener.onSizeChanged(it) }
        panel.colorButtonBackground.onSingleLaunchClick { listener.onBackgroundColorClicked() }
        panel.colorButtonForeground.onSingleLaunchClick { listener.onForegroundColorClicked() }
    }

    fun render(state: IconPanelState) {
        val style = state.style
        isRendering = true
        panel.maskedCheckbox.isChecked = style.maskEnabled && state.kind.canMask
        panel.maskedCheckbox.isEnabled = state.kind.canMask
        panel.colorCheckbox.isChecked = style.colorEnabled && state.kind.canTint
        panel.colorCheckbox.isEnabled = state.kind.canTint
        if (panel.sizeSeekbar.progress != style.size) panel.sizeSeekbar.progress = style.size
        if (enteredSize() != style.size) panel.sizeEdittext.setText(style.size.formatted())
        isRendering = false
        val colorButtonsEnabled = state.kind.canTint && style.colorEnabled
        panel.colorButtonBackground.bindColorSwatch(style.backgroundColor, colorButtonsEnabled)
        panel.colorButtonForeground.bindColorSwatch(style.foregroundColor, colorButtonsEnabled)
    }

    private fun submitSize() {
        val field = panel.sizeEdittext
        val size = enteredSize()?.coerceIn(MIN_ICON_SIZE, MAX_ICON_SIZE) ?: return
        val formatted = size.formatted()
        if (field.text.toString() != formatted) {
            field.setText(formatted)
            field.setSelection(formatted.length)
        }
        listener.onSizeChanged(size)
    }

    private fun enteredSize(): Int? =
        panel.sizeEdittext.text
            .toString()
            .toIntOrNull()

    private fun Int.formatted(): String = "%d".format(Locale.getDefault(), this)
}
