/*
 * Copyright 2026 mmkaya-ui
 * Lanefork, all rights reserved. Proprietary: no copying, changing or sharing without written
 * permission, see LICENSE.
 */
package com.celzero.bravedns.service

import android.app.Application
import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import androidx.test.core.app.ApplicationProvider
import com.celzero.bravedns.BuildConfig
import java.io.IOException
import java.net.InetAddress
import java.net.ServerSocket
import kotlin.concurrent.thread
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.koin.core.context.startKoin
import org.koin.core.context.stopKoin
import org.koin.dsl.module
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
class NewVersionTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val settings by lazy { PersistentState(context) }
    private val notes = context.getSystemService(NotificationManager::class.java)

    @Before
    fun start() {
        stopKoin()
        startKoin { modules(module { single { settings } }) }
        shadowOf(context as Application).grantPermissions(android.Manifest.permission.POST_NOTIFICATIONS)
    }

    @After fun stop() = stopKoin()

    /** What a server that gives [reply] was asked, and what the app made of the reply. */
    private fun ask(vararg reply: String): Pair<List<String>, Result<String?>> =
        ServerSocket(0, 1, InetAddress.getByName("127.0.0.1")).use { server ->
            val heard = mutableListOf<String>()
            val answering = thread {
                server.accept().use { s ->
                    val lines = s.getInputStream().bufferedReader()
                    while (true) heard += lines.readLine()?.ifEmpty { null } ?: break
                    s.getOutputStream().run { write((reply.joinToString("\r\n") + "\r\n\r\n").toByteArray()); flush() }
                }
            }
            val said = runCatching { NewVersion.ask("http://127.0.0.1:${server.localPort}/releases/latest") }
            answering.join(5000)
            heard to said
        }

    @Test
    fun `it reads the version from where GitHub forwards to, and tells GitHub nothing about the phone`() {
        val (heard, said) = ask("HTTP/1.1 302 Found", "Location: https://github.com/mmkaya-ui/lanefork/releases/tag/v0.91")
        assertEquals("0.91", said.getOrThrow())
        assertTrue(heard.first().startsWith("HEAD /releases/latest"))
        assertEquals(listOf("User-Agent: Lanefork"), heard.filter { it.startsWith("User-Agent") })
        val sent = heard.drop(1).map { it.substringBefore(':') }.toSet()
        assertTrue("$sent", setOf("User-Agent", "Host", "Accept", "Connection", "Accept-Encoding").containsAll(sent))
    }

    @Test
    fun `an answer without a version is none, and an error is tried again later`() {
        assertNull(ask("HTTP/1.1 302 Found", "Location: https://github.com/mmkaya-ui/lanefork/releases").second.getOrThrow())
        assertNull(ask("HTTP/1.1 302 Found", "Location: https://github.com/x/y/releases/tag/<b>hello</b>").second.getOrThrow())
        assertTrue(ask("HTTP/1.1 503 Service Unavailable").second.exceptionOrNull() is IOException)
    }

    @Test
    fun `versions are compared by their numbers`() {
        assertTrue(NewVersion.isNewer("0.91", "0.90"))
        assertTrue(NewVersion.isNewer("0.100", "0.99"))
        assertTrue(NewVersion.isNewer("1.0", "0.99"))
        assertTrue(NewVersion.isNewer("0.90.1", "0.90"))
        listOf("0.90", "0.90.0", "0.89", "", "latest", "0.91-beta", "99999999999.1").forEach { assertFalse(it, NewVersion.isNewer(it, "0.90")) }
        assertNotNull("the number of this version must be one that can be compared", NewVersion.numberOf(BuildConfig.VERSION_NAME.substringBefore('-')))
    }

    @Test
    fun `a newer version is told once, and never by the edition for Google Play`() {
        assertEquals(BuildConfig.AD_BLOCKING, BuildConfig.UPDATE_NOTICE)
        NewVersion.found(context, null)
        NewVersion.found(context, BuildConfig.VERSION_NAME.substringBefore('-'))
        assertEquals(0, notes.activeNotifications.size)
        NewVersion.found(context, "99.1")
        assertEquals(if (BuildConfig.UPDATE_NOTICE) "99.1" else null, NewVersion.waiting())
        assertEquals(if (BuildConfig.UPDATE_NOTICE) 1 else 0, notes.activeNotifications.size)
        notes.cancelAll()
        NewVersion.found(context, "99.1")
        assertEquals(0, notes.activeNotifications.size)
    }

    @Test
    fun `not now holds until the next version, and off means off`() {
        NewVersion.found(context, "99.1")
        NewVersion.later()
        assertNull(NewVersion.waiting())
        NewVersion.found(context, "99.2")
        assertEquals(if (BuildConfig.UPDATE_NOTICE) "99.2" else null, NewVersion.waiting())
        settings.versionNote = false
        assertNull(NewVersion.waiting())
    }

    @Test
    fun `the page that opens is always ours`() {
        settings.newestVersion = "99.1"
        val page = NewVersion.page()
        assertEquals(Intent.ACTION_VIEW, page.action)
        assertEquals("https://github.com/mmkaya-ui/lanefork/releases/latest", page.dataString)
    }
}
