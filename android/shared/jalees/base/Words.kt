package jalees.base

import java.text.Normalizer
import java.util.Calendar
import java.util.GregorianCalendar

// The words and sums of the library, the iPhone's rules (Logic.swift) one for one.

const val DAY = 86_400_000.0
fun now(): Double = System.currentTimeMillis().toDouble()

/** A Double as an Int that can't break: rounded, not-a-number as 0, kept within ±1e9. */
fun safeInt(x: Double): Int {
    if (x.isNaN()) return 0
    val v = x.coerceIn(-1e9, 1e9)
    return if (v < 0) -Math.floor(-v + 0.5).toInt() else Math.floor(v + 0.5).toInt()
}

enum class Measure(val key: String, private val ar: List<String>, private val en: List<String>, val forms: List<String>) {
    Page("page", listOf("ص", "الصفحة", "صفحة", "الصفحات"), listOf("p", "page", "pages", "pages"), listOf("صفحة واحدة", "صفحتان", "صفحات", "صفحة")),
    Chapter("chapter", listOf("الفصل", "الفصل", "فصل", "الفصول"), listOf("ch", "chapter", "chapters", "chapters"), listOf("فصل واحد", "فصلان", "فصول", "فصلًا")),
    Min("min", listOf("", "الدقيقة", "دقيقة", "الوقت"), listOf("", "minute", "minutes", "time"), listOf("دقيقة واحدة", "دقيقتان", "دقائق", "دقيقة")),
    Section("section", listOf("القسم", "القسم", "قسم", "الأقسام"), listOf("sec", "section", "sections", "sections"), listOf("قسم واحد", "قسمان", "أقسام", "قسمًا"));
    private val w get() = if (Lang.english) en else ar
    val abbr get() = w[0]
    val label get() = w[1]
    val pl get() = w[2]
    val plu get() = w[3]
    /** counted like chapters (a number of parts, not pages or time) */
    val parts get() = this == Chapter || this == Section
    val time get() = this == Min
}

/** The words that change between reading and listening. */
class Verbs(val doing: String, val now: String, val start: String, val cont: String, val again: String, val time: String, val sess: String, val act: String) {
    companion object {
        val read = Verbs("تقرأ", "تقرأ الآن", "ابدأ القراءة", "تابع القراءة", "ابدأ قراءة جديدة", "وقت القراءة", "جلسة قراءة", "القراءة")
        val listen = Verbs("تستمع", "تستمع الآن", "ابدأ الاستماع", "تابع الاستماع", "ابدأ استماعًا جديدًا", "وقت الاستماع", "جلسة استماع", "الاستماع")
    }
}

object Words {
    fun pct(fraction: Double) = pctOf(Math.round(fraction * 100).toInt())
    fun pctOf(n: Int) = if (Lang.english) "$n%" else "\u2066$n%\u2069"

    val months = listOf("يناير", "فبراير", "مارس", "أبريل", "مايو", "يونيو", "يوليو", "أغسطس", "سبتمبر", "أكتوبر", "نوفمبر", "ديسمبر")
    private val monthsFull = listOf("January", "February", "March", "April", "May", "June", "July", "August", "September", "October", "November", "December")
    fun month(i: Int) = if (Lang.english) monthsFull[i] else months[i]
    /** the week's days as single letters, from Sunday */
    fun weekLetters() = if (Lang.english) listOf("S", "M", "T", "W", "T", "F", "S") else listOf("ح", "ن", "ث", "ر", "خ", "ج", "س")
    private val monthsEn = listOf("Jan", "Feb", "Mar", "Apr", "May", "Jun", "Jul", "Aug", "Sep", "Oct", "Nov", "Dec")
    private val ordinals = listOf("الأولى", "الثانية", "الثالثة", "الرابعة", "الخامسة", "السادسة", "السابعة", "الثامنة", "التاسعة", "العاشرة")
    private val ordinalsEn = listOf("first", "second", "third", "fourth", "fifth", "sixth", "seventh", "eighth", "ninth", "tenth")
    val books = listOf("كتاب واحد", "كتابان", "كتب", "كتابًا")
    val days = listOf("يوم واحد", "يومان", "أيام", "يومًا")
    val times = listOf("مرة واحدة", "مرتين", "مرات", "مرة")
    val minutes = listOf("دقيقة واحدة", "دقيقتان", "دقائق", "دقيقة")
    val hours = listOf("ساعة", "ساعتان", "ساعات", "ساعة")
    val novels = listOf("رواية واحدة", "روايتان", "روايات", "رواية")
    val sessions = listOf("جلسة واحدة", "جلستان", "جلسات", "جلسة")
    val vols = listOf("مجلد واحد", "مجلدان", "مجلدات", "مجلدًا")

    fun few(n: Int): Boolean { val m = Math.abs(n) % 100; return m in 3..10 }
    fun fasl(n: Int) = if (few(n)) "فصول" else if (kotlin.math.abs(n) % 100 > 10) "فصلًا" else "فصل"
    /** «1090 Chapters» in a site's own line → «1090 فصلًا» */
    fun chapters(s: String) = Regex("([0-9][0-9,]*)\\s+chapters?", RegexOption.IGNORE_CASE).replace(s) { m -> m.groupValues[1] + " " + fasl(m.groupValues[1].filter { it.isDigit() }.toIntOrNull() ?: 0) }
    /** «فصل محفوظ» the same way */
    fun kept(n: Int) = if (few(n)) "فصول محفوظة" else if (kotlin.math.abs(n) % 100 > 10) "فصلًا محفوظًا" else "فصل محفوظ"
    fun riwaya(n: Int) = if (few(n)) "روايات" else "رواية"

    /** «ساعتان و10 دقائق» */
    fun long(min: Int): String {
        val h = min / 60; val r = min % 60
        if (h == 0) return cnt(min, minutes)
        return cnt(h, hours) + if (r == 0) "" else (if (Lang.english) " " else " و") + cnt(r, minutes)
    }

    fun ord(n: Int) = (if (Lang.english) ordinalsEn else ordinals).getOrNull(n - 1) ?: if (Lang.english) "number $n" else "رقم $n"

    private val nounsEn = mapOf("جلسة" to ("session" to "sessions"), "دقيقة" to ("minute" to "minutes"), "صفحة" to ("page" to "pages"),
        "فصلًا ما قرأته" to ("unread chapter" to "unread chapters"), "فصلًا" to ("chapter" to "chapters"), "كتابًا" to ("book" to "books"),
        "كلمة" to ("word" to "words"), "مجلدًا" to ("volume" to "volumes"), "مرة" to ("time" to "times"), "نتيجة" to ("result" to "results"),
        "يومًا" to ("day" to "days"), "ساعة" to ("hour" to "hours"), "رواية" to ("novel" to "novels"), "سطرًا" to ("line" to "lines"), "قسمًا" to ("section" to "sections"))

    /** Arabic counting: 0 → "0 كتاب", 1 → "كتاب واحد", 2 → "كتابان", 3–10 → "3 كتب", 11+ → "11 كتابًا", 100 → "100 كتاب". */
    fun cnt(n: Int, f: List<String>): String {
        if (Lang.english) {
            val w = f.getOrNull(3)?.let { nounsEn[it] }
            return "$n " + if (n == 1) w?.first ?: f[0].tr else w?.second ?: f.getOrElse(2) { f[0] }.tr
        }
        if (n == 0) return "0 " + f[3]
        if (n == 1) return f[0]
        if (n == 2) return f[1]
        val m = n % 100
        if (m <= 2) return "$n " + f[3].replace("ًا", "")
        return "$n " + if (m <= 10) f[2] else f[3]
    }
    fun cnt(n: Double, f: List<String>) = cnt(safeInt(n), f)

    fun fmtMin(x: Double): String {
        val en = Lang.english
        if (x > 0 && x < 1) return if (en) "under a minute" else "أقل من دقيقة"
        val m = safeInt(x)
        if (m < 60) return if (en) "$m min" else "$m د"
        val h = m / 60; val r = m % 60
        return if (en) (if (r > 0) "$h h $r min" else "$h h") else if (r > 0) "$h س $r د" else "$h س"
    }

    fun hm(x: Double): String { val m = maxOf(0, safeInt(x)); return "${m / 60}:" + (m % 60).toString().padStart(2, '0') }

    private fun cal(ms: Double) = GregorianCalendar().apply { timeInMillis = ms.toLong() }

    /** "12 نوفمبر" (with the year when asked, or when it is not this year) */
    fun date(ms: Double?, year: Boolean = false): String {
        if (ms == null || ms <= 0) return ""
        val c = cal(ms); val y = c.get(Calendar.YEAR); val withYear = year || y != GregorianCalendar().get(Calendar.YEAR)
        val d = c.get(Calendar.DAY_OF_MONTH); val m = c.get(Calendar.MONTH)
        return if (Lang.english) "${monthsEn[m]} $d" + (if (withYear) ", $y" else "") else "$d ${months[m]}" + if (withYear) " $y" else ""
    }

    fun n0(x: Double): String = if (!x.isFinite()) "0" else "%,d".format(java.util.Locale.US, Math.round(x))

    /** "★★★½" */
    fun stars(r: Double): String { val h = Math.rint(r.coerceIn(0.0, 5.0) * 2) / 2; return "★".repeat(h.toInt()) + if (h - h.toInt() >= 0.5) "½" else "" }
    fun starsOf5(r: Double): String { val s = stars(r); return s + "☆".repeat(maxOf(0, 5 - s.length)) }

    /** The search form: lower case, no marks or tatweel, one form for alef, ya, ta marbuta and hamza seats. */
    fun norm(s: String): String {
        val t = Normalizer.normalize(s.lowercase(), Normalizer.Form.NFKD)
        val b = StringBuilder(t.length)
        for (c in t) when (c) {
            in '\u0660'..'\u0669' -> b.append('0' + (c - '\u0660'))
            in '\u0300'..'\u036F', in '\u064B'..'\u065F', '\u0670', '\u0640' -> {}
            'أ', 'إ', 'آ', 'ٱ' -> b.append('ا'); 'ى', 'ئ' -> b.append('ي'); 'ة' -> b.append('ه'); 'ؤ' -> b.append('و')
            else -> b.append(c)
        }
        return b.split(Regex("\\s+")).filter { it.isNotEmpty() }.joinToString(" ")
    }

    /** A local day as yyyy-mm-dd. */
    fun dkey(ms: Double): String { val c = cal(ms); return "%04d-%02d-%02d".format(java.util.Locale.US, c.get(Calendar.YEAR), c.get(Calendar.MONTH) + 1, c.get(Calendar.DAY_OF_MONTH)) }
    /** yyyy-mm-dd to noon that day */
    fun fromIso(s: String): Double? { val p = s.split("-").mapNotNull { it.toIntOrNull() }; if (p.size < 3) return null; return GregorianCalendar(p[0], p[1] - 1, p[2], 12, 0).timeInMillis.toDouble() }

    fun ago(ms: Double): String {
        val m = maxOf(0.0, (now() - ms) / 60_000).toInt()
        if (m < 1) return "قبل لحظات".tr
        val (n, f) = when { m < 60 -> m to minutes; m < 1440 -> m / 60 to hours; m < 43_200 -> m / 1440 to days; else -> return date(ms) }
        return if (Lang.english) cnt(n, f) + " ago" else "قبل " + when (n) { 2 -> f[1].replace("ان", "ين"); 1 -> f[0].replace(" واحدة", "").replace(" واحد", ""); else -> cnt(n, f) }
    }
}
