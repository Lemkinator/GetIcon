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

package de.lemke.geticon.benchmarks

import androidx.benchmark.macro.MacrobenchmarkScope
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.By
import androidx.test.uiautomator.BySelector
import androidx.test.uiautomator.Direction
import androidx.test.uiautomator.UiDevice
import androidx.test.uiautomator.UiObject2
import androidx.test.uiautomator.Until
import java.io.File

const val PACKAGE_NAME = "de.lemke.geticon"
const val TIMEOUT_MS = 5_000L
val APP_LIST_ITEM: BySelector = By.res(PACKAGE_NAME, "appPicker").hasDescendant(By.clazz("android.widget.TextView"))
private const val GESTURE_MARGIN_DIVISOR = 5
private const val MAX_NAME_PART = 60
private val PATH_ILLEGAL = Regex("[^A-Za-z0-9._-]+")
private const val ADDITIONAL_OUTPUT_DIR_ARG = "additionalTestOutputDir"

// common-utils' SESL forks clash with this module's AOSP AndroidX.
const val EXTRA_SKIP_ONBOARDING = "commonUtilsSkipOnboarding"

fun MacrobenchmarkScope.startActivityAndSkipOnboarding() = startActivityAndWait { it.putExtra(EXTRA_SKIP_ONBOARDING, true) }

fun UiDevice.flingElementDownUp(element: UiObject2) {
    element.setGestureMargin(displayWidth / GESTURE_MARGIN_DIVISOR)
    element.fling(Direction.DOWN)
    waitForIdle()
    element.fling(Direction.UP)
}

fun UiDevice.waitAndFindObject(
    selector: BySelector,
    timeout: Long,
): UiObject2 =
    checkNotNull(wait(Until.findObject(selector), timeout)) {
        "Element not found on screen in ${timeout}ms (selector=$selector)\n${dumpWindowHierarchyReport(selector)}"
    }

private fun UiDevice.dumpWindowHierarchyReport(selector: BySelector): String =
    runCatching {
        val dir =
            requireNotNull(InstrumentationRegistry.getArguments().getString(ADDITIONAL_OUTPUT_DIR_ARG)) {
                "instrumentation argument $ADDITIONAL_OUTPUT_DIR_ARG is missing"
            }
        val selectorPart = selector.toString().replace(PATH_ILLEGAL, "_").take(MAX_NAME_PART)
        val name = "window-hierarchy-${System.currentTimeMillis()}-$selectorPart.xml"
        File(dir).also { it.mkdirs() }.resolve(name).also { dumpWindowHierarchy(it) }
    }.fold(
        onSuccess = { "Window hierarchy written to ${it.absolutePath}" },
        onFailure = { "No window hierarchy written: $it" },
    )
