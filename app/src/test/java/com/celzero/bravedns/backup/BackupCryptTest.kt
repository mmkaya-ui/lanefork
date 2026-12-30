/*
 * Copyright 2026 mmkaya-ui
 * Lanefork, all rights reserved. Proprietary: no copying, changing or sharing without written
 * permission, see LICENSE.
 */
package com.celzero.bravedns.backup

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.InputStream
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.PBEKeySpec
import kotlin.random.Random

class BackupCryptTest {
    private val password = "köşe 42".toCharArray()

    private fun lock(plain: ByteArray) =
        ByteArrayOutputStream().also { BackupCrypt.lock(ByteArrayInputStream(plain), it, password, rounds = 10) }.toByteArray()

    private fun unlock(locked: InputStream, with: CharArray = password) =
        ByteArrayOutputStream().also { BackupCrypt.unlock(locked, it, with) }.toByteArray()

    @Test
    fun `files of every size come back as they were`() {
        listOf(0, 1, 65535, 65536, 65537, 131072, 200_000).forEach { size ->
            val plain = Random(size).nextBytes(size)
            val locked = lock(plain)
            assertTrue(BackupCrypt.isLocked(ByteArrayInputStream(locked)))
            assertArrayEquals("$size bytes", plain, unlock(ByteArrayInputStream(locked)))
        }
    }

    @Test
    fun `a stream that hands out little at a time is read to its end`() {
        val plain = Random(1).nextBytes(150_000)
        val slow = object : InputStream() {
            val from = ByteArrayInputStream(lock(plain))
            override fun read() = from.read()
            override fun read(b: ByteArray, off: Int, len: Int) = from.read(b, off, minOf(len, 1000))
        }
        assertArrayEquals(plain, unlock(slow))
    }

    @Test
    fun `another password does not open it`() {
        val locked = lock(ByteArray(100_000))
        assertTrue(BackupCrypt.opens(ByteArrayInputStream(locked), password))
        assertFalse(BackupCrypt.opens(ByteArrayInputStream(locked), "köşe 43".toCharArray()))
        assertThrows(BackupCrypt.WrongPassword::class.java) { unlock(ByteArrayInputStream(locked), "x".toCharArray()) }
    }

    @Test
    fun `a file that was changed, cut off or put together anew is refused`() {
        val locked = lock(Random(2).nextBytes(150_000))
        val head = 32
        val piece = 65536 + 16
        val swapped = locked.copyOfRange(0, head) + locked.copyOfRange(head + piece, head + 2 * piece) +
            locked.copyOfRange(head, head + piece) + locked.copyOfRange(head + 2 * piece, locked.size)
        val bad = listOf(
            locked.copyOf(head + 2 * piece), locked.copyOf(head + piece), locked.copyOf(head), locked.copyOf(10), ByteArray(0),
            swapped, locked + 0, *listOf(6, 12, 30, head, head + piece, locked.size - 1).map { at ->
                locked.copyOf().also { it[at] = (it[at].toInt() xor 1).toByte() }
            }.toTypedArray()
        )
        bad.forEachIndexed { i, b -> assertThrows("no. $i", BackupCrypt.WrongPassword::class.java) { unlock(ByteArrayInputStream(b)) } }
    }

    @Test
    fun `an ordinary backup is not taken for a locked one`() {
        assertFalse(BackupCrypt.isLocked(ByteArrayInputStream(byteArrayOf(0x50, 0x4b, 3, 4, 20, 0))))
        assertFalse(BackupCrypt.isLocked(ByteArrayInputStream(ByteArray(0))))
    }

    @Test
    fun `the key is the one that everybody else computes`() {
        val salt = Random(3).nextBytes(16)
        val spec = PBEKeySpec("correct horse".toCharArray(), salt, 1000, 256)
        val expected = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).encoded
        assertArrayEquals(expected, BackupCrypt.pbkdf2("correct horse".toCharArray(), salt, 1000))
    }

    @Test
    fun `the password is handed over once`() {
        BackupCrypt.hand(password)
        assertEquals(password, BackupCrypt.take())
        assertNull(BackupCrypt.take())
    }
}
