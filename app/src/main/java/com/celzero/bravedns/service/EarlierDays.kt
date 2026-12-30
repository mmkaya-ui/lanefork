/*
 * Copyright 2026 mmkaya-ui
 * Lanefork, all rights reserved. Proprietary: no copying, changing or sharing without written
 * permission, see LICENSE.
 */
package com.celzero.bravedns.service

import android.content.Context
import android.util.Base64
import androidx.core.content.edit
import androidx.preference.PreferenceManager
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.ListenableWorker
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkInfo
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import com.celzero.bravedns.backup.BackupAgent
import com.celzero.bravedns.backup.BackupCrypt
import com.celzero.bravedns.backup.BackupHelper
import com.celzero.bravedns.backup.RestoreAgent
import com.celzero.bravedns.ui.compose.simple.sentenceOf
import java.io.File
import java.io.IOException
import java.security.GeneralSecurityException
import java.security.SecureRandom
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.koin.core.component.KoinComponent
import org.koin.core.component.inject

/**
 * A copy of all settings per day, to go back to when something went wrong.
 *
 * The copies hold the keys of the VPNs. They stay in the private folder of the app, which no
 * cloud backup takes along, and each is locked with a password that only this phone can open.
 */
object EarlierDays : KoinComponent {
    /** [said]: the sentence of the home screen at that time. [undo]: made right before going back. */
    data class Day(val id: String, val at: Long, val undo: Boolean, val said: String?)

    enum class Now { IDLE, SAVING, GOING_BACK }

    /** [problem]: why the last try did not work, see [BackupHelper.resolveRestoreErrorMessageRes]. */
    data class State(val now: Now = Now.IDLE, val problem: String? = null)

    /** The setting that says so, see [startAgain]. */
    const val START_AFTER = "start_after_going_back"

    private const val WORK = "earlier_days"
    private const val DAILY = 'd'
    private const val BY_HAND = 'h'
    private const val UNDO = 'u'
    private val KEEP = mapOf(DAILY to 7, BY_HAND to 3, UNDO to 2)
    private const val COPY = ".rbk"
    private const val KEY = ".key"
    private const val SAID = ".txt"
    private const val UNFINISHED = ".part"
    private val ID = Regex("[$DAILY$BY_HAND$UNDO]\\d{1,18}")

    private val persistentState by inject<PersistentState>()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val _state = MutableStateFlow(State())
    val state = _state.asStateFlow()

    fun schedule(context: Context) {
        val work = WorkManager.getInstance(context)
        if (!persistentState.keepDays) {
            work.cancelUniqueWork(WORK)
            return
        }
        val request = PeriodicWorkRequestBuilder<Worker>(1, TimeUnit.DAYS)
            .setConstraints(Constraints.Builder().setRequiresBatteryNotLow(true).setRequiresStorageNotLow(true).build()).build()
        work.enqueueUniquePeriodicWork(WORK, ExistingPeriodicWorkPolicy.KEEP, request)
    }

    /** Off also deletes what was kept. */
    suspend fun turn(context: Context, on: Boolean) = withContext(Dispatchers.IO) {
        persistentState.keepDays = on
        schedule(context)
        if (!on) folder(context).deleteRecursively()
    }

    /** The newest first. */
    suspend fun list(context: Context): List<Day> = withContext(Dispatchers.IO) { read(folder(context)) }

    fun saveNow(context: Context) = alone(Now.SAVING) { save(context, BY_HAND) }

    /** Saves how things are, so that it can be undone, then puts everything back as it was and restarts the app. */
    fun goBack(context: Context, id: String) = alone(Now.GOING_BACK) {
        val copy = File(folder(context), id + COPY)
        val password = passwordOf(copy) ?: return@alone BackupHelper.ERR_PASSWORD
        save(context, UNDO)?.let { return@alone it }
        val settings = PreferenceManager.getDefaultSharedPreferences(context)
        // the restore ends the VPN; this note outlives it and the restart
        if (VpnController.isOn()) settings.edit(commit = true) { putBoolean(START_AFTER, true) }
        val done = carryOut<RestoreAgent>(context, RestoreAgent.TAG, password, BackupHelper.DATA_BUILDER_RESTORE_PATH to copy.absolutePath)
        val worked = done?.state == WorkInfo.State.SUCCEEDED
        // the open databases are of no use any more, also when it broke off halfway
        if (worked || BackupHelper.isRestoreRestartPending) BackupHelper.scheduleAppRestart(context)
        else settings.edit(commit = true) { remove(START_AFTER) }
        if (worked) null else reasonOf(done)
    }

    /** After the restart: the VPN runs again if it did before. */
    fun startAgain(context: Context) {
        val settings = PreferenceManager.getDefaultSharedPreferences(context)
        if (!settings.getBoolean(START_AFTER, false)) return
        settings.edit(commit = true) { remove(START_AFTER) }
        BackupHelper.startVpn(context)
    }

    // one at a time, and not tied to a screen: the restart must follow even when the user has left it
    private fun alone(what: Now, block: suspend () -> String?) {
        val was = _state.value
        if (was.now != Now.IDLE || !_state.compareAndSet(was, State(what))) return
        scope.launch {
            var problem: String? = BackupHelper.ERR_UNKNOWN
            try {
                problem = block()
            } finally {
                _state.value = State(problem = problem)
            }
        }
    }

    /** Null when it worked, else the reason. */
    private suspend fun save(context: Context, kind: Char): String? {
        val dir = folder(context)
        if (!dir.isDirectory && !dir.mkdirs()) return BackupHelper.ERR_BACKUP_WRITE_FAILED
        val id = "$kind${System.currentTimeMillis()}"
        val part = File(dir, id + UNFINISHED)
        val password = newPassword()
        try {
            val done = carryOut<BackupAgent>(context, BackupAgent.TAG, password, BackupHelper.DATA_BUILDER_BACKUP_PATH to part.absolutePath, BackupHelper.DATA_LOCKED to true)
            if (done?.state != WorkInfo.State.SUCCEEDED) return reasonOf(done)
            File(dir, id + KEY).writeBytes(seal(String(password).toByteArray(), id))
            describe(context)?.let { File(dir, id + SAID).writeText(it) }
            // only a complete copy gets the name that the list looks for
            if (!part.renameTo(File(dir, id + COPY))) return BackupHelper.ERR_BACKUP_WRITE_FAILED
        } catch (e: IOException) {
            return if (BackupHelper.isStorageFullError(e)) BackupHelper.ERR_STORAGE_FULL else BackupHelper.ERR_BACKUP_WRITE_FAILED
        } finally {
            part.delete()
            tidy(dir)
        }
        return null
    }

    private fun reasonOf(done: WorkInfo?): String = done?.outputData?.getString(BackupHelper.DATA_ERROR_REASON) ?: BackupHelper.ERR_UNKNOWN

    /** Null when another backup or restore is under way. */
    private suspend inline fun <reified W : ListenableWorker> carryOut(context: Context, tag: String, password: CharArray, vararg data: Pair<String, Any?>): WorkInfo? {
        if (BackupHelper.isBackupRestoreActive(context)) return null
        val request = OneTimeWorkRequestBuilder<W>().setInputData(workDataOf(*data)).addTag(tag).build()
        val work = WorkManager.getInstance(context)
        BackupCrypt.hand(password)
        // the same name as a backup by hand: two of them must never touch the databases at once
        work.enqueueUniqueWork(BackupHelper.BACKUP_RESTORE_WORK_NAME, ExistingWorkPolicy.KEEP, request).result.get()
        if (work.getWorkInfoById(request.id).get() == null) {
            BackupCrypt.hand(null)
            return null
        }
        return work.getWorkInfoByIdFlow(request.id).filterNotNull().first { it.state.isFinished }
    }

    private fun folder(context: Context) = File(context.noBackupFilesDir, "days")

    internal fun read(dir: File): List<Day> = dir.listFiles().orEmpty()
        .filter { it.name.endsWith(COPY) && ID.matches(it.name.removeSuffix(COPY)) }
        .map { f ->
            val id = f.name.removeSuffix(COPY)
            Day(id, id.drop(1).toLong(), id[0] == UNDO, File(dir, id + SAID).takeIf { it.isFile }?.readText())
        }.sortedByDescending { it.at }

    /** Keeps the newest copies and deletes the others, together with everything that belongs to no copy. */
    internal fun tidy(dir: File) {
        val keep = read(dir).groupBy { it.id[0] }.flatMap { (kind, copies) -> copies.take(KEEP.getValue(kind)) }.map { it.id }.toSet()
        dir.listFiles().orEmpty().filter { it.name.substringBefore('.') !in keep }.forEach { it.delete() }
    }

    private fun newPassword(): CharArray =
        Base64.encodeToString(ByteArray(24).also { SecureRandom().nextBytes(it) }, Base64.NO_WRAP).toCharArray()

    // on the few phones whose keystore does not work, the VPN files themselves are not sealed either
    private fun seal(password: ByteArray, id: String): ByteArray = try {
        ConfigSealer.seal(password, id)
    } catch (_: GeneralSecurityException) {
        password
    } catch (_: IllegalStateException) {
        password
    }

    private fun passwordOf(copy: File): CharArray? = try {
        val id = copy.name.removeSuffix(COPY)
        val key = File(copy.parentFile, id + KEY).readBytes()
        String(if (ConfigSealer.isSealed(key)) ConfigSealer.open(key, id) else key).toCharArray().takeIf { copy.isFile }
    } catch (_: GeneralSecurityException) {
        null
    } catch (_: IOException) {
        null
    }

    /** Null while the VPN is off: which roads were in use cannot be told then. */
    private suspend fun describe(context: Context): String? {
        val map = Roads.read()
        if (!map.running) return null
        // whether a VPN was reachable that minute is no part of the settings
        val calm = map.copy(roads = map.roads.map { if (it.state == Road.State.DOWN) it.copy(state = Road.State.RUNS) else it })
        return sentenceOf(context.resources, calm).joinToString("") { it.text }.ifEmpty { null }
    }

    class Worker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
        override suspend fun doWork(): Result = withContext(Dispatchers.IO) {
            // nothing was set up yet, or a backup by hand is under way: tomorrow is soon enough
            if (persistentState.keepDays && !persistentState.firstTimeLaunch) save(applicationContext, DAILY)
            Result.success()
        }
    }
}
