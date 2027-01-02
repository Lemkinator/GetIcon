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
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.Drawable
import android.graphics.drawable.InsetDrawable
import android.graphics.drawable.LayerDrawable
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
import io.kotest.matchers.collections.shouldContain
import io.kotest.matchers.shouldBe
import io.kotest.matchers.shouldNotBe
import java.io.File
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * The debug app has seven entries: its own, two with the same blue picture, of which one has a round icon, one with a broken icon, one
 * with a copy of the original icon, one without an icon whose target has the blue picture, and the one of LeakCanary.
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

    private suspend fun AppIcon.different(): List<IconSource> = pictures(SMALL_SIZE).toList().map { it.first }

    private fun entry(activityName: String) = IconSource.Current(numberOf(activityName))

    private fun numberOf(activityName: String): Int {
        val ids = OriginalIconLoader(context).open(app).ids
        return ids.numbers.getValue(ids.of(activityName).icon)
    }

    @Test
    fun startsWithTheSharpIconOfTheEntry() =
        runTest {
            showOnPhone(ENTRY, original(R.drawable.test_icon_themed_reference))
            val icon = renderer.load(app, ENTRY)
            icon.sources.first() shouldBe entry(ENTRY)
            icon.centerColor(entry(ENTRY)) shouldBe BLUE
            icon.different().filterNot { it is Alternative } shouldBe listOf(entry(ENTRY), Original, Round)
            icon.render(Original, style).sameAs(renderer.load(app, "").render(Original, style)) shouldBe true
        }

    @Test
    fun startsWithTheOriginalWhenOnlyThePhoneShowsAnotherPicture() =
        runTest {
            showOnPhone(MAIN_ENTRY, ColorDrawable(Color.GREEN))
            val icon = renderer.load(app, MAIN_ENTRY)
            icon.different().take(2) shouldBe listOf(Original, HomeScreen)
            icon.centerColor(HomeScreen) shouldBe Color.GREEN
        }

    @Test
    fun namesTheIconOfTheEntryApartFromThePictureOfATheme() =
        runTest {
            showOnPhone(ENTRY, ColorDrawable(Color.GREEN))
            val icon = renderer.load(app, ENTRY)
            icon.different().filterNot { it is Alternative } shouldBe listOf(entry(ENTRY), Original, Round, HomeScreen)
            icon.centerColor(entry(ENTRY)) shouldBe BLUE
            icon.centerColor(HomeScreen) shouldBe Color.GREEN
        }

    @Test
    fun keepsTheSharpRoundIconOnAPhoneWithRoundIcons() =
        runTest {
            showOnPhone(ENTRY, original(R.drawable.test_icon_centered_bitmap))
            val icon = renderer.load(app, ENTRY)
            icon.different().filterNot { it is Alternative } shouldBe listOf(entry(ENTRY), Original, Round)
            icon.render(Round, style).getPixel(1, SIZE / 2) shouldBe Color.WHITE
        }

    @Test
    fun offersTheOtherEntriesWithoutThoseThatLookTheSame() =
        runTest {
            val icon = renderer.load(app, MAIN_ENTRY)
            val pictures = icon.pictures(SMALL_SIZE).toList()
            icon.hasSeveral() shouldBe true
            pictures.size shouldBe DIFFERENT_PICTURES
            pictures.first().first shouldBe Original
            pictures.map { it.second.width } shouldBe List(DIFFERENT_PICTURES) { SMALL_SIZE }
            val blue = pictures.single { it.second.centerPixel() == BLUE }.first
            val other = pictures.last { it.first != blue }.first
            icon.centerColor(blue) shouldBe BLUE
            icon.centerColor(blue) shouldBe BLUE
            icon.centerColor(other) shouldNotBe BLUE
        }

    @Test
    fun loadsOnlyTheIconOfTheEntryForSeveralApps() =
        runTest {
            val icon = renderer.load(app, ENTRY, withOthers = false)
            icon.sources shouldBe listOf(entry(ENTRY))
            icon.hasSeveral() shouldBe false
            icon.centerColor(entry(ENTRY)) shouldBe BLUE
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
            val icon = renderer.load(imported, "")
            icon.sources.first() shouldBe Original
            icon.sources.drop(1).all { it is Alternative } shouldBe true
            icon.sources shouldContain Alternative(numberOf(ENTRY))
        }

    @Test
    fun startsWithTheOriginalForAnEntryWithABrokenIcon() =
        runTest {
            val icon = renderer.load(app, BROKEN_ENTRY)
            icon.sources.first() shouldBe Original
            icon.render(Original, style).sameAs(renderer.load(app, "").render(Original, style)) shouldBe true
        }

    @Test
    fun startsWithTheIconThatDrawsWhenTheOtherOneFails() {
        defaultSource(failing = setOf(ENTRY_ICON)) shouldBe Original
        defaultSource(failing = setOf(APP_ICON)) shouldBe IconSource.Current(1)
        defaultSource(failing = setOf(APP_ICON, ENTRY_ICON)) shouldBe null
        defaultSource(failing = emptySet()) shouldBe IconSource.Current(1)
    }

    private fun defaultSource(failing: Set<Int>): IconSource? {
        val ids = ManifestIcons(IconIds(APP_ICON, round = 0), mapOf(ENTRY to IconIds(ENTRY_ICON, round = 0)))
        val originals =
            OriginalIcons(ids) { id ->
                val picture =
                    if (id in
                        failing
                    ) {
                        FailingDrawable(largestSide = 0)
                    } else {
                        ColorDrawable(if (id == APP_ICON) Color.RED else BLUE)
                    }
                LoadedIcon(picture, density = 4f)
            }
        return renderer.defaultIcon(originals, ENTRY)?.first
    }

    @Test
    fun offersTheRoundIconOfTheAppForAnEntryWithoutOne() =
        runTest {
            roundIcon(appRound = Color.BLUE, entryRound = 0) shouldBe Color.BLUE
            roundIcon(appRound = Color.BLUE, entryRound = Color.GREEN) shouldBe Color.GREEN
            roundIcon(appRound = Color.RED, entryRound = 0) shouldBe null
            roundIcon(appRound = 0, entryRound = 0) shouldBe null
        }

    /** The color of the round icon in the row of an app with a red icon that its entry repeats; each color is the ID of its icon. */
    private suspend fun roundIcon(
        appRound: Int,
        entryRound: Int,
    ): Int? {
        val ids = ManifestIcons(IconIds(Color.RED, appRound), mapOf(ENTRY to IconIds(Color.RED, entryRound)))
        val originals = OriginalIcons(ids) { color -> LoadedIcon(ColorDrawable(color), density = 4f) }
        val others = renderer.otherIcons(originals, ENTRY, Original, loadPhoneArtwork = null)
        val icon = iconOf(FlatArtwork(ColorDrawable(Color.RED)), others)
        return if (Round in icon.different()) icon.centerColor(Round) else null
    }

    @Test
    fun namesAnEntryWithACopyOfTheOriginalAsTheOriginal() =
        runTest {
            val icon = renderer.load(app, COPY_ENTRY)
            icon.sources.first() shouldBe Original
        }

    @Test
    fun keepsAnIconThatDiffersFromAnotherOriginalOneByASmallBadge() =
        runTest {
            val plain = FlatArtwork(ColorDrawable(Color.RED))
            val badged = { FlatArtwork(LayerDrawable(arrayOf(ColorDrawable(Color.RED), badge()))) }
            iconOf(plain, Alternative(1) to badged).different() shouldBe listOf(Original, Alternative(1))
            iconOf(plain, HomeScreen to badged).different() shouldBe listOf(Original)
            iconOf(plain, HomeScreen to { FlatArtwork(ColorDrawable(Color.BLUE)) }, Alternative(1) to badged).different() shouldBe
                listOf(Original, HomeScreen, Alternative(1))
        }

    /** A white square over about 2 % of the icon. */
    private fun badge() = InsetDrawable(ColorDrawable(Color.WHITE), BADGE_START, BADGE_START, BADGE_END, BADGE_END)

    @Test
    fun skipsAnIconThatDoesNotLoadOrDraw() =
        runTest {
            val icon =
                iconOf(
                    FlatArtwork(ColorDrawable(Color.RED)),
                    Alternative(1) to { null },
                    Alternative(2) to { FlatArtwork(FailingDrawable(largestSide = 0)) },
                    Alternative(3) to { FlatArtwork(FailingDrawable(largestSide = LARGE_SIZE - 1)) },
                    LAST to { FlatArtwork(ColorDrawable(Color.BLUE)) },
                )
            icon.pictures(LARGE_SIZE).toList().map { it.first } shouldBe listOf(Original, LAST)
            shouldThrow<IllegalStateException> { icon.render(Alternative(1), style) }
        }

    private fun iconOf(
        original: IconArtwork,
        vararg others: Pair<IconSource, () -> IconArtwork?>,
    ) = iconOf(original, mapOf(*others))

    private fun iconOf(
        original: IconArtwork,
        others: Map<IconSource, () -> IconArtwork?>,
    ) = DefaultAppIcon(Original to original, SIZE, isPlaceholder = false, UnconfinedTestDispatcher(), others)

    /** Runs out of memory on a canvas that is wider than [largestSide]. */
    private class FailingDrawable(private val largestSide: Int) : ColorDrawable(Color.GREEN) {
        override fun draw(canvas: Canvas) {
            if (canvas.width > largestSide) throw OutOfMemoryError("test")
            super.draw(canvas)
        }
    }

    private companion object {
        const val DIFFERENT_PICTURES = 3
        const val APP_ICON = 1
        const val ENTRY_ICON = 2
        const val SIZE = 64
        val LAST = Alternative(number = 4)
        const val SMALL_SIZE = 48
        const val LARGE_SIZE = 512
        const val BADGE_START = 0.2f
        const val BADGE_END = 0.66f
        const val MAIN_ENTRY = "de.lemke.geticon.ui.MainActivity"
        const val BLUE = 0xFF0099CC.toInt()
        const val ENTRY = "de.lemke.geticon.TestEntry"
        const val BROKEN_ENTRY = "de.lemke.geticon.TestEntryWithABrokenIcon"
        const val COPY_ENTRY = "de.lemke.geticon.TestEntryWithACopyOfTheOriginal"
    }
}
