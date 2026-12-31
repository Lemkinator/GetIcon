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

/** Loads the icon an app ships in its manifest, without the density, round icon or theme pack of this phone. */
class OriginalIconLoader @Inject constructor(
    @param:ApplicationContext private val context: Context,
) {
    /** Loads the original icon of [applicationInfo], or returns null when the app has none that loads. */
    internal fun load(applicationInfo: ApplicationInfo): LoadedIcon? =
        runCatching {
            val resources = resourcesOf(applicationInfo)
            load(resources, iconId(applicationInfo, resources))
        }.onFailure { Log.w(TAG, "No original icon for ${applicationInfo.packageName}", it) }.getOrNull()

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

    /** Returns the icon the manifest names; [ApplicationInfo.icon] holds the round icon on phones with round icons. */
    internal fun iconId(
        applicationInfo: ApplicationInfo,
        resources: Resources,
    ): Int =
        resources.assets
            .manifests()
            .map { manifest -> manifest.use { resources.iconIdIn(it, applicationInfo.packageName) } }
            .firstOrNull { it != 0 } ?: applicationInfo.icon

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

    private fun Resources.iconIdIn(
        manifest: XmlResourceParser,
        packageName: String,
    ): Int {
        manifest.skipTo("manifest")
        if (manifest.getAttributeValue(null, "package") != packageName) return 0
        manifest.skipTo("application")
        return manifest.resourceId(this, android.R.attr.icon)
    }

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

    private companion object {
        const val TAG = "OriginalIconLoader"
    }
}
