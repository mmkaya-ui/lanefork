/*
 * Copyright 2026 mmkaya-ui
 * Lanefork, all rights reserved. Proprietary: no copying, changing or sharing without written
 * permission, see LICENSE.
 */
package com.celzero.bravedns.ui.compose.lines

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.celzero.bravedns.R
import com.celzero.bravedns.service.ProxyManager.ID_WG_BASE
import com.celzero.bravedns.ui.compose.themeColor

/**
 * Every VPN has its own line colour, like the lines on a metro map, and keeps it for good: it
 * depends only on the id of the VPN. Green and red are left out, as they say "runs" and
 * "stopped" everywhere in the app. The order keeps neighbours apart for colour-blind eyes too,
 * and a name always stands next to a line.
 */
object Lines {
    internal val onLight = listOf(0xFF2A78D6, 0xFFC2571A, 0xFF008F8A, 0xFFA87000, 0xFF4A3AA7, 0xFFC43D78)

    /** The same colours as grounds for dark text, for wide lines and whole cards. */
    internal val fills = listOf(0xFF8AB8FF, 0xFFFF8F52, 0xFF2CC9B8, 0xFFF2B53C, 0xFFB59DFF, 0xFFFF8DBB)

    fun fillOf(vpn: String): Color {
        val id = vpn.removePrefix(ID_WG_BASE).toIntOrNull() ?: return Color(0xFF93A1BA)
        return Color(fills[Math.floorMod(id, fills.size)])
    }

    /** [vpn] is the id of a WireGuard VPN, with or without its prefix. */
    fun colorOf(vpn: String, dark: Boolean): Color {
        val id = vpn.removePrefix(ID_WG_BASE).toIntOrNull() ?: return if (dark) Color(0xFF93A1BA) else Color(0xFF5B6472)
        val palette = if (dark) fills else onLight
        return Color(palette[Math.floorMod(id, palette.size)])
    }
}

@Composable
fun lineColor(vpn: String): Color = Lines.colorOf(vpn, themeColor(R.attr.background).luminance() < 0.5f)

/** The mark of a VPN next to its name. */
@Composable
fun LineDot(vpn: String, modifier: Modifier = Modifier, size: Dp = 10.dp) {
    Box(modifier.size(size).background(lineColor(vpn), CircleShape))
}

/**
 * The points of a railway: the track runs straight on, or [diverted] onto the other road. The
 * blade swings over when that changes.
 */
@Composable
fun Points(diverted: Boolean, color: Color, modifier: Modifier = Modifier) {
    val swing by animateFloatAsState(if (diverted) 1f else 0f, tween(260), label = "points")
    val idle = themeColor(R.attr.primaryLightColorText).copy(alpha = 0.45f)
    Canvas(modifier.size(28.dp)) { points(swing, color, idle) }
}

private fun DrawScope.points(swing: Float, color: Color, idle: Color) {
    val w = size.width
    val h = size.height
    val stroke = Stroke(w * 0.11f, cap = StrokeCap.Round)
    fun road(toX: Float, fromY: Float) = Path().apply {
        moveTo(w * 0.35f, h * fromY)
        cubicTo(w * 0.35f, h * 0.42f, toX, h * 0.5f, toX, h * 0.12f)
    }
    val straight = w * 0.35f
    val side = w * 0.8f
    drawPath(road(if (swing < 0.5f) side else straight, 0.62f), idle, style = stroke)
    drawPath(road(straight + (side - straight) * swing, 0.66f), color, style = stroke)
    drawLine(color, Offset(w * 0.35f, h * 0.9f), Offset(w * 0.35f, h * 0.66f), stroke.width, StrokeCap.Round)
}
