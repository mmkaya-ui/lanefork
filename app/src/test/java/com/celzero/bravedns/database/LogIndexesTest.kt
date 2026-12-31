/*
 * Copyright 2026 mmkaya-ui
 * Lanefork, all rights reserved. Proprietary: no copying, changing or sharing without written
 * permission, see LICENSE.
 */
package com.celzero.bravedns.database

import android.app.Application
import android.content.Context
import androidx.paging.PagingSource
import androidx.sqlite.db.SupportSQLiteDatabase
import androidx.test.core.app.ApplicationProvider
import com.celzero.bravedns.data.ConnectionSummary
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Logs 20 has fewer indexes than 19. A mistake there would not crash: the app would start over with empty logs. */
@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class)
class LogIndexesTest {
    private val context: Context = ApplicationProvider.getApplicationContext()
    private val name = LogDatabase.LOGS_DATABASE_NAME

    @Before @After
    fun clean() { context.deleteDatabase(name) }

    private fun <T> offMain(block: suspend () -> T): T = runBlocking { withContext(Dispatchers.IO) { block() } }

    private fun <T> SupportSQLiteDatabase.rows(sql: String, read: (android.database.Cursor) -> T): List<T> =
        query(sql).use { c -> buildList { while (c.moveToNext()) add(read(c)) } }

    private fun SupportSQLiteDatabase.indexes() =
        rows("SELECT name FROM sqlite_master WHERE type = 'index' AND name LIKE 'index_%'") { it.getString(0) }.toSet()

    private fun SupportSQLiteDatabase.plan(sql: String) = rows("EXPLAIN QUERY PLAN $sql") { it.getString(3) }.joinToString("; ")

    private fun seen(cid: String, at: Long, held: Boolean = false, app: Int = 10001) = ConnectionTracker().apply {
        connId = cid; timeStamp = at; isBlocked = held; uid = app; ipAddress = "192.0.2.1"; dnsQuery = "a.example"; appName = "App"
    }

    private fun summary(cid: String, bytes: Long, ip: String? = null) =
        ConnectionSummary("10001", "wg1", "", cid, bytes, 7, 3, 9, "done", ip, "DE".takeIf { ip != null })

    /** Fills the logs and puts back the indexes and the number of version 19, as it was released with 0.91. */
    private fun logsOf19() = offMain {
        val db = LogDatabase.restoreProbeBuilder(context, name)
        db.connectionTrackerDAO().insertBatch(List(50) { seen("c$it", it.toLong()) })
        db.dnsLogDAO().insertBatch(List(30) { DnsLog().apply { queryStr = "a$it.example"; time = it.toLong() } })
        db.rethinkConnectionLogDAO().insertBatch(List(20) { RethinkLog().apply { connId = "r$it"; timeStamp = it.toLong() } })
        val raw = db.openHelper.writableDatabase
        raw.execSQL("DROP INDEX index_ConnectionTracker_timeStamp")
        raw.execSQL("DROP INDEX index_DnsLogs_isBlocked_time")
        OLD.forEach { (table, columns) -> columns.forEach { raw.execSQL("CREATE INDEX index_${table}_$it ON $table($it)") } }
        raw.execSQL("DELETE FROM room_master_table")
        raw.version = 19
        db.close()
    }

    private fun isUpgradedWithAllRows(db: LogDatabase) = offMain {
        try {
            val raw = db.openHelper.writableDatabase
            assertEquals(20, raw.version)
            val counts = listOf("ConnectionTracker", "DnsLogs", "RethinkLog").map { t -> raw.rows("SELECT COUNT(*) FROM $t") { it.getInt(0) }.single() }
            assertEquals(listOf(50, 30, 20), counts)
            assertEquals(NEW, raw.indexes().filterNot { it.startsWith("index_Events") }.toSet())
            assertEquals(7L, db.connectionTrackerDAO().getByConnId("c7")?.timeStamp)
        } finally {
            db.close()
        }
    }

    @Test
    fun `the logs of version 19 are kept when the app opens them`() {
        logsOf19()
        isUpgradedWithAllRows(LogDatabase.buildDatabase(context))
    }

    @Test
    fun `the logs of version 19 in a backup can be restored`() {
        logsOf19()
        isUpgradedWithAllRows(LogDatabase.restoreProbeBuilder(context, name))
    }

    @Test
    fun `an upgraded database has the same indexes as a new one`() = offMain {
        val db = LogDatabase.restoreProbeBuilder(context, name)
        assertEquals(NEW, db.openHelper.writableDatabase.indexes().filterNot { it.startsWith("index_Events") }.toSet())
        db.close()
    }

    @Test
    fun `a batch of updates reaches every row, with and without an address`() = offMain {
        val db = LogDatabase.restoreProbeBuilder(context, name)
        val dao = db.connectionTrackerDAO()
        dao.insertBatch(listOf(seen("a", 1), seen("b", 2), seen("c", 3)))
        dao.updateSummaries(listOf(summary("a", 100), summary("gone", 5), summary("b", 200, "198.51.100.7")))
        assertEquals(listOf(100L, 200L, 0L), listOf("a", "b", "c").map { dao.getByConnId(it)!!.downloadBytes })
        assertEquals(listOf("192.0.2.1", "198.51.100.7"), listOf("a", "b").map { dao.getByConnId(it)!!.ipAddress })
        assertEquals("DE", dao.getByConnId("b")!!.flag)
        assertEquals("", dao.getByConnId("c")!!.message)

        val own = db.rethinkConnectionLogDAO()
        own.insertBatch(listOf(RethinkLog().apply { connId = "r" }))
        own.updateSummaries(listOf(summary("r", 300)))
        assertEquals(300L, own.getByConnId("r")!!.downloadBytes)
        db.close()
    }

    @Test
    fun `questions about a time read only that time, and lists are not sorted`() = offMain {
        val db = LogDatabase.restoreProbeBuilder(context, name)
        val raw = db.openHelper.writableDatabase
        listOf(
            "DELETE FROM ConnectionTracker WHERE timeStamp < 5" to "index_ConnectionTracker_timeStamp",
            "SELECT uid, SUM(uploadBytes) FROM ConnectionTracker WHERE timeStamp >= 1 AND timeStamp <= 5 GROUP BY uid" to "index_ConnectionTracker_timeStamp",
            "SELECT COUNT(*) FROM ConnectionTracker WHERE isBlocked = 1 AND timeStamp >= 5" to "index_ConnectionTracker_isBlocked_timeStamp",
            "UPDATE ConnectionTracker SET message = '' WHERE connId = 'a'" to "index_ConnectionTracker_connId",
            "SELECT COUNT(id) FROM DnsLogs WHERE isBlocked = 1 AND time > 5" to "index_DnsLogs_isBlocked_time",
            "DELETE FROM DnsLogs WHERE time < 5" to "index_DnsLogs_time",
            "DELETE FROM RethinkLog WHERE timeStamp < 5" to "index_RethinkLog_timeStamp",
        ).forEach { (sql, index) -> raw.plan(sql).let { assertTrue("$sql: $it", it.contains("SEARCH") && it.contains(index)) } }
        listOf("ConnectionTracker", "DnsLogs").forEach { table ->
            raw.plan("SELECT * FROM $table WHERE +isBlocked = 0 ORDER BY id DESC").let { assertFalse("$table: $it", it.contains("TEMP B-TREE")) }
        }
        db.close()
    }

    @Test
    fun `the list of allowed connections shows the newest first and nothing that was held`() = offMain {
        val db = LogDatabase.restoreProbeBuilder(context, name)
        db.connectionTrackerDAO().insertBatch(List(6) { seen("c$it", it.toLong(), held = it % 3 == 0) })
        db.dnsLogDAO().insertBatch(List(6) { DnsLog().apply { queryStr = "a$it"; time = it.toLong(); isBlocked = it % 3 == 0 } })
        val first = PagingSource.LoadParams.Refresh<Int>(null, 20, false)
        suspend fun <T : Any> all(from: PagingSource<Int, T>) = (from.load(first) as PagingSource.LoadResult.Page).data
        val expected = listOf("c5", "c4", "c2", "c1")
        assertEquals(expected, all(db.connectionTrackerDAO().getAllowedConnections()).map { it.connId })
        assertEquals(expected, all(db.connectionTrackerDAO().getMergedAllowedConnections()).map { it.connId })
        assertEquals(listOf("a5", "a4", "a2", "a1"), all(db.dnsLogDAO().getAllowedDnsLogs()).map { it.queryStr })
        assertEquals(listOf("a3", "a0"), all(db.dnsLogDAO().getBlockedDnsLogs()).map { it.queryStr })
        db.close()
    }

    private companion object {
        val OLD = mapOf(
            "ConnectionTracker" to listOf("ipAddress", "appName", "dnsQuery", "blockedByRule", "proxyDetails"),
            "RethinkLog" to listOf("ipAddress", "appName", "dnsQuery"),
            "DnsLogs" to listOf("queryStr", "responseIps", "isBlocked", "blockLists"),
        )
        val NEW = setOf(
            "index_ConnectionTracker_timeStamp", "index_ConnectionTracker_isBlocked_timeStamp", "index_ConnectionTracker_connId",
            "index_DnsLogs_isBlocked_time", "index_DnsLogs_time",
            "index_RethinkLog_connId", "index_RethinkLog_timeStamp",
        )
    }
}
