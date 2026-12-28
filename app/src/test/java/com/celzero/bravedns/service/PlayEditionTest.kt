/*
 * Copyright 2026 mmkaya-ui
 * Lanefork, all rights reserved. Proprietary: no copying, changing or sharing without written
 * permission, see LICENSE.
 */
package com.celzero.bravedns.service

import android.app.Application
import android.content.Context
import android.content.res.Configuration
import androidx.sqlite.db.SupportSQLiteDatabase
import androidx.test.core.app.ApplicationProvider
import com.celzero.bravedns.BuildConfig
import com.celzero.bravedns.R
import com.celzero.bravedns.database.AppDatabase
import org.junit.Assert.*
import org.junit.Assume.assumeFalse
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.util.Locale

/** The edition for Google Play has nothing against ads, and the whole one still has all of it. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
class PlayEditionTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()

    private fun names(db: SupportSQLiteDatabase, column: String, table: String) =
        db.query("SELECT $column FROM $table").use { c -> buildList { while (c.moveToNext()) add(c.getString(0)) } }

    private fun <T> withDb(use: (SupportSQLiteDatabase) -> T): T {
        val db = AppDatabase.buildDatabase(context)
        try {
            return use(db.openHelper.writableDatabase)
        } finally {
            db.close()
        }
    }

    @Test
    fun `Google Play gets no list against ads, the whole app keeps them`() {
        val play = BlocklistCatalog.offered(false)
        assertEquals(setOf(BlocklistGroup.SECURITY, BlocklistGroup.CONTENT, BlocklistGroup.BYPASS), play.map { it.group }.toSet())
        assertTrue(BlocklistCatalog.offered(true).containsAll(play))
        assertEquals(setOf(BlocklistGroup.ADS, BlocklistGroup.DEVICE),
            (BlocklistCatalog.offered(true) - play.toSet()).map { it.group }.toSet())
        assertEquals(if (BuildConfig.AD_BLOCKING) "mmkaya.app.multivpn" else "mmkaya.app.lanefork", BuildConfig.APPLICATION_ID)
    }

    @Test
    fun `every level of this edition uses lists that it has`() {
        SimpleMode.Blocking.entries.forEach { level ->
            level.lists.keys.forEach { assertNotNull("$level $it", BlocklistCatalog.get(it)) }
            assertEquals(level, SimpleMode.blockingOf(level.lists.map { Blocklists.Choice(it.key, it.value) }))
        }
        assertNotNull(BlocklistCatalog.get(BlocklistCatalog.RECOMMENDED))
    }

    @Test
    fun `a backup of the whole app brings no list against ads or of one's own to Google Play`() {
        val saved = """[{"id":"hz_pro","optimized":true},{"id":"own_1f","name":"Mine","url":"https://example.com/l.txt"},{"id":"hz_tif"}]"""
        val kept = Blocklists.read(saved).map { it.id }
        assertEquals(if (BuildConfig.AD_BLOCKING) listOf("hz_pro", "own_1f", "hz_tif") else listOf("hz_tif"), kept)
    }

    @Test
    fun `dns servers against ads go, except the one in use`() = withDb { db ->
        val ads = "url LIKE '%adguard%' OR url LIKE '%//p2.%' OR url LIKE '%//p3.%'"
        if (BuildConfig.AD_BLOCKING) assertEquals(3, names(db, "name", "DoTEndpoint WHERE $ads").size)
        else assertEquals(emptyList<String>(), names(db, "name", "DoTEndpoint WHERE $ads"))
        db.execSQL("UPDATE DoTEndpoint SET isSelected = 1 WHERE url LIKE '%//p2.%'")
        AppDatabase.removeAdBlockingDns(db)
        assertEquals(if (BuildConfig.AD_BLOCKING) 1 else 0, names(db, "name", "DoTEndpoint WHERE $ads").size)
        assertEquals(emptyList<String>(), names(db, "dnsCryptName", "DNSCryptEndpoint WHERE dnsCryptName LIKE 'Adguard%'"))
        assertEquals(listOf("Unfiltered", "Security", "Family"), names(db, "dnsName", "SmartDnsEndpoint ORDER BY id"))
        assertTrue(names(db, "name", "DoTEndpoint").contains("Cloudflare"))
    }

    @Test
    fun `the words of the Google Play edition promise no ad blocking`() {
        assumeFalse("only on Google Play", BuildConfig.AD_BLOCKING)
        // every language the app has: a text that is not in it falls back to English
        val ads = Regex("(block|stop|filter)[^.]{0,30}\\bads\\b|\\bads (and|or) tracker|adguard|reklam(?!, satın)", RegexOption.IGNORE_CASE)
        val leftOut = setOf("about_multi_intro") // "it has no ads"
        val used = R.string::class.java.fields.filter { f ->
            f.name.startsWith("mk_") || f.name.startsWith("help_") || f.name.startsWith("home_dns") || f.name.startsWith("welcome_") ||
                f.name in setOf("bl_title", "bl_settings_desc", "bl_intro", "bl_start_title", "bl_start_text", "bl_start_button", "bl_update_hint",
                    "bl_group_security_hint", "bl_group_content_hint", "bl_group_bypass_hint", "bl_credits_text")
        }.filter { it.name !in leftOut }
        assertTrue(used.size > 100)
        listOf("en", "tr").forEach { language ->
            val r = context.createConfigurationContext(Configuration(context.resources.configuration).apply { setLocale(Locale.forLanguageTag(language)) }).resources
            used.forEach { f -> assertFalse("$language ${f.name}: ${r.getString(f.getInt(null))}", ads.containsMatchIn(r.getString(f.getInt(null)))) }
            listOf(R.plurals.mk_status_blocked, R.plurals.mk_weekly, R.plurals.mk_weekly_days).forEach {
                assertFalse(ads.containsMatchIn(r.getQuantityString(it, 5, 5, 7)))
            }
        }
    }
}
