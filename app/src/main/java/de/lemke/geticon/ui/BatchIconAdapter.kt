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

import android.view.LayoutInflater
import android.view.ViewGroup
import androidx.core.graphics.drawable.toDrawable
import androidx.core.view.ViewCompat
import androidx.core.view.accessibility.AccessibilityNodeInfoCompat.AccessibilityActionCompat.ACTION_CLICK
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.ListAdapter
import androidx.recyclerview.widget.RecyclerView
import de.lemke.geticon.R
import de.lemke.geticon.databinding.ViewBatchIconBinding

/** Shows each app with its icon and a dot for each look. A tap on an icon with several looks goes to [onNextLook]. */
internal class BatchIconAdapter(
    private val onNextLook: (packageName: String) -> Unit,
) : ListAdapter<BatchCell, BatchIconAdapter.ViewHolder>(DiffCallback) {
    override fun onCreateViewHolder(
        parent: ViewGroup,
        viewType: Int,
    ): ViewHolder = ViewHolder(ViewBatchIconBinding.inflate(LayoutInflater.from(parent.context), parent, false))

    override fun onBindViewHolder(
        holder: ViewHolder,
        position: Int,
    ) = holder.bind(getItem(position))

    inner class ViewHolder(
        private val binding: ViewBatchIconBinding,
    ) : RecyclerView.ViewHolder(binding.root) {
        fun bind(cell: BatchCell) {
            val label = cell.icon?.label.orEmpty()
            val looks = cell.icon?.looks.orEmpty()
            val hasChoice = looks.size > 1
            val index = looks.indexOf(cell.look)
            val context = binding.root.context
            binding.name.text = label
            binding.picture.setImageDrawable(cell.icon?.picture?.toDrawable(context.resources))
            binding.dots.setDots(count = if (hasChoice) looks.size else 0, selected = index)
            binding.root.contentDescription =
                if (hasChoice) "$label, ${context.getString(cell.look.nameId, index + 1, looks.size)}" else label
            binding.root.setOnClickListener { onNextLook(cell.packageName) }
            binding.root.isClickable = hasChoice
            binding.root.isFocusable = hasChoice
            val actionLabel = if (hasChoice) context.getString(R.string.next_style) else null
            ViewCompat.replaceAccessibilityAction(binding.root, ACTION_CLICK, actionLabel, null)
        }
    }

    private object DiffCallback : DiffUtil.ItemCallback<BatchCell>() {
        override fun areItemsTheSame(
            oldItem: BatchCell,
            newItem: BatchCell,
        ): Boolean = oldItem.packageName == newItem.packageName

        override fun areContentsTheSame(
            oldItem: BatchCell,
            newItem: BatchCell,
        ): Boolean = oldItem == newItem
    }
}
