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

import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.content.res.ColorStateList
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RadialGradient
import android.graphics.Shader.TileMode.CLAMP
import android.graphics.drawable.AdaptiveIconDrawable
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.Drawable
import android.graphics.drawable.InsetDrawable
import android.graphics.drawable.LayerDrawable
import android.graphics.drawable.ShapeDrawable
import android.graphics.drawable.StateListDrawable
import android.graphics.drawable.shapes.OvalShape
import android.view.Gravity
import androidx.appcompat.content.res.AppCompatResources
import androidx.core.graphics.applyCanvas
import androidx.core.graphics.createBitmap
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import de.lemke.geticon.App
import de.lemke.geticon.domain.model.IconLook
import de.lemke.geticon.domain.model.IconLook.AUTOMATIC
import de.lemke.geticon.domain.model.IconLook.BRIGHTNESS
import de.lemke.geticon.domain.model.IconLook.CONTRAST
import de.lemke.geticon.domain.model.IconShape
import de.lemke.geticon.domain.model.IconSource
import de.lemke.geticon.domain.model.IconSource.HomeScreen
import de.lemke.geticon.domain.model.IconSource.Original
import de.lemke.geticon.domain.model.IconStyle
import io.kotest.assertions.withClue
import io.kotest.matchers.ints.shouldBeInRange
import io.kotest.matchers.nulls.shouldNotBeNull
import io.kotest.matchers.shouldBe
import io.kotest.matchers.types.shouldBeInstanceOf
import io.kotest.matchers.types.shouldNotBeInstanceOf
import io.mockk.every
import io.mockk.mockkStatic
import io.mockk.unmockkStatic
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.concurrent.Executors
import kotlin.math.roundToInt
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import dev.oneuiproject.oneui.R as ouiR

@RunWith(AndroidJUnit4::class)
@Config(application = App::class, sdk = [36])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class DefaultIconRendererTest {
    private val executor = Executors.newFixedThreadPool(2)
    private lateinit var renderer: DefaultIconRenderer

    @Before
    fun setUp() {
        val app = ApplicationProvider.getApplicationContext<App>()
        renderer = DefaultIconRenderer(app, OriginalIconLoader(app), DefaultApkImporter(app), executor.asCoroutineDispatcher())
    }

    @After
    fun tearDown() {
        executor.shutdown()
    }

    @Test
    fun `renders the installed app icon at the requested size`() {
        val context = ApplicationProvider.getApplicationContext<App>()
        val result = renderer.render(context.packageManager.getApplicationInfo(context.packageName, 0), plain(size = 256))
        result.bitmap.width shouldBe 256
        result.bitmap.height shouldBe 256
        result.isPlaceholder shouldBe false
    }

    @Test
    fun `labels the installed app by its label resource`() {
        val context = ApplicationProvider.getApplicationContext<App>()
        renderer.label(context.packageManager.getApplicationInfo(context.packageName, 0)) shouldBe "Get Icon (Debug)"
    }

    @Test
    fun `labels an app without label resource by its package name`() {
        renderer.label(app { ColorDrawable(Color.RED) }) shouldBe "com.example.icon"
    }

    @Test
    fun `draws both adaptive layers unclipped without mask and color`() {
        val result = renderer.render(app { AdaptiveIconDrawable(ColorDrawable(Color.RED), ColorDrawable(Color.BLUE)) }, plain())
        result.isPlaceholder shouldBe false
        result.bitmap.centerPixel() shouldBe Color.BLUE
        result.bitmap.getPixel(0, 0) shouldBe Color.BLUE
    }

    @Test
    fun `clips an adaptive icon to the icon mask`() {
        val result =
            renderer.render(
                app { AdaptiveIconDrawable(ColorDrawable(Color.RED), ColorDrawable(Color.BLUE)) },
                plain(shape = IconShape.PHONE),
            )
        result.bitmap.centerPixel() shouldBe Color.BLUE
        result.bitmap.getPixel(0, 0) shouldBe Color.TRANSPARENT
    }

    @Test
    fun `clips an adaptive icon to the chosen shape`() {
        val icon = app { AdaptiveIconDrawable(ColorDrawable(Color.RED), null) }

        fun draw(shape: IconShape) = renderer.render(icon, plain(size = 100, shape = shape)).bitmap
        draw(IconShape.CIRCLE).run {
            getPixel(10, 10) shouldBe Color.TRANSPARENT
            getPixel(50, 2) shouldBe Color.RED
        }
        draw(IconShape.ROUNDED).run {
            getPixel(2, 2) shouldBe Color.TRANSPARENT
            getPixel(10, 10) shouldBe Color.RED
        }
        draw(IconShape.SQUIRCLE).run {
            getPixel(4, 4) shouldBe Color.TRANSPARENT
            getPixel(14, 14) shouldBe Color.RED
        }
        draw(IconShape.SQUARE).getPixel(0, 0) shouldBe Color.RED
    }

    @Test
    fun `offers its own shape first`() {
        renderer.shapes.first() shouldBe IconShape.PHONE
    }

    @Test
    fun `shows a checkerboard behind transparent parts of the preview only`() {
        val icon = load(app { glyphIcon() })
        val style = filled(backgroundColor = Color.TRANSPARENT, shape = IconShape.PHONE)
        runBlocking {
            val preview = icon.preview(Original, style)
            preview.centerPixel() shouldBe Color.GREEN
            preview.getPixel(0, 0) shouldBe Color.TRANSPARENT
            (60 until 180 step 30).map { preview.getPixel(it, preview.height / 2) }.toSet() shouldBe setOf(Color.WHITE, 0xFFD9D9D9.toInt())
            icon.render(Original, style).getPixel(10, 32) shouldBe Color.TRANSPARENT
        }
    }

    @Test
    fun `keeps the checkerboard away from the edge of an opaque icon`() {
        val icon = load(app { glyphIcon() })
        val style = plain(size = 725, shape = IconShape.CIRCLE)
        runBlocking { icon.preview(Original, style).sameAs(icon.render(Original, style)) shouldBe true }
    }

    @Test
    fun `offers the home screen icon only when it looks different`() {
        load(installedApp()).mainSources shouldBe listOf(Original)
        val icon = load(installedApp { AdaptiveIconDrawable(ColorDrawable(Color.RED), null) })
        icon.mainSources shouldBe listOf(Original, HomeScreen)
        runBlocking {
            icon.preview(HomeScreen, plain()).centerPixel() shouldBe Color.RED
            icon.render(HomeScreen, plain()).centerPixel() shouldBe Color.RED
            icon.render(Original, plain()).sameAs(load(installedApp()).render(Original, plain())) shouldBe true
        }
        icon.sharpUpToNow(HomeScreen, plain()) shouldBe null
    }

    @Test
    fun `exports the same file without the other icons`() {
        val layered = installedApp { AdaptiveIconDrawable(ColorDrawable(Color.RED), null) }
        val flat =
            object : ApplicationInfo(layered) {
                override fun loadIcon(pm: PackageManager): Drawable = layered.loadIcon(pm)
            }.apply {
                packageName = "com.example.icon"
                icon = ouiR.drawable.ic_oui_file_type_image
            }
        OriginalIconLoader(ApplicationProvider.getApplicationContext()).run {
            open(layered).applicationIcon().shouldBeInstanceOf<AdaptiveIconDrawable>()
            open(flat).applicationIcon().shouldNotBeNull().shouldNotBeInstanceOf<AdaptiveIconDrawable>()
        }
        for (applicationInfo in listOf(layered, flat)) {
            val both = load(applicationInfo)
            both.mainSources shouldBe listOf(Original, HomeScreen)
            val shown = runBlocking { renderer.load(applicationInfo, activityName = "", withOthers = false) }
            shown.sources shouldBe listOf(Original)
            for (style in listOf(plain(size = 1024), tinted().copy(size = 1024))) {
                withClue("${applicationInfo.packageName} $style") { shown.png(style).contentEquals(both.png(style)) shouldBe true }
            }
        }
    }

    private fun AppIcon.png(style: IconStyle): ByteArray =
        ByteArrayOutputStream()
            .also { runBlocking { render(Original, style) }.compress(Bitmap.CompressFormat.PNG, 100, it) }
            .toByteArray()

    private fun compared(icon: Drawable) = ComparedPicture(FlatArtwork(icon))

    @Test
    fun `an icon on a white or a black ground differs from the same icon on none`() {
        val mark = disc(Color.RED, 0.3f)
        for (ground in listOf(Color.WHITE, Color.BLACK)) {
            withClue(Integer.toHexString(ground)) {
                val grounded = compared(flatIcon(ColorDrawable(ground), mark))
                grounded.differsFrom(compared(flatIcon(mark)), OTHER_DENSITY_SHARE) shouldBe true
                grounded.differsFrom(compared(flatIcon(ColorDrawable(ground), mark)), OTHER_DENSITY_SHARE) shouldBe false
            }
        }
    }

    @Test
    fun `an icon with soft edges does not differ from its picture for another density`() {
        for (color in listOf(Color.WHITE, Color.BLACK, Color.RED)) {
            withClue(Integer.toHexString(color)) {
                compared(softDisc(192, color)).differsFrom(compared(softDisc(72, color)), OTHER_DENSITY_SHARE) shouldBe false
            }
        }
    }

    @Test
    fun `offers only the original when the home screen icon does not load`() {
        val icon = load(installedApp { throw IllegalStateException("forced failure") })
        icon.mainSources shouldBe listOf(Original)
        icon.isPlaceholder shouldBe false
    }

    @Test
    fun `offers only the original for an imported APK`() {
        val app = ApplicationProvider.getApplicationContext<App>()
        val imported = File(app.applicationInfo.sourceDir).copyTo(File(app.cacheDir, "imported.apk"), overwrite = true)
        val applicationInfo = installedApp { ColorDrawable(Color.RED) }.apply { sourceDir = imported.path }
        applicationInfo.publicSourceDir = imported.path
        load(applicationInfo).run {
            isPlaceholder shouldBe false
            mainSources shouldBe listOf(Original)
        }
    }

    @Test
    fun `draws the chosen look of an icon with a reversed themed layer`() {
        val icon = load(app { AdaptiveIconDrawable(ColorDrawable(Color.RED), InsetDrawable(bitmap(216), 1 / 3f), bitmapWithHole()) })
        icon.looksNow(Original, tinted()) shouldBe listOf(AUTOMATIC, CONTRAST)
        runBlocking {
            icon.render(Original, tinted()).centerPixel() shouldBe Color.YELLOW
            icon.render(Original, tinted().copy(look = CONTRAST)).centerPixel() shouldBe Color.GREEN
            icon.render(Original, tinted().copy(look = BRIGHTNESS)).centerPixel() shouldBe Color.YELLOW
        }
        icon.sharpUpToNow(Original, tinted()) shouldBe 288
        icon.sharpUpToNow(Original, tinted().copy(look = CONTRAST)) shouldBe 432
    }

    @Test
    fun `offers one look for an icon without layers`() {
        load(app { smallFlatIcon() }).looksNow(Original, tinted()) shouldBe listOf(AUTOMATIC)
        load(app { flatIcon(ColorDrawable(Color.YELLOW), disc(Color.BLACK, 0.2f)) }).looksNow(Original, tinted()) shouldBe listOf(AUTOMATIC)
    }

    @Test
    fun `offers and draws two looks for a full icon without layers`() {
        val icon = load(app { flatIcon(ColorDrawable(Color.GREEN), disc(Color.WHITE, 0.1f), disc(Color.BLACK, 0.3f)) })
        icon.looksNow(Original, tinted()) shouldBe listOf(AUTOMATIC, BRIGHTNESS)
        runBlocking {
            icon.render(Original, tinted().copy(look = BRIGHTNESS)).sameAs(icon.render(Original, tinted())) shouldBe false
        }
    }

    @Test
    fun `offers the looks of a round icon without layers for each shape`() {
        val icon = load(app { flatIcon(disc(Color.BLACK, 0f), disc(Color.YELLOW, 0.1f)) })
        val circle = tinted().copy(shape = IconShape.CIRCLE)
        icon.looksNow(Original, tinted()) shouldBe listOf(AUTOMATIC, BRIGHTNESS)
        icon.looksNow(Original, circle) shouldBe listOf(AUTOMATIC)
        runBlocking {
            icon.render(Original, tinted().copy(look = BRIGHTNESS)).sameAs(icon.render(Original, tinted())) shouldBe false
            icon.render(Original, circle.copy(look = BRIGHTNESS)).sameAs(icon.render(Original, circle)) shouldBe true
        }
    }

    @Test
    fun `keeps a fixed margin in proportion at every size`() {
        val density =
            ApplicationProvider
                .getApplicationContext<App>()
                .resources.displayMetrics.density
        density shouldBe 2.625f
        val icon = AdaptiveIconDrawable(ColorDrawable(Color.RED), InsetDrawable(ColorDrawable(Color.BLUE), (27 * density).roundToInt()))
        for (size in listOf(64, 256, 1024)) {
            val bitmap = renderer.render(app { icon }, plain(size = size)).bitmap
            withClue("size $size") {
                bitmap.centerPixel() shouldBe Color.BLUE
                bitmap.getPixel(size * 4 / 100, size / 2) shouldBe Color.RED
            }
        }
    }

    @Test
    fun `tints the monochrome layer over the background`() {
        val result =
            renderer.render(
                app { AdaptiveIconDrawable(ColorDrawable(Color.RED), ColorDrawable(Color.BLUE), ColorDrawable(Color.TRANSPARENT)) },
                tinted(),
            )
        result.isPlaceholder shouldBe false
        result.bitmap.centerPixel() shouldBe Color.YELLOW
    }

    @Test
    fun `draws two full layers of one color by their brightness`() = assertDrawnByBrightness()

    @Config(sdk = [32])
    @Test
    fun `draws two full layers of one color by their brightness below Android 13`() = assertDrawnByBrightness()

    private fun assertDrawnByBrightness() {
        val result = renderer.render(app { AdaptiveIconDrawable(ColorDrawable(Color.RED), ColorDrawable(Color.BLUE)) }, tinted())
        result.bitmap.centerPixel() shouldBe 0xFFAAFF00.toInt()
    }

    @Test
    fun `colors the mark in the background of an icon without foreground`() {
        val background = LayerDrawable(arrayOf(ColorDrawable(Color.WHITE), InsetDrawable(ColorDrawable(Color.RED), 0.35f)))
        for (size in listOf(64, 1024)) {
            val style = tinted().copy(size = size, shape = IconShape.PHONE)
            val bitmap = renderer.render(app { AdaptiveIconDrawable(background, null) }, style).bitmap
            withClue("size $size") {
                bitmap.centerPixel() shouldBe Color.GREEN
                bitmap.getPixel(size / 8, size / 2) shouldBe Color.YELLOW
                bitmap.getPixel(0, 0) shouldBe Color.TRANSPARENT
            }
        }
    }

    @Test
    fun `gives the dark half of a picture the darker one of the chosen colors`() {
        val halves =
            createBitmap(432, 432).apply {
                eraseColor(Color.WHITE)
                setPixels(IntArray(216 * 432) { Color.BLACK }, 0, 216, 0, 0, 216, 432)
            }
        val icon = app { AdaptiveIconDrawable(ColorDrawable(Color.RED), BitmapDrawable(resources, halves)) }
        for ((foregroundColor, backgroundColor) in listOf(Color.BLUE to Color.WHITE, Color.WHITE to Color.BLUE)) {
            val bitmap = renderer.render(icon, filled(backgroundColor, foregroundColor = foregroundColor)).bitmap
            bitmap.getPixel(4, 32) shouldBe Color.BLUE
            bitmap.getPixel(60, 32) shouldBe Color.WHITE
        }
    }

    @Test
    fun `the coarser layer decides the sharp size when both layers make the mark`() {
        val icon = load(app { AdaptiveIconDrawable(bitmap(324), bitmap(432)) })
        icon.sharpUpToNow(Original, plain()) shouldBe 288
        icon.sharpUpToNow(Original, tinted()) shouldBe 216
    }

    @Test
    fun `fills a transparent background color instead of drawing the app background`() {
        val result = renderer.render(app { glyphIcon() }, filled(backgroundColor = Color.TRANSPARENT))
        result.bitmap.getPixel(0, 0) shouldBe Color.TRANSPARENT
        result.bitmap.getPixel(10, 32) shouldBe Color.TRANSPARENT
        result.bitmap.centerPixel() shouldBe Color.GREEN
    }

    @Test
    fun `fills an opaque background color instead of drawing the app background`() {
        val result = renderer.render(app { glyphIcon() }, filled(backgroundColor = Color.MAGENTA))
        result.bitmap.getPixel(0, 0) shouldBe Color.MAGENTA
        result.bitmap.getPixel(10, 32) shouldBe Color.MAGENTA
        result.bitmap.centerPixel() shouldBe Color.GREEN
    }

    @Test
    fun `blends a half transparent background color`() {
        val result = renderer.render(app { glyphIcon() }, filled(backgroundColor = 0x7F0000FF))
        result.bitmap.getPixel(10, 32) shouldBe 0x7F0000FF
    }

    @Test
    fun `fills the background color only inside the icon mask`() {
        val result = renderer.render(app { glyphIcon() }, filled(backgroundColor = Color.MAGENTA, shape = IconShape.PHONE))
        result.bitmap.getPixel(0, 0) shouldBe Color.TRANSPARENT
        result.bitmap.getPixel(10, 32) shouldBe Color.MAGENTA
        result.bitmap.centerPixel() shouldBe Color.GREEN
    }

    @Test
    fun `colors a glyph layer that ignores tints with the foreground color`() {
        val result = renderer.render(app { untintableGlyphIcon() }, filled(backgroundColor = Color.MAGENTA))
        result.bitmap.centerPixel() shouldBe Color.GREEN
        result.bitmap.getPixel(10, 32) shouldBe Color.MAGENTA
    }

    @Test
    fun `colors a glyph layer that carries a transparent tint with the foreground color`() {
        val pretinted = ColorDrawable(Color.BLUE).apply { setTint(Color.TRANSPARENT) }
        val result =
            renderer.render(
                app { AdaptiveIconDrawable(ColorDrawable(Color.RED), InsetDrawable(pretinted, 0.35f)) },
                filled(backgroundColor = Color.MAGENTA),
            )
        result.bitmap.centerPixel() shouldBe Color.GREEN
    }

    @Test
    fun `blends a half transparent foreground color over the background color`() {
        val style = filled(backgroundColor = Color.MAGENTA, foregroundColor = 0x8000FF00.toInt())
        val result = renderer.render(app { untintableGlyphIcon() }, style)
        result.bitmap.centerPixel() shouldBe 0xFF7F807F.toInt()
        result.bitmap.getPixel(10, 32) shouldBe Color.MAGENTA
    }

    @Test
    fun `draws no glyph for a fully transparent foreground color`() {
        val style = filled(backgroundColor = Color.MAGENTA, foregroundColor = 0x0000FF00)
        val result = renderer.render(app { untintableGlyphIcon() }, style)
        result.bitmap.centerPixel() shouldBe Color.MAGENTA
        result.bitmap.getPixel(10, 32) shouldBe Color.MAGENTA
    }

    @Test
    fun `keeps the area outside the glyph transparent without background color`() {
        val result = renderer.render(app { untintableGlyphIcon() }, filled(backgroundColor = 0))
        result.bitmap.centerPixel() shouldBe Color.GREEN
        result.bitmap.getPixel(10, 32) shouldBe Color.TRANSPARENT
    }

    @Test
    fun `colors a glyph layer that ignores tints only inside the icon mask`() {
        val result = renderer.render(app { untintableGlyphIcon() }, filled(backgroundColor = Color.MAGENTA, shape = IconShape.PHONE))
        result.bitmap.centerPixel() shouldBe Color.GREEN
        result.bitmap.getPixel(0, 0) shouldBe Color.TRANSPARENT
    }

    @Test
    fun `draws the app background untouched without color`() {
        val result = renderer.render(app { glyphIcon() }, plain())
        result.bitmap.getPixel(0, 0) shouldBe Color.RED
        result.bitmap.getPixel(10, 32) shouldBe Color.RED
        result.bitmap.centerPixel() shouldBe Color.BLUE
    }

    @Test
    fun `draws the foreground of an adaptive icon without background`() {
        val result = renderer.render(app { AdaptiveIconDrawable(null, ColorDrawable(Color.BLUE)) }, plain(shape = IconShape.PHONE))
        result.isPlaceholder shouldBe false
        result.bitmap.centerPixel() shouldBe Color.BLUE
    }

    @Test
    fun `draws the background of an adaptive icon without foreground`() {
        val result = renderer.render(app { AdaptiveIconDrawable(ColorDrawable(Color.RED), null) }, plain())
        result.isPlaceholder shouldBe false
        result.bitmap.centerPixel() shouldBe Color.RED
    }

    @Test
    fun `clips a full icon without layers to the shape`() {
        val icon = app { ColorDrawable(Color.RED) }
        renderer.render(icon, plain(size = 100, shape = IconShape.CIRCLE)).run {
            isPlaceholder shouldBe false
            bitmap.centerPixel() shouldBe Color.RED
            bitmap.getPixel(50, 5) shouldBe Color.RED
            bitmap.getPixel(2, 2) shouldBe Color.TRANSPARENT
        }
    }

    @Test
    fun `clips an icon without layers that already has the shape`() {
        val disc = ShapeDrawable(OvalShape()).apply { paint.color = Color.RED }
        renderer.render(app { disc }, plain(size = 100, shape = IconShape.CIRCLE)).bitmap.getPixel(50, 5) shouldBe Color.RED
        renderer.render(app { disc }, plain(size = 100, shape = IconShape.ROUNDED)).bitmap.getPixel(50, 5) shouldBe Color.WHITE
    }

    @Test
    fun `puts a small picture on a white ground in the shape`() {
        val icon = app { smallFlatIcon() }
        renderer.render(icon, plain(size = 100, shape = IconShape.CIRCLE)).bitmap.run {
            centerPixel() shouldBe Color.BLUE
            getPixel(50, 5) shouldBe Color.WHITE
            getPixel(30, 50) shouldBe Color.WHITE
            getPixel(2, 2) shouldBe Color.TRANSPARENT
        }
        renderer.render(icon, plain(size = 100)).bitmap.run {
            centerPixel() shouldBe Color.BLUE
            getPixel(30, 50) shouldBe Color.BLUE
            getPixel(2, 2) shouldBe Color.TRANSPARENT
            getPixel(50, 5) shouldBe Color.TRANSPARENT
        }
    }

    @Test
    fun `fills the picture with a centered bitmap of an icon without layers`() {
        fun centered() = bitmap(192).apply { gravity = Gravity.CENTER }
        val icons = listOf(centered(), InsetDrawable(centered(), 0), LayerDrawable(arrayOf(ColorDrawable(Color.RED), centered())))
        for (icon in icons) {
            withClue(icon) {
                val bitmap = renderer.render(app { icon }, plain(size = 192)).bitmap
                bitmap.getPixel(1, 1) shouldBe Color.BLUE
                bitmap.getPixel(190, 190) shouldBe Color.BLUE
                load(app { icon }).sharpUpToNow(Original, plain()) shouldBe 192
            }
        }
    }

    @Test
    fun `keeps the margin of a centered bitmap in a shape it does not fill`() {
        val icon = app { dot().apply { gravity = Gravity.CENTER } }
        renderer.render(icon, plain(size = 100, shape = IconShape.CIRCLE)).bitmap.run {
            getPixel(42, 50) shouldBe Color.BLUE
            getPixel(36, 50) shouldBe Color.WHITE
        }
        val colored = filled(backgroundColor = Color.MAGENTA, shape = IconShape.CIRCLE).copy(size = 100)
        renderer.render(icon, colored).bitmap.run {
            getPixel(42, 50) shouldBe Color.GREEN
            getPixel(36, 50) shouldBe Color.MAGENTA
        }
    }

    @Test
    fun `colors an icon without layers`() {
        val style = filled(backgroundColor = Color.MAGENTA, shape = IconShape.CIRCLE).copy(size = 100)
        renderer.render(app { smallFlatIcon() }, style).bitmap.run {
            centerPixel() shouldBe Color.GREEN
            getPixel(50, 5) shouldBe Color.MAGENTA
            getPixel(2, 2) shouldBe Color.TRANSPARENT
        }
    }

    @Test
    fun `the white ground raises the sharp size of an icon without layers`() {
        load(app { dot() }).run {
            sharpUpToNow(Original, plain()) shouldBe 192
            sharpUpToNow(Original, plain(shape = IconShape.CIRCLE)) shouldBe 274
        }
    }

    @Test
    fun `an icon that did not load takes no shape and no colors`() {
        val icon = load(app { throw IllegalStateException("forced failure") })
        runBlocking {
            val raw = icon.render(Original, plain())
            icon.render(Original, filled(backgroundColor = Color.MAGENTA, shape = IconShape.CIRCLE)).sameAs(raw) shouldBe true
        }
        icon.sharpUpToNow(Original, tinted()) shouldBe icon.sharpUpToNow(Original, plain())
    }

    @Test
    fun `falls back to the file type placeholder when the icon does not load`() {
        val result = renderer.render(app { throw IllegalStateException("forced failure") }, plain(size = 128))
        result.isPlaceholder shouldBe true
        result.bitmap.width shouldBe 128
        result.bitmap.height shouldBe 128
    }

    @Test
    fun `returns a blank placeholder when neither icon nor placeholder loads`() {
        mockkStatic(AppCompatResources::class)
        try {
            every { AppCompatResources.getDrawable(any(), any()) } returns null
            val result = renderer.render(app { throw IllegalStateException("forced failure") }, plain(size = 128))
            result.isPlaceholder shouldBe true
            result.bitmap.width shouldBe 128
            result.bitmap.centerPixel() shouldBe Color.TRANSPARENT
        } finally {
            unmockkStatic(AppCompatResources::class)
        }
    }

    @Test
    fun `keeps the tint of the app after color was on`() {
        val tinted = ColorDrawable(Color.BLUE).apply { setTint(Color.CYAN) }
        val icon = load(app { AdaptiveIconDrawable(ColorDrawable(Color.RED), InsetDrawable(tinted, 0.35f)) })
        runBlocking {
            icon.render(Original, plain()).centerPixel() shouldBe Color.CYAN
            icon.render(Original, tinted()).centerPixel() shouldBe Color.GREEN
            icon.render(Original, plain()).centerPixel() shouldBe Color.CYAN
        }
    }

    @Test
    fun `colors a layer that cannot be copied`() {
        val icon = AdaptiveIconDrawable(ColorDrawable(Color.RED), InsetDrawable(UncopyableColor(Color.BLUE), 0.35f))
        val result = renderer.render(app { icon }, tinted())
        result.bitmap.centerPixel() shouldBe Color.GREEN
        result.bitmap.getPixel(10, 32) shouldBe Color.YELLOW
    }

    @Test
    fun `draws the same pixels for a preview and a render at the same time as one after the other`() {
        val icon = load(app { glyphIcon() })
        val style = filled(backgroundColor = Color.MAGENTA, shape = IconShape.PHONE)
        runBlocking {
            val preview = icon.preview(Original, style)
            val render = icon.render(Original, style)
            repeat(20) {
                val previews = async { icon.preview(Original, style) }
                val renders = async { icon.render(Original, style) }
                previews.await().sameAs(preview) shouldBe true
                renders.await().sameAs(render) shouldBe true
            }
        }
    }

    @Test
    fun `draws the preview for the screen, whatever the size of the style`() {
        val icon = load(app { glyphIcon() })
        runBlocking {
            icon.preview(Original, plain(size = 16)).width shouldBe 725
            icon.preview(Original, plain(size = 1024)).height shouldBe 725
        }
    }

    @Test
    @Config(qualifiers = "xxxhdpi")
    fun `limits the preview on a dense screen`() {
        runBlocking { load(app { glyphIcon() }).preview(Original, plain()).width shouldBe 768 }
    }

    @Test
    @Config(qualifiers = "xxxhdpi")
    fun `mixes the pixels of a bitmap at a small size`() {
        val icon = app { AdaptiveIconDrawable(ColorDrawable(Color.RED), stripes(432)) }
        for (size in listOf(36, 72, 144)) {
            val bitmap = renderer.render(icon, plain(size = size)).bitmap
            withClue("size $size") {
                bitmap.width shouldBe size
                bitmap.height shouldBe size
                (4..11).forEach { Color.red(bitmap.getPixel(it, size / 2)) shouldBeInRange 126..129 }
            }
        }
    }

    @Test
    @Config(qualifiers = "xxxhdpi")
    fun `keeps every pixel of a bitmap at its own size`() {
        val layered = renderer.render(app { AdaptiveIconDrawable(ColorDrawable(Color.RED), stripes(432)) }, plain(size = 288)).bitmap
        val flat = renderer.render(app { stripes(192) }, plain(size = 192)).bitmap
        for (bitmap in listOf(layered, flat)) {
            (4..7).map { bitmap.getPixel(it, 96) } shouldBe listOf(Color.BLACK, Color.WHITE, Color.WHITE, Color.BLACK)
        }
    }

    @Test
    fun `mixes the pixels of an icon without layers at a small size`() {
        val bitmap = renderer.render(app { stripes(192) }, plain(size = 48)).bitmap
        bitmap.width shouldBe 48
        (4..11).forEach { Color.red(bitmap.getPixel(it, 24)) shouldBeInRange 126..129 }
    }

    @Test
    fun `an icon is sharp up to the visible part of its bitmap`() {
        foregroundSharpUpTo(bitmap(432)) shouldBe 288
        foregroundSharpUpTo(bitmap(324)) shouldBe 216
    }

    @Test
    fun `a margin around the bitmap raises the sharp size`() {
        foregroundSharpUpTo(InsetDrawable(bitmap(432), 1 / 6f)) shouldBe 432
    }

    @Test
    fun `the coarsest bitmap of a layer decides the sharp size`() {
        foregroundSharpUpTo(LayerDrawable(arrayOf(bitmap(432), ColorDrawable(Color.BLUE), bitmap(324)))) shouldBe 216
    }

    @Test
    fun `the shown state of a layer decides the sharp size`() {
        val states = StateListDrawable().apply { addState(intArrayOf(), bitmap(432)) }
        states.state = intArrayOf()
        foregroundSharpUpTo(states) shouldBe 288
    }

    @Test
    fun `a bitmap that keeps its own size is sharp up to the natural size of the icon`() {
        foregroundSharpUpTo(bitmap(100).apply { gravity = Gravity.CENTER }) shouldBe 188
    }

    @Test
    fun `a layer without bitmap is sharp at every size`() {
        foregroundSharpUpTo(ColorDrawable(Color.BLUE)) shouldBe null
        foregroundSharpUpTo(BitmapDrawable(resources, null as Bitmap?)) shouldBe null
        foregroundSharpUpTo(InsetDrawable(null, 0)) shouldBe null
    }

    @Test
    fun `the background decides the sharp size when the foreground is empty`() {
        load(app { AdaptiveIconDrawable(bitmap(432), ColorDrawable(Color.TRANSPARENT)) }).sharpUpToNow(Original, plain()) shouldBe 288
        load(app { AdaptiveIconDrawable(bitmap(432), null) }).sharpUpToNow(Original, plain()) shouldBe 288
    }

    @Test
    fun `the themed layer decides the sharp size with color`() {
        val icon = load(app { AdaptiveIconDrawable(ColorDrawable(Color.RED), bitmap(432), bitmap(324)) })
        icon.sharpUpToNow(Original, plain()) shouldBe 288
        icon.sharpUpToNow(Original, tinted()) shouldBe 216
    }

    @Test
    fun `a legacy icon is sharp up to the width of its bitmap`() {
        load(app { bitmap(192) }).sharpUpToNow(Original, plain(shape = IconShape.PHONE)) shouldBe 192
    }

    @Test
    fun `color keeps a full icon without layers at its full size`() {
        load(app { bitmap(192) }).sharpUpToNow(Original, tinted()) shouldBe 192
    }

    @Test
    fun `a stretched bitmap is sharp only up to its coarser side`() {
        fun stretched(
            width: Int,
            height: Int,
        ) = BitmapDrawable(resources, createBitmap(width, height)).apply { setBounds(0, 0, 512, 512) }

        stretched(width = 512, height = 32).sharpUpTo(512f) shouldBe 32
        stretched(width = 32, height = 512).sharpUpTo(512f) shouldBe 32
        stretched(width = 64, height = 64).sharpUpTo(512f) shouldBe 64
    }

    private val resources get() = ApplicationProvider.getApplicationContext<App>().resources

    private fun bitmap(side: Int) = BitmapDrawable(resources, createBitmap(side, side).apply { eraseColor(Color.BLUE) })

    private fun dot() =
        BitmapDrawable(
            resources,
            createBitmap(192, 192).apply { setPixels(IntArray(60 * 60) { Color.BLUE }, 0, 60, 66, 66, 60, 60) },
        )

    private fun bitmapWithHole() =
        BitmapDrawable(
            resources,
            createBitmap(432, 432).apply {
                eraseColor(Color.BLACK)
                setPixels(IntArray(144 * 144), 0, 144, 144, 144, 144, 144)
            },
        )

    /** Columns in the order black, white, white, black. */
    private fun stripes(side: Int): BitmapDrawable {
        val pixels = IntArray(side * side) { if (it % side % 4 in 1..2) Color.WHITE else Color.BLACK }
        return BitmapDrawable(resources, createBitmap(side, side).apply { setPixels(pixels, 0, side, 0, 0, side, side) })
    }

    private fun foregroundSharpUpTo(foreground: Drawable): Int? =
        load(app { AdaptiveIconDrawable(ColorDrawable(Color.RED), foreground) }).sharpUpToNow(Original, plain())

    private fun OriginalIcons.applicationIcon(): Drawable? = load(ids.application.icon)?.drawable

    /** The different icons without those of other entries, which only the debug app has. */
    private val AppIcon.mainSources
        get() = runBlocking { pictures(size = 48).toList() }.map { it.first }.filterNot { it is IconSource.Alternative }

    private fun AppIcon.looksNow(
        source: IconSource,
        style: IconStyle,
    ): List<IconLook> = runBlocking { looks(source, style) }

    private fun AppIcon.sharpUpToNow(
        source: IconSource,
        style: IconStyle,
    ): Int? = runBlocking { sharpUpTo(source, style) }

    private fun load(applicationInfo: ApplicationInfo): AppIcon = runBlocking { renderer.load(applicationInfo, activityName = "") }

    private fun DefaultIconRenderer.render(
        applicationInfo: ApplicationInfo,
        style: IconStyle,
    ): Rendered =
        runBlocking {
            val icon = load(applicationInfo)
            Rendered(icon.render(Original, style), icon.isPlaceholder)
        }

    private class Rendered(
        val bitmap: Bitmap,
        val isPlaceholder: Boolean,
    )

    private class UncopyableColor(color: Int) : ColorDrawable(color) {
        override fun getConstantState(): ConstantState? = null
    }

    /** The installed app, with the phone showing [phoneIcon] for it. */
    private fun installedApp(phoneIcon: (() -> Drawable)? = null): ApplicationInfo {
        val context = ApplicationProvider.getApplicationContext<App>()
        val installed = context.packageManager.getApplicationInfo(context.packageName, 0)
        if (phoneIcon == null) return installed
        return object : ApplicationInfo(installed) {
            override fun loadIcon(pm: PackageManager): Drawable = phoneIcon()
        }
    }

    private fun app(icon: () -> Drawable): ApplicationInfo =
        object : ApplicationInfo() {
            override fun loadIcon(pm: PackageManager): Drawable = icon()
        }.apply { packageName = "com.example.icon" }

    private fun plain(
        size: Int = 64,
        shape: IconShape = IconShape.SQUARE,
    ) = IconStyle(size, shape, colorEnabled = false, foregroundColor = Color.GREEN, backgroundColor = Color.YELLOW)

    private fun tinted() =
        IconStyle(64, IconShape.SQUARE, colorEnabled = true, foregroundColor = Color.GREEN, backgroundColor = Color.YELLOW)

    private fun filled(
        backgroundColor: Int,
        shape: IconShape = IconShape.SQUARE,
        foregroundColor: Int = Color.GREEN,
    ) = IconStyle(64, shape, colorEnabled = true, foregroundColor = foregroundColor, backgroundColor = backgroundColor)

    /** A blue square on 20 % of the area. */
    private fun smallFlatIcon() = InsetDrawable(ColorDrawable(Color.BLUE), 0.276f)

    private fun flatIcon(vararg parts: Drawable) = LayerDrawable(parts)

    private fun disc(
        color: Int,
        inset: Float,
    ) = InsetDrawable(ShapeDrawable(OvalShape()).apply { paint.color = color }, inset)

    /** A disc whose outer quarter fades out. */
    private fun softDisc(
        side: Int,
        color: Int,
    ): BitmapDrawable {
        val radius = side / 2f
        val fade = RadialGradient(radius, radius, radius, intArrayOf(color, color, color and 0xFFFFFF), floatArrayOf(0f, 0.75f, 1f), CLAMP)
        return BitmapDrawable(
            resources,
            createBitmap(side, side).applyCanvas { drawCircle(radius, radius, radius, Paint().apply { shader = fade }) },
        )
    }

    private fun glyphIcon() = AdaptiveIconDrawable(UntintableColor(Color.RED), InsetDrawable(ColorDrawable(Color.BLUE), 0.35f))

    private fun untintableGlyphIcon() = AdaptiveIconDrawable(ColorDrawable(Color.RED), InsetDrawable(UntintableColor(Color.BLUE), 0.35f))

    private class UntintableColor(private val color: Int) : ColorDrawable(color) {
        override fun setTintList(tint: ColorStateList?) = Unit

        override fun getConstantState() =
            object : ConstantState() {
                override fun newDrawable(): Drawable = UntintableColor(color)

                override fun getChangingConfigurations() = 0
            }
    }

    private fun Bitmap.centerPixel(): Int = getPixel(width / 2, height / 2)
}
