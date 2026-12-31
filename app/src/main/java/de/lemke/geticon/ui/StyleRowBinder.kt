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
import android.view.View
import androidx.core.graphics.drawable.toDrawable
import androidx.core.view.isVisible
import de.lemke.geticon.R
import de.lemke.geticon.domain.model.IconLook
import de.lemke.geticon.ui.widget.PictureChoice
import de.lemke.geticon.ui.widget.PictureChoiceRow

private const val FADE_MS = 200L

/** Shows the looks of one icon in the row "Style" of the icon panel. A page without this binder has no such row. */
internal class StyleRowBinder(
    private val row: PictureChoiceRow,
    onLookSelected: (IconLook) -> Unit,
    private val onRowsChanged: () -> Unit,
) {
    private var styles: List<StyleChoice> = emptyList()

    init {
        row.onSelected = { onLookSelected(styles[it].look) }
    }

    fun render(
        styles: List<StyleChoice>,
        selected: IconLook,
        isColored: Boolean,
    ) {
        if (this.styles != styles) {
            this.styles = styles
            row.setChoices(
                styles.mapIndexed { index, style ->
                    val picture = style.picture?.toDrawable(row.resources)
                    PictureChoice(picture, row.context.getString(style.look.nameId, index + 1, styles.size))
                },
            )
        }
        row.select(styles.indexOfFirst { it.look == selected }.coerceAtLeast(0))
        row.showRow(isColored && styles.size > 1, onRowsChanged)
    }
}

/** The name of a look, with its number and the number of all looks as arguments. */
internal val IconLook.nameId: Int
    get() = if (this == IconLook.AUTOMATIC) R.string.style_automatic_of else R.string.style_of

/** Shows or hides this row of the icon panel; a row that comes later fades in. */
internal fun View.showRow(
    isShown: Boolean,
    onRowsChanged: () -> Unit,
) {
    if (isVisible == isShown) return
    isVisible = isShown
    if (!(parent as View).isLaidOut || !ValueAnimator.areAnimatorsEnabled()) return
    onRowsChanged()
    if (isShown) {
        alpha = 0f
        animate().alpha(1f).setDuration(FADE_MS)
    }
}
