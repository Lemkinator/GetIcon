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

package de.lemke.geticon.data

import android.app.Application
import android.content.Context
import android.content.pm.PackageInfo
import androidx.test.core.app.ApplicationProvider
import de.lemke.commonutils.PausableDispatcher
import de.lemke.geticon.FAKE_LAUNCHER_APP
import de.lemke.geticon.registerFakeLauncherApp
import io.kotest.matchers.booleans.shouldBeFalse
import io.kotest.matchers.booleans.shouldBeTrue
import io.kotest.matchers.collections.shouldContain
import io.kotest.matchers.shouldBe
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [36])
class DefaultPackageLookupTest {
    private val context: Context get() = ApplicationProvider.getApplicationContext()

    @Before
    fun installPackages() {
        shadowOf(context.packageManager).installPackage(PackageInfo().also { it.packageName = INSTALLED_PACKAGE })
        registerFakeLauncherApp(context)
    }

    @Test
    fun `installedApps enumerates packages on the injected IO dispatcher`() =
        runTest {
            val io = PausableDispatcher(StandardTestDispatcher(testScheduler)).apply { pause() }
            val apps = async { DefaultPackageLookup(context, io).installedApps() }
            runCurrent()

            apps.isCompleted.shouldBeFalse()
            io.resume()
            runCurrent()
            apps.isCompleted.shouldBeTrue()
            apps.await().map { it.packageName } shouldContain FAKE_LAUNCHER_APP.packageName
        }

    @Test
    fun `applicationInfo returns the ApplicationInfo of an installed package on API 33+`() =
        runTest {
            unconfinedLookup().applicationInfo(INSTALLED_PACKAGE)?.packageName shouldBe INSTALLED_PACKAGE
        }

    @Test
    fun `applicationInfo returns null for a missing package on API 33+`() =
        runTest {
            unconfinedLookup().applicationInfo(MISSING_PACKAGE) shouldBe null
        }

    @Config(sdk = [32])
    @Test
    fun `applicationInfo returns the ApplicationInfo of an installed package below API 33`() =
        runTest {
            unconfinedLookup().applicationInfo(INSTALLED_PACKAGE)?.packageName shouldBe INSTALLED_PACKAGE
        }

    @Config(sdk = [32])
    @Test
    fun `applicationInfo returns null for a missing package below API 33`() =
        runTest {
            unconfinedLookup().applicationInfo(MISSING_PACKAGE) shouldBe null
        }

    @Test
    fun `applicationInfo looks the package up on the injected IO dispatcher`() =
        runTest {
            val io = PausableDispatcher(StandardTestDispatcher(testScheduler)).apply { pause() }
            val lookup = async { DefaultPackageLookup(context, io).applicationInfo(INSTALLED_PACKAGE) }
            runCurrent()

            lookup.isCompleted.shouldBeFalse()
            io.resume()
            runCurrent()
            lookup.isCompleted.shouldBeTrue()
            lookup.await()?.packageName shouldBe INSTALLED_PACKAGE
        }

    private fun TestScope.unconfinedLookup() = DefaultPackageLookup(context, UnconfinedTestDispatcher(testScheduler))

    private companion object {
        const val INSTALLED_PACKAGE = "com.example.installed"
        const val MISSING_PACKAGE = "com.example.missing"
    }
}
