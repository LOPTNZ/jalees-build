package jalees.gemini

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.dp
import jalees.base.*
import jalees.library.Hint
import jalees.library.Label
import jalees.novels.Db
import jalees.novels.NovelError
import jalees.ui.*
import kotlinx.coroutines.launch

/** How a novel's names are said (Says.swift): each once with its vowels, «لِينْ شَاوْ», the same in every chapter and for every voice. Gemini writes them as it puts the diacritics in; he corrects one and it stays his. */
data class Say(val name: String, val say: String, val mine: Boolean = false)
object Says {
    private val V = "[\u064B-\u065F\u0670\u0640]*"
    fun list(n: Int) = Db.query("SELECT name, say, mine FROM says WHERE novel=? ORDER BY name", n).map { Say(it.str("name"), it.str("say"), it.int("mine") != 0) }
    fun within(l: List<Say>, text: String) = l.filter { it.name in text }
    /** of names not known yet: his own words and what is known are never replaced */
    fun learn(n: Int, l: List<Say>) { val ok = l.filter(::good); if (n != 0 && ok.isNotEmpty()) Db.together { for (s in ok) Db.run("INSERT OR IGNORE INTO says(novel,name,say,mine) VALUES(?,?,?,0)", n, s.name, s.say) } }
    fun set(n: Int, s: Say) { Db.run("INSERT INTO says(novel,name,say,mine) VALUES(?,?,?,1) ON CONFLICT(novel,name) DO UPDATE SET say=excluded.say, mine=1", n, s.name, s.say) }
    fun remove(n: Int, name: String) { Db.run("DELETE FROM says WHERE novel=? AND name=?", n, name) }
    fun plain(s: String) = s.filter { !(it in '\u064B'..'\u065F' || it == '\u0670' || it == '\u0640') }.trim()
    /** a name of two letters or more, said with its own letters */
    fun good(s: Say) = plain(s.name).length >= 2 && plain(s.name) == plain(s.say) && s.say != s.name && s.name.length < 40
    /** The line with each of these names said its way, a joined و ف ب ك ل kept as it is, whole words only. */
    fun apply(line: String, l: List<Say>): String { var s = line; for (x in l.sortedByDescending { it.name.length }) { val letters = plain(x.name).map { if (it == ' ') "\\s+" else Regex.escape("$it") + V }.joinToString(""); s = Regex("(?<![\\p{L}\\p{M}])((?:[وف]$V)?(?:[بكل]$V)?)$letters(?![\\p{L}\\p{M}])").replace(s) { it.groupValues[1] + x.say } }; return s }

    fun open(novel: Int, title: String) = Over.sheet(tall = true) { Page(novel, title, it) }
    @Composable private fun Page(novel: Int, title: String, close: () -> Unit) { var turn by remember { mutableIntStateOf(0) }; val list = remember(turn) { list(novel) }; var q by remember { mutableStateOf("") }; val w = Words.norm(q); fun form(s: Say) { Over.sheet { c -> Form(novel, s) { c(); turn++ } } }
        SheetPage("نطق الأسماء", close, title, "إضافة" to { form(Say("", "")) }) { if (list.isEmpty()) T("كل اسم يطلع في الرواية ينكتب هنا بحركاته أول ما ينقرأ، وينطقه القارئ نفس الشي في كل الفصول. وتقدر تضيف اسم وتكتب نطقه بنفسك.", body(15, color = L.ink2), line = 1.6f) else { Hint("اضغط الاسم تعدّل نطقه. تعديلك يمشي على كل الفصول."); if (list.size > 8) Field(q, { q = it }, "ابحث عن اسم", icon = Ic.Search, clear = true)
            val shown = list.filter { w.isEmpty() || w in Words.norm(it.name) }; Group { shown.forEachIndexed { i, s -> Cell(last = i == shown.size - 1, m = Modifier.pressRow { form(s) }) { Column(Modifier.weight(1f), Arrangement.spacedBy(2.dp)) { Plain(s.say, body(17, Medium), lines = 1); if (s.mine) T("من تعديلك", body(12, color = L.primary)) }; Icon(onward, 15, L.ink2) } } } } } }
    private val signs = listOf("\u064E" to "فتحة", "\u064F" to "ضمة", "\u0650" to "كسرة", "\u0652" to "سكون", "\u0651" to "شدة")
    @Composable private fun Form(novel: Int, s: Say, close: () -> Unit) { var v by remember { mutableStateOf(s.say) }; var err by remember { mutableStateOf("") }; var busy by remember { mutableStateOf(false) }; val l = L
        fun save() { val x = v.trim(); val name = s.name.ifEmpty { plain(x) }; if (plain(name).length < 2) { err = "اكتب الاسم."; return }; if (plain(x) != plain(name)) { err = "الحروف لازم تبقى نفس حروف الاسم: {}".put(name); return }; set(novel, Say(name, x, true)); host.tick("ok"); close() }
        SheetPage(s.name.ifEmpty { "اسم جديد" }, close, action = "حفظ" to ::save) { Label(if (s.name.isEmpty()) "الاسم بحركاته" else "كيف ينقال"); Field(v, { v = it }, "مثل: لِينْ شَاوْ", style = body(22))
            // the vowels, put after the last letter (the keyboard hides them under a long press)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) { for ((m, t) in signs) Box(Modifier.weight(1f).press(label = t) { v += m; host.tick() }.clip(Corner.control).background(l.surface2).height(46.dp), Alignment.Center) { Plain("ـ$m", body(24), lines = 1) } }
            Hint("اكتب الحرف ثم حركته. السكون آخر الاسم يخليه ينقال مثل لغته."); if (err.isNotEmpty()) T(err, body(14, color = l.danger))
            if (Gemini.has) JButton(if (busy) "لحظة…" else "اسمعه", Modifier.fillMaxWidth(), icon = Ic.Play, on = !busy && v.isNotBlank()) { busy = true; ui.launch { try { Voice.sample(v.trim()) } catch (e: NovelError) { err = e.say } finally { busy = false } } }
            if (s.name.isNotEmpty()) JButton("احذفه", Modifier.fillMaxWidth(), danger = true, icon = Ic.Trash) { remove(novel, s.name); close() } } }
}
