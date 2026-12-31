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

import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.ApplicationInfo
import android.graphics.Color
import android.graphics.drawable.AdaptiveIconDrawable
import android.graphics.drawable.Drawable
import android.util.Log
import androidx.appcompat.content.res.AppCompatResources
import androidx.core.graphics.drawable.toDrawable
import androidx.reflect.app.SeslApplicationPackageManagerReflector.semGetApplicationIconForIconTray
import dagger.hilt.android.qualifiers.ApplicationContext
import de.lemke.commonutils.di.DefaultDispatcher
import de.lemke.geticon.domain.model.IconShape
import javax.inject.Inject
import kotlin.math.roundToInt
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.withContext

interface IconRenderer {
    /** The shapes to offer on this phone, its own shape first. */
    val shapes: List<IconShape>

    /** Loads the label of [applicationInfo], falling back to its package name. */
    fun label(applicationInfo: ApplicationInfo): String

    /** Loads the icon of [applicationInfo], falling back to a generic file picture. */
    suspend fun load(applicationInfo: ApplicationInfo): AppIcon
}

class DefaultIconRenderer @Inject constructor(
    @param:ApplicationContext private val context: Context,
    private val originalIconLoader: OriginalIconLoader,
    @param:DefaultDispatcher private val dispatcher: CoroutineDispatcher,
) : IconRenderer {
    override val shapes: List<IconShape> by lazy { offeredShapes(IconShape.PHONE.outline()) }

    override fun label(applicationInfo: ApplicationInfo): String = applicationInfo.loadLabel(context.packageManager).toString()

    override suspend fun load(applicationInfo: ApplicationInfo): AppIcon =
        withContext(dispatcher) {
            val density = context.resources.displayMetrics.density
            val previewSize = (MAX_PREVIEW_DP * density).roundToInt().coerceAtMost(MAX_PREVIEW_PX)
            val icon = originalIconLoader.load(applicationInfo) ?: loadPhoneIcon(applicationInfo, density)
            DefaultAppIcon(artworkOf(icon, applicationInfo.packageName), previewSize, dispatcher)
        }

    private fun artworkOf(
        icon: LoadedIcon,
        packageName: String,
    ): IconArtwork =
        when (val drawable = icon.drawable.mutate()) {
            is AdaptiveIconDrawable -> LayeredArtwork(drawable, icon.themedLayer, icon.density)
            else -> FlatArtwork(drawable, trayIcon(packageName))
        }

    @SuppressLint("RestrictedApi")
    private fun trayIcon(packageName: String): Drawable? = semGetApplicationIconForIconTray(context.packageManager, packageName, 1)

    @Suppress("TooGenericExceptionCaught")
    private fun loadPhoneIcon(
        applicationInfo: ApplicationInfo,
        density: Float,
    ): LoadedIcon =
        try {
            LoadedIcon(applicationInfo.loadIcon(context.packageManager), density)
        } catch (e: Exception) {
            Log.w("DefaultIconRenderer", "loadIcon failed for ${applicationInfo.packageName}", e)
            val placeholder = AppCompatResources.getDrawable(context, dev.oneuiproject.oneui.R.drawable.ic_oui_file_type_image)
            LoadedIcon(placeholder ?: Color.TRANSPARENT.toDrawable(), density)
        }

    private companion object {
        const val MAX_PREVIEW_DP = 276
        const val MAX_PREVIEW_PX = 768
    }
}
