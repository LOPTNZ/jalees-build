package jalees.web

import jalees.base.*
import java.io.ByteArrayOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.util.Base64

/** What answers the page's code that Jalees's sites and searches are written in (Wird/www/reader): a hidden web page on the phone. */
interface Engine {
    /** runs a piece of it and brings back what it returns (a JSON value), or null */
    suspend fun run(code: String, args: JObj): Any?
}
var engine: Engine? = null

object Net {
    /** the phone's own browser as it names itself: a site's check is tied to it, so everything asked for says the same */
    var agent: () -> String = { "Mozilla/5.0 (Linux; Android 15; Mobile) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/141.0.0.0 Mobile Safari/537.36" }
    val AGENT by lazy { agent() }
    private const val MOST = 25_000_000
    /** where the app's own pages stand (a name that is never on the web): www/, and /epub/<book>/<path inside it> */
    const val HOME = "https://app.jalees.invalid"

    fun text(url: String): String? = bytes(url)?.toString(Charsets.UTF_8)
    fun enc(s: String): String = java.net.URLEncoder.encode(s, "UTF-8").replace("+", "%20")

    /** What the book search's code asks for ({url, ua, as}), from https addresses only: {ok, status, text or dataurl}. */
    fun reply(o: JObj): JObj {
        val url = o.str("url"); if (!url.startsWith("https://", true)) return jobj("ok" to false, "status" to 0); val pic = o.str("as") == "dataurl"; var code = 0
        return try { (URL(url.replace(" ", "%20")).openConnection() as HttpURLConnection).run { try {
            connectTimeout = 15_000; readTimeout = 25_000; setRequestProperty("User-Agent", if (o.str("ua") == "app") "Jalees/2.0 (Android; reading tracker)" else AGENT); setRequestProperty("Accept-Language", "ar,en;q=0.8"); code = responseCode
            val d = (if (code >= 400) errorStream else inputStream)?.use { most(it, if (pic) 8_388_608 else MOST) }; val r = jobj("ok" to (code in 200..299 && d != null), "status" to code)
            if (d == null) r else if (pic) r.with("dataurl" to "data:${contentType?.substringBefore(';') ?: "image/jpeg"};base64," + Base64.getEncoder().encodeToString(d)) else r.with("text" to d.toString(Charsets.UTF_8)) } finally { disconnect() } } } catch (_: Exception) { jobj("ok" to false, "status" to code) }
    }
    private fun most(i: java.io.InputStream, n: Int): ByteArray? { val o = ByteArrayOutputStream(); val b = ByteArray(32768); while (true) { val k = i.read(b); if (k < 0) return o.toByteArray(); o.write(b, 0, k); if (o.size() > n) return null } }

    /** a file from the web (a picture), or null: on a thread of its own, never the screen's */
    fun bytes(url: String, referer: String? = null): ByteArray? {
        if (url.startsWith("data:")) return try { Base64.getMimeDecoder().decode(url.substringAfter(',', "")) } catch (_: IllegalArgumentException) { null }
        if (!url.startsWith("http")) return null
        return try {
            (URL(url).openConnection() as HttpURLConnection).run {
                connectTimeout = 15_000; readTimeout = 25_000; setRequestProperty("User-Agent", AGENT); referer?.let { setRequestProperty("Referer", it) }
                try { if (responseCode !in 200..299) null else inputStream.use { most(it, MOST) } } finally { disconnect() }
            }
        } catch (_: Exception) { null }
    }
}
