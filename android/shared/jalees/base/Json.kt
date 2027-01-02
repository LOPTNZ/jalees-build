package jalees.base

// The library is kept in the same shape the iPhone writes (state.json), so one backup opens on both, and every field this
// version does not know stays as it is. A JSON value here is a plain Kotlin one: null, Boolean, Double, String, List, Map.

typealias JObj = Map<String, Any?>

object Json {
    fun parse(s: String): Any? = read(java.io.StringReader(s))
    fun parseOrNull(s: String): Any? = try { parse(s) } catch (_: Exception) { null }
    @Suppress("UNCHECKED_CAST") fun obj(s: String): JObj? = parseOrNull(s) as? JObj
    /** From a file, without holding the whole of it: with [part], what the outer object holds under that name goes to
     *  [each] piece by piece and is not kept (a backup's pictures). */
    fun read(r: java.io.Reader, part: String? = null, each: (String, Any?) -> Unit = { _, _ -> }): Any? =
        Reader(r, part, each).run { if (at() == '\uFEFF'.code) go(); ws(); val v = value(0); ws(); if (at() >= 0) fail("more after the end"); v }

    private class Reader(val src: java.io.Reader, val part: String?, val each: (String, Any?) -> Unit) {
        private val buf = CharArray(16384); private var i = 0; private var n = 0; private var before = 0L
        /** the letter here, or -1 at the end */
        fun at(): Int { if (i == n) { before += n; i = 0; n = src.read(buf).coerceAtLeast(0); if (n == 0) return -1 }; return buf[i].code }
        fun go() { i++ }
        private fun took(): Char { val c = at(); if (c < 0) fail("the end"); i++; return c.toChar() }
        fun fail(why: String): Nothing = throw IllegalArgumentException("json at ${before + i}: $why")
        fun ws() { while (true) { val c = at(); if (c == 32 || c == 10 || c == 13 || c == 9) i++ else return } }
        fun value(deep: Int): Any? = when (val c = at()) {
            '{'.code -> obj(deep)
            '['.code -> arr(deep)
            '"'.code -> str()
            't'.code -> word("true", true)
            'f'.code -> word("false", false)
            'n'.code -> word("null", null)
            else -> if (c == '-'.code || c in '0'.code..'9'.code) num() else fail(if (c < 0) "nothing there" else "unexpected ${c.toChar()}")
        }
        fun word(w: String, v: Any?): Any? { for (c in w) if (took() != c) fail(w); return v }
        fun num(): Double { val b = StringBuilder(); while (true) { val c = at(); if (c in '0'.code..'9'.code || c == '.'.code || c == 'e'.code || c == 'E'.code || c == '+'.code || c == '-'.code) { b.append(c.toChar()); i++ } else break }; return b.toString().toDoubleOrNull() ?: fail("a number") }
        fun arr(deep: Int): List<Any?> {
            i++; val out = ArrayList<Any?>(); ws()
            if (at() == ']'.code) { i++; return out }
            while (true) { ws(); out.add(value(deep + 1)); ws(); when (took()) { ',' -> {}; ']' -> return out; else -> fail("a list") } }
        }
        fun obj(deep: Int, out: (String, Any?) -> Unit): Unit {
            i++; ws()
            if (at() == '}'.code) { i++; return }
            while (true) {
                ws(); if (at() != '"'.code) fail("a name"); val k = str(); ws()
                if (took() != ':') fail(":"); ws()
                if (deep == 0 && k == part && at() == '{'.code) obj(1, each) else out(k, value(deep + 1))
                ws(); when (took()) { ',' -> {}; '}' -> return; else -> fail("an object") }
            }
        }
        fun obj(deep: Int): JObj = LinkedHashMap<String, Any?>().also { m -> obj(deep) { k, v -> m[k] = v } }
        fun str(): String {
            i++; var b: StringBuilder? = null
            while (true) {
                if (at() < 0) fail("an open string")
                val a = i; while (i < n && buf[i] != '"' && buf[i] != '\\') i++
                if (i < n && buf[i] == '"') { val s = String(buf, a, i - a); i++; return b?.append(s)?.toString() ?: s }
                b = (b ?: StringBuilder()).append(buf, a, i - a)
                if (i == n) continue
                i++
                when (val e = took()) {
                    'n' -> b.append('\n'); 't' -> b.append('\t'); 'r' -> b.append('\r'); 'b' -> b.append('\b'); 'f' -> b.append('\u000C')
                    'u' -> b.append(String(CharArray(4) { took() }).toIntOrNull(16)?.toChar() ?: fail("\\u"))
                    else -> b.append(e)
                }
            }
        }
    }

    fun write(v: Any?): String = StringBuilder().also { put(it, v) }.toString()

    fun put(b: Appendable, v: Any?) {
        when (v) {
            null -> b.append("null")
            is Boolean -> b.append(v.toString())
            is Number -> b.append(num(v.toDouble()))
            is String -> quote(b, v)
            is Map<*, *> -> { b.append('{'); var first = true; for ((k, x) in v) { if (!first) b.append(','); first = false; quote(b, k.toString()); b.append(':'); put(b, x) }; b.append('}') }
            is Iterable<*> -> { b.append('['); var first = true; for (x in v) { if (!first) b.append(','); first = false; put(b, x) }; b.append(']') }
            else -> quote(b, v.toString())
        }
    }

    /** A whole number without its «.0», as JavaScript and the iPhone write it. */
    fun num(n: Double): String = when {
        n.isNaN() || n.isInfinite() -> "null"
        n == Math.rint(n) && Math.abs(n) < 9e15 -> n.toLong().toString()
        else -> n.toString()
    }

    private fun quote(b: Appendable, s: String) {
        b.append('"')
        for (c in s) when (c) {
            '"' -> b.append("\\\""); '\\' -> b.append("\\\\"); '\n' -> b.append("\\n"); '\r' -> b.append("\\r"); '\t' -> b.append("\\t")
            '\u2028' -> b.append("\\u2028"); '\u2029' -> b.append("\\u2029")
            else -> if (c < ' ') b.append("\\u%04x".format(c.code)) else b.append(c)
        }
        b.append('"')
    }
}

/** JavaScript's truth: null, false, 0 and "" are false. */
fun truthy(v: Any?): Boolean = when (v) { null -> false; is Boolean -> v; is Number -> v.toDouble().let { it != 0.0 && !it.isNaN() }; is String -> v.isNotEmpty(); else -> true }

private fun dbl(v: Any?): Double? = when (v) { is Number -> v.toDouble(); is String -> v.trim().toDoubleOrNull(); is Boolean -> if (v) 1.0 else 0.0; else -> null }
private fun text(v: Any?): String? = when (v) { is String -> v; is Number -> Json.num(v.toDouble()); else -> null }

fun JObj.str(k: String, d: String = ""): String = text(this[k]) ?: d
fun JObj.num(k: String, d: Double = 0.0): Double = dbl(this[k]) ?: d
fun JObj.int(k: String, d: Int = 0): Int = dbl(this[k])?.takeIf { it.isFinite() }?.toInt() ?: d
fun JObj.bool(k: String, d: Boolean = false): Boolean = if (containsKey(k)) truthy(this[k]) else d
fun JObj.optNum(k: String): Double? = dbl(this[k])
fun JObj.optStr(k: String): String? = text(this[k])
@Suppress("UNCHECKED_CAST") fun JObj.obj(k: String): JObj = (this[k] as? JObj) ?: emptyMap()
@Suppress("UNCHECKED_CAST") fun JObj.optObj(k: String): JObj? = this[k] as? JObj
fun JObj.arr(k: String): List<Any?> = (this[k] as? List<*>) ?: emptyList()
fun JObj.strs(k: String): List<String> = arr(k).mapNotNull(::text)
@Suppress("UNCHECKED_CAST") fun JObj.objs(k: String): List<JObj> = arr(k).mapNotNull { it as? JObj }

/** A copy with these fields changed (everything kept in the library is a value: a change makes a new one). */
fun JObj.with(vararg p: Pair<String, Any?>): JObj = LinkedHashMap(this).apply { for ((k, v) in p) put(k, if (v is Int) v.toDouble() else v) }
fun JObj.without(vararg k: String): JObj = LinkedHashMap(this).apply { for (x in k) remove(x) }
fun jobj(vararg p: Pair<String, Any?>): JObj = emptyMap<String, Any?>().with(*p)

/** The short random ids the library has always had (base 36). */
fun uid(): String = System.currentTimeMillis().toString(36) + (Math.random() * 4294967296.0).toLong().toString(36)
