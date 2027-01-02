package jalees.app

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.dropShadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.shadow.Shadow
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.DpOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import jalees.base.tr
import jalees.ui.*

/** The app's two groups of tabs: his library, and the novels' world. */
enum class Tab(val key: String, val title: String, val icon: ImageVector, val novels: Boolean) {
    Library("library", "المكتبة", Ic.Shelf, false), Notebook("notebook", "دفتري", Ic.Notebook, false), Progress("progress", "المجتمع", Ic.People, false), Settings("settings", "الإعدادات", Ic.Gear, false),
    Browse("browse", "تصفّح", Ic.Compass, true), Updates("updates", "التحديثات", Ic.Bell, true), Downloads("downloads", "التحميلات", Ic.DownCircle, true), History("history", "السجل", Ic.Clock, true);
}

/** A page over its tab (a site's list, a novel only looked at): gone back from, the tab is as it was left. */
class Page(val key: String, val content: @Composable () -> Unit) { var leaving by mutableStateOf(false) }

/** Where he is. */
@Stable object Nav {
    var tab by mutableStateOf(Tab.Library); private set
    private val last = mutableStateMapOf(false to Tab.Library, true to Tab.Browse)
    /** a tab pressed while it is open goes to its top */
    var again by mutableIntStateOf(0); private set
    fun of(novels: Boolean) = last.getValue(novels)
    private val pages = mutableStateMapOf<Tab, List<Page>>()
    fun pages(t: Tab = tab) = pages[t] ?: emptyList()
    fun push(p: Page, t: Tab = tab) { /* (a page comes over the book's, not under it) */ if (jalees.library.BookLayer.id != null && jalees.library.BookLayer.tab == t) jalees.library.BookLayer.gone(); if (pages(t).lastOrNull()?.key != p.key) pages[t] = pages(t) + p }
    fun pop(t: Tab = tab) { pages(t).lastOrNull()?.leaving = true }
    fun gone(p: Page, t: Tab) { pages[t] = pages(t) - p }
    /** a tab pressed while it is open closes its pages, then goes to its top */
    fun go(t: Tab) { if (t == tab) { if (jalees.library.BookLayer.shown) jalees.library.BookLayer.close() else if (pages(t).isNotEmpty()) pages(t).let { l -> l.last().leaving = true; pages[t] = l.takeLast(1) } else again++ } else { if (jalees.library.BookLayer.closing) jalees.library.BookLayer.gone(); tab = t; last[t.novels] = t } }
    fun clear() { pages.clear() }
}

/** The bar at the bottom: the open group wide, the other one a round button beside it; pressing it changes places with it. */
@Composable fun TabBar(waiting: Boolean = false, m: Modifier = Modifier) = Row(m.fillMaxWidth().wrapContentWidth().widthIn(max = 640.dp).padding(horizontal = 14.dp).padding(top = 8.dp, bottom = 4.dp), Arrangement.spacedBy(10.dp)) { Group(false, waiting); Group(true, waiting) }

@Composable private fun RowScope.Group(novels: Boolean, waiting: Boolean) {
    val l = L; val on = Nav.tab.novels == novels; val cur = Nav.of(novels); val round = RoundedCornerShape(29.dp)
    val grow = if (on) Modifier.weight(1f) else Modifier.width(58.dp)
    BoxWithConstraints(grow.height(58.dp).dropShadow(round, Shadow(16.dp, Color.Black.copy(alpha = 0.26f), offset = DpOffset(0.dp, 7.dp))).clip(round).background(l.surface).border(1.dp, l.line, round)) {
        if (!on) Box(Modifier.fillMaxSize().press(label = cur.title, role = Role.Tab) { host.tick(); Nav.go(cur) }, Alignment.Center) { Icon(cur.icon, 24) }
        else {
            val tabs = Tab.entries.filter { it.novels == novels }; val w = maxWidth / tabs.size; val x by animateDpAsState(w * tabs.indexOf(cur), spring(0.82f, 224f))
            Box(Modifier.offset(x).width(w).fillMaxHeight().padding(4.dp).clip(RoundedCornerShape(25.dp)).background(l.primary.copy(alpha = 0.18f)))
            Row(Modifier.fillMaxSize()) { for (t in tabs) { val c by animateColorAsState(if (t == cur) l.primary else l.ink2)
                Column(Modifier.weight(1f).fillMaxHeight().press(role = Role.Tab) { host.tick(); Nav.go(t) }.semantics { selected = t == cur }, Arrangement.spacedBy(1.dp, Alignment.CenterVertically), Alignment.CenterHorizontally) {
                    Box { Icon(t.icon, 23, c); if (t == Tab.Progress && waiting) Box(Modifier.align(Alignment.TopEnd).offset(4.dp, (-3).dp).size(9.dp).clip(CircleShape).background(l.accent)) }
                    T(t.title, body(11.5, if (t == cur) Semi else Regular, c), lines = 1, min = 8.sp)
                } } }
        }
    }
}
