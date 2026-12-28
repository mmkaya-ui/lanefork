/*
 * Copyright 2026 mmkaya-ui
 * Rethink Multi additions, all rights reserved. Ask before you use this, and name the source:
 * see LICENSE-ADDITIONS.md.
 */
package com.celzero.bravedns.service

import com.celzero.bravedns.util.DomainHash
import java.io.File
import java.io.RandomAccessFile
import java.net.IDN
import java.nio.ByteBuffer
import java.nio.LongBuffer
import java.nio.channels.FileChannel

/** The names of one blocklist as two sorted arrays of [DomainHash]es: blocked, and never blocked. */
class DomainSet private constructor(private val blocked: LongBuffer, private val allowed: LongBuffer) {
    val size: Int get() = blocked.limit()

    fun blocks(name: String): Boolean {
        if (!DomainHash.any(name) { it in blocked }) return false
        return allowed.limit() == 0 || !DomainHash.any(name) { it in allowed }
    }

    /** True if the list has this very entry; unlike [blocks], parents do not count. */
    fun hasEntry(hash: Long): Boolean = hash in blocked

    fun blockedHashes(): LongArray = blocked.copy()

    fun allowedHashes(): LongArray = allowed.copy()

    private fun LongBuffer.copy() = LongArray(limit()) { get(it) }

    companion object {
        private const val MAGIC = 0x524d4231 // RMB1
        private const val HEADER_BYTES = 12

        fun of(blocked: LongArray, allowed: LongArray = LongArray(0)) =
            DomainSet(LongBuffer.wrap(sortedDistinct(blocked)), LongBuffer.wrap(sortedDistinct(allowed)))

        /** Opens a file written by [write]. It is mapped, so its names take no memory of the app. */
        fun open(file: File): DomainSet? {
            if (file.length() < HEADER_BYTES) return null
            return RandomAccessFile(file, "r").use { f ->
                val map = f.channel.map(FileChannel.MapMode.READ_ONLY, 0, f.length())
                if (map.int != MAGIC) return null
                val nBlocked = map.int
                val nAllowed = map.int
                if (nBlocked < 0 || nAllowed < 0) return null
                if (f.length() != HEADER_BYTES + 8L * (nBlocked.toLong() + nAllowed)) return null
                val all = map.slice().asLongBuffer()
                DomainSet(part(all, 0, nBlocked), part(all, nBlocked, nAllowed))
            }
        }

        /** Writes to a second file first: a crash halfway never leaves half a list behind. */
        fun write(set: DomainSet, file: File) {
            val tmp = File(file.path + ".tmp")
            tmp.outputStream().buffered(1 shl 16).use { out ->
                val head = ByteBuffer.allocate(HEADER_BYTES)
                head.putInt(MAGIC).putInt(set.blocked.limit()).putInt(set.allowed.limit())
                out.write(head.array())
                val eight = ByteBuffer.allocate(8)
                for (part in listOf(set.blocked, set.allowed)) {
                    for (i in 0 until part.limit()) {
                        eight.putLong(0, part.get(i))
                        out.write(eight.array())
                    }
                }
            }
            if (!tmp.renameTo(file)) {
                tmp.delete()
                throw java.io.IOException("cannot replace ${file.name}")
            }
        }

        private fun part(all: LongBuffer, from: Int, count: Int): LongBuffer {
            val b = all.duplicate()
            b.position(from)
            b.limit(from + count)
            return b.slice()
        }

        private fun sortedDistinct(values: LongArray): LongArray {
            val v = values.copyOf()
            v.sort()
            var n = 0
            for (i in v.indices) if (i == 0 || v[i] != v[i - 1]) v[n++] = v[i]
            return v.copyOf(n)
        }

        private operator fun LongBuffer.contains(value: Long): Boolean {
            var lo = 0
            var hi = limit() - 1
            while (lo <= hi) {
                val mid = (lo + hi) ushr 1
                val v = get(mid)
                if (v < value) lo = mid + 1 else if (v > value) hi = mid - 1 else return true
            }
            return false
        }
    }
}

/**
 * Reads the usual formats of blocklists, line by line: plain names, "*.name", hosts files and the
 * "||name^" rules of ad blockers. Rules about anything else than a whole name are left out.
 */
class BlocklistParser {
    private var blocked = LongArray(1 shl 16)
    private var nBlocked = 0
    private var allowed = LongArray(16)
    private var nAllowed = 0

    val count: Int get() = nBlocked

    fun add(rawLine: String) {
        val line = rawLine.trim()
        if (line.isEmpty()) return
        when (line[0]) {
            '#', '!', '[' -> return
            '|' -> if (line.startsWith("||")) rule(line.substring(2), allow = false)
            '@' -> if (line.startsWith("@@||")) rule(line.substring(4), allow = true)
            else -> {
                val hash = line.indexOf('#')
                // "example.com##.banner" hides a part of a page; it does not block the site
                if (hash > 0 && !line[hash - 1].isWhitespace()) return
                names((if (hash < 0) line else line.substring(0, hash)).trim())
            }
        }
    }

    fun build(): DomainSet = DomainSet.of(blocked.copyOf(nBlocked), allowed.copyOf(nAllowed))

    private fun rule(body: String, allow: Boolean) {
        val end = body.indexOfAny(charArrayOf('^', '$', '|'))
        val name = clean(if (end < 0) body else body.substring(0, end)) ?: return
        val options = body.substringAfter('$', "")
        // the others narrow a rule down to some clients or record types
        if (options.isNotEmpty() && options != "important") return
        if (allow) allow(DomainHash.of(name)) else block(DomainHash.of(name))
    }

    private fun names(line: String) {
        val parts = line.split(' ', '\t').filter { it.isNotEmpty() }
        if (parts.size > 1) {
            if (parts[0] !in HOSTS_ADDRESSES) return
            // a hosts file names each host, so "example.com" says nothing about what is below it
            parts.drop(1).forEach { p -> clean(p)?.let { block(DomainHash.of(it, exact = true)) } }
        } else if (parts.size == 1) {
            clean(parts[0].removePrefix("*."))?.let { block(DomainHash.of(it)) }
        }
    }

    private fun block(hash: Long) {
        if (nBlocked == blocked.size) {
            blocked = blocked.copyOf(nBlocked * 2)
        }
        blocked[nBlocked++] = hash
    }

    private fun allow(hash: Long) {
        if (nAllowed == allowed.size) allowed = allowed.copyOf(nAllowed * 2)
        allowed[nAllowed++] = hash
    }

    companion object {
        const val MAX_ENTRIES = 1 shl 22
        private const val MAX_NAME = 253
        private val HOSTS_ADDRESSES = setOf("0.0.0.0", "127.0.0.1", "::", "::1")

        /**
         * Null unless this is a name with a dot in it. That keeps out "localhost", and also a stray
         * "com", which would block half of the internet.
         */
        fun clean(raw: String): String? {
            var name = raw.trim().trimEnd('.')
            if (name.any { it.code > 127 }) name = runCatching { IDN.toASCII(name) }.getOrNull() ?: return null
            if (name.length > MAX_NAME || name.startsWith('.') || !name.contains('.')) return null
            var letters = false
            for (c in name) {
                if (c in 'a'..'z' || c in 'A'..'Z') letters = true
                else if (c !in '0'..'9' && c != '-' && c != '_' && c != '.') return null
            }
            return if (letters) name.lowercase() else null // else an IP address
        }
    }
}
