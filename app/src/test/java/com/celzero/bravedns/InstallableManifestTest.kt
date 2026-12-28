/*
 * Copyright 2026 mmkaya-ui
 * Rethink Multi additions, all rights reserved. Ask before you use this, and name the source:
 * see LICENSE-ADDITIONS.md.
 */
package com.celzero.bravedns

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Play Protect refuses apps from outside a store that declare any of these. */
class InstallableManifestTest {
    @Test
    fun `no manifest declares what Play Protect blocks`() {
        val blocked =
            listOf("BIND_ACCESSIBILITY_SERVICE", "BIND_NOTIFICATION_LISTENER_SERVICE", "RECEIVE_SMS", "READ_SMS")
        val manifests = File("src").walk().filter { it.name == "AndroidManifest.xml" }.toList()
        assertTrue(manifests.any { it.path.contains("full") })
        val found = manifests.flatMap { file -> file.readText().let { text -> blocked.filter { it in text }.map { "${file.path}: $it" } } }
        assertEquals(emptyList<String>(), found)
    }
}
