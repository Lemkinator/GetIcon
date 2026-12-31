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
import android.view.ViewGroup.MarginLayoutParams
import android.widget.CompoundButton
import androidx.activity.viewModels
import androidx.core.view.updateLayoutParams
import androidx.core.widget.SeslScrollable
import androidx.lifecycle.Lifecycle.State.RESUMED
import dagger.hilt.android.AndroidEntryPoint
import de.lemke.commonutils.ui.utils.BitmapExport
import de.lemke.commonutils.ui.utils.InAppReview
import de.lemke.commonutils.ui.utils.SingleLaunchResultLauncher
import de.lemke.commonutils.ui.utils.bindColorSwatch
import de.lemke.commonutils.ui.utils.collectState
import de.lemke.commonutils.ui.utils.launchBitmapExport
import de.lemke.commonutils.ui.utils.onSingleLaunchClick
import de.lemke.commonutils.ui.utils.registerForDocumentPick
import de.lemke.commonutils.ui.utils.showColorPickerOnce
import de.lemke.commonutils.ui.utils.showInAppReviewOnBack
import de.lemke.commonutils.ui.utils.singleLaunch
import de.lemke.commonutils.ui.utils.singleLaunchMenuItem
import de.lemke.commonutils.ui.utils.toast
import de.lemke.geticon.R
import de.lemke.geticon.data.UserSettings.Companion.MAX_ICON_SIZE
import de.lemke.geticon.data.UserSettings.Companion.MIN_ICON_SIZE
import de.lemke.geticon.databinding.ActivityIconBinding
import dev.oneuiproject.oneui.app.AbsFloatingScrollActivity
import dev.oneuiproject.oneui.ktx.dpToPx
import dev.oneuiproject.oneui.ktx.hideSoftInput
import dev.oneuiproject.oneui.ktx.onProgressChanged
import dev.oneuiproject.oneui.layout.ToolbarLayout
import dev.oneuiproject.oneui.layout.suggestion.ButtonData
import dev.oneuiproject.oneui.layout.suggestion.SuggestAppBarData
import java.util.Locale
import javax.inject.Inject

@AndroidEntryPoint
class IconActivity : AbsFloatingScrollActivity() {
    @Inject
    lateinit var inAppReview: InAppReview

    private lateinit var binding: ActivityIconBinding
    private val viewModel: IconViewModel by viewModels()
    private var isRendering = false
    private var suggestViewSet = false

    private val exportBitmapResultLauncher: SingleLaunchResultLauncher<Intent> =
        registerForDocumentPick { viewModel.onDocumentPicked(it) }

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
        updatePictureSide()
    }

    override fun getLayout(): ToolbarLayout = binding.root

    override fun getScrollingView(): SeslScrollable = binding.preview

    override fun autoApplyBottomPadding(): Boolean = true

    override fun onBottomOcclusionChanged(
        bottomOcclusion: Int,
        navBarInset: Int,
        ablCurrentHeight: Int,
    ) {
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

    private fun updatePictureSide() {
        val pictureSide = resources.configuration.pictureSideDp.dpToPx(resources)
        binding.icon.updateLayoutParams {
            width = pictureSide
            height = pictureSide
        }
    }

    private fun initViews() {
        updatePictureSide()
        binding.icon.setOnLongClickListener { copyIcon() }
        binding.sidePanel?.isNestedScrollingEnabled = false
        binding.maskedCheckbox.setOnCheckedChangeListener { _: CompoundButton?, isChecked: Boolean ->
            if (!isRendering) viewModel.onMaskChanged(isChecked)
        }
        binding.colorCheckbox.setOnCheckedChangeListener { _: CompoundButton?, isChecked: Boolean ->
            if (!isRendering) viewModel.onColorChanged(isChecked)
        }
        binding.sizeEdittext.setOnEditorActionListener { _, _, _ ->
            onSizeSubmitted()
            hideSoftInput()
            true
        }
        binding.sizeSeekbar.min = MIN_ICON_SIZE
        binding.sizeSeekbar.max = MAX_ICON_SIZE
        binding.sizeSeekbar.onProgressChanged { onSeekbarProgressChanged(it) }
        binding.colorButtonBackground.onSingleLaunchClick { showColorPicker(isBackground = true) }
        binding.colorButtonForeground.onSingleLaunchClick { showColorPicker(isBackground = false) }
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
        isRendering = true
        if (state.appName.isNotEmpty()) {
            binding.root.setTitle(state.appName)
            binding.icon.contentDescription = getString(R.string.app_icon_of, state.appName)
        }
        state.preview?.let {
            binding.icon.setImageBitmap(it)
            binding.sizeInfo.text = sizeInfo(state.style.size, state.blurryAbove)
        }
        val style = state.style
        binding.maskedCheckbox.isChecked = style.maskEnabled && state.kind.canMask
        binding.maskedCheckbox.isEnabled = state.kind.canMask
        binding.colorCheckbox.isChecked = style.colorEnabled && state.kind.canTint
        binding.colorCheckbox.isEnabled = state.kind.canTint
        if (binding.sizeSeekbar.progress != style.size) binding.sizeSeekbar.progress = style.size
        if (binding.sizeEdittext.text
                .toString()
                .toIntOrNull() != style.size
        ) {
            binding.sizeEdittext.setText("%d".format(Locale.getDefault(), style.size))
        }
        isRendering = false
        val colorButtonsEnabled = state.kind.canTint && style.colorEnabled
        binding.colorButtonBackground.bindColorSwatch(style.backgroundColor, colorButtonsEnabled)
        binding.colorButtonForeground.bindColorSwatch(style.foregroundColor, colorButtonsEnabled)
        if (!suggestViewSet && state.preview != null) {
            binding.root.setAppBarSuggestion(listOf(copySuggestion()))
            suggestViewSet = true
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
        binding.icon.isLongClickable = export != BitmapExport.Running
        invalidateOptionsMenu()
    }

    private fun onSizeSubmitted() {
        val field = binding.sizeEdittext
        val size =
            field.text
                .toString()
                .toIntOrNull()
                ?.coerceIn(MIN_ICON_SIZE, MAX_ICON_SIZE) ?: return
        val formatted = "%d".format(Locale.getDefault(), size)
        if (field.text.toString() != formatted) {
            field.setText(formatted)
            field.setSelection(formatted.length)
        }
        viewModel.onSizeChanged(size)
    }

    private fun onSeekbarProgressChanged(progress: Int) {
        viewModel.onSizeChanged(progress)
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
        private const val BACKGROUND_COLOR_PICKER_TAG = "backgroundColorPicker"
        private const val FOREGROUND_COLOR_PICKER_TAG = "foregroundColorPicker"
    }
}
