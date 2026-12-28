/*
 * Copyright 2026 mmkaya-ui
 * Rethink Multi additions, all rights reserved. Ask before you use this, and name the source:
 * see LICENSE-ADDITIONS.md.
 */
package com.celzero.bravedns.util

/**
 * 64-bit hashes that stand in for the names of a blocklist: 8 bytes a name instead of about 20, and
 * a whole list is one sorted array. The hash runs from the end of a name to its start, so one pass
 * over "a.b.example.com" also gives the hashes of "b.example.com", "example.com" and "com".
 *
 * scripts/blocklists/build_popular.py computes the same hash.
 */
object DomainHash {
    private const val OFFSET = -0x340d631b7bdddcdbL // 0xcbf29ce484222325
    private const val PRIME = 0x100000001b3L

    // tells a name that is blocked alone from one that is blocked with everything below it
    private const val EXACT = -0x61c8864680b583ebL // 0x9e3779b97f4a7c15

    private fun mix(hash: Long): Long {
        var z = hash
        z = (z xor (z ushr 30)) * -0x40a7b892e31b1a47L // 0xbf58476d1ce4e5b9
        z = (z xor (z ushr 27)) * -0x6b2fb644ecceee15L // 0x94d049bb133111eb
        return z xor (z ushr 31)
    }

    private fun step(hash: Long, c: Char): Long {
        val lower = if (c in 'A'..'Z') c + 32 else c
        return (hash xor lower.code.toLong()) * PRIME
    }

    fun of(name: String, exact: Boolean = false): Long {
        var h = OFFSET
        for (i in name.length - 1 downTo 0) h = step(h, name[i])
        return mix(if (exact) h + EXACT else h)
    }

    /**
     * Hands [test] the hash of each parent of [name], from "com" to the name itself, and then the
     * hash of the name as one that is blocked alone, until it returns true. No memory is allocated,
     * as this runs for every name an app looks up.
     */
    inline fun any(name: String, test: (Long) -> Boolean): Boolean {
        val end = if (name.endsWith('.')) name.length - 1 else name.length
        if (end <= 0) return false
        var h = start()
        for (i in end - 1 downTo 0) {
            val c = name[i]
            if (c == '.' && test(finish(h))) return true
            h = next(h, c)
        }
        return test(finish(h)) || test(finishExact(h))
    }

    @PublishedApi internal fun start() = OFFSET

    @PublishedApi internal fun next(hash: Long, c: Char) = step(hash, c)

    @PublishedApi internal fun finish(hash: Long) = mix(hash)

    @PublishedApi internal fun finishExact(hash: Long) = mix(hash + EXACT)
}
