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

import android.graphics.Bitmap
import android.net.Uri

/**
 * In-memory [IconArchives]: [entries] holds the icons of each written document. A bitmap in [notEncodable] is not added.
 * [failure] breaks each write once the block is done, as a full storage does.
 */
class FakeIconArchives : IconArchives {
    val entries = mutableMapOf<Uri, MutableMap<String, Bitmap>>()
    val notEncodable = mutableSetOf<Bitmap>()
    var failure: Exception? = null

    /** Runs before each icon is added. */
    var onAdd: suspend (fileName: String) -> Unit = {}

    override suspend fun <T> write(
        target: Uri,
        block: suspend (IconArchive) -> T,
    ): T {
        val icons = entries.getOrPut(target) { mutableMapOf() }
        val result = block(FakeIconArchive(icons))
        failure?.let { throw it }
        return result
    }

    private inner class FakeIconArchive(
        private val icons: MutableMap<String, Bitmap>,
    ) : IconArchive {
        override suspend fun add(
            fileName: String,
            bitmap: Bitmap,
        ): Boolean {
            onAdd(fileName)
            if (bitmap in notEncodable) return false
            icons[fileName] = bitmap
            return true
        }
    }
}
