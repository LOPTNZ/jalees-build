package jalees.library

import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.unit.dp
import jalees.base.*
import jalees.data.*
import jalees.ui.*
import kotlinx.coroutines.*
import java.io.File
import java.util.Base64

/** «ملخص الكتاب»: everything kept from a book on dark pages in its own colour, as a PDF or as pictures (PDFSummary.swift; the page is the same). */
object Summary {
    val sections = listOf("review" to "المراجعة والتقييم", "quotes" to "الاقتباسات", "thoughts" to "الأفكار", "infos" to "المعلومات", "chars" to "الشخصيات", "words" to "الكلمات", "sess" to "الجلسات")
    private fun JObj.rated() = num("rating") > 0 || str("review").isNotEmpty()
    /** how many entries a section would hold */
    fun count(b: Book, k: String): Int = when (k) {
        "review" -> (if (b.rating > 0 || b.review.isNotEmpty() || b.moods.isNotEmpty() || b.pace.isNotEmpty()) 1 else 0) + b.raw.obj("volReviews").let { r -> r.keys.count { r.obj(it).rated() } } + b.history.count { it.rated() }
        "sess" -> Library.state.sessionsOf(b.id).size
        "chars" -> b.chars.size
        else -> NoteKind.entries.firstOrNull { it.listKey == k }?.let { b.items(it).size } ?: 0
    }
    private fun f(d: Double) = if (d == Math.rint(d)) "${d.toLong()}" else "$d"
    private fun hex(h: Double, s0: Double, l0: Double): String { val s = s0 / 100; val l = l0 / 100; val a = s * minOf(l, 1 - l); return "#" + listOf(0.0, 8.0, 4.0).joinToString("") { n -> val k = (n + h / 30) % 12; "%02x".format(java.util.Locale.US, Math.round((l - a * maxOf(-1.0, minOf(k - 3, 9 - k, 1.0))) * 255).toInt().coerceIn(0, 255)) } }
    fun hsl(b: Book): List<Double> = b.color ?: listOf(b.hue, 38.0, 32.0)
    /** the colour of the pages, edge to edge */
    fun ground(b: Book): String = hsl(b).let { (h, s) -> hex(h, Math.round(minOf(s, 55.0) * 0.6).toDouble(), 11.0) }
    fun fileName(b: Book) = ("ملخص {}".put(b.title.replace(Regex("[\\\\/:*?\"<>|]+"), " ").trim())).take(90)

    private fun esc(s: String) = s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\"", "&quot;").replace("'", "&#39;")
    private fun pic(id: String?): String = Library.imageBytes(id)?.let { d -> val kind = if (d.size > 12 && d[0] == 0x89.toByte()) "png" else if (d.size > 12 && d[8] == 'W'.code.toByte()) "webp" else "jpeg"; "data:image/$kind;base64," + Base64.getEncoder().encodeToString(d) } ?: ""
    private fun stars(r: Double) = "<span class=\"st\">${Words.starsOf5(r)}</span>"
    /** (already escaped) */
    private fun meta(vararg a: String) = a.filter { it.isNotEmpty() }.let { if (it.isEmpty()) "" else "<div class=\"mt\">${it.joinToString(" · ")}</div>" }
    private fun place(b: Book, x: Note) = x.nv?.str("label")?.takeIf { it.isNotEmpty() } ?: x.loc?.takeIf { it > 0 }?.let { (if (b.series) "م${x.vol + 1}".tr + " · " else "") + if (b.unit.time) Words.hm(it) else b.unit.abbr + " " + f(it) } ?: ""
    private fun inOrder(l: List<Note>) = l.sortedWith(compareBy({ maxOf(1, it.read) }, { it.vol }, { it.loc ?: 1e9 }, { it.at }))

    fun html(b: Book, sec: Set<String>): String {
        val (h, s0, cl) = hsl(b); val s = minOf(s0, 55.0); val u = b.unit; val st = Library.state; val ss = st.sessionsOf(b.id); val min = ss.sumOf { it.minutes }; val multi = b.history.isNotEmpty(); val end = b.status == Status.Done
        val acc = "hsl(${f(h)},${f((s + 10).coerceIn(30.0, 60.0))}%,77%)"; val bar = "hsl(${f(h)},${f(s.coerceIn(30.0, 55.0))}%,60%)"; val mute = "rgba(239,233,223,.58)"; val card = "rgba(255,255,255,.055)"; val line = "rgba(255,255,255,.09)"; val line2 = "rgba(255,255,255,.16)"; val hero = f(minOf(42.0, cl + 8)); val reem = "\"Reem Kufi\",sans-serif"; val keep = "break-inside:avoid;page-break-inside:avoid"
        // (the margins of every page are the table's head and foot: they come again on each, and the ground runs under them)
        val css = """*{box-sizing:border-box;-webkit-print-color-adjust:exact;print-color-adjust:exact}@page{size:A4;margin:0}html{background:${ground(b)}}
body{margin:0;font:400 12.5px/1.75 "IBM Plex Sans Arabic",sans-serif;color:#efe9df;-webkit-text-size-adjust:100%}.page{width:100%;border-collapse:collapse}.page>thead td,.page>tfoot td{height:40px;padding:0;border:0}.page>tbody>tr{break-inside:auto;page-break-inside:auto}.page>tbody>tr>td{padding:0 38px;border:0}
.hero{display:flex;gap:22px;align-items:flex-end;padding:22px;border-radius:20px;background:linear-gradient(150deg,hsla(${f(h)},${f(s)}%,$hero%,.95),hsla(${f(h)},${f(s)}%,$hero%,0) 78%)}
.cov{flex:none;width:118px;border-radius:5px;overflow:hidden;box-shadow:0 12px 28px rgba(0,0,0,.5);background:hsl(${f(h)},${f(s)}%,${f(cl)}%)}.cov img{display:block;width:100%}
.cov.ph{height:176px;display:flex;align-items:center;justify-content:center;padding:12px;text-align:center;font:600 15px/1.5 $reem}
.ht{flex:1;min-width:0}.kick{margin:0 0 2px;font-size:11px;color:$mute}h1{margin:0;font:700 27px/1.35 $reem;color:#fff}.by{margin:4px 0 0;font-size:13px;color:rgba(255,255,255,.8)}
.hero .st{display:block;margin-top:8px;font-size:17px;letter-spacing:2px}.chips{display:flex;flex-wrap:wrap;gap:6px;margin-top:10px}.chips span{padding:1px 10px;border-radius:99px;background:rgba(255,255,255,.12);font-size:10.5px}
.facts{display:grid;grid-template-columns:repeat(4,minmax(0,1fr));gap:8px;margin-top:16px}.fact{padding:9px 12px;border-radius:12px;background:$card;border:1px solid $line}.fact b{display:block;font:600 16px/1.35 $reem;color:$acc}.fact span{font-size:10px;color:$mute}
h2{display:flex;align-items:baseline;gap:8px;margin:28px 0 12px;padding-bottom:6px;border-bottom:1px solid $line2;font:700 18px/1.3 $reem;color:$acc;break-after:avoid;page-break-after:avoid}h2 small{font:500 11px "IBM Plex Sans Arabic",sans-serif;color:$mute}h3{margin:16px 0 6px;font:600 13.5px $reem;color:#fff;break-after:avoid;page-break-after:avoid}
.mt{margin-top:3px;font-size:10.5px;color:$mute}.st{color:#ffd36b;letter-spacing:1px}.moods{display:flex;flex-wrap:wrap;gap:6px;margin:0 0 10px}.moods span{padding:1px 10px;border-radius:99px;border:1px solid $line2;font-size:10.5px;color:rgba(239,233,223,.8)}
.rv{margin:0;font:400 15px/1.95 "Amiri",serif;white-space:pre-wrap}.blk{$keep;margin:0 0 12px;padding:10px 14px;border-radius:12px;background:$card}.blk .rv{font-size:14px}.qi{display:block;max-width:100%;max-height:300px;margin:2px 0 8px;border-radius:8px}
.q{$keep;margin:0 0 13px;padding:2px 0 2px;padding-inline-start:14px;border-inline-start:3px solid $bar}.q p{margin:0;font:400 15px/1.9 "Amiri",serif;color:#f6f1e8}
.th{$keep;margin:0 0 10px;padding:10px 14px;border-radius:12px;background:$card}.th p{margin:0;white-space:pre-wrap}.th .ps{margin-top:6px;padding-inline-start:10px;border-inline-start:2px solid $line2;font:400 13px/1.85 "Amiri",serif;color:rgba(239,233,223,.72)}
.chars{display:grid;grid-template-columns:repeat(2,minmax(0,1fr));gap:10px}.ch{$keep;display:flex;gap:10px;padding:10px 12px;border-radius:12px;background:$card;border:1px solid $line}.av{flex:none;width:38px;height:38px;border-radius:50%;display:flex;align-items:center;justify-content:center;overflow:hidden;font:600 16px $reem}.av img{width:100%;height:100%;object-fit:cover}
.ch>div{min-width:0}.ch b{font:600 13.5px/1.5 $reem;color:#fff}.ch p{margin:3px 0 0;font-size:11.5px;line-height:1.7}.ch p i{font-style:normal;color:$mute}
.list{width:100%;border-collapse:collapse;font-size:11.5px}.list th{text-align:start;font-weight:600;color:$acc;padding:6px 8px;border-bottom:1px solid $line2}.list td{padding:6px 8px;border-bottom:1px solid $line;vertical-align:top}.list tr{$keep}.w{font-weight:600;color:#fff}.ex{display:block;margin-top:2px;font:400 12.5px/1.7 "Amiri",serif;color:rgba(239,233,223,.7)}.num{font-variant-numeric:tabular-nums}
footer{margin-top:32px;padding-top:12px;border-top:1px solid $line;display:flex;justify-content:space-between;align-items:baseline;gap:12px;font-size:10.5px;color:$mute;break-inside:avoid;break-before:avoid;page-break-before:avoid}h1,.by,.ch b,.ch p{text-align:${if (Lang.english) "left" else "right"}}footer b{font:700 14px $reem;color:$acc}footer i{font:400 12.5px "Amiri",serif;font-style:normal;color:rgba(239,233,223,.75)}"""
        val o = StringBuilder(); fun p(cls: String, t: String): String { return if (t.isEmpty()) "" else "<p${if (cls.isEmpty()) "" else " class=\"$cls\""} dir=\"auto\">${esc(t)}</p>" }; fun head(t: String, n: Int) { o.append("<h2>${esc(t.label)}<small>$n</small></h2>") }

        val by = listOf(b.author, if (b.translated && b.translator.isNotEmpty()) "ترجمة {}".put(b.translator) else "", if (b.isAudio && b.narrator.isNotEmpty()) "بصوت {}".put(b.narrator) else "").filter { it.isNotEmpty() }
        val chips = listOf(b.status.label.label, b.format.label.label + if (b.series) " · " + Words.cnt(b.volumes.size, Words.vols) else "") + b.genres.take(4) + if (multi) listOf("قرأته {}".put(Words.cnt(b.history.size + (if (end) 1 else 0), Words.times))) else emptyList()
        val cover = pic(b.cover); o.append("<header class=\"hero\">").append(if (cover.isEmpty()) "<div class=\"cov ph\">${esc(b.title)}</div>" else "<div class=\"cov\"><img src=\"$cover\" alt=\"\"></div>").append("<div class=\"ht\"><p class=\"kick\">${"ملخص قراءة".label}</p><h1 dir=\"auto\">${esc(b.title)}</h1>").append(p("by", by.joinToString(" · "))).append(if (b.rating > 0) stars(b.rating) else "").append("<div class=\"chips\">${chips.joinToString("") { "<span>${esc(it)}</span>" }}</div></div></header>")

        val a = b.start?.takeIf { it > 0 }; val z = b.finish?.takeIf { it > 0 }; val sp = st.speed(ss, u); val quotes = b.items(NoteKind.Quote)
        val facts = listOfNotNull(a?.let { Words.date(it, true) to "بدأت" }, z?.let { Words.date(it, true) to "أنهيت" }, if (a != null && z != null) Words.cnt(maxOf(1, Math.round((z - a) / 86_400_000).toInt()), Words.days) to "مدة القراءة" else if (b.status == Status.Reading) b.pct?.let { Words.pct(it) to "وصلت" } else null,
            b.sumTotal.takeIf { it > 0 }?.let { if (u.time) Words.fmtMin(it) to "مدة الكتاب" else Words.n0(it) to u.plu }, if (min > 0) Words.fmtMin(min) to b.verbs.time else null, if (ss.isNotEmpty()) "${ss.size}" to "الجلسات" else null, if (sp != null && !u.time) Words.n0(sp) to (if (Lang.english) u.pl + " an hour" else u.pl + " في الساعة") else null, if (quotes.isNotEmpty()) "${quotes.size}" to "الاقتباسات" else null)
        if (facts.isNotEmpty()) o.append("<div class=\"facts\">${facts.take(8).joinToString("") { (v, k) -> "<div class=\"fact\"><b class=\"num\">${esc(v)}</b><span>${esc(k.label)}</span></div>" }}</div>")

        if ("review" in sec && count(b, "review") > 0) { val pace = mapOf("slow" to "بطيء", "mid" to "متوسط", "fast" to "سريع")[b.pace]; o.append("<h2>${"المراجعة".label}${if (multi) "<small>${esc("القراءة {}".put(Words.ord(b.readNo)))}</small>" else ""}</h2>")
            if (b.moods.isNotEmpty() || pace != null) o.append("<div class=\"moods\">${(b.moods.map { it.label } + listOfNotNull(pace?.let { "الإيقاع: {}".put(it.tr) })).joinToString("") { "<span>${esc(it)}</span>" }}</div>")
            if (b.review.isNotEmpty()) o.append(p("rv", b.review)) else if (b.rating > 0) o.append("<p class=\"mt\">${stars(b.rating)}</p>")
            val vols = b.volumes.withIndex().filter { (_, v) -> b.raw.obj("volReviews").obj(v.id).rated() }; if (vols.isNotEmpty()) { o.append("<h3>${"مراجعات المجلدات".label}</h3>"); for ((i, v) in vols) { val r = b.raw.obj("volReviews").obj(v.id); o.append("<div class=\"blk\"><h3 style=\"margin-top:0\">${"المجلد {}".put("${i + 1}")}${if (v.title.isEmpty()) "" else " · " + esc(v.title)}${if (r.num("rating") > 0) " " + stars(r.num("rating")) else ""}</h3>${p("rv", r.str("review"))}</div>") } }
            val old = b.history.filter { it.rated() }; if (old.isNotEmpty()) { o.append("<h3>${"القراءات السابقة".label}</h3>"); for (x in old) { val from = x.optNum("start")?.takeIf { it > 0 }; val to = x.optNum("finish")?.takeIf { it > 0 }; o.append("<div class=\"blk\"><h3 style=\"margin-top:0\">${esc("القراءة {}".put(Words.ord(maxOf(1, x.int("n")))).label)}${if (x.num("rating") > 0) " " + stars(x.num("rating")) else ""}</h3>${meta(listOfNotNull(from, to).joinToString(if (Lang.english) " – " else " ← ") { Words.date(it, true) })}${p("rv", x.str("review"))}</div>") } } }
        if ("quotes" in sec && quotes.isNotEmpty()) { head("الاقتباسات", quotes.size); for (x in inOrder(quotes)) { val who = jalees.app.Cards.speaker(b, x); val im = pic(x.img); o.append("<div class=\"q\">${if (im.isEmpty()) "" else "<img class=\"qi\" src=\"$im\" alt=\"\">"}${p("", if (x.text.isEmpty() || x.img != null) x.text else "«${x.text}»")}${meta(if (x.fav) "<span class=\"st\">★</span>" else "", if (who.isEmpty()) "" else "— " + esc(who), esc(place(b, x)), if (multi) esc("القراءة {}".put(Words.ord(x.read))) else "")}</div>") } }
        val th = b.items(NoteKind.Thought); if ("thoughts" in sec && th.isNotEmpty()) { head("أفكاري", th.size); for (x in inOrder(th)) o.append("<div class=\"th\">${p("", x.text)}${p("ps", x.passage)}${meta(esc(place(b, x)), Words.date(x.at, true))}</div>") }
        val inf = b.items(NoteKind.Info); if ("infos" in sec && inf.isNotEmpty()) { head("المعلومات", inf.size); for (x in inOrder(inf)) o.append("<div class=\"th\">${p("", x.text)}${p("ps", x.passage)}${meta(esc(InfoType.of(x.raw.str("type")).label.label), esc(place(b, x)))}</div>") }
        if ("chars" in sec && b.chars.isNotEmpty()) { head("الشخصيات", b.chars.size); o.append("<div class=\"chars\">")
            for (c in b.chars.sortedWith(compareBy({ when (it.role) { "main" -> 0; "secondary" -> 1; else -> 2 } }, { it.at }))) { val name = c.name.ifEmpty { "?" }; val hue = name.fold(0) { k, x -> (k * 31 + x.code) % 360 }; val im = pic(c.photo); fun ln(k: String, t: String): String { return if (t.isBlank()) "" else "<p dir=\"auto\">${if (k.isEmpty()) "" else "<i>${esc(k)}: </i>"}${esc(t)}</p>" }
                val rel = Relations.of(c, b.chars).mapNotNull { r -> b.chars.firstOrNull { it.id == r.to }?.let { to -> listOf(if (r.kind == RelKind.Other) r.label else r.kind.word(Relations.female(to, r.female)).tr, if (Lang.english) to.name.iso else to.name).filter { it.isNotEmpty() }.joinToString(if (Lang.english) ": " else " ") } }.joinToString(if (Lang.english) ", " else "، ")
                o.append("<div class=\"ch\"><span class=\"av\" style=\"background:hsl($hue,32%,27%);color:hsl($hue,60%,84%)\">${if (im.isEmpty()) esc(name.trim().take(1)) else "<img src=\"$im\" alt=\"\">"}</span><div><b dir=\"auto\">${esc(c.name)}</b>${meta(esc(c.alias), when (c.role) { "main" -> "رئيسية".label; "secondary" -> "ثانوية".label; else -> "" }, c.raw.str("age").let { if (it.isEmpty()) "" else esc("العمر: {}".put(it)) })}${ln("", c.desc)}${listOf("appearance" to "الشكل", "traits" to "الصفات", "flaws" to "العيوب", "death" to "الموت").joinToString("") { (k, t) -> ln(t.label, c.raw.str(k)) }}${c.custom.filter { it.str("k").isNotEmpty() }.joinToString("") { ln(it.str("k"), it.str("v")) }}${ln("العلاقات".label, rel)}</div></div>") }; o.append("</div>") }
        val ws = b.items(NoteKind.Word); if ("words" in sec && ws.isNotEmpty()) { head("الكلمات", ws.size); o.append("<table class=\"list\"><thead><tr><th style=\"width:28%\">${"الكلمة".label}</th><th>${"المعنى".label}</th><th style=\"width:18%\">${"الموضع".label}</th></tr></thead><tbody>")
            for (w in inOrder(ws)) { val lg = w.raw.str("lang"); val ex = w.raw.str("ex"); o.append("<tr><td><span class=\"w\" dir=\"auto\">${esc(w.word)}</span>${langs.firstOrNull { it.first == lg && lg != "ar" }?.let { "<div class=\"mt\">${it.second.label}</div>" } ?: ""}</td><td>${esc(listOf(w.raw.str("tr"), w.meaning).filter { it.isNotEmpty() }.joinToString(" — "))}${if (ex.isEmpty()) "" else "<span class=\"ex\" dir=\"auto\">${esc(ex)}</span>"}</td><td class=\"num\">${esc(place(b, w))}</td></tr>") }; o.append("</tbody></table>") }
        if ("sess" in sec && ss.isNotEmpty()) { head("الجلسات", ss.size); o.append("<table class=\"list\"><thead><tr><th>${"التاريخ".label}</th>${if (multi) "<th>${"القراءة".label}</th>" else ""}<th>${"المدة".label}</th><th>${"الإنجاز".label}</th></tr></thead><tbody>"); for (x in ss.sortedBy { it.start }) o.append("<tr><td>${Words.date(x.start, true)}</td>${if (multi) "<td>${Words.ord(x.read)}</td>" else ""}<td class=\"num\">${Words.fmtMin(x.minutes)}</td><td class=\"num\">${(Measure.entries.firstOrNull { it.key == x.unit } ?: Measure.Page).let { if (it.time) Words.fmtMin(x.units) else Words.cnt(x.units, it.forms) }}</td></tr>"); o.append("</tbody></table>") }
        o.append("<footer><span><b>${"جَليس".tr}</b> · <i>وخيرُ جليسٍ في الزمانِ كتابُ</i></span><span>${Words.date(now(), true)}</span></footer>")
        return "<!doctype html><html lang=\"${if (Lang.english) "en" else "ar"}\" dir=\"${if (Lang.english) "ltr" else "rtl"}\"><head><meta charset=\"utf-8\"><meta name=\"viewport\" content=\"width=595\"><title>${esc(b.title)}</title><link rel=\"stylesheet\" href=\"fonts/fonts.css\"><style>$css</style></head><body><table class=\"page\"><thead><tr><td></td></tr></thead><tfoot><tr><td></td></tr></tfoot><tbody><tr><td>$o</td></tr></tbody></table></body></html>"
    }

    fun ask(id: String) = Over.sheet(tall = true) { Sheet(id, it) }
    @Composable private fun Sheet(id: String, close: () -> kotlin.Unit) { val b = Library.state.book(id) ?: return; val touched = remember { mutableStateMapOf<String, Boolean>() }; var busy by remember { mutableStateOf(false) }; val kind = Library.state.settings.raw.str("summary", "pdf"); val l = L
        fun on(k: String): Boolean { return count(b, k) > 0 && (touched[k] ?: (k != "sess")) }; val sel = sections.map { it.first }.filter(::on).toSet(); var page by remember { mutableStateOf("") }; var tall by remember { mutableStateOf(842f) }
        LaunchedEffect(sel, b) { delay(120); page = withContext(Dispatchers.Default) { html(b, sel) } }
        fun make() { busy = true; ui.launch { try { val dir = File(host.cache, "share/summary").apply { deleteRecursively(); mkdirs() }; val made = File(dir, if (kind == "pdf") fileName(b) + ".pdf" else "summary.pdf"); val text = withContext(Dispatchers.Default) { html(b, sel) }; if (!host.print(text, made)) { Toasts.shared.say("تعذّر إنشاء الملف"); return@launch }
                if (kind == "pdf") host.shareFile(made, "application/pdf") else { val files = withContext(Dispatchers.IO) { host.pdf("file://" + made.absolutePath)?.let { p -> try { (0 until p.count).mapNotNull { i -> p.draw(i, 1080)?.let(host::jpeg)?.let { d -> File(dir, fileName(b) + (if (p.count == 1) "" else " ${i + 1}") + ".jpg").apply { writeBytes(d) } } } } finally { p.close() } } ?: emptyList() }; if (files.isEmpty()) Toasts.shared.say("تعذّر إنشاء الصور") else host.shareFiles(files, "image/jpeg") } } finally { busy = false } } }
        SheetPage("ملخص الكتاب", close) { Hint("ملخص مرتب فيه كل اللي كتبته عن {}، بألوان الكتاب. اختر وش يدخل فيه، وكيف تحفظه.".put(b.title.iso)); Seg(listOf("pdf" to "ملف PDF", "image" to "صور"), kind) { Library.set("summary" to it) }
            Hint(if (kind == "pdf") "صفحات A4 في ملف واحد، للطباعة أو كيندل." else "كل صفحة صورة بعرض 1080، تنحفظ في الصور أو تنرسل.")
            Group { sections.forEachIndexed { i, (k, t) -> val n = count(b, k); if (n == 0) Cell(last = i == sections.size - 1) { RowTitle(t, "ما فيه شي بعد", Modifier.weight(1f)) } else ToggleRow(t, on(k), if (k == "review") (if (b.history.isEmpty()) "مراجعتك وتقييمك" else "مراجعتك وتقييمك مع القراءات السابقة") else "{} في الملف".put("$n"), last = i == sections.size - 1) { touched[k] = it } } }
            JButton(if (busy) "جاري التجهيز…" else if (kind == "pdf") "أنشئ ملف PDF" else "أنشئ الصور", Modifier.fillMaxWidth(), primary = true, icon = Ic.File, on = !busy) { make() }
            T("معاينة", display(16), Modifier.semantics { heading() }); BoxWithConstraints(Modifier.fillMaxWidth().clip(Corner.tile).border(1.dp, l.line, Corner.tile)) { val k = maxWidth.value / 595f; if (page.isNotEmpty()) host.Html(page, k, Modifier.fillMaxWidth().height((tall * k).dp)) { tall = it } } } }
}
