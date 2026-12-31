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

package de.lemke.geticon.domain.model

/** The outline of an icon. [key] stands in the settings, [fileSuffix] in the name of an exported file. */
enum class IconShape(
    val key: String,
    val fileSuffix: String,
) {
    /** The shape this phone gives to all icons. */
    PHONE("phone", "mask"),
    CIRCLE("circle", "circle"),
    ROUNDED("rounded", "rounded"),
    SQUARE("square", "default"),
    SQUIRCLE("squircle", "squircle"),
}

data class IconStyle(
    val size: Int,
    val shape: IconShape,
    val colorEnabled: Boolean,
    val foregroundColor: Int,
    val backgroundColor: Int,
)

/** What an app icon supports: a shape needs an adaptive or tray-masked icon, a tint needs adaptive layers. */
enum class IconKind(
    val canMask: Boolean,
    val canTint: Boolean,
) {
    ADAPTIVE(canMask = true, canTint = true),
    MASKABLE(canMask = true, canTint = false),
    LEGACY(canMask = false, canTint = false),
}
