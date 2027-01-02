package jalees.base

/**
 * The app is written in Arabic; with English chosen, every piece of interface text is looked up in en.json as it is shown, so
 * nothing stored changes. A key with {} matches any text in that place, and the English puts it back where its {} (or {1},
 * {2}…) is. The iPhone's Lang.swift, rule for rule, over the same Shared/en.json.
 */
object Lang {
    @Volatile var english = false
        private set
    /** the words' table, given once by the app (its assets) or the preview (the file) */
    var source: () -> String = { "{}" }

    private val cache = HashMap<String, String>()
    private var table: Map<String, String> = emptyMap()
    private class Pattern(val re: Regex, val en: String, val quoted: List<Boolean>)
    private var patterns: List<Pattern> = emptyList()
    private var heads: List<String> = emptyList()
    private var tails: List<String> = emptyList()
    private var loaded = false

    @Synchronized fun set(en: Boolean) { english = en; cache.clear() }

    private fun load() {
        if (loaded) return
        loaded = true
        table = (Json.obj(source()) ?: return).mapNotNull { (k, v) -> (v as? String)?.takeIf { it.isNotEmpty() }?.let { k to it } }.toMap()
        patterns = table.entries.filter { "{}" in it.key }.sortedByDescending { it.key.length }.map { (k, v) ->
            val raw = k.split("{}")
            Pattern(Regex("^" + raw.joinToString("(.+?)") { Regex.escape(it) } + "$", RegexOption.DOT_MATCHES_ALL), v,
                (0 until raw.size - 1).map { raw[it].endsWith("«") && raw[it + 1].startsWith("»") })
        }
        val keys = table.keys.filter { "{}" !in it }.sortedByDescending { it.length }
        heads = keys.filter { it.length > 2 && (it.last() == ' ' || it.last() == '«') }
        tails = keys.filter { it.length > 2 && (it.first() == ' ' || it.first() == '»' || it.first() == '،') }
    }

    @Synchronized fun tr(s: String): String {
        if (!english || s.isEmpty() || s.none { it in '\u0600'..'\u06FF' }) return s
        cache[s]?.let { return it }
        load()
        val out = look(s, 0) ?: s
        if (cache.size > 4000) cache.clear()
        cache[s] = out
        return out
    }

    private fun look(s: String, depth: Int): String? {
        table[s]?.let { return it }
        val t = s.trim()
        if (t != s) table[t]?.let { return s.replace(t, it) }
        if (depth >= 3) return null
        for (p in patterns) {
            val m = p.re.find(s) ?: continue
            val raw = m.groupValues.drop(1)
            val parts = raw.map { look(it, depth + 1) }
            val fixed = s.length - raw.sumOf { it.length }
            val filled = raw.indices.all { parts[it] != null || !hasArabic(raw[it]) || p.quoted.getOrElse(it) { false } }
            if (!filled && !(fixed >= 8 && fixed >= s.length * 0.4)) continue
            return fill(p.en, raw.indices.map { parts[it] ?: raw[it] })
        }
        heads.firstOrNull { s.startsWith(it) && s.length > it.length }?.let { h ->
            val rest = s.drop(h.length); val r = look(rest, depth + 1)
            if (r != null || !hasArabic(rest) || h.length >= s.length * 0.4) return table[h] + (r ?: rest)
        }
        tails.firstOrNull { s.endsWith(it) && s.length > it.length }?.let { e ->
            val head = s.dropLast(e.length); val r = look(head, depth + 1)
            if (r != null || !hasArabic(head) || e.length >= s.length * 0.4) return (r ?: head) + table[e]
        }
        val ms = digits.findAll(s).toList()
        if (ms.isNotEmpty()) table[digits.replace(s, "{}")]?.let { return fill(it, ms.map { m -> m.value }) }
        return null
    }

    private val digits = Regex("[0-9٠-٩]+([.,][0-9٠-٩]+)?")
    private fun hasArabic(s: String) = s.any { it in '\u0621'..'\u064A' }

    private fun fill(en: String, parts: List<String>): String {
        var out = en
        for (i in parts.indices.reversed()) out = out.replace("{${i + 1}}", parts[i])
        var i = 0
        while (true) { val at = out.indexOf("{}"); if (at < 0) return out; out = out.replaceRange(at, at + 2, parts.getOrElse(i++) { "" }) }
    }

    /** An Arabic line that begins with a Latin word is laid out from the right all the same. */
    fun rightToLeft(s: String): String {
        val f = s.firstOrNull { it.isLetter() } ?: return s
        return if (!english && f.code < 0x250 && s.any { it in '\u0620'..'\u064A' }) "\u200F$s" else s
    }
}

val String.tr: String get() = Lang.tr(this)
/** the same, for words that stand alone (a segment, a figure's label): an English one begins with a capital */
val String.label: String get() = tr.replaceFirstChar { it.uppercaseChar() }
/** a name inside a sentence, whatever way it is written */
val String.iso get() = "\u2068$this\u2069"
/** A sentence with its value in the place of {}: "باقي {}".put(Words.cnt(8, Words.minutes)) */
fun String.put(v: String): String = tr.replace("{}", v)
/** several places, each with its own ({1}, {2}… where the English changes their order) */
fun String.put(a: String, b: String, vararg more: String): String { var t = tr; val all = listOf(a, b, *more); if ("{1}" in t) { all.forEachIndexed { i, v -> t = t.replace("{${i + 1}}", v) }; return t }; val out = StringBuilder(); var k = 0; for (v in all) { val at = t.indexOf("{}", k); if (at < 0) break; out.append(t, k, at).append(v); k = at + 2 }; return out.append(t, k, t.length).toString() }
