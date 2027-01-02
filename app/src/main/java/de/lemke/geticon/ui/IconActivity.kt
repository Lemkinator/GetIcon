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

import android.content.Intent
import android.content.res.Configuration
import android.os.Bundle
import android.text.SpannableString
import android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE
import android.text.style.TextAppearanceSpan
import android.view.Menu
import android.view.MenuItem
import android.view.View
import android.view.ViewGroup.MarginLayoutParams
import android.widget.LinearLayout
import androidx.activity.viewModels
import androidx.core.content.res.ResourcesCompat
import androidx.core.view.doOnNextLayout
import androidx.core.view.isVisible
import androidx.core.view.updateLayoutParams
import androidx.core.widget.SeslScrollable
import androidx.lifecycle.Lifecycle.State.RESUMED
import dagger.hilt.android.AndroidEntryPoint
import de.lemke.commonutils.ui.utils.BitmapExport
import de.lemke.commonutils.ui.utils.InAppReview
import de.lemke.commonutils.ui.utils.SingleLaunchResultLauncher
import de.lemke.commonutils.ui.utils.collectState
import de.lemke.commonutils.ui.utils.launchBitmapExport
import de.lemke.commonutils.ui.utils.registerForDocumentPick
import de.lemke.commonutils.ui.utils.showColorPickerOnce
import de.lemke.commonutils.ui.utils.showInAppReviewOnBack
import de.lemke.commonutils.ui.utils.singleLaunch
import de.lemke.commonutils.ui.utils.singleLaunchMenuItem
import de.lemke.commonutils.ui.utils.toast
import de.lemke.geticon.R
import de.lemke.geticon.databinding.ActivityIconBinding
import de.lemke.geticon.domain.model.IconShape
import de.lemke.geticon.domain.model.IconSource
import dev.oneuiproject.oneui.app.AbsFloatingScrollActivity
import dev.oneuiproject.oneui.ktx.dpToPx
import dev.oneuiproject.oneui.ktx.hideSoftInput
import dev.oneuiproject.oneui.layout.ToolbarLayout
import dev.oneuiproject.oneui.layout.suggestion.ButtonData
import dev.oneuiproject.oneui.layout.suggestion.SuggestAppBarData
import javax.inject.Inject

@AndroidEntryPoint
class IconActivity : AbsFloatingScrollActivity() {
    @Inject
    lateinit var inAppReview: InAppReview

    private lateinit var binding: ActivityIconBinding
    private val picture get() = binding.pictureGroup
    private val viewModel: IconViewModel by viewModels()
    private lateinit var panel: IconPanelBinder
    private lateinit var styleRow: StyleRowBinder
    private lateinit var pictureGlide: PictureGlide
    private val sourceAdapter = SourceAdapter { viewModel.onSourceSelected(it) }
    private var shownSource: IconSource? = null
    private var navigationBarInset = 0
    private var suggestViewSet = false

    private val exportBitmapResultLauncher: SingleLaunchResultLauncher<Intent> =
        registerForDocumentPick { viewModel.onDocumentPicked(it) }

    private val panelListener =
        object : IconPanelListener {
            override fun onShapeSelected(shape: IconShape) = viewModel.onShapeSelected(shape)

            override fun onColorChanged(enabled: Boolean) = viewModel.onColorChanged(enabled)

            override fun onSizeChanged(size: Int) = viewModel.onSizeChanged(size)

            override fun onSizeSubmitted() = hideSoftInput()

            override fun onBackgroundColorClicked() = showColorPicker(isBackground = true)

            override fun onForegroundColorClicked() = showColorPicker(isBackground = false)

            override fun onRowsChanged() = pictureGlide.expectMove()
        }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityIconBinding.inflate(layoutInflater)
        setContentView(binding.root)
        showInAppReviewOnBack(inAppReview)
        initViews()
        collectState(viewModel.state) { renderState(it) }
        collectState(viewModel.export) { renderExportControls(it) }
        collectState(viewModel.export, minActiveState = RESUMED) { if (it is BitmapExport.Result) onExportResult(it) }
        collectState(viewModel.exit, minActiveState = RESUMED) { if (it is IconExit.Reason) onExit(it) }
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        updatePictureSide(viewModel.state.value.showsSources)
        binding.sidePanel?.updateLayoutParams<LinearLayout.LayoutParams> {
            weight = ResourcesCompat.getFloat(resources, R.dimen.icon_panel_weight)
        }
    }

    override fun getLayout(): ToolbarLayout = binding.root

    override fun getScrollingView(): SeslScrollable = binding.preview

    override fun autoApplyBottomPadding(): Boolean = true

    override fun onBottomOcclusionChanged(
        bottomOcclusion: Int,
        navBarInset: Int,
        ablCurrentHeight: Int,
    ) {
        navigationBarInset = navBarInset
        binding.sidePanel?.updateLayoutParams<MarginLayoutParams> { bottomMargin = bottomOcclusion + ablCurrentHeight }
    }

    override fun onCreateOptionsMenu(menu: Menu): Boolean {
        menuInflater.inflate(R.menu.menu_icon, menu)
        return true
    }

    override fun onPrepareOptionsMenu(menu: Menu): Boolean {
        val enabled = viewModel.export.value != BitmapExport.Running
        menu.findItem(R.id.menu_item_icon_save_as_image).isEnabled = enabled
        menu.findItem(R.id.menu_item_icon_share).isEnabled = enabled
        return super.onPrepareOptionsMenu(menu)
    }

    override fun onOptionsItemSelected(item: MenuItem): Boolean {
        if (viewModel.state.value.preview == null) return super.onOptionsItemSelected(item)
        return when (item.itemId) {
            R.id.menu_item_icon_save_as_image -> singleLaunchMenuItem { viewModel.onSave() }
            R.id.menu_item_icon_share -> singleLaunchMenuItem { viewModel.onShare() }
            else -> super.onOptionsItemSelected(item)
        }
    }

    private fun updatePictureSide(hasSources: Boolean) {
        val pictureSide = resources.configuration.pictureSideDp(hasSources).dpToPx(resources)
        if (picture.icon.layoutParams.width == pictureSide) return
        picture.icon.updateLayoutParams {
            width = pictureSide
            height = pictureSide
        }
    }

    /** Keeps the picture group free above the floating panel, whose rows scroll then. Returns whether the limit changed. */
    private fun limitPanelHeight(): Boolean {
        val toolbarHeight =
            binding.root.appBarLayout
                .seslGetCollapsedHeight()
                .toInt()
        val pageHeight = binding.root.height - toolbarHeight - navigationBarInset
        val space = pageHeight - picture.root.height - SPACE_AROUND_PICTURE_DP.dpToPx(resources)
        val maxHeight =
            if (binding.panelScroll ==
                null
            ) {
                View.MEASURED_SIZE_MASK
            } else {
                space.coerceAtLeast(MIN_PANEL_HEIGHT_DP.dpToPx(resources))
            }
        val isChanged = binding.sizePanel.maxHeight != maxHeight
        if (isChanged) binding.sizePanel.maxHeight = maxHeight
        return isChanged
    }

    private fun initViews() {
        picture.sources.adapter = sourceAdapter
        picture.sources.itemAnimator = null
        panel = IconPanelBinder(binding.panel, panelListener)
        styleRow = StyleRowBinder(binding.panel.styleRow, viewModel::onLookSelected, panelListener::onRowsChanged)
        pictureGlide = PictureGlide(picture.root)
        picture.icon.setOnLongClickListener { copyIcon() }
        binding.sidePanel?.isNestedScrollingEnabled = false
        binding.panelScroll?.isNestedScrollingEnabled = false
        binding.root.viewTreeObserver.addOnPreDrawListener { !limitPanelHeight() }
    }

    private fun onExportResult(result: BitmapExport.Result) {
        if (launchBitmapExport(result, exportBitmapResultLauncher)) viewModel.onExportHandled(result)
    }

    private fun onExit(reason: IconExit.Reason) {
        val message =
            when (reason) {
                IconExit.AppNotFound -> R.string.error_app_not_found
                IconExit.GenerateFailed -> R.string.error_icon_generation_failed
            }
        toast(message)
        finish()
        viewModel.onExitHandled(reason)
    }

    private fun renderState(state: IconUiState) {
        if (state.appName.isNotEmpty()) {
            binding.root.setTitle(state.appName)
            picture.icon.contentDescription = getString(R.string.app_icon_of, state.appName)
        }
        state.preview?.let {
            picture.icon.setImageBitmap(it)
            picture.sizeInfo.text = sizeInfo(state.style.size, state.blurryAbove)
        }
        updatePictureSide(state.showsSources)
        picture.sources.isVisible = state.showsSources
        sourceAdapter.submitList(state.sourceCells()) {
            val position = state.sources.indexOfFirst { it.source == state.source }
            if (shownSource != state.source && position >= 0) {
                shownSource = state.source
                centerSource(position)
            }
        }
        panel.render(IconPanelState(state.shapes, state.style, isEnabled = !state.isPlaceholder))
        styleRow.render(state.styles, state.style.look, isColored = state.style.colorEnabled && !state.isPlaceholder)
        if (!suggestViewSet && state.preview != null) {
            binding.root.setAppBarSuggestion(listOf(copySuggestion()))
            suggestViewSet = true
        }
    }

    /** Brings an icon of the row to the middle, away from its faded ends. */
    private fun centerSource(position: Int) {
        if (position >= sourceAdapter.itemCount) return
        val row = picture.sources
        val cell = row.findViewHolderForAdapterPosition(position)?.itemView
        if (cell == null) {
            row.scrollToPosition(position)
            row.doOnNextLayout { row.post { centerSource(position) } }
        } else {
            row.smoothScrollBy((cell.left + cell.right - row.width) / 2, 0)
        }
    }

    private fun sizeInfo(
        size: Int,
        blurryAbove: Int?,
    ): CharSequence {
        val text =
            if (blurryAbove == null) getString(R.string.size_sharp, size) else getString(R.string.size_blurry_above, size, blurryAbove)
        return SpannableString(text).apply {
            val span = TextAppearanceSpan(this@IconActivity, R.style.TextAppearance_IconSize)
            setSpan(span, 0, text.substringBefore(" · ").length, SPAN_EXCLUSIVE_EXCLUSIVE)
        }
    }

    private fun renderExportControls(export: BitmapExport) {
        picture.icon.isLongClickable = export != BitmapExport.Running
        invalidateOptionsMenu()
    }

    private fun onColorPicked(
        color: Int,
        isBackground: Boolean,
    ) {
        if (isBackground) {
            viewModel.onBackgroundColorChanged(color)
        } else {
            viewModel.onForegroundColorChanged(color)
        }
    }

    private fun showColorPicker(isBackground: Boolean) {
        val state = viewModel.state.value
        val currentColor = if (isBackground) state.style.backgroundColor else state.style.foregroundColor
        val recentColors = if (isBackground) state.recentBackgroundColors else state.recentForegroundColors
        showColorPickerOnce(
            tag = if (isBackground) BACKGROUND_COLOR_PICKER_TAG else FOREGROUND_COLOR_PICKER_TAG,
            currentColor = currentColor,
            recentColors = recentColors,
            onColorPicked = { onColorPicked(it, isBackground) },
        )
    }

    private fun copyIcon(): Boolean {
        if (viewModel.state.value.preview == null) return false
        singleLaunch { viewModel.onCopy() }
        return true
    }

    private fun copySuggestion() =
        SuggestAppBarData(
            title = getString(R.string.long_press_icon_to_copy_to_clipboard),
            buttons = listOf(ButtonData(getString(R.string.copy_icon)) { _, _ -> copyIcon() }),
        )

    companion object {
        const val KEY_APPLICATION_INFO = "applicationInfo"

        /** The activity whose icon the app list shows, or none for an APK file. */
        const val KEY_ACTIVITY_NAME = "activityName"
        private const val SPACE_AROUND_PICTURE_DP = 32
        private const val MIN_PANEL_HEIGHT_DP = 200
        private const val BACKGROUND_COLOR_PICKER_TAG = "backgroundColorPicker"
        private const val FOREGROUND_COLOR_PICKER_TAG = "foregroundColorPicker"
    }
}
