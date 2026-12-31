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

import android.graphics.BitmapShader
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Shader
import androidx.core.graphics.applyCanvas
import androidx.core.graphics.createBitmap

private const val DARK_CELL_COLOR = 0xFFD9D9D9.toInt()

/** The pattern that stands for transparent, of squares with a side of [cell] pixels. */
internal fun checkerboardShader(cell: Int): Shader {
    val tile =
        createBitmap(cell * 2, cell * 2).applyCanvas {
            val side = cell.toFloat()
            val paint = Paint().apply { color = DARK_CELL_COLOR }
            drawColor(Color.WHITE)
            drawRect(0f, 0f, side, side, paint)
            drawRect(side, side, side * 2, side * 2, paint)
        }
    return BitmapShader(tile, Shader.TileMode.REPEAT, Shader.TileMode.REPEAT)
}
