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
import android.content.DialogInterface.BUTTON_NEGATIVE
import android.content.Intent
import android.content.res.Configuration
import android.os.Bundle
import android.view.Menu
import android.view.MenuItem
import android.view.ViewGroup.MarginLayoutParams
import android.widget.LinearLayout
import androidx.activity.viewModels
import androidx.core.content.res.ResourcesCompat
import androidx.core.view.updateLayoutParams
import androidx.core.widget.SeslScrollable
import androidx.lifecycle.Lifecycle.State.RESUMED
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import dagger.hilt.android.AndroidEntryPoint
import de.lemke.commonutils.ui.utils.SingleLaunchResultLauncher
import de.lemke.commonutils.ui.utils.collectState
import de.lemke.commonutils.ui.utils.launchCreateDocument
import de.lemke.commonutils.ui.utils.registerForDocumentPick
import de.lemke.commonutils.ui.utils.showColorPickerOnce
import de.lemke.commonutils.ui.utils.showOnce
import de.lemke.commonutils.ui.utils.singleLaunchMenuItem
import de.lemke.commonutils.ui.utils.toast
import de.lemke.geticon.R
import de.lemke.geticon.databinding.ActivityBatchPreviewBinding
import de.lemke.geticon.domain.model.IconShape
import de.lemke.geticon.ui.widget.FittingGridLayoutManager
import dev.oneuiproject.oneui.app.AbsFloatingScrollActivity
import dev.oneuiproject.oneui.dialog.ProgressDialog
import dev.oneuiproject.oneui.dialog.ProgressDialog.ProgressStyle.HORIZONTAL
import dev.oneuiproject.oneui.ktx.hideSoftInput
import dev.oneuiproject.oneui.layout.ToolbarLayout
import de.lemke.commonutils.android.R as commonutilsAndroidR

/** Shows the icons of several apps in one style and saves them into one file. It ends with `RESULT_OK` once they are saved. */
@AndroidEntryPoint
class BatchPreviewActivity : AbsFloatingScrollActivity() {
    private lateinit var binding: ActivityBatchPreviewBinding
    private val viewModel: BatchPreviewViewModel by viewModels()
    private lateinit var panel: IconPanelBinder
    private val iconAdapter = BatchIconAdapter { viewModel.onCellClicked(it) }
    private var progressDialog: ProgressDialog? = null

    private val targetPicker: SingleLaunchResultLauncher<Intent> = registerForDocumentPick { viewModel.onTargetPicked(it) }

    private val panelListener =
        object : IconPanelListener {
            override fun onShapeSelected(shape: IconShape) = viewModel.onShapeSelected(shape)

            override fun onColorChanged(enabled: Boolean) = viewModel.onColorChanged(enabled)

            override fun onSizeChanged(size: Int) = viewModel.onSizeChanged(size)

            override fun onSizeSubmitted() = hideSoftInput()

            override fun onBackgroundColorClicked() {
                val state = viewModel.state.value
                showColorPickerOnce(
                    BACKGROUND_COLOR_PICKER_TAG,
                    state.style.backgroundColor,
                    state.recentBackgroundColors,
                    viewModel::onBackgroundColorChanged,
                )
            }

            override fun onForegroundColorClicked() {
                val state = viewModel.state.value
                showColorPickerOnce(
                    FOREGROUND_COLOR_PICKER_TAG,
                    state.style.foregroundColor,
                    state.recentForegroundColors,
                    viewModel::onForegroundColorChanged,
                )
            }

            override fun onRowsChanged() = Unit
        }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityBatchPreviewBinding.inflate(layoutInflater)
        setContentView(binding.root)
        initViews()
        collectState(viewModel.state) { renderState(it) }
        collectState(viewModel.export) { renderProgress(it) }
        collectState(viewModel.export, minActiveState = RESUMED) { if (it is IconsExport.Result) onExportResult(it) }
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        binding.sidePanel?.updateLayoutParams<LinearLayout.LayoutParams> {
            weight = ResourcesCompat.getFloat(resources, R.dimen.icon_panel_weight)
        }
    }

    override fun onDestroy() {
        dismissProgress()
        super.onDestroy()
    }

    override fun getLayout(): ToolbarLayout = binding.root

    override fun getScrollingView(): SeslScrollable = binding.icons

    override fun autoApplyBottomPadding(): Boolean = true

    override fun onBottomOcclusionChanged(
        bottomOcclusion: Int,
        navBarInset: Int,
        ablCurrentHeight: Int,
    ) {
        binding.sidePanel?.updateLayoutParams<MarginLayoutParams> { bottomMargin = bottomOcclusion + ablCurrentHeight }
    }

    override fun onCreateOptionsMenu(menu: Menu): Boolean {
        menuInflater.inflate(R.menu.menu_batch_preview, menu)
        return true
    }

    override fun onOptionsItemSelected(item: MenuItem): Boolean =
        when (item.itemId) {
            R.id.menu_item_batch_save -> singleLaunchMenuItem { viewModel.onSave() }
            else -> super.onOptionsItemSelected(item)
        }

    private fun initViews() {
        panel = IconPanelBinder(binding.panel, panelListener)
        binding.icons.apply {
            layoutManager = FittingGridLayoutManager(context, resources.getDimensionPixelSize(R.dimen.batch_cell_min_width))
            adapter = iconAdapter
            itemAnimator = null
            addOnScrollListener(shownCellsListener())
        }
        binding.sidePanel?.isNestedScrollingEnabled = false
        binding.panelScroll?.let {
            it.isNestedScrollingEnabled = false
            binding.root.viewTreeObserver.addOnPreDrawListener { !limitPanelHeight() }
        }
    }

    /** Reports the cells on the screen after each scroll and after each layout that changes them. */
    private fun shownCellsListener() =
        object : RecyclerView.OnScrollListener() {
            private val iconSize = resources.getDimensionPixelSize(R.dimen.batch_icon_size)

            override fun onScrolled(
                recyclerView: RecyclerView,
                dx: Int,
                dy: Int,
            ) {
                val layoutManager = recyclerView.layoutManager as LinearLayoutManager
                viewModel.onCellsShown(layoutManager.findFirstVisibleItemPosition()..layoutManager.findLastVisibleItemPosition(), iconSize)
            }
        }

    /** Keeps the upper half of the page free of the floating panel, whose rows scroll then. Returns whether the limit changed. */
    private fun limitPanelHeight(): Boolean {
        val maxHeight = binding.root.height / 2
        val isChanged = binding.sizePanel.maxHeight != maxHeight
        if (isChanged) binding.sizePanel.maxHeight = maxHeight
        return isChanged
    }

    private fun renderState(state: BatchPreviewState) {
        state.apps?.let { binding.root.setSubtitle(resources.getQuantityString(R.plurals.icon_count, it.size, it.size)) }
        iconAdapter.submitList(state.cells)
        panel.render(IconPanelState(state.shapes, state.style, isEnabled = true))
    }

    private fun renderProgress(export: IconsExport) {
        binding.root.keepScreenOn = export is IconsExport.Running
        if (export is IconsExport.Running) showProgress(export) else dismissProgress()
    }

    private fun showProgress(running: IconsExport.Running) {
        val dialog = progressDialog ?: createProgressDialog(running.total).also { progressDialog = it }
        dialog.progress = running.done
    }

    private fun createProgressDialog(total: Int) =
        ProgressDialog(this).apply {
            setProgressStyle(HORIZONTAL)
            setMessage(getString(R.string.saving_icons))
            setCancelable(false)
            setButton(BUTTON_NEGATIVE, getString(android.R.string.cancel)) { _, _ -> viewModel.cancelExport() }
            max = total
            showOnce(PROGRESS_DIALOG_TAG)
        }

    private fun dismissProgress() {
        progressDialog?.dismiss()
        progressDialog = null
    }

    private fun onExportResult(result: IconsExport.Result) {
        when (result) {
            is IconsExport.PickTarget -> {
                if (!launchCreateDocument(result.fileName, "application/zip", ".zip", targetPicker).isSettled) return
            }

            is IconsExport.Saved -> {
                toast(savedMessage(result))
                setResult(RESULT_OK)
                finish()
            }

            IconsExport.Failed -> {
                toast(commonutilsAndroidR.string.commonutils_error_creating_file)
            }
        }
        viewModel.onExportHandled(result)
    }

    private fun savedMessage(result: IconsExport.Saved): String =
        if (result.failed == 0) {
            resources.getQuantityString(R.plurals.icons_saved, result.saved, result.saved)
        } else {
            resources.getQuantityString(R.plurals.icons_saved_some_failed, result.saved, result.saved, result.failed)
        }

    companion object {
        const val KEY_PACKAGE_NAMES = "packageNames"
        const val KEY_ACTIVITY_NAMES = "activityNames"
        const val KEY_LABELS = "labels"
        private const val BACKGROUND_COLOR_PICKER_TAG = "backgroundColorPicker"
        private const val FOREGROUND_COLOR_PICKER_TAG = "foregroundColorPicker"
        private const val PROGRESS_DIALOG_TAG = "progress"

        fun intent(
            context: Context,
            apps: List<BatchApp>,
        ): Intent =
            Intent(context, BatchPreviewActivity::class.java)
                .putStringArrayListExtra(KEY_PACKAGE_NAMES, ArrayList(apps.map { it.packageName }))
                .putStringArrayListExtra(KEY_ACTIVITY_NAMES, ArrayList(apps.map { it.activityName }))
                .putStringArrayListExtra(KEY_LABELS, ArrayList(apps.map { it.label }))
    }
}
