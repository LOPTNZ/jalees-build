package jalees.gemini

import jalees.base.*
import jalees.novels.Db
import jalees.novels.NovelError
import jalees.novels.secrets
import jalees.novels.secs
import kotlinx.coroutines.*
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.time.Instant
import java.time.ZoneId

/** Gemini with his own free keys from Google AI Studio (GeminiVoice.swift): it reads aloud, puts the diacritics in, translates. The keys stay in the phone's safe store, never in a backup or a log. The models are tried best first, and each key in his order; one whose daily allowance ran out rests until it starts again. */
object Gemini {
    data class Key(val id: String, val label: String, val key: String)
    /** in the order they are used */
    var keys: List<Key> get() = (Json.parseOrNull(secrets.get("gemini.keys") ?: "") as? List<*>)?.mapNotNull { @Suppress("UNCHECKED_CAST") (it as? JObj)?.let { o -> Key(o.str("id"), o.str("label"), o.str("key")) } } ?: emptyList()
        set(v) { secrets.set("gemini.keys", if (v.isEmpty()) null else Json.write(v.map { jobj("id" to it.id, "label" to it.label, "key" to it.key) })); bad.clear(); turn.intValue++ }
    /** turns when the keys change */
    val turn = androidx.compose.runtime.mutableIntStateOf(0)
    val has get() = Db.open && keys.isNotEmpty()
    /** Google said no to these (until the keys change or the app starts again) */
    private val bad = HashSet<String>(); val refused get() = keys.let { l -> l.isNotEmpty() && l.all { it.id in bad } }
    fun add(raw: String, label: String = ""): Boolean { val k = raw.trim(); val l = keys; if (k.isEmpty() || l.any { it.key == k }) return false; keys = l + Key(uid(), label.trim(), k); return true }
    fun remove(id: String) { keys = keys.filter { it.id != id }; for (m in voices + marks + writers) { Db.set("tts.out.$id.$m", null); Db.set("tts.outat.$id.$m", null) } }
    fun move(id: String, by: Int) { val l = keys.toMutableList(); val i = l.indexOfFirst { it.id == id }; if (i < 0 || i + by !in l.indices) return; java.util.Collections.swap(l, i, i + by); keys = l }
    /** shown with only its ends («AIza…x1y2»), never whole */
    fun mask(k: String) = if (k.length < 12) "••••••" else k.take(4) + "…" + k.takeLast(4)

    /** the speech models, most accurate first; the ones that write the diacritics in; the ones that translate and proofread (the server's list is the same) */
    val voices = listOf("gemini-3.8-flash-tts", "gemini-3.8-flash-lite-tts", "gemini-3.1-flash-tts-preview", "gemini-2.5-pro-preview-tts", "gemini-2.5-flash-preview-tts")
    val marks = listOf("gemini-3.1-flash-lite", "gemini-4-hydrogen", "gemini-3.5-flash-lite", "gemini-3.8-flash", "gemini-2.5-flash-lite")
    val writers = listOf("gemini-helium", "gemini-4-hydrogen", "gemini-3.8-flash", "gemini-3.6-flash", "gemini-3.5-flash-lite", "gemini-3.1-flash-lite")

    // allowances

    private fun outUntil(id: String, m: String) = Db.get("tts.out.$id.$m")?.toDoubleOrNull() ?: 0.0
    private fun out(id: String, m: String, until: Double) { if (outUntil(id, m) <= secs()) Db.set("tts.outat.$id.$m", "${secs().toLong()}"); Db.set("tts.out.$id.$m", "${until.toLong()}") }
    /** per-minute limits: a model rests for a bit, for one key */
    private val resting = HashMap<String, Double>()
    private fun usable(id: String, m: String) = id !in bad && outUntil(id, m) <= secs()
    /** Daily allowances start again at midnight in California; a minute is added to be safe. */
    fun nextReset(now: Double = secs()): Double = Instant.ofEpochSecond(now.toLong()).atZone(ZoneId.of("America/Los_Angeles")).let { it.toLocalDate().plusDays(1).atStartOfDay(it.zone).toEpochSecond() + 60.0 }
    val speechLeft get() = keys.let { l -> voices.any { m -> l.any { usable(it.id, m) } } }
    /** for the settings: working, refused, or out for today (since when, until when) */
    class State(val refused: Boolean, val since: Double? = null, val until: Double = 0.0)
    fun state(id: String): State { if (id in bad) return State(true); val o = voices.map { outUntil(id, it) }; return if (o.any { it <= secs() }) State(false) else State(false, voices.mapNotNull { Db.get("tts.outat.$id.$it")?.toDoubleOrNull() }.maxOrNull() ?: secs(), o.min()) }

    class Exhausted : NovelError("خلص حد Gemini المجاني لليوم"); class Offline : NovelError("ما فيه اتصال"); class BadKey : NovelError("مفتاح Gemini ما اشتغل، تأكد منه في الإعدادات ← القراءة الصوتية"); class NoKey : NovelError("ما فيه مفتاح Gemini")
    /** what came of one question to one model */
    sealed interface Answer<out T> { class Ok<T>(val v: T) : Answer<T>; object Daily : Answer<Nothing>; class Minute(val s: Double) : Answer<Nothing>; object Unsupported : Answer<Nothing>; object Bad : Answer<Nothing>; object Away : Answer<Nothing>; object Failed : Answer<Nothing> }

    /** Asked of the best model on every key, then of the next model. A minute's rest is waited for (up to [wait] seconds), a day's is not. */
    suspend fun <T> tried(models: List<String>, wait: Double, most: Int = 6, one: suspend (model: String, key: String) -> Answer<T>): T { var waited = 0.0; var failed = 0
        while (true) { currentCoroutineContext().ensureActive(); val l = keys; if (l.isEmpty()) throw NoKey(); if (l.all { it.id in bad }) throw BadKey(); var rest: Double? = null
            for (m in models) for (k in l) { if (!usable(k.id, m)) continue; val rk = k.id + "|" + m; val at = resting[rk] ?: 0.0; if (at > secs()) { rest = minOf(rest ?: at, at); continue }
                when (val a = one(m, k.key)) { is Answer.Ok -> return a.v; Answer.Daily -> out(k.id, m, nextReset()); is Answer.Minute -> { val r = secs() + a.s.coerceIn(5.0, 90.0); resting[rk] = r; rest = minOf(rest ?: r, r) }
                    // the model isn't offered: no key will do
                    Answer.Unsupported -> for (x in l) out(x.id, m, nextReset()); Answer.Bad -> { bad.add(k.id); if (l.all { it.id in bad }) throw BadKey() }; Answer.Away -> throw Offline(); Answer.Failed -> if (++failed > most) throw NovelError("Gemini ما ردّ زين، جرّب بعد شوي") } }
            val r = rest; if (r == null || waited >= wait) throw Exhausted(); val s = maxOf(1.0, r - secs()); waited += s; delay((s * 1000).toLong()) } }

    // the requests

    const val BASE = "https://generativelanguage.googleapis.com/v1beta/"
    /** (the tests put their own) -1: no connection */
    var wire: suspend (url: String, body: String, key: String, timeout: Int) -> Pair<Int, String> = { u, b, k, ms -> withContext(Dispatchers.IO) { try { (URL(u).openConnection() as HttpURLConnection).run { try { connectTimeout = 15_000; readTimeout = ms; requestMethod = "POST"; doOutput = true; setRequestProperty("Content-Type", "application/json"); setRequestProperty("x-goog-api-key", k); outputStream.use { it.write(b.toByteArray()) }; val c = responseCode; c to ((if (c >= 400) errorStream else inputStream)?.use { it.readBytes().toString(Charsets.UTF_8) } ?: "") } finally { disconnect() } } } catch (_: IOException) { -1 to "" } } }
    private fun isBad(raw: String) = "API_KEY_INVALID" in raw || "API key not valid" in raw || "API key expired" in raw
    fun classify(code: Int, raw: String): Answer<Nothing> = when { code == -1 -> Answer.Away; isBad(raw) -> Answer.Bad
        code == 429 -> if ("PerDay" in raw || "per day" in raw.lowercase() || "limit: 0" in raw) Answer.Daily else Answer.Minute(Regex("\"retryDelay\":\\s*\"([0-9.]+)s\"").find(raw)?.groupValues?.get(1)?.toDoubleOrNull() ?: 30.0)
        code == 401 || code == 403 -> if ("PERMISSION_DENIED" in raw && "model" !in raw.lowercase()) Answer.Bad else Answer.Unsupported; code == 400 || code == 404 -> Answer.Unsupported; else -> Answer.Failed }
    private fun said(raw: String, thoughts: Boolean = false) = Json.obj(raw)?.objs("candidates")?.firstOrNull()?.obj("content")?.objs("parts")?.filter { thoughts || !it.bool("thought") }?.joinToString("") { it.str("text") }

    /** One question with its instructions apart, answered as JSON of a shape. */
    suspend fun write(system: String, user: String, schema: JObj, temperature: Double, deep: Boolean): String = tried(writers, 180.0) { m, key ->
        // the newer models choose how long to think; the older ones how freely they write
        val cfg = jobj("responseMimeType" to "application/json") + if (Regex("helium|hydrogen|gemini-3\\.[5-9]").containsMatchIn(m)) jobj("thinkingConfig" to jobj("thinkingLevel" to if (deep) "HIGH" else "LOW")) else jobj("temperature" to temperature)
        fun body(u: String, c: JObj): String { return Json.write(jobj("systemInstruction" to jobj("parts" to listOf(jobj("text" to system))), "contents" to listOf(jobj("role" to "user", "parts" to listOf(jobj("text" to u)))), "generationConfig" to c)) }; val url = "${BASE}models/$m:generateContent"
        var (c, raw) = wire(url, body(user, cfg.with("responseSchema" to schema)), key, 300_000)
        // a model that takes no schema: the shape in words
        if (c == 400 && !isBad(raw)) wire(url, body("$user\n\nأعد JSON فقط: كائن فيه items قائمة عناصرها {\"i\": رقم, \"t\": نص}، وفيه title وterms وnote إن طُلبت.", jobj("responseMimeType" to "application/json")), key, 300_000).let { c = it.first; raw = it.second }
        if (c == 200) said(raw)?.takeIf { it.isNotEmpty() }?.let { Answer.Ok(it) } ?: Answer.Failed else classify(c, raw) }

    /** The same sentences with their diacritics, and the foreign names in them as they are said. */
    suspend fun diacritics(lines: List<String>, known: List<Say>): Pair<List<String>, List<Say>> = tried(marks, 0.0) { m, key ->
        val names = if (known.isEmpty()) "" else "\nهذه الأسماء شُكّلت من قبل، فاكتبها كما هي: " + known.take(80).joinToString("، ") { it.say }
        val ask = "شكّل كل نص في المصفوفة التالية تشكيلًا كاملًا صحيحًا بالعربية الفصحى مع علامات الإعراب في أواخر الكلمات، وانتبه للمبني للمجهول ولمخاطبة المؤنث.\nالأسماء الأجنبية (أشخاص وأماكن وتقنيات بلغتها) تُشكّل كما تُنطق في لغتها، ساكنة الآخر لا يدخلها الإعراب، بالحركات نفسها كلما تكررت.\nلا تغيّر حرفًا ولا كلمة ولا ترتيبًا ولا علامة ترقيم، ولا تضف ولا تحذف. النص غير العربي يبقى كما هو.$names\nأعد lines: النصوص المشكولة بالعدد والترتيب نفسيهما، وnames: كل اسم أجنبي ورد فيها، n كما كُتب وv مشكولًا كما يُنطق.\n${Json.write(lines)}"
        val text = jobj("type" to "STRING"); val (c, raw) = wire("${BASE}models/$m:generateContent", Json.write(jobj("contents" to listOf(jobj("role" to "user", "parts" to listOf(jobj("text" to ask)))), "generationConfig" to jobj("temperature" to 0, "responseMimeType" to "application/json", "responseSchema" to jobj("type" to "OBJECT", "required" to listOf("lines", "names"), "properties" to jobj("lines" to jobj("type" to "ARRAY", "items" to text), "names" to jobj("type" to "ARRAY", "items" to jobj("type" to "OBJECT", "required" to listOf("n", "v"), "properties" to jobj("n" to text, "v" to text)))))))), key, 90_000)
        if (c != 200) classify(c, raw) else said(raw, true)?.let(Json::obj)?.let { o -> o.strs("lines").takeIf { it.size == lines.size }?.let { l -> Answer.Ok(l to o.objs("names").map { Say(it.str("n").trim(), it.str("v").trim()) }) } } ?: Answer.Failed }

    private const val STYLE = "Professional audiobook narrator telling a story: natural, lively pace a little quicker than usual, the tone following the dialogue and the tension, short pauses between sentences."
    class Sound(val pcm: ByteArray, val rate: Int)
    /** A passage read aloud by one of Gemini's voices: 16-bit samples. */
    suspend fun speak(text: String, voice: String): Sound = tried(voices, 150.0) { m, key -> fun got(raw: String): Answer<Sound> { return Json.parseOrNull(raw)?.let(::audio)?.let(::samples)?.let { Answer.Ok(it) } ?: Answer.Failed }
        // the Interactions API (the current one), then generateContent for models that only answer there
        val (c, raw) = wire("${BASE}interactions", Json.write(jobj("model" to m, "input" to listOf(jobj("type" to "user_input", "content" to listOf(jobj("type" to "text", "text" to text, "annotations" to listOf(jobj("type" to "speech_metadata", "style" to STYLE)))))), "response_format" to jobj("type" to "audio"), "generation_config" to jobj("speech_config" to listOf(jobj("voice" to voice))))), key, 150_000)
        if (c == 200) got(raw) else if ((c == 400 || c == 404) && !isBad(raw)) { val (d, r) = wire("${BASE}models/$m:generateContent", Json.write(jobj("contents" to listOf(jobj("parts" to listOf(jobj("text" to "Read aloud as a calm, clear audiobook narrator, exactly as written:\n\n$text")))), "generationConfig" to jobj("responseModalities" to listOf("AUDIO"), "speechConfig" to jobj("voiceConfig" to jobj("prebuiltVoiceConfig" to jobj("voiceName" to voice)))))), key, 150_000); if (d == 200) got(r) else classify(d, r) } else classify(c, raw) }
    /** the audio in an answer, whichever API gave it: the last «audio» content's data, or an inlineData part */
    private fun audio(x: Any): ByteArray? { var found: String? = null
        fun walk(v: Any?) { if (v is Map<*, *>) { if (v["type"] == "audio" && v["data"] is String) { found = v["data"] as String; return }; for (k in listOf("inlineData", "inline_data")) (v[k] as? Map<*, *>)?.get("data")?.let { if (it is String) { found = it; return } }; v.values.forEach(::walk) } else if (v is List<*>) v.forEach(::walk) }
        walk(x); return found?.let { try { java.util.Base64.getMimeDecoder().decode(it) } catch (_: IllegalArgumentException) { null } } }
    /** WAV with its header, or bare samples at 24 kHz */
    fun samples(d: ByteArray): Sound? { if (d.size <= 44) return null; if (String(d, 0, 4, Charsets.US_ASCII) != "RIFF") return Sound(d, 24_000); fun int(i: Int): Int { return (d[i].toInt() and 255) or ((d[i + 1].toInt() and 255) shl 8) or ((d[i + 2].toInt() and 255) shl 16) or ((d[i + 3].toInt() and 255) shl 24) }
        var rate = 24_000; var i = 12; while (i + 8 <= d.size) { val id = String(d, i, 4, Charsets.US_ASCII); val n = int(i + 4).let { if (it < 0) d.size else it }; if (id == "fmt " && i + 16 <= d.size) rate = int(i + 12).takeIf { it in 8_000..192_000 } ?: 24_000; if (id == "data") return Sound(d.copyOfRange(i + 8, minOf(d.size.toLong(), i + 8L + n).toInt()), rate); i = minOf(d.size.toLong(), i + 8L + n + n % 2).toInt() }
        return Sound(d.copyOfRange(44, d.size), rate) }
    /** a sentence's letters alone, to check that no word was changed: no marks, spaces or signs, one form for alef and for the last yaa */
    fun bare(s: String) = buildString { for (c in s) { if (c in '\u064B'..'\u065F' || c == '\u0670' || c == '\u0640' || !c.isLetterOrDigit()) continue; append(when (c) { '\u0622', '\u0623', '\u0625', '\u0671' -> '\u0627'; '\u0649' -> '\u064A'; else -> c }) } }
}
