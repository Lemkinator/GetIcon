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

import android.content.pm.ApplicationInfo
import android.graphics.Bitmap
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import de.lemke.commonutils.coroutines.runCatchingContained
import de.lemke.commonutils.data.withRecentColor
import de.lemke.commonutils.ui.utils.BitmapExport
import de.lemke.commonutils.ui.utils.BitmapExportStateHolder
import de.lemke.commonutils.ui.utils.BitmapExporter
import de.lemke.commonutils.ui.utils.DocumentPick
import de.lemke.geticon.data.ApkImporter
import de.lemke.geticon.data.AppIcon
import de.lemke.geticon.data.IconRenderer
import de.lemke.geticon.data.UserSettings
import de.lemke.geticon.data.UserSettings.Companion.DEFAULT_BACKGROUND_COLOR
import de.lemke.geticon.data.UserSettings.Companion.DEFAULT_FOREGROUND_COLOR
import de.lemke.geticon.data.UserSettings.Companion.DEFAULT_ICON_SIZE
import de.lemke.geticon.data.UserSettings.Companion.MAX_ICON_SIZE
import de.lemke.geticon.data.UserSettings.Companion.MIN_ICON_SIZE
import de.lemke.geticon.domain.GenerateIconUseCase
import de.lemke.geticon.domain.GeneratedIcon
import de.lemke.geticon.domain.model.IconLook
import de.lemke.geticon.domain.model.IconShape
import de.lemke.geticon.domain.model.IconSource
import de.lemke.geticon.domain.model.IconStyle
import java.io.File
import javax.inject.Inject
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** A look to choose in the row "Style" with its small colored [picture], or null until that is drawn. */
data class StyleChoice(
    val look: IconLook,
    val picture: Bitmap? = null,
)

/** An icon of the app to choose with its small [picture], or null until that is drawn. */
data class SourceChoice(
    val source: IconSource,
    val picture: Bitmap? = null,
)

data class IconUiState(
    val preview: Bitmap? = null,
    val appName: String = "",
    val style: IconStyle =
        IconStyle(
            size = DEFAULT_ICON_SIZE,
            shape = IconShape.PHONE,
            colorEnabled = false,
            foregroundColor = DEFAULT_FOREGROUND_COLOR,
            backgroundColor = DEFAULT_BACKGROUND_COLOR,
        ),
    val shapes: List<IconShape> = listOf(IconShape.PHONE),
    val source: IconSource = IconSource.Original,
    val sources: List<SourceChoice> = listOf(SourceChoice(IconSource.Original)),
    val expectsSources: Boolean = false,
    val styles: List<StyleChoice> = listOf(StyleChoice(IconLook.AUTOMATIC)),
    val isPlaceholder: Boolean = false,
    val sharpUpTo: Int? = null,
    val recentForegroundColors: List<Int> = listOf(DEFAULT_FOREGROUND_COLOR),
    val recentBackgroundColors: List<Int> = listOf(DEFAULT_BACKGROUND_COLOR),
) {
    /** The size above which the icon gets blurry, or null while the chosen size is sharp. */
    val blurryAbove: Int? get() = sharpUpTo?.takeIf { style.size > it }

    /** The row arrives together with the first picture, so that nothing moves when it gets the other [sources] that it expects. */
    val showsSources: Boolean get() = preview != null && (expectsSources || sources.size > 1)
}

/** Whether the screen must close. The activity shows a [Reason], finishes and then reports it handled. */
sealed interface IconExit {
    sealed interface Reason : IconExit

    data object None : IconExit

    data object AppNotFound : Reason

    data object GenerateFailed : Reason
}

@HiltViewModel
class IconViewModel @Inject constructor(
    private val savedStateHandle: SavedStateHandle,
    private val userSettings: UserSettings,
    private val renderer: IconRenderer,
    private val exporter: BitmapExporter,
    private val apkImporter: ApkImporter,
) : ViewModel() {
    private val applicationInfo: ApplicationInfo? = savedStateHandle.get<ApplicationInfo>(IconActivity.KEY_APPLICATION_INFO)

    val state: StateFlow<IconUiState>
        field = MutableStateFlow(IconUiState())

    private val exportHolder = BitmapExportStateHolder(viewModelScope, exporter)

    val export: StateFlow<BitmapExport> = exportHolder.state

    val exit: StateFlow<IconExit>
        field = MutableStateFlow<IconExit>(IconExit.None)

    private val loadedIcon: Deferred<AppIcon?> = viewModelScope.async { loadIcon() }

    private val failedSources = mutableSetOf<IconSource>()

    private var exportJob: Job? = null

    init {
        viewModelScope.launch { loadedIcon.await()?.let { showPreviews(it) } }
        viewModelScope.launch { loadedIcon.await()?.let { showSources(it) } }
    }

    override fun onCleared() {
        applicationInfo?.sourceDir?.let { apkImporter.discard(File(it)) }
    }

    private suspend fun loadIcon(): AppIcon? {
        val appInfo = applicationInfo?.takeUnless(::isDeletedImport)
        if (appInfo == null) {
            exitWith(IconExit.AppNotFound)
            return null
        }
        return runCatchingContained {
            showStoredSettings(appInfo)
            val icon = renderer.load(appInfo, savedStateHandle.get<String>(IconActivity.KEY_ACTIVITY_NAME).orEmpty())
            val expectsSources = icon.hasSeveral()
            state.update { it.loaded(icon, expectsSources) }
            icon
        }.onFailure { exitWith(IconExit.GenerateFailed) }.getOrNull()
    }

    private fun IconUiState.loaded(
        icon: AppIcon,
        expectsSources: Boolean,
    ) = copy(
        isPlaceholder = icon.isPlaceholder,
        sources = listOf(SourceChoice(icon.sources.first())),
        expectsSources = expectsSources,
        source = icon.sources.find { it.key == savedStateHandle.get<String>(KEY_SOURCE) } ?: icon.sources.first(),
    )

    private fun isDeletedImport(appInfo: ApplicationInfo): Boolean {
        val sourceFile = File(appInfo.sourceDir ?: return false)
        return apkImporter.isCached(sourceFile) && !sourceFile.exists()
    }

    private fun showStoredSettings(appInfo: ApplicationInfo) {
        state.value =
            IconUiState(
                appName = renderer.label(appInfo),
                style = userSettings.iconStyle.offeredIn(renderer.shapes).copy(look = savedStateHandle[KEY_LOOK] ?: IconLook.AUTOMATIC),
                shapes = renderer.shapes,
                recentForegroundColors = userSettings.recentForegroundColors,
                recentBackgroundColors = userSettings.recentBackgroundColors,
            )
    }

    /**
     * Draws one preview at a time; a change of the size draws none, and only the latest change during a drawing draws one.
     * A row of styles that is there stays until all pictures of the next one are drawn.
     */
    private suspend fun showPreviews(icon: AppIcon) {
        var drawnStyle: Pair<IconSource, IconStyle>? = null
        var drawnChoices = emptyList<StyleChoice>()
        state.map { it.source to it.style.copy(size = 0) }.distinctUntilChanged().collect { (source, style) ->
            runCatchingContained {
                val preview = icon.preview(source, style)
                val looks = icon.looks(source, style)
                val sharpUpTo = icon.sharpUpTo(source, style)
                val smallStyle = style.copy(size = SMALL_PICTURE_SIZE, colorEnabled = true, look = IconLook.AUTOMATIC)
                val isDrawn = drawnStyle == source to smallStyle
                val needsPictures = style.colorEnabled && looks.size > 1 && !isDrawn
                state.update {
                    val styles =
                        when {
                            isDrawn -> drawnChoices
                            needsPictures && it.styles.size > 1 -> it.styles
                            else -> looks.map { look -> StyleChoice(look) }
                        }
                    it.copy(preview = preview, sharpUpTo = sharpUpTo, styles = styles)
                }
                if (needsPictures) {
                    drawnChoices = looks.map { StyleChoice(it, icon.render(source, smallStyle.copy(look = it))) }
                    drawnStyle = source to smallStyle
                    state.update { it.copy(styles = drawnChoices) }
                }
            }.onFailure { if (source == icon.sources.first()) exitWith(IconExit.GenerateFailed) else drop(source, icon) }
        }
    }

    /** Adds the different icons to the row while it draws them, after the first large picture. */
    private suspend fun showSources(icon: AppIcon) {
        if (!state.value.expectsSources) return
        state.first { it.preview != null }
        runCatchingContained {
            icon.pictures(SMALL_PICTURE_SIZE).collect { (source, picture) ->
                if (source !in failedSources) {
                    state.update { it.copy(sources = it.sources.without(source) + SourceChoice(source, picture)) }
                }
            }
        }.onSuccess {
            state.update { shown -> shown.copy(expectsSources = false) }
            val chosen = state.value.source
            if (state.value.sources.none { choice -> choice.source == chosen }) onSourceSelected(icon.sources.first())
        }.onFailure { exitWith(IconExit.GenerateFailed) }
    }

    /** Takes an icon that fails out of the row and goes back to the default one, unless another one is chosen by now. */
    private fun drop(
        source: IconSource,
        icon: AppIcon,
    ) {
        failedSources += source
        state.update { it.copy(sources = it.sources.without(source)) }
        if (state.value.source == source) onSourceSelected(icon.sources.first())
    }

    private fun List<SourceChoice>.without(source: IconSource): List<SourceChoice> = filterNot { it.source == source }

    fun onSourceSelected(source: IconSource) {
        savedStateHandle[KEY_SOURCE] = source.key
        state.update { it.copy(source = source) }
    }

    fun onLookSelected(look: IconLook) {
        savedStateHandle[KEY_LOOK] = look
        updateStyle { copy(look = look) }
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
        if (clamped == state.value.style.size) return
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
        export { exportHolder.save(it.bitmap, it.fileName, userSettings.imageSaveLocation) }
    }

    fun onDocumentPicked(pick: DocumentPick) {
        when (pick) {
            is DocumentPick.Created -> {
                viewModelScope.launch {
                    val icon =
                        try {
                            generate()
                        } catch (e: CancellationException) {
                            withContext(NonCancellable) { exporter.deleteCreatedDocument(pick.uri) }
                            throw e
                        }
                    exportHolder.onDocumentPicked(pick, icon?.bitmap)
                }
            }

            DocumentPick.Canceled, DocumentPick.MissingUri -> {
                exportHolder.onDocumentPicked(pick, null)
            }
        }
    }

    fun onCopy() {
        export { exportHolder.copy(it.bitmap) }
    }

    fun onShare() {
        export { exportHolder.share(it.bitmap) }
    }

    fun onExportHandled(result: BitmapExport.Result) {
        exportHolder.onHandled(result)
    }

    fun onExitHandled(reason: IconExit.Reason) {
        exit.compareAndSet(reason, IconExit.None)
    }

    private fun exitWith(reason: IconExit.Reason) {
        exit.compareAndSet(IconExit.None, reason)
    }

    /** Draws the icon at its size and passes it to [start], unless an export already draws or runs. */
    private fun export(start: (GeneratedIcon) -> Unit) {
        if (state.value.preview == null || exportJob?.isActive == true || export.value == BitmapExport.Running) return
        exportJob =
            viewModelScope.launch {
                val icon = generate()
                if (icon == null) exitWith(IconExit.GenerateFailed) else start(icon)
            }
    }

    private suspend fun generate(): GeneratedIcon? {
        val icon = loadedIcon.await()
        if (applicationInfo == null || icon == null) return null
        return runCatchingContained { state.value.run { GenerateIconUseCase(applicationInfo, icon, source, style) } }.getOrNull()
    }

    private fun updateStyle(transform: IconStyle.() -> IconStyle) {
        state.update { it.copy(style = it.style.transform()) }
    }

    private companion object {
        const val KEY_SOURCE = "source"
        const val KEY_LOOK = "look"
        const val SMALL_PICTURE_SIZE = 156
    }
}
