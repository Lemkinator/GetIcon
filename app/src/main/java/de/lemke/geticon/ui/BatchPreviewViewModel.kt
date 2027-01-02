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

import android.net.Uri
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import de.lemke.commonutils.data.withRecentColor
import de.lemke.commonutils.ui.utils.DocumentPick
import de.lemke.geticon.data.IconRenderer
import de.lemke.geticon.data.PackageLookup
import de.lemke.geticon.data.UserSettings
import de.lemke.geticon.data.UserSettings.Companion.MAX_ICON_SIZE
import de.lemke.geticon.data.UserSettings.Companion.MIN_ICON_SIZE
import de.lemke.geticon.domain.BatchIcon
import de.lemke.geticon.domain.DrawBatchIconUseCase
import de.lemke.geticon.domain.ExportIconsUseCase
import de.lemke.geticon.domain.IconsExportRequest
import de.lemke.geticon.domain.IconsExportResult
import de.lemke.geticon.domain.model.IconLook
import de.lemke.geticon.domain.model.IconShape
import de.lemke.geticon.domain.model.IconStyle
import javax.inject.Inject
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.mapNotNull
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** An app to export, named as in the app list, which shows the icon of [activityName]. */
data class BatchApp(
    val packageName: String,
    val activityName: String,
    val label: String,
)

/** An app on the preview page. [icon] is null until it is drawn, and [look] is the one it has when the icons are colored. */
data class BatchCell(
    val app: BatchApp,
    val icon: BatchIcon?,
    val look: IconLook,
)

/** An icon with the style it is drawn in, whose size is the one on the screen. */
data class DrawnIcon(
    val style: IconStyle,
    val icon: BatchIcon,
) {
    val looks: List<IconLook> get() = icon.looks
}

/**
 * [apps] is null until the installed ones are known. [looks] holds only the apps with another look than the automatic one.
 * [drawn] holds the icons on the screen and some that were there before, the oldest first.
 */
data class BatchPreviewState(
    val style: IconStyle,
    val shapes: List<IconShape>,
    val recentForegroundColors: List<Int>,
    val recentBackgroundColors: List<Int>,
    val apps: List<BatchApp>? = null,
    val looks: Map<String, IconLook> = emptyMap(),
    val drawn: Map<String, DrawnIcon> = emptyMap(),
) {
    val cells: List<BatchCell>
        get() = apps.orEmpty().map { BatchCell(it, drawn[it.packageName]?.icon, lookOf(it.packageName)) }

    /** The look of the app in the chosen shape, where the picked one can be missing. */
    fun lookOf(packageName: String): IconLook = looks[packageName]?.takeIf { it in looksOf(packageName) } ?: IconLook.AUTOMATIC

    /** The looks to choose from, or none while the icon is not drawn. */
    fun looksOf(packageName: String): List<IconLook> = drawn[packageName]?.looks.orEmpty()
}

/** The export of all icons. The activity acts on a [Result] and then reports it handled. */
sealed interface IconsExport {
    sealed interface Result : IconsExport

    data object Idle : IconsExport

    data class Running(
        val done: Int,
        val total: Int,
    ) : IconsExport

    /** The user has to pick the document, named after [fileName]. */
    data class PickTarget(
        val fileName: String,
    ) : Result

    data class Saved(
        val saved: Int,
        val failed: Int,
    ) : Result

    data object Failed : Result
}

@HiltViewModel
class BatchPreviewViewModel @Inject constructor(
    private val savedStateHandle: SavedStateHandle,
    private val userSettings: UserSettings,
    private val packageLookup: PackageLookup,
    private val drawIcon: DrawBatchIconUseCase,
    private val exportIcons: ExportIconsUseCase,
    renderer: IconRenderer,
) : ViewModel() {
    val state: StateFlow<BatchPreviewState>
        field =
        MutableStateFlow(
            BatchPreviewState(
                style = userSettings.iconStyle.offeredIn(renderer.shapes),
                shapes = renderer.shapes,
                recentForegroundColors = userSettings.recentForegroundColors,
                recentBackgroundColors = userSettings.recentBackgroundColors,
                looks = restoredLooks(),
            ),
        )

    val export: StateFlow<IconsExport>
        field = MutableStateFlow<IconsExport>(IconsExport.Idle)

    private val screen = MutableStateFlow(Screen(IntRange.EMPTY, iconSize = 0))

    private var exportJob: Job? = null

    init {
        viewModelScope.launch { if (exportIcons.deleteUnfinished()) export.compareAndSet(IconsExport.Idle, IconsExport.Failed) }
        viewModelScope.launch { findApps() }
        viewModelScope.launch { while (true) drawNext() }
    }

    private suspend fun findApps() {
        val packageNames = savedStateHandle.get<ArrayList<String>>(BatchPreviewActivity.KEY_PACKAGE_NAMES).orEmpty()
        val labels = savedStateHandle.get<ArrayList<String>>(BatchPreviewActivity.KEY_LABELS).orEmpty()
        val activityNames = savedStateHandle.get<ArrayList<String>>(BatchPreviewActivity.KEY_ACTIVITY_NAMES).orEmpty()
        val apps =
            packageNames
                .zip(
                    activityNames,
                ).zip(labels) { (packageName, activityName), label -> BatchApp(packageName, activityName, label) }
        val installed = apps.filter { packageLookup.applicationInfo(it.packageName) != null }
        state.update { it.copy(apps = installed) }
    }

    /** Waits for an icon on the screen that is not drawn in its style, and draws it. */
    private suspend fun drawNext() {
        val (app, style) = combine(state, screen) { state, screen -> state.nextToDraw(screen) }.mapNotNull { it }.first()
        val packageName = app.packageName
        val drawn = DrawnIcon(style, drawIcon(packageName, app.activityName, style))
        state.update { it.copy(drawn = (it.drawn - packageName + (packageName to drawn)).trimmed(it.appsOn(screen.value))) }
    }

    private fun BatchPreviewState.nextToDraw(screen: Screen): Pair<BatchApp, IconStyle>? =
        appsOn(screen)
            .map { it to style.copy(size = screen.iconSize, look = looks[it.packageName] ?: IconLook.AUTOMATIC) }
            .find { (app, style) -> drawn[app.packageName]?.style != style }

    private fun BatchPreviewState.appsOn(screen: Screen): List<BatchApp> =
        apps.orEmpty().filterIndexed { index, _ -> index in screen.positions }

    /** Drops the oldest pictures above the limit, but none that is on the screen. */
    private fun Map<String, DrawnIcon>.trimmed(onScreen: List<BatchApp>): Map<String, DrawnIcon> =
        this - (keys - onScreen.map { it.packageName }.toSet()).take((size - MAX_DRAWN).coerceAtLeast(0)).toSet()

    /** The cells at [positions] are on the screen and show their icons [iconSize] pixels wide. */
    fun onCellsShown(
        positions: IntRange,
        iconSize: Int,
    ) {
        screen.value = Screen(positions, iconSize)
    }

    /** Gives the icon its next look, after the last one the automatic look again. */
    fun onCellClicked(packageName: String) {
        state.update {
            val looks = it.looksOf(packageName)
            val next = looks.getOrNull(looks.indexOf(it.lookOf(packageName)) + 1) ?: IconLook.AUTOMATIC
            it.copy(looks = if (next == IconLook.AUTOMATIC) it.looks - packageName else it.looks + (packageName to next))
        }
        val looks = state.value.looks
        savedStateHandle[KEY_LOOK_PACKAGES] = ArrayList(looks.keys)
        savedStateHandle[KEY_LOOKS] = ArrayList(looks.values.map { it.name })
    }

    private fun restoredLooks(): Map<String, IconLook> {
        val packageNames = savedStateHandle.get<ArrayList<String>>(KEY_LOOK_PACKAGES).orEmpty()
        val looks = savedStateHandle.get<ArrayList<String>>(KEY_LOOKS).orEmpty()
        return packageNames.zip(looks.map(IconLook::valueOf)).toMap()
    }

    fun onShapeSelected(shape: IconShape) {
        userSettings.iconShape = shape
        updateStyle { copy(shape = shape) }
    }

    fun onColorChanged(enabled: Boolean) {
        userSettings.colorEnabled = enabled
        updateStyle { copy(colorEnabled = enabled) }
    }

    fun onSizeChanged(size: Int) {
        val clamped = size.coerceIn(MIN_ICON_SIZE, MAX_ICON_SIZE)
        userSettings.iconSize = clamped
        updateStyle { copy(size = clamped) }
    }

    fun onForegroundColorChanged(color: Int) {
        val recentColors = state.value.recentForegroundColors.withRecentColor(color)
        userSettings.recentForegroundColors = recentColors
        state.update { it.copy(style = it.style.copy(foregroundColor = color), recentForegroundColors = recentColors) }
    }

    fun onBackgroundColorChanged(color: Int) {
        val recentColors = state.value.recentBackgroundColors.withRecentColor(color)
        userSettings.recentBackgroundColors = recentColors
        state.update { it.copy(style = it.style.copy(backgroundColor = color), recentBackgroundColors = recentColors) }
    }

    fun onSave() {
        val count = state.value.apps?.size ?: 0
        if (count > 0) export.compareAndSet(IconsExport.Idle, IconsExport.PickTarget("GetIcon_${count}_icons"))
    }

    fun onTargetPicked(pick: DocumentPick) {
        when (pick) {
            is DocumentPick.Created -> exportJob = viewModelScope.launch { exportTo(pick.uri) }
            DocumentPick.MissingUri -> export.value = IconsExport.Failed
            DocumentPick.Canceled -> Unit
        }
    }

    /** Stops after the current icon. */
    fun cancelExport() {
        exportJob?.cancel()
        export.value = IconsExport.Idle
    }

    fun onExportHandled(result: IconsExport.Result) {
        export.compareAndSet(result, IconsExport.Idle)
    }

    private suspend fun exportTo(target: Uri) {
        val onProgress = { done: Int -> export.update { if (it is IconsExport.Running) it.copy(done = done) else it } }
        val result =
            exportIcons(target, onProgress) {
                val apps = state.mapNotNull { it.apps }.first()
                export.value = IconsExport.Running(done = 0, total = apps.size)
                state.value.run { IconsExportRequest(apps.associate { it.packageName to it.activityName }, style, looks) }
            }
        export.value =
            when (result) {
                is IconsExportResult.Saved -> IconsExport.Saved(result.saved, result.failed)
                IconsExportResult.Failed -> IconsExport.Failed
            }
    }

    private fun updateStyle(transform: IconStyle.() -> IconStyle) {
        state.update { it.copy(style = it.style.transform()) }
    }

    /** The cells at [positions] are on the screen. */
    private data class Screen(
        val positions: IntRange,
        val iconSize: Int,
    )

    private companion object {
        const val KEY_LOOK_PACKAGES = "lookPackages"
        const val KEY_LOOKS = "looks"
        const val MAX_DRAWN = 64
    }
}
