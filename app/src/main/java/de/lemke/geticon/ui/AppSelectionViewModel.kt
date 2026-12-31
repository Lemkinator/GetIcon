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

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.picker.model.AppInfo
import dagger.hilt.android.lifecycle.HiltViewModel
import de.lemke.geticon.domain.ExportIconsUseCase
import dev.oneuiproject.oneui.layout.ToolbarLayout.AllSelectorState
import javax.inject.Inject
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

/** The selected apps of the app list. The selection outlives the process. */
@HiltViewModel
class AppSelectionViewModel @Inject constructor(
    private val savedStateHandle: SavedStateHandle,
    private val exportIcons: ExportIconsUseCase,
) : ViewModel() {
    /** The selected apps, or null while none can be selected. */
    val selection: StateFlow<Set<AppInfo>?>
        field = MutableStateFlow(savedStateHandle.get<ArrayList<AppInfo>>(KEY_SELECTION)?.toSet())

    val selectedApps: Set<AppInfo> get() = selection.value.orEmpty()

    private val shownApps = MutableStateFlow<List<AppInfo>>(emptyList())

    /** The number of selected apps, and whether these are all that the list shows. */
    val allSelector: StateFlow<AllSelectorState> =
        combine(selection, shownApps) { selection, shown -> allSelectorOf(selection.orEmpty(), shown) }
            .stateIn(viewModelScope, SharingStarted.Eagerly, allSelectorOf(selectedApps, emptyList()))

    /** Whether an export ended with its process, until the activity has told the user. */
    val isExportBroken: StateFlow<Boolean>
        field = MutableStateFlow(false)

    init {
        viewModelScope.launch { if (exportIcons.deleteUnfinished()) isExportBroken.value = true }
    }

    fun start() = select(emptySet())

    fun end() = select(null)

    fun onSelectionChanged(
        app: AppInfo,
        isSelected: Boolean,
    ) {
        val selected = selection.value ?: return
        select(if (isSelected) selected + app else selected - app)
    }

    /** Selects or deselects all [apps] and leaves the others as they are. */
    fun onAllChanged(
        apps: List<AppInfo>,
        isSelected: Boolean,
    ) {
        val selected = selection.value ?: return
        select(if (isSelected) selected + apps else selected - apps.toSet())
    }

    /** The list shows [apps], which a search can reduce. */
    fun onShownAppsChanged(apps: List<AppInfo>) {
        shownApps.value = apps
    }

    /** Drops the selected apps that are not among the installed [apps]. */
    fun onAppsLoaded(apps: List<AppInfo>) {
        val selected = selection.value ?: return
        select(selected intersect apps.toSet())
    }

    fun onBrokenExportHandled() {
        isExportBroken.value = false
    }

    private fun select(apps: Set<AppInfo>?) {
        selection.value = apps
        // Android cannot write a set of parcelables.
        savedStateHandle[KEY_SELECTION] = apps?.let { ArrayList(it) }
    }

    private fun allSelectorOf(
        selection: Set<AppInfo>,
        shown: List<AppInfo>,
    ) = AllSelectorState(totalSelected = selection.size, isChecked = shown.isNotEmpty() && selection.containsAll(shown))

    private companion object {
        const val KEY_SELECTION = "selection"
    }
}
