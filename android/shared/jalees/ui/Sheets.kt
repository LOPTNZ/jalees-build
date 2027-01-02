package jalees.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Velocity
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import jalees.base.tr
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

/** What is over the page: sheets one above another, and a question over them all. */
@Stable object Over {
    class One(val tall: Boolean, val whole: Boolean = false, val content: @Composable (close: () -> Unit) -> Unit) { var leaving by mutableStateOf(false); /** something in it not saved yet: asked before it is pulled away */ var guard: (() -> Boolean)? = null; var leave: () -> Unit = {} }
    class Ask(val title: String, val say: String?, val yes: String, val danger: Boolean, val no: String?, val run: () -> Unit)
    val sheets = mutableStateListOf<One>()
    var ask by mutableStateOf<Ask?>(null)
    fun sheet(tall: Boolean = false, content: @Composable (close: () -> Unit) -> Unit) { sheets.add(One(tall, content = content)) }
    /** a page over the whole screen (a crop, a small browser), closed by its own button or Back */
    fun page(content: @Composable (close: () -> Unit) -> Unit) { sheets.add(One(true, true, content)) }
    fun ask(title: String, say: String? = null, yes: String, danger: Boolean = true, no: String? = "إلغاء", run: () -> Unit) { ask = Ask(title, say, yes, danger, no, run) }
    fun clear() { sheets.clear(); ask = null }
}

@Composable fun OverHost() {
    for (s in Over.sheets.toList()) key(s) { if (s.whole) PageBox(s) else SheetBox(s) }
    Over.ask?.let { Question(it) }
}

private val LocalOne = staticCompositionLocalOf<Over.One?> { null }
/** While [held] says so, a pull, a tap beside or Back goes to [leave] and the sheet stays. */
@Composable fun LeaveGuard(held: () -> Boolean, leave: () -> Unit) { val one = LocalOne.current ?: return; val l by rememberUpdatedState(leave); DisposableEffect(one) { one.guard = held; one.leave = { l() }; onDispose { one.guard = null } } }

@Composable private fun PageBox(s: Over.One) {
    val up = remember { Animatable(0f) }; val close: () -> Unit = { s.leaving = true }; host.Back(!s.leaving, close)
    LaunchedEffect(Unit) { up.animateTo(1f, spring(0.95f, 380f)) }; LaunchedEffect(s.leaving) { if (s.leaving) { up.animateTo(0f, tween(200)); Over.sheets.remove(s) } }
    Box(Modifier.fillMaxSize().graphicsLayer { translationY = (1 - up.value) * size.height }.press(dim = 1f) {}) { s.content(close) }
}

/** A sheet: as tall as what it holds (or nearly the whole screen), pulled down or tapped beside to close. */
@Composable private fun SheetBox(s: Over.One) {
    val l = L; val up = remember { Animatable(0f) }; val drag = remember { Animatable(0f) }; val scope = rememberCoroutineScope(); var h by remember { mutableIntStateOf(1) }
    val done: () -> Unit = { s.leaving = true }; val close: () -> Unit = { if (s.guard?.invoke() == true) { scope.launch { drag.animateTo(0f, spring(0.9f, 400f)) }; s.leave() } else done() }
    LaunchedEffect(Unit) { up.animateTo(1f, spring(0.95f, 380f)) }
    LaunchedEffect(s.leaving) { if (s.leaving) { up.animateTo(0f, tween(220)); Over.sheets.remove(s) } }
    host.Back(!s.leaving, close)
    val pull = remember { Pull(drag, scope) { h }.also { it.close = close } }
    BoxWithConstraints(Modifier.fillMaxSize().drawBehind { drawRect(Color.Black.copy(alpha = (0.45f * up.value * (1 - drag.value / h)).coerceIn(0f, 1f))) }, Alignment.BottomCenter) {
        Box(Modifier.fillMaxSize().press(label = "إغلاق", dim = 1f, run = close))
        val top = LocalInsets.current.top + 12.dp
        Column(Modifier.graphicsLayer { translationY = (1 - up.value) * size.height + drag.value }.widthIn(max = 640.dp).fillMaxWidth().imePadding().then(if (s.tall) Modifier.height(maxHeight - top) else Modifier.heightIn(max = maxHeight - top)).onSizeChanged { h = it.height }
            .clip(RoundedCornerShape(topStart = 26.dp, topEnd = 26.dp)).background(if (l.dark) l.surface else l.surface).press(dim = 1f) {}.nestedScroll(pull)
            .draggable(rememberDraggableState { pull.by(it) }, Orientation.Vertical, onDragStopped = { pull.end(it) })) {
            Box(Modifier.align(Alignment.CenterHorizontally).padding(top = 8.dp).size(38.dp, 5.dp).clip(Corner.pill).background(l.ink2.copy(alpha = 0.4f)))
            CompositionLocalProvider(LocalOne provides s) { s.content(done) }
        }
    }
}
private class Pull(val d: Animatable<Float, *>, val scope: CoroutineScope, val h: () -> Int) : NestedScrollConnection {
    var close: () -> Unit = {}
    fun by(y: Float) { scope.launch { d.snapTo((d.value + y).coerceAtLeast(0f)) } }
    fun end(v: Float) { if (d.value > h() * 0.28f || v > 1400 && d.value > 0) close() else scope.launch { d.animateTo(0f, spring(0.9f, 500f)) } }
    override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset { if (available.y < 0 && d.value > 0) { val y = maxOf(available.y, -d.value); by(y); return Offset(0f, y) }; return Offset.Zero }
    override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource): Offset { if (available.y > 0 && source == NestedScrollSource.UserInput) { by(available.y); return available }; return Offset.Zero }
    override suspend fun onPreFling(available: Velocity): Velocity { if (d.value > 0) { end(available.y); return available }; return Velocity.Zero }
}

/** A sheet's head and body: close at the start, its title in the middle, an action at the end. */
@Composable fun SheetPage(title: String, close: () -> Unit, sub: String? = null, action: Pair<String, () -> Unit>? = null, scroll: Boolean = true, gap: Int = 14, plainSub: Boolean = true, m: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) = Column(m.semantics { paneTitle = title.tr }) {
    Box(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp)) {
        Box(Modifier.align(Alignment.CenterStart).press(label = "إغلاق", run = close).size(36.dp).clip(Corner.pill).background(L.surface2), Alignment.Center) { Icon(Ic.Close, 18) }
        Column(Modifier.align(Alignment.Center).padding(horizontal = 84.dp), horizontalAlignment = Alignment.CenterHorizontally) { T(title, display(19), lines = 1, align = TextAlign.Center, min = 14.sp); if (!sub.isNullOrEmpty()) { if (plainSub) Plain(sub, body(13, color = L.ink2), lines = 1, align = TextAlign.Center) else T(sub, body(13, color = L.ink2), lines = 1, align = TextAlign.Center) } }
        action?.let { (n, run) -> Box(Modifier.align(Alignment.CenterEnd).press(run = run).clip(Corner.pill).background(L.primary).height(36.dp).padding(horizontal = 14.dp), Alignment.Center) { T(n, body(15, Semi, L.onPrimary), lines = 1) } }
    }
    Column((if (scroll) Modifier.verticalScroll(rememberScrollState()) else Modifier).padding(horizontal = 18.dp).padding(top = 4.dp, bottom = 22.dp + LocalInsets.current.bottom), Arrangement.spacedBy(gap.dp), content = content)
}

/** A question before something is lost. */
@Composable private fun Question(a: Over.Ask) {
    val l = L; val up = remember(a) { Animatable(0f) }; LaunchedEffect(a) { up.animateTo(1f, spring(0.85f, 600f)) }
    val no: () -> Unit = { Over.ask = null }; host.Back(true, no)
    Box(Modifier.fillMaxSize().drawBehind { drawRect(Color.Black.copy(alpha = 0.5f * up.value.coerceIn(0f, 1f))) }.press(dim = 1f, label = a.no ?: a.yes, run = no), Alignment.Center) {
        Column(Modifier.graphicsLayer { val k = 0.92f + 0.08f * up.value; scaleX = k; scaleY = k; alpha = up.value.coerceIn(0f, 1f) }.padding(28.dp).widthIn(max = 380.dp).clip(RoundedCornerShape(22.dp)).background(l.surface).press(dim = 1f) {}.padding(20.dp), Arrangement.spacedBy(8.dp)) {
            T(a.title, display(18)); a.say?.let { T(it, body(14.5, color = l.ink2), line = 1.55f) }
            Row(Modifier.padding(top = 10.dp), Arrangement.spacedBy(10.dp)) { JButton(a.yes, Modifier.weight(1f), primary = !a.danger, danger = a.danger) { Over.ask = null; a.run() }; a.no?.let { JButton(it, Modifier.weight(1f), run = no) } }
        }
    }
}
