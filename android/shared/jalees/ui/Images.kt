package jalees.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.ImageBitmap
import jalees.data.Library
import jalees.novels.Fetcher
import jalees.novels.browser
import jalees.novels.hostOf
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.withContext
import java.util.LinkedHashMap
import java.util.concurrent.Executors

/** His pictures, decoded away from the screen and kept while there is room: a cover (1200 px at most) and its soft band (tiny, blurred once). */
object Images {
    private const val ROOM = 160L * 1024 * 1024
    private var used = 0L
    private val kept = object : LinkedHashMap<String, ImageBitmap>(64, 0.75f, true) {}
    private val queue = Executors.newFixedThreadPool(2) { r -> Thread(r, "jalees.decode").apply { isDaemon = true; priority = Thread.NORM_PRIORITY - 1 } }.asCoroutineDispatcher()
    /** drawn at once in the preview, where a picture is taken of the first frame */
    var eager = false

    @Synchronized fun get(key: String): ImageBitmap? = kept[key]
    @Synchronized private fun put(key: String, b: ImageBitmap) {
        kept.put(key, b)?.let { used -= cost(it) }; used += cost(b)
        val it = kept.entries.iterator()
        while (used > ROOM && it.hasNext()) { val e = it.next(); if (e.key == key) continue; used -= cost(e.value); it.remove() }
    }
    private fun cost(b: ImageBitmap) = b.width * b.height * 4L
    @Synchronized fun forget(id: String? = null) { if (id == null) { kept.clear(); used = 0 } else for (k in listOf(id, "soft:$id")) kept.remove(k)?.let { used -= cost(it) } }

    fun make(key: String): ImageBitmap? {
        get(key)?.let { return it }
        val soft = key.startsWith("soft:")
        val bytes = Library.imageBytes(key.removePrefix("soft:")) ?: return null
        val b = (if (soft) host.decode(bytes, 60)?.let(::blur) else host.decode(bytes, 1200)) ?: return null
        put(key, b); return b
    }
    /** a picture from the web, asked for off the screen's thread */
    suspend fun web(url: String): ImageBitmap? = get("web:$url") ?: withContext(Dispatchers.IO) { (if (url.startsWith("http") && Fetcher.wants(hostOf(url))) browser?.picture(url) else jalees.web.Net.bytes(url))?.let { host.decode(it, 700) } }?.also { put("web:$url", it) }
    suspend fun load(key: String): ImageBitmap? = get(key) ?: withContext(queue) { make(key) }

    /** Three passes of a small box: close to the iPhone's gaussian of 2 on 60 pixels. */
    private fun blur(b: ImageBitmap): ImageBitmap {
        val w = b.width; val h = b.height; var a = IntArray(w * h).also { b.readPixels(it) }
        repeat(3) { a = pass(pass(a, w, h, true), w, h, false) }
        return host.bitmap(a, w, h)
    }
    private fun pass(a: IntArray, w: Int, h: Int, across: Boolean): IntArray {
        val o = IntArray(a.size)
        for (y in 0 until h) for (x in 0 until w) {
            var r = 0; var g = 0; var bl = 0; var n = 0
            for (d in -2..2) { val p = a[if (across) y * w + (x + d).coerceIn(0, w - 1) else (y + d).coerceIn(0, h - 1) * w + x]; r += p shr 16 and 255; g += p shr 8 and 255; bl += p and 255; n++ }
            o[y * w + x] = (255 shl 24) or (r / n shl 16) or (g / n shl 8) or (bl / n)
        }
        return o
    }
}

/** A kept picture by its id (null while it is being read, or when there is none). */
@Composable fun picture(id: String?, soft: Boolean = false): ImageBitmap? {
    if (id.isNullOrEmpty()) return null
    val key = if (soft) "soft:$id" else id
    if (Images.eager) return Images.make(key)
    val got = remember { mutableStateMapOf<String, ImageBitmap>() }
    LaunchedEffect(key) { if (key !in got) Images.load(key)?.let { got.clear(); got[key] = it } }
    return Images.get(key) ?: got[key]
}
