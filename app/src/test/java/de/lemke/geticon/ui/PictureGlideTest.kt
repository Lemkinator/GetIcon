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

package de.lemke.geticon.ui

import android.app.Activity
import android.app.Application
import android.os.Looper
import android.view.View
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.kotest.matchers.shouldBe
import java.time.Duration
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@RunWith(AndroidJUnit4::class)
@Config(application = Application::class, sdk = [36])
class PictureGlideTest {
    private val view =
        View(
            Robolectric.buildActivity(Activity::class.java).setup().get(),
        ).also { (it.context as Activity).setContentView(it) }
    private val glide = PictureGlide(view)

    private fun placeAt(top: Int) = view.layout(0, top, 10, top + 10)

    @Test
    fun `an expected move starts at the old place`() {
        placeAt(100)
        glide.expectMove()
        placeAt(100)
        view.translationY shouldBe 0f
        placeAt(40)
        view.translationY shouldBe 60f
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(1))
        view.translationY shouldBe 0f
    }

    @Test
    fun `a second move starts where the first one is`() {
        placeAt(100)
        glide.expectMove()
        placeAt(40)
        glide.expectMove()
        placeAt(100)
        view.translationY shouldBe 0f
    }

    @Test
    fun `any other move shows at once`() {
        placeAt(100)
        placeAt(40)
        view.translationY shouldBe 0f
    }

    @Test
    fun `a move that comes too late shows at once`() {
        placeAt(100)
        glide.expectMove()
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(500))
        placeAt(40)
        view.translationY shouldBe 0f
    }
}
