package jalees.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.dropShadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.shadow.Shadow
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.*
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupPositionProvider
import androidx.compose.ui.window.PopupProperties

// Jalees's own menu: a card under what was pressed, its choices ticked, a choice of choices opening inside the same card.

sealed interface Item
class Pick(val title: String, val on: Boolean = false, val icon: ImageVector? = null, val danger: Boolean = false, val stay: Boolean = false, val plain: Boolean = false, val run: () -> Unit) : Item
class Head(val title: String) : Item
class More(val title: String, val icon: ImageVector? = null, val items: () -> List<Item>) : Item
object Rule : Item
/** small pictures side by side to choose one of (an emoji) */
class Row8(val all: List<String>, val on: String, val pick: (String) -> Unit) : Item

@Composable fun MenuOf(items: () -> List<Item>, m: Modifier = Modifier, start: Boolean = false, label: @Composable (open: () -> Unit) -> Unit) {
    var open by remember { mutableStateOf(start) }
    Box(m) {
        label { host.tick(); open = true }
        if (open) Popup(Under(with(androidx.compose.ui.platform.LocalDensity.current) { 6.dp.roundToPx() }), { open = false }, PopupProperties(focusable = true)) { Card(items) { open = false } }
    }
}

/** Under the button, its near edge with the button's, kept on the screen; above it when there is no room below. */
private class Under(val gap: Int) : PopupPositionProvider {
    override fun calculatePosition(anchorBounds: IntRect, windowSize: IntSize, layoutDirection: LayoutDirection, popupContentSize: IntSize): IntOffset {
        val mid = anchorBounds.center.x; val w = popupContentSize.width
        val x = if (kotlin.math.abs(mid - windowSize.width / 2) < windowSize.width / 8) mid - w / 2 else if (mid > windowSize.width / 2) anchorBounds.right - w else anchorBounds.left
        val below = anchorBounds.bottom + gap
        val y = if (below + popupContentSize.height <= windowSize.height - gap) below else maxOf(gap, minOf(anchorBounds.top - gap - popupContentSize.height, windowSize.height - popupContentSize.height - gap)).let { if (it < gap * 2) maxOf(gap, windowSize.height - popupContentSize.height - gap) else it }
        return IntOffset(x.coerceIn(gap, maxOf(gap, windowSize.width - w - gap)), y)
    }
}

@Composable private fun Card(items: () -> List<Item>, close: () -> Unit) {
    val l = L; var inside by remember { mutableStateOf<More?>(null) }
    val grow = remember { Animatable(0.9f) }; LaunchedEffect(Unit) { grow.animateTo(1f, spring(0.8f, 700f)) }
    val list = inside?.items?.invoke() ?: items()
    Box(Modifier.padding(10.dp).graphicsLayer { scaleX = grow.value; scaleY = grow.value; alpha = ((grow.value - 0.9f) * 12).coerceIn(0f, 1f); transformOrigin = TransformOrigin(0.5f, 0f) }) {
        Column(Modifier.dropShadow(Corner.card, Shadow(28.dp, Color.Black.copy(alpha = if (l.dark) 0.6f else 0.22f), offset = DpOffset(0.dp, 10.dp))).clip(Corner.card).background(l.surface).border(1.dp, l.line, Corner.card)
            .width(IntrinsicSize.Max).widthIn(min = 210.dp, max = 300.dp).heightIn(max = 560.dp).verticalScroll(rememberScrollState()).padding(vertical = 6.dp)) {
            inside?.let { m -> Line(backward, m.title, false, l.ink2) { inside = null }; Rule() }
            for (x in list) when (x) {
                is Head -> T(x.title, body(12.5, Medium, l.ink2), Modifier.padding(start = 16.dp, end = 16.dp, top = 10.dp, bottom = 3.dp), 1)
                is Rule -> Rule()
                is Row8 -> Row(Modifier.padding(horizontal = 8.dp)) { for (e in x.all) Box(Modifier.press(label = e) { close(); x.pick(e) }.size(34.dp).clip(Corner.small).background(if (e == x.on) l.accentSoft else Color.Transparent), Alignment.Center) { Plain(e, body(18), lines = 1) } }
                is More -> Line(x.icon, x.title, false, l.ink, onward) { inside = x }
                is Pick -> Line(x.icon, x.title, x.on, if (x.danger) l.danger else l.ink, plain = x.plain) { if (!x.stay) close(); x.run() }
            }
        }
    }
}
@Composable private fun Rule() = Box(Modifier.padding(vertical = 5.dp).fillMaxWidth().height(1.dp).background(L.line))
@Composable private fun Line(icon: ImageVector?, title: String, on: Boolean, ink: Color, end: ImageVector? = null, plain: Boolean = false, run: () -> Unit) =
    Row(Modifier.fillMaxWidth().pressRow(run = { host.tick(); run() }).semantics { selected = on }.heightIn(min = 42.dp).padding(horizontal = 16.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
        icon?.let { Icon(it, 18, if (ink == L.ink) L.primary else ink) }
        if (plain) Plain(title, body(15.5, if (on) Medium else Regular, ink), Modifier.weight(1f), 1) else T(title, body(15.5, if (on) Medium else Regular, ink), Modifier.weight(1f), 1)
        if (on) Icon(Ic.Check, 18, L.primary); end?.let { Icon(it, 16, L.ink2) }
    }
