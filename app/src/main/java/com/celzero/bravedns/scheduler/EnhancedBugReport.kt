// Changed for Rethink Multi in 2026, see NOTICE.
/*
 * Copyright 2024 RethinkDNS and its authors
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
package com.celzero.bravedns.scheduler

import com.celzero.bravedns.util.Logger.LOG_TAG_BUG_REPORT
import android.content.Context
import android.os.Build
import android.util.Log
import androidx.annotation.RequiresApi
import com.celzero.bravedns.scheduler.EnhancedBugReport.MAX_TOTAL_FILES
import com.celzero.bravedns.service.PersistentState
import com.celzero.bravedns.util.Constants
import com.celzero.bravedns.util.Utilities
import org.koin.core.component.KoinComponent
import org.koin.core.component.inject
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.io.File
import java.io.FileInputStream
import java.io.FileNotFoundException
import java.io.FileOutputStream
import java.nio.charset.Charset
import java.util.concurrent.CopyOnWriteArraySet
import java.util.zip.ZipEntry
import java.util.zip.ZipException
import java.util.zip.ZipOutputStream

object EnhancedBugReport : KoinComponent {

    const val TOMBSTONE_DIR_NAME = "tombstone"
    const val TOMBSTONE_ZIP_FILE_NAME = "rethinkdns.tombstone.zip"


    // GoLogFileDescriptorReader2 → golog_<ts>.txt   (Go runtime log lines)
    const val PREFIX_GO_LOG = "golog_"
    // GoCrashFileDescriptorReader → gocrash_<ts>.txt (Go runtime panic dump)
    const val PREFIX_GO_CRASH = "gocrash_"
    // EnhancedBugReport (Kotlin/JVM) → kotlin_<ts>.txt
    const val PREFIX_KOTLIN = "kotlin_"

    const val FILE_EXTENSION = ".txt"
    const val FLIGHT_REC_EXT = ".pprof"

    // Total cap across ALL three file types in the tombstone folder.
    // When Firebase is OFF, files accumulate up to this limit before the oldest are deleted.
    private const val MAX_TOTAL_FILES = 20

    // Crashlytics log() is a 64 KB ring buffer; keep each log entry comfortably small so
    // no chunk of the raw captured trace is truncated or evicted mid-write.
    private const val LOG_CHUNK_CHARS = 4 * 1024
    private val persistentState by inject<PersistentState>()

    /**
     * Tracks file names that are currently being written by an active reader
     * (GoLogFileDescriptorReader or GoCrashFileDescriptorReader).
     *
     * A file is added here the moment it is created (before any reader touches it) and removed
     * only after the reader has fully closed the file.  reportTombstonesToFirebaseOnStartup
     * skips every file present in this set, regardless of when it was created, eliminating
     * the race condition that a timestamp-based guard cannot handle.
     */
    private val activeSessionFileNames = CopyOnWriteArraySet<String>()

    private val mutex = Mutex()

    /**
     * Marks [fileName] as belonging to the current session.
     * Called immediately after file creation, before handing the file to any reader.
     */
    fun markFileAsActive(fileName: String) {
        activeSessionFileNames.add(fileName)
        Log.d(LOG_TAG_BUG_REPORT, "tombstone active: $fileName")
    }

    /** Returns a new File for a Go crash dump (gocrash_<ts>.txt). */
    fun newGoCrashFile(context: Context): File? =
        newTombstoneFile(context, PREFIX_GO_CRASH)

    /** Returns a new File for a Kotlin/JVM crash log (kotlin_<ts>.txt). */
    fun newKotlinCrashFile(context: Context): File? =
        newTombstoneFile(context, PREFIX_KOTLIN)

    suspend fun writeLogsToFile(context: Context?, token: String, logs: String) {
        return mutex.withLock {
            if (context == null) {
                Log.e(LOG_TAG_BUG_REPORT, "context is null, cannot write logs to file")
                return
            }
            try {
                val file = newKotlinCrashFile(context) ?: run {
                    Log.e(LOG_TAG_BUG_REPORT, "failed to create kotlin crash file")
                    return
                }
                val time =
                    Utilities.convertLongToTime(System.currentTimeMillis(), Constants.TIME_FORMAT_3)
                file.writeText("$time\nToken: $token\n$logs\n", Charset.defaultCharset())
                Log.i(LOG_TAG_BUG_REPORT, "kotlin crash written: ${file.name} (${file.length()} B)")
                enforceMaxFiles(context, justWritten = file)
            } catch (e: Exception) {
                Log.e(LOG_TAG_BUG_REPORT, "err writing kotlin crash: ${e.message}", e)
            }
        }
    }

    /** Returns the written gocrash_<ts>.txt file, or null when it could not be created. */
    suspend fun writeGoCrashToFile(context: Context?, token: String, logs: String): File? {
        return mutex.withLock {
            if (context == null) {
                Log.e(LOG_TAG_BUG_REPORT, "context is null, cannot write go crash to file")
                return@withLock null
            }
            try {
                val file = newGoCrashFile(context) ?: run {
                    Log.e(LOG_TAG_BUG_REPORT, "failed to create go crash file")
                    return@withLock null
                }
                val time =
                    Utilities.convertLongToTime(System.currentTimeMillis(), Constants.TIME_FORMAT_3)
                file.writeText("$time\nToken: $token\n$logs\n", Charset.defaultCharset())
                Log.i(LOG_TAG_BUG_REPORT, "go crash written: ${file.name} (${file.length()} B)")
                enforceMaxFiles(context, justWritten = file)
                file
            } catch (e: Exception) {
                Log.e(LOG_TAG_BUG_REPORT, "err writing go crash: ${e.message}", e)
                null
            }
        }
    }

    @RequiresApi(Build.VERSION_CODES.O)
    fun addLogsToZipFile(context: Context) {
        try {
            val zipFile = File(context.filesDir, TOMBSTONE_ZIP_FILE_NAME)
            val folder = tombstoneFolder(context.filesDir) ?: return
            val files = folder.listFiles { f ->
                f.isFile() && f.length() > 0L
            } ?: return

            Log.d(LOG_TAG_BUG_REPORT, "zipping ${files.size} non-empty tombstone file(s)")

            ZipOutputStream(FileOutputStream(zipFile)).use { zos ->
                files.forEach { file ->
                    try {
                        FileInputStream(file).use { fis ->
                            zos.putNextEntry(ZipEntry(file.name))
                            fis.copyTo(zos)
                            zos.closeEntry()
                        }
                    } catch (_: FileNotFoundException) {
                        Log.e(LOG_TAG_BUG_REPORT, "file vanished: ${file.name}")
                    } catch (e: Exception) {
                        Log.e(LOG_TAG_BUG_REPORT, "err adding ${file.name} to zip: ${e.message}")
                    }
                }
            }
            Log.i(LOG_TAG_BUG_REPORT, "zip created: ${zipFile.absolutePath}")
        } catch (e: FileNotFoundException) {
            Log.e(LOG_TAG_BUG_REPORT, "zip: FileNotFound: ${e.message}")
        } catch (e: ZipException) {
            Log.e(LOG_TAG_BUG_REPORT, "zip: ZipException: ${e.message}")
        } catch (e: Exception) {
            Log.e(LOG_TAG_BUG_REPORT, "zip: unexpected error: ${e.message}")
        }
    }

    fun getTombstoneZipFile(context: Context): File? {
        return try {
            val f = File(context.filesDir, TOMBSTONE_ZIP_FILE_NAME)
            if (f.exists() && f.length() > 0) f else null
        } catch (e: Exception) {
            Log.e(LOG_TAG_BUG_REPORT, "err getting zip: ${e.message}")
            null
        }
    }

    /**
     * Deletes the oldest files until the total count is ≤ [MAX_TOTAL_FILES].
     * [justWritten] is never deleted (it is the file being actively written by a reader).
     */
    private fun enforceFileCountCap(files: List<File>, justWritten: File?) {
        if (files.size <= MAX_TOTAL_FILES) return
        val deleteCount = files.size - MAX_TOTAL_FILES
        Log.i(LOG_TAG_BUG_REPORT,
            "tombstone cap: ${files.size} files, deleting $deleteCount oldest (max=$MAX_TOTAL_FILES)")
        files.filterNot { it == justWritten }
            .take(deleteCount)
            .forEach { f ->
                val ok = f.delete()
                Log.d(LOG_TAG_BUG_REPORT, "rotation: deleted ${f.name}, ok=$ok")
            }
    }

    /**
     * Called by each reader after creating/writing a new file.
     * Re-reads the full folder so rotation is always applied to the combined total.
     */
    fun enforceMaxFiles(context: Context, justWritten: File? = null) {
        try {
            val folder = tombstoneFolder(context.filesDir) ?: return
            // Delete empty files first.
            folder.listFiles { f ->
                f.isFile && f.length() == 0L && !activeSessionFileNames.contains(f.name)
            }?.forEach { it.delete() }
            folder.listFiles { f -> f.isFile && f.length() == 0L }?.forEach { it.delete() }
            val files = folder.listFiles { f -> f.isFile && f.length() > 0 }
                ?.sortedBy { it.lastModified() } ?: return
            enforceFileCountCap(files, justWritten)
        } catch (e: Exception) {
            Log.e(LOG_TAG_BUG_REPORT, "enforceMaxFiles error: ${e.message}")
        }
    }

    private fun newTombstoneFile(context: Context, prefix: String): File? {
        val folder = tombstoneFolder(context.filesDir) ?: return null
        val file = File(folder, "$prefix${System.currentTimeMillis()}$FILE_EXTENSION")
        return try {
            if (file.createNewFile()) {
                if (prefix == PREFIX_GO_LOG || prefix == PREFIX_GO_CRASH) {
                    markFileAsActive(file.name)
                }
                file
            } else {
                Log.e(LOG_TAG_BUG_REPORT, "file already exists: ${file.name}")
                file
            }
        } catch (e: Exception) {
            Log.e(LOG_TAG_BUG_REPORT, "failed to create ${file.name}: ${e.message}")
            null
        }
    }

    fun tombstoneFolder(filesDir: File): File? {
        val folder = File(filesDir, TOMBSTONE_DIR_NAME)
        if (!folder.exists()) {
            val created = folder.mkdirs()
            if (!created) {
                Log.e(LOG_TAG_BUG_REPORT, "failed to create tombstone dir: ${folder.absolutePath}")
                return null
            }
        }
        if (!folder.isDirectory) {
            Log.e(LOG_TAG_BUG_REPORT, "tombstone path is not a dir: ${folder.absolutePath}")
            return null
        }
        if (!folder.canWrite()) {
            Log.e(LOG_TAG_BUG_REPORT, "tombstone dir not writable: ${folder.absolutePath}")
            return null
        }
        return folder
    }

}
