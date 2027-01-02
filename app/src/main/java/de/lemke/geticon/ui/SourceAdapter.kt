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

import android.content.Context
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.RadioButton
import androidx.core.graphics.drawable.toDrawable
import androidx.core.view.AccessibilityDelegateCompat
import androidx.core.view.ViewCompat
import androidx.core.view.accessibility.AccessibilityNodeInfoCompat
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.ListAdapter
import androidx.recyclerview.widget.RecyclerView
import de.lemke.geticon.R
import de.lemke.geticon.databinding.ViewSourceBinding
import de.lemke.geticon.domain.model.IconSource

/** An icon of the app in the row below the large picture. [number] counts the alternatives of the row from 1. */
internal data class SourceCell(
    val choice: SourceChoice,
    val number: Int,
    val isSelected: Boolean,
)

internal fun IconUiState.sourceCells(): List<SourceCell> {
    val alternatives = sources.filter { it.source is IconSource.Alternative }
    return sources.map { SourceCell(it, number = alternatives.indexOf(it) + 1, isSelected = it.source == source) }
}

/** Shows the icons of an app with their names. A tap on one that is drawn goes to [onSelected]. */
internal class SourceAdapter(
    private val onSelected: (IconSource) -> Unit,
) : ListAdapter<SourceCell, SourceAdapter.ViewHolder>(DiffCallback) {
    override fun onCreateViewHolder(
        parent: ViewGroup,
        viewType: Int,
    ): ViewHolder = ViewHolder(ViewSourceBinding.inflate(LayoutInflater.from(parent.context), parent, false))

    override fun onBindViewHolder(
        holder: ViewHolder,
        position: Int,
    ) = holder.bind(getItem(position))

    inner class ViewHolder(
        private val binding: ViewSourceBinding,
    ) : RecyclerView.ViewHolder(binding.root) {
        init {
            ViewCompat.setAccessibilityDelegate(binding.root, RadioButtonDelegate)
        }

        fun bind(cell: SourceCell) {
            val (source, picture) = cell.choice
            binding.picture.setImageDrawable(picture?.toDrawable(binding.root.resources))
            binding.name.text = binding.root.context.nameOf(cell)
            binding.root.isSelected = cell.isSelected
            binding.root.setOnClickListener { onSelected(source) }
            binding.root.isEnabled = picture != null
        }
    }

    private object RadioButtonDelegate : AccessibilityDelegateCompat() {
        override fun onInitializeAccessibilityNodeInfo(
            host: View,
            info: AccessibilityNodeInfoCompat,
        ) {
            super.onInitializeAccessibilityNodeInfo(host, info)
            info.className = RadioButton::class.java.name
            info.isCheckable = true
            info.isChecked = host.isSelected
            info.isSelected = false
        }
    }

    private object DiffCallback : DiffUtil.ItemCallback<SourceCell>() {
        override fun areItemsTheSame(
            oldItem: SourceCell,
            newItem: SourceCell,
        ): Boolean = oldItem.choice.source == newItem.choice.source

        override fun areContentsTheSame(
            oldItem: SourceCell,
            newItem: SourceCell,
        ): Boolean = oldItem == newItem

        /** Keeps the view and its focus. */
        override fun getChangePayload(
            oldItem: SourceCell,
            newItem: SourceCell,
        ): Any = Unit
    }
}

private fun Context.nameOf(cell: SourceCell): String =
    when (cell.choice.source) {
        IconSource.Original -> getString(R.string.icon_source_original)
        IconSource.HomeScreen -> getString(R.string.icon_source_home_screen)
        IconSource.Round -> getString(R.string.icon_source_round)
        is IconSource.Current -> getString(R.string.icon_source_current)
        is IconSource.Alternative -> getString(R.string.icon_source_alternative, cell.number)
    }
