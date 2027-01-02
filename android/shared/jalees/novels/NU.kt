package jalees.novels

import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import jalees.base.*
import jalees.library.*
import jalees.ui.*
import kotlinx.coroutines.CancellationException

/** What NovelUpdates says about a novel, kept with it («nu.<its id>», as on the iPhone). It asks that a person is looking before it shows a page, so its page is opened in Jalees's own browser, where he answers that himself (NovelUpdates.swift). */
object NU {
    data class Info(val raw: JObj) { val url get() = raw.str("url"); val title get() = raw.str("title"); val names get() = raw.strs("names"); val rating get() = raw.optNum("rating"); val votes get() = raw.int("votes") }
    private var turn by mutableIntStateOf(0)
    fun get(n: Int): Info? { turn; return Db.get("nu.$n")?.let(Json::obj)?.let(::Info) }
    fun save(n: Int, i: Info?) { Db.set("nu.$n", i?.let { Json.write(it.raw.with("fetched" to secs())) }); turn++ }
    /** letters and digits only: «Reverend Insanity» = «reverend-insanity» */
    fun key(s: String) = s.lowercase().filter { it.isLetterOrDigit() }
    fun one(d: Double) = "%.1f".format(java.util.Locale.US, d)
    /** The novel's English name, from its own site's page; kept once found. */
    suspend fun english(n: Novel): String? { Db.get("nu.alt.${n.id}")?.ifEmpty { null }?.let { return it }; if (!n.fromSite) return null; val alt = try { Sources.obj(n.source, "series", Fetcher.html(n.url), n.url).str("alt") } catch (e: CancellationException) { throw e } catch (_: Exception) { return null }
        // «Reverend Insanity | Master of GU»: the first of its names
        val a = alt.split('|', '/', '،', ',').first { true }.trim(); if (!Regex("[A-Za-z]{2}").containsMatchIn(a)) return null; Db.set("nu.alt.${n.id}", a); return a }
    /** the phone's page on it */
    var browser: ((Novel, (Info) -> Unit) -> Unit)? = null

    private val genres = mapOf("Action" to "أكشن", "Adult" to "للكبار", "Adventure" to "مغامرة", "Comedy" to "كوميديا", "Drama" to "دراما", "Ecchi" to "إيتشي", "Fantasy" to "فانتازيا", "Gender Bender" to "تبدّل الجنس", "Harem" to "حريم", "Historical" to "تاريخية", "Horror" to "رعب", "Josei" to "جوسي", "Martial Arts" to "فنون قتالية", "Mature" to "ناضجة", "Mecha" to "ميكا", "Mystery" to "غموض", "Psychological" to "نفسية", "Romance" to "رومانسية", "School Life" to "حياة مدرسية", "Sci-fi" to "خيال علمي", "Seinen" to "سينين", "Shoujo" to "شوجو", "Shoujo Ai" to "شوجو آي", "Shounen" to "شونين", "Shounen Ai" to "شونين آي", "Slice of Life" to "حياة يومية", "Smut" to "للكبار", "Sports" to "رياضة", "Supernatural" to "خارقة للطبيعة", "Tragedy" to "مأساة", "Wuxia" to "ووشيا", "Xianxia" to "شيانشيا", "Xuanhuan" to "شوانهوان", "Yaoi" to "ياوي", "Yuri" to "يوري")
    private val types = mapOf("Web Novel" to "رواية ويب", "Light Novel" to "رواية خفيفة", "Published Novel" to "رواية منشورة")
    private val tongues = mapOf("Chinese" to "الصينية", "Korean" to "الكورية", "Japanese" to "اليابانية", "English" to "الإنجليزية", "Vietnamese" to "الفيتنامية", "Thai" to "التايلندية", "Indonesian" to "الإندونيسية", "Filipino" to "الفلبينية", "Malaysian" to "الماليزية", "Spanish" to "الإسبانية")
    private val notes = mapOf("prequel" to "قبلها", "sequel" to "بعدها", "side story" to "قصة جانبية", "spin-off" to "متفرّعة منها", "spin off" to "متفرّعة منها", "alternate setting" to "عالم بديل", "same franchise" to "نفس السلسلة", "original work" to "الأصل")
    /** in English its own words stay as they are */
    private fun say(m: Map<String, String>, s: String) = if (Lang.english) s else m[s] ?: s
    private fun yes(s: String) = if (Lang.english) s else if (s.startsWith("yes", true)) "نعم" else if (s.startsWith("no", true)) "لا" else s
    /** «2334 Chapters (Completed)» → «2334 فصلًا (مكتملة)» */
    fun status(s: String): String { if (Lang.english) return s; var t = Words.chapters(s); for ((a, b) in listOf("Chapters" to "فصل", "Chapter" to "فصل", "Volumes" to "مجلد", "Volume" to "مجلد", "Side Stories" to "قصة جانبية", "Completed" to "مكتملة", "Complete" to "مكتملة", "Ongoing" to "مستمرة", "Hiatus" to "متوقفة مؤقتًا", "Dropped" to "متروكة")) t = t.replace(a, b); return t }

    @Composable fun Section(n: Novel) { val l = L; val i = get(n.id); fun fetch() { browser?.invoke(n) { save(n.id, it); Toasts.shared.say("انحفظت معلومات NovelUpdates") } }; var long by remember { mutableStateOf(false) }; var all by remember { mutableStateOf(false) }
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) { T("من NovelUpdates", display(20), Modifier.weight(1f)); if (i != null) MenuOf({ listOf(Pick("حدّث المعلومات", icon = Ic.Refresh) { fetch() }, Pick("صفحتها في NovelUpdates", icon = Ic.Compass) { host.site(i.url) }, Rule, Pick("شيل المعلومات", icon = Ic.Trash, danger = true) { Over.ask("تشيل معلومات NovelUpdates من الرواية؟", null, "شيلها") { save(n.id, null) } }) }) { open -> RoundButton(Ic.More, "خيارات معلومات NovelUpdates", size = 36, run = open) } }
            if (i == null) Column(Modifier.card(), Arrangement.spacedBy(10.dp)) { Hint("تقييمها عند القرّاء، اسمها الأصلي، حالتها في بلدها، وسومها، والروايات اللي تشبهها: يجيبها جليس من NovelUpdates ويحفظها هنا."); JButton("جيب معلوماتها", Modifier.fillMaxWidth(), icon = Ic.Import) { fetch() } }
            else { val r = i.raw; Column(verticalArrangement = Arrangement.spacedBy(4.dp)) { Plain(i.title, body(17, Semi)); i.names.filter { key(it) != key(i.title) }.take(6).takeIf { it.isNotEmpty() }?.let { Plain(it.joinToString(" · "), body(13, color = l.ink2)) } }
                i.rating?.let { s -> Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) { Icon(Ic.Star, 18, hex("e8a92c")); Plain(one(s), body(17, Semi), lines = 1); T("من {}".put(Json.num(r.num("ratingMax", 5.0))) + if (i.votes > 0) " · " + "{} تقييم".put(Words.n0(i.votes.toDouble())) else "", body(13, color = l.ink2), lines = 1) }; if (r.int("readers") > 0) Hint("في قوائم قراءة {} قارئ".put(Words.n0(r.num("readers")))) }
                val rows = listOf("النوع" to say(types, r.str("type")), "لغتها الأصلية" to say(tongues, r.str("lang")), "المؤلف" to r.strs("authors").joinToString("، "), "سنة صدورها" to r.str("year"), "في بلدها" to status(r.str("status")), "مترجمة للإنجليزي كاملة" to yes(r.str("translated")), "مرخّصة بالإنجليزي" to yes(r.str("licensed")), "الناشر الأصلي" to r.strs("publisher").joinToString("، ")).filter { it.second.isNotEmpty() }
                if (rows.isNotEmpty()) Group { rows.forEachIndexed { k, (a, b) -> Cell(last = k == rows.size - 1) { T(a, body(14.5, color = l.ink2), Modifier.weight(1f)); Plain(b, body(14.5, Medium), Modifier.weight(1.3f), 3) } } }
                r.strs("genres").takeIf { it.isNotEmpty() }?.let { g -> FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) { for (x in g) Meta(say(genres, x)) } }
                r.strs("tags").takeIf { it.isNotEmpty() }?.let { g -> T("الوسوم", body(14, Semi)); CompositionLocalProvider(androidx.compose.ui.platform.LocalLayoutDirection provides androidx.compose.ui.unit.LayoutDirection.Ltr) { FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) { for (x in if (all) g else g.take(12)) Meta(x) } }; if (g.size > 12) T(if (all) "أقل" else "كل الوسوم (${g.size})", body(13, Medium, l.primary), Modifier.press { all = !all }.padding(vertical = 4.dp)) }
                r.str("desc").takeIf { it.isNotEmpty() }?.let { d -> T("وصفها في NovelUpdates", body(14, Semi)); Plain(d, body(15, color = l.ink2), Modifier.fillMaxWidth(), if (long) Int.MAX_VALUE else 5, androidx.compose.ui.text.style.TextAlign.Left, line = 1.55f); T(if (long) "أقل" else "اقرأ كله", body(13, Medium, l.primary), Modifier.press { long = !long }.padding(vertical = 4.dp)) }
                for ((t, k) in listOf("ضمن سلسلتها" to "related", "روايات تشبهها" to "recs")) r.objs(k).take(8).takeIf { it.isNotEmpty() }?.let { g -> T(t, body(14, Semi)); Group { g.forEachIndexed { x, o -> Cell(last = x == g.size - 1, m = Modifier.pressRow { host.site(o.str("url")) }) { Plain(o.str("title"), body(14.5), Modifier.weight(1f), 2); if (o.str("note").isNotEmpty()) Plain(say(notes, o.str("note").lowercase()), body(13, color = l.ink2), lines = 1); Icon(forward, 16, l.ink2) } } } }
                Hint("حُدّثت {}".put(Words.date(r.num("fetched") * 1000, true))) } } }
}
