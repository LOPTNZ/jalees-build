package jalees.reader

import androidx.compose.runtime.*
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import jalees.base.*
import jalees.novels.Db
import jalees.ui.hex

/** One look of the reading page; every value belongs to it: a size changed in «قبل النوم» leaves «النهار» as it was (ReaderSettings.swift). Kept under the iPhone's own names, so a backup carries it both ways. */
data class Theme(val id: String, val name: String, val bg: String, val fg: String, val font: String = "thmanyah", val latin: String = "same", val size: Double = 22.0, val bold: Boolean = false, val line: Double = 1.3, val letter: Double = 0.0, val word: Double = 0.0, val margin: Double = -10.0, /** start (right in Arabic), center, end, justify */ val align: String = "start", /** space between letters stretches their joins (عــيـن) */ val kashida: Boolean = true, val edited: Boolean = false) {
    constructor(o: JObj) : this(o.str("id"), o.str("name"), o.str("bg"), o.str("fg"), o.str("font", "thmanyah"), o.str("latin", "same"), o.num("size", 22.0), o.bool("bold"), o.num("line", 1.3), o.num("letter"), o.num("word"), o.num("margin", -10.0), o.str("align", "start"), o.bool("kashida", true), o.bool("edited"))
    val json get() = jobj("id" to id, "name" to name, "bg" to bg, "fg" to fg, "font" to font, "latin" to latin, "size" to size, "bold" to bold, "line" to line, "letter" to letter, "word" to word, "margin" to margin, "align" to align, "kashida" to kashida, "edited" to edited)
    val ground: Color get() = hex(bg.removePrefix("#")); val ink: Color get() = hex(fg.removePrefix("#")); val dark get() = ground.luminance() < 0.22f
    /** what reader.js needs (JR.setPrefs) */
    val css: JObj get() { val c = ink
        fun a(x: Double): String { val n = { v: Float -> Math.round(v * 255) }; return "rgba(${n(c.red)},${n(c.green)},${n(c.blue)},$x)" }
        val f = family(font); return jobj("bg" to bg, "fg" to fg, "soft" to a(0.5), "line" to a(0.16), "tint" to a(0.06), "font" to f.first, "head" to f.second, "latin" to if (latin == "same") f.first else family(latin).first, "size" to size, "weight" to if (bold) 700 else 400, "lh" to line, "ls" to letter / 100, "ws" to word / 100 * 0.6, "side" to maxOf(6.0, 26 + 1.1 * margin), "align" to align, "kashida" to if (kashida && letter > 0) maxOf(1, Math.round(letter / 5).toInt()) else 0) }
    companion object {
        val all = listOf(Theme("day", "النهار", "#000000", "#FFFFFF"), Theme("night", "قبل النوم", "#000000", "#8E8E93"), Theme("grey", "رمادي", "#1C1C1E", "#E5E5EA"), Theme("warm", "دافئ", "#1E1A15", "#E9DFCC"), Theme("paper", "ورقي", "#F4ECD8", "#3A2F25"), Theme("light", "فاتح", "#FFFFFF", "#111111"))
        val fonts = listOf("thmanyah" to "ثمانية", "thmanyah-sans" to "ثمانية سانس", "amiri" to "أميري", "plex" to "بلكس", "system" to "خط النظام")
        /** its family for the text, and for a title */
        fun family(id: String): Pair<String, String> = when (id) { "thmanyah" -> "\"Thmanyah Serif Text\"" to "\"Thmanyah Serif Display\""; "thmanyah-sans" -> "\"Thmanyah Sans\"" to "\"Thmanyah Sans\""; "amiri" -> "\"Amiri\"" to "\"Amiri\""; "plex" -> "\"IBM Plex Sans Arabic\"" to "\"IBM Plex Sans Arabic\""; "system" -> "system-ui" to "system-ui"; else -> "\"${id.removePrefix("u:")}\"".let { it to it } }
    }
}

/** How reading behaves, the same in every theme. */
data class Prefs(/** chapter: one at a time · continuous: endless, a line between chapters · paged */ val mode: String = "continuous", /** tint, underline, bold, glow, off */ val nameStyle: String = "tint", val epubMode: String = "continuous", /** slide, fade, curl */ val anim: String = "slide", val comments: Boolean = true, val swipeChapters: Boolean = true, val hideHeading: Boolean = false, /** speech in “ ”, thoughts in « », names in ‘ ’, whatever the site writes */ val oneSpeech: Boolean = true, /** a book in its own fonts and colours */ val bookLook: Boolean = true, val showNames: Boolean = true, val showRibbon: Boolean = false, /** a game novel's system message in a box */ val sysBox: Boolean = true, val landscapeColumns: Int = 2, val autoSpeed: Double = 40.0, val guideDim: Double = 0.72, val guideLines: Int = 1, val ahead: Int = 5, val advanced: Boolean = false, /** the phone's volume buttons turn the page */ val volumeKeys: Boolean = false) {
    constructor(o: JObj) : this(if (o.int("version", 1) < 2) "continuous" else o.str("mode", "continuous"), o.str("nameStyle", "tint"), o.str("epubMode", "continuous"), o.str("anim", "slide"), o.bool("comments", true), o.bool("swipeChapters", true), o.bool("hideHeading"), o.bool("oneSpeech", true), o.bool("bookLook", true), o.bool("showNames", true), o.bool("showRibbon"), o.bool("sysBox", true), o.int("landscapeColumns", 2), o.num("autoSpeed", 40.0), o.num("guideDim", 0.72), o.int("guideLines", 1), o.int("ahead", 5), o.bool("advanced"), o.bool("volumeKeys"))
    val json get() = jobj("mode" to mode, "nameStyle" to nameStyle, "version" to 2, "epubMode" to epubMode, "anim" to anim, "comments" to comments, "swipeChapters" to swipeChapters, "hideHeading" to hideHeading, "oneSpeech" to oneSpeech, "bookLook" to bookLook, "showNames" to showNames, "showRibbon" to showRibbon, "sysBox" to sysBox, "landscapeColumns" to landscapeColumns, "autoSpeed" to autoSpeed, "guideDim" to guideDim, "guideLines" to guideLines, "ahead" to ahead, "advanced" to advanced, "volumeKeys" to volumeKeys)
    val css get() = jobj("mode" to mode, "anim" to anim, "comments" to comments, "hideHead" to hideHeading, "talk" to oneSpeech, "book" to bookLook, "cols" to landscapeColumns, "sysBox" to sysBox)
}

/** A font he added, from a file or by its name from Google Fonts: [css] is its @font-face rules, with addresses inside the app. */
data class UserFont(val family: String, val css: String) { val id get() = "u:$family"; val json get() = jobj("family" to family, "css" to css) }

@Stable object ReaderSettings {
    var themes by mutableStateOf(Theme.all); private set
    var id by mutableStateOf("day"); private set
    var prefs by mutableStateOf(Prefs()); private set
    var fonts by mutableStateOf(emptyList<UserFont>()); private set
    val theme get() = themes.firstOrNull { it.id == id } ?: themes[0]
    val allFonts get() = Theme.fonts + fonts.map { it.id to it.family }
    /** the @font-face rules of every added font, for the page */
    val fontCss get() = fonts.joinToString("\n") { it.css }

    @Suppress("UNCHECKED_CAST") private fun list(k: String) = (Json.parseOrNull(Db.get(k) ?: "") as? List<*>)?.mapNotNull { it as? JObj } ?: emptyList()
    /** what is kept, read again (the app opened, a backup restored) */
    fun load() { val was = list("reader.themes").map(::Theme); themes = Theme.all.map { b -> was.firstOrNull { it.id == b.id } ?: b }; id = Db.get("reader.theme") ?: "day"; prefs = (Db.get("reader.prefs")?.let(Json::obj)?.let(::Prefs) ?: Prefs()).let { p -> Db.get("reader.ahead")?.toIntOrNull()?.let { p.copy(ahead = it) } ?: p }; fonts = list("reader.fonts").map { UserFont(it.str("family"), it.str("css")) } }
    private fun save() { Db.set("reader.themes", Json.write(themes.map { it.json })); Db.set("reader.theme", id) }
    fun select(x: String) { if (themes.any { it.id == x }) { id = x; save() } }
    /** the theme that is on */
    fun edit(f: (Theme) -> Theme) { val t = theme; val n = f(t).let { it.copy(size = it.size.coerceIn(12.0, 48.0), edited = true) }; if (n == t.copy(edited = true) && t.edited || n.copy(edited = t.edited) == t) return; themes = themes.map { if (it.id == t.id) n else it }; save() }
    fun reset() { themes = themes.map { t -> if (t.id == id) Theme.all.first { it.id == id } else t }; save() }
    fun set(f: (Prefs) -> Prefs) { prefs = f(prefs); Db.set("reader.prefs", Json.write(prefs.json)); Db.set("reader.ahead", null) }
    private fun fonts(l: List<UserFont>) { fonts = l; Db.set("reader.fonts", if (l.isEmpty()) null else Json.write(l.map { it.json })) }
    fun add(f: UserFont) = fonts(fonts.filter { it.family != f.family } + f)
    fun remove(f: UserFont) { fonts(fonts.filter { it.family != f.family }); themes = themes.map { t -> t.copy(font = if (t.font == f.id) "thmanyah" else t.font, latin = if (t.latin == f.id) "same" else t.latin) }; save() }
}
