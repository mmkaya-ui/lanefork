/*
 * Copyright 2026 mmkaya-ui
 *
 * Lanefork, all rights reserved. Proprietary: no copying, changing or sharing without written
 * permission, see LICENSE.
 */
package com.celzero.bravedns.ui.compose.controls

import android.app.Application
import androidx.compose.ui.graphics.Color
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Text on a button can be read, whatever two colors an old style puts together. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
class ReadableTextTest {
    @Test
    fun `text that is too close to its ground turns white or black`() {
        assertEquals(Color.White, Color(0xFF111111).readableOn(Color(0xFF0B5CB5)))
        assertEquals(Color.Black, Color(0xFFEEEEEE).readableOn(Color(0xFF5AB8F0)))
        assertEquals(Color.White, Color(0xFF0B5CB5).readableOn(Color(0xFF0B5CB5)))
    }

    @Test
    fun `a color that can be read stays, and so does one on a clear ground`() {
        val blue = Color(0xFF0B5CB5)
        assertEquals(blue, blue.readableOn(Color.White))
        assertEquals(blue, blue.readableOn(Color.Transparent))
        assertEquals(blue, blue.readableOn(blue.copy(alpha = .12f)))
    }
}
