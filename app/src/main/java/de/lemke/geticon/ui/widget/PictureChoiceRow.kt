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

package de.lemke.geticon.ui.widget

import android.content.Context
import android.graphics.drawable.Drawable
import android.util.AttributeSet
import android.view.LayoutInflater
import android.widget.ImageView
import android.widget.LinearLayout
import androidx.appcompat.widget.TooltipCompat
import androidx.core.content.withStyledAttributes
import androidx.core.view.children
import androidx.core.view.setPadding
import de.lemke.geticon.R
import de.lemke.geticon.databinding.ViewPictureChoiceBinding
import de.lemke.geticon.databinding.ViewPictureChoiceRowBinding

/** A picture with the [name] that TalkBack reads and a long press shows. */
class PictureChoice(
    val picture: Drawable?,
    val name: String,
)

/** A name and small pictures, one of them selected. The pictures stand below the name if both do not fit side by side. */
class PictureChoiceRow(
    context: Context,
    attrs: AttributeSet?,
) : LinearLayout(context, attrs) {
    private val binding = ViewPictureChoiceRowBinding.inflate(LayoutInflater.from(context), this)
    private var picturePadding = 0
    private var selectedIndex = 0

    /** Receives the index of a picture that the user taps. */
    var onSelected: (index: Int) -> Unit = {}

    init {
        context.withStyledAttributes(attrs, R.styleable.PictureChoiceRow) {
            binding.name.text = getString(R.styleable.PictureChoiceRow_android_text)
            val pictureSize = getDimensionPixelSize(R.styleable.PictureChoiceRow_pictureSize, 0)
            picturePadding = (resources.getDimensionPixelSize(R.dimen.picture_choice_size) - pictureSize) / 2
        }
    }

    override fun setEnabled(enabled: Boolean) {
        super.setEnabled(enabled)
        alpha = if (enabled) 1f else DISABLED_ALPHA
        binding.pictures.children.forEach { it.isEnabled = enabled }
    }

    override fun onMeasure(
        widthMeasureSpec: Int,
        heightMeasureSpec: Int,
    ) {
        val unlimited = MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED)
        binding.name.measure(unlimited, unlimited)
        binding.pictures.measure(unlimited, unlimited)
        val neededWidth = paddingStart + binding.name.measuredWidth + binding.pictures.measuredWidth + paddingEnd
        orientation = if (neededWidth > MeasureSpec.getSize(widthMeasureSpec)) VERTICAL else HORIZONTAL
        super.onMeasure(widthMeasureSpec, heightMeasureSpec)
    }

    /** Shows [choices] in the views that are there already, so that a view keeps its focus. */
    fun setChoices(choices: List<PictureChoice>) {
        val pictures = binding.pictures
        while (pictures.childCount > choices.size) pictures.removeViewAt(choices.size)
        while (pictures.childCount < choices.size) addPicture()
        choices.forEachIndexed { index, choice ->
            val picture = pictures.getChildAt(index) as ImageView
            picture.setImageDrawable(choice.picture)
            picture.contentDescription = choice.name
            TooltipCompat.setTooltipText(picture, choice.name)
        }
        updateSelection()
    }

    fun select(index: Int) {
        selectedIndex = index
        updateSelection()
    }

    private fun addPicture() {
        val picture = ViewPictureChoiceBinding.inflate(LayoutInflater.from(context), binding.pictures, false).root
        picture.setPadding(picturePadding)
        picture.isEnabled = isEnabled
        picture.setOnClickListener { onSelected(binding.pictures.indexOfChild(it)) }
        binding.pictures.addView(picture)
    }

    private fun updateSelection() {
        binding.pictures.children.forEachIndexed { index, picture -> picture.isSelected = index == selectedIndex }
    }

    private companion object {
        const val DISABLED_ALPHA = 0.4f
    }
}
