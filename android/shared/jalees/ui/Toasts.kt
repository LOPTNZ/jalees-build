package jalees.ui

import androidx.compose.animation.*
import androidx.compose.animation.core.*
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size as Box2
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.*

/** The app's messages, one at a time, an undo first of all (ToastCenter in Components.swift, rule for rule). `later` runs something after so many seconds and gives back how to call it off. */
class Toasts(private val later: (Double, () -> Unit) -> (() -> Unit)) {
    class Msg(val text: String, val undo: Boolean, val win: Boolean, val seconds: Double)
    var current by mutableStateOf<Msg?>(null); private set
    private val queue = ArrayDeque<Msg>()
    private var undoRun: Pair<Msg, () -> Unit>? = null
    private val finals = HashMap<Msg, () -> Unit>()
    private var off: () -> Unit = {}

    /** A message with an undo, and what is done for good once it has passed unused: never before, and never after an undo. */
    fun offerUndo(text: String, undo: () -> Unit, final: () -> Unit) { say(text, undo = undo); undoRun?.let { finals[it.first] = final } }

    fun say(text: String, win: Boolean = false, undo: (() -> Unit)? = null) {
        val m = Msg(text, undo != null, win, if (undo != null) undoSeconds else if (win) 3.4 else 2.4)
        if (undo == null) { queue.addLast(m); if (current == null) next(); return }
        // another undo takes the place of the one on screen: that one can no longer be pressed
        undoRun?.let { settle(it.first) }
        undoRun = m to undo
        current?.takeIf { it.win }?.let { queue.addFirst(it) }
        queue.addFirst(m); next()
    }
    /** The undo of this message while it is offered, and as it fades; done once. Whether it undid. */
    fun undo(m: Msg): Boolean {
        val u = undoRun?.takeIf { it.first === m } ?: return false
        undoRun = null; finals.remove(m); u.second()
        queue.addFirst(Msg("تم التراجع", false, false, 2.4)); next(); return true
    }
    fun expire(m: Msg) { if (current === m) next(); later(0.4) { if (undoRun?.first === m) { undoRun = null; settle(m) } } }
    private fun settle(m: Msg) { finals.remove(m)?.invoke() }
    private fun next() {
        off(); off = {}
        val m = queue.removeFirstOrNull(); current = m
        if (m == null) return
        off = later(m.seconds) { expire(m) }
    }
    companion object {
        const val undoSeconds = 8.0
        private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
        /** the app's own */
        val shared = Toasts { s, run -> val j = scope.launch { delay((s * 1000).toLong()); run() }; ({ j.cancel() }) }
    }
}

/** Work begun from the screen that outlives the piece it was begun in (a sheet closing, a page left). */
val ui: CoroutineScope by lazy { CoroutineScope(SupervisorJob() + Dispatchers.Main) }

/** The message at the top: a dark pill, its undo beside it, and a thin line running out while it is offered. */
@Composable fun ToastHost(t: Toasts = Toasts.shared, m: Modifier = Modifier) = AnimatedContent(t.current, m.fillMaxWidth().padding(top = LocalInsets.current.top + 8.dp, start = 16.dp, end = 16.dp), contentAlignment = Alignment.TopCenter,
    transitionSpec = { (slideInVertically(spring(0.85f, 440f)) { -it } + fadeIn()) togetherWith fadeOut(tween(200)) using SizeTransform(false) }) { x ->
    if (x == null) Box(Modifier.fillMaxWidth()) else Box(Modifier.fillMaxWidth(), Alignment.TopCenter) {
        val left = remember(x) { Animatable(1f) }; LaunchedEffect(x) { if (x.undo) left.animateTo(0f, tween((x.seconds * 1000).toInt(), easing = LinearEasing)) }
        val bar = hex("d98b1c")
        Row((if (x.undo) Modifier.fillMaxWidth() else Modifier).widthIn(max = 560.dp).clip(androidx.compose.foundation.shape.RoundedCornerShape(23.dp)).background(if (x.win) hex("3a2c12") else hex("13231f")).drawWithContent {
            drawContent()
            if (x.undo) { val w = (size.width - size.height) * left.value; val h = 2.5.dp.toPx(); drawRect(bar, Offset(if (layoutDirection == LayoutDirection.Rtl) size.width - size.height / 2 - w else size.height / 2, size.height - h), Box2(w, h)) }
        }.heightIn(min = 46.dp).padding(horizontal = 20.dp, vertical = 7.dp).semantics { liveRegion = LiveRegionMode.Polite }, Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
            if (x.win) Icon(Ic.Trophy, 20, hex("f3c06f"))
            T(x.text, body(15, Medium, if (x.win) hex("f3c06f") else Color.White), if (x.undo) Modifier.weight(1f) else Modifier, 2)
            if (x.undo) T("تراجع", body(15, Bold, hex("5cc2ae")), Modifier.press { t.undo(x) }.padding(vertical = 10.dp, horizontal = 4.dp), 1)
        }
    }
}
