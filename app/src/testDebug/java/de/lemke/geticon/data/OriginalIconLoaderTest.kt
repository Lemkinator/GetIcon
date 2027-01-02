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
import android.content.pm.ApplicationInfo
import android.content.res.Resources
import android.graphics.Color
import android.graphics.drawable.AdaptiveIconDrawable
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.Drawable
import android.util.DisplayMetrics.DENSITY_XXXHIGH
import androidx.core.graphics.applyCanvas
import androidx.core.graphics.createBitmap
import androidx.core.graphics.drawable.toBitmap
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import de.lemke.geticon.R
import de.lemke.geticon.domain.model.IconShape
import de.lemke.geticon.domain.model.IconStyle
import io.kotest.assertions.withClue
import io.kotest.matchers.collections.shouldContain
import io.kotest.matchers.nulls.shouldNotBeNull
import io.kotest.matchers.shouldBe
import io.kotest.matchers.types.shouldBeInstanceOf
import java.io.File
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import de.lemke.commonutils.R as commonutilsR

@RunWith(AndroidJUnit4::class)
@Config(application = Application::class, sdk = [36])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class OriginalIconLoaderTest {
    private val context = ApplicationProvider.getApplicationContext<Application>()
    private val loader = OriginalIconLoader(context)

    @Test
    fun takesTheIconOfTheManifestInsteadOfTheOneThePhonePicked() {
        val applicationInfo = ApplicationInfo(context.applicationInfo).apply { icon = R.drawable.ic_splash }
        loader.icons(applicationInfo, context.resources).application.icon shouldBe commonutilsR.drawable.ic_launcher
        loadedIcon(applicationInfo)?.drawable.shouldBeInstanceOf<AdaptiveIconDrawable>()
    }

    @Test
    fun takesThePickedIconWhenNoManifestBelongsToTheApp() {
        val applicationInfo = ApplicationInfo(context.applicationInfo).apply { packageName = "com.example.icon" }
        loader.icons(applicationInfo.apply { icon = R.drawable.ic_splash }, context.resources).application shouldBe
            IconIds(R.drawable.ic_splash, round = 0)
    }

    @Test
    fun loadsNothingForAnAppWithoutIconOrWithoutResources() {
        val withoutIcon = ApplicationInfo(context.applicationInfo).apply { packageName = "com.example.icon" }
        loadedIcon(withoutIcon.apply { icon = 0 }) shouldBe null
        loadedIcon(ApplicationInfo().apply { packageName = "com.example.icon" }) shouldBe null
    }

    @Test
    fun completesShortNamesLikeThePhone() {
        val icons = LauncherIcons("com.example", APP_ICONS)
        for (name in listOf(".Main", "Short", "com.other.Main", null)) {
            icons.openComponent(name, target = null, ENTRY_ICONS)
            icons.markLauncher()
        }
        icons.icons.keys shouldBe setOf("com.example.Main", "com.example.Short", "com.other.Main")
    }

    @Test
    fun takesTheRoundIconOfTheAppForAnEntryWithoutOne() {
        val icons = ManifestIcons(APP_ICONS, mapOf("Own" to ENTRY_ICONS, "None" to IconIds(APP_ICONS.icon, round = 0)))
        icons.roundOf("Own") shouldBe ENTRY_ICONS.round
        icons.roundOf("None") shouldBe APP_ICONS.round
        icons.roundOf("Unknown") shouldBe APP_ICONS.round
    }

    @Test
    fun givesAnAliasWithoutIconThatOfItsTarget() {
        val icons = LauncherIcons("com.example", APP_ICONS)
        icons.openComponent(".Main", target = null, ENTRY_ICONS)
        icons.openComponent(".Plain", target = null, IconIds(icon = 0, round = 0))
        for ((name, target) in listOf(".Alias" to "com.example.Main", ".PlainAlias" to ".Plain", ".LostAlias" to ".Gone")) {
            icons.openComponent(name, target, IconIds(icon = 0, round = 0))
            icons.markLauncher()
        }
        icons.icons shouldBe
            mapOf("com.example.Alias" to ENTRY_ICONS, "com.example.PlainAlias" to APP_ICONS, "com.example.LostAlias" to APP_ICONS)
    }

    @Test
    fun takesOnlyTheLauncherCategoriesOfActivities() {
        iconsIn(R.xml.test_manifest_launcher_categories).launcher.keys shouldBe setOf("com.example.Main")
    }

    @Test
    fun keepsTheIconOfAnAppWithoutActivityThatAsksForLauncherEntries() {
        val icons = iconsIn(R.xml.test_manifest_without_activity)
        icons.application.icon shouldBe R.drawable.test_icon_launcher_copy
        icons.launcher shouldBe emptyMap()
    }

    private fun iconsIn(manifestId: Int): ManifestIcons =
        with(loader) { context.resources.iconsIn(context.resources.getXml(manifestId), "com.example") }.shouldNotBeNull()

    @Test
    fun readsTheTargetOfAnAliasWithoutIconFromTheManifest() {
        val ids = loader.open(context.applicationInfo).ids
        ids.launcher.keys shouldContain ENTRY_WITHOUT_ICON
        ids.of(ENTRY_WITHOUT_ICON).icon shouldBe R.drawable.test_icon_themed_inline
    }

    @Test
    fun loadsNothingForAnAppWhoseFileIsGone() {
        val gone =
            ApplicationInfo(context.applicationInfo).apply {
                sourceDir = File(context.cacheDir, "gone.apk").path
                publicSourceDir = sourceDir
            }
        loader.open(gone).ids.application shouldBe IconIds(icon = 0, round = 0)
        loadedIcon(gone) shouldBe null
    }

    @Test
    fun loadsNothingWhenTheResourcesHoldNoDrawable() {
        val resources = context.resources
        val empty =
            object : Resources(resources.assets, resources.displayMetrics, resources.configuration) {
                override fun getDrawableForDensity(
                    id: Int,
                    density: Int,
                    theme: Theme?,
                ): Drawable? = null
            }
        loader.load(empty, commonutilsR.drawable.ic_launcher) shouldBe null
    }

    @Test
    @Config(qualifiers = "hdpi")
    fun keepsTheSizeOfACenteredPictureOnALowDensity() = assertCenteredPicture()

    @Test
    @Config(sdk = [26], qualifiers = "hdpi")
    fun keepsTheSizeOfACenteredPictureOnALowDensityOnAndroid8() = assertCenteredPicture()

    @Test
    @Config(qualifiers = "420dpi")
    fun keepsTheSizeOfACenteredPictureOnAHighDensity() = assertCenteredPicture()

    /** The picture is 54 dp wide in the middle of the visible 72 dp, so it goes from 9 to 63. */
    private fun assertCenteredPicture() {
        mapOf(
            "bitmap" to R.drawable.test_icon_centered_bitmap,
            "layer-list" to R.drawable.test_icon_centered_item,
        ).forEach { (name, iconId) ->
            withClue(name) {
                val icon = loaded(iconId)
                val artwork = layeredArtworkOf(icon.drawable as AdaptiveIconDrawable, icon.themedLayer, icon.density)
                val style = IconStyle(ICON_SIZE, IconShape.SQUARE, colorEnabled = false, foregroundColor = 0, backgroundColor = 0)
                val bitmap = createBitmap(ICON_SIZE, ICON_SIZE).applyCanvas { artwork.draw(this, style) }
                listOf(LEFT_OF_PICTURE, PICTURE_START, MIDDLE, PICTURE_END, RIGHT_OF_PICTURE).map { bitmap.getPixel(it, MIDDLE) } shouldBe
                    listOf(Color.WHITE, Color.BLUE, Color.BLUE, Color.BLUE, Color.WHITE)
            }
        }
    }

    private fun loadedIcon(applicationInfo: ApplicationInfo): LoadedIcon? = loader.open(applicationInfo).run { load(ids.application.icon) }

    private fun loaded(iconId: Int): LoadedIcon {
        val applicationInfo = ApplicationInfo(context.applicationInfo).apply { packageName = "com.example.icon" }
        return loadedIcon(applicationInfo.apply { icon = iconId }).shouldNotBeNull()
    }

    @Test
    fun readsAnotherApkOnTheHighestDensity() = assertAnotherApk()

    @Test
    @Config(sdk = [30])
    fun readsAnotherApkOnTheHighestDensityBelowAndroid12() = assertAnotherApk()

    private fun assertAnotherApk() {
        val apk = File(context.applicationInfo.sourceDir).copyTo(File(context.cacheDir, "other.apk"))
        val applicationInfo =
            ApplicationInfo(context.applicationInfo).apply {
                sourceDir = apk.path
                publicSourceDir = apk.path
            }
        loader.resourcesOf(applicationInfo).displayMetrics.densityDpi shouldBe DENSITY_XXXHIGH
        val icon = loadedIcon(applicationInfo).shouldNotBeNull()
        icon.drawable.shouldBeInstanceOf<AdaptiveIconDrawable>()
        icon.density shouldBe HIGHEST_DENSITY
    }

    @Test
    fun loadsAPictureWithoutThemedLayer() = assertPictureWithoutThemedLayer()

    @Test
    @Config(sdk = [32])
    fun loadsAPictureWithoutThemedLayerBelowAndroid13() = assertPictureWithoutThemedLayer()

    private fun assertPictureWithoutThemedLayer() {
        val icon = loader.load(context.resources, android.R.drawable.ic_menu_add).shouldNotBeNull()
        icon.drawable.shouldBeInstanceOf<BitmapDrawable>()
        icon.themedLayer shouldBe null
    }

    @Test
    fun readsTheThemedLayer() = assertThemedLayers()

    @Test
    @Config(sdk = [32])
    fun readsTheThemedLayerBelowAndroid13() = assertThemedLayers()

    @Test
    @Config(sdk = [26])
    fun readsTheThemedLayerOnAndroid8() = assertThemedLayers()

    private fun assertThemedLayers() {
        mapOf(
            "reference" to R.drawable.test_icon_themed_reference,
            "inline" to R.drawable.test_icon_themed_inline,
        ).forEach { (name, iconId) ->
            withClue(name) {
                val layer =
                    loader
                        .load(context.resources, iconId)
                        ?.themedLayer
                        .shouldNotBeNull()
                        .toBitmap(SIZE, SIZE)
                layer.getPixel(SIZE / 2, SIZE / 2) shouldBe Color.BLACK
                layer.getPixel(0, SIZE / 2) shouldBe Color.TRANSPARENT
            }
        }
    }

    @Test
    @Config(sdk = [32])
    fun keepsAnIconWhoseThemedLayerIsMissingOrBroken() {
        listOf(R.drawable.test_icon_without_themed_layer, R.drawable.test_icon_themed_empty).forEach { iconId ->
            val icon = loader.load(context.resources, iconId).shouldNotBeNull()
            icon.drawable.shouldBeInstanceOf<AdaptiveIconDrawable>()
            icon.themedLayer shouldBe null
        }
    }

    private companion object {
        val APP_ICONS = IconIds(icon = 1, round = 2)
        val ENTRY_ICONS = IconIds(icon = 3, round = 4)
        const val ENTRY_WITHOUT_ICON = "de.lemke.geticon.TestEntryWithoutIcon"
        const val SIZE = 100
        const val HIGHEST_DENSITY = 4f
        const val ICON_SIZE = 72
        const val LEFT_OF_PICTURE = 4
        const val PICTURE_START = 12
        const val MIDDLE = 36
        const val PICTURE_END = 60
        const val RIGHT_OF_PICTURE = 68
    }
}
