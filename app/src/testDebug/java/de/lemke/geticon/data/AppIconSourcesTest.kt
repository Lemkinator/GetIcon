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
import android.content.ComponentName
import android.content.pm.ApplicationInfo
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.Drawable
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import de.lemke.geticon.R
import de.lemke.geticon.domain.model.IconShape
import de.lemke.geticon.domain.model.IconSource
import de.lemke.geticon.domain.model.IconSource.Alternative
import de.lemke.geticon.domain.model.IconSource.HomeScreen
import de.lemke.geticon.domain.model.IconSource.Original
import de.lemke.geticon.domain.model.IconSource.Round
import de.lemke.geticon.domain.model.IconStyle
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.matchers.shouldBe
import io.kotest.matchers.shouldNotBe
import java.io.File
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * The debug app has five entries: its own, two with the same blue picture, of which one has a round icon, one with a broken icon and
 * the one of LeakCanary.
 */
@RunWith(AndroidJUnit4::class)
@Config(application = Application::class, sdk = [36])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class AppIconSourcesTest {
    private val context = ApplicationProvider.getApplicationContext<Application>()
    private val app: ApplicationInfo = context.applicationInfo
    private val renderer =
        DefaultIconRenderer(context, OriginalIconLoader(context), DefaultApkImporter(context), UnconfinedTestDispatcher())
    private val style =
        IconStyle(SIZE, IconShape.SQUARE, colorEnabled = false, foregroundColor = Color.GREEN, backgroundColor = Color.YELLOW)

    private suspend fun AppIcon.centerColor(source: IconSource): Int = render(source, style).centerPixel()

    private fun Bitmap.centerPixel(): Int = getPixel(width / 2, height / 2)

    private fun showOnPhone(
        activityName: String,
        icon: Drawable,
    ) = shadowOf(context.packageManager).addActivityIcon(ComponentName(context, activityName), icon)

    private fun original(iconId: Int): Drawable = checkNotNull(context.getDrawable(iconId))

    @Test
    fun startsWithTheIconOfTheEntryThatTheAppListShows() =
        runTest {
            showOnPhone(ENTRY, original(R.drawable.test_icon_themed_reference))
            val icon = renderer.load(app, ENTRY)
            icon.sources.filterNot { it is Alternative } shouldBe listOf(HomeScreen, Original, Round)
            icon.centerColor(HomeScreen) shouldBe BLUE
            icon.render(Original, style).sameAs(renderer.load(app, "").render(Original, style)) shouldBe true
            icon.sharpUpTo(HomeScreen, style) shouldBe null
        }

    @Test
    fun offersTheOtherEntriesWithoutThoseThatLookTheSame() =
        runTest {
            val icon = renderer.load(app, MAIN_ENTRY)
            icon.sources shouldBe ALL_ENTRIES
            val pictures = icon.pictures(SMALL_SIZE)
            pictures.size shouldBe DIFFERENT_PICTURES
            pictures.keys.first() shouldBe Original
            pictures.values.map { it.width } shouldBe List(DIFFERENT_PICTURES) { SMALL_SIZE }
            pictures.values.map { it.centerPixel() }.count { it == BLUE } shouldBe 1
            val blue = pictures.entries.single { it.value.centerPixel() == BLUE }.key
            val other = pictures.keys.last { it != blue }
            icon.centerColor(blue) shouldBe BLUE
            icon.centerColor(blue) shouldBe BLUE
            icon.centerColor(other) shouldNotBe BLUE
        }

    @Test
    fun showsTheIconOfThePhoneWhenTheAppDoesNotHoldItAndStillOffersThatOfTheEntry() =
        runTest {
            showOnPhone(ENTRY, ColorDrawable(Color.GREEN))
            val icon = renderer.load(app, ENTRY)
            icon.sources.filterNot { it is Alternative } shouldBe listOf(HomeScreen, Original, Round)
            icon.centerColor(HomeScreen) shouldBe Color.GREEN
            icon
                .pictures(SMALL_SIZE)
                .values
                .map { it.centerPixel() }
                .count { it == BLUE } shouldBe 1
        }

    @Test
    fun takesTheRoundIconInItsBestQualityWhenThePhoneShowsRoundIcons() =
        runTest {
            showOnPhone(ENTRY, original(R.drawable.test_icon_centered_bitmap))
            val icon = renderer.load(app, ENTRY)
            icon.sources.take(2) shouldBe listOf(HomeScreen, Original)
            icon.sources.none { it == Round } shouldBe true
            icon.render(HomeScreen, style).getPixel(1, SIZE / 2) shouldBe Color.WHITE
        }

    @Test
    fun loadsOnlyTheIconOfTheAppListForSeveralApps() =
        runTest {
            showOnPhone(ENTRY, original(R.drawable.test_icon_themed_reference))
            val icon = renderer.load(app, ENTRY, withOthers = false)
            icon.sources shouldBe listOf(HomeScreen)
            icon.centerColor(HomeScreen) shouldBe BLUE
        }

    @Test
    fun offersTheEntriesOfAnImportedAPKAfterItsOriginalIcon() =
        runTest {
            val apk = File(app.sourceDir).copyTo(File(context.cacheDir, "imported.apk"))
            val imported =
                ApplicationInfo(app).apply {
                    sourceDir = apk.path
                    publicSourceDir = apk.path
                }
            renderer.load(imported, "").sources shouldBe ALL_ENTRIES
        }

    @Test
    fun leavesOutAnEntryWhoseIconDoesNotLoad() =
        runTest {
            val original = FlatArtwork(ColorDrawable(Color.RED))
            val alternatives = mapOf<IconSource, () -> IconArtwork?>(Alternative(1) to { null })
            val icon = DefaultAppIcon(mapOf(Original to original), SIZE, isPlaceholder = false, UnconfinedTestDispatcher(), alternatives)
            icon.pictures(SMALL_SIZE).keys shouldBe setOf(Original)
            shouldThrow<IllegalStateException> { icon.render(Alternative(1), style) }
        }

    private companion object {
        const val SWITCHED_OFF_ENTRIES = 4
        const val DIFFERENT_PICTURES = 3
        const val SIZE = 64
        const val SMALL_SIZE = 48
        val ALL_ENTRIES = listOf(Original) + List(SWITCHED_OFF_ENTRIES) { Alternative(it + 1) }
        const val MAIN_ENTRY = "de.lemke.geticon.ui.MainActivity"
        const val BLUE = 0xFF0099CC.toInt()
        const val ENTRY = "de.lemke.geticon.TestEntry"
    }
}
