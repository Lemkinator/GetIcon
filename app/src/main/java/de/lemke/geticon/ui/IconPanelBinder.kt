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

import android.animation.ValueAnimator
import android.graphics.Bitmap
import android.graphics.drawable.Drawable
import android.graphics.drawable.ShapeDrawable
import android.graphics.drawable.shapes.PathShape
import android.view.View
import androidx.appcompat.content.res.AppCompatResources
import androidx.core.graphics.drawable.toDrawable
import androidx.core.view.isVisible
import de.lemke.commonutils.ui.utils.onSingleLaunchClick
import de.lemke.geticon.R
import de.lemke.geticon.data.OUTLINE_SIDE
import de.lemke.geticon.data.UserSettings.Companion.MAX_ICON_SIZE
import de.lemke.geticon.data.UserSettings.Companion.MIN_ICON_SIZE
import de.lemke.geticon.data.outline
import de.lemke.geticon.databinding.ViewIconPanelBinding
import de.lemke.geticon.domain.model.IconLook
import de.lemke.geticon.domain.model.IconShape
import de.lemke.geticon.domain.model.IconStyle
import de.lemke.geticon.ui.widget.PictureChoice
import java.util.Locale

/** What the icon panel shows. */
data class IconPanelState(
    val shapes: List<IconShape>,
    val style: IconStyle,
    val looks: List<IconLook>,
    val stylePreviews: List<Bitmap>,
    val isEnabled: Boolean,
)

/** Receives what the user changes in the icon panel. */
interface IconPanelListener {
    fun onShapeSelected(shape: IconShape)

    fun onColorChanged(enabled: Boolean)

    fun onLookSelected(look: IconLook)

    fun onSizeChanged(size: Int)

    /** The user confirmed the size field with the keyboard. */
    fun onSizeSubmitted()

    fun onBackgroundColorClicked()

    fun onForegroundColorClicked()

    /** A row came or went, which can change the height of the panel. */
    fun onRowsChanged()
}

/** Shows an [IconPanelState] in the controls of the icon panel and reports their changes to [listener]. */
internal class IconPanelBinder(
    private val panel: ViewIconPanelBinding,
    private val listener: IconPanelListener,
) {
    private val context = panel.root.context
    private var shapes: List<IconShape> = emptyList()
    private var looks: List<IconLook> = emptyList()
    private var stylePreviews: List<Bitmap> = emptyList()
    private var isRendering = false

    private val IconShape.nameId: Int
        get() =
            when (this) {
                IconShape.PHONE -> R.string.shape_phone
                IconShape.CIRCLE -> R.string.shape_circle
                IconShape.ROUNDED -> R.string.shape_rounded
                IconShape.SQUARE -> R.string.shape_square
                IconShape.SQUIRCLE -> R.string.shape_squircle
            }

    init {
        panel.shapeRow.onSelected = { listener.onShapeSelected(shapes[it]) }
        panel.styleRow.onSelected = { listener.onLookSelected(looks[it]) }
        panel.colorSwitch.setOnCheckedChangeListener { _, isChecked -> if (!isRendering) listener.onColorChanged(isChecked) }
        panel.sizeEdittext.setOnEditorActionListener { _, _, _ ->
            submitSize()
            listener.onSizeSubmitted()
            true
        }
        panel.sizeSeekbar.onSizeChanged = listener::onSizeChanged
        panel.colorButtonBackground.onSingleLaunchClick { listener.onBackgroundColorClicked() }
        panel.colorButtonForeground.onSingleLaunchClick { listener.onForegroundColorClicked() }
    }

    fun render(state: IconPanelState) {
        val style = state.style
        val showsColors = style.colorEnabled && state.isEnabled
        renderShapes(state)
        isRendering = true
        panel.colorSwitch.isChecked = showsColors
        listOf(panel.shapeRow, panel.colorSwitch, panel.sizeEdittext, panel.sizeSeekbar).forEach { it.isEnabled = state.isEnabled }
        if (panel.sizeSeekbar.size != style.size) panel.sizeSeekbar.size = style.size
        if (enteredSize() != style.size) panel.sizeEdittext.setText(style.size.formatted())
        isRendering = false
        renderLooks(state)
        showRow(panel.colorButtons, showsColors)
        showRow(panel.styleRow, showsColors && state.looks.size > 1)
        panel.colorButtonBackground.setCompoundDrawablesRelative(context.colorCircle(style.backgroundColor), null, null, null)
        panel.colorButtonForeground.setCompoundDrawablesRelative(context.colorCircle(style.foregroundColor), null, null, null)
    }

    private fun renderShapes(state: IconPanelState) {
        if (shapes != state.shapes) {
            shapes = state.shapes
            panel.shapeRow.setChoices(shapes.map { PictureChoice(shapePicture(it), context.getString(it.nameId)) })
        }
        panel.shapeRow.selectedIndex = shapes.indexOf(state.style.shape)
    }

    private fun renderLooks(state: IconPanelState) {
        if (looks != state.looks || stylePreviews != state.stylePreviews) {
            looks = state.looks
            stylePreviews = state.stylePreviews
            panel.styleRow.setChoices(
                looks.mapIndexed { index, look ->
                    val name = if (look == IconLook.AUTOMATIC) R.string.style_automatic_of else R.string.style_of
                    val picture = stylePreviews.getOrNull(index)?.toDrawable(context.resources)
                    PictureChoice(picture, context.getString(name, index + 1, looks.size))
                },
            )
        }
        panel.styleRow.selectedIndex = looks.indexOf(state.style.look).coerceAtLeast(0)
    }

    private fun shapePicture(shape: IconShape): Drawable =
        ShapeDrawable(PathShape(shape.outline(), OUTLINE_SIDE.toFloat(), OUTLINE_SIDE.toFloat())).apply {
            intrinsicWidth = OUTLINE_SIDE
            intrinsicHeight = OUTLINE_SIDE
            setTintList(AppCompatResources.getColorStateList(context, R.color.icon_shape_picture))
        }

    private fun showRow(
        row: View,
        isShown: Boolean,
    ) {
        if (row.isVisible == isShown) return
        row.isVisible = isShown
        if (!panel.root.isLaidOut || !ValueAnimator.areAnimatorsEnabled()) return
        listener.onRowsChanged()
        if (isShown) {
            row.alpha = 0f
            row.animate().alpha(1f).setDuration(FADE_MS)
        }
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

    private companion object {
        const val FADE_MS = 200L
    }
}
