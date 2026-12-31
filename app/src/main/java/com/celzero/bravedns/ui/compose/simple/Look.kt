/*
 * Copyright 2026 mmkaya-ui
 * Lanefork, all rights reserved. Proprietary: no copying, changing or sharing without written
 * permission, see LICENSE.
 */
package com.celzero.bravedns.ui.compose.simple

import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.Density
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.layout.Layout
import androidx.compose.runtime.remember
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.getValue
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.FiniteAnimationSpec
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.updateTransition
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.InteractionSource
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.rememberVectorPainter
import androidx.compose.ui.graphics.vector.addPathNodes
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.util.lerp
import kotlin.math.cos
import kotlin.math.sin
import com.celzero.bravedns.ui.compose.help.HelpIcon
import com.celzero.bravedns.ui.compose.themeColor

/*
 * How the app looks. Shape, movement and the parts themselves follow Material 3 Expressive. From Apple's
 * guidelines come the large title that shrinks into the bar, the rows that stand together in one
 * rounded group, and one clear main action per screen.
 */

/** How things move: like a spring that passes its goal a little, colours without that. The numbers are those of Material 3 Expressive. */
internal object Moves {
    fun <T> quick(): FiniteAnimationSpec<T> = spring(0.6f, 800f)
    fun <T> usual(): FiniteAnimationSpec<T> = spring(0.8f, 380f)
    fun <T> slow(): FiniteAnimationSpec<T> = spring(0.8f, 200f)
    fun <T> color(): FiniteAnimationSpec<T> = spring(1f, 1600f)
}

/** Large corners outside, small ones between what belongs together. */
internal val LaneShapes = Shapes(
    extraSmall = RoundedCornerShape(8.dp),
    small = RoundedCornerShape(12.dp),
    medium = RoundedCornerShape(16.dp),
    large = RoundedCornerShape(24.dp),
    extraLarge = RoundedCornerShape(32.dp)
)

// the font of the theme comes as one finished face, which does not know other weights
private fun TextStyle.strong(weight: FontWeight) = copy(fontFamily = FontFamily.SansSerif, fontWeight = weight, letterSpacing = (-0.01).em)

/** Titles say with weight what they said with size. */
internal fun Typography.expressive(): Typography = copy(
    displayLarge = displayLarge.strong(FontWeight.Bold),
    displayMedium = displayMedium.strong(FontWeight.Bold),
    displaySmall = displaySmall.strong(FontWeight.Bold),
    headlineLarge = headlineLarge.strong(FontWeight.Bold),
    headlineMedium = headlineMedium.strong(FontWeight.Bold),
    headlineSmall = headlineSmall.strong(FontWeight.Bold),
    titleLarge = titleLarge.strong(FontWeight.SemiBold),
    titleMedium = titleMedium.strong(FontWeight.SemiBold),
    titleSmall = titleSmall.copy(fontWeight = FontWeight.SemiBold),
    labelLarge = labelLarge.copy(fontWeight = FontWeight.SemiBold)
)

/** Selected and stressed parts get a breath of the theme's own colour in the place of a grey. */
internal fun ColorScheme.expressive(): ColorScheme = copy(
    primaryContainer = lerp(surface, primary, 0.22f),
    secondaryContainer = lerp(surfaceContainer, primary, 0.18f),
    // thin lines part things, they are not there to be looked at
    outlineVariant = lerp(surfaceContainer, onSurface, 0.16f)
)

private val LocalInGroup = compositionLocalOf { false }

/** Cards that belong together: one rounded block with thin gaps. */
@Composable
internal fun Group(modifier: Modifier = Modifier, title: String? = null, content: @Composable ColumnScope.() -> Unit) {
    Column(modifier.fillMaxWidth()) {
        if (title != null) {
            Text(title, Modifier.padding(start = 16.dp, top = 8.dp, bottom = 8.dp).semantics { heading() },
                color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.titleSmall)
        }
        CompositionLocalProvider(LocalInGroup provides true) {
            Column(Modifier.clip(MaterialTheme.shapes.large), Arrangement.spacedBy(2.dp), content = content)
        }
    }
}

/** A card alone, or one row of a [Group]. Under a finger its corners get rounder. */
@Composable
internal fun PlainCard(modifier: Modifier = Modifier, onClick: (() -> Unit)? = null, content: @Composable ColumnScope.() -> Unit) {
    val source = remember { MutableInteractionSource() }
    val pressed by source.collectIsPressedAsState()
    val rest = if (LocalInGroup.current) 4.dp else 24.dp
    val corner by animateDpAsState(if (pressed) 20.dp else rest, Moves.quick(), label = "corner")
    Column(
        modifier.fillMaxWidth().clip(RoundedCornerShape(corner.coerceAtLeast(0.dp))).background(themeColor(androidx.cardview.R.attr.cardBackgroundColor))
            .then(if (onClick != null) Modifier.clickable(source, LocalIndication.current, role = Role.Button, onClick = onClick) else Modifier)
            .padding(16.dp),
        content = content
    )
}

/** The name of a page, large, with what can be done there at the end. */
@Composable
internal fun PageTitle(title: String, modifier: Modifier = Modifier, note: String? = null, end: (@Composable RowScope.() -> Unit)? = null) {
    Row(modifier.fillMaxWidth().padding(start = 20.dp, end = 16.dp, top = 20.dp, bottom = 12.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(title, Modifier.semantics { heading() }, color = MaterialTheme.colorScheme.onSurface, style = MaterialTheme.typography.headlineMedium)
            if (note != null) Text(note, Modifier.padding(top = 4.dp), color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium)
        }
        end?.invoke(this)
    }
}

/** The name of the card below, in line with what the card says. */
@Composable
internal fun SectionTitle(title: String, modifier: Modifier = Modifier) {
    Text(title, modifier.padding(start = 32.dp, end = 16.dp, top = 16.dp, bottom = 8.dp).semantics { heading() },
        color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.titleSmall)
}

/** A row that leads to another page. */
@Composable
internal fun MenuRow(title: String, note: String?, icon: Painter?, modifier: Modifier = Modifier, help: Boolean = true, end: @Composable () -> Unit = { Chevron() }, onClick: (() -> Unit)?) {
    PlainCard(modifier, onClick) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            if (icon != null) {
                IconTile(icon)
                Spacer(Modifier.width(16.dp))
            }
            Column(Modifier.weight(1f)) {
                Text(title, color = MaterialTheme.colorScheme.onSurface, style = MaterialTheme.typography.bodyLarge)
                if (note != null) Text(note, Modifier.padding(top = 2.dp), color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium)
            }
            if (help) HelpIcon(title)
            end()
        }
    }
}

/** The picture at the start of a row. */
@Composable
internal fun IconTile(icon: ImageVector, modifier: Modifier = Modifier, color: Color = MaterialTheme.colorScheme.primary) =
    IconTile(rememberVectorPainter(icon), modifier, color)

@Composable
internal fun IconTile(icon: Painter, modifier: Modifier = Modifier, color: Color = MaterialTheme.colorScheme.primary) {
    Box(modifier.size(40.dp).clip(MaterialTheme.shapes.small).background(color.copy(alpha = 0.15f)), Alignment.Center) {
        Icon(icon, null, Modifier.size(22.dp), tint = color)
    }
}

/** A page or list without anything in it: a quiet sign, what is missing and, if there is one, the next step. */
@Composable
internal fun EmptyNote(icon: ImageVector, title: String, modifier: Modifier = Modifier, note: String? = null) {
    Column(modifier.fillMaxWidth().padding(horizontal = 32.dp, vertical = 24.dp), Arrangement.spacedBy(8.dp), Alignment.CenterHorizontally) {
        Box(Modifier.size(72.dp).background(MaterialTheme.colorScheme.secondaryContainer, CircleShape), Alignment.Center) {
            Icon(icon, null, Modifier.size(32.dp), tint = MaterialTheme.colorScheme.onSecondaryContainer)
        }
        Text(title, Modifier.padding(top = 8.dp), color = MaterialTheme.colorScheme.onSurface, style = MaterialTheme.typography.titleMedium, textAlign = TextAlign.Center)
        if (note != null) Text(note, color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium, textAlign = TextAlign.Center)
    }
}

/** What a row begins with (a picture), says, and ends with. */
@Composable
internal fun RowParts(icon: ImageVector?, end: (@Composable () -> Unit)?, modifier: Modifier = Modifier, text: @Composable ColumnScope.() -> Unit) {
    Row(modifier.fillMaxWidth(), Arrangement.spacedBy(16.dp), Alignment.CenterVertically) {
        if (icon != null) IconTile(icon)
        Column(Modifier.weight(1f), content = text)
        end?.invoke()
    }
}

/** Says that a row leads somewhere, or with [open] that it unfolds. */
@Composable
internal fun Chevron(open: Boolean? = null) {
    val turn by animateFloatAsState(if (open == true) 180f else 0f, Moves.usual(), label = "chevron")
    Icon(if (open == null) LaneIcons.Next else LaneIcons.Down, null, Modifier.size(20.dp).graphicsLayer { rotationZ = turn },
        tint = MaterialTheme.colorScheme.onSurfaceVariant)
}

/** The small bar at the top of a sheet: it can be pulled down. */
@Composable
internal fun SheetHandle(modifier: Modifier = Modifier) {
    Box(modifier.fillMaxWidth().padding(top = 12.dp, bottom = 20.dp), contentAlignment = Alignment.Center) {
        Box(Modifier.size(32.dp, 4.dp).clip(CircleShape).background(themeColor(com.celzero.bravedns.R.attr.border)))
    }
}

/** The one thing to do on a screen. */
@Composable
internal fun MainButton(text: String, icon: ImageVector? = null, modifier: Modifier = Modifier, enabled: Boolean = true, onClick: () -> Unit) {
    val source = remember { MutableInteractionSource() }
    Button(onClick, modifier.fillMaxWidth().heightIn(min = 56.dp), enabled, pressable(source), interactionSource = source) { Inside(text, icon) }
}

/** What can be done as well. */
@Composable
internal fun SideButton(text: String, icon: ImageVector? = null, modifier: Modifier = Modifier, enabled: Boolean = true, onClick: () -> Unit) {
    val source = remember { MutableInteractionSource() }
    FilledTonalButton(onClick, modifier.fillMaxWidth().heightIn(min = 52.dp), enabled, shape = pressable(source), interactionSource = source) { Inside(text, icon) }
}

/** Round at rest, with corners under a finger. */
@Composable
private fun pressable(source: InteractionSource): Shape {
    val pressed by source.collectIsPressedAsState()
    val corner by animateDpAsState(if (pressed) 14.dp else 28.dp, Moves.quick(), label = "button")
    return RoundedCornerShape(corner)
}

@Composable
private fun RowScope.Inside(text: String, icon: ImageVector?) {
    if (icon != null) {
        Icon(icon, null, Modifier.size(20.dp))
        Spacer(Modifier.width(10.dp))
    }
    Text(text, style = MaterialTheme.typography.titleMedium, textAlign = TextAlign.Center)
}

/** The outline of a [Badge]: [petals] waves of the height [wave] around a circle. */
private data class Bloom(val petals: Int, val wave: Float) {
    fun radius(angle: Float) = 1f - wave + wave * cos(petals * angle)
}

private val CALM = Bloom(9, 0f)
private val FLOWER = Bloom(9, 0.055f)
private val BURST = Bloom(12, 0.1f)

/** The ground of the sign on the home screen: a circle at rest, a flower while it protects, a burst when something is wrong. */
@Composable
internal fun Badge(on: Boolean, alarm: Boolean, color: Color, size: Dp = 72.dp, content: @Composable BoxScope.() -> Unit) {
    val shape = if (alarm) BURST else if (on) FLOWER else CALM
    val move = updateTransition(shape, "badge")
    val way by move.animateFloat({ Moves.slow() }, "shape") { if (it == move.targetState) 1f else 0f }
    val ground by animateColorAsState(color, Moves.color(), label = "ground")
    Box(
        Modifier.size(size).drawBehind {
            val half = this.size.minDimension / 2
            val path = Path()
            for (i in 0 until OUTLINE) {
                val angle = (2 * Math.PI * i / OUTLINE).toFloat()
                val far = half * lerp(move.currentState.radius(angle), move.targetState.radius(angle), way)
                val x = center.x + far * sin(angle)
                val y = center.y - far * cos(angle)
                if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
            }
            path.close()
            drawPath(path, ground)
        },
        Alignment.Center, content = content
    )
}

private const val OUTLINE = 180

/** One family of pictures, drawn with one line. */
internal object LaneIcons {
    private fun of(name: String, vararg lines: String): Lazy<ImageVector> = lazy {
        ImageVector.Builder(name, 24.dp, 24.dp, 24f, 24f).apply {
            lines.forEach {
                addPath(addPathNodes(it), stroke = SolidColor(Color.Black), strokeLineWidth = 2f, strokeLineCap = StrokeCap.Round, strokeLineJoin = StrokeJoin.Round)
            }
        }.build()
    }

    val Shield by of("shield", "M12 3L19 6V11C19 16 16 19 12 21C8 19 5 16 5 11V6Z", "M9 12L11 14L15 10")
    val Lock by of("lock", "M8 11V8A4 4 0 0 1 16 8V11", "M7 11H17A2 2 0 0 1 19 13V18A2 2 0 0 1 17 20H7A2 2 0 0 1 5 18V13A2 2 0 0 1 7 11Z", "M12 15V16")
    val Outside by of("outside", "M14 4H20V10", "M20 4L11 13", "M18 14V18A2 2 0 0 1 16 20H6A2 2 0 0 1 4 18V8A2 2 0 0 1 6 6H10")
    val Router by of("router", "M6 14H18A2 2 0 0 1 20 16V18A2 2 0 0 1 18 20H6A2 2 0 0 1 4 18V16A2 2 0 0 1 6 14Z", "M8 17H8.01", "M15 14V10", "M11.5 6.5A5 5 0 0 1 18.5 6.5")
    val Broken by of("broken", "M9 17H7A5 5 0 0 1 7 7H8", "M15 7H17A5 5 0 0 1 17 17H16", "M12 9V6", "M12 18V15")
    val Layers by of("layers", "M12 3L21 7.5L12 12L3 7.5Z", "M3 12L12 16.5L21 12", "M3 16.5L12 21L21 16.5")
    val Lines by of("lines", "M7 20V15C7 10 17 13 17 7V4", "M14 7L17 4L20 7", "M7 10V4")
    val Help by of("help", "M12 21A9 9 0 1 1 12 3A9 9 0 0 1 12 21Z", "M9.5 9.5A2.5 2.5 0 1 1 12 12.5V13.5", "M12 17H12.01")
    val Drop by of("drop", "M12 3C12 3 5.5 10 5.5 14.5A6.5 6.5 0 0 0 18.5 14.5C18.5 10 12 3 12 3Z")
    val Days by of("days", "M4 12A8 8 0 1 0 6.5 6.2L4 8.5", "M4 4.5V8.5H8", "M12 8V12L14.5 14")
    val Eye by of("eye", "M2.5 12C5 7.5 8.3 5.5 12 5.5S19 7.5 21.5 12C19 16.5 15.7 18.5 12 18.5S5 16.5 2.5 12Z", "M12 14.5A2.5 2.5 0 1 0 12 9.5A2.5 2.5 0 0 0 12 14.5Z")
    val Pin by of("pin", "M12 21C12 21 5 15 5 10A7 7 0 0 1 19 10C19 15 12 21 12 21Z", "M12 12.5A2.5 2.5 0 1 0 12 7.5A2.5 2.5 0 0 0 12 12.5Z")
    val Pack by of("pack", "M4 8L12 4L20 8V16L12 20L4 16Z", "M4 8L12 12L20 8", "M12 12V20")
    val Search by of("search", "M11 18A7 7 0 1 0 11 4A7 7 0 0 0 11 18Z", "M16 16L20 20")
    val Next by of("next", "M9 6L15 12L9 18")
    val Down by of("down", "M6 9L12 15L18 9")
    val Back by of("back", "M19 12H5", "M12 19L5 12L12 5")
    val Tune by of("tune", "M4 8H12", "M18 8H20", "M15 10A2 2 0 1 0 15 6A2 2 0 0 0 15 10Z", "M4 16H6", "M12 16H20", "M9 18A2 2 0 1 0 9 14A2 2 0 0 0 9 18Z")
    val Bell by of("bell", "M6 16V11A6 6 0 0 1 18 11V16L20 18H4Z", "M10.5 21H13.5")
    val Pause by of("pause", "M9 6V18", "M15 6V18")
    val Plus by of("plus", "M12 5V19", "M5 12H19")
    val Minus by of("minus", "M5 12H19")
    val Play by of("play", "M8 5L19 12L8 19Z")
    val Phone by of("phone", "M8 3H16A2 2 0 0 1 18 5V19A2 2 0 0 1 16 21H8A2 2 0 0 1 6 19V5A2 2 0 0 1 8 3Z", "M11 18H13")
    val Globe by of("globe", "M12 21A9 9 0 1 1 12 3A9 9 0 0 1 12 21Z", "M3 12H21", "M12 3C15 6.5 15 17.5 12 21C9 17.5 9 6.5 12 3Z")
    val Rules by of("rules", "M4 7H20", "M4 12H14", "M4 17H10")
}

/** Lines longer than this are hard to follow, and a button as wide as a tablet looks lost. */
private val PAGE_WIDTH = 680.dp

/** Keeps a page in the middle of a wide screen. On a phone held upright, nothing changes. */
@Composable
internal fun InTheMiddle(content: @Composable () -> Unit) {
    val ground = MaterialTheme.colorScheme.background
    val sides = remember { Sides() }
    // the camera and Android's own buttons lie in the room at the sides, so the page does not keep clear of them once more
    Layout(content, Modifier.drawBehind { if (sides.room > 0) drawRect(ground) }.consumeWindowInsets(sides)) { parts, room ->
        val most = PAGE_WIDTH.roundToPx()
        val tooWide = room.hasBoundedWidth && room.maxWidth > most
        val inner = if (tooWide) room.copy(minWidth = minOf(room.minWidth, most), maxWidth = most) else room
        val pages = parts.map { it.measure(inner) }
        val widest = pages.maxOfOrNull { it.width } ?: 0
        // an Activity only asks how wide the page is; one that fills its part gets the whole screen, or it would stick to the edge
        val width = if (tooWide && widest >= most) room.maxWidth else maxOf(room.minWidth, widest)
        val height = maxOf(room.minHeight, pages.maxOfOrNull { it.height } ?: 0)
        sides.room = if (tooWide) (width - most).coerceAtLeast(0) / 2 else 0
        layout(width, height) { pages.forEach { it.place(sides.room, 0) } }
    }
}

private class Sides : WindowInsets {
    var room by mutableIntStateOf(0)
    override fun getLeft(density: Density, layoutDirection: LayoutDirection) = room
    override fun getRight(density: Density, layoutDirection: LayoutDirection) = room
    override fun getTop(density: Density) = 0
    override fun getBottom(density: Density) = 0
}

/** A phone on its side: little height, so what is usually below goes to the side. */
@Composable
internal fun onItsSide(): Boolean = LocalConfiguration.current.let { it.screenHeightDp < 480 && it.screenWidthDp >= 600 }
