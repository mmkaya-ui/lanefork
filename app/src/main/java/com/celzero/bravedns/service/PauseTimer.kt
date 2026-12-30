// Changed for Lanefork in 2026, see NOTICE.
/*
 * Copyright 2021 RethinkDNS and its authors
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

import android.os.SystemClock
import androidx.lifecycle.MutableLiveData
import com.celzero.bravedns.util.Logger
import com.celzero.bravedns.util.Logger.LOG_TAG_UI
import com.celzero.bravedns.util.Logger.LOG_TAG_VPN
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicLong
import kotlin.math.max
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** How long the app stays paused, by the clock: a phone that sleeps in between is no reason for more. */
object PauseTimer {

    // default duration for pause state: 15mins
    val DEFAULT_PAUSE_TIME_MS = TimeUnit.MINUTES.toMillis(15)

    // increment/decrement value to pause vpn
    val PAUSE_VPN_EXTRA_MILLIS = TimeUnit.MINUTES.toMillis(1)

    private const val COUNT_DOWN_INTERVAL = 1000L

    // when the pause is over, in SystemClock.elapsedRealtime()
    private val end = AtomicLong(0L)
    private val leftMs: MutableLiveData<Long> = MutableLiveData()

    private val scope = CoroutineScope(Dispatchers.IO)
    private var countdownJob: Job? = null

    @Synchronized
    fun start(durationMs: Long) {
        Logger.debug(LOG_TAG_UI) { "timer started, duration: $durationMs" }
        countdownJob?.cancel()
        end.set(SystemClock.elapsedRealtime() + durationMs)
        countdownJob = scope.launch {
            while (tell() > 0L) delay(COUNT_DOWN_INTERVAL)
            Logger.debug(LOG_TAG_VPN) { "pause timer complete" }
            if (VpnController.isAppPaused()) VpnController.resumeApp()
        }
    }

    @Synchronized
    fun stop() {
        countdownJob?.cancel()
        end.set(0L)
        tell()
    }

    private fun tell(): Long {
        val left = max(0L, end.get() - SystemClock.elapsedRealtime())
        leftMs.postValue(left)
        return left
    }

    fun end(): Long = end.get()

    fun addDuration(duration: Long) {
        end.addAndGet(duration)
        tell()
    }

    fun subtractDuration(duration: Long) = addDuration(-duration)

    fun getPauseCountDownObserver(): MutableLiveData<Long> = leftMs
}
