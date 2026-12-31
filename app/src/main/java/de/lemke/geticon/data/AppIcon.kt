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

import android.graphics.Bitmap
import android.graphics.drawable.Drawable
import androidx.core.graphics.drawable.toBitmap
import de.lemke.geticon.domain.model.IconKind
import de.lemke.geticon.domain.model.IconStyle
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/** One loaded app icon. */
interface AppIcon {
    val kind: IconKind

    /** The largest size at which the icon stays sharp in [style], or null when it is sharp at every size. */
    fun sharpUpTo(style: IconStyle): Int?

    /** Draws the icon in [style] for the screen; the size of [style] plays no part. */
    suspend fun preview(style: IconStyle): Bitmap

    /** Draws the icon in [style] at its size. */
    suspend fun render(style: IconStyle): Bitmap
}

/** Draws [artwork] on [dispatcher], one bitmap at a time, because drawables are not thread-safe. */
internal class DefaultAppIcon(
    private val artwork: IconArtwork,
    private val previewSize: Int,
    private val dispatcher: CoroutineDispatcher,
) : AppIcon {
    private val mutex = Mutex()

    override val kind: IconKind = artwork.kind

    override fun sharpUpTo(style: IconStyle): Int? = artwork.sharpUpTo(style)

    override suspend fun preview(style: IconStyle): Bitmap = render(style.copy(size = previewSize))

    override suspend fun render(style: IconStyle): Bitmap = withContext(dispatcher) { mutex.withLock { artwork.draw(style) } }
}

/** The pictures an app icon consists of. [sharpUpTo] never touches a drawable, so it is safe while [draw] runs. */
internal sealed interface IconArtwork {
    val kind: IconKind

    fun sharpUpTo(style: IconStyle): Int?

    fun draw(style: IconStyle): Bitmap
}

/** An icon without layers, and its version in the shape of the icon tray if the phone has one. */
internal class FlatArtwork(
    private val drawable: Drawable,
    private val trayIcon: Drawable?,
) : IconArtwork {
    private val sharpUpTo = drawable.sharpUpTo()
    private val trayIconSharpUpTo = trayIcon?.sharpUpTo()

    override val kind = if (trayIcon == null) IconKind.LEGACY else IconKind.MASKABLE

    override fun sharpUpTo(style: IconStyle): Int? = if (style.maskEnabled && trayIcon != null) trayIconSharpUpTo else sharpUpTo

    override fun draw(style: IconStyle): Bitmap = (trayIcon?.takeIf { style.maskEnabled } ?: drawable).toBitmap(style.size, style.size)

    private fun Drawable.sharpUpTo(): Int? {
        setBounds(0, 0, MEASURED_SIDE, MEASURED_SIDE)
        return sharpUpTo(visibleWidth = MEASURED_SIDE.toFloat())
    }

    private companion object {
        const val MEASURED_SIDE = 1024
    }
}
