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

import android.content.Context
import android.graphics.Bitmap
import android.net.Uri
import dagger.hilt.android.qualifiers.ApplicationContext
import de.lemke.commonutils.di.IoDispatcher
import java.io.BufferedOutputStream
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.util.zip.Deflater
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import javax.inject.Inject
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.withContext

/** Boundary to the documents that hold several icons. Implementations are main-safe. */
interface IconArchives {
    /**
     * Writes the icons that [block] adds to the document [target] and returns the result of [block].
     *
     * Throws if the document cannot be written; it can hold a part of the icons then.
     */
    suspend fun <T> write(
        target: Uri,
        block: suspend (IconArchive) -> T,
    ): T
}

/** An archive that takes icons one after the other. */
interface IconArchive {
    /** Adds [bitmap] as a PNG named [fileName]. Returns false and adds nothing if it cannot be encoded. */
    suspend fun add(
        fileName: String,
        bitmap: Bitmap,
    ): Boolean
}

/** [IconArchives] that writes zip files on [ioDispatcher]. */
class ZipIconArchives @Inject constructor(
    @param:ApplicationContext private val context: Context,
    @param:IoDispatcher private val ioDispatcher: CoroutineDispatcher,
) : IconArchives {
    override suspend fun <T> write(
        target: Uri,
        block: suspend (IconArchive) -> T,
    ): T =
        withContext(ioDispatcher) {
            val stream = context.contentResolver.openOutputStream(target) ?: throw IOException("No stream for $target")
            ZipOutputStream(BufferedOutputStream(stream)).use { zip ->
                // A PNG is compressed already.
                zip.setLevel(Deflater.NO_COMPRESSION)
                block(ZipIconArchive(zip, ioDispatcher))
            }
        }
}

private class ZipIconArchive(
    private val zip: ZipOutputStream,
    private val ioDispatcher: CoroutineDispatcher,
) : IconArchive {
    /** Encodes into memory first, so that an icon that cannot be encoded leaves no half entry. */
    override suspend fun add(
        fileName: String,
        bitmap: Bitmap,
    ): Boolean =
        withContext(ioDispatcher) {
            val png = ByteArrayOutputStream()
            val isEncoded = bitmap.compress(Bitmap.CompressFormat.PNG, PNG_QUALITY, png)
            if (isEncoded) {
                zip.putNextEntry(ZipEntry(fileName))
                png.writeTo(zip)
                zip.closeEntry()
            }
            isEncoded
        }

    private companion object {
        const val PNG_QUALITY = 100
    }
}
