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

/** Where the picture of an icon comes from. */
enum class IconSource {
    /** The icon the app ships, in its best quality. */
    ORIGINAL,

    /** The icon as this phone shows it, for example with a theme. */
    HOME_SCREEN,
}

/** How a colored icon gets its one-color mark. */
enum class IconLook {
    /** The mark that fits the icon best. */
    AUTOMATIC,

    /** What differs from the ground of the icon. */
    CONTRAST,

    /** The bright or dark parts of the icon. */
    BRIGHTNESS,
}

/** An icon without the chosen [look] takes [IconLook.AUTOMATIC]. */
data class IconStyle(
    val size: Int,
    val shape: IconShape,
    val colorEnabled: Boolean,
    val foregroundColor: Int,
    val backgroundColor: Int,
    val look: IconLook = IconLook.AUTOMATIC,
) {
    /** This style in a shape that this phone offers: a shape outside of [shapes] becomes the shape of the phone. */
    fun offeredIn(shapes: List<IconShape>): IconStyle = if (shape in shapes) this else copy(shape = IconShape.PHONE)
}
