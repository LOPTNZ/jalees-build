package com.abdullah.jalees

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.ConnectivityManager
import com.googlecode.tesseract.android.TessBaseAPI
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import kotlin.concurrent.thread
import kotlin.math.roundToInt

/** The words in a photographed page, read on the phone (Tesseract, Arabic and English). A small Arabic model comes with the app; the most accurate one is fetched once (about 12 MB). */
object Ocr {
    private const val BEST = "https://github.com/tesseract-ocr/tessdata_best/raw/main/ara.traineddata"
    private var api: TessBaseAPI? = null; @Volatile private var fetching = false
    private fun dir(c: Context) = File(c.filesDir, "ocr"); private fun best(c: Context) = File(dir(c), "ara-best.traineddata")

    @Synchronized fun read(c: Context, bytes: ByteArray): String? {
        val b = BitmapFactory.decodeByteArray(bytes, 0, bytes.size) ?: return null; val t = api ?: start(c) ?: return null; if (!best(c).exists()) better(c)
        return try { t.setImage(fit(b)); val raw = t.getUTF8Text() ?: ""; t.clear(); tidy(raw) } catch (_: Throwable) { null }
    }
    /** it reads best with text of a sensible size */
    private fun fit(b: Bitmap): Bitmap { val long = maxOf(b.width, b.height); val k = if (long < 1200) 2f else if (long > 2800) 2800f / long else return b; return Bitmap.createScaledBitmap(b, (b.width * k).roundToInt().coerceAtLeast(1), (b.height * k).roundToInt().coerceAtLeast(1), true) }
    /** the lines of a paragraph joined; paragraphs on lines of their own */
    private fun tidy(s: String) = s.replace("\r", "").split(Regex("\n\\s*\n")).map { p -> p.split('\n').map { it.trim() }.filter { it.isNotEmpty() }.joinToString(" ") }.filter { it.isNotEmpty() }.joinToString("\n")
    private fun start(c: Context): TessBaseAPI? { val td = File(dir(c), "tessdata").apply { mkdirs() }
        try { val a = File(td, "ara.traineddata"); if (best(c).exists()) { if (a.length() != best(c).length()) best(c).copyTo(a, overwrite = true) } else if (a.length() == 0L) bring(c, "ara", a); File(td, "eng.traineddata").let { if (it.length() == 0L) bring(c, "eng", it) } } catch (_: Exception) { return null }
        val t = TessBaseAPI(); if (!t.init(dir(c).absolutePath, "ara+eng")) { t.recycle(); return null }; t.pageSegMode = TessBaseAPI.PageSegMode.PSM_AUTO; api = t; return t }
    private fun bring(c: Context, l: String, to: File) { val part = File(to.path + ".part"); c.assets.open("tessdata/$l.traineddata").use { i -> part.outputStream().use { i.copyTo(it) } }; if (!part.renameTo(to)) { to.delete(); part.renameTo(to) } }
    private fun better(c: Context) { if (fetching) return; if (c.getSystemService(ConnectivityManager::class.java)?.let { it.activeNetwork == null || it.isActiveNetworkMetered } != false) return; fetching = true; val app = c.applicationContext
        thread(name = "jalees-words", isDaemon = true) { val part = File(dir(app), "ara-best.part"); try { (URL(BEST).openConnection() as HttpURLConnection).run { connectTimeout = 20_000; readTimeout = 60_000; if (responseCode == 200) { inputStream.use { i -> part.outputStream().use { i.copyTo(it) } }
            // a real model is several megabytes; anything else (an error's page) is dropped
            if (part.length() > 4_000_000 && part.renameTo(best(app))) synchronized(Ocr) { api?.recycle(); api = null } }; disconnect() } } catch (_: Exception) {} finally { part.delete(); fetching = false } } }
}
