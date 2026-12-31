/*
 * Copyright 2026 mmkaya-ui
 * Lanefork, all rights reserved. Proprietary: no copying, changing or sharing without written
 * permission, see LICENSE.
 */
package com.celzero.bravedns.util

import android.app.Application
import com.celzero.bravedns.data.ConnTrackerMetaData
import com.celzero.bravedns.data.ConnectionSummary
import com.celzero.bravedns.database.ConnectionTracker
import com.celzero.bravedns.database.ConnectionTrackerRepository
import com.celzero.bravedns.service.NetLogTracker
import com.celzero.bravedns.service.PersistentState
import io.mockk.coEvery
import io.mockk.every
import io.mockk.mockk
import java.util.Collections
import java.util.concurrent.Executors
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/** No row of the logs may be lost without need: not when the vpn stops, and not while the database is busy. */
@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class)
class NetLogBatcherTest {
    private val looper = Executors.newSingleThreadExecutor().asCoroutineDispatcher()
    private val scope = CoroutineScope(SupervisorJob())
    private val written = Collections.synchronizedList(mutableListOf<String>())

    @After
    fun tearDown() {
        scope.cancel()
        looper.close()
    }

    private fun batcher(queue: Int = 64, gate: CompletableDeferred<Unit>? = null) =
        NetLogBatcher<Int, Int>("t", looper, 4, queue, { gate?.await(); it.forEach { n -> written += "row$n" } }, { it.forEach { n -> written += "upd$n" } })
            .apply { begin(scope) }

    private suspend fun awaitWritten(count: Int) = withTimeout(10_000) { while (written.size < count) delay(10) }

    @Test
    fun `what waits is written when the batcher closes, and nothing after that`() = runBlocking {
        val b = batcher()
        b.add(1); b.add(2); b.update(1)
        b.close()
        b.add(3)
        b.close()
        awaitWritten(3)
        delay(100)
        assertEquals(listOf("row1", "row2", "upd1"), written.toList())
    }

    @Test
    fun `a few rows are written after a short time without a close`() = runBlocking {
        val b = batcher()
        b.add(1)
        awaitWritten(1)
        b.update(1)
        awaitWritten(2)
        assertEquals(listOf("row1", "upd1"), written.toList())
    }

    @Test
    fun `nothing is lost while the database is busy, and no update comes before its row`() = runBlocking {
        val gate = CompletableDeferred<Unit>()
        val b = batcher(gate = gate)
        repeat(100) { b.add(it); b.update(it) }
        b.close()
        gate.complete(Unit)
        awaitWritten(200)
        assertEquals((0 until 100).toSet(), written.filter { it.startsWith("row") }.map { it.drop(3).toInt() }.toSet())
        repeat(100) { assertTrue("update $it came first", written.indexOf("row$it") < written.indexOf("upd$it")) }
    }

    @Test
    fun `memory stays limited, the newest rows are kept`() = runBlocking {
        val gate = CompletableDeferred<Unit>()
        val b = batcher(queue = 2, gate = gate)
        repeat(4) { b.add(it) }
        delay(200) // these are with the database now
        repeat(40) { b.add(100 + it) }
        b.close()
        gate.complete(Unit)
        awaitWritten(12)
        delay(100)
        assertEquals((0 until 4).map { "row$it" } + (132 until 140).map { "row$it" }, written.toList())
    }

    @Test
    fun `cleared rows do not come back, later ones are written`() = runBlocking {
        val gate = CompletableDeferred<Unit>()
        val b = batcher(gate = gate)
        repeat(4) { b.add(it) }
        delay(200)
        repeat(7) { b.add(10 + it) }
        b.update(10)
        val cleared = launch(Dispatchers.IO) { b.forget() }
        delay(200)
        assertTrue("must wait for the rows that are being written", cleared.isActive)
        gate.complete(Unit)
        cleared.join()
        assertEquals("all of them are there to be cleared", 4, written.size)
        b.add(50)
        b.close()
        awaitWritten(5)
        delay(100)
        assertEquals(listOf("row0", "row1", "row2", "row3", "row50"), written.toList())
    }

    @Test
    fun `an error of the database costs only the batch it hits`() = runBlocking {
        val b = NetLogBatcher<Int, Int>("t", looper, 2, 8, { if (1 in it) error("disk") else it.forEach { n -> written += "row$n" } }).apply { begin(scope) }
        repeat(4) { b.add(it) }
        b.close()
        awaitWritten(2)
        assertEquals(listOf("row2", "row3"), written.toList())
    }

    private fun tracker(): NetLogTracker {
        val connections = mockk<ConnectionTrackerRepository>(relaxed = true)
        coEvery { connections.insertBatch(any()) } answers { firstArg<List<ConnectionTracker>>().forEach { written += it.connId } }
        coEvery { connections.updateBatch(any()) } answers { firstArg<List<ConnectionSummary>>().forEach { written += "upd " + it.connId } }
        val settings = mockk<PersistentState>(relaxed = true) { every { logsEnabled } returns true }
        return NetLogTracker(RuntimeEnvironment.getApplication(), connections, mockk(relaxed = true), mockk(relaxed = true), mockk(relaxed = true), settings)
    }

    private fun connection(cid: String) =
        ConnTrackerMetaData(10_000, 0, "10.0.0.1", 1, "192.0.2.1", 443, 1, false, "", "", "", 6, null, cid, "")

    @Test
    fun `the last connections before the vpn stops are written`() = runBlocking {
        val tracker = tracker()
        val vpn = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        tracker.restart(vpn)
        tracker.writeIpLog(connection("a"))
        tracker.updateIpSummary(ConnectionSummary("1", "", "", "a", 1, 1, 1, 1, "", null, null))
        vpn.cancel()
        awaitWritten(2)
        assertEquals(listOf("a", "upd a"), written.toList())
    }

    @Test
    fun `when the vpn starts again at once, the end of the old one does not stop the new log`() = runBlocking {
        val tracker = tracker()
        val old = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        val new = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        tracker.restart(old)
        tracker.writeIpLog(connection("a"))
        tracker.restart(new)
        old.cancel()
        delay(200)
        tracker.writeIpLog(connection("b"))
        new.cancel()
        awaitWritten(2)
        // each run of the vpn has its own writer, so the order between the two is open
        assertEquals(listOf("a", "b"), written.sorted())
    }
}
