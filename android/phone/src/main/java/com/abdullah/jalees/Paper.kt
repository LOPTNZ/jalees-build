package com.abdullah.jalees

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.Rect
import android.os.Handler
import android.os.Looper
import android.util.Log
import android.view.ActionMode
import android.view.Menu
import android.view.MenuItem
import android.view.PixelCopy
import android.view.View
import android.webkit.ConsoleMessage
import android.webkit.JavascriptInterface
import android.webkit.RenderProcessGoneDetail
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.viewinterop.AndroidView
import jalees.base.JObj
import jalees.base.Json
import jalees.base.jobj
import jalees.reader.Page
import jalees.reader.Served
import jalees.web.Net
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger
import kotlin.coroutines.resume

/** The app's own addresses ([Net.HOME]/…), answered from the phone: the pages' files, and what is kept beside them. Nothing else is opened from these pages. */
object Home {
    private val none get() = WebResourceResponse("text/plain", "utf-8", 404, "Not found", emptyMap(), "".byteInputStream())
    /** [head]: what goes first in an html page; safe edges are given by the app (not every phone's web view knows them) */
    fun answer(c: Context, r: WebResourceRequest, head: String): WebResourceResponse {
        val u = r.url.toString(); val p = r.url.path?.trimStart('/') ?: ""; if (!u.startsWith(Net.HOME + "/") || ".." in p) return none
        if (p.substringBefore('/') in listOf("epub", "pic", "userfonts", "img")) return Served.read(u)?.let { d -> WebResourceResponse(if (p.startsWith("pic/") || p.startsWith("img/")) picture(d) else EnginePage.kind(p), "utf-8", 200, "OK", mapOf("Access-Control-Allow-Origin" to "*", "Cache-Control" to "no-store"), d.inputStream()) } ?: none
        return try { val s = c.assets.open("www/$p"); fun text(f: (String) -> String) = f(s.use { it.readBytes().toString(Charsets.UTF_8) }).byteInputStream()
            WebResourceResponse(EnginePage.kind(p), "utf-8", when { p.endsWith(".html") -> text { it.replaceFirst("<head>", "<head>$head") }; p == "reader/reader.css" || p == "reader/reader.js" -> text(::edges); else -> s }) } catch (_: java.io.IOException) { none }
    }
    fun edges(s: String) = s.replace(Regex("env\\(safe-area-inset-(top|bottom|left|right)(,0px)?\\)")) { "var(--sa${it.groupValues[1][0]},0px)" }
    private fun picture(d: ByteArray) = if (d.size > 12 && d[0] == 0x89.toByte()) "image/png" else if (d.size > 12 && d[8] == 'W'.code.toByte()) "image/webp" else if (d.size > 3 && d[0] == 'G'.code.toByte()) "image/gif" else "image/jpeg"
}

/** The reading page: the iPhone's own (Wird/www/reader), with android/page/android.js for the finger. */
@SuppressLint("SetJavaScriptEnabled", "ViewConstructor", "JavascriptInterface")
class PhonePage(private val c: Context, private val said: (JObj) -> Unit) : Page {
    private val main = Handler(Looper.getMainLooper()); private val waiting = ConcurrentHashMap<Int, CompletableDeferred<Any?>>(); private val count = AtomicInteger(); private var gone = false
    private val web = object : WebView(c) {
        // the bar over selected words is Jalees's own (SelectionBar): the phone's stays empty, its handles remain
        override fun startActionMode(cb: ActionMode.Callback?, type: Int): ActionMode? = super.startActionMode(Empty(cb), type)
        override fun startActionModeForChild(v: View?, cb: ActionMode.Callback?, type: Int): ActionMode? = super.startActionModeForChild(v, Empty(cb), type)
    }.apply {
        settings.javaScriptEnabled = true; settings.allowFileAccess = false; settings.allowContentAccess = false; settings.textZoom = 100; settings.setSupportZoom(false); setBackgroundColor(Color.TRANSPARENT); isVerticalScrollBarEnabled = false; isHorizontalScrollBarEnabled = false; overScrollMode = View.OVER_SCROLL_NEVER
        // (it fills its place: «as tall as what is in it», Compose's own, made the page believe the phone lay on its side, in two columns)
        layoutParams = android.view.ViewGroup.LayoutParams(android.view.ViewGroup.LayoutParams.MATCH_PARENT, android.view.ViewGroup.LayoutParams.MATCH_PARENT)
        addJavascriptInterface(Talk(), "Jalees")
        webChromeClient = object : WebChromeClient() { override fun onConsoleMessage(m: ConsoleMessage): Boolean { Log.w("jalees", "page: ${m.message()} (${m.lineNumber()})"); return true } }
        webViewClient = object : WebViewClient() {
            override fun shouldInterceptRequest(v: WebView, r: WebResourceRequest): WebResourceResponse = Home.answer(c, r, "")
            override fun shouldOverrideUrlLoading(v: WebView, r: WebResourceRequest) = true
            // the phone took its memory back: the page is made again, and says it is ready
            override fun onRenderProcessGone(v: WebView, d: RenderProcessGoneDetail): Boolean { Log.w("jalees", "page gone"); said(jobj("t" to "lost")); return true }
        }
        loadUrl("${Net.HOME}/reader/reader.html")
    }
    private class Empty(private val of: ActionMode.Callback?) : ActionMode.Callback2() {
        override fun onCreateActionMode(m: ActionMode, menu: Menu) = of?.onCreateActionMode(m, menu).let { menu.clear(); true }
        override fun onPrepareActionMode(m: ActionMode, menu: Menu): Boolean { menu.clear(); return true }
        override fun onActionItemClicked(m: ActionMode, i: MenuItem) = false
        override fun onDestroyActionMode(m: ActionMode) { of?.onDestroyActionMode(m) }
    }
    private inner class Talk {
        @JavascriptInterface fun said(s: String) { val o = Json.obj(s) ?: return; main.post { if (!gone) this@PhonePage.said(o) } }
        @JavascriptInterface fun done(id: Int, s: String) { waiting.remove(id)?.complete(Json.parseOrNull(s)) }
    }
    private fun js(body: String, a: Array<out Pair<String, Any?>>) = "(function(${a.joinToString(",") { it.first }}){$body})(${a.joinToString(",") { Json.write(it.second).replace("\u2028", "\\u2028").replace("\u2029", "\\u2029") }})"
    override fun call(js: String, vararg a: Pair<String, Any?>) { if (!gone) web.evaluateJavascript(js(js, a) + ";0", null) }
    override suspend fun ask(js: String, vararg a: Pair<String, Any?>): Any? { if (gone) return null; val id = count.incrementAndGet(); val d = CompletableDeferred<Any?>(); waiting[id] = d; web.evaluateJavascript("(function(){var v=null;try{v=" + js("return $js", a) + "}catch(e){console.error(e.message)}Jalees.done($id,JSON.stringify(v===undefined?null:v))})();0", null); return try { withTimeoutOrNull(4000) { d.await() } } finally { waiting.remove(id) } }
    override suspend fun shot(): ImageBitmap? { val w = (c as? android.app.Activity)?.window ?: return null; if (web.width <= 0 || web.height <= 0 || !web.isAttachedToWindow) return null; val at = IntArray(2); web.getLocationInWindow(at); val b = try { Bitmap.createBitmap(web.width, web.height, Bitmap.Config.ARGB_8888) } catch (_: OutOfMemoryError) { return null }
        return suspendCancellableCoroutine { k -> try { PixelCopy.request(w, Rect(at[0], at[1], at[0] + web.width, at[1] + web.height), b, { r -> if (k.isActive) k.resume(if (r == PixelCopy.SUCCESS) b.asImageBitmap() else null) }, main) } catch (_: IllegalArgumentException) { if (k.isActive) k.resume(null) } } }
    override fun moves(how: String) = call("JaleesMoves(h)", "h" to how)
    @Composable override fun View(m: Modifier) = AndroidView({ (web.parent as? android.view.ViewGroup)?.removeView(web); web }, m)
    override fun close() { gone = true; main.postDelayed({ web.destroy() }, 400) }
}
