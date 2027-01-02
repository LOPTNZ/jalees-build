package com.abdullah.jalees

import android.annotation.SuppressLint
import android.content.Context
import android.util.Log
import android.webkit.JavascriptInterface
import android.webkit.RenderProcessGoneDetail
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebView
import android.webkit.WebViewClient
import jalees.base.JObj
import jalees.base.Json
import jalees.novels.Fetcher
import jalees.novels.NovelError
import jalees.novels.SiteRepo
import jalees.web.Engine
import jalees.web.Net
import kotlinx.coroutines.*
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger

/** The hidden page the sites' definitions and the book search run in (Wird/www/reader/engine.html). It opens nothing but the app's own files; what it needs from the web it asks Jalees for. */
@SuppressLint("StaticFieldLeak")
class EnginePage(private val app: Context) : Engine {
    private val main = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private var web: WebView? = null; private var ready = CompletableDeferred<Boolean>(); private var tried = 0
    private val waiting = ConcurrentHashMap<Int, CompletableDeferred<Any?>>(); private val count = AtomicInteger()

    override suspend fun run(code: String, args: JObj): Any? = withContext(Dispatchers.Main.immediate) {
        boot(); if (withTimeoutOrNull(10_000) { ready.await() } != true) throw NovelError("محرّك المواقع ما اشتغل، حاول مرة ثانية")
        ask(code, args)
    }
    /** the repository's definitions changed: the page again, with them */
    fun restart() { main.launch { if (web != null) { drop(); boot() } } }

    @SuppressLint("SetJavaScriptEnabled", "JavascriptInterface")
    private fun boot() { if (web != null) return
        web = WebView(app).apply { settings.javaScriptEnabled = true; settings.allowFileAccess = false; settings.allowContentAccess = false; addJavascriptInterface(Talk(), "Jalees"); webViewClient = Client(); loadUrl("${Net.HOME}/reader/engine.html") } }
    private fun drop() { web?.destroy(); web = null; if (ready.isCompleted) ready = CompletableDeferred(); for (k in waiting.keys.toList()) waiting.remove(k)?.complete(null) }

    /** one call: its names are its arguments, and what it returns (or promises) comes back as JSON; null when it fails */
    private suspend fun ask(code: String, args: JObj): Any? { val w = web ?: return null; val id = count.incrementAndGet(); val d = CompletableDeferred<Any?>(); waiting[id] = d; val names = args.keys.toList()
        w.evaluateJavascript("(function(a){(async function(${names.joinToString(",")}){$code\n})(${names.joinToString(",") { "a.$it" }}).then(function(v){Jalees.done($id,JSON.stringify(v===undefined?null:v))},function(e){Jalees.failed($id,String(e&&e.stack||e))})})(${js(args)});0", null)
        return try { withTimeoutOrNull(120_000) { d.await() } } finally { waiting.remove(id) } }
    private fun js(v: Any?) = Json.write(v).replace("\u2028", "\\u2028").replace("\u2029", "\\u2029")

    /** what the page says back (only this page has it, and it holds no one else's code but his repository's) */
    private inner class Talk {
        @JavascriptInterface fun done(id: Int, s: String) { waiting.remove(id)?.complete(Json.parseOrNull(s)) }
        @JavascriptInterface fun failed(id: Int, why: String) { Log.w("jalees", "sites: $why"); waiting.remove(id)?.complete(null) }
        @JavascriptInterface fun net(id: Int, s: String) { main.launch { val r = withContext(Dispatchers.IO) { Net.reply(Json.obj(s) ?: emptyMap()) }; web?.evaluateJavascript("JaleesNet($id,${js(r)});0", null) } }
    }
    private inner class Client : WebViewClient() {
        override fun shouldInterceptRequest(v: WebView, r: WebResourceRequest): WebResourceResponse = Home.answer(app, r, "<script>$BRIDGE</script><script src=\"speech.js\"></script><script src=\"translate.js\"></script>")
        override fun shouldOverrideUrlLoading(v: WebView, r: WebResourceRequest) = true
        override fun onPageFinished(v: WebView, url: String) { if (v !== web || ready.isCompleted) return; main.launch {
            for (s in SiteRepo.scripts()) ask(s, emptyMap())
            // the sites that are asked through the browser (their definition says needsBrowser)
            (ask("return window.SourceBrowserHosts ? SourceBrowserHosts() : []", emptyMap()) as? List<*>)?.let { Fetcher.declare(it.filterIsInstance<String>()) }
            (ask("return window.SourceCommentSites ? SourceCommentSites() : []", emptyMap()) as? List<*>)?.let { l -> @Suppress("UNCHECKED_CAST") jalees.novels.Comments.declare(l.mapNotNull { it as? JObj }) }
            tried = 0; ready.complete(true) } }
        /** once more, then those waiting hear of it */
        override fun onReceivedError(v: WebView, r: WebResourceRequest, e: WebResourceError) { if (!r.isForMainFrame || v !== web) return; if (tried++ == 0) v.postDelayed({ if (v === web) v.reload() }, 1000) else { val w = ready; drop(); w.complete(false); ready = CompletableDeferred(); tried = 0 } }
        /** the phone took its memory back: a new one is made when it is next needed */
        override fun onRenderProcessGone(v: WebView, d: RenderProcessGoneDetail): Boolean { if (v === web) drop() else v.destroy(); return true }
    }
    companion object {
        fun kind(p: String) = when (p.substringAfterLast('.').lowercase()) { "html" -> "text/html"; "xhtml" -> "application/xhtml+xml"; "js" -> "text/javascript"; "json" -> "application/json"; "css" -> "text/css"; "svg" -> "image/svg+xml"; "png" -> "image/png"; "jpg", "jpeg" -> "image/jpeg"; "gif" -> "image/gif"; "webp" -> "image/webp"; "woff2" -> "font/woff2"; "woff" -> "font/woff"; "ttf" -> "font/ttf"; "otf" -> "font/otf"; else -> "application/octet-stream" }
        /** the iPhone's «net» message, answered here */
        private const val BRIDGE = "(function(){var n=0,w={};window.JaleesNet=function(i,r){var f=w[i];delete w[i];if(f)f(r)};window.webkit={messageHandlers:{net:{postMessage:function(o){return new Promise(function(f){w[++n]=f;Jalees.net(n,JSON.stringify(o))})}}}}})()" }
}
