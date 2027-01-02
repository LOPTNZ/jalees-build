package jalees.gemini

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import jalees.base.*
import jalees.library.Hint
import jalees.library.Label
import jalees.novels.*
import jalees.ui.*
import kotlinx.coroutines.*
import java.io.File
import java.security.MessageDigest

/** What the phone plays and says for the reading aloud. */
interface Speaker {
    /** a sound file from [at] seconds; [over]: true when it came to its end, false when it can't be played */
    fun play(f: File, at: Double, speed: Float, over: (Boolean) -> Unit); fun pause(); fun resume(); fun stop(); val at: Double; val length: Double; fun speed(v: Float)
    /** the phone's own voice ([voice]: one he chose, or "" for its best in this language) */
    fun say(text: String, lang: String, voice: String, speed: Float, over: (Boolean) -> Unit)
    /** its voices for a language, the better first: (id, name) */
    fun voices(lang: String): List<Pair<String, String>>
    /** 16-bit samples kept as a smaller file; false when the phone can't */
    fun keep(pcm: ByteArray, rate: Int, to: File): Boolean
    /** what the lock screen and the headphones hold: the chapter, the novel, its cover, playing or not; null: over */
    fun shown(title: String?, novel: String, cover: String?, playing: Boolean)
}

/** Gemini's reading kept on the phone (by voice and words, so a passage is asked for once), his choices, and their page in the settings (GeminiVoice.swift, ReadAloudSettings.swift). */
object Voice {
    enum class Engine(val key: String, val title: String, val short: String) { Gemini("gemini", "Gemini (الأدق)", "Gemini"), Tashkeel("tashkeel", "صوت الجوال مع تشكيل Gemini", "تشكيل + الجوال"), Phone("phone", "صوت الجوال", "صوت الجوال") }
    var turn by mutableIntStateOf(0)
    var engine: Engine get() = if (!Gemini.has) Engine.Phone else Engine.entries.firstOrNull { it.key == Db.get("tts.engine") } ?: Engine.Gemini; set(v) { Db.set("tts.engine", v.key); turn++ }
    var name: String get() = Db.get("tts.gvoice")?.ifEmpty { null } ?: "Charon"; set(v) { Db.set("tts.gvoice", v); turn++ }
    class One(val id: String, val male: Boolean, val tone: String)
    /** every one speaks Arabic */
    val all = listOf("Charon" to "واضح، راوٍ", "Iapetus" to "صافي", "Sadaltager" to "رزين، عارف", "Rasalgethi" to "راوٍ", "Orus" to "ثابت", "Alnilam" to "ثابت", "Schedar" to "متزن", "Algieba" to "ناعم", "Umbriel" to "مريح", "Enceladus" to "هامس", "Algenib" to "خشن", "Achird" to "ودود", "Zubenelgenubi" to "عفوي", "Sadachbia" to "حيوي", "Puck" to "مرح", "Fenrir" to "متحمّس").map { One(it.first, true, it.second) } +
        listOf("Kore" to "ثابت", "Erinome" to "صافي", "Sulafat" to "دافئ", "Vindemiatrix" to "لطيف", "Achernar" to "هادئ", "Despina" to "ناعم", "Gacrux" to "ناضج", "Callirrhoe" to "مريح", "Aoede" to "خفيف", "Leda" to "شبابي", "Zephyr" to "مشرق", "Autonoe" to "مشرق", "Laomedeia" to "مرح", "Pulcherrima" to "مباشر").map { One(it.first, false, it.second) }

    // what is kept

    private val dir get() = File(host.cache, "tts").apply { mkdirs() }
    private fun hash(s: String) = MessageDigest.getInstance("SHA-256").digest(s.toByteArray()).take(16).joinToString("") { "%02x".format(it) }
    private val making = HashMap<String, Deferred<Sounded>>()
    /** the sound of a passage, and its loudness (to find its sentences) */
    class Sounded(val file: File, val env: FloatArray, val seconds: Double)
    private fun read(f: File, e: File): Sounded { val b = java.nio.ByteBuffer.wrap(e.readBytes()); val s = b.double; return Sounded(f, FloatArray(b.remaining() / 4) { b.float }, s) }
    private fun wav(pcm: ByteArray, rate: Int): ByteArray { val b = java.nio.ByteBuffer.allocate(44 + pcm.size).order(java.nio.ByteOrder.LITTLE_ENDIAN); b.put("RIFF".toByteArray()).putInt(36 + pcm.size).put("WAVE".toByteArray()).put("fmt ".toByteArray()).putInt(16).putShort(1).putShort(1).putInt(rate).putInt(rate * 2).putShort(2).putShort(16).put("data".toByteArray()).putInt(pcm.size).put(pcm); return b.array() }
    suspend fun audio(text: String): Sounded { if (!Gemini.has) throw Gemini.NoKey(); val v = name; val id = hash("$v\n$text"); val e = File(dir, "$id.env"); for (x in listOf("m4a", "wav")) { val f = File(dir, "$id.$x"); if (f.exists() && e.exists()) { f.setLastModified(System.currentTimeMillis()); return withContext(Dispatchers.IO) { read(f, e) } } }; making[id]?.let { return it.await() }
        val d = ui.async(SupervisorJob()) { val s = Gemini.speak(text, v); withContext(Dispatchers.IO) { val env = VoiceAlign.envelope(s.pcm, s.rate); val sec = s.pcm.size / 2.0 / s.rate; val small = File(dir, "$id.m4a"); val f = if (host.speaker?.keep(s.pcm, s.rate, small) == true) small else File(dir, "$id.wav").apply { writeBytes(wav(s.pcm, s.rate)) }; e.writeBytes(java.nio.ByteBuffer.allocate(8 + env.size * 4).putDouble(sec).also { b -> env.forEach(b::putFloat) }.array()); trim(); Sounded(f, env, sec) } }
        making[id] = d; try { return d.await() } finally { making.remove(id) } }
    private var trimmed = 0L
    /** about 300 MB; the oldest heard goes first */
    private fun trim() { if (System.currentTimeMillis() - trimmed < 600_000) return; trimmed = System.currentTimeMillis(); val l = dir.listFiles()?.sortedBy { it.lastModified() } ?: return; var t = l.sumOf { it.length() }; for (f in l) { if (t <= 300_000_000) return; t -= f.length(); f.delete() } }
    val size get() = dir.listFiles()?.sumOf { it.length() } ?: 0L
    fun clear() { dir.deleteRecursively(); turn++ }
    /** The same sentences with their diacritics, kept like the sound. One that came back with other words than it had stays as it was. The novel's names are said its way: the known go with the question, the new are learnt from the answer. */
    suspend fun voweled(lines: List<String>, novel: Int): List<String> { val all = lines.joinToString("\n"); val known = Says.within(if (novel == 0) emptyList() else Says.list(novel), all); val f = File(dir, hash("tashkeel 2\n$all") + ".json"); fun said(l: List<String>, n: List<Say>): List<String> { return l.map { Says.apply(it, n) } }
        withContext(Dispatchers.IO) { if (f.exists()) (Json.parseOrNull(f.readText()) as? List<*>)?.filterIsInstance<String>() else null }?.takeIf { it.size == lines.size }?.let { return said(it, known) }; val (out, names) = Gemini.diacritics(lines, known); val fixed = lines.zip(out).map { (o, n) -> if (Gemini.bare(o) == Gemini.bare(n)) n else o }; withContext(Dispatchers.IO) { f.writeText(Json.write(fixed)) }; Says.learn(novel, names); return said(fixed, if (novel == 0) names else Says.within(Says.list(novel), all)) }
    suspend fun sample(t: String = "أهلًا بك في جليس. هذا صوتي وأنا أقرأ لك الرواية.") { val s = audio(t); ReadAloud.lend(); host.speaker?.play(s.file, 0.0, 1f) {} }

    // its page

    fun settings() = Over.sheet(tall = true) { c -> SheetPage("القراءة الصوتية", c) { Settings() } }
    @Composable fun ColumnScope.Settings() { turn; Gemini.turn.intValue; val l = L; val keys = Gemini.keys; var busy by remember { mutableStateOf(false) }
        FormSection("القارئ", "Gemini يقرأ الروايات بالفصحى وبإعراب صحيح وبأصوات طبيعية، أدق بكثير من أصوات الجوال. مجاني بحد يومي.") {
            if (keys.isEmpty()) Cell(last = true) { RowTitle("صوت الجوال", "أضف مفتاح Gemini من البطاقة اللي تحت عشان يقرأ بصوت Gemini.") } else { val e = engine; val g = e == Engine.Gemini
                MenuOf({ Engine.entries.map { x -> Pick(x.title, x == e) { engine = x; ReadAloud.again() } } }, Modifier.fillMaxWidth()) { open -> Cell(last = !g, m = Modifier.pressRow(run = open)) { T("القارئ", body(16), Modifier.weight(1f), 1); T(e.short, body(14.5, color = l.ink2), lines = 1); Icon(Ic.ChevronDown, 14, l.ink2) } }
                if (g) Cell(last = Gemini.speechLeft) { MenuOf(::picks, Modifier.weight(1f)) { open -> Row(Modifier.fillMaxWidth().press(run = open).heightIn(min = 44.dp), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) { Column(Modifier.weight(1f)) { T("صوت Gemini", body(16), lines = 1); T(all.firstOrNull { it.id == name }?.tone ?: "", body(13, color = l.ink2), lines = 1) }; Plain(name, body(15, Semi), lines = 1); Icon(Ic.ChevronDown, 14, l.ink2) } }; JButton(if (busy) "لحظة…" else "جرّب", small = true, icon = Ic.Play, on = !busy) { busy = true; ui.launch { try { sample() } catch (x: NovelError) { Toasts.shared.say(x.say) } finally { busy = false; turn++ } } } }
                if (g && !Gemini.speechLeft) Cell(last = true) { T("خلص حد Gemini الصوتي لليوم، ويرجع الساعة {}. لين ذاك الوقت يقرأ صوت الجوال مع تشكيل Gemini.".put(clockOf(Gemini.nextReset())), body(13.5, color = l.ink2), line = 1.6f) } } }
        FormSection("مفاتيح Gemini", "تنبيه: شروط Google تمنع التحايل على حدود الاستخدام، فاستخدم مفاتيح حساباتك ومشاريعك أنت بس.") {
            keys.forEachIndexed { i, k -> key(k.id) { Cell { Column(Modifier.weight(1f).padding(vertical = 4.dp), Arrangement.spacedBy(3.dp)) { if (k.label.isEmpty()) T("مفتاح {}".put("${i + 1}"), body(16), lines = 1) else Plain(k.label, body(16), lines = 1); Plain("\u2066${Gemini.mask(k.key)}\u2069", body(13, color = l.ink2), lines = 1); val s = Gemini.state(k.id); T(if (s.refused) "Google رفضه، تأكد منه" else s.since?.let { "خالص لليوم من الساعة {}".put(clockOf(it)) + "، " + "يرجع الساعة {}".put(clockOf(s.until)) } ?: "يشتغل", body(13, color = if (s.refused) l.danger else l.ink2)) }
                @Composable fun B(x: androidx.compose.ui.graphics.vector.ImageVector, t: String, on: Boolean, danger: Boolean = false, run: () -> Unit) { Box(Modifier.press(on, t, run = run).size(34.dp, 40.dp).alpha(if (on) 1f else 0.3f), Alignment.Center) { Icon(x, 17, if (danger) l.danger else l.ink2) } }; B(Ic.ChevronUp, "قدّمه", i > 0) { Gemini.move(k.id, -1) }; B(Ic.ChevronDown, "أخّره", i < keys.size - 1) { Gemini.move(k.id, 1) }; B(Ic.Trash, "حذف", true, true) { Over.ask("حذف المفتاح؟", yes = "حذف") { Gemini.remove(k.id) } } } } }
            Column(Modifier.padding(14.dp), Arrangement.spacedBy(8.dp)) { var k by remember { mutableStateOf("") }; var n by remember { mutableStateOf("") }; var shown by remember { mutableStateOf(false) }; Label(if (keys.isEmpty()) "مفتاح Gemini" else "مفتاح إضافي")
                CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) { Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) { Field(k, { k = it }, "AIza…", Modifier.weight(1f), keys = KeyboardOptions(keyboardType = KeyboardType.Password, autoCorrectEnabled = false), hide = !shown); RoundButton(if (shown) Ic.EyeOff else Ic.Eye, if (shown) "أخفِ المفتاح" else "أظهر المفتاح", size = 42) { shown = !shown } } }
                Field(n, { n = it }, "اسم للمفتاح (اختياري)"); JButton("أضف المفتاح", Modifier.fillMaxWidth(), small = true, icon = Ic.Plus, on = k.isNotBlank()) { if (Gemini.add(k, n)) { k = ""; n = "" } else Toasts.shared.say("هذا المفتاح مضاف من قبل") } }
            if (keys.isEmpty()) ActionRow("افتح صفحة المفاتيح", "تسويه مجانًا: افتح صفحة المفاتيح بحساب Google، اضغط Create API key، انسخه والصقه هنا. يبقى في جوالك ولا ينرسل إلا إلى Google.", Ic.Key, Hue.Coral, chevron = true, last = true) { host.site("https://aistudio.google.com/apikey") } }
        Hint(if (keys.isEmpty()) "الحد اليومي يحدده Google ويغيّره، وما ينشره بأرقام ثابتة." else "يقرأ بالمفتاح الأول، ولما يخلص حده اليومي ينتقل للي بعده، وبعد ما يتجدد الحد (منتصف الليل بتوقيت كاليفورنيا) يرجع للأول.")
        val kept = remember(turn) { size }; if (kept > 0) Group { Cell(last = true) { T("الصوت المحفوظ في جوالك: {}".put(if (kept < 1_000_000) "أقل من 1 م.ب".tr else "${Math.round(kept / 1e6)} " + "م.ب".tr), body(15.5), Modifier.weight(1f)); JButton("امسحه", small = true) { clear() } } } }
    fun picks(): List<Item> = listOf(true to "رجالية", false to "نسائية").flatMap { (m, t) -> listOf<Item>(Head(t)) + all.filter { it.male == m }.map { v -> Pick(v.id + " · " + v.tone.tr, v.id == name, plain = true) { name = v.id; ReadAloud.again() } } }
}
