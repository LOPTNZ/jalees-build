package jalees.browse

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.*
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.dropShadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.shadow.Shadow
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.DpOffset
import androidx.compose.ui.unit.dp
import jalees.app.Nav
import jalees.app.Page
import jalees.app.Tab
import jalees.base.*
import jalees.data.Library
import jalees.library.*
import jalees.novels.*
import jalees.ui.*
import jalees.web.Net
import jalees.web.WordLookup
import kotlinx.coroutines.*
import java.io.File

// «تصفّح»: every site at once, a site's own list, and its novels looked at without being added (NovelTabs.swift, BrowseParts.swift).

/** What the tab shows, kept while the app is open. */
object Browsing {
    var sites by mutableStateOf(emptyList<Sources.Site>()); var query by mutableStateOf(""); var english by mutableStateOf<String?>(null); var nothing by mutableStateOf<String?>(null); var results by mutableStateOf(emptyList<Pair<String, List<JObj>>>())
    /** each site's answer: "" asking, a number found, "-" nothing, "!" failed */
    var states by mutableStateOf(emptyMap<String, String>()); var busy by mutableStateOf<String?>(null); var order by mutableIntStateOf(0); private var job: Job? = null
    val searching get() = states.values.any { it.isEmpty() }

    /** the sites as last seen at once (their code takes a moment to start), then the fresh list */
    suspend fun load() { if (sites.isEmpty()) sites = (Json.parseOrNull(Db.get("browse.sources") ?: "") as? List<*>)?.mapNotNull { @Suppress("UNCHECKED_CAST") (it as? JObj)?.let(Sources::Site) } ?: emptyList()
        for (i in 0..2) { val l = try { Sources.list() } catch (e: CancellationException) { throw e } catch (_: Exception) { emptyList() }; if (l.isNotEmpty()) { sites = l; Db.set("browse.sources", Json.write(l.map { it.raw })); return }; delay(1000) } }
    fun name(id: String) = sites.firstOrNull { it.id == id }?.let(SiteOrder::name) ?: id
    fun clear() { job?.cancel(); results = emptyList(); states = emptyMap(); english = null; nothing = null }

    /** Every site at once; each answer takes its site's place. An Arabic name goes to the English sites in English. */
    fun search(q0: String = query) { val q = q0.trim(); if (q.isEmpty() || sites.isEmpty()) return; clear(); val l = SiteOrder.visible(sites); states = l.associate { it.id to "" }
        job = ui.launch {
            val en = if (SearchWords.arabic(q) && l.any { it.lang == "en" }) async(Dispatchers.IO) { WordLookup.translate(q, "en").trim().takeIf { it.isNotEmpty() && it != q } } else null
            for (s in l) launch { val w = if (s.lang == "en") en?.await()?.also { english = it } ?: q else q; var items: List<JObj>? = null
                try { items = Sources.browse(s.id, "search", 1, w).items; if (items.isEmpty()) for (r in SearchWords.rotations(w)) { val a = try { Sources.browse(s.id, "search", 1, r).items } catch (e: CancellationException) { throw e } catch (_: Exception) { continue }; if (a.isNotEmpty()) { items = a; break } } } catch (e: CancellationException) { throw e } catch (_: Exception) {}
                if (!items.isNullOrEmpty()) results = (results + (s.id to SearchWords.ranked(items, w))).sortedBy { r -> l.indexOfFirst { it.id == r.first } }; states = states + (s.id to if (items == null) "!" else if (items.isEmpty()) "-" else "${items.size}") }
        }.also { j -> j.invokeOnCompletion { e -> if (e == null && results.isEmpty()) ui.launch { nothing = q } } } }

    /** A novel found here: its page, to look at. It joins the library only when he adds it. */
    fun open(x: JObj) { val u = x.str("url"); if (u.isEmpty() || busy != null) return; busy = "أجيب الرواية"; ui.launch { try { show(Novels.add(u) { busy = it }.novel) } catch (e: CancellationException) { throw e } catch (e: Exception) { Over.ask((e as? NovelError)?.say ?: "ما قدرت أفتح الرواية", null, "تمام", danger = false, no = null) {} } finally { busy = null } } }
    fun show(n: Novel) { if (Library.state.book(n.book) != null) BookLayer.open(n.book) else Nav.push(Page("novel:${n.id}") { jalees.novels.NovelPage(n.id, "") }) }
    fun site(s: Sources.Site) = Nav.push(Page("site:${s.id}") { SiteScreen(s) })
}

private val wide = { s: LazyGridItemSpanScope -> GridItemSpan(s.maxLineSpan) }
private val searchKeys = KeyboardOptions(imeAction = ImeAction.Search)

@Composable fun BrowseScreen() { val b = Browsing; val l = L; val novels = Novels.list; b.order; val groups = SiteOrder.groups(b.sites, novels); val st = rememberLazyGridState()
    LaunchedEffect(Unit) { b.load(); SiteRepo.updateIfDue() }; LaunchedEffect(Nav.again) { if (Nav.again > 0) st.animateScrollToItem(0) }
    Box(Modifier.fillMaxSize().background(l.bg), Alignment.TopCenter) {
        LazyVerticalGrid(GridCells.Adaptive(98.dp), Modifier.widthIn(max = 900.dp).fillMaxSize(), st, PaddingValues(start = 16.dp, end = 16.dp, top = LocalInsets.current.top + 8.dp, bottom = 120.dp + LocalInsets.current.bottom), horizontalArrangement = Arrangement.spacedBy(12.dp), verticalArrangement = Arrangement.spacedBy(18.dp)) {
            item("head", wide) { Column(verticalArrangement = Arrangement.spacedBy(16.dp)) { Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.CenterVertically) { T("تصفّح", display(28, Bold)); jalees.reading.SessionChip() }
                Field(b.query, { b.query = it; if (it.isEmpty()) b.clear() }, "ابحث في كل المواقع", icon = Ic.Search, clear = true, ground = l.surface, keys = searchKeys, actions = KeyboardActions { b.search() })
                if (b.states.isNotEmpty()) FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) { for ((id, s) in b.states) { val off = s == "!" || s == "-"; Row(Modifier.clip(Corner.pill).background(l.surface).border(1.dp, l.line, Corner.pill).height(30.dp).padding(horizontal = 10.dp), Arrangement.spacedBy(5.dp), Alignment.CenterVertically) { when (s) { "" -> Spinner(12); "!" -> Icon(Ic.Warning, 13, l.ink2); "-" -> Icon(Ic.Minus, 13, l.ink2); else -> Icon(Ic.Check, 13, l.primary) }; T(b.name(id) + if (s.toIntOrNull() != null) " · $s" else "", body(13, color = if (off) l.ink2 else l.ink), lines = 1) } } }
                b.english?.let { Line(Ic.Translate, "في المواقع الإنجليزية بحثت عن «$it»") }; b.nothing?.let { Hint("ما لقيت «$it» في المواقع. جرّب كلمة وحدة من الاسم، أو اسمه بالإنجليزي.") } } }
            for ((site, items) in b.results) { item("r:$site", wide) { Head2(b.name(site), items.size) }; itemsIndexed(items, { i, x -> "$site#$i:${x.str("url")}" }) { _, x -> Cell1(x) { b.open(x) } } }
            if (groups.isEmpty() && b.results.isEmpty()) item("wait", wide) { Box(Modifier.fillMaxWidth().height(120.dp), Alignment.Center) { Busy("يجهّز المواقع…") } }
            groups.forEachIndexed { g, (title, sites) -> item("g:$title", wide) { Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) { T(title, display(20), Modifier.weight(1f)); if (g == 0) Row(Modifier.press(label = "رتّب المواقع") { Over.sheet(tall = true) { OrderSheet(b.sites, it) } }.heightIn(min = 36.dp), Arrangement.spacedBy(6.dp), Alignment.CenterVertically) { Icon(Ic.Sort, 16, l.primary); T("رتّب", body(14, Medium, l.primary)) } }
                for (r in sites.chunked(2)) Row(Modifier.height(IntrinsicSize.Min), Arrangement.spacedBy(12.dp)) { for (s in r) SiteCard(s, novels.count { it.source == s.id && it.book.isNotEmpty() }, Modifier.weight(1f).fillMaxHeight()); if (r.size == 1) Spacer(Modifier.weight(1f)) } } } }
            item("foot", wide) { Column(Modifier.card(14.dp), Arrangement.spacedBy(8.dp)) { Hint("اضغط مطوّلًا على موقع لتسجيل الدخول فيه، لو كان يطلب حساب أو يتحقق إنك مو روبوت."); Hint("رابط موقع ما يعرفه جليس؟ الصقه من «إضافة ← رواية من موقع» ويحاول يقرأه لحاله.") } }
        }
        BusyCard(b.busy)
    } }
@Composable private fun Line(i: androidx.compose.ui.graphics.vector.ImageVector, s: String) = Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) { Icon(i, 16, L.ink2); T(s, body(13, color = L.ink2)) }
@Composable fun BusyCard(s: String?) { if (s != null) Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.4f)).press(dim = 1f) {}, Alignment.Center) { Column(Modifier.widthIn(min = 220.dp, max = 300.dp).clip(Corner.card).background(L.surface).padding(24.dp), Arrangement.spacedBy(12.dp), Alignment.CenterHorizontally) { Spinner(34); T(s, body(14, Medium), align = TextAlign.Center) } } }

@Composable private fun SiteCard(s: Sources.Site, mine: Int, m: Modifier) { val l = L; var menu by remember { mutableStateOf(false) }
    MenuOf({ listOf(Pick("دخول للموقع", icon = Ic.Person) { host.site(s.home, true) }, Pick("افتح الموقع", icon = Ic.External) { host.site(s.home) }) }, m, start = menu) { open -> Column(Modifier.fillMaxSize().clip(Corner.card).background(l.surface).border(1.dp, l.line, Corner.card).combinedClickable(remember { MutableInteractionSource() }, null, onLongClick = open) { Browsing.site(s) }.padding(12.dp), Arrangement.spacedBy(8.dp)) {
        Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween) { SiteIcon(s); T(if (s.lang == "en") "English" else "عربي", body(11, Medium, l.ink2), Modifier.clip(Corner.pill).background(l.surface2).padding(horizontal = 8.dp, vertical = 2.dp), 1) }
        Column(verticalArrangement = Arrangement.spacedBy(1.dp)) { T(SiteOrder.name(s), body(15.5, Semi), lines = 1); Plain(hostOf(s.home).removePrefix("www."), body(12, color = l.ink2), lines = 1) }; if (mine > 0) T("$mine في مكتبتك", body(12, color = l.primary), lines = 1) } } }

/** A site's own picture, from the site itself, kept on the phone; until it comes, its first letter. */
@Composable fun SiteIcon(s: Sources.Site, size: Int = 44) { val p by produceState(Icons1.kept[s.id], s.id) { if (value == null) value = withContext(Dispatchers.IO) { Icons1.load(s) } }; val shape = androidx.compose.foundation.shape.RoundedCornerShape((size * 0.26f).dp)
    Box(Modifier.size(size.dp).clip(shape).background(L.surface2), Alignment.Center) { p?.let { Image(it, null, Modifier.fillMaxSize(), contentScale = ContentScale.Fit) } ?: Plain(SiteOrder.name(s).take(1), display(size * 0.45f, Bold, L.primary), lines = 1) } }
object Icons1 { val kept = HashMap<String, ImageBitmap>(); private val asking = HashSet<String>()
    fun load(s: Sources.Site): ImageBitmap? { synchronized(asking) { if (!asking.add(s.id)) return kept[s.id] }; try { kept[s.id]?.let { return it }; val f = File(host.cache, "icons/${s.id}"); if (f.exists()) host.decode(f.readBytes(), 180)?.let { kept[s.id] = it; return it }
        val base = s.home.trimEnd('/').let { it.substringBefore("://") + "://" + hostOf(it) }; val tries = ArrayList<String>(); val html = Net.text(s.home)?.take(200_000)?.takeIf { "challenge-platform" !in it.lowercase() } ?: ""
        fun abs(u: String) = try { java.net.URL(java.net.URL(s.home), u.replace("&amp;", "&")).toString() } catch (_: Exception) { null }
        fun find(re: String) = Regex(re, RegexOption.IGNORE_CASE).find(html)?.groupValues?.get(1)?.let(::abs)
        if (s.icon == "og") find("<meta[^>]+property=[\"']og:image[\"'][^>]*content=[\"']([^\"']+)")?.let(tries::add)
        for (re in listOf("<link[^>]+rel=[\"'][^\"']*apple-touch-icon[^\"']*[\"'][^>]*href=[\"']([^\"']+)", "<link[^>]+rel=[\"'][^\"']*icon[^\"']*[\"'][^>]*href=[\"']([^\"']+)", "<link[^>]+href=[\"']([^\"']+)[\"'][^>]*rel=[\"'][^\"']*icon")) find(re)?.let(tries::add)
        tries += listOf("$base/apple-touch-icon.png", "$base/favicon.ico")
        for (u in tries.distinct()) { val d = Net.bytes(u, base) ?: continue; val (w, _) = host.size(d) ?: continue; if (w < 16) continue; val i = host.decode(d, 180) ?: continue; f.parentFile?.mkdirs(); f.writeBytes(d); kept[s.id] = i; return i }; return null } finally { synchronized(asking) { asking.remove(s.id) } } } }

/** A novel in a site's list: its cover in one shape, two lines for its name, one for what the site says of it. */
@Composable fun Cell1(x: JObj, run: () -> Unit) { val l = L; Column(Modifier.press(label = x.str("title"), run = run), Arrangement.spacedBy(6.dp)) { val shape = androidx.compose.foundation.shape.RoundedCornerShape(9.dp)
    Box(Modifier.dropShadow(shape, Shadow(9.dp, Color.Black.copy(alpha = if (l.dark) 0.35f else 0.12f), offset = DpOffset(0.dp, 3.dp))).fillMaxWidth().aspectRatio(0.68f).clip(shape)) { WebPicture(x.str("cover"), Modifier.fillMaxSize()) { Plain(x.str("title"), display(12, color = l.ink2), Modifier.padding(8.dp), 4, TextAlign.Center) } }
    Plain(x.str("title"), body(13, Medium), Modifier.heightIn(min = 38.dp), 2, line = 1.35f); Plain(BrowseFilter.inJalees(x.str("meta")).ifEmpty { " " }, body(11, color = l.ink2), lines = 1) } }

/** One site's list: its newest, its most read, a search in it, and a filter over what it shows. */
class SiteList(val s: Sources.Site) {
    var kind by mutableStateOf("latest"); var items by mutableStateOf(emptyList<JObj>()); var more by mutableStateOf(false); var loading by mutableStateOf(false); var failed by mutableStateOf<String?>(null); var popular by mutableStateOf(true); var query by mutableStateOf(""); var said by mutableStateOf<String?>(null); var filter by mutableStateOf(BrowseFilter())
    private var page = 1; private var asked = ""; private var job: Job? = null
    fun open() { if (items.isEmpty() && !loading) reload(); ui.launch { popular = try { Sources.hasPopular(s.id) } catch (_: Exception) { false } } }
    fun show(k: String) { kind = k; query = ""; asked = ""; said = null; reload() }
    fun search() { val q = query.trim(); if (q.isEmpty()) { show("latest"); return }; kind = "search"; said = null; job?.cancel(); items = emptyList(); loading = true; failed = null
        job = ui.launch { asked = if (s.lang == "en" && SearchWords.arabic(q)) withContext(Dispatchers.IO) { WordLookup.translate(q, "en") }.trim().ifEmpty { q } else q; said = asked.takeIf { it != q }; page = 1; load() } }
    fun reload() { job?.cancel(); page = 1; items = emptyList(); more = false; failed = null; job = ui.launch { load() } }
    /** the next page, as the end comes near; a page that failed waits for his press */
    fun next() { if (loading || !more || failed != null) return; page++; job = ui.launch { load() } }
    fun again() { failed = null; if (items.isEmpty()) reload() else { more = true; next() } }
    private suspend fun load() { loading = true; val p = page
        try { var r = Sources.browse(s.id, kind, p, asked); if (kind == "search" && p == 1 && r.items.isEmpty()) for (a in SearchWords.rotations(asked)) { val x = try { Sources.browse(s.id, kind, 1, a) } catch (e: CancellationException) { throw e } catch (_: Exception) { continue }; if (x.items.isNotEmpty()) { r = Sources.Found(x.items, false); said = a; break } }
            val have = items.map { it.str("url") }.toSet(); var fresh = r.items.filter { it.str("url") !in have }; if (kind == "search") fresh = SearchWords.ranked(fresh, asked); items = items + fresh
            // (a page that brought nothing new is the end, whatever the site says)
            more = r.more && fresh.isNotEmpty() }
        catch (e: CancellationException) { throw e } catch (e: Exception) { val say = (e as? NovelError)?.say ?: "تعذّر الاتصال بالموقع"; if (p > 1) { page = p - 1; if ((e as? NovelError)?.notFound == true) more = false else failed = "ما جاء الباقي. ".tr + say.tr } else failed = say }
        loading = false }
}
private val lists = HashMap<String, SiteList>()

@Composable fun SiteScreen(s: Sources.Site) { val m = remember { lists.getOrPut(s.id) { SiteList(s) } }; val l = L; val name = SiteOrder.name(s); val shown = m.items.filter(m.filter::keeps); val st = rememberLazyGridState(); LaunchedEffect(Unit) { m.open() }
    val near by remember { derivedStateOf { val i = st.layoutInfo; (i.visibleItemsInfo.lastOrNull()?.index ?: 0) >= i.totalItemsCount - 7 } }; LaunchedEffect(near, m.items.size, m.loading) { if (near && m.items.isNotEmpty()) m.next() }
    Column(Modifier.fillMaxSize().background(l.bg), horizontalAlignment = Alignment.CenterHorizontally) {
        TopBar(name)
        LazyVerticalGrid(GridCells.Adaptive(98.dp), Modifier.widthIn(max = 1000.dp).fillMaxSize(), st, PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 120.dp + LocalInsets.current.bottom), horizontalArrangement = Arrangement.spacedBy(14.dp), verticalArrangement = Arrangement.spacedBy(18.dp)) {
            item("head", wide) { Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Seg(if (m.popular) listOf("latest" to "الأحدث", "popular" to "الأشهر") else listOf("latest" to "الكل"), m.kind) { m.show(it) }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) { Field(m.query, { m.query = it; if (it.isEmpty() && m.kind == "search") m.show("latest") }, "ابحث في $name", Modifier.weight(1f), Ic.Search, true, ground = l.surface, keys = searchKeys, actions = KeyboardActions { m.search() }); RoundButton(Ic.Filter, "التصفية", on = m.filter.on) { Over.sheet { c -> FilterSheet(m.filter, c) { m.filter = it } } } }
                m.said?.takeIf { m.kind == "search" }?.let { Line(Ic.Translate, "بحثت عن «$it»") }
                if (m.filter.on) Row(verticalAlignment = Alignment.CenterVertically) { T("يطابق ${shown.size} من ${m.items.size}", body(13, color = l.ink2), Modifier.weight(1f)); T("إلغاء التصفية", body(13, Medium, l.primary), Modifier.press { m.filter = BrowseFilter() }.padding(vertical = 4.dp)) } } }
            itemsIndexed(shown, { i, x -> "$i:${x.str("url")}" }) { _, x -> Cell1(x) { Browsing.open(x) } }
            item("end", wide) { Box(Modifier.fillMaxWidth().padding(vertical = 12.dp), Alignment.Center) { val f = m.failed; if (m.loading) Spinner(28) else if (f != null) Column(verticalArrangement = Arrangement.spacedBy(10.dp), horizontalAlignment = Alignment.CenterHorizontally) { T(f, body(13.5, color = l.ink2), align = TextAlign.Center, line = 1.5f); JButton("حاول مرة ثانية") { m.again() } } else if (m.more) JButton("المزيد") { m.next() } else if (m.items.isEmpty()) T(if (m.kind == "search") "ما لقيت شي بهذا الاسم في $name" else "ما فيه روايات هنا", body(14, color = l.ink2), align = TextAlign.Center) } }
        } }
    BusyCard(Browsing.busy) }
/** a page's head: back at the start, its name in the middle */
@Composable fun TopBar(title: String, plain: Boolean = false, end: @Composable () -> Unit = {}) = Box(Modifier.fillMaxWidth().background(L.bg).padding(top = LocalInsets.current.top).height(52.dp).padding(horizontal = 10.dp)) { Box(Modifier.align(Alignment.CenterStart).press(label = "رجوع") { Nav.pop() }.size(44.dp), Alignment.Center) { Icon(backward, 22, L.primary) }; Box(Modifier.align(Alignment.Center).padding(horizontal = 56.dp)) { if (plain) Plain(title, display(18), lines = 1, align = TextAlign.Center) else T(title, display(18), lines = 1, align = TextAlign.Center) }; Box(Modifier.align(Alignment.CenterEnd)) { end() } }

@Composable private fun FilterSheet(f0: BrowseFilter, close: () -> Unit, set: (BrowseFilter) -> Unit) { var f by remember { mutableStateOf(f0) }; fun put(x: BrowseFilter) { f = x; set(x) }; val num = KeyboardOptions(keyboardType = KeyboardType.Number)
    SheetPage("التصفية", close, action = "تم" to close) {
        Label("الحالة"); Seg(listOf("" to "الكل", "ongoing" to "مستمرة", "completed" to "مكتملة", "paused" to "متوقفة"), f.status) { put(f.copy(status = it)) }
        Label("عدد الفصول"); Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) { Field(f.min, { put(f.copy(min = typedNumber(it))) }, "من", Modifier.weight(1f), keys = num); Field(f.max, { put(f.copy(max = typedNumber(it))) }, "إلى", Modifier.weight(1f), keys = num) }
        Label("التصنيفات"); Field(f.want, { put(f.copy(want = it)) }, "تصنيفات أبيها (أكشن، فانتازيا)"); Field(f.skip, { put(f.copy(skip = it)) }, "تصنيفات ما أبيها"); Hint("افصل بينها بفاصلة.")
        Label("التقييم"); Seg(listOf(0.0 to "أي تقييم", 3.0 to "★ 3+", 4.0 to "★ 4+", 4.5 to "★ 4.5+"), f.rating) { put(f.copy(rating = it)) }
        Hint("التصفية على اللي ظاهر من الموقع، و«المزيد» يجيب روايات أكثر تتصفّى معها. بعض المواقع ما تكتب الحالة أو التقييم في قائمتها، فتختفي رواياتها لو اخترتها."); if (f.on) JButton("مسح", Modifier.fillMaxWidth()) { put(BrowseFilter()) } } }

/** «رتّب المواقع»: held and dragged into the order he wants; the eye hides one from «تصفّح» and from the search in every site. */
@Composable private fun OrderSheet(sites: List<Sources.Site>, close: () -> Unit) { var l by remember { mutableStateOf(SiteOrder.arranged(sites)) }; var hidden by remember { mutableStateOf(SiteOrder.hidden) }; var held by remember { mutableStateOf<String?>(null) }; var by by remember { mutableFloatStateOf(0f) }; val c = L; val h = 64.dp
    fun save() { SiteOrder.order = l.map { it.id }; SiteOrder.hidden = hidden; Browsing.order++ ; close() }
    SheetPage("رتّب المواقع", close, action = "تم" to ::save) { Hint("اسحب المواقع بالترتيب اللي تبيه. المخفي ما يطلع في «تصفّح» ولا في البحث في كل المواقع.")
        Group { for (s in l) key(s.id) { val off = s.id in hidden; val at by rememberUpdatedState(l.indexOf(s)); Row(Modifier.graphicsLayer { if (held == s.id) { translationY = by; shadowElevation = 12f } }.background(if (held == s.id) c.surface2 else c.surface).height(h).fillMaxWidth().padding(horizontal = 14.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
            Box(Modifier.alpha(if (off) 0.4f else 1f)) { SiteIcon(s, 34) }; Column(Modifier.weight(1f).alpha(if (off) 0.5f else 1f)) { T(SiteOrder.name(s), body(15.5, Medium), lines = 1); T(if (s.lang == "en") "English" else "عربي", body(12, color = c.ink2), lines = 1) }
            Box(Modifier.press(label = if (off) "أظهر الموقع" else "أخفِ الموقع") { hidden = if (off) hidden - s.id else hidden + s.id }.size(40.dp), Alignment.Center) { Icon(if (off) Ic.EyeOff else Ic.Eye, 20, if (off) c.ink2 else c.primary) }
            Box(Modifier.size(36.dp, 44.dp).pointerInput(Unit) { val step = h.toPx(); detectVerticalDragGestures({ held = s.id; by = 0f; host.tick() }, { held = null; by = 0f }, { held = null; by = 0f }) { e, d -> e.consume(); by += d; val n = at + if (by > step / 2) 1 else if (by < -step / 2) -1 else 0; if (n != at && n in l.indices) { l = l.toMutableList().also { java.util.Collections.swap(it, at, n) }; by -= (n - at) * step; host.tick() } } }, Alignment.Center) { Icon(Ic.Lines, 18, c.ink2) } } } }
        if (SiteOrder.order.isNotEmpty() || hidden.isNotEmpty()) JButton("رجّع الترتيب التلقائي", Modifier.fillMaxWidth()) { SiteOrder.order = emptyList(); SiteOrder.hidden = emptySet(); Browsing.order++; close() } } }
