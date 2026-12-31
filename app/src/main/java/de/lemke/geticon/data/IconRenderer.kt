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
import android.content.pm.ApplicationInfo
import android.graphics.Color
import android.graphics.drawable.AdaptiveIconDrawable
import android.util.Log
import androidx.appcompat.content.res.AppCompatResources
import androidx.core.graphics.drawable.toDrawable
import dagger.hilt.android.qualifiers.ApplicationContext
import de.lemke.commonutils.di.DefaultDispatcher
import de.lemke.geticon.domain.model.IconShape
import de.lemke.geticon.domain.model.IconSource.HOME_SCREEN
import de.lemke.geticon.domain.model.IconSource.ORIGINAL
import java.io.File
import javax.inject.Inject
import kotlin.math.roundToInt
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.withContext

interface IconRenderer {
    /** The shapes to offer on this phone, its own shape first. */
    val shapes: List<IconShape>

    /** Loads the label of [applicationInfo], falling back to its package name. */
    fun label(applicationInfo: ApplicationInfo): String

    /**
     * Loads the icon of [applicationInfo], falling back to a generic file picture. Without [withHomeScreen] it offers only the
     * original and saves the time to load and compare the icon of the home screen.
     */
    suspend fun load(
        applicationInfo: ApplicationInfo,
        withHomeScreen: Boolean = true,
    ): AppIcon
}

class DefaultIconRenderer @Inject constructor(
    @param:ApplicationContext private val context: Context,
    private val originalIconLoader: OriginalIconLoader,
    private val apkImporter: ApkImporter,
    @param:DefaultDispatcher private val dispatcher: CoroutineDispatcher,
) : IconRenderer {
    override val shapes: List<IconShape> by lazy { offeredShapes(IconShape.PHONE.outline()) }

    override fun label(applicationInfo: ApplicationInfo): String = applicationInfo.loadLabel(context.packageManager).toString()

    override suspend fun load(
        applicationInfo: ApplicationInfo,
        withHomeScreen: Boolean,
    ): AppIcon =
        withContext(dispatcher) {
            val density = context.resources.displayMetrics.density
            val previewSize = (MAX_PREVIEW_DP * density).roundToInt().coerceAtMost(MAX_PREVIEW_PX)
            val original = originalIconLoader.load(applicationInfo)
            val icon = original ?: loadPhoneIcon(applicationInfo, density)
            val artwork = artworkOf(icon ?: placeholder(density))
            val homeScreen =
                if (withHomeScreen && original != null) {
                    homeScreenArtwork(applicationInfo, density)?.takeIf { it.differsFrom(artwork) }
                } else {
                    null
                }
            val artworks = if (homeScreen == null) mapOf(ORIGINAL to artwork) else mapOf(ORIGINAL to artwork, HOME_SCREEN to homeScreen)
            DefaultAppIcon(artworks, previewSize, isPlaceholder = icon == null, dispatcher)
        }

    private fun artworkOf(icon: LoadedIcon): IconArtwork =
        when (val drawable = icon.drawable.mutate()) {
            is AdaptiveIconDrawable -> layeredArtworkOf(drawable, icon.themedLayer, icon.density)
            else -> FlatArtwork(drawable)
        }

    /** The icon as the phone shows it. The phone shows none for an imported APK. */
    private fun homeScreenArtwork(
        applicationInfo: ApplicationInfo,
        density: Float,
    ): IconArtwork? =
        if (apkImporter.isCached(File(applicationInfo.sourceDir))) null else loadPhoneIcon(applicationInfo, density)?.let(::artworkOf)

    private fun placeholder(density: Float): LoadedIcon {
        val picture = AppCompatResources.getDrawable(context, dev.oneuiproject.oneui.R.drawable.ic_oui_file_type_image)
        return LoadedIcon(picture ?: Color.TRANSPARENT.toDrawable(), density)
    }

    @Suppress("TooGenericExceptionCaught")
    private fun loadPhoneIcon(
        applicationInfo: ApplicationInfo,
        density: Float,
    ): LoadedIcon? =
        try {
            LoadedIcon(applicationInfo.loadIcon(context.packageManager), density)
        } catch (e: Exception) {
            Log.w("DefaultIconRenderer", "loadIcon failed for ${applicationInfo.packageName}", e)
            null
        }

    private companion object {
        const val MAX_PREVIEW_DP = 276
        const val MAX_PREVIEW_PX = 768
    }
}
