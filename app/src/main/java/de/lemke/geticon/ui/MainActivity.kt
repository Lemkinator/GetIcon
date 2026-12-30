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
import android.content.Intent.ACTION_SEARCH
import android.content.pm.ApplicationInfo
import android.os.Bundle
import android.view.Menu
import android.view.MenuItem
import androidx.activity.result.contract.ActivityResultContracts.GetContent
import androidx.activity.viewModels
import androidx.annotation.VisibleForTesting
import androidx.annotation.VisibleForTesting.Companion.PRIVATE
import androidx.core.splashscreen.SplashScreen.Companion.installSplashScreen
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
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
import de.lemke.geticon.BuildConfig
import de.lemke.geticon.R
import de.lemke.geticon.databinding.ActivityMainBinding
import de.lemke.geticon.openLeakCanary
import de.lemke.geticon.ui.IconActivity.Companion.KEY_APPLICATION_INFO
import dev.oneuiproject.oneui.app.AbsFloatingScrollActivity
import dev.oneuiproject.oneui.ktx.hideSoftInput
import dev.oneuiproject.oneui.layout.ToolbarLayout
import dev.oneuiproject.oneui.layout.ToolbarLayout.SearchModeOnBackBehavior.DISMISS
import dev.oneuiproject.oneui.layout.startSearchMode
import dev.oneuiproject.oneui.recyclerview.ktx.hideSoftInputOnScroll
import javax.inject.Inject
import de.lemke.commonutils.android.R as commonutilsAndroidR

@AndroidEntryPoint
class MainActivity : AbsFloatingScrollActivity() {
    @Inject
    lateinit var settings: SettingsRepository

    private lateinit var binding: ActivityMainBinding
    private val viewModel: MainViewModel by viewModels()

    private val pickApkActivityResultLauncher = registerForSingleLaunchResult(GetContent()) { viewModel.onApkPicked(it) }
    private var appListDisplay = AppListDisplay.Pending
    private var submittedApps: List<AppInfoData>? = null
    private var holdsFullyDrawn = false
    private var hasDrawer = false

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
        initNavigation()
        initAppPicker()
        applyFilter()
        collectState(viewModel.installedApps, minActiveState = RESUMED) { if (it is InstalledApps.Failed) onInstalledAppsFailed(it) }
        collectState(viewModel.apkImport, minActiveState = RESUMED) { if (it is ApkImport.Result) onApkImportResult(it) }
        collectState(viewModel.installedApps) { renderInstalledApps(it) }
        collectState(viewModel.appLookup, minActiveState = RESUMED) { if (it is AppLookup.Result) onAppLookupResult(it) }
        savedInstanceState?.restoreSearchAndActionMode(onSearchMode = { startSearch() })
    }

    override fun getLayout(): ToolbarLayout = binding.drawerLayout

    override fun getScrollingView(): SeslScrollable = binding.appPicker

    override fun autoApplyBottomPadding(): Boolean = true

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.saveSearchAndActionMode(isSearchMode = binding.drawerLayout.isSearchMode)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        if (intent.action == ACTION_SEARCH) binding.drawerLayout.setSearchQueryFromIntent(intent)
    }

    override fun onCreateOptionsMenu(menu: Menu): Boolean {
        menuInflater.inflate(R.menu.menu_main, menu)
        if (hasDrawer) {
            menu.setGroupVisible(R.id.menu_navigation_group, false)
        } else {
            menu.findItem(R.id.commonutils_about_dest).badgeOnAppUpdate(this)
        }
        return true
    }

    override fun onOptionsItemSelected(item: MenuItem): Boolean =
        when (item.itemId) {
            R.id.menu_item_search -> {
                startSearch()
                true
            }

            else -> {
                selectNavigationItem(item) || super.onOptionsItemSelected(item)
            }
        }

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
                binding.appPicker.submitList(installedApps.apps)
            }

            InstalledApps.Loading, is InstalledApps.Failed -> {
                submittedApps = null
                binding.appPicker.submitList(emptyList())
            }
        }
        reportFullyDrawnWhenSettled()
    }

    private fun onInstalledAppsFailed(failed: InstalledApps.Failed) {
        if (failed.handled) return
        toast(commonutilsAndroidR.string.commonutils_error)
        viewModel.onInstalledAppsFailureHandled()
    }

    private fun onApkImportResult(result: ApkImport.Result) {
        val handled =
            when (result) {
                is ApkImport.Imported -> openIcon(result.applicationInfo)
                ApkImport.Invalid -> true.also { toast(R.string.error_no_valid_file_selected) }
            }
        if (handled) viewModel.onApkImportHandled(result)
    }

    private fun onAppLookupResult(result: AppLookup.Result) {
        val handled =
            when (result) {
                is AppLookup.Found -> openIcon(result.applicationInfo)
                AppLookup.NotFound -> true.also { toast(R.string.error_app_not_found) }
            }
        if (!handled) return
        viewModel.onAppLookupHandled(result)
    }

    private fun openIcon(applicationInfo: ApplicationInfo): Boolean =
        singleLaunchActivity(Intent(this, IconActivity::class.java).putExtra(KEY_APPLICATION_INFO, applicationInfo))

    private fun applyFilter(query: String = "") {
        binding.appPicker.setSearchFilter(query) {
            binding.noEntryView.updateVisibility(it <= 0, binding.appPicker)
            if (it > 0 || query.isNotEmpty()) appListDisplay = AppListDisplay.Settled
            reportFullyDrawnWhenSettled()
        }
    }

    private fun startSearch() =
        binding.drawerLayout.startSearchMode(
            onStart = {
                it.queryHint = getString(R.string.search_apps)
                it.setQuery(settings.search, false)
                it.showSoftInput()
            },
            onQuery = { query, _ ->
                applyFilter(query)
                settings.search = query
                true
            },
            onEnd = { applyFilter() },
            onBackBehavior = DISMISS,
        )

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
            R.id.commonutils_about_dest -> popOverOrStartActivity<CommonUtilsAboutActivity>()
            R.id.commonutils_about_me_dest -> popOverOrStartActivity<CommonUtilsAboutMeActivity>()
            R.id.commonutils_settings_dest -> popOverOrStartActivity<CommonUtilsSettingsActivity>()
            R.id.leaks_dest -> openLeakCanary()
            else -> return false
        }
        return true
    }

    private fun initAppPicker() {
        binding.appPicker.apply {
            appListOrder = ORDER_ASCENDING
            ViewCompat.setOnApplyWindowInsetsListener(binding.appPicker) { _, insets ->
                val bars = insets.getInsets(WindowInsetsCompat.Type.displayCutout())
                seslSetIndexTipEnabled(true, bars.top)
                insets
            }
            hideSoftInputOnScroll()
            setOnItemClickEventListener { _, appInfo -> onAppPickerItemClick(appInfo) }
        }
    }

    private fun onAppPickerItemClick(appInfo: AppInfo): Boolean {
        hideSoftInput()
        singleLaunch {
            if (viewModel.appLookup.value == AppLookup.Running) return@singleLaunch
            viewModel.onAppSelected(appInfo.packageName)
        }
        return true
    }
}
