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

package de.lemke.geticon

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import org.robolectric.Shadows.shadowOf

/** The launcher activity of the app that [registerFakeLauncherApp] registers. */
internal val FAKE_LAUNCHER_APP = ComponentName("de.lemke.commonutils.fakeapp", "de.lemke.commonutils.fakeapp.MainActivity")

/** Registers a single fake launcher app so `getInstalledAppsForPicker()` returns a non-empty result under Robolectric. */
internal fun registerFakeLauncherApp(context: Context) {
    shadowOf(context.packageManager).apply {
        addActivityIfNotPresent(FAKE_LAUNCHER_APP)
        addIntentFilterForActivity(FAKE_LAUNCHER_APP, IntentFilter(Intent.ACTION_MAIN).apply { addCategory(Intent.CATEGORY_LAUNCHER) })
    }
}
