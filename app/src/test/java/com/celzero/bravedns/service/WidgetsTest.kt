/*
 * Copyright 2026 mmkaya-ui
 * Lanefork, all rights reserved. Proprietary: no copying, changing or sharing without written
 * permission, see LICENSE.
 */
package com.celzero.bravedns.service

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
import java.io.File
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.koin.core.context.startKoin
import org.koin.core.context.stopKoin
import org.koin.dsl.module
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

    private fun all(name: String) {
        draw("$name-lanes", StatusWidget.views(c, Samples.simple, false), 330, 210)
        draw("$name-lanes-small", StatusWidget.views(c, Samples.simple, false, 118), 330, 118)
        draw("$name-lanes-off", StatusWidget.views(c, Samples.simple.copy(map = Samples.map.copy(running = false)), false), 330, 210)
        Widgets.Mood.entries.forEach { draw("$name-badge-$it", BadgeWidget.views(c, it), 155, 155) }
        Widgets.Mood.entries.forEach { draw("$name-break-$it", BreakWidget.views(c, it), 155, 70) }
        draw("$name-today", TodayWidget.views(c, 1412, listOf(3L, 9, 5, 0, 14, 30, 22, 41)), 155, 155)
        draw("$name-switch", SwitchWidget.views(c, Samples.map), 330, 70)
        draw("$name-app", AppWidget.views(c, Samples.bank, Roads.OUTSIDE), 155, 70)
        draw("$name-app-offline", AppWidget.views(c, Samples.chat, Lane.NONE), 155, 70)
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
    fun `no other app can speak to a widget`() {
        val receivers = c.packageManager.getPackageInfo(c.packageName, PackageManager.GET_RECEIVERS).receivers.orEmpty().filter { "Widget" in it.name && it.packageName == c.packageName && it.name.startsWith("com.celzero") }
        assertEquals(7, receivers.size)
        assertEquals(emptyList<String>(), receivers.filter { it.exported }.map { it.name })
    }
}
