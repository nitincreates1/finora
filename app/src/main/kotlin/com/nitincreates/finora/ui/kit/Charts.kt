package com.nitincreates.finora.ui.kit

import androidx.compose.animation.core.*
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.nitincreates.finora.core.SankeyLink
import java.time.LocalDate
import kotlin.math.atan2
import kotlin.math.hypot

data class Pt(val label: String, val value: Long)
data class Slice(val label: String, val value: Long, val color: Color, val key: Long? = null)
data class BarGroup(val label: String, val values: List<Long>)

private const val N = 60
private fun sample(p: List<Pt>): FloatArray { val lo = p.minOf { it.value }.toFloat(); val span = (p.maxOf { it.value } - lo).coerceAtLeast(1f); return FloatArray(N) { i -> val x = i * (p.size - 1) / (N - 1f); val a = x.toInt().coerceAtMost(p.size - 1); val b = (a + 1).coerceAtMost(p.size - 1); val v = p[a].value + (p[b].value - p[a].value) * (x - a); if (p.all { it.value == p[0].value }) .5f else (v - lo) / span } }

/**
 * Drag anywhere to read a value. When the data changes the old shape morphs into the new one, so a period change reads
 * as the same chart moving. [onScrub] receives null when the finger lifts.
 */
@Composable
fun LineChart(points: List<Pt>, modifier: Modifier = Modifier, height: Dp = 160.dp, color: Color = F.c.accent, area: Boolean = true, ground: Color = F.c.bg, ink: Color = F.c.ink, format: (Long) -> String, onScrub: (Pt?) -> Unit = {}) {
    if (points.size < 2) return
    val haptic = LocalHapticFeedback.current; val still = reducedMotion()
    var from by remember { mutableStateOf(FloatArray(N)) }; var to by remember { mutableStateOf(sample(points)) }; val t = remember { Animatable(1f) }; var sel by remember { mutableStateOf<Int?>(null) }
    LaunchedEffect(points) { val now = FloatArray(N) { from[it] + (to[it] - from[it]) * t.value }; from = now; to = sample(points); if (still) t.snapTo(1f) else { t.snapTo(0f); t.animateTo(1f, spring(.85f, 160f)) } }
    val latest by rememberUpdatedState(points); val cb by rememberUpdatedState(onScrub)
    val desc = "Line chart from ${points.first().label}, ${format(points.first().value)}, to ${points.last().label}, ${format(points.last().value)}"
    val bg = ground; val draw = remember { Animatable(if (still) 1f else 0f) }; LaunchedEffect(Unit) { draw.animateTo(1f, tween(900, easing = FastOutSlowInEasing)) }
    Canvas(modifier.fillMaxWidth().height(height).semantics { contentDescription = desc }.pointerInput(Unit) {
        awaitEachGesture {
            val d = awaitFirstDown(); var horizontal = false
            fun set(x: Float) { val i = (x / size.width * (latest.size - 1)).let { Math.round(it) }.coerceIn(0, latest.size - 1); if (i != sel) { sel = i; haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove); cb(latest[i]) } }
            set(d.position.x)
            while (true) {
                val e = awaitPointerEvent(); val c = e.changes.first(); if (!c.pressed) break
                val m = c.positionChange(); if (!horizontal && kotlin.math.abs(c.position.y - d.position.y) > 60 && kotlin.math.abs(c.position.x - d.position.x) < 30) break
                if (kotlin.math.abs(c.position.x - d.position.x) > 12) horizontal = true
                if (horizontal && m != Offset.Zero) c.consume(); set(c.position.x)
            }
            sel = null; cb(null)
        }
    }) {
        val pad = 10.dp.toPx(); val h = size.height - 2 * pad
        fun y(i: Int) = pad + h * (1 - (from[i] + (to[i] - from[i]) * t.value))
        val path = Path().apply { moveTo(0f, y(0)); for (i in 1 until N) { val x0 = size.width * (i - 1) / (N - 1); val x1 = size.width * i / (N - 1); cubicTo((x0 + x1) / 2, y(i - 1), (x0 + x1) / 2, y(i), x1, y(i)) } }
        val s = sel?.coerceAtMost(points.size - 1); val lit = if (s != null) size.width * s / (points.size - 1) else size.width * draw.value
        // The line draws in from the left once. While dragging, everything after the finger fades back.
        fun stroke(w: Float, alpha: Float) = drawPath(path, color, alpha, Stroke(w, cap = StrokeCap.Round, join = StrokeJoin.Round))
        if (s != null) stroke(2.5.dp.toPx(), .28f)
        clipRect(right = lit, left = -20f, top = -40f, bottom = size.height + 40f) {
            if (area) drawPath(Path().apply { addPath(path); lineTo(size.width, size.height); lineTo(0f, size.height); close() }, Brush.verticalGradient(listOf(color.copy(alpha = .30f), color.copy(alpha = 0f))), draw.value)
            stroke(9.dp.toPx(), .13f); stroke(2.75.dp.toPx(), 1f)
        }
        fun dot(x: Float, y: Float) { drawCircle(Brush.radialGradient(listOf(color.copy(alpha = .55f), color.copy(alpha = 0f)), Offset(x, y), 22.dp.toPx()), 22.dp.toPx(), Offset(x, y)); drawCircle(bg, 7.5.dp.toPx(), Offset(x, y)); drawCircle(if (s != null) ink else color, 4.5.dp.toPx(), Offset(x, y)) }
        if (s != null) { val lo = points.minOf { it.value }.toFloat(); val span = (points.maxOf { it.value } - lo); val yy = pad + h * (1 - if (span <= 0f) .5f else (points[s].value - lo) / span); drawLine(ink, Offset(lit, 0f), Offset(lit, size.height), 1.dp.toPx(), alpha = .45f); dot(lit, yy) }
        else if (draw.value > .98f) dot(size.width - 2, y(N - 1))
    }
}

/** Tap a column or drag across them; the selection snaps from column to column. */
@Composable
fun Bars(groups: List<BarGroup>, colors: List<Color>, modifier: Modifier = Modifier, height: Dp = 170.dp, stacked: Boolean = false, selected: Int? = null, desc: String, scrub: Boolean = false, onTap: (Int) -> Unit = {}) {
    if (groups.isEmpty()) return
    val g = remember { Animatable(0f) }; val still = reducedMotion(); LaunchedEffect(groups) { if (still) g.snapTo(1f) else { g.snapTo(.35f); g.animateTo(1f, spring(.8f, 220f)) } }
    val tm = rememberTextMeasurer(); val muted = F.c.muted; val ink = F.c.ink; val base = F.c.line; val band = F.c.raised; val style = F.t.labelSmall; val cb by rememberUpdatedState(onTap); val n = groups.size; val cur by rememberUpdatedState(selected); val haptic = LocalHapticFeedback.current
    Canvas(modifier.fillMaxWidth().height(height).semantics { contentDescription = desc }.pointerInput(n) { detectTapGestures { cb((it.x / size.width * n).toInt().coerceIn(0, n - 1)) } }.then(if (!scrub) Modifier else Modifier.pointerInput(n) { detectHorizontalDragGestures { c, _ -> c.consume(); val i = (c.position.x / size.width * n).toInt().coerceIn(0, n - 1); if (i != cur) { haptic.performHapticFeedback(HapticFeedbackType.SegmentTick); cb(i) } } })) {
        val foot = 24.dp.toPx(); val h = size.height - foot; val slot = size.width / n
        val max = groups.maxOf { b -> if (stacked) b.values.sumOf { it.coerceAtLeast(0) } else b.values.maxOf { it.coerceAtLeast(0) } }.coerceAtLeast(1).toFloat()
        drawLine(base, Offset(0f, h), Offset(size.width, h), 1.dp.toPx())
        fun column(c: Color, x: Float, y: Float, w: Float, hh: Float) { if (hh <= 0f) return; val r = minOf(w / 2, hh, 7.dp.toPx()); drawPath(Path().apply { moveTo(x, y + hh); lineTo(x, y + r); quadraticTo(x, y, x + r, y); lineTo(x + w - r, y); quadraticTo(x + w, y, x + w, y + r); lineTo(x + w, y + hh); close() }, c) }
        val every = (n / 7 + 1).coerceAtLeast(1)
        groups.forEachIndexed { i, b ->
            val dim = if (selected == null || selected == i) 1f else .38f; if (selected == i) drawRoundRect(band, Offset(slot * i + slot * .04f, 0f), Size(slot * .92f, h), CornerRadius(10.dp.toPx()))
            if (stacked) { val bw = (slot * .56f).coerceAtMost(34.dp.toPx()); var top = h; b.values.forEachIndexed { k, v -> val hh = h * v.coerceAtLeast(0) / max * g.value; drawRect(colors[k % colors.size].copy(alpha = dim), Offset(slot * i + (slot - bw) / 2, top - hh), Size(bw, (hh - 1.5.dp.toPx()).coerceAtLeast(0f))); top -= hh } }
            else { val gap = 2.dp.toPx(); val bw = ((slot * .66f - gap * (b.values.size - 1)) / b.values.size).coerceAtMost(18.dp.toPx()); val tot = bw * b.values.size + gap * (b.values.size - 1); b.values.forEachIndexed { k, v -> val hh = h * v.coerceAtLeast(0) / max * g.value; column(colors[k % colors.size].copy(alpha = dim), slot * i + (slot - tot) / 2 + k * (bw + gap), h - hh, bw, hh) } }
            if (i % every == 0) { val l = tm.measure(b.label, style); drawText(l, if (selected == i) ink else muted, Offset((slot * i + (slot - l.size.width) / 2).coerceIn(0f, (size.width - l.size.width).coerceAtLeast(0f)), h + 6.dp.toPx())) }
        }
    }
}

/** [hole] 0 draws a pie. Tap a slice to select it. */
@Composable
fun Donut(slices: List<Slice>, modifier: Modifier = Modifier, hole: Float = .7f, selected: Int? = null, onTap: (Int?) -> Unit = {}, center: @Composable () -> Unit = {}) {
    val total = slices.sumOf { it.value }.toFloat(); if (total <= 0f) return
    val g = remember { Animatable(0f) }; val still = reducedMotion(); LaunchedEffect(slices) { if (still) g.snapTo(1f) else { g.snapTo(.5f); g.animateTo(1f, spring(.9f, 160f)) } }
    val cb by rememberUpdatedState(onTap); val cur by rememberUpdatedState(slices); val pops = slices.mapIndexed { i, _ -> key(i) { animateFloatAsState(if (selected == i) 1f else 0f, if (still) snap() else spring(.5f, 380f), label = "pop") } }
    Box(modifier.aspectRatio(1f).semantics { contentDescription = "Share of total: " + slices.take(6).joinToString { "${it.label} ${(it.value * 100 / total).toInt()}%" } }, Alignment.Center) {
        Canvas(Modifier.fillMaxSize().pointerInput(Unit) { detectTapGestures { o ->
            val dx = o.x - size.width / 2f; val dy = o.y - size.height / 2f; if (hypot(dx, dy) > size.width / 2f || hypot(dx, dy) < size.width / 2f * hole * .8f) { cb(null); return@detectTapGestures }
            val a = (Math.toDegrees(atan2(dy, dx).toDouble()) + 450) % 360; val tot = cur.sumOf { it.value }.toDouble(); var acc = 0.0; cb(cur.indexOfFirst { acc += it.value / tot * 360; a <= acc }.takeIf { it >= 0 })
        } }) {
            val out = 9.dp.toPx(); val d = size.minDimension - 2 * out; var a = -90f; val w = d * (1 - hole) / 2; val o = Offset((size.width - d) / 2, (size.height - d) / 2)
            slices.forEachIndexed { i, s -> val sw = s.value / total * 360f * g.value; val gap = if (slices.size > 1 && sw > 4f) 2.2f else 0f; val c = s.color.copy(alpha = if (selected == null || selected == i) 1f else .34f)
                // The chosen slice springs outward along its own direction.
                val mid = Math.toRadians((a + sw / 2).toDouble()); val push = Offset(kotlin.math.cos(mid).toFloat(), kotlin.math.sin(mid).toFloat()) * (out * pops[i].value)
                if (hole <= 0f) drawArc(c, a + gap / 2, (sw - gap).coerceAtLeast(.5f), true, o + push, Size(d, d)) else drawArc(c, a + gap / 2, (sw - gap).coerceAtLeast(.5f), false, o + push + Offset(w / 2, w / 2), Size(d - w, d - w), style = Stroke(w)); a += sw }
        }
        if (hole > 0f) center()
    }
}

@Composable
fun Heatmap(start: LocalDate, end: LocalDate, values: Map<LocalDate, Long>, modifier: Modifier = Modifier, color: Color = F.c.accent, selected: LocalDate? = null, onTap: (LocalDate) -> Unit) {
    val first = start.minusDays((start.dayOfWeek.value % 7).toLong()); val weeks = ((end.toEpochDay() - first.toEpochDay()) / 7 + 1).toInt(); val max = values.values.maxOrNull()?.coerceAtLeast(1) ?: 1; val none = F.c.raised; val ink = F.c.ink; val cb by rememberUpdatedState(onTap)
    Canvas(modifier.fillMaxWidth().aspectRatio(weeks.coerceAtLeast(7) / 7f).semantics { contentDescription = "Spending by day. Darkest day is the highest spend." }.pointerInput(start, end) { detectTapGestures { o -> val c = size.width.toFloat() / weeks.coerceAtLeast(7); val d = first.plusDays((o.x / c).toInt() * 7L + (o.y / c).toInt().coerceIn(0, 6)); if (!d.isBefore(start) && !d.isAfter(end)) cb(d) } }) {
        val c = size.width / weeks.coerceAtLeast(7); val g = c * .14f
        for (w in 0 until weeks) for (d in 0..6) { val day = first.plusDays(w * 7L + d); if (day.isBefore(start) || day.isAfter(end)) continue
            val v = (values[day] ?: 0).coerceAtLeast(0); val a = if (v == 0L) 0f else .22f + .78f * kotlin.math.sqrt(v.toFloat() / max); val o = Offset(w * c + g / 2, d * c + g / 2); val s = Size(c - g, c - g)
            drawRoundRect(if (v == 0L) none else color.copy(alpha = a).compositeOver(none), o, s, CornerRadius(c * .2f)); if (day == selected) drawRoundRect(ink, o, s, CornerRadius(c * .2f), style = Stroke(2.dp.toPx())) }
    }
}

@Composable
fun Sankey(links: List<SankeyLink>, modifier: Modifier = Modifier, format: (Long) -> String, colorOf: (String) -> Color, onTap: (String) -> Unit) {
    val left = links.filter { it.to == "Income" }; val right = links.filter { it.from == "Income" }; val total = right.sumOf { it.value }.toFloat(); if (total <= 0f) return
    val tm = rememberTextMeasurer(); val ink = F.c.ink; val muted = F.c.muted; val hub = F.c.accent; val cb by rememberUpdatedState(onTap); val rows = maxOf(left.size, right.size); val a = F.t.labelSmall; val g by animateFloatAsState(1f, label = "s")
    val h = (rows * 58).coerceIn(200, 480).dp
    Canvas(modifier.fillMaxWidth().height(h).semantics { contentDescription = "Money flow. " + left.joinToString { "${it.from} ${format(it.value)} in" } + ". " + right.joinToString { "${it.to} ${format(it.value)} out" } }.pointerInput(links) { detectTapGestures { o -> val side = if (o.x < size.width / 2) left.map { it.from to it.value } else right.map { it.to to it.value }; val gap = 14.dp.toPx(); val sc = (size.height - gap * (rows - 1)) / total; var y = 0f; side.firstOrNull { (_, v) -> y += v * sc + gap; o.y <= y }?.let { cb(it.first) } } }) {
        val gap = 14.dp.toPx(); val sc = (size.height - gap * (rows - 1)) / total * g; val bar = 8.dp.toPx(); val mid = size.width / 2 - bar / 2; val hh = total * sc; val top = (size.height - hh) / 2
        drawRoundRect(hub, Offset(mid, top), Size(bar, hh), CornerRadius(bar / 2))
        fun ribbon(x0: Float, y0: Float, x1: Float, y1: Float, w: Float, c: Color) { val m = (x0 + x1) / 2; drawPath(Path().apply { moveTo(x0, y0); cubicTo(m, y0, m, y1, x1, y1); lineTo(x1, y1 + w); cubicTo(m, y1 + w, m, y0 + w, x0, y0 + w); close() }, c.copy(alpha = .34f)) }
        fun side(l: List<Pair<String, Long>>, isLeft: Boolean) { var y = 0f; var hy = top; var floor = 0f
            l.forEach { (n, v) -> val w = v * sc; val c = colorOf(n); val x = if (isLeft) 0f else size.width - bar; drawRoundRect(c, Offset(x, y), Size(bar, w.coerceAtLeast(2f)), CornerRadius(bar / 2)); if (isLeft) ribbon(bar, y, mid, hy, w, c) else ribbon(mid + bar, hy, x, y, w, c)
                val limit = androidx.compose.ui.unit.Constraints(maxWidth = (size.width * .34f).toInt()); val one = w < 34.dp.toPx(); val amt = tm.measure(format(v), a)
                val name = tm.measure(n, a, overflow = TextOverflow.Ellipsis, maxLines = 1, constraints = limit); val lh = name.size.height.toFloat(); val block = if (one) lh else lh * 2
                val ty = maxOf(y + w / 2 - block / 2, floor).coerceAtMost(size.height - block).coerceAtLeast(0f); floor = ty + block + 1.dp.toPx(); val pad = bar + 8.dp.toPx()
                if (one) { val gapX = 7.dp.toPx(); if (isLeft) { drawText(name, ink, Offset(pad, ty)); drawText(amt, muted, Offset(pad + name.size.width + gapX, ty)) } else { drawText(amt, muted, Offset(size.width - pad - amt.size.width, ty)); drawText(name, ink, Offset(size.width - pad - amt.size.width - gapX - name.size.width, ty)) } }
                else { drawText(name, ink, Offset(if (isLeft) pad else size.width - pad - name.size.width, ty)); drawText(amt, muted, Offset(if (isLeft) pad else size.width - pad - amt.size.width, ty + lh)) }
                y += w + gap; hy += w } }
        side(left.map { it.from to it.value }, true); side(right.map { it.to to it.value }, false)
    }
}

@Composable
fun Legend(items: List<Pair<String, Color>>) = FlowRow(Modifier.padding(top = 10.dp), Arrangement.spacedBy(16.dp), Arrangement.spacedBy(6.dp)) { items.forEach { (l, c) -> Row(verticalAlignment = Alignment.CenterVertically) { Box(Modifier.size(10.dp).clip(CircleShape).background(c)); Spacer(Modifier.width(6.dp)); Text(l, style = F.t.labelSmall, color = F.c.muted) } } }
