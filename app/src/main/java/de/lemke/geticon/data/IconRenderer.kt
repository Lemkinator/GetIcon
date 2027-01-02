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

import android.content.ComponentName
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
import de.lemke.geticon.domain.model.IconSource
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
     * Loads the icons of [applicationInfo], falling back to a generic file picture. The default one is the original icon of the entry
     * [activityName] of the app list, which is empty for an APK file. Without [withOthers] it has only that one.
     */
    suspend fun load(
        applicationInfo: ApplicationInfo,
        activityName: String,
        withOthers: Boolean = true,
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
        activityName: String,
        withOthers: Boolean,
    ): AppIcon =
        withContext(dispatcher) {
            val density = context.resources.displayMetrics.density
            val previewSize = (MAX_PREVIEW_DP * density).roundToInt().coerceAtMost(MAX_PREVIEW_PX)
            val originals = originalIconLoader.open(applicationInfo)
            val loadPhoneArtwork = { loadPhoneIcon(applicationInfo, activityName, density)?.let(::artworkOf) }
            val default = defaultIcon(originals, activityName) ?: loadPhoneArtwork()?.let { IconSource.Original to it }
            if (default == null) {
                DefaultAppIcon(IconSource.Original to artworkOf(placeholder(density)), previewSize, isPlaceholder = true, dispatcher)
            } else {
                val phoneArtwork = loadPhoneArtwork.takeUnless { isImported(applicationInfo) }
                val others = if (withOthers) otherIcons(originals, activityName, default.first, phoneArtwork) else emptyMap()
                DefaultAppIcon(default, previewSize, isPlaceholder = false, dispatcher, others)
            }
        }

    /** The original icon of the entry [activityName], named as the original of the app if it looks like that one or cannot be drawn. */
    internal fun defaultIcon(
        originals: OriginalIcons,
        activityName: String,
    ): Pair<IconSource, IconArtwork>? {
        val entry = originals.ids.of(activityName).icon
        val application = originals.ids.application.icon
        if (entry == application) return originals.load(application)?.let { IconSource.Original to artworkOf(it) }
        val original = comparedIcon(originals, application)
        val current = comparedIcon(originals, entry)
        return when {
            current == null -> original?.let { (artwork) -> IconSource.Original to artwork }
            original != null && !current.second.differsFrom(original.second, SAME_DENSITY_SHARE) -> IconSource.Original to original.first
            else -> IconSource.Current(originals.ids.numbers.getValue(entry)) to current.first
        }
    }

    /** Loads and draws the icon [iconId], or returns null when one of both fails. */
    private fun comparedIcon(
        originals: OriginalIcons,
        iconId: Int,
    ): Pair<IconArtwork, ComparedPicture>? =
        runCatching { originals.load(iconId)?.let { icon -> artworkOf(icon).let { it to ComparedPicture(it) } } }
            .onFailure { Log.w("DefaultIconRenderer", "Icon $iconId cannot be drawn", it) }
            .getOrNull()

    /** The round icon stands before the one of the phone, which looks the same on phones with round icons, but is less sharp. */
    internal fun otherIcons(
        originals: OriginalIcons,
        activityName: String,
        default: IconSource,
        loadPhoneArtwork: (() -> IconArtwork?)?,
    ): Map<IconSource, () -> IconArtwork?> {
        val ids = originals.ids
        val entry = ids.of(activityName)
        val round = if (entry.round != 0) entry.round else ids.application.round
        val load = { id: Int -> originals.load(id)?.let(::artworkOf) }
        return buildMap {
            if (default != IconSource.Original) this[IconSource.Original] = { load(ids.application.icon) }
            if (round != 0) this[IconSource.Round] = { load(round) }
            if (loadPhoneArtwork != null) this[IconSource.HomeScreen] = loadPhoneArtwork
            for ((id, number) in ids.numbers - setOf(entry.icon, ids.application.icon, round)) {
                this[IconSource.Alternative(number)] = { load(id) }
            }
        }
    }

    /** The phone shows no icon for an imported APK. */
    private fun isImported(applicationInfo: ApplicationInfo): Boolean =
        applicationInfo.sourceDir?.let { apkImporter.isCached(File(it)) } == true

    private fun artworkOf(icon: LoadedIcon): IconArtwork =
        when (val drawable = icon.drawable.mutate()) {
            is AdaptiveIconDrawable -> layeredArtworkOf(drawable, icon.themedLayer, icon.density)
            else -> FlatArtwork(drawable)
        }

    private fun placeholder(density: Float): LoadedIcon {
        val picture = AppCompatResources.getDrawable(context, dev.oneuiproject.oneui.R.drawable.ic_oui_file_type_image)
        return LoadedIcon(picture ?: Color.TRANSPARENT.toDrawable(), density)
    }

    @Suppress("TooGenericExceptionCaught")
    private fun loadPhoneIcon(
        applicationInfo: ApplicationInfo,
        activityName: String,
        density: Float,
    ): LoadedIcon? {
        val packageManager = context.packageManager
        return try {
            val icon =
                if (activityName.isEmpty()) {
                    applicationInfo.loadIcon(packageManager)
                } else {
                    packageManager.getActivityIcon(ComponentName(applicationInfo.packageName, activityName))
                }
            LoadedIcon(icon, density)
        } catch (e: Exception) {
            Log.w("DefaultIconRenderer", "No icon on the phone for ${applicationInfo.packageName}", e)
            null
        }
    }

    private companion object {
        const val MAX_PREVIEW_DP = 276
        const val MAX_PREVIEW_PX = 768
    }
}
