/*
 * Copyright 2026 mmkaya-ui
 * Lanefork, all rights reserved. Proprietary: no copying, changing or sharing without written
 * permission, see LICENSE.
 */
package com.celzero.bravedns.database

import android.app.Application
import android.content.Context
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import androidx.sqlite.db.SupportSQLiteOpenHelper
import androidx.sqlite.db.framework.FrameworkSQLiteOpenHelperFactory
import androidx.test.core.app.ApplicationProvider
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Version 78 has database 36 and logs 18. If Room refused the upgraded ones, the app would start over
 * with empty ones, so they are opened here the strict way that checks backups.
 */
@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class)
class UpgradeFrom78Test {
    private val context: Context = ApplicationProvider.getApplicationContext()
    private val name = "upgrade_probe.db"

    @Before @After
    fun clean() { context.deleteDatabase(name) }

    private fun raw(version: Int, upgrade: (SupportSQLiteDatabase) -> Unit = {}): SupportSQLiteOpenHelper =
        FrameworkSQLiteOpenHelperFactory().create(
            SupportSQLiteOpenHelper.Configuration.builder(context).name(name).callback(object : SupportSQLiteOpenHelper.Callback(version) {
                override fun onCreate(db: SupportSQLiteDatabase) = error("no database to start from")
                override fun onUpgrade(db: SupportSQLiteDatabase, oldVersion: Int, newVersion: Int) = upgrade(db)
                override fun onDowngrade(db: SupportSQLiteDatabase, oldVersion: Int, newVersion: Int) {}
            }).build()
        )

    private fun <T> offMain(block: () -> T): T = runBlocking { withContext(Dispatchers.IO) { block() } }

    private fun old(from: Int) =
        AppDatabase::class.java.getDeclaredField("MIGRATION_${from}_${from + 1}").apply { isAccessible = true }.get(null) as Migration

    private fun SupportSQLiteDatabase.count(sql: String) = query(sql).use { it.moveToFirst(); it.getInt(0) }

    private fun SupportSQLiteDatabase.has(table: String) = count("SELECT COUNT(*) FROM sqlite_master WHERE name = '$table'") == 1

    @Test
    fun `settings of version 78 are kept and rethink's servers are gone`() {
        val file = context.getDatabasePath(name).apply { parentFile!!.mkdirs() }
        File("src/main/assets/database/rethink_v31.db").copyTo(file)
        raw(36) { db -> (31..35).forEach { old(it).migrate(db) } }.use { helper ->
            val db = helper.writableDatabase
            assertTrue(db.has("RethinkDnsEndpoint"))
            db.execSQL("INSERT INTO WgHopMap(src, hop, isActive, status) VALUES('wg1', 'wg2', 1, '')")
            db.execSQL("UPDATE DoHEndpoint SET isSelected = 1 WHERE id = (SELECT MIN(id) FROM DoHEndpoint WHERE dohURL NOT LIKE '%rethinkdns.com%' AND dohURL NOT LIKE '%bravedns.com%')")
        }

        val upgraded = AppDatabase.restoreProbeBuilder(context, name)
        try {
            val db = upgraded.openHelper.writableDatabase
            assertEquals(37, db.version)
            listOf("RethinkDnsEndpoint", "RethinkLocalFileTag", "RpnProxy", "SubscriptionStatus", "Sponsor").forEach { assertTrue(it, !db.has(it)) }
            assertEquals(0, db.count("SELECT COUNT(*) FROM DoHEndpoint WHERE dohURL LIKE '%rethinkdns%' OR dohURL LIKE '%bravedns%'"))
            assertEquals(1, db.count("SELECT COUNT(*) FROM DoHEndpoint WHERE dohURL = '${com.celzero.bravedns.util.Constants.QUAD9_DOH}'"))
            assertEquals(1, db.count("SELECT COUNT(*) FROM DoHEndpoint WHERE isSelected = 1"))
            assertEquals("wg2", offMain { upgraded.wgHopMapDao().getBySrc("wg1")?.hop })
        } finally {
            upgraded.close()
        }
    }

    @Test
    fun `a hop is remembered and can be taken away`() {
        File("src/main/assets/database/rethink_v31.db").copyTo(context.getDatabasePath(name).apply { parentFile!!.mkdirs() })
        val db = AppDatabase.restoreProbeBuilder(context, name)
        try {
            offMain {
                val dao = db.wgHopMapDao()
                dao.insert(WgHopMap(0, "wg4", "wg5", true, ""))
                dao.insert(WgHopMap(0, "other", "wg5", false, ""))
                assertEquals(listOf("wg4"), dao.getAllWgs().map { it.src })
                assertNotNull(dao.getBySrc("wg4"))
                assertEquals(1, dao.deleteBySrcAndHop("wg4", "wg5"))
                assertEquals(emptyList<WgHopMap>(), dao.getAllWgs())
            }
        } finally {
            db.close()
        }
    }

    @Test
    fun `logs of version 78 are kept`() {
        LogDatabase.restoreProbeBuilder(context, name).apply { openHelper.writableDatabase; close() }
        raw(18).use { helper ->
            val db = helper.writableDatabase
            LogDatabase.MIGRATION_17_18.migrate(db)
            db.execSQL("DELETE FROM room_master_table")
            assertTrue(db.has("RemoteServiceLog"))
        }
        val upgraded = LogDatabase.restoreProbeBuilder(context, name)
        try {
            val db = upgraded.openHelper.writableDatabase
            assertEquals(LogDatabase.SCHEMA_VERSION, db.version)
            assertTrue(!db.has("RemoteServiceLog") && db.has("DnsLogs"))
        } finally {
            upgraded.close()
        }
    }
}
