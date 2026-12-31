/*
 * Copyright 2026 mmkaya-ui
 * Lanefork, all rights reserved. Proprietary: no copying, changing or sharing without written
 * permission, see LICENSE.
 */
package com.celzero.bravedns.service

import java.io.File
import java.io.IOException
import java.security.GeneralSecurityException
import java.security.ProviderException
import javax.crypto.KeyGenerator
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(application = android.app.Application::class)
class ConfigSealerTest {
    @get:Rule val folder = TemporaryFolder()

    private val original = ConfigSealer.keys
    private val key = KeyGenerator.getInstance("AES").apply { init(256) }.generateKey()
    private val config = "[Interface]\nPrivateKey = secret\n".toByteArray()
    private val file by lazy { File(folder.root, "wg1.conf") }

    @Before fun useKey() { ConfigSealer.keys = { key } }

    @After fun restore() { ConfigSealer.keys = original }

    @Test
    fun `stored config is unreadable and comes back whole`() = runBlocking {
        WireguardConfigFileManager.write(file, config)
        assertFalse(String(file.readBytes(), Charsets.ISO_8859_1).contains("secret"))
        assertArrayEquals(config, WireguardConfigFileManager.read(file))
        assertEquals(listOf("wg1.conf"), folder.root.list()!!.toList())
    }

    @Test
    fun `configs of older versions are read and then encrypted`() = runBlocking {
        assumeTrue("Windows does not replace a file the way Android does", File.separatorChar == '/')
        file.writeBytes(config)
        assertArrayEquals(config, WireguardConfigFileManager.read(file))
        WireguardConfigFileManager.sealIfPlain(file)
        assertTrue(ConfigSealer.isSealed(file.readBytes()))
        val sealed = file.readBytes()
        WireguardConfigFileManager.sealIfPlain(file)
        assertArrayEquals(sealed, file.readBytes())
        assertArrayEquals(config, WireguardConfigFileManager.read(file))
    }

    @Test
    fun `a broken keystore never costs a config`() = runBlocking {
        assumeTrue("Windows does not replace a file the way Android does", File.separatorChar == '/')
        ConfigSealer.keys = { throw ProviderException("keystore is broken") }
        WireguardConfigFileManager.write(file, config)
        assertArrayEquals(config, WireguardConfigFileManager.read(file))

        // encrypts, but could not decrypt again
        ConfigSealer.keys = { create -> if (create) key else null }
        WireguardConfigFileManager.write(file, config)
        assertArrayEquals(config, file.readBytes())
    }

    @Test
    fun `a busy keystore is asked again and a lost key is an error`() = runBlocking {
        WireguardConfigFileManager.write(file, config)
        var calls = 0
        ConfigSealer.keys = { if (++calls == 1) throw ProviderException("busy") else key }
        assertArrayEquals(config, WireguardConfigFileManager.read(file))

        ConfigSealer.keys = { null }
        assertThrows(IOException::class.java) { runBlocking { WireguardConfigFileManager.read(file) } }
        assertTrue(file.exists())
    }

    @Test
    fun `changed, shortened or swapped files are refused`() {
        val sealed = ConfigSealer.seal(config, "wg1.conf")
        assertArrayEquals(config, ConfigSealer.open(sealed, "wg1.conf"))
        assertThrows(GeneralSecurityException::class.java) { ConfigSealer.open(sealed, "wg2.conf") }
        assertThrows(GeneralSecurityException::class.java) { ConfigSealer.open(sealed.copyOf(sealed.size - 1), "wg1.conf") }
        assertThrows(GeneralSecurityException::class.java) { ConfigSealer.open(sealed.copyOf(8), "wg1.conf") }
        sealed[sealed.size - 1] = (sealed.last() + 1).toByte()
        assertThrows(GeneralSecurityException::class.java) { ConfigSealer.open(sealed, "wg1.conf") }
    }
}
