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
     * Loads the icons of [applicationInfo], falling back to a generic file picture. The first one is the icon that the app list shows
     * for [activityName], which is empty for an APK file. Without [withOthers] it loads only that one.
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
            val originals = Originals(originalIconLoader.open(applicationInfo))
            val shown = shownIcon(originals, applicationInfo, activityName, density)
            if (shown == null) {
                DefaultAppIcon(mapOf(IconSource.Original to artworkOf(placeholder(density))), previewSize, isPlaceholder = true, dispatcher)
            } else {
                val application = originals.load(originals.ids.application.icon)
                val isOriginal = application == null || !shown.differsFrom(application)
                val icons = linkedMapOf((if (isOriginal) IconSource.Original else IconSource.HomeScreen) to shown)
                val alternatives = if (withOthers) icons.addOthers(originals, activityName) else emptyMap()
                DefaultAppIcon(icons.mapValues { it.value.artwork }, previewSize, isPlaceholder = false, dispatcher, alternatives)
            }
        }

    /**
     * The icon of the app list in its best quality: the original one that looks the same, else the one of the phone. The phone can show
     * a round icon, one of a theme or a live one. It shows none for an imported APK.
     */
    private fun shownIcon(
        originals: Originals,
        applicationInfo: ApplicationInfo,
        activityName: String,
        density: Float,
    ): Candidate? {
        val isImported = applicationInfo.sourceDir?.let { apkImporter.isCached(File(it)) } == true
        val phoneIcon by lazy { loadPhoneIcon(applicationInfo, activityName, density)?.let { Candidate(NO_ID, artworkOf(it)) } }
        val ids = originals.ids.of(activityName)
        return sequenceOf(ids.icon, ids.round)
            .mapNotNull(originals::load)
            .firstOrNull { isImported || phoneIcon?.differsFrom(it) != true } ?: phoneIcon
    }

    /** Adds the original and the round icon where they differ, and returns the icons of the other entries of the app, not compared yet. */
    private fun MutableMap<IconSource, Candidate>.addOthers(
        originals: Originals,
        activityName: String,
    ): Map<IconSource, () -> IconArtwork?> {
        val application = originals.ids.application.icon
        val round = originals.ids.of(activityName).round
        for ((source, id) in listOf(IconSource.Original to application, IconSource.Round to round)) {
            val candidate = originals.load(id) ?: continue
            if (values.all(candidate::differsFrom)) put(source, candidate)
        }
        return originals.alternatives(except = values.map { it.id } + application + round)
    }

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

    /** An icon of the app with its resource [id], or [NO_ID] for the icon of the phone. */
    private class Candidate(
        val id: Int,
        val artwork: IconArtwork,
    ) {
        private val picture by lazy { ComparedPicture(artwork) }

        fun differsFrom(other: Candidate): Boolean = picture.differsFrom(other.picture)
    }

    /** The original icons of an app, each loaded once, except for the alternatives. */
    private inner class Originals(
        private val icons: OriginalIcons,
    ) {
        private val loaded = mutableMapOf<Int, Candidate?>()

        val ids: ManifestIcons get() = icons.ids

        fun load(id: Int): Candidate? = loaded.getOrPut(id) { icons.load(id)?.let { Candidate(id, artworkOf(it)) } }

        /** The icons of the other entries of the app, numbered in the order of the manifest. */
        fun alternatives(except: List<Int>): Map<IconSource, () -> IconArtwork?> =
            (
                ids.launcher.values
                    .map { it.icon }
                    .distinct() - except.toSet()
            ).withIndex()
                .associate { (index, id) -> IconSource.Alternative(index + 1) to { icons.load(id)?.let(::artworkOf) } }
    }

    private companion object {
        const val NO_ID = 0
        const val MAX_PREVIEW_DP = 276
        const val MAX_PREVIEW_PX = 768
    }
}
