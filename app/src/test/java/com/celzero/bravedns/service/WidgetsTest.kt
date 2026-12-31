/*
 * Copyright 2026 mmkaya-ui
 * Lanefork, all rights reserved. Proprietary: no copying, changing or sharing without written
 * permission, see LICENSE.
 */
package com.celzero.bravedns.service

import android.app.Activity
import android.app.Application
import android.content.Context
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.Canvas
import android.view.View
import android.widget.FrameLayout
import android.widget.RemoteViews
import android.widget.TextView
import androidx.core.graphics.createBitmap
import androidx.test.core.app.ApplicationProvider
import com.celzero.bravedns.R
import com.celzero.bravedns.ui.activity.AppLockActivity
import com.celzero.bravedns.ui.compose.lines.Lane
import com.celzero.bravedns.ui.compose.simple.Samples
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkObject
import io.mockk.unmockkObject
import io.mockk.verify
import java.io.File
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.koin.core.context.startKoin
import org.koin.core.context.stopKoin
import org.koin.dsl.module
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], application = Application::class, qualifiers = "en-rUS-w400dp-h800dp-notnight-xhdpi")
class WidgetsTest {
    private val c = ApplicationProvider.getApplicationContext<Application>()

    // with the lock on, every tap leads into the app, and nothing else has to be there
    @Before fun prepare() {
        stopKoin()
        startKoin { modules(module { single { mockk<PersistentState>(relaxed = true) { every { biometricAuthType } returns 1 } } }) }
    }

    @After fun end() = stopKoin()

    private fun View.said(id: Int) = findViewById<TextView>(id).text.toString()
    private fun View.shown(id: Int) = findViewById<View>(id).visibility == View.VISIBLE

    /** As the home screen of the phone draws it. */
    private fun draw(name: String, views: RemoteViews, wide: Int, tall: Int, context: Context = c): View {
        val v = views.apply(context, FrameLayout(context))
        val d = context.resources.displayMetrics.density
        v.measure(View.MeasureSpec.makeMeasureSpec((wide * d).toInt(), View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec((tall * d).toInt(), View.MeasureSpec.EXACTLY))
        v.layout(0, 0, v.measuredWidth, v.measuredHeight)
        val picture = createBitmap(v.width, v.height).also { v.draw(Canvas(it)) }
        File("build/reports/screens/widgets/$name.png").apply { parentFile!!.mkdirs() }.outputStream().use { picture.compress(Bitmap.CompressFormat.PNG, 100, it) }
        return v
    }

    @Test fun `the list of widgets shows an example, not an empty one`() {
        val lanes = draw("list-lanes", RemoteViews(c.packageName, R.layout.widget_status_preview), 330, 210)
        assertEquals(listOf("You are protected", "VPN", "Direct"), listOf(R.id.widget_head, R.id.widget_line1, R.id.widget_line2).map { lanes.said(it) })
        val switch = draw("list-switch", RemoteViews(c.packageName, R.layout.widget_switch_preview), 330, 70)
        assertEquals(listOf("VPN", "Direct"), listOf(R.id.widget_on_name1, R.id.widget_name3).map { switch.said(it) })
        assertEquals(listOf(true, false), listOf(R.id.widget_on1, R.id.widget_idle1).map { switch.shown(it) })
    }

    private fun all(name: String) {
        draw("$name-lanes", StatusWidget.views(c, Samples.simple, false), 330, 210)
        draw("$name-lanes-small", StatusWidget.views(c, Samples.simple, false, 118), 330, 118)
        draw("$name-lanes-off", StatusWidget.views(c, Samples.simple.copy(map = Samples.map.copy(running = false)), false), 330, 210)
        Widgets.Mood.entries.forEach { draw("$name-badge-$it", BadgeWidget.views(c, it), 155, 155) }
        Widgets.Mood.entries.forEach { draw("$name-break-$it", BreakWidget.views(c, it), 155, 70) }
        draw("$name-today", TodayWidget.views(c, 1412, listOf(3L, 9, 5, 0, 14, 30, 22, 41)), 155, 155)
        draw("$name-switch", SwitchWidget.views(c, Samples.map), 330, 70)
        draw("$name-app", AppWidget.views(c, Samples.bank, AppWidget.Companion.Way(Roads.OUTSIDE, R.string.lane_direct)), 155, 70)
        draw("$name-app-waits", AppWidget.views(c, Samples.chat, AppWidget.Companion.Way(Lane.NONE, R.string.lane_down_waits)), 155, 70)
        draw("$name-app-off", AppWidget.views(c, Samples.mail, AppWidget.Companion.Way(Roads.OUTSIDE, R.string.hero_off)), 155, 70)
    }

    @Test fun `every widget can be drawn in the light`() = all("light")

    @Test @Config(qualifiers = "tr-rTR-w400dp-h800dp-night-xhdpi")
    fun `every widget can be drawn in the dark, in turkish`() = all("tr-dark")

    @Test @Config(qualifiers = "de-rDE-w400dp-h800dp-night-xhdpi")
    fun `every widget can be drawn in german`() = all("de-dark")

    @Test
    fun `the lines show where everything goes`() {
        val v = draw("lanes", StatusWidget.views(c, Samples.simple, false), 330, 210)
        assertEquals("A line is down", v.said(R.id.widget_head))
        // three that count are more than there is room for with the one that is off
        assertEquals("Sweden  Everything else, Chat, example.com", v.said(R.id.widget_line1))
        assertEquals("Home (Flint 2)  No connection, waiting", v.said(R.id.widget_line2))
        assertEquals("Direct  My Bank", v.said(R.id.widget_line3))
        val small = draw("lanes-one", StatusWidget.views(c, Samples.simple, false, 118), 330, 118)
        // the one in trouble is the one to show
        assertEquals("Home (Flint 2)  No connection, waiting", small.said(R.id.widget_line1))
        assertEquals(false, small.shown(R.id.widget_row2))
        // more than there is room for: what is off or empty is only counted
        val off = Samples.home.copy(id = "wg4", state = Road.State.OFF)
        val empty = Road("wg5", "Empty", Road.State.RUNS)
        val used = Road("wg6", "Used", Road.State.RUNS, apps = listOf(Samples.tv))
        val many = Samples.simple.copy(map = RoadMap(true, listOf(off, empty, used, Samples.outside)))
        val full = draw("lanes-many", StatusWidget.views(c, many, false), 330, 210)
        assertEquals(listOf("Used  Television", "Direct  My Bank", "2 more"), listOf(R.id.widget_line1, R.id.widget_line2, R.id.widget_line3).map { full.said(it) })
        assertEquals("Used  Television", draw("lanes-many-one", StatusWidget.views(c, many, false, 118), 330, 118).said(R.id.widget_line1))
        val paused = draw("lanes-many-paused", StatusWidget.views(c, many, true), 330, 210)
        assertEquals(listOf("Used  Paused", "Direct  Everything goes this way", "2 more"), listOf(R.id.widget_line1, R.id.widget_line2, R.id.widget_line3).map { paused.said(it) })
        assertEquals("Paused", draw("lanes-paused", StatusWidget.views(c, Samples.simple, true), 330, 210).said(R.id.widget_head))
    }

    @Test
    fun `the line in use is the marked one and is never left out`() {
        val v = draw("switch", SwitchWidget.views(c, Samples.map), 330, 70)
        assertEquals(true, v.shown(R.id.widget_on1))
        assertEquals(false, v.shown(R.id.widget_on2))
        assertEquals("Direct", v.said(R.id.widget_name3))
        val late = RoadMap(true, listOf(Samples.home, Samples.spare, Samples.sweden, Samples.outside))
        assertEquals(listOf("wg2", "wg1", Roads.OUTSIDE), SwitchWidget.lanes(late).map { it.id })
    }

    @Test
    fun `what a widget calls it follows what is going on`() {
        val on = RoadMap(true, listOf(Samples.sweden, Samples.outside))
        assertEquals(Widgets.Mood.ON, Widgets.moodOf(on, false))
        assertEquals(Widgets.Mood.PAUSED, Widgets.moodOf(on, true))
        assertEquals(Widgets.Mood.OFF, Widgets.moodOf(on.copy(running = false), false))
        assertEquals(Widgets.Mood.DOWN, Widgets.moodOf(Samples.map, false))
    }

    @Test
    fun `with the lock on a widget only opens the app`() {
        mockkObject(VpnController)
        try {
            // everything could be done right now, were it not for the lock
            every { VpnController.isOn() } returns true
            every { VpnController.hasTunnel() } returns true
            every { VpnController.isAppPaused() } returns true
            every { VpnController.isAlwaysOn(any()) } returns false
            for (action in listOf(WidgetTap.START, WidgetTap.STOP, WidgetTap.PAUSE, WidgetTap.RESUME, WidgetTap.MOVE)) {
                assertEquals(action, false, Widgets.may(c, action))
                val tap = shadowOf(Widgets.tap(c, action, "wg1"))
                assertEquals(action, true, tap.isActivity)
                assertEquals(action, AppLockActivity::class.java.name, tap.savedIntent.component?.className)
            }
        } finally {
            unmockkObject(VpnController)
        }
    }

    @Test
    fun `leaving the app draws the widgets anew, going from page to page does not`() {
        mockkObject(Widgets)
        try {
            Widgets.watch(c)
            val first = Robolectric.buildActivity(Activity::class.java).setup()
            val second = Robolectric.buildActivity(Activity::class.java).setup()
            first.pause().stop()
            verify(exactly = 0) { Widgets.refresh(any()) }
            second.pause().stop()
            verify(exactly = 1) { Widgets.refresh(any()) }
        } finally {
            unmockkObject(Widgets)
        }
    }

    @Test
    fun `no other app can speak to a widget`() {
        val receivers = c.packageManager.getPackageInfo(c.packageName, PackageManager.GET_RECEIVERS).receivers.orEmpty().filter { "Widget" in it.name && it.packageName == c.packageName && it.name.startsWith("com.celzero") }
        assertEquals(7, receivers.size)
        assertEquals(emptyList<String>(), receivers.filter { it.exported }.map { it.name })
    }
}
