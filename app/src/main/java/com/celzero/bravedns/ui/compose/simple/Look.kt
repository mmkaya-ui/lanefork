/*
 * Copyright 2026 mmkaya-ui
 * Lanefork, all rights reserved. Proprietary: no copying, changing or sharing without written
 * permission, see LICENSE.
 */
package com.celzero.bravedns.ui.compose.simple

import androidx.compose.ui.res.stringResource
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.Density
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.testTag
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
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.sp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.rememberVectorPainter
import androidx.compose.ui.graphics.vector.addPathNodes
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.util.lerp
import kotlin.math.cos
import kotlin.math.sin
import com.celzero.bravedns.R
import com.celzero.bravedns.ui.compose.help.HelpIcon
import com.celzero.bravedns.ui.compose.themeColor

/*
 * How the app looks. Shape, movement and the parts themselves follow Material 3 Expressive. From Apple's
 * guidelines come the large title, the rows that stand together in one rounded group, the bar that
 * floats over the page, and one clear main action per screen.
 */

/** The colours that carry the app. Each of them is a ground for [Navy] text, in the light and in the dark. */
internal object Paint {
    val Navy = Color(0xFF0E1726)
    val Blue = Color(0xFF4DA3FF)
    val Red = Color(0xFFFF6B6F)
    val Amber = Color(0xFFFFC24D)
    val Grey = Color(0xFF93A1BA)
    /** Text next to the title on [Navy]. */
    val OnNavy = Color(0xFFC6D2E6)
    /** What rests on [Navy], and what is written on that. */
    val Resting = Color(0xFF2A3853)
    val OnResting = Color(0xFFD5DEEE)
    val RestingLine = Color(0xFF3A4A69)

    val BlueTile = Color(0xFFA9D3FF)
    val OrangeTile = Color(0xFFFFC9A8)
    val TealTile = Color(0xFFA5EBE2)
    val RedTile = Color(0xFFFFB9BB)
    val AmberTile = Color(0xFFFFE0A3)
    val GreyTile = Color(0xFFC9D3E4)
    val GreenTile = Color(0xFFA9E3CB)
}

/** The two green themes keep their own colour for what others show in blue. */
@Composable
private fun isGreen() = MaterialTheme.colorScheme.primary.let { it.green > it.blue }

/** The ground of the main action and of what is chosen. */
@Composable
internal fun mainGround(): Color = if (isGreen()) MaterialTheme.colorScheme.primary else Paint.Blue

@Composable
internal fun onMainGround(): Color = if (isGreen()) MaterialTheme.colorScheme.onPrimary else Paint.Navy

/** The ground of what can be done as well. */
@Composable
internal fun sideGround(): Color = MaterialTheme.colorScheme.secondaryContainer

@Composable
internal fun isDark(): Boolean = MaterialTheme.colorScheme.background.luminance() < 0.5f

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
    large = RoundedCornerShape(26.dp),
    extraLarge = RoundedCornerShape(32.dp)
)

/** The letters of the large titles: Roboto Flex, wide and heavy. */
internal val WideLetters = FontFamily(Font(R.font.roboto_flex_wide, FontWeight.ExtraBold))

// the font of the theme comes as one finished face, which does not know other weights
private fun TextStyle.strong(weight: FontWeight) = if (weight == FontWeight.ExtraBold) copy(fontFamily = WideLetters, fontWeight = weight, letterSpacing = (-0.025).em)
    else copy(fontFamily = FontFamily.SansSerif, fontWeight = weight, letterSpacing = (-0.01).em)

/** Titles say with weight what they said with size. */
internal fun Typography.expressive(): Typography = copy(
    displayLarge = displayLarge.strong(FontWeight.ExtraBold),
    displayMedium = displayMedium.strong(FontWeight.ExtraBold),
    displaySmall = displaySmall.strong(FontWeight.ExtraBold),
    headlineLarge = headlineLarge.strong(FontWeight.ExtraBold),
    headlineMedium = headlineMedium.strong(FontWeight.ExtraBold),
    headlineSmall = headlineSmall.strong(FontWeight.ExtraBold),
    titleLarge = titleLarge.strong(FontWeight.Bold),
    titleMedium = titleMedium.strong(FontWeight.Bold),
    titleSmall = titleSmall.copy(fontWeight = FontWeight.SemiBold),
    labelLarge = labelLarge.copy(fontWeight = FontWeight.SemiBold),
    bodyLarge = bodyLarge.copy(letterSpacing = 0.em),
    bodyMedium = bodyMedium.copy(letterSpacing = 0.em),
    bodySmall = bodySmall.copy(letterSpacing = 0.em)
)

/** Selected and stressed parts get a breath of the theme's own colour in the place of a grey. */
internal fun ColorScheme.expressive(): ColorScheme = copy(
    primaryContainer = lerp(surface, primary, 0.22f),
    secondaryContainer = if (primary.green > primary.blue || background.luminance() < 0.5f) lerp(surfaceContainer, primary, 0.18f) else Color(0xFFCFE4FF),
    // thin lines part things, they are not there to be looked at
    outlineVariant = lerp(surfaceContainer, onSurface, 0.16f)
)

/** What a list that is only built while it is scrolled needs to look like a [Group]. */
@Composable
internal fun InGroup(first: Boolean, last: Boolean, modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    val top = if (first) 26.dp else 0.dp
    val bottom = if (last) 26.dp else 0.dp
    CompositionLocalProvider(LocalInGroup provides true) { Box(modifier.clip(RoundedCornerShape(top, top, bottom, bottom))) { content() } }
}

private val LocalInGroup = compositionLocalOf { false }

/** Cards that belong together: one rounded block with thin gaps. */
@Composable
internal fun Group(modifier: Modifier = Modifier, title: String? = null, content: @Composable ColumnScope.() -> Unit) {
    Column(modifier.fillMaxWidth()) {
        if (title != null) {
            GroupTitle(title, Modifier.padding(start = 8.dp, end = 8.dp, top = 12.dp, bottom = 10.dp))
        }
        CompositionLocalProvider(LocalInGroup provides true) {
            Column(Modifier.clip(MaterialTheme.shapes.large), Arrangement.spacedBy(3.dp), content = content)
        }
    }
}

/** What the cards below have in common. */
@Composable
internal fun GroupTitle(title: String, modifier: Modifier = Modifier) {
    Text(title, modifier.semantics { heading() }, color = MaterialTheme.colorScheme.onSurface, style = MaterialTheme.typography.titleMedium.copy(fontSize = 20.sp, lineHeight = 26.sp))
}

/** A card alone, or one row of a [Group]. Under a finger its corners get rounder. */
@Composable
internal fun PlainCard(modifier: Modifier = Modifier, onClick: (() -> Unit)? = null, content: @Composable ColumnScope.() -> Unit) {
    val source = remember { MutableInteractionSource() }
    val pressed by source.collectIsPressedAsState()
    val rest = if (LocalInGroup.current) 6.dp else 26.dp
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
            BigTitle(title)
            if (note != null) Text(note, Modifier.padding(top = 4.dp), color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium)
        }
        end?.invoke(this)
    }
}

/** The largest words of a page. They get smaller before a long word would break in two. [beside]: room that something next to it takes. */
@Composable
internal fun BigTitle(title: String, modifier: Modifier = Modifier, color: Color = MaterialTheme.colorScheme.onSurface, size: TextUnit = 36.sp, beside: Dp = 40.dp) {
    val style = MaterialTheme.typography.headlineLarge.copy(fontSize = size, lineHeight = 1.1.em)
    val measurer = rememberTextMeasurer()
    val room = with(LocalDensity.current) { (minOf(LocalConfiguration.current.screenWidthDp.dp, PAGE_WIDTH) - beside).toPx() }
    val fits = remember(title, style, room) {
        val widest = title.split(' ', '\n').maxOf { measurer.measure(it, style, softWrap = false, maxLines = 1).size.width }
        if (widest <= room) style else style.copy(fontSize = size * (room / widest * 0.98f))
    }
    Text(title, modifier.semantics { heading() }, color = color, style = fits)
}

/** One step back, for pages that are part of another one. */
@Composable
internal fun BackCircle(modifier: Modifier = Modifier, onClick: () -> Unit) {
    Box(modifier.size(48.dp).clip(CircleShape).background(MaterialTheme.colorScheme.surfaceContainer).clickable(role = Role.Button, onClick = onClick).testTag("back"), Alignment.Center) {
        Icon(LaneIcons.Back, stringResource(R.string.prov_back), Modifier.size(24.dp), tint = MaterialTheme.colorScheme.onSurface)
    }
}

/** The name of the card below, in line with what the card says. */
@Composable
internal fun SectionTitle(title: String, modifier: Modifier = Modifier) {
    GroupTitle(title, modifier.padding(start = 24.dp, end = 16.dp, top = 18.dp, bottom = 10.dp))
}

/** A row that leads to another page. */
@Composable
internal fun MenuRow(title: String, note: String?, icon: Painter?, modifier: Modifier = Modifier, tile: Color? = null, help: Boolean = true, end: @Composable () -> Unit = { Chevron() }, onClick: (() -> Unit)?) {
    PlainCard(modifier, onClick) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            if (icon != null) {
                IconTile(icon, color = tile ?: tileColor())
                Spacer(Modifier.width(14.dp))
            }
            Column(Modifier.weight(1f)) {
                Text(title, color = MaterialTheme.colorScheme.onSurface, style = MaterialTheme.typography.titleMedium)
                if (note != null) Text(note, Modifier.padding(top = 2.dp), color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium)
            }
            if (help) HelpIcon(title)
            end()
        }
    }
}

/** What pictures at the start of a row stand on, when nothing else is said. */
@Composable
internal fun tileColor(): Color = if (isGreen()) Paint.GreenTile else Paint.BlueTile

/** The picture at the start of a row, on a ground of the given [color]. */
@Composable
internal fun IconTile(icon: ImageVector, modifier: Modifier = Modifier, color: Color = tileColor()) =
    IconTile(rememberVectorPainter(icon), modifier, color)

@Composable
internal fun IconTile(icon: Painter, modifier: Modifier = Modifier, color: Color = tileColor()) {
    Box(modifier.size(44.dp).clip(RoundedCornerShape(15.dp)).background(color), Alignment.Center) {
        Icon(icon, null, Modifier.size(24.dp), tint = if (color.luminance() > 0.2f) Paint.Navy else Color.White)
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
internal fun RowParts(icon: ImageVector?, end: (@Composable () -> Unit)?, modifier: Modifier = Modifier, tile: Color? = null, text: @Composable ColumnScope.() -> Unit) {
    Row(modifier.fillMaxWidth().heightIn(min = 44.dp), Arrangement.spacedBy(14.dp), Alignment.CenterVertically) {
        if (icon != null) IconTile(icon, color = tile ?: tileColor())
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
    Button(onClick, modifier.fillMaxWidth().heightIn(min = 60.dp), enabled, pressable(source), ButtonDefaults.buttonColors(mainGround(), onMainGround()), interactionSource = source) { Inside(text, icon) }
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
    val corner by animateDpAsState(if (pressed) 14.dp else 30.dp, Moves.quick(), label = "button")
    return RoundedCornerShape(corner)
}

/** A part of [ConnectedButtons]: what it says or shows, and what it does. */
internal class ButtonPart(val text: String, val icon: ImageVector?, val tag: String, val onClick: () -> Unit)

/** One main action and what belongs to it, side by side as one shape. The others show only a picture. */
@Composable
internal fun ConnectedButtons(main: ButtonPart, modifier: Modifier = Modifier, ground: Color = mainGround(), onGround: Color = onMainGround(), others: List<ButtonPart> = emptyList()) {
    Row(modifier.fillMaxWidth().height(IntrinsicSize.Min), Arrangement.spacedBy(4.dp)) {
        Part(main, ground, onGround, first = true, last = others.isEmpty(), Modifier.weight(1f).fillMaxHeight()) { Inside(main.text, main.icon) }
        others.forEachIndexed { i, p ->
            Part(p, sideGround(), MaterialTheme.colorScheme.onSecondaryContainer, first = false, last = i == others.lastIndex, Modifier.width(62.dp).fillMaxHeight()) {
                Icon(p.icon ?: LaneIcons.Next, p.text, Modifier.size(24.dp))
            }
        }
    }
}

@Composable
private fun Part(p: ButtonPart, ground: Color, onGround: Color, first: Boolean, last: Boolean, modifier: Modifier, inside: @Composable RowScope.() -> Unit) {
    val source = remember { MutableInteractionSource() }
    val pressed by source.collectIsPressedAsState()
    val outer by animateDpAsState(if (pressed) 18.dp else 33.dp, Moves.quick(), label = "outer")
    val inner by animateDpAsState(if (pressed) 18.dp else 10.dp, Moves.quick(), label = "inner")
    val start = (if (first) outer else inner).coerceAtLeast(0.dp)
    val end = (if (last) outer else inner).coerceAtLeast(0.dp)
    CompositionLocalProvider(LocalContentColor provides onGround) {
        Row(
            modifier.clip(RoundedCornerShape(start, end, end, start)).background(ground)
                .clickable(source, LocalIndication.current, role = Role.Button, onClick = p.onClick).testTag(p.tag)
                .heightIn(min = 66.dp).padding(horizontal = 12.dp, vertical = 8.dp),
            Arrangement.Center, Alignment.CenterVertically, inside
        )
    }
}

/** One of a few, side by side as one shape: what is chosen is round and in the main colour. */
@Composable
internal fun ConnectedChoice(options: List<String>, chosen: Int, modifier: Modifier = Modifier, tag: String? = null, onChoose: (Int) -> Unit) {
    val words = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold)
    val measurer = rememberTextMeasurer()
    val around = with(LocalDensity.current) { 40.dp.toPx() }
    // a longer word gets more room, so that it does not break
    val room = remember(options, words, around) { options.map { o -> around + o.split(' ').maxOf { measurer.measure(it, words, softWrap = false, maxLines = 1).size.width } } }
    Row(modifier.fillMaxWidth().height(IntrinsicSize.Min).selectableGroup(), Arrangement.spacedBy(4.dp)) {
        options.forEachIndexed { i, text ->
            val on = i == chosen
            val ground by animateColorAsState(if (on) mainGround() else MaterialTheme.colorScheme.surfaceContainer, Moves.color(), label = "choice")
            val start by animateDpAsState(if (on || i == 0) 24.dp else 8.dp, Moves.quick(), label = "start")
            val end by animateDpAsState(if (on || i == options.lastIndex) 24.dp else 8.dp, Moves.quick(), label = "end")
            Box(
                Modifier.weight(room[i]).fillMaxHeight().heightIn(min = 48.dp)
                    .clip(RoundedCornerShape(start.coerceAtLeast(0.dp), end.coerceAtLeast(0.dp), end.coerceAtLeast(0.dp), start.coerceAtLeast(0.dp))).background(ground)
                    .selectable(on, role = Role.RadioButton) { onChoose(i) }.then(if (tag != null) Modifier.testTag("${tag}_$i") else Modifier)
                    .padding(horizontal = 8.dp, vertical = 8.dp),
                Alignment.Center
            ) {
                Text(text, color = if (on) onMainGround() else MaterialTheme.colorScheme.onSurface, style = words, textAlign = TextAlign.Center)
            }
        }
    }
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
                addPath(addPathNodes(it), stroke = SolidColor(Color.Black), strokeLineWidth = 2.2f, strokeLineCap = StrokeCap.Round, strokeLineJoin = StrokeJoin.Round)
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
    val Home by of("home", "M4 11L12 4L20 11V18A2 2 0 0 1 18 20H6A2 2 0 0 1 4 18Z")
    val Pulse by of("pulse", "M3 13H7L10 6L14 18L17 11H21")
    val Power by of("power", "M12 4V12", "M7 7A7.5 7.5 0 1 0 17 7")
    val Block by of("block", "M12 20.5A8.5 8.5 0 1 1 12 3.5A8.5 8.5 0 0 1 12 20.5Z", "M6 6L18 18")
    val Check by of("check", "M5 12.5L10 17L19 7")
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
