/*
 * Copyright 2026 mmkaya-ui
 * Rethink Multi additions, all rights reserved. Ask before you use this, and name the source:
 * see LICENSE-ADDITIONS.md.
 */
package com.celzero.bravedns.service

import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import java.security.KeyStore
import javax.crypto.AEADBadTagException
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * Encrypts the files with the VPN private keys. The encryption key is made inside Android's
 * keystore and never leaves it, so a copied file is of no use on another device.
 *
 * Layout: [MAGIC], length of the iv, iv, AES-GCM ciphertext. The file name is authenticated too,
 * so that sealed files cannot be swapped with each other.
 */
object ConfigSealer {
    private const val KEYSTORE = "AndroidKeyStore"
    private const val ALIAS = "vpn_configs"
    private const val CIPHER = "AES/GCM/NoPadding"
    private const val TAG_BITS = 128
    private const val KEY_BITS = 256
    private val MAGIC = byteArrayOf(0, 'R'.code.toByte(), 'M'.code.toByte(), 'K'.code.toByte(), 1)

    /** Replaced in tests, which have no Android keystore. */
    @Volatile
    internal var keys: (create: Boolean) -> SecretKey? = ::keystoreKey

    fun isSealed(bytes: ByteArray): Boolean =
        bytes.size > MAGIC.size && MAGIC.indices.all { bytes[it] == MAGIC[it] }

    /** @throws java.security.GeneralSecurityException when the keystore does not work */
    fun seal(plain: ByteArray, name: String): ByteArray {
        val key = checkNotNull(keys(true))
        val cipher = Cipher.getInstance(CIPHER)
        cipher.init(Cipher.ENCRYPT_MODE, key)
        cipher.updateAAD(name.toByteArray())
        return MAGIC + cipher.iv.size.toByte() + cipher.iv + cipher.doFinal(plain)
    }

    /** @throws java.security.GeneralSecurityException when it cannot be decrypted */
    fun open(sealed: ByteArray, name: String): ByteArray {
        require(isSealed(sealed))
        val key = keys(false) ?: throw AEADBadTagException("the key of this file is gone")
        val ivStart = MAGIC.size + 1
        val ivEnd = ivStart + sealed[MAGIC.size]
        if (ivEnd !in ivStart..sealed.size) throw AEADBadTagException("cut short")
        val cipher = Cipher.getInstance(CIPHER)
        cipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(TAG_BITS, sealed, ivStart, ivEnd - ivStart))
        cipher.updateAAD(name.toByteArray())
        return cipher.doFinal(sealed, ivEnd, sealed.size - ivEnd)
    }

    @Synchronized
    private fun keystoreKey(create: Boolean): SecretKey? {
        val store = KeyStore.getInstance(KEYSTORE).apply { load(null) }
        (store.getKey(ALIAS, null) as? SecretKey)?.let { return it }
        // an existing key that cannot be read must not be replaced: other files need it
        if (!create || store.containsAlias(ALIAS)) return null
        val spec = KeyGenParameterSpec.Builder(ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .setKeySize(KEY_BITS)
            .build()
        return KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, KEYSTORE).apply { init(spec) }.generateKey()
    }
}
