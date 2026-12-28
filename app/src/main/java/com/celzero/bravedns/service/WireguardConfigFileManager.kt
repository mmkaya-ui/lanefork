// Changed for Rethink Multi in 2026, see NOTICE.
/*
 * Copyright 2026 RethinkDNS and its authors
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 * https://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */
package com.celzero.bravedns.service

import android.content.Context
import com.celzero.bravedns.util.Constants.Companion.WIREGUARD_FOLDER_NAME
import com.celzero.bravedns.util.Logger
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.io.IOException

/**
 * Reads and writes the WireGuard configs under `files/wireguard/`.
 *
 * They hold private keys and are encrypted with [ConfigSealer]. Losing a VPN is worse than
 * keeping its file in the app's private storage unencrypted: a file is only sealed after it was
 * read back, is replaced in one step, and stays plain where the keystore does not work.
 */
object WireguardConfigFileManager {
    private const val LOG_TAG = "WgConfigFileMgr"
    private const val READ_ATTEMPTS = 3
    private const val READ_RETRY_MS = 200L

    /** Creates the directory if it does not exist. */
    fun getConfigDirectory(ctx: Context): File =
        File(ctx.filesDir, WIREGUARD_FOLDER_NAME).apply { mkdirs() }

    /** @throws IOException if the file cannot be written; the previous one is then unchanged */
    suspend fun write(ctx: Context, cfg: String, fileName: String): File {
        val file = File(getConfigDirectory(ctx), fileName)
        write(file, cfg.toByteArray())
        return file
    }

    /** @throws IOException if the file cannot be written; the previous one is then unchanged */
    suspend fun write(file: File, cfg: ByteArray) = withContext(Dispatchers.IO) {
        file.parentFile?.mkdirs()
        val temp = File(file.path + ".tmp")
        try {
            FileOutputStream(temp).use {
                it.write(sealed(cfg, file.name) ?: cfg)
                it.fd.sync()
            }
            if (!temp.renameTo(file)) throw IOException("could not replace ${file.name}")
        } finally {
            temp.delete()
        }
    }

    /** @throws IOException if the file cannot be read or decrypted */
    suspend fun read(file: File): ByteArray = withContext(Dispatchers.IO) {
        val bytes = file.readBytes()
        if (!ConfigSealer.isSealed(bytes)) return@withContext bytes
        var failure: Exception? = null
        // the keystore is a service of its own and may be busy, above all after a restart
        repeat(READ_ATTEMPTS) { attempt ->
            if (attempt > 0) delay(READ_RETRY_MS)
            try {
                return@withContext ConfigSealer.open(bytes, file.name)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                failure = e
            }
        }
        throw IOException("could not decrypt ${file.name}", failure)
    }

    /** Encrypts a file that was stored plain by an older version, or when the keystore failed. */
    suspend fun sealIfPlain(file: File) {
        try {
            val bytes = withContext(Dispatchers.IO) { file.readBytes() }
            if (bytes.isNotEmpty() && !ConfigSealer.isSealed(bytes)) write(file, bytes)
        } catch (e: IOException) {
            Logger.w(LOG_TAG, "could not encrypt ${file.name}: ${e.message}")
        }
    }

    /** @return true if the file was deleted or did not exist */
    fun delete(file: File): Boolean = !file.exists() || file.delete()

    private fun sealed(plain: ByteArray, name: String): ByteArray? =
        try {
            ConfigSealer.seal(plain, name).takeIf { ConfigSealer.open(it, name).contentEquals(plain) }
        } catch (e: Exception) {
            Logger.w(LOG_TAG, "keystore does not work, $name is stored without encryption: ${e.message}")
            null
        }
}
