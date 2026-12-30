/*
 * Copyright 2026 mmkaya-ui
 * Lanefork, all rights reserved. Proprietary: no copying, changing or sharing without written
 * permission, see LICENSE.
 */
package com.celzero.bravedns.ui.activity

import com.celzero.bravedns.ui.compose.wireguard.qrCode
import com.celzero.bravedns.shadows.ShadowBackend
import com.celzero.bravedns.wireguard.Config
import com.celzero.firestack.backend.Backend
import com.google.zxing.BinaryBitmap
import com.google.zxing.RGBLuminanceSource
import com.google.zxing.common.HybridBinarizer
import com.google.zxing.qrcode.QRCodeReader
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkStatic
import io.mockk.unmockkAll
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/** What another device reads is the VPN that was exported. */
@RunWith(RobolectricTestRunner::class)
@org.robolectric.annotation.Config(application = android.app.Application::class, sdk = [28], shadows = [ShadowBackend::class])
class VpnExportTest {
    @Before
    fun keys() {
        // the engine makes them out of their text, and gives the same text back
        mockkStatic(Backend::class)
        every { Backend.newWgPrivateKeyOf(any()) } answers {
            val text = firstArg<String>()
            mockk(relaxed = true) { every { base64() } returns text; every { hex() } returns "hex of $text" }
        }
    }

    @After fun tearDown() = unmockkAll()

    private val key = "yAnz5TF+lXXJte14tji3zlMNq+hd2rYUIgJBgB3fBmk="
    private val other = "xTIBA5rboUvnH4htodjb6e697QjLERt1NAB4mZqp8Dg="

    private val file = """
        [Interface]
        Address = 10.2.0.2/32, fd00::2/128
        DNS = 10.2.0.1, example.net
        MTU = 1380
        PrivateKey = $key
        Jc = 4
        Jmin = 40
        Jmax = 70

        [Peer]
        AllowedIPs = 0.0.0.0/0, ::/0
        Endpoint = 192.0.2.10:51820
        PersistentKeepalive = 25
        PreSharedKey = $other
        PublicKey = $other
    """.trimIndent()

    private fun read(text: String) = Config.parse(text.byteInputStream())

    @Test
    fun `the file says the same as the vpn it came from`() = runBlocking {
        val first = read(file).toWgQuickString()
        // another way to write the same is fine: no space after a comma, an address in full
        fun lines(text: String) = text.lines().filter { '=' in it }.map { it.replace("fd00:0:0:0:0:0:0:2", "fd00::2").replace("0:0:0:0:0:0:0:0", "::").replace(" ", "").lowercase() }.toSet()
        assertEquals(lines(file), lines(first))
        assertEquals(first, read(first).toWgQuickString())
        assertEquals(read(file).toWgUserspaceString(), read(first).toWgUserspaceString())
    }

    @Test
    fun `the qr code holds the whole file`() {
        val text = read(file).toWgQuickString()
        val qr = qrCode(text)!!
        val dots = IntArray(qr.width * qr.height).also { qr.getPixels(it, 0, qr.width, 0, 0, qr.width, qr.height) }
        assertEquals(text, QRCodeReader().decode(BinaryBitmap(HybridBinarizer(RGBLuminanceSource(qr.width, qr.height, dots)))).text)
    }

    @Test
    fun `the name of the file is one that wireguard takes`() {
        val names = mapOf("Sweden" to "Sweden.conf", "Evim / İstanbul" to "Evim-stanbul.conf", "a very long name of a server" to "a-very-long-nam.conf", "日本" to "vpn.conf", "" to "vpn.conf", "../x" to "x.conf")
        for ((name, wanted) in names) {
            assertEquals(wanted, VpnExportActivity.fileName(name))
            assertTrue(wanted.removeSuffix(".conf").matches(Regex("[a-zA-Z0-9_=+.-]{1,15}")))
        }
    }
}
