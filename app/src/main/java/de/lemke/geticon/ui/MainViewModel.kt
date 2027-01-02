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
import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.picker.model.AppInfoData
import dagger.hilt.android.lifecycle.HiltViewModel
import de.lemke.commonutils.coroutines.runCatchingContained
import de.lemke.geticon.data.ApkImporter
import de.lemke.geticon.domain.ApkProcessResult
import de.lemke.geticon.domain.GetApplicationInfoUseCase
import de.lemke.geticon.domain.GetInstalledAppsUseCase
import de.lemke.geticon.domain.ProcessApkUseCase
import java.io.File
import javax.inject.Inject
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.getAndUpdate
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** The installed apps the picker lists. The activity reports a [Failed] load once and then marks it handled. */
sealed interface InstalledApps {
    data object Loading : InstalledApps

    data class Loaded(val apps: List<AppInfoData>) : InstalledApps

    data class Failed(val handled: Boolean = false) : InstalledApps
}

/**
 * The import of a picked APK file. The activity acts on a [Result] and then reports it handled.
 * The cached APK of an [Imported] result belongs to the screen it opens once handled; a superseded or never handled one is deleted.
 */
sealed interface ApkImport {
    sealed interface Result : ApkImport

    data object Idle : ApkImport

    data class Imported(val applicationInfo: ApplicationInfo) : Result

    data object Invalid : Result
}

/** The lookup of a picked entry of the app list. The activity acts on a [Result] and then reports it handled. */
sealed interface AppLookup {
    sealed interface Result : AppLookup

    data object Idle : AppLookup

    data object Running : AppLookup

    data class Found(
        val applicationInfo: ApplicationInfo,
        val activityName: String,
    ) : Result

    data object NotFound : Result
}

@HiltViewModel
class MainViewModel @Inject constructor(
    private val processApk: ProcessApkUseCase,
    private val getInstalledApps: GetInstalledAppsUseCase,
    private val getApplicationInfo: GetApplicationInfoUseCase,
    private val apkImporter: ApkImporter,
) : ViewModel() {
    val installedApps: StateFlow<InstalledApps>
        field = MutableStateFlow<InstalledApps>(InstalledApps.Loading)

    val apkImport: StateFlow<ApkImport>
        field = MutableStateFlow<ApkImport>(ApkImport.Idle)

    val appLookup: StateFlow<AppLookup>
        field = MutableStateFlow<AppLookup>(AppLookup.Idle)

    private var apkImportJob: Job? = null

    init {
        viewModelScope.launch { loadInstalledApps() }
    }

    override fun onCleared() {
        apkImport.value.discard()
    }

    private suspend fun loadInstalledApps() {
        runCatchingContained { installedApps.value = InstalledApps.Loaded(getInstalledApps()) }.onFailure {
            installedApps.value = InstalledApps.Failed()
        }
    }

    fun onInstalledAppsFailureHandled() {
        installedApps.update { if (it is InstalledApps.Failed) InstalledApps.Failed(handled = true) else it }
    }

    fun onAppSelected(
        packageName: String,
        activityName: String,
    ) {
        if (appLookup.value == AppLookup.Running) return
        appLookup.value = AppLookup.Running
        viewModelScope.launch {
            appLookup.value = getApplicationInfo(packageName)?.let { AppLookup.Found(it, activityName) } ?: AppLookup.NotFound
        }
    }

    fun onAppLookupHandled(result: AppLookup.Result) {
        appLookup.compareAndSet(result, AppLookup.Idle)
    }

    fun onApkPicked(uri: Uri?) {
        if (uri == null) return
        apkImportJob?.cancel()
        apkImportJob =
            viewModelScope.launch {
                val result =
                    when (val processed = processApk(uri)) {
                        is ApkProcessResult.Success -> ApkImport.Imported(processed.applicationInfo)
                        is ApkProcessResult.InvalidApk, is ApkProcessResult.Error -> ApkImport.Invalid
                    }
                apkImport.getAndUpdate { result }.discard()
            }
    }

    fun onApkImportHandled(result: ApkImport.Result) {
        apkImport.compareAndSet(result, ApkImport.Idle)
    }

    private fun ApkImport.discard() {
        if (this is ApkImport.Imported) apkImporter.discard(File(applicationInfo.sourceDir))
    }
}
