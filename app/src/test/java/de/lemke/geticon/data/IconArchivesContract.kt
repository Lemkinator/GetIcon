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
import android.content.ContentProvider
import android.content.ContentValues
import android.content.Context
import android.content.res.AssetFileDescriptor
import android.database.Cursor
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.net.Uri
import androidx.core.graphics.createBitmap
import androidx.core.net.toUri
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.matchers.shouldBe
import io.mockk.every
import io.mockk.mockk
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.util.zip.ZipInputStream
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.TestCoroutineScheduler
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** Behaviour every [IconArchives] shares, so [FakeIconArchives] stays true to [ZipIconArchives]. */
abstract class IconArchivesContract {
    abstract fun createArchives(scheduler: TestCoroutineScheduler): IconArchives

    /** The icons in the document [TARGET] by file name, in the order they were added. */
    abstract fun writtenIcons(): Map<String, Bitmap>

    @Test
    fun `an added icon stands in the document under its name`() =
        runTest {
            val result =
                createArchives(testScheduler).write(TARGET) { archive ->
                    archive.add("com.a_mask.png", square(16, Color.RED)) shouldBe true
                    archive.add("com.b_mask.png", square(8, Color.BLUE)) shouldBe true
                    "done"
                }
            result shouldBe "done"
            val icons = writtenIcons()
            icons.keys.toList() shouldBe listOf("com.a_mask.png", "com.b_mask.png")
            val icon = icons.getValue("com.a_mask.png")
            icon.width shouldBe 16
            icon.height shouldBe 16
            icon.getPixel(8, 8) shouldBe Color.RED
        }

    @Test
    fun `a failure of the block reaches the caller`() =
        runTest {
            val archives = createArchives(testScheduler)
            shouldThrow<IllegalStateException> { archives.write(TARGET) { error("stopped") } }.message shouldBe "stopped"
        }

    protected fun square(
        side: Int,
        color: Int,
    ): Bitmap = createBitmap(side, side).apply { eraseColor(color) }

    protected companion object {
        val TARGET: Uri = "content://test/zip".toUri()
    }
}

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(AndroidJUnit4::class)
@Config(application = Application::class, sdk = [36])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class ZipIconArchivesTest : IconArchivesContract() {
    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val document = ByteArrayOutputStream()

    override fun createArchives(scheduler: TestCoroutineScheduler): IconArchives {
        shadowOf(context.contentResolver).registerOutputStream(TARGET, document)
        return ZipIconArchives(context, UnconfinedTestDispatcher(scheduler))
    }

    override fun writtenIcons(): Map<String, Bitmap> =
        ZipInputStream(ByteArrayInputStream(document.toByteArray())).use { zip ->
            generateSequence { zip.nextEntry }.associate { entry ->
                val png = zip.readBytes()
                entry.name to BitmapFactory.decodeByteArray(png, 0, png.size)
            }
        }

    @Test
    fun `an icon that cannot be encoded adds nothing`() =
        runTest {
            val broken = mockk<Bitmap> { every { compress(any(), any(), any()) } returns false }
            createArchives(testScheduler).write(TARGET) { it.add("com.a_mask.png", broken) } shouldBe false
            writtenIcons() shouldBe emptyMap()
        }

    @Test
    fun `a document without a stream throws`() =
        runTest {
            val archives = ZipIconArchives(context, UnconfinedTestDispatcher(testScheduler))
            Robolectric.buildContentProvider(ProviderWithoutFiles::class.java).create("test")
            shouldThrow<IOException> { archives.write(TARGET) { it.add("com.a_mask.png", square(16, Color.RED)) } }.message shouldBe
                "No stream for content://test/zip"
        }
}

/** Opens no document, as a provider does whose process died. */
internal class ProviderWithoutFiles : ContentProvider() {
    override fun onCreate(): Boolean = true

    override fun openAssetFile(
        uri: Uri,
        mode: String,
    ): AssetFileDescriptor? = null

    override fun query(
        uri: Uri,
        projection: Array<String>?,
        selection: String?,
        selectionArgs: Array<String>?,
        sortOrder: String?,
    ): Cursor? = null

    override fun getType(uri: Uri): String? = null

    override fun insert(
        uri: Uri,
        values: ContentValues?,
    ): Uri? = null

    override fun delete(
        uri: Uri,
        selection: String?,
        selectionArgs: Array<String>?,
    ): Int = 0

    override fun update(
        uri: Uri,
        values: ContentValues?,
        selection: String?,
        selectionArgs: Array<String>?,
    ): Int = 0
}

@RunWith(AndroidJUnit4::class)
@Config(application = Application::class, sdk = [36])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class FakeIconArchivesContractTest : IconArchivesContract() {
    private val archives = FakeIconArchives()

    override fun createArchives(scheduler: TestCoroutineScheduler): IconArchives = archives

    override fun writtenIcons(): Map<String, Bitmap> = archives.entries.getValue(TARGET)
}
