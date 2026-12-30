// Changed for Lanefork in 2026, see NOTICE.
package com.celzero.bravedns.util

import com.celzero.bravedns.util.Logger.LOG_TAG_APP
import com.celzero.bravedns.util.Logger.LOG_TAG_BUG_REPORT
import android.annotation.SuppressLint
import android.content.Context
import com.celzero.bravedns.scheduler.EnhancedBugReport
import com.celzero.bravedns.service.EngineWarning
import com.celzero.bravedns.service.GoCrashFileDescriptorReader
import com.celzero.bravedns.service.GoLogFileDescriptorReader
import com.celzero.bravedns.service.GoMemLogConsumer
import com.celzero.firestack.backend.LogConsumer
import com.celzero.firestack.intra.Console
import com.celzero.firestack.intra.Intra
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import java.io.File

class GoReportingHandler private constructor(private val scope: CoroutineScope, private val ctx: Context): Console {
    @Volatile private var crashOutputReady = false

    companion object {
        // Safe: holds applicationContext only, not Activity/Service context
        @SuppressLint("StaticFieldLeak")
        private var instance: GoReportingHandler? = null
        private const val TAG = "GoRptHandler"

        fun initialize(scope: CoroutineScope, ctx: Context) {
            if (instance != null) {
                Logger.w(LOG_TAG_APP, "$TAG already initialized")
                return
            }

            instance = GoReportingHandler(scope, ctx.applicationContext)

            Logger.i(LOG_TAG_APP, "$TAG initialized successfully")
        }

        fun getInstance(): GoReportingHandler = instance ?: error("GoReportingHandler not initialized")
    }

    init {
        scope.launch {
            val crashFile = getCrashFile()
            if (crashFile == null) {
                Logger.e(LOG_TAG_BUG_REPORT, "$TAG init: failed to create crash file")
            } else {
                Logger.i(LOG_TAG_BUG_REPORT, "$TAG init: path: ${crashFile.absolutePath}")
                crashOutputReady =
                    Intra.setCrashOutput(crashFile.absolutePath, crashFile.absolutePath)
            }
            // setupConsole probes logFD/logMemFD; crash output must be decided first
            Intra.setupConsole(this@GoReportingHandler)
        }
    }

    fun getCrashFile(): File? {
        val crashLogFdReader = GoCrashFileDescriptorReader(ctx)
        return crashLogFdReader.start2()
    }

    // should never run in separate go-routine as msg is a bytearray in go and will be
    // released immediately
    override fun log(level: Int, m: String?) {
        val msg = m ?: return

        if (msg.isEmpty()) return

        scope.launch {
            val l = Logger.LoggerLevel.fromId(level) ?: Logger.LoggerLevel.NONE
            if (l.stacktrace()) {
                EnhancedBugReport.writeGoCrashToFile(ctx, "", msg)
            } else if (l.user()) {
                EngineWarning.report(ctx, "console", msg)
            } else {
                Logger.goLog(msg, l)
            }
        }
    }

    override fun logFD(p0: Long): Boolean {
        if (!crashOutputReady) return false
        Logger.i(LOG_TAG_BUG_REPORT, "$TAG logFD: fd=$p0")
        val goLogFdReader = GoLogFileDescriptorReader(scope)
        val started = goLogFdReader.start(ctx, p0)
        if (!started) Logger.w(LOG_TAG_BUG_REPORT, "failed to start go log fd reader for fd=$p0")
        return started
    }

    override fun logMemFD(
        fda: Long,
        fdb: Long,
        bufferSize: Long,
        size: Long
    ): LogConsumer? {
        if (!crashOutputReady) return null
        Logger.i(LOG_TAG_BUG_REPORT, "$TAG logMemFD: fd/a=$fda, fd/b=$fdb, buffer-sz=$bufferSize, sz: $size")
        // Return a GoMemLogConsumer that will drain the shared-memory buffer Go points us at.
        // Go will call drain(fd, start, end) on the returned consumer each time new data
        // is available, and onClose() when the writer is done.
        return GoMemLogConsumer.getInstance(ctx, scope, fda, fdb, size.toInt())
    }
}
