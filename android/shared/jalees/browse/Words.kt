package jalees.browse

import jalees.base.*
import jalees.novels.*

object SearchWords {
    private val small = setOf("of", "the", "a", "an", "in", "on", "to", "and", "for", "at", "with")
    /** Other orders of an English name's words, for a site that matches them in order: «embers of the deep sea» → «deep sea embers»… (four at most). */
    fun rotations(q: String): List<String> { val w = q.lowercase().split(Regex("[^\\p{L}\\p{N}]+")).filter { it.isNotEmpty() && it !in small }; if (w.size < 2 || w.any { x -> x.any { it.code > 127 } }) return emptyList(); val out = (1 until w.size).map { (w.drop(it) + w.take(it)).joinToString(" ") }.toMutableList(); val j = w.joinToString(" "); if (j != q.lowercase()) out.add(0, j); return out.take(4) }
    fun arabic(s: String) = s.any { it.code in 0x600..0x6FF }
    fun fold(s: String) = Words.norm(s).split(Regex("[^\\p{L}\\p{N}]+")).filter { it.isNotEmpty() }.joinToString(" ")
    /** the closest names first: the name itself, then ones that start with it, hold it, hold all its words; the site's own order between equals */
    fun ranked(l: List<JObj>, q: String): List<JObj> { val want = fold(q); if (want.isEmpty()) return l; val w = want.split(" "); return l.sortedBy { val t = fold(it.str("title")); when { t == want -> 0; t.startsWith(want) -> 1; want in t -> 2; t.split(" ").toSet().containsAll(w) -> 3; else -> 4 } } }
}

/** His own order of the sites, and the ones he hid. */
object SiteOrder {
    private fun get(k: String) = (Json.parseOrNull(Db.get(k) ?: "") as? List<*>)?.mapNotNull { it as? String } ?: emptyList()
    var order: List<String> get() = get("browse.order"); set(v) = Db.set("browse.order", Json.write(v))
    var hidden: Set<String> get() = get("browse.hidden").toSet(); set(v) = Db.set("browse.hidden", Json.write(v.sorted()))
    /** the ones he never placed go after, as they came */
    fun arranged(l: List<Sources.Site>): List<Sources.Site> { val r = order.withIndex().associate { it.value to it.index }; return l.sortedBy { r[it.id] ?: Int.MAX_VALUE } }
    fun visible(l: List<Sources.Site>) = hidden.let { h -> arranged(l).filter { it.id !in h } }
    /** What «تصفّح» shows: his order when he set one; else the sites he reads from first, then Arabic ones, then English. */
    fun groups(l: List<Sources.Site>, novels: List<Novel>): List<Pair<String, List<Sources.Site>>> { val v = visible(l); if (order.isNotEmpty()) return if (v.isEmpty()) emptyList() else listOf("المواقع" to v); val n = novels.filter { it.book.isNotEmpty() }.groupingBy { it.source }.eachCount(); val (mine, rest) = v.partition { (n[it.id] ?: 0) > 0 }
        return listOf("مواقع تقرأ منها" to mine.sortedByDescending { n[it.id] }, "مواقع عربية" to rest.filter { it.lang != "en" }, "مواقع إنجليزية" to rest.filter { it.lang == "en" }).filter { it.second.isNotEmpty() } }
    /** the site's name without its tagline («Layl | روايات ويب…» → «Layl») */
    fun name(s: Sources.Site) = Novel.sites[s.id]?.takeIf { it != s.id } ?: s.name.ifEmpty { s.id }.split('|', '—', '–').first().trim()
}

/** What a site's list shows, narrowed: sites give these in each novel's line («مستمرة · 120 فصل · أكشن»), so that line is read. */
data class BrowseFilter(val status: String = "", val min: String = "", val max: String = "", val want: String = "", val skip: String = "", val rating: Double = 0.0) {
    val on get() = this != BrowseFilter()
    private fun words(s: String) = s.split(',', '،').map { Words.norm(it).trim() }.filter { it.isNotEmpty() }
    fun keeps(x: JObj): Boolean { if (!on) return true; val meta = x.str("meta"); val t = Words.norm(meta + " " + x.str("title") + " " + x.strs("genres").joinToString(" "))
        val re = mapOf("ongoing" to "مستمر|ongoing|جاري", "completed" to "مكتمل|منتهي|complete|finished", "paused" to "متوقف|hiatus|dropped|paused")[status]; if (re != null && !Regex(re).containsMatchIn(t)) return false
        if (min.isNotEmpty() || max.isNotEmpty()) { val c = x.optNum("chapters")?.toInt() ?: chapters(meta) ?: return false; min.toIntOrNull()?.let { if (c < it) return false }; max.toIntOrNull()?.let { if (c > it) return false } }
        if (words(want).any { it !in t } || words(skip).any { it in t }) return false; return rating <= 0 || (x.optNum("rating") ?: rating(meta) ?: return false) >= rating }
    companion object { fun chapters(m: String) = Regex("([0-9]+)\\s*(فصل|فصول|فصلا|chapters?|ch)", RegexOption.IGNORE_CASE).find(m)?.groupValues?.get(1)?.toIntOrNull(); fun rating(m: String) = Regex("★\\s*([0-9]+(\\.[0-9]+)?)").find(m)?.groupValues?.get(1)?.toDoubleOrNull()
        /** an English site's line in Jalees's words */
        fun inJalees(m: String): String { if (Lang.english || m.isEmpty()) return m; var x = m; for ((e, a) in listOf("Ongoing" to "مستمرة", "Completed" to "مكتملة", "Hiatus" to "متوقفة", "Dropped" to "متروكة")) x = x.replace(e, a, true); return jalees.base.Words.chapters(x) } }
}
