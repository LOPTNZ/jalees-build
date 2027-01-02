package jalees.library

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.dropShadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.shadow.Shadow
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.DpOffset
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.Velocity
import androidx.compose.ui.unit.dp
import androidx.compose.ui.util.lerp
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalLayoutDirection
import jalees.data.Library
import jalees.ui.host
import androidx.compose.runtime.withFrameNanos
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

/** Where covers stand on the screen: the one in the library a page opens from, and the page's own. */
object Spots { val covers = HashMap<String, Rect>(); val heroes = mutableStateMapOf<String, Rect>() }
fun Modifier.coverSpot(id: String) = onGloballyPositioned { Spots.covers[id] = it.boundsInRoot() }.graphicsLayer { alpha = if (BookLayer.away == id) 0f else 1f }
fun Modifier.heroSpot(id: String) = onGloballyPositioned { val r = it.boundsInRoot(); if (Spots.heroes[id] != r) Spots.heroes[id] = r }

/** The book that is open over its tab. */
@Stable object BookLayer { var id by mutableStateOf<String?>(null); private set; var closing by mutableStateOf(false)
    /** the tab it was opened over: another tab is seen without it, and it is there again, as he left it, when he comes back */
    var tab by mutableStateOf(jalees.app.Tab.Library); private set
    /** it has come all the way (it does not come again when its tab does), and which opening this is */
    var landed = false; var times = 0; private set
    private fun begin(b: String) { id = b; closing = false; tab = jalees.app.Nav.tab; landed = false; times++ }
    /** the book whose cover is travelling: its place in the library is empty meanwhile */
    var away by mutableStateOf<String?>(null)
    /** the finger that is bringing the page up: how far it has come (0…1), or null when nothing holds it */
    var held by mutableStateOf<Float?>(null); private set
    fun open(b: String) { if (id != b || tab != jalees.app.Nav.tab) begin(b); closing = false; held = null }
    /** a finger going up on the carousel's middle book: its page comes with it */
    fun lead(b: String, v: Float) { if (id != b || tab != jalees.app.Nav.tab) begin(b); held = v.coerceIn(0f, 1f) }
    /** let go: the page comes the rest of the way, or goes back */
    fun letGo(yes: Boolean) { if (held == null) return; held = null; if (!yes) closing = true }
    fun close() { if (shown) closing = true else gone() }
    fun gone() { id = null; closing = false; held = null; landed = false }
    /** it is what he sees */
    val shown get() = id != null && tab == jalees.app.Nav.tab }

private val out = CubicBezierEasing(0.42f, 0f, 0.16f, 1f); private val back = CubicBezierEasing(0.3f, 0.55f, 0.2f, 1f)

/** The page comes over the library while the cover travels from its place there to its place on the page, and goes back the same way; pulled down from its top, it follows the finger. */
@Composable fun BookLayerHost(page: @Composable (id: String, scroll: ScrollState, seen: Float) -> Unit) {
    val id = BookLayer.id ?: return; if (!BookLayer.shown) return; val b = Library.state.book(id)
    val p = remember(id) { Animatable(if (BookLayer.landed) 1f else 0f) }; val scope = rememberCoroutineScope(); val scroll = androidx.compose.runtime.saveable.rememberSaveable(id, saver = ScrollState.Saver) { ScrollState(0) }; val from = remember(id) { Spots.covers[id] }
    // a hair behind the finger, on the screen's own clock: set straight from it, a quick swipe took the cover all the way in two frames
    LaunchedEffect(id, BookLayer.held != null) { var was = 0L; while (true) { val to = BookLayer.held ?: break; val t = withFrameNanos { it }; val dt = if (was == 0L) 0.016f else ((t - was) / 1e9f).coerceAtMost(0.034f); was = t; if (p.value != to) p.snapTo(if (kotlin.math.abs(to - p.value) < 0.001f) to else p.value + (to - p.value) * (1 - kotlin.math.exp(-dt / 0.035f))) } }
    LaunchedEffect(id, BookLayer.closing, BookLayer.held == null) { if (BookLayer.held != null) return@LaunchedEffect; if (BookLayer.closing) { p.animateTo(0f, tween(430, easing = back)); BookLayer.gone() } else { p.animateTo(1f, tween(560, easing = out)); BookLayer.landed = true } }
    LaunchedEffect(b == null) { if (b == null) BookLayer.close() }
    host.Back(!BookLayer.closing) { BookLayer.close() }
    val d = LocalDensity.current; val reach = with(d) { 320.dp.toPx() }
    val pull = remember(id) { object : NestedScrollConnection {
        override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource): Offset { if (available.y > 0 && source == NestedScrollSource.UserInput && !BookLayer.closing) { scope.launch { p.snapTo((p.value - available.y / reach).coerceIn(0f, 1f)) }; return available }; return Offset.Zero }
        override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset { if (available.y < 0 && p.value < 1f && !BookLayer.closing) { scope.launch { p.snapTo((p.value - available.y / reach).coerceIn(0f, 1f)) }; return available }; return Offset.Zero }
        override suspend fun onPreFling(available: Velocity): Velocity { if (p.value < 1f) { if (p.value < 0.72f || available.y > 1500) BookLayer.close() else p.animateTo(1f, tween(260, easing = back)); return available }; return Velocity.Zero }
    } }
    val hero = Spots.heroes[id]; val flying = p.value < 1f && from != null && hero != null && b != null
    SideEffect { BookLayer.away = if (flying) id else null }; DisposableEffect(id) { onDispose { BookLayer.away = null } }
    Box(Modifier.fillMaxSize()) {
        Box(Modifier.fillMaxSize().nestedScroll(pull).graphicsLayer { val v = p.value; alpha = ((v - 0.12f) / 0.6f).coerceIn(0f, 1f); translationY = (1 - v) * 46.dp.toPx() }) { page(id, scroll, if (flying) 0f else 1f) }
        if (flying) CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
            // (the page is a little lower while it comes: the cover's place on it is taken without that)
            val v = p.value; val to = hero!!.translate(0f, if (v < 1f) -(1 - v) * with(d) { 46.dp.toPx() } else 0f); val h0 = from!!.height; val k = lerp(1f, to.height / h0, v)
            Box(Modifier.offset { IntOffset(lerp(from.left, to.left, v).roundToInt(), lerp(from.top, to.top, v).roundToInt()) }.graphicsLayer { transformOrigin = TransformOrigin(0f, 0f); scaleX = k; scaleY = k }.dropShadow(RoundedCornerShape(11.dp), Shadow(18.dp, Color.Black.copy(alpha = 0.5f), offset = DpOffset(0.dp, 12.dp)))) { Cover(b!!, with(d) { h0.toDp() }, radius = 11.dp, marks = false) }
        }
    }
}
