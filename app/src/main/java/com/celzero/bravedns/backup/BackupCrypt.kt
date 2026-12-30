/*
 * Copyright 2026 mmkaya-ui
 * Lanefork, all rights reserved. Proprietary: no copying, changing or sharing without written
 * permission, see LICENSE.
 */
package com.celzero.bravedns.backup

import java.io.DataInputStream
import java.io.EOFException
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.nio.ByteBuffer
import java.security.GeneralSecurityException
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.Mac
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

/**
 * Backups under a password. A backup holds the private keys of all VPNs, and usually ends up in a
 * cloud folder or on a computer.
 *
 * The file is cut into pieces of [PIECE] bytes, each sealed with AES-256-GCM. The nonce of a piece
 * holds its number and whether it is the last one, so none can be left out, swapped or added, and
 * nothing is handed on before it was checked. The key comes from the password with
 * PBKDF2-HMAC-SHA256; its cost is written in the file, so it can be raised later.
 */
object BackupCrypt {
    private val MAGIC = "LFBK1".toByteArray(Charsets.US_ASCII)
    private const val ROUNDS = 600_000
    private const val MAX_ROUNDS = 10_000_000
    private const val SALT = 16
    private const val PREFIX = 7
    private const val HEAD = 5 + 4 + SALT + PREFIX
    private const val PIECE = 64 * 1024
    private const val TAG = 16

    class WrongPassword : IOException("wrong password, or the file is damaged")

    // Handed from the screen to the worker. WorkManager would write it to its database.
    @Volatile private var password: CharArray? = null

    fun hand(value: CharArray?) {
        password = value
    }

    /** The password for the work that starts now; null when there is none, or the app was restarted in between. */
    fun take(): CharArray? = password.also { password = null }

    /** Whether a file that begins with [head] is under a password. */
    fun isLocked(head: ByteArray): Boolean = head.size >= MAGIC.size && MAGIC.indices.all { head[it] == MAGIC[it] }

    fun isLocked(input: InputStream): Boolean = isLocked(input.upTo(MAGIC.size))

    @Throws(IOException::class, GeneralSecurityException::class)
    fun lock(input: InputStream, output: OutputStream, password: CharArray, rounds: Int = ROUNDS) {
        val random = ByteArray(SALT + PREFIX).also { SecureRandom().nextBytes(it) }
        val head = ByteBuffer.allocate(HEAD).put(MAGIC).putInt(rounds).put(random).array()
        output.write(head)
        val key = keyOf(password, head, rounds)
        var piece = input.upTo(PIECE)
        var number = 0
        while (true) {
            val next = if (piece.size == PIECE) input.upTo(PIECE) else ByteArray(0)
            output.write(cipher(Cipher.ENCRYPT_MODE, key, head, number++, next.isEmpty()).doFinal(piece))
            if (next.isEmpty()) return
            piece = next
        }
    }

    /** @throws WrongPassword also for a file that was changed or cut off */
    @Throws(IOException::class, GeneralSecurityException::class)
    fun unlock(input: InputStream, output: OutputStream, password: CharArray) = unlock(input, password) { output.write(it) }

    /** Checks [password] against the beginning of the file. */
    fun opens(input: InputStream, password: CharArray): Boolean =
        try {
            unlock(input, password, onlyFirst = true) {}
            true
        } catch (_: WrongPassword) {
            false
        }

    private inline fun unlock(input: InputStream, password: CharArray, onlyFirst: Boolean = false, use: (ByteArray) -> Unit) {
        val head = ByteArray(HEAD)
        try {
            DataInputStream(input).readFully(head)
        } catch (_: EOFException) {
            throw WrongPassword()
        }
        val rounds = ByteBuffer.wrap(head, MAGIC.size, 4).int
        if (!isLocked(head) || rounds !in 1..MAX_ROUNDS) throw WrongPassword()
        val key = keyOf(password, head, rounds)
        var piece = input.upTo(PIECE + TAG)
        var number = 0
        while (true) {
            val next = if (piece.size == PIECE + TAG) input.upTo(PIECE + TAG) else ByteArray(0)
            if (piece.size < TAG) throw WrongPassword()
            val open = cipher(Cipher.DECRYPT_MODE, key, head, number++, next.isEmpty())
            val plain = try {
                open.doFinal(piece)
            } catch (e: Exception) {
                // phones differ in what they throw for a piece that does not pass the check
                throw WrongPassword().apply { initCause(e) }
            }
            use(plain)
            if (onlyFirst || next.isEmpty()) return
            piece = next
        }
    }

    private fun cipher(mode: Int, key: SecretKeySpec, head: ByteArray, number: Int, last: Boolean): Cipher {
        val nonce = ByteBuffer.allocate(12).put(head, HEAD - PREFIX, PREFIX).putInt(number).put(if (last) 1 else 0).array()
        return Cipher.getInstance("AES/GCM/NoPadding").apply {
            init(mode, key, GCMParameterSpec(TAG * 8, nonce))
            updateAAD(head)
        }
    }

    private fun keyOf(password: CharArray, head: ByteArray, rounds: Int): SecretKeySpec {
        val salt = head.copyOfRange(MAGIC.size + 4, MAGIC.size + 4 + SALT)
        return SecretKeySpec(pbkdf2(password, salt, rounds), "AES")
    }

    // the first and only block: the key is as long as the hash. Android has this itself from version 8 on
    internal fun pbkdf2(password: CharArray, salt: ByteArray, rounds: Int): ByteArray {
        val mac = Mac.getInstance("HmacSHA256")
        val secret = String(password).toByteArray(Charsets.UTF_8)
        mac.init(SecretKeySpec(secret, "HmacSHA256"))
        mac.update(salt)
        val u = mac.doFinal(byteArrayOf(0, 0, 0, 1))
        val sum = u.copyOf()
        repeat(rounds - 1) {
            mac.update(u)
            mac.doFinal(u, 0)
            for (i in sum.indices) sum[i] = (sum[i].toInt() xor u[i].toInt()).toByte()
        }
        return sum
    }

    /** Reads [size] bytes, or what is left; a single read may return less than there is. */
    private fun InputStream.upTo(size: Int): ByteArray {
        val bytes = ByteArray(size)
        var have = 0
        while (have < size) {
            val n = read(bytes, have, size - have)
            if (n < 0) break
            have += n
        }
        return if (have == size) bytes else bytes.copyOf(have)
    }
}
