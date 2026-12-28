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

plugins {
    alias(libs.plugins.common.utils.android.app)
}

android {
    namespace = "de.lemke.geticon"
    defaultConfig {
        applicationId = "de.lemke.geticon"
        versionCode = 33
        versionName = "1.5.0"
        testInstrumentationRunner = "de.lemke.geticon.HiltTestRunner"
    }
    @Suppress("UnstableApiUsage")
    androidResources.localeFilters += listOf("en", "de")
}

dependencies {
    implementation(libs.oneui.design)
    implementation(libs.oneui.icons)
    implementation(libs.common.utils.app)
    implementation(libs.androidx.activity)
    implementation(libs.androidx.core.splashscreen)
    implementation(libs.coroutines.core)
    runtimeOnly(libs.coroutines.android)
    implementation(libs.hilt.android)
    ksp(libs.hilt.compiler)

    runtimeOnly(libs.profileinstaller)
    baselineProfile(project(":benchmarks"))
    debugImplementation(libs.leakcanary)

    testImplementation(testFixtures(libs.common.utils.app))
    testImplementation(libs.roborazzi.core)

    testFixturesImplementation(libs.hilt.android.testing)
    testFixturesImplementation(testFixtures(libs.common.utils.app))
    kspTestFixtures(libs.hilt.compiler)

    testImplementation(libs.bundles.unit.test)
    testImplementation(libs.bundles.robolectric.test)
    testImplementation(libs.hilt.android.testing)
    testImplementation(libs.konsist)
    testImplementation(libs.junit4)
    testRuntimeOnly(libs.junit.platform.launcher)
    testRuntimeOnly(libs.junit.jupiter.engine)
    testRuntimeOnly(libs.junit.vintage.engine)
    kspTest(libs.hilt.compiler)

    androidTestImplementation(testFixtures(libs.common.utils.app))
    androidTestImplementation(libs.junit4)
    androidTestImplementation(libs.bundles.android.test)
    androidTestImplementation(libs.kotest.assertions.core)
    androidTestImplementation(libs.hilt.android.testing)
    kspAndroidTest(libs.hilt.compiler)
}
