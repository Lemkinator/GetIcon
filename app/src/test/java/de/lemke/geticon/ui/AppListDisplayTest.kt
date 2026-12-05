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

import androidx.picker.model.AppData.GridAppDataBuilder
import androidx.picker.model.AppInfo
import io.kotest.core.spec.style.ShouldSpec
import io.kotest.matchers.shouldBe

class AppListDisplayTest :
    ShouldSpec({
        val apps = listOf(GridAppDataBuilder(AppInfo("de.lemke.example", "")).build())

        should("keep the splash while loading, before display") { InstalledApps.Loading.keepsSplash(AppListDisplay.Pending) shouldBe true }

        should("keep the splash while loading, after display") { InstalledApps.Loading.keepsSplash(AppListDisplay.Settled) shouldBe true }

        should("keep the splash for a loaded list until displayed") {
            InstalledApps.Loaded(apps).keepsSplash(AppListDisplay.Pending) shouldBe true
        }

        should("release the splash for a loaded list once displayed") {
            InstalledApps.Loaded(apps).keepsSplash(AppListDisplay.Settled) shouldBe false
        }

        should("release the splash for an empty loaded list") {
            InstalledApps.Loaded(emptyList()).keepsSplash(AppListDisplay.Pending) shouldBe false
        }

        should("release the splash for a failed load") { InstalledApps.Failed().keepsSplash(AppListDisplay.Pending) shouldBe false }
    })
