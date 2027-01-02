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

import android.view.View
import androidx.core.view.ViewCompat
import androidx.core.view.accessibility.AccessibilityNodeInfoCompat.AccessibilityActionCompat.ACTION_LONG_CLICK
import androidx.picker.model.AppData.GridCheckBoxAppDataBuilder
import androidx.picker.model.AppInfo
import androidx.picker.model.AppInfoData
import androidx.picker.model.viewdata.AppInfoViewData
import androidx.picker.widget.AppPickerState
import androidx.picker.widget.SeslAppPickerGridView
import androidx.recyclerview.widget.RecyclerView
import de.lemke.commonutils.ui.utils.startSelectionFromLongClick
import de.lemke.geticon.R
import dev.oneuiproject.oneui.layout.ToolbarLayout
import dev.oneuiproject.oneui.layout.ToolbarLayout.SearchOnActionMode
import dev.oneuiproject.oneui.layout.startActionMode
import dev.oneuiproject.oneui.recyclerview.ktx.doOnLongPressMultiSelection
import java.text.Collator

/** Lets the user select apps in [appPicker] and passes the selected ones to [onSaveIcons]. */
internal class AppSelectionBinder(
    private val appPicker: SeslAppPickerGridView,
    private val toolbarLayout: ToolbarLayout,
    private val viewModel: AppSelectionViewModel,
    private val onSaveIcons: (apps: List<BatchApp>) -> Unit,
) {
    private var apps: List<AppInfoData> = emptyList()
    private val itemAnimator = appPicker.itemAnimator

    private val isSelecting: Boolean get() = viewModel.selection.value != null

    private val shownEntries: List<AppInfoViewData>
        get() = appPicker.headerFooterAdapter.getDataSetFiltered().filterIsInstance<AppInfoViewData>()

    private val shownApps: List<AppInfo> get() = shownEntries.map { it.appInfo }

    init {
        appPicker.addOnChildAttachStateChangeListener(
            object : RecyclerView.OnChildAttachStateChangeListener {
                override fun onChildViewAttachedToWindow(view: View) = bindCell(view)

                override fun onChildViewDetachedFromWindow(view: View) = Unit
            },
        )
        appPicker.setOnStateChangeListener(
            object : AppPickerState.OnStateChangeListener {
                override fun onStateChanged(
                    appInfo: AppInfo,
                    isSelected: Boolean,
                ) {
                    viewModel.onSelectionChanged(appInfo, isSelected)
                    describeCells()
                }

                override fun onStateAllChanged(isAllSelected: Boolean) = Unit
            },
        )
        appPicker.doOnLongPressMultiSelection(
            onStarted = { appPicker.itemAnimator = null },
            onItemSelected = { toggleAt(it.position) },
            onEnded = { appPicker.itemAnimator = itemAnimator },
        )
    }

    fun submit(apps: List<AppInfoData>) {
        this.apps = apps
        submitEntries()
    }

    /** Takes over the apps that the list shows after a filter or a new list. */
    fun onShownAppsChanged() = viewModel.onShownAppsChanged(shownApps)

    /** Toggles the app if the user is selecting apps. Returns whether it did. */
    fun toggle(appInfo: AppInfo): Boolean {
        if (isSelecting) appPicker.setState(appInfo, !appPicker.getState(appInfo))
        return isSelecting
    }

    fun start() {
        if (isSelecting) return
        viewModel.start()
        showSelection()
    }

    /** Shows a selection that was there before the activity again. */
    fun restore() {
        toolbarLayout.post { if (isSelecting) showSelection() }
    }

    /** Ends the selection, also one that [restore] has not shown yet. */
    fun end() {
        if (toolbarLayout.isActionMode) toolbarLayout.endActionMode() else onEnd()
    }

    private fun onEnd() {
        viewModel.end()
        submitEntries()
    }

    private fun showSelection() {
        submitEntries()
        toolbarLayout.startActionMode(
            onInflateMenu = { menu, menuInflater -> menuInflater.inflate(R.menu.menu_select, menu) },
            onEnd = ::onEnd,
            onSelectMenuItem = {
                saveIcons()
                true
            },
            onSelectAll = ::selectAll,
            searchOnActionMode = SearchOnActionMode.NoDismiss,
            allSelectorStateFlow = viewModel.allSelector,
        )
    }

    /** The picker cannot give an entry a check mark later and stores the state in the entry, so a selection gets entries of its own. */
    private fun submitEntries() {
        val selection = viewModel.selection.value
        val entries =
            if (selection == null) apps else apps.map { GridCheckBoxAppDataBuilder(it).setSelected(it.appInfo in selection).build() }
        appPicker.submitList(entries)
    }

    /**
     * Passes on all selected apps in the order of the whole list, each package once: a clone of an app has the same package.
     * The selection comes back before the list after a process death, so there can be no app yet.
     */
    private fun saveIcons() {
        val selected =
            apps
                .filter { it.appInfo in viewModel.selectedApps }
                .map { BatchApp(it.appInfo.packageName, it.appInfo.activityName, it.label ?: it.appInfo.packageName) }
                .sortedWith(compareBy(Collator.getInstance()) { it.label })
                .distinctBy { it.packageName }
        if (selected.isNotEmpty()) onSaveIcons(selected)
    }

    private fun selectAll(isSelected: Boolean) {
        val shown = shownEntries
        shown.map { it.selectableItem }.filterNotNull().forEach { it.setValueSilence(isSelected) }
        viewModel.onAllChanged(shown.map { it.appInfo }, isSelected)
        describeCells()
    }

    private fun toggleAt(position: Int) {
        toggle(shownApps[position])
    }

    private fun bindCell(cell: View) {
        cell.setOnLongClickListener {
            appPicker.startSelectionFromLongClick(cell, ::start, ::toggleAt)
            true
        }
        ViewCompat.replaceAccessibilityAction(cell, ACTION_LONG_CLICK, cell.context.getString(R.string.select), null)
        describe(cell, shownApps)
    }

    private fun describeCells() {
        val shown = shownApps
        for (index in 0 until appPicker.childCount) describe(appPicker.getChildAt(index), shown)
    }

    private fun describe(
        cell: View,
        shown: List<AppInfo>,
    ) {
        // A cell that fades out has no position.
        val app = shown.getOrNull(appPicker.getChildAdapterPosition(cell))
        val state = viewModel.selection.value?.let { cell.context.getString(if (app in it) R.string.selected else R.string.not_selected) }
        ViewCompat.setStateDescription(cell, state)
    }
}
