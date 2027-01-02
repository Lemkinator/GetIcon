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

import android.app.SearchManager
import android.content.Intent
import android.content.Intent.ACTION_SEARCH
import android.content.pm.ApplicationInfo
import android.os.Bundle
import android.speech.RecognizerIntent
import android.view.Menu
import android.view.MenuItem
import androidx.activity.result.contract.ActivityResultContracts.GetContent
import androidx.activity.result.contract.ActivityResultContracts.StartActivityForResult
import androidx.activity.viewModels
import androidx.annotation.VisibleForTesting
import androidx.annotation.VisibleForTesting.Companion.PRIVATE
import androidx.appcompat.widget.SearchView
import androidx.core.splashscreen.SplashScreen.Companion.installSplashScreen
import androidx.core.view.isVisible
import androidx.core.widget.SeslScrollable
import androidx.lifecycle.Lifecycle.State.RESUMED
import androidx.picker.model.AppInfo
import androidx.picker.model.AppInfoData
import androidx.picker.widget.SeslAppPickerView.Companion.ORDER_ASCENDING
import dagger.hilt.android.AndroidEntryPoint
import de.lemke.commonutils.data.SettingsRepository
import de.lemke.commonutils.ui.activity.CommonUtilsAboutActivity
import de.lemke.commonutils.ui.activity.CommonUtilsAboutMeActivity
import de.lemke.commonutils.ui.activity.CommonUtilsSettingsActivity
import de.lemke.commonutils.ui.utils.badgeOnAppUpdate
import de.lemke.commonutils.ui.utils.collectState
import de.lemke.commonutils.ui.utils.onSingleLaunchItemSelected
import de.lemke.commonutils.ui.utils.onboardIfNeeded
import de.lemke.commonutils.ui.utils.popOverOrStartActivity
import de.lemke.commonutils.ui.utils.registerForSingleLaunchResult
import de.lemke.commonutils.ui.utils.restoreSearchAndActionMode
import de.lemke.commonutils.ui.utils.saveSearchAndActionMode
import de.lemke.commonutils.ui.utils.setupAdaptiveNavigation
import de.lemke.commonutils.ui.utils.setupHeaderAndNavRail
import de.lemke.commonutils.ui.utils.showSoftInput
import de.lemke.commonutils.ui.utils.singleLaunch
import de.lemke.commonutils.ui.utils.singleLaunchActivity
import de.lemke.commonutils.ui.utils.toast
import de.lemke.commonutils.ui.utils.useSolidSearchPlate
import de.lemke.geticon.BuildConfig
import de.lemke.geticon.R
import de.lemke.geticon.databinding.ActivityMainBinding
import de.lemke.geticon.openLeakCanary
import de.lemke.geticon.ui.IconActivity.Companion.KEY_ACTIVITY_NAME
import de.lemke.geticon.ui.IconActivity.Companion.KEY_APPLICATION_INFO
import dev.oneuiproject.oneui.app.AbsFloatingScrollActivity
import dev.oneuiproject.oneui.ktx.hideSoftInput
import dev.oneuiproject.oneui.ktx.setSearchableInfoFrom
import dev.oneuiproject.oneui.layout.ToolbarLayout
import dev.oneuiproject.oneui.layout.ToolbarLayout.SearchModeOnBackBehavior.DISMISS
import dev.oneuiproject.oneui.recyclerview.ktx.hideSoftInputOnScroll
import java.time.Clock
import javax.inject.Inject
import de.lemke.commonutils.android.R as commonutilsAndroidR

@AndroidEntryPoint
class MainActivity : AbsFloatingScrollActivity() {
    @Inject
    lateinit var settings: SettingsRepository

    @Inject
    lateinit var clock: Clock

    private lateinit var binding: ActivityMainBinding
    private val viewModel: MainViewModel by viewModels()
    private val selectionViewModel: AppSelectionViewModel by viewModels()

    private val pickApkActivityResultLauncher = registerForSingleLaunchResult(GetContent()) { viewModel.onApkPicked(it) }
    private val previewLauncher =
        registerForSingleLaunchResult(StartActivityForResult()) { if (it.resultCode == RESULT_OK) appSelection.end() }
    private lateinit var appSelection: AppSelectionBinder
    private var appListDisplay = AppListDisplay.Pending
    private var submittedApps: List<AppInfoData>? = null
    private var holdsFullyDrawn = false
    private var hasDrawer = false

    private val searchModeListener =
        object : ToolbarLayout.SearchModeListener {
            private lateinit var searchView: SearchView

            override fun onSearchModeToggle(
                searchView: SearchView,
                isActive: Boolean,
            ) {
                this.searchView = searchView
                searchView.useSolidSearchPlate()
                if (isActive) startEditing() else applyFilter()
            }

            override fun onQueryTextChange(newText: String): Boolean {
                applyFilter(newText)
                settings.search = newText
                return true
            }

            override fun onQueryTextSubmit(query: String): Boolean {
                searchView.clearFocus()
                return onQueryTextChange(query)
            }

            private fun startEditing() {
                searchView.queryHint = getString(R.string.search_apps)
                searchView.setSearchableInfoFrom(this@MainActivity)
                searchView.setQuery(settings.search, false)
                searchView.showSoftInput()
            }
        }

    override fun onCreate(savedInstanceState: Bundle?) {
        val splashScreen = installSplashScreen()
        super.onCreate(savedInstanceState)
        onboardIfNeeded(
            BuildConfig.VERSION_CODE,
            BuildConfig.VERSION_NAME,
            settings,
            allowSkip = BuildConfig.FIRST_RUN_SKIPPABLE,
        ) ?: return
        splashScreen.setKeepOnScreenCondition(::keepsSplash)
        fullyDrawnReporter.addReporter()
        holdsFullyDrawn = true
        binding = ActivityMainBinding.inflate(layoutInflater)
        setContentView(binding.root)
        binding.homeBackground.clock = clock
        initNavigation()
        initAppPicker()
        applyFilter()
        collectState(viewModel.installedApps, minActiveState = RESUMED) { if (it is InstalledApps.Failed) onInstalledAppsFailed(it) }
        collectState(viewModel.apkImport, minActiveState = RESUMED) { if (it is ApkImport.Result) onApkImportResult(it) }
        collectState(viewModel.installedApps) { renderInstalledApps(it) }
        collectState(viewModel.appLookup, minActiveState = RESUMED) { if (it is AppLookup.Result) onAppLookupResult(it) }
        collectState(selectionViewModel.isExportBroken, minActiveState = RESUMED) { if (it) onExportBroken() }
        savedInstanceState?.restoreSearchAndActionMode(onSearchMode = { startSearch() })
        showSearchPill()
        appSelection.restore()
    }

    override fun getLayout(): ToolbarLayout = binding.drawerLayout

    override fun getScrollingView(): SeslScrollable =
        if (binding.noEntryView.isVisible) binding.noEntryView.scrollingView else binding.appPicker

    override fun autoApplyBottomPadding(): Boolean = true

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.saveSearchAndActionMode(isSearchMode = binding.drawerLayout.isSearchMode)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        if (intent.action != ACTION_SEARCH) return
        if (binding.drawerLayout.isSearchMode) {
            binding.drawerLayout.setSearchQueryFromIntent(intent)
        } else {
            intent.getStringExtra(SearchManager.QUERY)?.let { settings.search = it }
            startSearch()
        }
    }

    override fun onCreateOptionsMenu(menu: Menu): Boolean {
        if (hasDrawer) return false
        menuInflater.inflate(R.menu.menu_main, menu)
        menu.findItem(R.id.commonutils_about_dest).badgeOnAppUpdate(this)
        return true
    }

    override fun onOptionsItemSelected(item: MenuItem): Boolean = selectNavigationItem(item) || super.onOptionsItemSelected(item)

    /** Handles a tap on a menu entry. A tap that the launch latch drops is handled too. */
    private fun selectNavigationItem(item: MenuItem): Boolean {
        var handled = true
        singleLaunch { handled = onNavigationItemSelected(item) }
        return handled
    }

    private fun keepsSplash(): Boolean = viewModel.installedApps.value.keepsSplash(appListDisplay)

    private fun reportFullyDrawnWhenSettled() {
        if (!holdsFullyDrawn || keepsSplash()) return
        holdsFullyDrawn = false
        fullyDrawnReporter.removeReporter()
    }

    private fun renderInstalledApps(installedApps: InstalledApps) {
        when (installedApps) {
            is InstalledApps.Loaded -> {
                if (installedApps.apps === submittedApps) return
                submittedApps = installedApps.apps
                selectionViewModel.onAppsLoaded(installedApps.apps.map { it.appInfo })
                appSelection.submit(installedApps.apps)
            }

            InstalledApps.Loading, is InstalledApps.Failed -> {
                submittedApps = null
                appSelection.submit(emptyList())
            }
        }
        reportFullyDrawnWhenSettled()
    }

    private fun onInstalledAppsFailed(failed: InstalledApps.Failed) {
        if (failed.handled) return
        toast(commonutilsAndroidR.string.commonutils_error)
        viewModel.onInstalledAppsFailureHandled()
    }

    private fun onExportBroken() {
        toast(commonutilsAndroidR.string.commonutils_error_creating_file)
        selectionViewModel.onBrokenExportHandled()
    }

    private fun onApkImportResult(result: ApkImport.Result) {
        val handled =
            when (result) {
                is ApkImport.Imported -> openIcon(result.applicationInfo, activityName = "")
                ApkImport.Invalid -> true.also { toast(R.string.error_no_valid_file_selected) }
            }
        if (handled) viewModel.onApkImportHandled(result)
    }

    private fun onAppLookupResult(result: AppLookup.Result) {
        val handled =
            when (result) {
                is AppLookup.Found -> openIcon(result.applicationInfo, result.activityName)
                AppLookup.NotFound -> true.also { toast(R.string.error_app_not_found) }
            }
        if (!handled) return
        viewModel.onAppLookupHandled(result)
    }

    private fun openIcon(
        applicationInfo: ApplicationInfo,
        activityName: String,
    ): Boolean =
        singleLaunchActivity(
            Intent(this, IconActivity::class.java)
                .putExtra(KEY_APPLICATION_INFO, applicationInfo)
                .putExtra(KEY_ACTIVITY_NAME, activityName),
        )

    private fun applyFilter(query: String = "") {
        binding.appPicker.setSearchFilter(query) {
            appSelection.onShownAppsChanged()
            showEmptyState(it <= 0)
            if (it > 0 || query.isNotEmpty()) appListDisplay = AppListDisplay.Settled
            reportFullyDrawnWhenSettled()
        }
    }

    private fun showEmptyState(empty: Boolean) {
        if (binding.noEntryView.isVisible == empty) return
        binding.noEntryView.updateVisibility(empty, binding.appPicker)
        rebindFloatingScrollView()
    }

    private fun showSearchPill() =
        binding.drawerLayout.showHomeSearchView(
            searchModeListener,
            enableVoiceSearch = canRecognizeSpeech(),
            searchHint = getString(R.string.search_apps),
            searchModeOnBackBehavior = DISMISS,
        )

    private fun canRecognizeSpeech(): Boolean = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).resolveActivity(packageManager) != null

    private fun startSearch() = binding.drawerLayout.startSearchMode(searchModeListener, DISMISS)

    private fun initNavigation() {
        binding.navigationView.onSingleLaunchItemSelected(::onNavigationItemSelected)
        binding.drawerLayout.setTitle(getString(R.string.app_name))
        binding.drawerLayout.setupHeaderAndNavRail(getString(R.string.about_app))
        hasDrawer = binding.drawerLayout.setupAdaptiveNavigation(binding.navigationView)
    }

    @VisibleForTesting(otherwise = PRIVATE)
    internal fun onNavigationItemSelected(item: MenuItem): Boolean {
        when (item.itemId) {
            R.id.extract_icon_from_apk_dest -> pickApkActivityResultLauncher.launch("application/vnd.android.package-archive")
            R.id.select_apps_dest -> startSelection()
            R.id.commonutils_about_dest -> popOverOrStartActivity<CommonUtilsAboutActivity>()
            R.id.commonutils_about_me_dest -> popOverOrStartActivity<CommonUtilsAboutMeActivity>()
            R.id.commonutils_settings_dest -> popOverOrStartActivity<CommonUtilsSettingsActivity>()
            R.id.leaks_dest -> openLeakCanary()
            else -> return false
        }
        return true
    }

    private fun startSelection() {
        if (hasDrawer) binding.drawerLayout.setDrawerOpen(false)
        appSelection.start()
    }

    private fun openPreview(apps: List<BatchApp>) {
        previewLauncher.launch(BatchPreviewActivity.intent(this, apps))
    }

    private fun initAppPicker() {
        binding.appPicker.apply {
            appListOrder = ORDER_ASCENDING
            seslSetFillBottomEnabled(false)
            seslSetIndexTipEnabled(true, resources.getDimensionPixelSize(R.dimen.index_tip_top_margin))
            hideSoftInputOnScroll()
            setOnItemClickEventListener { _, appInfo -> appSelection.toggle(appInfo) || onAppPickerItemClick(appInfo) }
        }
        appSelection = AppSelectionBinder(binding.appPicker, binding.drawerLayout, selectionViewModel, ::openPreview)
    }

    private fun onAppPickerItemClick(appInfo: AppInfo): Boolean {
        hideSoftInput()
        singleLaunch {
            if (viewModel.appLookup.value == AppLookup.Running) return@singleLaunch
            viewModel.onAppSelected(appInfo.packageName, appInfo.activityName)
        }
        return true
    }
}
