package com.nitincreates.finora.ui.kit

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import androidx.compose.animation.core.*
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.core.view.WindowCompat
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/**
 * Fine interlaced line work, after the security engraving on banknotes. It is computed, not copied from any currency,
 * and the seed changes petals and phase so each account gets its own pattern. Purely decorative.
 */
fun Modifier.engraved(seed: Int, color: Color, alpha: Float = .22f, cx: Float = .88f, cy: Float = .22f, reach: Float = .95f): Modifier = drawWithCache {
    val petals = 5 + Math.floorMod(seed * 7 + 3, 6); val phase = Math.floorMod(seed * 37, 360) * PI / 180; val lines = 12; val steps = 168
    val r = size.minDimension * reach; val o = Offset(size.width * cx, size.height * cy); val p = Path()
    fun ring(base: Double, amp: Double, n: Int, count: Int) {
        for (k in 0 until count) for (i in 0..steps) {
            val a = i * 2 * PI / steps; val rr = r * (base + amp * cos(n * a + k * 2 * PI / count + phase)); val x = o.x + (rr * cos(a)).toFloat(); val y = o.y + (rr * sin(a)).toFloat()
            if (i == 0) p.moveTo(x, y) else p.lineTo(x, y)
        }
    }
    ring(.74, .20, petals, lines); ring(.34, .13, petals + 2, 7)
    val s = Stroke(.7.dp.toPx())
    onDrawBehind { clipRect { drawPath(p, color, alpha, s) } }
}

/** Lets a list item reach the screen edges although the list has side padding. */
fun Modifier.bleed(side: Dp) = layout { m, c -> val e = side.roundToPx(); val p = m.measure(c.copy(minWidth = c.maxWidth + 2 * e, maxWidth = c.maxWidth + 2 * e)); layout(p.width - 2 * e, p.height) { p.place(-e, 0) } }

/** Leads a screen with its one important number. */
@Composable
fun Hero(modifier: Modifier = Modifier, color: Color = F.c.hero, seed: Int = 4, content: @Composable ColumnScope.() -> Unit) =
    Column(modifier.fillMaxWidth().clip(RoundedCornerShape(26.dp)).background(color).engraved(seed, Color.White, .13f).padding(20.dp), content = content)

@Composable
fun HeroAmount(label: String, minor: Long, currency: String, roll: Boolean = false, style: TextStyle = F.t.displayMedium) { Text(label, style = F.t.bodyMedium, color = Color.White.copy(alpha = .86f)); Amount(minor, currency, style = style, color = Color.White, roll = roll) }
@Composable
fun HeroNote(text: String) = Text(text, Modifier.padding(top = 4.dp), style = F.t.bodySmall, color = Color.White.copy(alpha = .86f))

/** Direction, amount and share of a change. The arrow turns over when the direction flips. */
@Composable
fun Delta(diff: Long, bp: Int?, currency: String, since: String, up: Color, down: Color, ground: Color) {
    val turn by animateFloatAsState(if (diff < 0) 180f else 0f, if (reducedMotion()) snap() else spring(.6f, 420f), label = "turn"); val c by androidx.compose.animation.animateColorAsState(if (diff < 0) down else up, label = "delta"); val p = LocalPrefs.current
    if (p.hideBalances) return
    Row(verticalAlignment = Alignment.CenterVertically) {
        Canvas(Modifier.size(16.dp).graphicsLayer { rotationZ = turn }) { drawCircle(c); val u = size.width; drawPath(Path().apply { moveTo(u * .5f, u * .24f); lineTo(u * .76f, u * .62f); lineTo(u * .24f, u * .62f); close() }, ground) }
        Spacer(Modifier.width(7.dp)); Text(p.money.format(kotlin.math.abs(diff), currency, true) + (bp?.let { " (${kotlin.math.abs(it) / 100}%)" } ?: ""), style = F.t.labelMedium, color = c, maxLines = 1); Text("  $since", style = F.t.bodySmall, color = Color.White.copy(alpha = .86f), maxLines = 1)
    }
}

/** An account as a note: solid colour, its own engraving, name and balance. */
@Composable
fun NoteCard(name: String, type: String, iconKey: String, color: Int, seed: Int, minor: Long, currency: String, modifier: Modifier = Modifier, onClick: () -> Unit) =
    Column(modifier.width(212.dp).height(124.dp).clip(RoundedCornerShape(18.dp)).background(note(color)).engraved(seed, Color.White, .20f).clickable(onClick = onClick).padding(15.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) { Icon(icon(iconKey), null, Modifier.size(20.dp), tint = Color.White); Spacer(Modifier.width(9.dp)); Column { Text(name, style = F.t.titleSmall, color = Color.White, maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis); Text(type, style = F.t.labelSmall, color = Color.White.copy(alpha = .86f), maxLines = 1) } }
        Spacer(Modifier.weight(1f)); Amount(minor, currency, style = F.t.titleLarge, color = Color.White)
    }

/** Empty states: a blank note rises from a pocket, settles, and stops. */
@Composable
fun PocketArt(v: ImageVector) {
    val still = reducedMotion(); val t = remember { Animatable(if (still) 1f else 0f) }; LaunchedEffect(Unit) { if (!still) { t.animateTo(1f, spring(.55f, 90f)) } }
    val front = F.c.raised; val back = F.c.line
    Box(Modifier.size(132.dp, 104.dp), Alignment.BottomCenter) {
        Canvas(Modifier.matchParentSize()) { drawRoundRect(back, Offset(size.width * .08f, size.height * .42f), Size(size.width * .84f, size.height * .58f), CornerRadius(16.dp.toPx())) }
        Box(Modifier.offset(y = (-34).dp * t.value - 6.dp).size(92.dp, 58.dp).clip(RoundedCornerShape(10.dp)).background(F.c.hero).engraved(9, Color.White, .3f), Alignment.TopStart) { Icon(v, null, Modifier.padding(9.dp).size(19.dp), tint = Color.White) }
        Canvas(Modifier.matchParentSize()) { val y = size.height * .56f; drawRoundRect(front, Offset(0f, y), Size(size.width, size.height - y), CornerRadius(16.dp.toPx())); drawLine(back, Offset(14.dp.toPx(), y + 9.dp.toPx()), Offset(size.width - 14.dp.toPx(), y + 9.dp.toPx()), 1.5.dp.toPx(), pathEffect = androidx.compose.ui.graphics.PathEffect.dashPathEffect(floatArrayOf(12f, 9f))) }
    }
}

private tailrec fun Context.activity(): Activity? = when (this) { is Activity -> this; is ContextWrapper -> baseContext.activity(); else -> null }
/** Status and navigation icons follow what is actually behind them, not the phone's own theme. */
@Composable
fun SystemIcons(darkBehindStatus: Boolean) {
    val view = LocalView.current; val dark = F.c.dark
    fun set(s: Boolean) { view.context.activity()?.window?.let { w -> WindowCompat.getInsetsController(w, view).apply { isAppearanceLightStatusBars = !s; isAppearanceLightNavigationBars = !dark } } }
    DisposableEffect(darkBehindStatus, dark) { set(darkBehindStatus); onDispose { set(dark) } }
}
