package com.abdullah.jalees

import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.pdf.PdfRenderer
import android.os.Build
import android.os.ParcelFileDescriptor
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import jalees.novels.NovelError
import jalees.reader.Pdf

/** A PDF drawn by Android's own renderer: one page at a time. */
class PhonePdf(f: ParcelFileDescriptor) : Pdf {
    private val r = try { PdfRenderer(f) } catch (_: SecurityException) { f.close(); throw NovelError("هذا الملف محمي بكلمة سر، فك حمايته وأضفه مرة ثانية") } catch (_: java.io.IOException) { f.close(); throw NovelError("ما قدرت أفتح الملف") }
    private var shut = false; override val count = r.pageCount; private val sizes = HashMap<Int, Pair<Int, Int>>()
    private fun <T> page(i: Int, f: (PdfRenderer.Page) -> T): T? = synchronized(r) { if (shut) null else try { r.openPage(i).use(f) } catch (_: Exception) { null } catch (_: OutOfMemoryError) { null } }
    override fun size(i: Int) = sizes[i] ?: (page(i) { it.width to it.height } ?: (210 to 297)).also { sizes[i] = it }
    override fun draw(i: Int, width: Int): ImageBitmap? = page(i) { p -> val w = width.coerceIn(20, 3000); val h = (w.toLong() * p.height / maxOf(1, p.width)).toInt().coerceIn(1, 6000); val b = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888); b.eraseColor(Color.WHITE); p.render(b, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY); b.asImageBitmap() }
    /** (Android 15 and later look for words in a PDF by themselves) */
    override val finds get() = Build.VERSION.SDK_INT >= 35
    override fun find(q: String, i: Int): List<Rect> = if (Build.VERSION.SDK_INT < 35) emptyList() else page(i) { p -> val w = p.width.toFloat(); val h = p.height.toFloat(); p.searchText(q).mapNotNull { m -> m.bounds.firstOrNull()?.let { Rect(it.left / w, it.top / h, it.right / w, it.bottom / h) } } } ?: emptyList()
    override fun close() = synchronized(r) { if (!shut) { shut = true; r.close() } }
}
