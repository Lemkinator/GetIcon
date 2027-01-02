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
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.content.res.AssetManager
import android.content.res.Configuration
import android.content.res.Resources
import android.content.res.XmlResourceParser
import android.graphics.drawable.AdaptiveIconDrawable
import android.graphics.drawable.Drawable
import android.os.Build.VERSION.SDK_INT
import android.os.Build.VERSION_CODES.S
import android.os.Build.VERSION_CODES.TIRAMISU
import android.util.DisplayMetrics.DENSITY_XXXHIGH
import android.util.Log
import androidx.core.content.res.use
import dagger.hilt.android.qualifiers.ApplicationContext
import de.lemke.geticon.domain.model.IconSource
import java.io.IOException
import javax.inject.Inject
import org.xmlpull.v1.XmlPullParser

/**
 * An app icon and its layer for themed icons, which the platform itself reads only from Android 13. [density] is the screen
 * density that its bitmaps and margins are measured in.
 */
internal class LoadedIcon(
    val drawable: Drawable,
    val density: Float,
    val themedLayer: Drawable? = drawable.platformThemedLayer(),
)

private fun Drawable.platformThemedLayer(): Drawable? = if (SDK_INT >= TIRAMISU && this is AdaptiveIconDrawable) monochrome else null

internal fun LoadedIcon.toArtwork(): IconArtwork =
    when (val picture = drawable.mutate()) {
        is AdaptiveIconDrawable -> layeredArtworkOf(picture, themedLayer, density)
        else -> FlatArtwork(picture)
    }

/** The resources of an icon and of its version for round icons, 0 for none. */
internal data class IconIds(
    val icon: Int,
    val round: Int,
)

/** The icons that an app names in its manifest. [launcher] holds those of its entries in the app list, also switched off ones. */
internal class ManifestIcons(
    val application: IconIds,
    val launcher: Map<String, IconIds>,
) {
    /** The different icons of the entries with their numbers from 1, in the order of the manifest. */
    val numbers: Map<Int, Int> =
        launcher.values
            .map { it.icon }
            .distinct()
            .withIndex()
            .associate { (index, id) -> id to index + 1 }

    /** The icons of the entry that opens [activityName], or those of the app if it has no such entry. */
    fun of(activityName: String): IconIds = launcher[activityName] ?: application

    /** The round icon of the entry that opens [activityName], or that of the app if the entry has none. */
    fun roundOf(activityName: String): Int = of(activityName).round.takeIf { it != 0 } ?: application.round
}

/** Collects the icons of the launcher entries in the order of the manifest, in which an alias comes after its target. */
internal class LauncherIcons(
    private val packageName: String,
    private val application: IconIds,
) {
    private val components = mutableMapOf<String, IconIds>()
    private val launcher = mutableMapOf<String, IconIds>()
    private var openName: String? = null

    val icons: Map<String, IconIds> get() = launcher

    /** Adds an activity, or an alias with its [target]. Without an own icon it has that of its target, or else that of the app. */
    fun openComponent(
        name: String?,
        target: String?,
        icons: IconIds,
    ) {
        val fullName = name?.let(::fullNameOf)
        if (fullName != null) components[fullName] = if (icons.icon != 0) icons else iconsOf(target)
        openName = fullName
    }

    /** Marks the open component as an entry of the app list. Services and queries of other apps can name the same category. */
    fun markLauncher() {
        openName?.let { launcher[it] = components.getValue(it) }
    }

    fun closeComponent() {
        openName = null
    }

    private fun iconsOf(target: String?): IconIds = target?.let { components[fullNameOf(it)] } ?: application

    private fun fullNameOf(name: String): String =
        when {
            name.startsWith('.') -> packageName + name
            '.' !in name -> "$packageName.$name"
            else -> name
        }
}

/** The original icons of an app, which [loadIcon] takes from its resources. */
internal class OriginalIcons(
    val ids: ManifestIcons,
    private val loadIcon: (iconId: Int) -> LoadedIcon?,
) {
    /** Loads the icon [iconId], or returns null when it is 0 or does not load. */
    fun load(iconId: Int): LoadedIcon? =
        if (iconId == 0) null else runCatching { loadIcon(iconId) }.onFailure { Log.w(TAG, "No icon $iconId", it) }.getOrNull()

    fun artwork(iconId: Int): IconArtwork? = load(iconId)?.toArtwork()

    /** The icon of the entry [activityName], named as the original of the app if it looks like that one or cannot be drawn. */
    fun defaultIcon(activityName: String): Pair<IconSource, IconArtwork>? {
        val entry = ids.of(activityName).icon
        val application = ids.application.icon
        if (entry == application) return artwork(application)?.let { IconSource.Original to it }
        val original = comparedIcon(application)
        val current = comparedIcon(entry)
        return when {
            current == null -> original?.let { (artwork) -> IconSource.Original to artwork }
            original != null && !current.second.differsFrom(original.second, SAME_DENSITY_SHARE) -> IconSource.Original to original.first
            else -> IconSource.Current(ids.numbers.getValue(entry)) to current.first
        }
    }

    /** Loads and draws the icon [iconId], or returns null when one of both fails. */
    private fun comparedIcon(iconId: Int): Pair<IconArtwork, ComparedPicture>? =
        runCatching { artwork(iconId)?.let { it to ComparedPicture(it) } }
            .onFailure { Log.w(TAG, "Icon $iconId cannot be drawn", it) }
            .getOrNull()
}

private const val TAG = "OriginalIconLoader"

/** Loads the icons an app ships in its manifest, without the density, round icon or theme pack of this phone. */
class OriginalIconLoader @Inject constructor(
    @param:ApplicationContext private val context: Context,
) {
    /** Reads the manifest of [applicationInfo]. An app whose resources do not open has no icons. */
    internal fun open(applicationInfo: ApplicationInfo): OriginalIcons =
        runCatching {
            val resources = resourcesOf(applicationInfo)
            OriginalIcons(icons(applicationInfo, resources)) { load(resources, it) }
        }.onFailure { Log.w(TAG, "No original icons for ${applicationInfo.packageName}", it) }
            .getOrDefault(OriginalIcons(ManifestIcons(IconIds(icon = 0, round = 0), emptyMap())) { null })

    /**
     * The resources of [applicationInfo] on a screen with the highest density. A higher density for the bitmaps alone does not fit
     * the margins and the gravity in an icon, which keep the density of the screen.
     */
    internal fun resourcesOf(applicationInfo: ApplicationInfo): Resources {
        val configuration = Configuration(context.resources.configuration).apply { densityDpi = DENSITY_XXXHIGH }
        val packageManager = context.packageManager
        return when {
            applicationInfo.sourceDir == context.applicationInfo.sourceDir -> context.createConfigurationContext(configuration).resources
            SDK_INT >= S -> packageManager.getResourcesForApplication(applicationInfo, configuration)
            else -> packageManager.getResourcesForApplication(applicationInfo).run { Resources(assets, displayMetrics, configuration) }
        }
    }

    /** Returns the icons the manifest names; [ApplicationInfo.icon] holds the round icon on phones with round icons. */
    internal fun icons(
        applicationInfo: ApplicationInfo,
        resources: Resources,
    ): ManifestIcons {
        val manifests =
            resources.assets
                .manifests()
                .mapNotNull { manifest -> manifest.use { resources.iconsIn(it, applicationInfo.packageName) } }
                .toList()
        return ManifestIcons(
            application = manifests.map { it.application }.firstOrNull { it.icon != 0 } ?: IconIds(applicationInfo.icon, round = 0),
            launcher = manifests.map { it.launcher }.fold(emptyMap()) { all, launcher -> all + launcher },
        )
    }

    /** Loads the icon [iconId] at the highest density. */
    internal fun load(
        resources: Resources,
        iconId: Int,
    ): LoadedIcon? {
        val drawable = resources.getDrawableForDensity(iconId, DENSITY_XXXHIGH, null) ?: return null
        val density = resources.displayMetrics.density
        val readsThemedLayer = SDK_INT < TIRAMISU && drawable is AdaptiveIconDrawable
        return if (readsThemedLayer) LoadedIcon(drawable, density, resources.themedLayerOf(iconId)) else LoadedIcon(drawable, density)
    }

    /** The manifests of all packages behind these assets: the framework, its overlays, the app and its splits. */
    private fun AssetManager.manifests(): Sequence<XmlResourceParser> {
        var cookie = 1
        return generateSequence {
            try {
                openXmlResourceParser(cookie++, "AndroidManifest.xml")
            } catch (_: IOException) {
                null
            }
        }
    }

    internal fun Resources.iconsIn(
        manifest: XmlResourceParser,
        packageName: String,
    ): ManifestIcons? {
        manifest.skipTo("manifest")
        if (manifest.getAttributeValue(null, "package") != packageName) return null
        manifest.skipTo("application")
        val application = manifest.iconIds(this)
        val launcher = LauncherIcons(packageName, application)
        while (manifest.next() != XmlPullParser.END_DOCUMENT) {
            val tag = manifest.name
            val isComponent = tag == "activity" || tag == "activity-alias"
            if (manifest.eventType == XmlPullParser.END_TAG && isComponent) launcher.closeComponent()
            if (manifest.eventType != XmlPullParser.START_TAG) continue
            if (isComponent) {
                launcher.openComponent(
                    name = manifest.text(this, android.R.attr.name),
                    target = manifest.text(this, android.R.attr.targetActivity),
                    icons = manifest.iconIds(this),
                )
            } else if (tag == "category" && manifest.text(this, android.R.attr.name) == Intent.CATEGORY_LAUNCHER) {
                launcher.markLauncher()
            }
        }
        return ManifestIcons(application, launcher.icons)
    }

    private fun XmlResourceParser.iconIds(resources: Resources) =
        IconIds(resourceId(resources, android.R.attr.icon), resourceId(resources, android.R.attr.roundIcon))

    private fun XmlResourceParser.text(
        resources: Resources,
        attribute: Int,
    ): String? = resources.obtainAttributes(this, intArrayOf(attribute)).use { it.getString(0) }

    private fun Resources.themedLayerOf(iconId: Int): Drawable? =
        runCatching {
            getXml(iconId).use { icon ->
                if (!icon.skipTo("monochrome")) return@use null
                val layerId = icon.resourceId(this, android.R.attr.drawable)
                if (layerId != 0) {
                    getDrawableForDensity(layerId, DENSITY_XXXHIGH, null)
                } else {
                    icon.nextTag()
                    Drawable.createFromXmlInner(this, icon, icon, null)
                }
            }
        }.onFailure { Log.w(TAG, "No themed layer in icon $iconId", it) }.getOrNull()

    private fun XmlPullParser.skipTo(tag: String): Boolean {
        do {
            val event = next()
            if (event == XmlPullParser.START_TAG && name == tag) return true
        } while (event != XmlPullParser.END_DOCUMENT)
        return false
    }

    // By ID: apps can strip the attribute names.
    private fun XmlResourceParser.resourceId(
        resources: Resources,
        attribute: Int,
    ): Int = resources.obtainAttributes(this, intArrayOf(attribute)).use { it.getResourceId(0, 0) }
}
