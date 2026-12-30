/*
 * Copyright 2026 mmkaya-ui
 * Lanefork, all rights reserved. Proprietary: no copying, changing or sharing without written
 * permission, see LICENSE.
 */
package com.celzero.bravedns.scheduler

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.io.File

@RunWith(RobolectricTestRunner::class)
class CrashFilesTest {
    @Test
    fun `cleaning up leaves the file the engine writes to`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val folder = checkNotNull(EnhancedBugReport.tombstoneFolder(context.filesDir))
        val old = File(folder, "gocrash_1.txt").apply { createNewFile() }

        val current = checkNotNull(EnhancedBugReport.newGoCrashFile(context))
        assertFalse(old.exists())
        EnhancedBugReport.enforceMaxFiles(context)
        assertTrue(current.exists())
    }
}
