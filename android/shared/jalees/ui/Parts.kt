package jalees.ui

import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.runtime.DisposableEffect
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.*
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.animation.core.animateFloat
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import jalees.base.Lang
import jalees.base.tr

// The pieces every screen is built from (DesignSystem.swift, Components.swift): a screen takes these instead of drawing its own.

object Size { val row = 52.dp; val touch = 44.dp; val button = 48.dp; val circle = 36.dp; val tile = 30.dp; val field = 46.dp }
object Corner { val tile = RoundedCornerShape(8.dp); val small = RoundedCornerShape(10.dp); val control = RoundedCornerShape(12.dp); val button = RoundedCornerShape(14.dp); val card = RoundedCornerShape(16.dp); val pill = RoundedCornerShape(50) }

/** Pressed, a thing dims a little: Jalees's touch, with no ripple. */
fun Modifier.press(on: Boolean = true, label: String? = null, dim: Float = 0.7f, role: Role = Role.Button, run: () -> Unit) = composed {
    val src = remember { MutableInteractionSource() }; val down by src.collectIsPressedAsState()
    this.alpha(if (down) dim else 1f).clickable(src, null, on, role = role, onClick = run).then(if (label == null) Modifier else Modifier.semantics { contentDescription = label.tr })
}
/** A row pressed: its ground dims, its words stay. */
fun Modifier.pressRow(on: Boolean = true, run: () -> Unit) = composed {
    val src = remember { MutableInteractionSource() }; val down by src.collectIsPressedAsState(); val c = L.surface2
    this.background(if (down) c else Color.Transparent).clickable(src, null, on, role = Role.Button, onClick = run)
}

@Composable fun Icon(i: ImageVector, size: Number = 20, color: Color = L.ink, m: Modifier = Modifier) = Image(i, null, m.size(size.toFloat().dp), colorFilter = ColorFilter.tint(color))
/** An arrow that points on, or back, whichever way the app reads. */
val onward get() = if (Lang.english) Ic.ChevronRight else Ic.ChevronLeft
val forward get() = if (Lang.english) Ic.ChevronRight else Ic.ChevronLeft
val backward get() = if (Lang.english) Ic.ChevronLeft else Ic.ChevronRight

@Composable fun JButton(text: String, m: Modifier = Modifier, primary: Boolean = false, small: Boolean = false, danger: Boolean = false, icon: ImageVector? = null, on: Boolean = true, run: () -> Unit) {
    val l = L; val shape = if (small) Corner.small else Corner.button
    val ink = if (danger) l.danger else if (primary) l.onPrimary else l.ink
    val fill = if (danger) l.danger.copy(alpha = 0.1f) else if (primary) l.primary else l.surface
    val edge = if (danger) l.danger.copy(alpha = 0.45f) else if (primary) l.primary else l.line
    Row(m.press(on, run = run).alpha(if (on) 1f else 0.45f).clip(shape).background(fill).border(1.dp, edge, shape).heightIn(min = if (small) 36.dp else 48.dp).padding(horizontal = if (small) 12.dp else 16.dp),
        Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally), Alignment.CenterVertically) {
        icon?.let { Icon(it, if (small) 16 else 18, ink) }
        T(text, body(if (small) 14 else 16, Medium, ink), lines = 1, align = TextAlign.Center, min = 11.sp)
    }
}

/** A round button: on a card (36), or in a header (44), plain or over a cover's colour. */
@Composable fun RoundButton(i: ImageVector, label: String, m: Modifier = Modifier, size: Int = 44, over: Boolean = false, dot: Boolean = false, on: Boolean = false, icon: Number = size * 0.43f, run: () -> Unit) {
    val l = L
    Box(m.press(label = label, run = run).size(size.dp)) {
        Box(Modifier.fillMaxSize().clip(CircleShape).background(if (on) l.primary else if (over) Color.Black.copy(alpha = 0.26f) else l.surface).border(1.dp, if (on) l.primary else if (over) Color.White.copy(alpha = 0.14f) else l.line, CircleShape), Alignment.Center) {
            Icon(i, icon, if (on) l.onPrimary else if (over) Color.White else l.ink)
        }
        if (dot) Box(Modifier.align(Alignment.TopEnd).offset((-3).dp, 3.dp).size(9.dp).clip(CircleShape).background(l.accent))
    }
}

@Composable fun Chip(text: String, on: Boolean, m: Modifier = Modifier, count: Int? = null, icon: ImageVector? = null, run: () -> Unit) {
    val l = L; val ink = if (on) l.onPrimary else l.ink
    Row(m.press(run = { host.tick(); run() }).clip(Corner.pill).background(if (on) l.primary else l.surface).border(1.dp, if (on) l.primary else l.line, Corner.pill).height(36.dp).padding(horizontal = 14.dp).semantics { selected = on }, Arrangement.spacedBy(6.dp), Alignment.CenterVertically) {
        icon?.let { Icon(it, 16, ink) }
        T(text, body(14, if (on) Medium else Regular, ink), lines = 1)
        count?.let { Plain("$it", body(13, Regular, ink.copy(alpha = 0.7f)), lines = 1) }
    }
}

/** Equal parts in a rounded box, the chosen one filled. */
@Composable fun <V> Seg(options: List<Pair<V, String>>, value: V, m: Modifier = Modifier, pick: (V) -> Unit) {
    val l = L
    Row(m.fillMaxWidth().height(44.dp).clip(Corner.control).background(l.surface).border(1.dp, l.line, Corner.control)) {
        options.forEachIndexed { i, (v, name) ->
            val on = v == value; val fill by animateColorAsState(if (on) l.primary else l.primary.copy(alpha = 0f))
            if (i > 0) Box(Modifier.width(1.dp).fillMaxHeight().background(l.line))
            Box(Modifier.weight(1f).fillMaxHeight().background(fill).press(role = Role.Tab) { if (!on) { host.tick(); pick(v) } }.semantics { selected = on }.padding(horizontal = 4.dp), Alignment.Center) {
                T(name, body(14.5, if (on) Medium else Regular, if (on) l.onPrimary else l.ink), lines = 1, align = TextAlign.Center, min = 10.sp)
            }
        }
    }
}

// cards of rows

@Composable fun Modifier.card(pad: Dp = 16.dp): Modifier { val l = L; return fillMaxWidth().clip(Corner.card).background(l.surface).border(1.dp, l.line, Corner.card).padding(pad) }

@Composable fun Group(m: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) { Column(m.card(0.dp), content = content) }

@Composable fun FormSection(title: String? = null, note: String? = null, m: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) = Column(m, Arrangement.spacedBy(8.dp)) {
    if (!title.isNullOrEmpty()) SectionTitle(title)
    Group(content = content)
    if (!note.isNullOrEmpty()) T(note, body(13, color = L.ink2), Modifier.padding(horizontal = 4.dp), line = 1.5f)
}
@Composable fun SectionTitle(s: String, m: Modifier = Modifier) = T(s, display(17), m.padding(horizontal = 4.dp).semantics { heading() })

@Composable fun Cell(inset: Dp = 14.dp, last: Boolean = false, m: Modifier = Modifier, content: @Composable RowScope.() -> Unit) {
    val line = L.line
    Row(m.fillMaxWidth().heightIn(min = Size.row).drawBehind {
        if (!last) { val w = 1.dp.toPx(); val cut = inset.toPx(); val rtl = layoutDirection == androidx.compose.ui.unit.LayoutDirection.Rtl
            drawLine(line, Offset(if (rtl) 0f else cut, size.height - w / 2), Offset(if (rtl) size.width - cut else size.width, size.height - w / 2), w) }
    }.padding(horizontal = 14.dp, vertical = 10.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically, content)
}
@Composable fun IconTile(i: ImageVector, hue: Hue = Hue.Teal, size: Int = 30) { val c = hue.color(L.dark); Box(Modifier.size(size.dp).clip(Corner.tile).background(c.copy(alpha = if (L.dark) 0.22f else 0.15f)), Alignment.Center) { Icon(i, size * 0.58f, c) } }
@Composable fun RowTitle(title: String, sub: String? = null, m: Modifier = Modifier, danger: Boolean = false) = Column(m, Arrangement.spacedBy(2.dp)) {
    T(title, body(16, color = if (danger) L.danger else L.ink)); if (!sub.isNullOrEmpty()) T(sub, body(13, color = L.ink2), line = 1.45f)
}
@Composable fun ActionRow(title: String, sub: String? = null, icon: ImageVector? = null, hue: Hue = Hue.Teal, value: String? = null, checked: Boolean = false, chevron: Boolean = false, danger: Boolean = false, last: Boolean = false, run: () -> Unit) =
    Cell(if (icon == null) 14.dp else 56.dp, last, Modifier.pressRow(run = run)) {
        icon?.let { IconTile(it, if (danger) Hue.Rose else hue) }
        RowTitle(title, sub, Modifier.weight(1f), danger)
        if (!value.isNullOrEmpty()) T(value, body(14, color = L.ink2), lines = 1)
        if (checked) Icon(Ic.Check, 18, L.primary)
        if (chevron) Icon(onward, 17, L.ink2)
    }
@Composable fun ToggleRow(title: String, on: Boolean, sub: String? = null, icon: ImageVector? = null, hue: Hue = Hue.Teal, last: Boolean = false, set: (Boolean) -> Unit) =
    Cell(if (icon == null) 14.dp else 56.dp, last, Modifier.clickable(remember { MutableInteractionSource() }, null, role = Role.Switch) { host.tick(); set(!on) }.semantics { toggleableState = androidx.compose.ui.state.ToggleableState(on) }) {
        icon?.let { IconTile(it, hue) }
        RowTitle(title, sub, Modifier.weight(1f)); Switch(on)
    }
/** On: the tint, its knob at the end (the left in Arabic); off: grey, its knob at the start. */
@Composable fun Switch(on: Boolean, tint: Color = L.primary) {
    val fill by animateColorAsState(if (on) tint else if (L.dark) Color(0xFF4D4D4D) else Color(0xFFCCCCCC)); val x by animateDpAsState(if (on) 20.dp else 0.dp, spring(0.82f, 580f))
    Box(Modifier.size(51.dp, 31.dp).clip(Corner.pill).background(fill).padding(2.dp)) { Box(Modifier.offset(x).size(27.dp).clip(CircleShape).background(Color.White)) }
}

// fields

/** What he writes reads the way its own first letter does, and stands at the app's side (or the middle, for numbers). */
@Composable private fun androidx.compose.ui.text.TextStyle.written(): androidx.compose.ui.text.TextStyle { val rtl = LocalLayoutDirection.current == androidx.compose.ui.unit.LayoutDirection.Rtl
    return copy(textAlign = if (textAlign == TextAlign.Center) textAlign else if (rtl) TextAlign.Right else TextAlign.Left, textDirection = if (rtl) androidx.compose.ui.text.style.TextDirection.ContentOrRtl else androidx.compose.ui.text.style.TextDirection.ContentOrLtr) }

/** how many fields are being typed in: a keyboard's keys are theirs then */
object Typing { var on = 0 }
@Composable fun Field(value: String, set: (String) -> Unit, hint: String = "", m: Modifier = Modifier, icon: ImageVector? = null, clear: Boolean = false, lines: Int = 1, min: Dp = Size.field, ground: Color = L.bg,
                      keys: KeyboardOptions = KeyboardOptions.Default, actions: KeyboardActions = KeyboardActions.Default, style: androidx.compose.ui.text.TextStyle = body(16), label: String = hint, /** shown as dots */ hide: Boolean = false) {
    val l = L; val typing = remember { booleanArrayOf(false) }; fun now(on: Boolean) { if (typing[0] != on) { typing[0] = on; Typing.on += if (on) 1 else -1 } }; DisposableEffect(Unit) { onDispose { now(false) } }
    BasicTextField(value, set, m.onFocusChanged { now(it.isFocused) }.fillMaxWidth().semantics { contentDescription = label.tr }, textStyle = style.written(), singleLine = lines == 1, maxLines = lines, cursorBrush = SolidColor(l.primary), keyboardOptions = keys, keyboardActions = actions, visualTransformation = if (hide) androidx.compose.ui.text.input.PasswordVisualTransformation() else androidx.compose.ui.text.input.VisualTransformation.None) { inner ->
        Row(Modifier.clip(Corner.control).background(ground).border(1.dp, l.line, Corner.control).heightIn(min = min).padding(horizontal = 14.dp, vertical = if (lines == 1) 0.dp else 12.dp), Arrangement.spacedBy(8.dp), if (lines == 1) Alignment.CenterVertically else Alignment.Top) {
            icon?.let { Icon(it, 17, l.ink2) }
            Box(Modifier.weight(1f), propagateMinConstraints = true) { if (value.isEmpty() && hint.isNotEmpty()) T(hint, style.copy(color = l.ink2.copy(alpha = 0.6f)), lines = if (lines == 1) 1 else 3, align = style.textAlign.takeIf { it == TextAlign.Center }); inner() }
            if (clear && value.isNotEmpty()) Icon(Ic.CloseCircle, 18, l.ink2, Modifier.press(label = "مسح") { set("") })
        }
    }
}

/** How much is read, as a ring (an empty one when it is not known). */
@Composable fun Ring(value: Double?, size: Int = 24, stroke: Float = 3f) {
    val l = L; val v by animateFloatAsState((value ?: 0.0).toFloat())
    Box(Modifier.size(size.dp).drawBehind {
        val w = stroke.dp.toPx(); val box = androidx.compose.ui.geometry.Size(this.size.width - w, this.size.height - w); val at = Offset(w / 2, w / 2)
        drawArc(l.surface2, 0f, 360f, false, at, box, style = Stroke(w))
        if (v > 0) drawArc(l.primary, -90f, (if (Lang.english) 360f else -360f) * v, false, at, box, style = Stroke(w, cap = androidx.compose.ui.graphics.StrokeCap.Round))
    })
}

/** Work going on. */
@Composable fun Spinner(size: Int = 20, color: Color = L.primary) {
    val a by androidx.compose.animation.core.rememberInfiniteTransition().animateFloat(0f, 360f, androidx.compose.animation.core.infiniteRepeatable(androidx.compose.animation.core.tween(900, easing = androidx.compose.animation.core.LinearEasing)))
    Box(Modifier.size(size.dp).drawBehind { val w = 2.5.dp.toPx(); drawArc(color, a, 260f, false, Offset(w / 2, w / 2), androidx.compose.ui.geometry.Size(this.size.width - w, this.size.height - w), style = Stroke(w, cap = androidx.compose.ui.graphics.StrokeCap.Round)) })
}

/** A value slid between two ends, the lower at the start of the line (the right in Arabic). */
@Composable fun Slider(value: Double, range: ClosedFloatingPointRange<Double>, label: String, m: Modifier = Modifier, fill: Color = L.primary, ground: Color = L.surface2, set: (Double) -> Unit) {
    val rtl = LocalLayoutDirection.current == androidx.compose.ui.unit.LayoutDirection.Rtl; val now by rememberUpdatedState(set); val span = range.endInclusive - range.start; val k = ((value - range.start) / span).coerceIn(0.0, 1.0).toFloat()
    Box(m.fillMaxWidth().height(40.dp).semantics { contentDescription = label.tr; progressBarRangeInfo = androidx.compose.ui.semantics.ProgressBarRangeInfo(value.toFloat(), range.start.toFloat()..range.endInclusive.toFloat()); setProgress { now(it.toDouble().coerceIn(range)); true } }.pointerInput(range, rtl) {
        awaitEachGesture { val r = 13.dp.toPx(); fun at(x: Float) = (((x - r) / (size.width - 2 * r)).coerceIn(0f, 1f)).let { if (rtl) 1 - it else it } * span + range.start
            val d = awaitFirstDown(); d.consume(); now(at(d.position.x)); do { val e = awaitPointerEvent(); e.changes.forEach { it.consume() }; now(at(e.changes[0].position.x)) } while (e.changes.any { it.pressed }) }
    }.drawBehind {
        val r = 13.dp.toPx(); val y = size.height / 2; val w = 4.dp.toPx(); val a = if (rtl) size.width - r else r; val b = if (rtl) r else size.width - r; val x = a + (b - a) * k; val cap = androidx.compose.ui.graphics.StrokeCap.Round
        drawLine(ground, Offset(a, y), Offset(b, y), w, cap); drawLine(fill, Offset(a, y), Offset(x, y), w, cap); drawCircle(Color.Black.copy(alpha = 0.18f), r + 1, Offset(x, y + 1.5f.dp.toPx())); drawCircle(Color.White, r, Offset(x, y))
    })
}

/** A list pulled down past its top does [run]; with none, only the list. */
@Composable fun Pull(run: (() -> Unit)?, busy: Boolean, list: @Composable () -> Unit) { if (run == null) { list(); return }
    val d = androidx.compose.ui.platform.LocalDensity.current; val far = with(d) { 76.dp.toPx() }; var y by remember { mutableStateOf(0f) }; val now by rememberUpdatedState(run); val rest by rememberUpdatedState(busy); val shown by androidx.compose.animation.core.animateFloatAsState(if (busy && y == 0f) 0f else y)
    val c = remember(far) { object : androidx.compose.ui.input.nestedscroll.NestedScrollConnection {
        override fun onPreScroll(a: androidx.compose.ui.geometry.Offset, s: androidx.compose.ui.input.nestedscroll.NestedScrollSource): androidx.compose.ui.geometry.Offset { if (y <= 0f || a.y >= 0) return androidx.compose.ui.geometry.Offset.Zero; val t = maxOf(-y, a.y); y += t; return androidx.compose.ui.geometry.Offset(0f, t) }
        override fun onPostScroll(c: androidx.compose.ui.geometry.Offset, a: androidx.compose.ui.geometry.Offset, s: androidx.compose.ui.input.nestedscroll.NestedScrollSource): androidx.compose.ui.geometry.Offset { if (a.y <= 0 || rest || s != androidx.compose.ui.input.nestedscroll.NestedScrollSource.UserInput) return androidx.compose.ui.geometry.Offset.Zero; y = minOf(far * 1.5f, y + a.y * 0.5f); return androidx.compose.ui.geometry.Offset(0f, a.y) }
        override suspend fun onPreFling(v: androidx.compose.ui.unit.Velocity): androidx.compose.ui.unit.Velocity { if (y >= far) { host.tick(); now() }; y = 0f; return androidx.compose.ui.unit.Velocity.Zero } } }
    Box(Modifier.nestedScroll(c)) { Box(Modifier.graphicsLayer { translationY = shown }) { list() }; if (shown > 8f) Box(Modifier.align(Alignment.TopCenter).padding(top = LocalInsets.current.top + 4.dp).graphicsLayer { alpha = (shown / far).coerceIn(0f, 1f); rotationZ = shown / far * 270 }) { Icon(Ic.Refresh, 22, L.primary) } } }
