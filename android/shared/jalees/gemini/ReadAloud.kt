package jalees.gemini

import androidx.compose.runtime.*
import jalees.base.*
import jalees.data.Library
import jalees.novels.*
import jalees.reader.Reader
import jalees.reader.Readers
import jalees.reader.Replacer
import jalees.ui.*
import kotlinx.coroutines.*

/** القراءة الصوتية (ReadAloud.swift): Gemini reads the chapter a few paragraphs at a time, in fusha with its case endings; when its allowance is out for the day the phone's voice reads Gemini's diacritics, and without a key or a connection, the text as it is. The sentence being read is marked and kept in view; it goes on to the next chapter by itself; the lock screen and the headphones hold it; a sleep timer stops it. */
@Stable object ReadAloud {
    class Piece(val para: Int, val s: Int, val e: Int, val text: String)
    /** Whole paragraphs read in one go. Cut the same way from the chapter's start every time, so what is kept is found again; the first carries the chapter's name. [starts]: each piece's place as a share of the sound; [weights], [strengths]: how long each stretch should take and the pause after it (VoiceAlign). */
    class Chunk(val lo: Int, val hi: Int, val lead: String, val text: String, val starts: List<Double>, val weights: List<Double>, val strengths: List<Double>)
    sealed interface Said { class Sound(val s: Voice.Sounded) : Said; class Words(val l: List<String>, val marked: Boolean) : Said }

    var reader by mutableStateOf<Reader?>(null); private set
    val active get() = reader != null
    var playing by mutableStateOf(false); private set
    /** the sound of what comes next is being made */
    var waiting by mutableStateOf(false); private set
    /** what is reading now */
    var now by mutableStateOf(Voice.Engine.Phone); private set
    private var chapter = 0; private var line = ""; private var pieces = emptyList<Piece>(); private var chunks = emptyList<Chunk>(); private var at = 0
    private val made = HashMap<Int, Deferred<Said>>(); private val times = HashMap<Int, List<Double>>()
    /** everything begun before the last stop is over; what was made for another chapter or voice does not count */
    private var token = 0; private var gen = 0; private var tick: Job? = null; private val told = HashSet<String>()

    val speeds = listOf(0.75, 1.0, 1.25, 1.5, 1.75, 2.0)
    var speed: Double
        get() { Voice.turn; return Db.get("tts.speed")?.toDoubleOrNull() ?: 1.0 }
        set(v) { Db.set("tts.speed", "$v"); Voice.turn++; if (now == Voice.Engine.Gemini) host.speaker?.speed(v.toFloat()) else if (playing) jump(at) }
    fun voice(lang: String) = Db.get("tts.voice.$lang") ?: ""
    fun setVoice(lang: String, id: String) { Db.set("tts.voice.$lang", id); Voice.turn++; if (playing && now != Voice.Engine.Gemini) jump(at) }
    fun isArabic(s: String) = s.any { it in '\u0600'..'\u06FF' }

    // starting and stopping

    fun start(r: Reader, i: Int, para: Int) { if (host.speaker == null) return; quiet(); reader = r; told.clear(); load(i, para) }
    fun stop() { if (!active) return; quiet(); playing = false; waiting = false; sleep(null); reader?.page?.call("JR.ttsClear()"); reader = null; host.speaker?.shown(null, "", null, false) }
    private fun quiet() { token++; tick?.cancel(); tick = null; host.speaker?.stop() }
    fun toggle() = if (playing) pause() else resume()
    fun pause() { if (!active || !playing) return; playing = false; tick?.cancel(); tick = null; host.speaker?.pause(); show() }
    /** the phone's sound is wanted for something short (a voice tried, a name heard): this goes on from its sentence when asked */
    fun lend() { if (active) { pause(); token++; sounding = -1 } }
    fun resume() { if (!active || playing) return; playing = true; if (now == Voice.Engine.Gemini && sounding >= 0) { host.speaker?.resume(); follow() } else play(); show() }
    /** the next paragraph; or back to this one's start, and to the one before when already there */
    fun skip(d: Int) { if (!active || pieces.isEmpty()) return; val p = pieces[at.coerceIn(pieces.indices)].para; if (d > 0) { val j = pieces.indexOfFirst { it.para > p }; if (j >= 0) jump(j) else next(); return }
        val first = pieces.indexOfFirst { it.para == p }; if (at > first + 1) jump(first) else { val b = pieces.lastOrNull { it.para < p }; jump(if (b == null) 0 else pieces.indexOfFirst { it.para == b.para }) } }
    /** a press on a paragraph: on from it */
    fun from(ch: Int, para: Int) { val r = reader ?: return; val i = r.chapters.indexOfFirst { it.id == ch }; if (i < 0) return; val j = pieces.indexOfFirst { it.para >= para }; if (i == chapter && j >= 0) jump(j) else load(i, para) }
    private fun jump(j: Int) { quiet(); sounding = -1; at = j; playing = true; play(); show() }
    /** another engine, another voice, a name said another way: what is not heard yet is made again */
    fun again() { gen++; made.values.forEach { it.cancel() }; made.clear(); times.clear(); if (active) { val was = playing; jump(at); if (!was) pause() } }

    // the sleep timer

    var sleepAt by mutableStateOf<Double?>(null); private set; var sleepEnd by mutableStateOf(false); private set; private var sleeping: Job? = null
    /** minutes, 0 for the chapter's end, or none */
    fun sleep(m: Int?) { sleeping?.cancel(); sleeping = null; sleepAt = null; sleepEnd = m == 0; if (m != null && m > 0) { sleepAt = secs() + m * 60; sleeping = ui.launch { delay(m * 60_000L); pause(); sleepAt = null } } }

    // chapters

    private fun load(i: Int, para: Int) { val r = reader ?: return; val c = r.chapters.getOrNull(i) ?: return stop(); quiet(); sounding = -1; val mine = token; chapter = i; waiting = true; playing = true
        ui.launch { try { val (l, p) = words(c, r.novel); if (mine != token || reader !== r) return@launch; line = l; pieces = p; chunks = chunks(p, l); gen++; made.values.forEach { it.cancel() }; made.clear(); times.clear(); at = p.indexOfFirst { it.para >= para }.coerceAtLeast(0); waiting = false; show(); play(); Novels.prepare(i, r.chapters, r.novel.source, maxOf(3, r.s.prefs.ahead)) }
            catch (e: CancellationException) { throw e } catch (_: Exception) { if (mine == token) { r.toast("ما انفتح الفصل للقراءة الصوتية"); stop() } } } }
    private suspend fun words(c: Chapter, n: Novel): Pair<String, List<Piece>> { val t = Novels.text(c, n.source); return withContext(Dispatchers.Default) { c.line.tr to split(Replacer.apply(Translation.shown(t, c).readable, n.id)) } }
    private fun next() { val r = reader ?: return stop(); r.heard(chapter); if (sleepEnd) { quiet(); sounding = -1; pause(); sleepEnd = false; return }; val i = chapter + 1; if (i !in r.chapters.indices) { quiet(); sounding = -1; playing = false; r.toast("وصلت لآخر فصل منشور"); show(); return }; r.follow(i); load(i, 0) }

    // the sound

    private fun chunkOf(p: Int) = chunks.indexOfFirst { p >= it.lo && p < it.hi }.coerceAtLeast(0)
    private fun make(c: Int): Deferred<Said> = made.getOrPut(c) { val k = chunks[c]; val t = pieces.subList(k.lo, k.hi).map { it.text }; val g = gen; val n = reader?.novel?.id ?: 0
        ui.async(SupervisorJob()) { val s = render(k.text, t, n, ::tell); if (s is Said.Sound) { val x = withContext(Dispatchers.Default) { VoiceAlign.times(s.s.env, s.s.seconds, k.weights, k.strengths) }; if (gen == g) times[c] = if (k.lead.isEmpty()) x else x.drop(1) }; s } }
    /** Gemini's sound, else its diacritics for the phone's voice, else the text as it is. */
    private suspend fun render(text: String, t: List<String>, novel: Int, tell: (String) -> Unit): Said { var e = Voice.engine; if (Gemini.refused) e = Voice.Engine.Phone
        if (e == Voice.Engine.Gemini) { // the vowels first: a voice left to guess them stumbles, on the names most of all
            try { return Said.Sound(Voice.audio(full(text, t, novel))) } catch (x: Gemini.BadKey) { tell(x.say); return Said.Words(t, false) } catch (_: Gemini.Offline) { tell("ما فيه اتصال، أكمل بصوت الجوال"); return Said.Words(t, false) } catch (_: Gemini.Exhausted) { tell("خلص حد Gemini المجاني لليوم، أكمل بصوت الجوال مع تشكيل Gemini") } catch (_: NovelError) {}; e = Voice.Engine.Tashkeel }
        if (e == Voice.Engine.Tashkeel && isArabic(text)) try { return Said.Words(Voice.voweled(t, novel), true) } catch (_: NovelError) { tell("ما قدرت أشكّل النص، أكمل بصوت الجوال") }; return Said.Words(t, false) }
    /** the stretch with its sentences voweled in their places; as it was when that can't be had */
    private suspend fun full(text: String, t: List<String>, novel: Int): String { if (!isArabic(text)) return text; val d = try { Voice.voweled(t, novel) } catch (_: NovelError) { return text }; val o = StringBuilder(); var i = 0; for ((a, b) in t.zip(d)) { val k = text.indexOf(a, i); if (k < 0) continue; o.append(text, i, k).append(b); i = k + a.length }; return o.append(text, i, text.length).toString() }
    private fun tell(s: String) { if (active && told.add(s)) reader?.toast(s) }
    /** the next two are made while this one is heard; at the chapter's end, the next chapter's first */
    private fun ahead(c: Int) { if (Voice.engine == Voice.Engine.Phone) return; for (k in c + 1..c + 2) if (k in chunks.indices) make(k); val r = reader ?: return; val n = r.chapters.getOrNull(chapter + 1); if (c + 2 < chunks.size || n == null) return; ui.launch { try { val (l, p) = words(n, r.novel); val k = chunks(p, l).firstOrNull() ?: return@launch; render(k.text, p.subList(k.lo, k.hi).map { it.text }, r.novel.id) {} } catch (e: CancellationException) { throw e } catch (_: Exception) {} } }

    /** the chunk whose sound is on, or -1 */
    private var sounding = -1
    private fun play() { if (!active || !playing) return; if (at !in pieces.indices || chunks.isEmpty()) return next(); val c = chunkOf(at); val mine = token; val d = make(c); ahead(c); waiting = !d.isCompleted
        ui.launch { val s = try { d.await() } catch (_: CancellationException) { return@launch }; if (mine != token || !playing) { if (mine == token) waiting = false; return@launch }; waiting = false; begin(c, s, mine) } }
    private fun begin(c: Int, s: Said, mine: Int) { val k = chunks[c]; val sp = host.speaker ?: return
        when (s) { is Said.Sound -> { now = Voice.Engine.Gemini; sounding = c; val top = at == k.lo && c == 0; val t = times[c]?.getOrNull(at - k.lo)
                // from the chapter's very start the name is heard first; elsewhere from the sentence's own place
                sp.play(s.s.file, if (top) 0.0 else t ?: maxOf(0.0, k.starts[at - k.lo] * s.s.seconds - 0.15), speed.toFloat()) { ok -> if (mine != token) return@play; tick?.cancel(); tick = null; sounding = -1; if (!ok) { begin(c, Said.Words(pieces.subList(k.lo, k.hi).map { it.text }, false), mine) } else { at = k.hi; if (at >= pieces.size) next() else play() } }; mark(); follow() }
            is Said.Words -> { now = if (s.marked) Voice.Engine.Tashkeel else Voice.Engine.Phone; sounding = -1; if (c == 0 && at == 0 && line.isNotEmpty()) speak(line, mine) { piece(c, s, mine) } else piece(c, s, mine) } } }
    private fun speak(t: String, mine: Int, then: () -> Unit) { val lang = if (isArabic(t)) "ar" else "en"; host.speaker?.say(t, lang, voice(lang), speed.toFloat()) { ok -> if (mine != token || !playing) return@say; if (ok) then() else { reader?.toast("ما فيه صوت للقراءة في جوالك"); stop() } } }
    private fun piece(c: Int, s: Said.Words, mine: Int) { val k = chunks[c]; if (at >= pieces.size) return next(); if (at !in k.lo until k.hi) return play(); mark(); val last = at + 1 >= pieces.size || pieces[at + 1].para != pieces[at].para; speak(s.l[at - k.lo], mine) { at++; ui.launch { delay(if (last) 280 else 60); if (mine == token && playing) piece(c, s, mine) } } }
    /** while Gemini's sound plays, the mark follows it */
    private fun follow() { tick?.cancel(); tick = ui.launch { while (true) { delay(80); val c = sounding; val k = chunks.getOrNull(c) ?: return@launch; val sp = host.speaker ?: return@launch; val t = times[c]; val x = sp.at; var j = k.lo; if (t != null && t.size == k.hi - k.lo) t.forEachIndexed { i, s -> if (x + 0.06 >= s) j = k.lo + i } else { val sh = if (sp.length > 0) x / sp.length else 0.0; k.starts.forEachIndexed { i, s -> if (sh + 0.004 >= s) j = k.lo + i } }; if (j != at) { at = j; mark() } } } }
    private fun mark() { val r = reader ?: return; val p = pieces.getOrNull(at) ?: return; val c = r.chapters.getOrNull(chapter) ?: return; r.clock.touch(); r.page.call("JR.ttsMark(id, p, s, e)", "id" to c.id, "p" to p.para, "s" to p.s, "e" to p.e) }
    private fun show() { val r = reader ?: return; val c = r.chapters.getOrNull(chapter) ?: return; host.speaker?.shown(c.line.tr, r.novel.title, Library.state.book(r.book)?.cover, playing) }

    // the words

    private val sentence = Regex("[^.!?؟…\\n]+[.!?؟…]*[\"»”'’)\\]]*"); private val comma = Regex("[^،,؛;:]+[،,؛;:]*")
    /** A chapter's paragraphs cut into sentences, with their places in the page's own text (no tatweel), so the page marks exactly what is read. Long ones are cut again at their commas. */
    fun split(l: List<String>): List<Piece> = l.flatMapIndexed { i, raw -> if (raw.startsWith("\uFFFC")) emptyList() else { val t = raw.replace("ـ", ""); sentence.findAll(t).flatMap { m -> if (m.value.length > 260) comma.findAll(m.value).map { it.range.first + m.range.first to it.range.last + 1 + m.range.first } else sequenceOf(m.range.first to m.range.last + 1) }.mapNotNull { (a, b) -> var s = a; var e = b; while (s < e && t[s].isWhitespace()) s++; while (e > s && t[e - 1].isWhitespace()) e--; val x = t.substring(s, e)
        // one with no letters at all (a row of stars) is not read
        if (x.any { it.isLetter() }) Piece(i, s, e, x) else null }.toList() } }
    /** Whole paragraphs together: the first about 1,400 letters, so the reading starts soon, the ones after it about 3,600 (Google counts the times it is asked, not the letters). A longer paragraph is cut between its sentences. */
    fun chunks(p: List<Piece>, lead: String): List<Chunk> { val out = ArrayList<Chunk>(); fun ends(i: Int): Boolean { return i + 1 == p.size || p[i + 1].para != p[i].para }; fun pause(i: Int): Double { return if (ends(i)) 0.4 else if (p[i].text.last() in "،,؛;:") 0.1 else 0.25 }
        fun make(lo: Int, hi: Int) { val ld = if (out.isEmpty()) lead else ""; val b = StringBuilder(if (ld.isEmpty()) "" else "$ld.\n\n"); for (i in lo until hi) { if (i > lo) b.append(if (p[i].para == p[i - 1].para) " " else "\n\n"); b.append(p[i].text) }; val lw = if (ld.isEmpty()) 0.0 else ld.length + 10.0; val ws = (lo until hi).map { VoiceAlign.weight(p[it].text, ends(it)) }; val total = maxOf(1.0, lw + ws.sum()); var acc = lw
            out.add(Chunk(lo, hi, ld, b.toString(), ws.map { w -> (acc / total).also { acc += w } }, (if (ld.isEmpty()) emptyList() else listOf(VoiceAlign.weight(ld, true))) + ws, ((if (ld.isEmpty()) emptyList() else listOf(0.5)) + (lo until hi).map(::pause)).dropLast(1))) }
        var lo = 0; var size = 0; for (i in p.indices) { val n = p[i].text.length; val para = i > lo && p[i].para != p[i - 1].para; val one = out.isEmpty(); if (i > lo && (para && size >= (if (one) 1400 else 3600) || size + n > if (one) 2600 else 4800)) { make(lo, i); lo = i; size = 0 }; size += n + 1 }; if (lo < p.size) make(lo, p.size); return out }

    fun label(s: Double) = (if (s == Math.rint(s)) "${s.toInt()}" else "$s") + "×"
    /** under the buttons: who reads, how fast, when it sleeps */
    val caption: String get() = listOfNotNull(if (waiting && playing) "Gemini يجهّز الصوت…".tr.takeIf { Voice.engine != Voice.Engine.Phone } else if (Voice.engine != Voice.Engine.Phone) when (now) { Voice.Engine.Gemini -> "Gemini · " + Voice.name; Voice.Engine.Tashkeel -> "صوت الجوال · تشكيل Gemini".tr; else -> "صوت الجوال".tr } else null, speed.takeIf { it != 1.0 }?.let(::label), sleepAt?.let { "نوم بعد {} د".put("${maxOf(1, Math.round((it - secs()) / 60).toInt())}") }, if (sleepEnd) "نوم آخر الفصل".tr else null).joinToString(" · ")
    fun menu(): List<Item> = buildList { val r = reader
        if (Gemini.has) { add(More("القارئ", Ic.Wave) { Voice.Engine.entries.map { e -> Pick(e.title, e == Voice.engine) { Voice.engine = e; again() } } }); if (Voice.engine == Voice.Engine.Gemini) add(More("صوت Gemini", Ic.Speaker, Voice::picks)); if (r != null) add(Pick("نطق الأسماء", icon = Ic.Text) { Says.open(r.novel.id, r.novel.title) }) } else add(Pick("صوت عربي أدق: مفتاح Gemini", icon = Ic.Key) { Voice.settings() })
        add(Rule); add(More("السرعة", Ic.Forward) { speeds.map { s -> Pick(label(s), s == speed, plain = true) { speed = s } } }); fun phone(lang: String, t: String) { add(More(t, Ic.Phone) { val l = host.speaker?.voices(lang) ?: emptyList(); listOf<Item>(Pick("الأفضل في الجوال", voice(lang).isEmpty()) { setVoice(lang, "") }) + l.take(24).map { (id, n) -> Pick(n, id == voice(lang), plain = true) { setVoice(lang, id) } } }) }; phone("ar", "صوت الجوال العربي"); phone("en", "صوت الجوال الإنجليزي")
        add(More("مؤقت النوم", Ic.Moon) { listOf<Item>(Pick("بدون", sleepAt == null && !sleepEnd) { sleep(null) }, Pick("آخر الفصل", sleepEnd) { sleep(0) }) + listOf(15, 30, 45, 60).map { m -> Pick(Words.cnt(m, Words.minutes), plain = true) { sleep(m) } } }) }
}
