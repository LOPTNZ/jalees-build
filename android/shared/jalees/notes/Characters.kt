package jalees.notes

import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.*
import jalees.base.*
import jalees.data.*
import jalees.library.*
import jalees.ui.*
import kotlin.math.hypot

// A character's page, its relations, and the whole book's (CharacterCard.swift, Characters.swift, KinTree.swift, RelationAdd.swift).

object Characters {
    fun open(book: String, id: String) = Over.sheet(tall = true) { Card(book, id, it) }
    /** «خريطة العلاقات»: every relation of the book's characters, in order; one pressed opens its page ([pick]: in the page this came from) */
    fun map(book: String, pick: (String) -> kotlin.Unit = { open(book, it) }) = Over.sheet(tall = true) { c -> Map1(book, c) { c(); pick(it) } }
    fun relate(book: String, a: String = "", b: String = "") = Over.sheet(tall = true) { Relate(book, a, b, it) }

    @Composable private fun Title(s: String, plain: Boolean = false) = if (plain) Plain(s, display(17), Modifier.semantics { heading() }, 1) else T(s, display(17), Modifier.semantics { heading() }, 1)
    @Composable private fun Box1(what: @Composable ColumnScope.() -> kotlin.Unit) = Column(Modifier.fillMaxWidth().clip(Corner.card).background(L.surface).border(1.dp, L.line, Corner.card), content = what)

    /** In order: who it is, what it is like, the details in one card under his own headings, then its relations: its family as a tree around it, the others by kind, the whole book's map a press away; its quotes. */
    @Composable private fun Card(book: String, first: String, close: () -> kotlin.Unit) { var id by remember { mutableStateOf(first) }; val b = Library.state.book(book) ?: return; val c = b.chars.firstOrNull { it.id == id }; if (c == null) { LaunchedEffect(Unit) { close() }; return }; val l = L; val r = c.raw; val scroll = rememberScrollState(); LaunchedEffect(id) { scroll.scrollTo(0) }
        // a relation's own page, and back again
        val path = remember { mutableStateListOf<String>() }; fun go(x: String) { if (x != id) { path.add(id); id = x } }; host.Back(path.isNotEmpty()) { id = path.removeAt(path.size - 1) }
        SheetPage(b.title, close, action = "تعديل" to { NoteForms.open(NoteRef(book, NoteKind.Char, id)) }, scroll = false) { Column(Modifier.verticalScroll(scroll).padding(bottom = 24.dp + LocalInsets.current.bottom), Arrangement.spacedBy(18.dp)) {
            Column(Modifier.fillMaxWidth(), Arrangement.spacedBy(8.dp), Alignment.CenterHorizontally) { Face(c, 104); Plain(c.name, display(26, Bold), align = TextAlign.Center); if (c.alias.isNotEmpty()) Plain(c.alias, body(15, color = l.ink2), align = TextAlign.Center)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterHorizontally), verticalArrangement = Arrangement.spacedBy(6.dp)) { for (x in listOfNotNull(mapOf("main" to "رئيسية", "secondary" to "ثانوية")[c.role]?.label, mapOf("m" to "ذكر", "f" to "أنثى")[c.gender]?.label, c.first?.takeIf { it > 0 }?.let { "أول ظهور: {}".put(if (b.unit.time) Words.hm(it) else b.unit.abbr + " " + Words.n0(it)) })) Meta(x) }
                listOf(r.str("org").trim(), r.str("orgRole").trim()).filter { it.isNotEmpty() }.joinToString(" · ").takeIf { it.isNotEmpty() }?.let { Row(Modifier.clip(Corner.pill).background(l.surface).border(1.dp, l.line, Corner.pill).padding(horizontal = 14.dp, vertical = 7.dp), Arrangement.spacedBy(7.dp), Alignment.CenterVertically) { Icon(Ic.Flag, 14, l.primary); Plain(it, body(14.5, Medium)) } } }
            if (c.desc.isNotEmpty()) Plain(c.desc, body(15.5), Modifier.card(14.dp), line = 1.6f)
            Details(c); Rels(b, c, ::go)
            val q = b.items(NoteKind.Quote).filter { it.raw.str("speakerId") == c.id }; if (q.isNotEmpty()) Column(verticalArrangement = Arrangement.spacedBy(12.dp)) { Title(if (c.gender == "f") "اقتباساتها" else "اقتباساته"); for (x in q) NoteLine(b, NoteKind.Quote, x) { NoteForms.open(NoteRef(book, NoteKind.Quote, x.id)) } } } } }

    private class Line(val k: String, val v: String, val head: Boolean = false, val own: Boolean = false, val death: Boolean = false)
    @Composable private fun Details(c: Person) { val r = c.raw; val l = L; var reveal by remember(c.id) { mutableStateOf(false) }; fun of(vararg p: Pair<String, String>): List<Line> { return p.mapNotNull { (k, key) -> r.str(key).trim().takeIf { it.isNotEmpty() }?.let { Line(k, it) } } }
        // his own fields, under his own headings, in his order
        val list = of("العمر" to "age", "الأهمية" to "importance") + Relations.fields(c).map { Line(it.key, it.value, it.heading, true) } + of("الشكل" to "appearance", "الصفات" to "traits", "العيوب" to "flaws") + listOfNotNull(r.str("death").trim().takeIf { it.isNotEmpty() }?.let { Line("الموت", it, death = true) }); if (list.isEmpty()) return
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) { Title("التفاصيل"); Box1 { list.forEachIndexed { i, x -> if (x.head) Plain(x.k, body(13.5, Semi, l.primary), Modifier.padding(start = 14.dp, end = 14.dp, top = 12.dp, bottom = 2.dp)) else { val hide = x.death && Library.state.settings.raw.bool("spoilers", true) && !reveal; val last = i == list.size - 1 || list[i + 1].head; val long = !hide && (x.v.length > 26 || '\n' in x.v); val key = if (x.own) x.k else x.k.label
            // the word «الموت» stays readable, only what happens is covered until a press
            Box(if (hide) Modifier.press { reveal = true } else Modifier) { if (long) Column(Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 11.dp), Arrangement.spacedBy(3.dp)) { Plain(key, body(13.5, color = l.ink2)); Plain(x.v, body(15), line = 1.55f) } else Row(Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 11.dp), Arrangement.spacedBy(12.dp)) { Plain(key, body(14, color = l.ink2), Modifier.weight(1f)); if (hide) T("مخفي، اضغط تشوفه", body(15, Medium, l.ink2)) else Plain(x.v, body(15, Medium), align = TextAlign.End) }
                if (!last) Box(Modifier.align(Alignment.BottomCenter).padding(start = 14.dp).fillMaxWidth().height(1.dp).background(l.line)) } } } } } }
    @Composable private fun Small(s: String, i: androidx.compose.ui.graphics.vector.ImageVector, run: () -> kotlin.Unit) = Row(Modifier.press(run = run).heightIn(min = 36.dp), Arrangement.spacedBy(5.dp), Alignment.CenterVertically) { Icon(i, 15, L.primary); T(s, body(13.5, Medium, L.primary), lines = 1) }

    @Composable private fun Rels(b: Book, c: Person, go: (String) -> kotlin.Unit) { if (b.chars.size < 2) return; val l = L; val all = remember(b.chars) { Kin.all(b.chars) }; val rels = all.getValue(c.id)
        // its own part of its family, as the whole book knows it: a son's mother stands beside him though he never said so
        val tree = remember(b.chars, c.id) { KinGraph.families(b.chars, all).firstOrNull { c.id in it.people }?.around(c.id) }; val by = b.chars.associateBy { it.id }
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) { Row(horizontalArrangement = Arrangement.spacedBy(14.dp), verticalAlignment = Alignment.CenterVertically) { Box(Modifier.weight(1f)) { Title("العلاقات") }; Small(if (b.isNovel && b.novel?.isEpub != true) "كل الرواية" else "كل الكتاب", Ic.Tree) { map(b.id, go) }; Small("علاقة", Ic.Plus) { relate(b.id, c.id) } }
            if (rels.isEmpty()) T("ما فيه علاقات بعد. اضغط «علاقة» واختر الشخصية ووش تكون، وتطلع عند الطرف الثاني لحالها.", body(13.5, color = l.ink2), line = 1.6f)
            if (tree != null) Box1 { Tree(tree, b.chars, c.id, Kin.words(tree, c, rels, b.chars), c.name, go) }
            // (uncles, cousins, and whoever the tree has no sure place for)
            @Composable fun group(title: String, list: List<CharRel>) { if (list.isNotEmpty()) Column(verticalArrangement = Arrangement.spacedBy(6.dp)) { T(title, body(13.5, Semi, l.ink2)); Column { list.forEachIndexed { i, r -> by[r.to]?.let { o -> ListRow(i == 0, i == list.size - 1, inset = 66.dp) { MenuOf({ listOf(Pick("غيّر العلاقة", icon = Ic.Pencil) { relate(b.id, c.id, o.id) }, Pick("احذف العلاقة", icon = Ic.Trash, danger = true) { Kin.drop(b.id, c.id, o.id); host.tick() }) }) { open ->
                Row(Modifier.fillMaxWidth().combinedClickable(onLongClick = { host.tick(); open() }) { go(o.id) }.padding(horizontal = 14.dp, vertical = 9.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) { Face(o, 40, false); Column(Modifier.weight(1f), Arrangement.spacedBy(2.dp)) { Plain(o.name, body(15.5, Semi), lines = 1); Plain(Kin.word(r, o).let { if (Lang.english) it.label else it }, body(13, Medium, l.primary), lines = 1) }; Icon(onward, 15, l.ink2) } } } } } } } }
            group("أقارب", rels.filter { it.kind.family && it.to !in (tree?.people ?: emptyList()) }); for (g in 1..6) group(RelKind.groups[g], rels.filter { it.kind.group == g }) } }

    // the trees as they are seen

    /** The face, the name, and what it is to the one the tree is about; no name: a parent nobody wrote. [lines]: over a tree's lines, so its words stand on the card's own colour. */
    @Composable private fun Node(c: Person?, word: String = "", size: Int = 46, ringed: Boolean = false, lines: Boolean = false) { val l = L; val under = if (lines) Modifier.background(l.surface) else Modifier
        Column(Modifier.width(84.dp), Arrangement.spacedBy(4.dp), Alignment.CenterHorizontally) { if (c == null) { Box(Modifier.size(size.dp).clip(CircleShape).background(l.surface).border(1.5.dp, l.ink2.copy(alpha = 0.6f), CircleShape), Alignment.Center) { Plain("؟", display(size * 0.42, Bold, l.ink2)) }; T("غير مذكور", body(11, color = l.ink2), under, 1) }
            else { Box(Modifier.size((size + 4).dp).clip(CircleShape).background(if (ringed) l.primary else l.surface), Alignment.Center) { Box(Modifier.size((size + if (ringed) 0 else 2).dp).clip(CircleShape).background(l.surface), Alignment.Center) { Face(c, size - if (ringed) 3 else 0, false) } }
                Plain(c.name, body(12.5, Semi), under.padding(horizontal = 3.dp), 1, TextAlign.Center); if (word.isNotEmpty()) Plain(if (Lang.english) word.label else word, body(11, Medium, l.primary), Modifier.clip(Corner.pill).then(under).background(l.primary.copy(alpha = 0.12f)).padding(horizontal = 6.dp, vertical = 1.dp), 1, TextAlign.Center, 7.5.sp) } } }

    private fun path(p: List<KinLayout.Pt>, k: Float): Path { val o = Path(); if (p.isEmpty()) return o; o.moveTo(p[0].x * k, p[0].y * k); for (i in 1 until p.size) { val b = p[i]; val n = p.getOrNull(i + 1); if (n == null) { o.lineTo(b.x * k, b.y * k); continue }; val a = p[i - 1]; val d1 = hypot(b.x - a.x, b.y - a.y); val d2 = hypot(n.x - b.x, n.y - b.y); val r = minOf(9f, d1 / 2, d2 / 2); if (r < 0.5f) { o.lineTo(b.x * k, b.y * k); continue }
        o.lineTo((b.x - (b.x - a.x) / d1 * r) * k, (b.y - (b.y - a.y) / d1 * r) * k); o.quadraticTo(b.x * k, b.y * k, (b.x + (n.x - b.x) / d2 * r) * k, (b.y + (n.y - b.y) / d2 * r) * k) }; return o }
    /** the tree at its own size: always by the real sides, whatever the language */
    @Composable private fun Ground(g: KinGraph, lay: KinLayout, chars: List<Person>, focus: String, words: Map<String, String>, go: (String) -> kotlin.Unit) { val l = L; val by = chars.associateBy { it.id }; val hues = listOf(Hue.Teal, Hue.Violet, Hue.Blue, Hue.Rose, Hue.Green, Hue.Coral, Hue.Amber)
        CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) { Box(Modifier.requiredSize(lay.width.dp, lay.height.dp)) {
            Canvas(Modifier.matchParentSize()) { val k = density
                // one stroke for each colour, so lines that share a stretch are not darker there
                for ((t, ls) in lay.lines.filter { it.tie == KinLayout.Tie.Blood }.groupBy { it.tint }.toSortedMap()) drawPath(Path().apply { ls.forEach { addPath(path(it.points, k)) } }, if (t == 0) l.ink2.copy(alpha = 0.65f) else hues[(t - 1) % hues.size].color(l.dark).copy(alpha = 0.85f), style = Stroke(1.6f * k, cap = StrokeCap.Round, join = StrokeJoin.Round))
                for (x in lay.lines) if (x.tie != KinLayout.Tie.Blood) drawPath(path(x.points, k), l.accent, style = if (x.tie == KinLayout.Tie.Couple) Stroke(2.2f * k, cap = StrokeCap.Round) else Stroke(1.8f * k, cap = StrokeCap.Round, pathEffect = PathEffect.dashPathEffect(floatArrayOf(3 * k, 5 * k)))) }
            for (id in g.people) lay.at[id]?.let { p -> val c = by[id]; Box(Modifier.offset((p.x - 42).dp, p.y.dp).size(84.dp, 98.dp).then(if (c != null && id != focus) Modifier.press(label = c.name) { go(id) } else Modifier), Alignment.TopCenter) { Node(c, words[id] ?: "", 46, if (focus.isEmpty()) c?.role == "main" else id == focus, true) } } } } }
    /** A tree in its card: as wide as it is, smaller when that is nearly enough, else it opens at the one it is about and scrolls; whole on a page of its own. */
    @Composable private fun Tree(g: KinGraph, chars: List<Person>, focus: String, words: Map<String, String>, title: String, go: (String) -> kotlin.Unit) { val lay = remember(g) { KinLayout(g) }; val d = LocalDensity.current
        BoxWithConstraints(Modifier.fillMaxWidth().padding(vertical = 14.dp)) { val w = maxWidth.value; val fit = minOf(1f, w / maxOf(1f, lay.width)); val mid = (lay.at[focus] ?: g.people.firstOrNull { id -> chars.any { it.id == id && it.role == "main" } }?.let { lay.at[it] })?.x ?: (lay.width / 2)
            if (fit >= 0.86f) Box(Modifier.fillMaxWidth().height((lay.height * fit).dp), Alignment.Center) { Box(Modifier.graphicsLayer { scaleX = fit; scaleY = fit }) { Ground(g, lay, chars, focus, words, go) } }
            else CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) { val st = rememberScrollState(with(d) { ((mid - w / 2).coerceIn(0f, lay.width - w)).dp.roundToPx() }); Box(Modifier.fillMaxWidth().height(lay.height.dp).horizontalScroll(st)) { Box(Modifier.size(lay.width.dp, lay.height.dp)) { Ground(g, lay, chars, focus, words, go) } }
                RoundButton(Ic.Expand, "الشجرة كاملة", Modifier.padding(start = 8.dp), size = 34) { Over.page { c -> Whole(g, lay, chars, focus, words, title, c) { c(); go(it) } } } } } }
    /** pinched, moved, pressed twice to come near */
    @Composable private fun Whole(g: KinGraph, lay: KinLayout, chars: List<Person>, focus: String, words: Map<String, String>, title: String, close: () -> kotlin.Unit, go: (String) -> kotlin.Unit) { val l = L; val top = LocalInsets.current.top
        BoxWithConstraints(Modifier.fillMaxSize().background(l.surface).clipToBounds()) { val k = LocalDensity.current.density; val w = constraints.maxWidth; val h = constraints.maxHeight; val fit = minOf(maxWidth.value / (lay.width + 40), (maxHeight.value - 150) / (lay.height + 40)); val least = minOf(1f, fit); var z by remember { mutableFloatStateOf(minOf(1.2f, fit)) }; var at by remember { mutableStateOf(Offset.Zero) }
            fun put(s: Float, o: Offset) { z = s.coerceIn(least, 2.5f); val mx = maxOf(0f, (lay.width * k * z - w) / 2 + 60 * k); val my = maxOf(0f, (lay.height * k * z - h) / 2 + 90 * k); at = Offset(o.x.coerceIn(-mx, mx), o.y.coerceIn(-my, my)) }
            Box(Modifier.fillMaxSize().pointerInput(Unit) { detectTransformGestures { c, pan, zoom, _ -> val s = (z * zoom).coerceIn(least, 2.5f); val mid = Offset(size.width / 2f, size.height / 2f); val q = c - mid; put(s, (at - q) * (s / z) + q + pan) } }.pointerInput(Unit) { detectTapGestures(onDoubleTap = { p -> if (z > least * 1.3f) put(least, Offset.Zero) else { val s = maxOf(1f, least * 2); val q = p - Offset(size.width / 2f, size.height / 2f); put(s, (at - q) * (s / z) + q) } }) { } }, Alignment.Center) { Box(Modifier.graphicsLayer { scaleX = z; scaleY = z; translationX = at.x; translationY = at.y }) { Ground(g, lay, chars, focus, words, go) } }
            Row(Modifier.fillMaxWidth().background(l.surface.copy(alpha = 0.92f)).padding(top = top).padding(horizontal = 16.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) { RoundButton(Ic.Close, "إغلاق", size = 40, run = close); Plain(title, display(18), Modifier.weight(1f).semantics { heading() }, 1, TextAlign.Center); Spacer(Modifier.width(40.dp)) } } }
    @Composable private fun Faces(l: List<Pair<Person, String>>, size: Int, go: (String) -> kotlin.Unit) = Grid(l.size) { i -> Box(Modifier.press(label = l[i].first.name) { go(l[i].first.id) }) { Node(l[i].first, l[i].second, size) } }
    /** as many beside each other as fit, 84 wide at least */
    @Composable private fun Grid(n: Int, one: @Composable (Int) -> kotlin.Unit) = Layout({ for (i in 0 until n) Box(contentAlignment = Alignment.TopCenter) { one(i) } }, Modifier.fillMaxWidth()) { l, c -> val cols = maxOf(1, (c.maxWidth + 6.dp.roundToPx()) / 90.dp.roundToPx()); val w = minOf(110.dp.roundToPx(), c.maxWidth / cols); val p = l.map { it.measure(Constraints.fixedWidth(w)) }; val rows = p.chunked(cols); val gap = 12.dp.roundToPx(); layout(c.maxWidth, maxOf(0, rows.sumOf { r -> r.maxOf { it.height } + gap } - gap)) { var y = 0; for (r in rows) { r.forEachIndexed { i, x -> x.placeRelative(i * w, y) }; y += r.maxOf { it.height } + gap } } }

    @Composable private fun Map1(book: String, close: () -> kotlin.Unit, go: (String) -> kotlin.Unit) { val b = Library.state.book(book) ?: return; val chars = b.chars; val l = L; var part by remember { mutableStateOf("") }; val all = remember(chars) { Kin.all(chars) }; val families = remember(chars) { KinGraph.families(chars, all) }; val schools = remember(chars) { KinGraph.lines(chars, all, RelKind.Master) }; val courts = remember(chars) { KinGraph.lines(chars, all, RelKind.Leader) }
        val orgs = Kin.orgs(chars); val hubs = (3..6).map { it to Kin.hubs(chars, all, it) }.filter { it.second.isNotEmpty() }; val alone = chars.filter { all[it.id].isNullOrEmpty() }
        val parts = listOfNotNull(("family" to "العائلات").takeIf { families.isNotEmpty() }, ("school" to "المعلّمون").takeIf { schools.isNotEmpty() }, ("court" to "الأتباع").takeIf { courts.isNotEmpty() }, ("org" to "الانتماء").takeIf { orgs.isNotEmpty() }) + hubs.map { "g${it.first}" to RelKind.groups[it.first] }; val now = part.takeIf { p -> parts.any { it.first == p } } ?: ""; fun shown(x: String): Boolean { return parts.any { it.first == x } && (now.isEmpty() || now == x) }
        /* a family is called by its main character, else by its eldest */
        @Composable fun trees(x: List<KinGraph>, title: String) { for (g in x) { val who = g.people.mapNotNull { id -> chars.firstOrNull { it.id == id } }; val name = title.label + if (x.size > 1) " · " + ((who.firstOrNull { it.role == "main" } ?: who.minByOrNull { g.gen[it.id] ?: 0 })?.name ?: "") else ""; Column(verticalArrangement = Arrangement.spacedBy(10.dp)) { Title(name, true); Box1 { Tree(g, chars, "", emptyMap(), name, go) } } } }
        SheetPage("العلاقات", close, b.title, if (chars.size > 1) "علاقة +" to { relate(book) } else null) {
            if (parts.isEmpty()) T(if (chars.size > 1) "ما فيه علاقات بعد. اضغط «علاقة +» واختر شخصيتين، والشجرة ترتب نفسها." else "أضف شخصيتين على الأقل عشان تربطهم ببعض.", body(14.5, color = l.ink2), line = 1.6f)
            if (parts.size > 1) Row(Modifier.horizontalScroll(rememberScrollState()), Arrangement.spacedBy(8.dp)) { Chip("الكل", now.isEmpty()) { part = "" }; for ((k, t) in parts) Chip(t, now == k) { part = if (now == k) "" else k } }
            if (shown("family")) trees(families, "العائلة"); if (shown("school")) trees(schools, "المعلّمون والتلاميذ"); if (shown("court")) trees(courts, "السادة والأتباع")
            if (shown("org")) { Title("الانتماء"); for ((n, p) in orgs) Box1 { Column(Modifier.padding(14.dp), Arrangement.spacedBy(12.dp)) { Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) { Icon(Ic.Flag, 15, l.primary); Plain(n, body(15.5, Semi), Modifier.weight(1f), 1); Plain("${p.size}", body(13.5, color = l.ink2)) }; Faces(p.map { it to it.raw.str("orgRole") }, 42, go) } } }
            for ((g, x) in hubs) if (shown("g$g")) { Title(RelKind.groups[g]); for (h in x) Box1 { Column(Modifier.padding(14.dp), Arrangement.spacedBy(12.dp)) { Row(Modifier.fillMaxWidth().press { go(h.c.id) }, Arrangement.spacedBy(10.dp), Alignment.CenterVertically) { Face(h.c, 38, false); Plain(h.c.name, body(15.5, Semi), lines = 1) }; Box(Modifier.fillMaxWidth().height(1.dp).background(l.line)); Faces(h.others, 42, go) } } }
            if (alone.isNotEmpty() && parts.isNotEmpty() && now.isEmpty()) { Title("بلا علاقات بعد"); Faces(alone.map { it to "" }, 40, go) } } }

    /** A relation added where he looks at it: two faces, what one is to the other as a sentence, saved on both sides. A character not there yet is written by its name alone. */
    @Composable private fun Relate(book: String, a0: String, b0: String, close: () -> kotlin.Unit) { val chars = Library.state.book(book)?.chars ?: return; val l = L; var a by remember { mutableStateOf(a0) }; var o by remember { mutableStateOf(b0) }; var at by remember { mutableIntStateOf(if (a0.isEmpty()) 0 else if (b0.isEmpty()) 1 else 2) }; fun who(id: String): Person? { return chars.firstOrNull { it.id == id } }; fun there(): CharRel? { return who(a)?.let { c -> Relations.of(c, chars).firstOrNull { it.to == o } } }
        var kind by remember { mutableStateOf(there()?.kind) }; var label by remember { mutableStateOf(there()?.label ?: "") }; var name by remember { mutableStateOf("") }; val ready = a.isNotEmpty() && o.isNotEmpty() && kind != null && (kind != RelKind.Other || label.isNotBlank())
        fun choose(id: String) { name = ""; if (at == 0) a = id else o = id; there()?.let { kind = it.kind; label = it.label }; at = if (a.isEmpty()) 0 else if (o.isEmpty()) 1 else 2; host.tick() }; fun save() { kind?.let { Kin.set(book, a, o, it, label.trim()) }; host.tick("ok"); close() }
        @Composable fun side(i: Int, id: String) { Box(Modifier.press(label = if (i == 1) "هذا يكون" else "لمن؟") { at = i }) { val c = who(id); if (c != null) Node(c, size = 54, ringed = at == i) else Column(Modifier.width(84.dp), Arrangement.spacedBy(4.dp), Alignment.CenterHorizontally) { Box(Modifier.size(54.dp).border(1.8.dp, if (at == i) l.primary else l.line, CircleShape), Alignment.Center) { Icon(Ic.Plus, 20, if (at == i) l.primary else l.ink2) }; T(if (i == 1) "هذا يكون" else "لمن؟", body(12.5, color = l.ink2), lines = 1) } } }
        SheetPage("علاقة", close, action = if (ready) "حفظ" to ::save else null) { val other = who(o)
            Row(Modifier.card(14.dp), Arrangement.spacedBy(8.dp)) { side(1, o); val k = kind; T(if (k == null || other == null) (if (o.isEmpty() || a.isEmpty()) "اختر الشخصيتين" else "وش تكون له؟") else if (k == RelKind.Other) label.ifEmpty { "علاقة أخرى" } else k.word(Relations.female(other, null)), body(15, Medium, if (k == null) l.ink2 else l.primary), Modifier.weight(1f).padding(top = 18.dp), 2, TextAlign.Center); side(0, a) }
            if (at < 2) { val q = Words.norm(name); val taken = if (at == 0) o else a; Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) { Field(name, { name = it }, "اسمها، أو اسم شخصية جديدة", Modifier.weight(1f), icon = Ic.Search, clear = true); if (q.isNotEmpty() && chars.none { Words.norm(it.name) == q }) JButton("أضفها", primary = true, small = true) { val b = Library.state.book(book)!!; val n = Notes.blank(NoteKind.Char, b).with("name" to name.trim()); Library.changeBook(book) { it.edit("chars" to it.raw.objs("chars") + n) }; choose(n.str("id")) } }
                Faces(chars.filter { it.id != taken && (q.isEmpty() || q in Words.norm(it.name + " " + it.alias)) }.map { it to "" }, 48, ::choose) }
            else { if (other != null && other.gender.isEmpty()) Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) { Plain(other.name, body(15), Modifier.weight(1f), 1); Seg(listOf("m" to "ذكر", "f" to "أنثى"), "", Modifier.width(170.dp)) { g -> Library.changeBook(book) { x -> x.edit("chars" to x.raw.objs("chars").map { if (it.str("id") == o) it.with("gender" to g) else it }) } } }
                for (g in 0..6) Column(verticalArrangement = Arrangement.spacedBy(8.dp)) { T(RelKind.groups[g], body(13.5, Semi, l.ink2)); FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) { for (k in RelKind.entries.filter { it.group == g }) Chip(if (k == RelKind.Other) "أكتبها بنفسي" else k.word(Relations.female(other, null)), kind == k) { kind = k; host.tick() } } }
                if (kind == RelKind.Other) Field(label, { label = it }, "مثل: خطيبته، رفيق السلاح"); if (ready) JButton("حفظ", Modifier.fillMaxWidth(), primary = true) { save() }; if (there() != null) JButton("احذف العلاقة", Modifier.fillMaxWidth(), danger = true, icon = Ic.Trash) { Kin.drop(book, a, o); close() } } } }
}
