package com.abdullah.jalees

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Color
import android.os.ParcelFileDescriptor
import android.print.PrintAttributes
import android.print.PrintInto
import android.util.Log
import android.view.View
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.viewinterop.AndroidView
import jalees.web.Net
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.delay
import kotlinx.coroutines.withTimeoutOrNull
import java.io.File

/** Jalees's own written pages (the book's summary): shown small, and printed on A4. */
@SuppressLint("SetJavaScriptEnabled")
object Sheets {
    /** ready once its fonts and pictures are (evaluateJavascript waits for no promise, so it is asked again until then) */
    private const val READY = "(function(){if(!window.JR0){window.JR0=1;document.fonts.ready.then(function(){return Promise.all([].map.call(document.images,function(i){return i.decode?i.decode().catch(function(){}):0}))}).then(function(){window.JR0=2})}return window.JR0==2?document.documentElement.scrollHeight:0})()"
    private fun view(c: Context, loaded: (WebView) -> Unit) = WebView(c).apply { settings.javaScriptEnabled = true; settings.allowFileAccess = false; settings.allowContentAccess = false; settings.textZoom = 100; settings.useWideViewPort = true; settings.loadWithOverviewMode = true; isVerticalScrollBarEnabled = false; isHorizontalScrollBarEnabled = false; setBackgroundColor(Color.TRANSPARENT)
        webViewClient = object : WebViewClient() { override fun shouldInterceptRequest(v: WebView, r: WebResourceRequest) = Home.answer(c, r, ""); override fun shouldOverrideUrlLoading(v: WebView, r: WebResourceRequest) = true; override fun onPageFinished(v: WebView, url: String) = loaded(v); override fun onRenderProcessGone(v: WebView, d: android.webkit.RenderProcessGoneDetail): Boolean { (v.parent as? android.view.ViewGroup)?.removeView(v); v.destroy(); return true } } }
    private fun WebView.put(html: String) = loadDataWithBaseURL("${Net.HOME}/", html, "text/html", "utf-8", null)
    private fun WebView.height(tries: Int = 40, then: (Float) -> Unit) { evaluateJavascript(READY) { v -> val n = v?.toFloatOrNull() ?: 0f; if (n > 0 || tries == 0) then(n) else postDelayed({ height(tries - 1, then) }, 100) } }

    suspend fun print(c: Context, html: String, to: File): Boolean { val ready = CompletableDeferred<Boolean>(); val w = view(c) { v -> v.height { ready.complete(it > 0) } }; w.put(html)
        try { if (withTimeoutOrNull(20_000) { ready.await() } != true) return false; delay(150); val done = CompletableDeferred<Boolean>()
            val how = PrintAttributes.Builder().setMediaSize(PrintAttributes.MediaSize.ISO_A4).setResolution(PrintAttributes.Resolution("jalees", "jalees", 300, 300)).setMinMargins(PrintAttributes.Margins.NO_MARGINS).build()
            return ParcelFileDescriptor.open(to, ParcelFileDescriptor.MODE_READ_WRITE or ParcelFileDescriptor.MODE_CREATE or ParcelFileDescriptor.MODE_TRUNCATE).use { f -> try { PrintInto.file(w.createPrintDocumentAdapter("jalees"), how, f) { done.complete(it) } } catch (e: LinkageError) { Log.w("jalees", "print", e); done.complete(false) }; withTimeoutOrNull(60_000) { done.await() } == true } && to.length() > 0
        } finally { w.destroy() } }

    @Composable fun Shown(html: String, k: Float, m: Modifier, tall: (Float) -> Unit) = AndroidView({ c -> view(c) { v -> v.height { if (it > 0) tall(it) } }.apply { importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS; setOnTouchListener { _, _ -> true } } }, m, onRelease = { it.destroy() }) { w -> if (w.tag != html) { w.tag = html; w.put(html) } }
}
