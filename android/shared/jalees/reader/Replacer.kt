package jalees.reader

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import jalees.base.*
import jalees.novels.Db
import jalees.novels.Text
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** A word he wants changed everywhere, written loosely (hamza, alef, ى/ي, ة/ه and diacritics don't matter); with its forms if asked, and more words of its family that each become their own (إله ← رب، آلهة ← أرباب), all in one rule (ReaderSettings.swift). */
data class ReplaceRule(val id: String = uid(), val from: String = "", val to: String = "", val forms: Boolean = true, val on: Boolean = true, /** the rules after it change its result too */ val chain: Boolean = true, val more: List<Form> = emptyList()) {
    data class Form(val id: String = uid(), val from: String = "", /** "": the rule's own word */ val to: String = "")
    constructor(o: JObj) : this(o.str("id").ifEmpty { uid() }, o.str("from"), o.str("to"), o.bool("forms", true), o.bool("on", true), o.bool("chain", true), o.objs("more").map { Form(it.str("id").ifEmpty { uid() }, it.str("from"), it.str("to")) })
    val json get() = jobj("id" to id, "from" to from, "to" to to, "forms" to forms, "on" to on, "chain" to chain, "more" to more.map { jobj("id" to it.id, "from" to it.from, "to" to it.to) })
    val pairs get() = listOf(from.trim() to to) + more.map { it.from.trim() to it.to.ifEmpty { to } }
}

object Replacer {
    /** turns when a rule changes: the open chapter is shown again, in place */
    var turn by mutableIntStateOf(0); private set
    /** [scope]: a novel's id, or «all» */
    fun rules(scope: String): List<ReplaceRule> = (Json.parseOrNull(Db.get("replace.$scope") ?: "") as? List<*>)?.mapNotNull { @Suppress("UNCHECKED_CAST") (it as? JObj)?.let(::ReplaceRule) } ?: emptyList()
    fun save(l: List<ReplaceRule>, scope: String) { val keep = l.filter { it.from.isNotBlank() }; if (keep == rules(scope)) return; Db.set("replace.$scope", if (keep.isEmpty()) null else Json.write(keep.map { it.json })); forget(); turn++ }
    fun forget() = synchronized(cache) { cache.clear() }

    private fun mark(c: Char) = c in '\u064B'..'\u065F' || c == '\u0670' || c == '\u0640'
    /** without diacritics and tatweel */
    fun bare(w: String) = w.filterNot(::mark)
    private fun same(c: Char) = when (c) { 'ا', 'أ', 'إ', 'آ', 'ٱ' -> "[اأإآٱ]"; 'ي', 'ى', 'ئ' -> "[يىئ]"; 'ه', 'ة' -> "[هة]"; 'و', 'ؤ' -> "[وؤ]"; 'ء' -> "[ءأإؤئ]"; else -> Regex.escape("$c") }
    /** the word as a pattern: each letter in its loose class, diacritics allowed between letters */
    fun loose(w: String) = bare(w).map { same(it) + "[\\u064B-\\u065F\\u0670\\u0640]*" }.joinToString("")
    /** to compare words by: no diacritics, one alef, one ya, ه for ة */
    fun plain(w: String) = bare(w).map { when (it) { 'أ', 'إ', 'آ', 'ٱ' -> 'ا'; 'ى', 'ئ' -> 'ي'; 'ة' -> 'ه'; 'ؤ' -> 'و'; else -> it } }.joinToString("")
    /** a letter of a word (never Arabic punctuation) */
    const val LETTERS = "\\u0610-\\u061A\\u0620-\\u0669\\u066E-\\u06D3\\u06D5-\\u06DC\\u06DF-\\u06E8\\u06EA-\\u06FF\\u0750-\\u077FA-Za-z"
    private const val BEFORE = "((?:[وف])?(?:[بكل])?(?:ال|لل)?)"; private const val AFTER = "((?:ه|ها|هم|هما|هن|ي|ك|كم|كن|كما|نا|ة|ه|ات|ون|ين|ان|تان|تين|ية|يه|يات|يون|يين)?)"
    private fun regex(w: String, forms: Boolean): Regex? { val c = loose(w); if (c.isEmpty()) return null; return Regex("(?<![$LETTERS])" + (if (forms) BEFORE + c + AFTER else "()$c()") + "(?![$LETTERS])", RegexOption.IGNORE_CASE) }

    private class Made(val rules: List<Pair<Regex, String>>, val keep: List<String>)
    private val cache = HashMap<Int, Made>()
    /** a mark no rule matches, standing for the n-th result that is to stay as it is */
    private fun mark(n: Int) = "\uE0B0${(0xE100 + n).toChar()}\uE0B1"
    private fun made(n: Int): Made = synchronized(cache) { cache.getOrPut(n) { val keep = ArrayList<String>()
        // longer words first, so «الإلهية» is not caught as «الإله» + «ية» by a shorter rule
        Made((rules("$n") + rules("all")).filter { it.on }.flatMap { r -> r.pairs.map { it to r } }.filter { it.first.first.isNotEmpty() }.sortedByDescending { plain(it.first.first).length }.mapNotNull { (p, r) -> val re = regex(p.first, r.forms) ?: return@mapNotNull null; if (!r.chain && keep.size < 3800) { keep.add(p.second); re to "$1" + mark(keep.size - 1) + "$2" } else re to "$1" + Regex.escapeReplacement(p.second) + "$2" }, keep) } }
    /** the novel's rules first, then the ones for every novel; pictures are not words */
    fun apply(l: List<String>, novel: Int): List<String> { val m = made(novel); if (m.rules.isEmpty()) return l; return l.map { p -> if (p.startsWith("\uFFFC") && !p.startsWith(Text.NOTES)) return@map p; var s = p; for ((re, t) in m.rules) s = re.replace(s, t); if (m.keep.isNotEmpty() && '\uE0B0' in s) m.keep.forEachIndexed { i, w -> s = s.replace(mark(i), w) }; s } }
    fun apply(s: String, novel: Int) = apply(listOf(s), novel)[0]

    /** Words of the novel's saved chapters that look like this one's family (its letters in order, and a few more) and its endings don't already catch: «اله» finds آلهة، ألوهية; the most often first. */
    suspend fun family(word: String, novel: Int, skip: Set<String>): List<Pair<String, Int>> { val base = plain(word.trim()); if (base.length < 2) return emptyList(); val no = skip.map(::plain).toSet()
        return withContext(Dispatchers.Default) { val count = HashMap<String, Int>(); val shown = HashMap<String, String>(); val covered = regex(word, true)
            for (r in Db.query("SELECT t.paras FROM texts t JOIN chapters c ON c.id=t.chapter WHERE c.novel=? ORDER BY c.idx DESC LIMIT 400", novel)) for (w in r.str("paras").split(Regex("[^\\p{L}\\u064B-\\u065F\\u0670\\u0640]+"))) { if (w.isEmpty()) continue; val p = plain(w); if (p.length < base.length || p.length > base.length + 6 || p == base || covered?.containsMatchIn(w) == true) continue; val s = strip(p); if (s == base || s in no || !inOrder(base, s)) continue; count.merge(s, 1, Int::plus); shown.putIfAbsent(s, bare(w)) }
            count.entries.sortedByDescending { it.value }.take(30).map { (shown[it.key] ?: it.key) to it.value } } }
    /** without و ف, ب ك ل and ال at its front */
    private fun strip(w: String): String { var s = w; if (s.length > 3 && s[0] in "وف") s = s.drop(1); if (s.length > 3 && s[0] in "بكل") s = s.drop(1); if (s.length > 4 && (s.startsWith("ال") || s.startsWith("لل"))) s = s.drop(2); return s }
    private fun inOrder(b: String, w: String): Boolean { var i = 0; var first = -1; var last = -1; w.forEachIndexed { j, c -> if (i < b.length && c == b[i]) { if (first < 0) first = j; last = j; i++ } }; return i == b.length && last - first + 1 - b.length <= 2 }
}

/** Where a character is first named: the earliest chapter whose text has the name as a word, also after و ف ب ل ك (Novels.firstMention). */
object Mentions {
    /** plain, every kind of space one space, a page's invisible marks gone */
    fun text(s: String) = Replacer.plain(s).filterNot { it in '\u200B'..'\u200F' || it in '\u2066'..'\u2069' || it == '\u061C' || it == '\uFEFF' || it == '\u2060' }.replace(Regex("[\\s\\u00A0\\u202F\\u2007\\u2009\\u200A]+"), " ")
    fun pattern(names: List<String>): Regex? { val k = names.map { text(it).trim() }.filter { it.length > 1 }.sortedByDescending { it.length }; return if (k.isEmpty()) null else Regex("(^|[^${Replacer.LETTERS}])[وفبلك]?(?:${k.joinToString("|", transform = Regex::escape)})(?=$|[^${Replacer.LETTERS}])") }
    /** [sure]: every chapter before it was read; [server]: from his server's archive */
    class Found(val num: Int, val sure: Boolean, val server: Boolean) { val from get() = if (server) (if (sure) "من أرشيف سيرفرك" else "من أرشيف سيرفرك، وفيه فصول قبله ناقصة") else if (sure) "" else "من الفصول اللي على جوالك" }
    suspend fun first(novel: Int, names: List<String>): Found? {
        var k = names.map { it.replace("ـ", "").trim() }.filter { it.length > 1 }; val n = jalees.novels.Novels.novel(novel); if (k.isEmpty() || n == null) return null
        // (words his rules turn into the name count too)
        for (r in Replacer.rules("$novel") + Replacer.rules("all")) if (r.from.isNotEmpty() && k.any { it in r.to }) k = k + r.from
        val re = pattern(k) ?: return null; fun num(r: JObj) = r.str("num").toIntOrNull() ?: (r.int("idx") + 1)
        val here: Triple<Int, Int, Boolean>? = withContext(Dispatchers.IO) { if (n.source == "epub") Db.query("SELECT idx, num, url FROM chapters WHERE novel=? ORDER BY idx", novel).firstOrNull { re.containsMatchIn(text(jalees.novels.Epub.plain(it.str("url")))) }?.let { Triple(it.int("idx"), num(it), true) } else { var at = 0; var got: Triple<Int, Int, Boolean>? = null
            while (got == null) { val p = Db.query("SELECT c.idx, c.num, t.paras FROM chapters c JOIN texts t ON t.chapter=c.id WHERE c.novel=? ORDER BY c.idx LIMIT 100 OFFSET ?", novel, at); if (p.isEmpty()) break; p.firstOrNull { re.containsMatchIn(text(it.str("paras"))) }?.let { r -> got = Triple(r.int("idx"), num(r), Db.count("SELECT COUNT(*) FROM chapters c WHERE c.novel=? AND c.idx<? AND NOT EXISTS (SELECT 1 FROM texts t WHERE t.chapter=c.id)", novel, r.int("idx")) == 0) }; at += p.size }; got } }
        if (here != null && here.third) return Found(here.second, true, false); val mine = here?.let { Found(it.second, false, false) }
        // chapters before it are not on the phone: his server's archive has them
        val s = if (n.source == "epub") null else jalees.novels.Server.firstMention(n.url, k); if (s == null) return mine; val row = Db.one("SELECT idx, num FROM chapters WHERE novel=? AND url=?", novel, s.str("url")); val sure = s.bool("sure")
        if (here != null && here.first <= (row?.int("idx") ?: s.int("index"))) return Found(here.second, sure, false); return Found(row?.let(::num) ?: s.str("num").toIntOrNull() ?: s.int("num"), sure, true)
    }
}
