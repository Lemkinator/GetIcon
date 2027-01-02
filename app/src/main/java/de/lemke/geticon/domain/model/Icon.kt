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

/** One of the different icons of an app. [key] stands in the saved state and in the name of an exported file. */
sealed interface IconSource {
    val key: String

    /** The icon that the app ships for itself. */
    data object Original : IconSource {
        override val key = "original"
    }

    /** The icon as the phone shows it, where no icon of the app looks like it: a theme can replace it, and it can be a live one. */
    data object HomeScreen : IconSource {
        override val key = "home"
    }

    /** The version of the icon for phones with round icons. */
    data object Round : IconSource {
        override val key = "round"
    }

    /** The icon of the entry that the app list shows, where it is not the original one. It is the [number]th one of all entries. */
    data class Current(val number: Int) : IconSource {
        override val key = "icon$number"
    }

    /** The icon of another entry, which the user can choose in the app itself. It is the [number]th one of all entries. */
    data class Alternative(val number: Int) : IconSource {
        override val key = "icon$number"
    }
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
