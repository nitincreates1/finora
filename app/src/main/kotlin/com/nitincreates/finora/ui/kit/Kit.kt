package com.nitincreates.finora.ui.kit

import android.provider.Settings
import androidx.compose.animation.*
import androidx.compose.animation.core.*
import androidx.compose.foundation.*
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.*
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.nitincreates.finora.core.Calculator
import com.nitincreates.finora.core.Currencies
import com.nitincreates.finora.core.MoneyMath
import com.nitincreates.finora.data.Prefs
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset

val LocalPrefs = staticCompositionLocalOf { Prefs() }
val LocalBack = staticCompositionLocalOf<() -> Unit> { {} }

val IconMap: Map<String, ImageVector> = linkedMapOf(
    "wallet" to Icons.Rounded.AccountBalanceWallet, "bank" to Icons.Rounded.AccountBalance, "card" to Icons.Rounded.CreditCard, "cash" to Icons.Rounded.Payments, "phone" to Icons.Rounded.PhoneAndroid,
    "food" to Icons.Rounded.Restaurant, "basket" to Icons.Rounded.ShoppingBasket, "coffee" to Icons.Rounded.LocalCafe, "car" to Icons.Rounded.DirectionsCar, "home" to Icons.Rounded.Home, "bolt" to Icons.Rounded.Bolt, "bag" to Icons.Rounded.ShoppingBag,
    "play" to Icons.Rounded.PlayCircle, "health" to Icons.Rounded.MedicalServices, "book" to Icons.AutoMirrored.Rounded.MenuBook, "plane" to Icons.Rounded.Flight, "people" to Icons.Rounded.Group, "gift" to Icons.Rounded.CardGiftcard, "laptop" to Icons.Rounded.LaptopMac,
    "camera" to Icons.Rounded.PhotoCamera, "receipt" to Icons.AutoMirrored.Rounded.ReceiptLong, "percent" to Icons.Rounded.Percent, "tag" to Icons.Rounded.Sell, "work" to Icons.Rounded.Work, "star" to Icons.Rounded.Star, "store" to Icons.Rounded.Storefront,
    "chart" to Icons.AutoMirrored.Rounded.ShowChart, "flag" to Icons.Rounded.Flag, "ring" to Icons.Rounded.Diamond, "bike" to Icons.Rounded.TwoWheeler, "pet" to Icons.Rounded.Pets, "sport" to Icons.Rounded.SportsSoccer, "music" to Icons.Rounded.MusicNote, "shield" to Icons.Rounded.Shield,
)
fun icon(k: String): ImageVector = IconMap[k] ?: Icons.Rounded.Sell

/** True when the phone's "remove animations" setting is on. */
@Composable
fun reducedMotion(): Boolean { val c = LocalContext.current; return remember { Settings.Global.getFloat(c.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f) == 0f } }

// ---------------------------------------------------------------- amounts

/** Hidden balances become dots with a slow sheen, so it is clear they are hidden and not missing. */
@Composable
fun Amount(minor: Long, currency: String, modifier: Modifier = Modifier, style: TextStyle = F.t.titleMedium, color: Color = F.c.ink, trim: Boolean = true, plus: Boolean = false, compact: Boolean = false, roll: Boolean = false, private: Boolean = true) {
    val p = LocalPrefs.current
    if (private && p.hideBalances) { HiddenAmount(modifier, style, color); return }
    val text = if (compact) p.money.compact(minor, currency) else p.money.format(minor, currency, trim, plus)
    if (roll) RollingText(text, modifier, style, color) else Text(text, modifier, color, style = style, maxLines = 1, overflow = TextOverflow.Ellipsis)
}

@Composable
private fun HiddenAmount(modifier: Modifier, style: TextStyle, color: Color) {
    val x = if (reducedMotion()) 0.5f else rememberInfiniteTransition(label = "sheen").animateFloat(-0.5f, 1.5f, infiniteRepeatable(tween(2200, easing = LinearEasing)), label = "x").value
    Text("•••••", modifier.semantics { contentDescription = "Amount hidden" }, style = style.copy(brush = Brush.linearGradient(listOf(color.copy(alpha = .35f), color.copy(alpha = .95f), color.copy(alpha = .35f)), Offset(300f * (x - .4f), 0f), Offset(300f * (x + .4f), 0f))), maxLines = 1)
}

/** Each character slides on its own, so typing a digit moves the grouping commas into place instead of redrawing the number. */
@Composable
fun RollingText(text: String, modifier: Modifier = Modifier, style: TextStyle, color: Color) {
    val still = reducedMotion()
    Row(modifier.clearAndSetSemantics { contentDescription = text; this.text = androidx.compose.ui.text.AnnotatedString(text) }) {
        text.forEachIndexed { i, ch ->
            key(text.length - i) {
                AnimatedContent(ch, transitionSpec = { if (still) EnterTransition.None togetherWith ExitTransition.None else (slideInVertically(spring(.8f, 500f)) { it / 2 } + fadeIn(tween(120))) togetherWith (slideOutVertically(spring(.8f, 500f)) { -it / 2 } + fadeOut(tween(90))) using SizeTransform(false) }, label = "digit") { c -> Text(c.toString(), style = style, color = color, maxLines = 1) }
            }
        }
    }
}

// ---------------------------------------------------------------- structure

@Composable
fun Screen(title: String, modifier: Modifier = Modifier, back: Boolean = true, state: LazyListState = rememberLazyListState(), hero: Boolean = false, actions: @Composable RowScope.() -> Unit = {}, fab: (@Composable () -> Unit)? = null, bottom: (@Composable () -> Unit)? = null, content: LazyListScope.() -> Unit) {
    val go = LocalBack.current
    val lifted by remember { derivedStateOf { state.firstVisibleItemIndex > 0 || state.firstVisibleItemScrollOffset > 8 } }
    val ground by animateColorAsState(if (hero) F.c.hero else F.c.bg, tween(if (reducedMotion()) 0 else 180), label = "bar"); val onGround = if (hero) Color.White else F.c.ink
    Scaffold(
        modifier.imePadding(), containerColor = F.c.bg,
        topBar = {
            Column {
                Row(Modifier.fillMaxWidth().background(ground).statusBarsPadding().heightIn(min = 60.dp).padding(start = if (back) 6.dp else 20.dp, end = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    if (back) IconButton(go) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, "Back", tint = onGround) }
                    Text(title, Modifier.weight(1f).semantics { heading() }, style = if (back) F.t.titleLarge else F.t.headlineMedium, color = onGround, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    actions()
                }
                HorizontalDivider(color = if (hero) ground else if (lifted) F.c.line else Color.Transparent)
            }
        },
        floatingActionButton = { fab?.invoke() }, bottomBar = { bottom?.invoke() }, contentWindowInsets = WindowInsets(0),
    ) { pad ->
        LazyColumn(Modifier.fillMaxSize().padding(pad), state, contentPadding = PaddingValues(start = 20.dp, end = 20.dp, top = if (hero) 0.dp else 8.dp, bottom = if (fab != null) 112.dp else 40.dp), content = content)
    }
}

@Composable
fun Fab(label: String, onClick: () -> Unit) = ExtendedFloatingActionButton(onClick, Modifier.navigationBarsPadding(), containerColor = F.c.accent, contentColor = F.c.onAccent, elevation = FloatingActionButtonDefaults.elevation(3.dp)) { Icon(Icons.Rounded.Add, null); Spacer(Modifier.width(8.dp)); Text(label, style = F.t.labelLarge) }

@Composable
fun Section(title: String, action: String? = null, onAction: () -> Unit = {}) = Row(Modifier.fillMaxWidth().padding(top = 28.dp, bottom = 6.dp), verticalAlignment = Alignment.CenterVertically) {
    Text(title, Modifier.weight(1f).semantics { heading() }, style = F.t.titleMedium, color = F.c.ink)
    if (action != null) Text(action, Modifier.clip(RoundedCornerShape(8.dp)).clickable(role = Role.Button, onClick = onAction).heightIn(min = 40.dp).wrapContentHeight().padding(horizontal = 8.dp), style = F.t.labelMedium, color = F.c.accent)
}

@Composable
fun Panel(modifier: Modifier = Modifier, onClick: (() -> Unit)? = null, pad: Dp = 18.dp, content: @Composable ColumnScope.() -> Unit) {
    val s = RoundedCornerShape(20.dp)
    Column(modifier.fillMaxWidth().clip(s).background(F.c.surface).then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier).padding(pad), content = content)
}

@Composable
fun Badge(iconKey: String, color: Int, size: Dp = 42.dp) = BadgeV(icon(iconKey), hue(color), size)
@Composable
fun BadgeV(v: ImageVector, tint: Color, size: Dp = 42.dp) = Box(Modifier.size(size).clip(RoundedCornerShape(size / 3)).background(tint.copy(alpha = if (F.c.dark) .22f else .17f)), Alignment.Center) { Icon(v, null, Modifier.size(size * .52f), tint = if (F.c.dark) tint else androidx.compose.ui.graphics.lerp(tint, Color.Black, .25f)) }

@Composable
fun Line(title: String, sub: String? = null, lead: (@Composable () -> Unit)? = null, modifier: Modifier = Modifier, onClick: (() -> Unit)? = null, onLong: (() -> Unit)? = null, end: @Composable ColumnScope.() -> Unit = {}) {
    Row(modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).then(if (onClick != null) Modifier.combinedClickable(onLongClick = onLong, onClick = onClick) else Modifier).heightIn(min = 60.dp).padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        if (lead != null) { lead(); Spacer(Modifier.width(14.dp)) }
        Column(Modifier.weight(1f)) {
            Text(title, style = F.t.titleSmall.copy(fontSize = F.t.bodyLarge.fontSize), color = F.c.ink, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (!sub.isNullOrBlank()) Text(sub, style = F.t.bodySmall, color = F.c.muted, maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
        Spacer(Modifier.width(12.dp))
        Column(horizontalAlignment = Alignment.End, content = end)
    }
}

@Composable
fun NavLine(title: String, sub: String? = null, v: ImageVector, tint: Color = F.c.accent, count: Int = 0, onClick: () -> Unit) = Line(title, sub, { BadgeV(v, tint, 40.dp) }, onClick = onClick) {
    Row(verticalAlignment = Alignment.CenterVertically) { if (count > 0) Pill("$count", F.c.accent); Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, null, tint = F.c.muted) }
}

@Composable
fun Pill(text: String, color: Color, modifier: Modifier = Modifier) = Text(text, modifier.clip(CircleShape).background(color.copy(alpha = .15f)).padding(horizontal = 9.dp, vertical = 3.dp), color = color, style = F.t.labelSmall, maxLines = 1)

@Composable
fun Progress(bp: Int, color: Color = F.c.accent, modifier: Modifier = Modifier, height: Dp = 8.dp) {
    val f by animateFloatAsState((bp / 10_000f).coerceIn(0f, 1f), spring(.9f, 200f), label = "progress"); val track = F.c.raised
    // The light theme's warning text colour is too brown for a filled bar.
    val fill = if (!F.c.dark && color == F.c.warn) hue(3) else color
    Box(modifier.fillMaxWidth().height(height).clip(CircleShape).semantics { progressBarRangeInfo = ProgressBarRangeInfo((bp / 10_000f).coerceIn(0f, 1f), 0f..1f) }.drawBehind { drawRect(track); drawRoundRect(fill, size = size.copy(width = size.width * f), cornerRadius = androidx.compose.ui.geometry.CornerRadius(size.height / 2)) })
}

@Composable
fun Empty(v: ImageVector, title: String, body: String, action: String? = null, onAction: () -> Unit = {}) = Column(Modifier.fillMaxWidth().padding(vertical = 44.dp, horizontal = 16.dp), horizontalAlignment = Alignment.CenterHorizontally) {
    PocketArt(v); Spacer(Modifier.height(20.dp))
    Text(title, style = F.t.titleMedium, color = F.c.ink, textAlign = TextAlign.Center); Spacer(Modifier.height(6.dp))
    Text(body, style = F.t.bodyMedium, color = F.c.muted, textAlign = TextAlign.Center)
    if (action != null) { Spacer(Modifier.height(18.dp)); Primary(action, onClick = onAction) }
}

// ---------------------------------------------------------------- controls

@Composable
fun Primary(text: String, modifier: Modifier = Modifier, enabled: Boolean = true, onClick: () -> Unit) = Button(onClick, modifier.heightIn(min = 52.dp), enabled, RoundedCornerShape(16.dp), ButtonDefaults.buttonColors(F.c.accent, F.c.onAccent, F.c.raised, F.c.muted)) { Text(text, style = F.t.labelLarge) }
@Composable
fun Secondary(text: String, modifier: Modifier = Modifier, danger: Boolean = false, onClick: () -> Unit) = Button(onClick, modifier.heightIn(min = 52.dp), true, RoundedCornerShape(16.dp), ButtonDefaults.buttonColors(F.c.raised, if (danger) F.c.expense else F.c.ink)) { Text(text, style = F.t.labelLarge) }

/** The thumb slides between options, keeping one anchor on screen while content changes. */
@Composable
fun <T> Segmented(options: List<Pair<T, String>>, selected: T, modifier: Modifier = Modifier, tint: Color? = null, onSelect: (T) -> Unit) {
    val i = options.indexOfFirst { it.first == selected }.coerceAtLeast(0); val pos by animateFloatAsState(i.toFloat(), spring(.82f, 420f), label = "thumb"); val thumb by animateColorAsState(tint ?: if (F.c.dark) F.c.line else F.c.bg, label = "thumbColor"); val onThumb = if (tint == null) F.c.ink else F.c.bg
    Row(modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(F.c.raised).padding(4.dp).drawBehind { val w = size.width / options.size; drawRoundRect(thumb, Offset(w * pos, 0f), size.copy(width = w), androidx.compose.ui.geometry.CornerRadius(10.dp.toPx())) }.selectableGroup()) {
        options.forEach { (v, l) -> Box(Modifier.weight(1f).height(40.dp).clip(RoundedCornerShape(10.dp)).clickable(remember { MutableInteractionSource() }, null, role = Role.Tab) { onSelect(v) }.semantics { this.selected = v == selected }, Alignment.Center) { Text(l, style = F.t.labelMedium, color = if (v == selected) onThumb else F.c.muted, maxLines = 1, overflow = TextOverflow.Ellipsis) } }
    }
}

@Composable
fun Chip(text: String, on: Boolean, v: ImageVector? = null, tint: Color = F.c.accent, onClick: () -> Unit) = Row(Modifier.clip(RoundedCornerShape(12.dp)).background(if (on) tint.copy(alpha = .18f) else F.c.raised).then(if (on) Modifier.border(1.5.dp, tint, RoundedCornerShape(12.dp)) else Modifier).clickable(role = Role.Checkbox, onClick = onClick).semantics { selected = on }.heightIn(min = 40.dp).padding(horizontal = 13.dp), verticalAlignment = Alignment.CenterVertically) {
    if (v != null) { Icon(v, null, Modifier.size(17.dp), tint = if (on) F.c.ink else F.c.muted); Spacer(Modifier.width(7.dp)) }
    Text(text, style = F.t.labelMedium, color = if (on) F.c.ink else F.c.muted, maxLines = 1)
}

@Composable
fun Field(label: String, value: String, modifier: Modifier = Modifier, lines: Int = 1, number: Boolean = false, error: String? = null, hint: String? = null, caps: Boolean = true, trailing: (@Composable () -> Unit)? = null, onChange: (String) -> Unit) = OutlinedTextField(
    value, onChange, modifier.fillMaxWidth(), label = { Text(label, maxLines = 1, overflow = TextOverflow.Ellipsis) }, singleLine = lines == 1, minLines = lines, isError = error != null, trailingIcon = trailing,
    supportingText = (error ?: hint)?.let { { Text(it) } }, shape = RoundedCornerShape(14.dp), textStyle = F.t.bodyLarge,
    keyboardOptions = KeyboardOptions(if (caps && !number) KeyboardCapitalization.Sentences else KeyboardCapitalization.None, keyboardType = if (number) KeyboardType.Decimal else KeyboardType.Text),
    colors = OutlinedTextFieldDefaults.colors(unfocusedBorderColor = F.c.line, focusedBorderColor = F.c.accent, focusedLabelColor = F.c.accent, unfocusedLabelColor = F.c.muted, unfocusedContainerColor = F.c.surface, focusedContainerColor = F.c.surface),
)

/** Accepts plain numbers and small sums such as 1200+350. */
@Composable
fun MoneyField(label: String, minor: Long?, currency: String, modifier: Modifier = Modifier, hint: String? = null, onChange: (Long?) -> Unit) {
    var text by remember(currency) { mutableStateOf(minor?.takeIf { it != 0L }?.let { MoneyMath.toDecimal(it, currency).stripTrailingZeros().toPlainString() } ?: "") }
    val v = Calculator.eval(text); val parsed = v?.let { runCatching { MoneyMath.toMinor(it, currency) }.getOrNull() }
    Field("$label ($currency)", text, modifier, number = true, error = if (text.isNotBlank() && parsed == null) "Enter a number" else null, hint = if (text.any { it in "+*/×÷" } && parsed != null) "= " + LocalPrefs.current.money.format(parsed, currency) else hint) { s ->
        text = s.filter { it.isDigit() || it in ".,+-*/×÷%" }; onChange(if (text.isBlank()) null else Calculator.eval(text)?.let { d -> runCatching { MoneyMath.toMinor(d, currency) }.getOrNull() })
    }
}

@Composable
fun PickField(label: String, value: String, modifier: Modifier = Modifier, lead: (@Composable () -> Unit)? = null, onClear: (() -> Unit)? = null, onClick: () -> Unit) = Row(modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(F.c.surface).border(1.dp, F.c.line, RoundedCornerShape(14.dp)).clickable(role = Role.DropdownList, onClick = onClick).heightIn(min = 60.dp).padding(horizontal = 14.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
    if (lead != null) { lead(); Spacer(Modifier.width(12.dp)) }
    Column(Modifier.weight(1f)) { Text(label, style = F.t.labelSmall, color = F.c.muted); Text(value.ifBlank { "Choose" }, style = F.t.bodyLarge, color = if (value.isBlank()) F.c.muted else F.c.ink, maxLines = 1, overflow = TextOverflow.Ellipsis) }
    if (onClear != null && value.isNotBlank()) IconButton(onClear) { Icon(Icons.Rounded.Close, "Clear $label", tint = F.c.muted) } else Icon(Icons.Rounded.ExpandMore, null, tint = F.c.muted)
}

@Composable
fun DateField(label: String, value: LocalDate?, modifier: Modifier = Modifier, clearable: Boolean = false, onChange: (LocalDate?) -> Unit) {
    var open by remember { mutableStateOf(false) }
    PickField(label, value?.let { LocalPrefs.current.date(it) } ?: "", modifier, { Icon(Icons.Rounded.CalendarToday, null, Modifier.size(20.dp), tint = F.c.muted) }, if (clearable) ({ onChange(null) }) else null) { open = true }
    if (open) DateDialog(value ?: LocalDate.now(), { open = false }) { onChange(it); open = false }
}

@Composable
fun DateDialog(value: LocalDate, onDismiss: () -> Unit, onPick: (LocalDate) -> Unit) {
    val s = rememberDatePickerState(value.toEpochDay() * 86_400_000)
    DatePickerDialog(onDismiss, { TextButton({ s.selectedDateMillis?.let { onPick(Instant.ofEpochMilli(it).atZone(ZoneOffset.UTC).toLocalDate()) } }) { Text("Set date") } }, dismissButton = { TextButton(onDismiss) { Text("Cancel") } }) { DatePicker(s) }
}

@Composable
fun Toggle(title: String, sub: String? = null, on: Boolean, enabled: Boolean = true, onChange: (Boolean) -> Unit) = Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).toggleableRow(on, enabled, onChange).heightIn(min = 60.dp).padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
    Column(Modifier.weight(1f)) { Text(title, style = F.t.bodyLarge, color = if (enabled) F.c.ink else F.c.muted); if (sub != null) Text(sub, style = F.t.bodySmall, color = F.c.muted) }
    Spacer(Modifier.width(12.dp)); Switch(on, null, enabled = enabled, colors = SwitchDefaults.colors(checkedTrackColor = F.c.accent, checkedThumbColor = F.c.onAccent, uncheckedTrackColor = F.c.raised, uncheckedBorderColor = F.c.muted, uncheckedThumbColor = F.c.muted))
}
private fun Modifier.toggleableRow(on: Boolean, enabled: Boolean, f: (Boolean) -> Unit) = this.then(Modifier.semantics(true) { toggleableState = if (on) androidx.compose.ui.state.ToggleableState.On else androidx.compose.ui.state.ToggleableState.Off; role = Role.Switch }).clickable(enabled = enabled) { f(!on) }

@Composable
fun Sheet(title: String, onDismiss: () -> Unit, content: @Composable ColumnScope.() -> Unit) = ModalBottomSheet(onDismiss, sheetState = rememberModalBottomSheetState(true), containerColor = F.c.bg, contentColor = F.c.ink) {
    Column(Modifier.fillMaxWidth().imePadding().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp).padding(bottom = 28.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) { Text(title, Modifier.semantics { heading() }, style = F.t.titleLarge); content() }
}

data class Option<T>(val value: T, val title: String, val sub: String? = null, val icon: String? = null, val color: Int = 0)
@Composable
fun <T> Picker(title: String, options: List<Option<T>>, onDismiss: () -> Unit, selected: T? = null, search: Boolean = options.size > 9, onPick: (T) -> Unit) = ModalBottomSheet(onDismiss, sheetState = rememberModalBottomSheetState(true), containerColor = F.c.bg, contentColor = F.c.ink) {
    var q by remember { mutableStateOf("") }; val show = options.filter { q.isBlank() || it.title.contains(q, true) || it.sub?.contains(q, true) == true }
    Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp)) {
        Text(title, style = F.t.titleLarge); Spacer(Modifier.height(10.dp))
        if (search) { Field("Search", q, caps = false) { q = it }; Spacer(Modifier.height(6.dp)) }
        LazyColumn(Modifier.heightIn(max = 460.dp), contentPadding = PaddingValues(bottom = 28.dp)) {
            items(show) { o -> Line(o.title, o.sub, o.icon?.let { { Badge(it, o.color, 38.dp) } }, onClick = { onPick(o.value); onDismiss() }) { if (o.value == selected) Icon(Icons.Rounded.Check, "Selected", tint = F.c.accent) } }
            if (show.isEmpty()) item { Text("Nothing matches \"$q\".", Modifier.padding(vertical = 24.dp), color = F.c.muted) }
        }
    }
}

@Composable
fun CurrencyPicker(onDismiss: () -> Unit, selected: String? = null, onPick: (String) -> Unit) = Picker("Currency", remember { Currencies.all.map { Option(it, it, Currencies.displayName(it)) } }, onDismiss, selected, onPick = onPick)

@Composable
fun Confirm(title: String, body: String, action: String, onDismiss: () -> Unit, danger: Boolean = true, onYes: () -> Unit) = AlertDialog(onDismiss, { TextButton({ onYes(); onDismiss() }) { Text(action, color = if (danger) F.c.expense else F.c.accent) } }, dismissButton = { TextButton(onDismiss) { Text("Cancel", color = F.c.ink) } }, title = { Text(title, style = F.t.titleLarge) }, text = { Text(body, style = F.t.bodyMedium, color = F.c.muted) }, containerColor = F.c.surface)

@Composable
fun LookPicker(icon: String, color: Int, icons: Boolean = true, onChange: (String, Int) -> Unit) = Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
    Row(Modifier.horizontalScroll(rememberScrollState()), Arrangement.spacedBy(10.dp)) { Hues.forEachIndexed { i, c -> Box(Modifier.size(44.dp).clip(CircleShape).clickable(role = Role.RadioButton) { onChange(icon, i) }.semantics { contentDescription = "Colour ${i + 1}"; selected = i == color }.padding(5.dp).then(if (i == color) Modifier.border(2.dp, F.c.ink, CircleShape) else Modifier).padding(4.dp).clip(CircleShape).background(c)) } }
    if (icons) Row(Modifier.horizontalScroll(rememberScrollState()), Arrangement.spacedBy(8.dp)) { IconMap.forEach { (k, v) -> Box(Modifier.size(46.dp).clip(RoundedCornerShape(14.dp)).background(if (k == icon) hue(color).copy(alpha = .22f) else F.c.raised).clickable(role = Role.RadioButton) { onChange(k, color) }.semantics { contentDescription = "Icon $k"; selected = k == icon }, Alignment.Center) { Icon(v, null, Modifier.size(22.dp), tint = if (k == icon) F.c.ink else F.c.muted) } } }
}

@Composable
fun Note(text: String, color: Color = F.c.muted, modifier: Modifier = Modifier) = Text(text, modifier.padding(vertical = 4.dp), style = F.t.bodySmall, color = color)
@Composable
fun KV(k: String, v: String, strong: Boolean = false, color: Color = F.c.ink) = Row(Modifier.fillMaxWidth().padding(vertical = 5.dp)) { Text(k, Modifier.weight(1f), style = F.t.bodyMedium, color = F.c.muted); Spacer(Modifier.width(16.dp)); Text(v, style = if (strong) F.t.titleSmall else F.t.bodyMedium, color = color, textAlign = TextAlign.End) }
