package jalees.novels

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import jalees.app.Nav
import jalees.app.Tab
import jalees.base.*
import jalees.browse.Browsing
import jalees.browse.SiteIcon
import jalees.data.Library
import jalees.library.*
import jalees.ui.*
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

/** «رواية من موقع»: its link (or any chapter's) pasted, the site named as soon as it is known; a name instead of a link is looked for in every site (NovelAddSheet). */
object AddNovel {
    /** the sites Jalees reads itself, and whether it reads their comments */
    val sites = listOf(listOf("kolnovel", "https://kolnovel.com/", "ar", "1"), listOf("rewayat", "https://rewayat.club/", "ar", "1"), listOf("cenele", "https://cenele.com/", "ar", "1"), listOf("layl", "https://layl.io/", "ar", "1"), listOf("realmnovel", "https://realmnovel.com/", "ar", ""), listOf("wtrlab", "https://wtr-lab.com/", "en", ""), listOf("wetriedtls", "https://wetriedtls.com/", "en", "1"), listOf("ranobes", "https://ranobes.top/", "en", "1"))
        .map { (id, home, lang, talk) -> Sources.Site(jobj("id" to id, "name" to (Novel.sites[id] ?: id), "home" to home, "lang" to lang, "talk" to talk.isNotEmpty(), "hosts" to listOf(hostOf(home)) + if (id == "ranobes") listOf("ranobes.net") else emptyList())) }
    /** the link in what was pasted: alone, inside a message somebody sent, or without its https */
    fun link(s: String): String? { val t = s.trim(); Regex("https?://[^\\s<>\"“”«»]+", RegexOption.IGNORE_CASE).find(t)?.let { m -> return m.value.trim('.', ',', '،', '؛', ')', ']').takeIf { hostOf(it).isNotEmpty() } }; return if (Regex("^(www\\.)?[a-z0-9-]+(\\.[a-z0-9-]+)*\\.[a-z]{2,}(/\\S*)?$", RegexOption.IGNORE_CASE).matches(t)) "https://$t" else null }
    fun site(s: String) = link(s)?.let { u -> val h = hostOf(u).removePrefix("www."); sites.firstOrNull { h in it.hosts } }
    /** a name typed where its link goes */
    fun name(s: String) = s.trim().takeIf { link(s) == null && it.length >= 2 && !it.startsWith("http", true) }
    private fun find(n: String) { Nav.go(Tab.Browse); Browsing.query = n; Browsing.search(n); if (Browsing.sites.isEmpty()) ui.launch { Browsing.load(); Browsing.search(n) } }
    fun open(typed: String = "") = Over.sheet(tall = true) { Sheet(typed, it) }
    /** into his library: its book, and the chapter the link was of */
    suspend fun bring(u: String, say: (String) -> Unit): Pair<String, Int?> { val a = Novels.add(u, say); val b = NovelShelf.adopt(a.novel); NovelShelf.sync(a.novel.id); return b to a.at }
    private fun show(b: String, at: Int?) { BookLayer.open(b); Toasts.shared.say("انضافت «${Library.state.book(b)?.title}»"); if (at != null) Library.state.book(b)?.novel?.let { ReaderDoor.go(it.novelID, b, at) } }
    /** a link handed to Jalees by another app */
    fun shared(s: String) { val u = link(s) ?: return; Toasts.shared.say("أضيف الرواية من الرابط…"); ui.launch { try { val (b, at) = bring(u) {}; show(b, at) } catch (e: CancellationException) { throw e } catch (e: Exception) { Toasts.shared.say((e as? NovelError)?.say ?: "تعذّر الاتصال بالموقع") } } }

    @Suppress("DEPRECATION") @Composable private fun Sheet(typed: String, close: () -> Unit) { val l = L; var u by remember { mutableStateOf(typed) }; var busy by remember { mutableStateOf(false) }; var msg by remember { mutableStateOf("") }; var err by remember { mutableStateOf("") }; val board = androidx.compose.ui.platform.LocalClipboardManager.current; val n = name(u)
        fun add() { if (busy) return; if (n != null) { close(); find(n); return }; val k = link(u); if (k == null) { err = "الصق رابط الرواية أو رابط فصل منها."; return }; busy = true; err = ""; msg = "أتصل بالموقع"; ui.launch { try { val (b, at) = bring(k) { msg = it }; close(); show(b, at) } catch (e: CancellationException) { throw e } catch (e: Exception) { err = (e as? NovelError)?.say ?: "تعذّر الاتصال بالموقع" } finally { busy = false } } }
        SheetPage("رواية من موقع", { if (!busy) close() }) {
            Hint("الصق رابط صفحة الرواية أو رابط أي فصل منها، وتصير الرواية كتاب في مكتبتك بفصولها. أو اكتب اسمها وأدوّر عليها لك.")
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) { Field(u, { u = it; err = "" }, "https://…", Modifier.weight(1f), icon = Ic.Link, clear = true, keys = KeyboardOptions(keyboardType = KeyboardType.Uri, imeAction = ImeAction.Go), actions = KeyboardActions { add() }, label = "الرابط"); if (u.isEmpty()) JButton("لصق", small = true) { board.getText()?.text?.let { u = it.trim() } } }
            // what the link is, as soon as it is one
            site(u)?.let { s -> Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(10.dp), Alignment.CenterVertically) { SiteIcon(s, 32); Column(Modifier.weight(1f)) { T(s.name, body(14.5, Semi), lines = 1); T(if (s.raw.bool("talk")) "يقرأ فصولها وتعليقاتها" else "يقرأ فصولها", body(12.5, color = l.ink2), lines = 1) }; Icon(Ic.CheckCircle, 20, l.primary) } } ?: if (link(u) != null) Hint("موقع جديد على جليس: يحاول يقرأ صفحتها بشكل عام") else Unit
            if (err.isNotEmpty()) T(err, body(14), Modifier.fillMaxWidth().clip(Corner.button).background(l.accentSoft).padding(12.dp), line = 1.5f)
            if (busy) Busy(msg) else if (n != null) JButton("دوّر على «{}» في المواقع".put(n), Modifier.fillMaxWidth(), primary = true, icon = Ic.Search) { add() } else JButton("أضف الرواية", Modifier.fillMaxWidth(), primary = true, icon = Ic.Plus, on = link(u) != null) { add() }
            Label("المواقع اللي يقرأها جليس"); for (r in sites.chunked(2)) Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) { for (s in r) Row(Modifier.weight(1f).press { close(); Nav.go(Tab.Browse); Browsing.site(s) }.clip(Corner.button).background(l.surface).border(1.dp, l.line, Corner.button).padding(10.dp), Arrangement.spacedBy(10.dp), Alignment.CenterVertically) { SiteIcon(s, 34); Column(Modifier.weight(1f)) { T(s.name, body(14, Semi), lines = 1); Plain(if (s.lang == "ar") "عربي".tr else "English", body(11.5, color = l.ink2), lines = 1) } }; if (r.size == 1) Spacer(Modifier.weight(1f)) }
            Hint("موقع مو هنا؟ الصق رابط رواية منه وجليس يحاول يقرأها بشكل عام. القراءة الكاملة (تصفّح وبحث وتعليقات) تحتاج تعريف خاص للموقع، يوصل جليس من مستودع المواقع بدون تحديث.")
        } }

    /** «من أرشيف السيرفر»: the novels his server keeps, taken into the library from it (ServerCatalog.swift). */
    @Composable fun Catalogue(close: () -> Unit) { val l = L; var q by remember { mutableStateOf("") }; var site by remember { mutableStateOf("") }; var cards by remember { mutableStateOf(emptyList<JObj>()) }; var sites by remember { mutableStateOf<JObj>(emptyMap()) }; var total by remember { mutableIntStateOf(0) }; var loading by remember { mutableStateOf(false) }; var err by remember { mutableStateOf("") }; var note by remember { mutableStateOf("") }; var busy by remember { mutableStateOf(emptySet<String>()) }; var turn by remember { mutableIntStateOf(0) }; val have = remember(Novels.list) { Novels.list.filter { it.book.isNotEmpty() }.map { it.url }.toSet() }; val scope = rememberCoroutineScope()
        suspend fun load(fresh: Boolean) { loading = true; err = ""; if (fresh) { cards = emptyList(); total = 0 }; try { val o = Server.library(q, site, cards.size); val known = cards.map { it.str("url") }.toSet(); cards = cards + o.objs("novels").filter { it.str("url") !in known }; total = o.int("total"); if (site.isEmpty() && q.isEmpty()) sites = o.obj("sites") } catch (e: Server.Failed) { err = e.message ?: "" }; loading = false }
        LaunchedEffect(site, turn) { load(true) }
        fun add(c: JObj, down: Boolean) { val u = c.str("url"); val t = c.str("title"); busy = busy + u; note = ""; ui.launch { try { val (b, _) = bring(u) { note = it }; val id = Library.state.book(b)?.novel?.novelID ?: 0; if (down) { val ids = Offline.missing(Novels.chapters(id)); Downloads.add(ids); note = "«{}» انضافت،".put(t) + " " + "وفصولها ({}) في قائمة التحميل من سيرفرك".put("${ids.size}") } else note = "«{}» انضافت لمكتبتك".put(t) } catch (e: CancellationException) { throw e } catch (e: Exception) { note = (e as? NovelError)?.say ?: "تعذّر الاتصال بالموقع" } finally { busy = busy - u } } }
        SheetPage("من أرشيف السيرفر", close, if (total > 0) "$total" else null) {
            Field(q, { q = it }, "ابحث بالعنوان أو المؤلف", icon = Ic.Search, clear = true, keys = KeyboardOptions(imeAction = ImeAction.Search), actions = KeyboardActions { turn++ })
            if (sites.size > 1) Row(Modifier.horizontalScroll(rememberScrollState()), Arrangement.spacedBy(8.dp)) { Chip("الكل", site.isEmpty()) { site = "" }; for (k in sites.keys.sorted()) Chip(Novel.sites[k] ?: k, site == k, count = sites.int(k)) { site = k } }
            Hint("«أضف للمكتبة»: تصير في مكتبتك، وكل فصل تفتحه يجيك من سيرفرك. «حمّلها على جوالك»: فصولها تنحفظ على جوالك من السيرفر وتقرأها بدون نت."); if (note.isNotEmpty()) T(note, body(13.5, Medium))
            for (c in cards) Column(Modifier.card(12.dp), Arrangement.spacedBy(8.dp)) { Plain(c.str("title"), body(15.5, Semi), lines = 2); Plain(listOf(c.str("author"), (Novel.sites[c.str("site")] ?: c.str("site")).tr, "فصول: ${c.int("saved")} محفوظ من ${c.int("chapters")}".tr + if (c.bool("complete")) " · " + "مكتملة".tr else "").filter { it.isNotEmpty() }.joinToString(" · "), body(12.5, color = l.ink2), lines = 2)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp), itemVerticalAlignment = Alignment.CenterVertically) { val mine = c.str("url") in have; val on = c.str("url") !in busy; if (mine) Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) { Icon(Ic.CheckCircle, 16, l.ink2); T("في مكتبتك", body(13.5, Medium, l.ink2)) } else JButton("أضف للمكتبة", small = true, on = on) { add(c, false) }; JButton(if (mine) "حمّلها على جوالك" else "أضف وحمّلها على جوالك", small = true, on = on) { add(c, true) } } }
            if (loading) Busy("أقرأ الأرشيف…") else if (err.isNotEmpty()) T(err, body(13, color = l.danger)) else if (cards.isEmpty()) Hint("ما لقيت روايات في أرشيف السيرفر.") else if (cards.size < total) JButton("حمّل المزيد", small = true) { scope.launch { load(false) } }
        } }
}
