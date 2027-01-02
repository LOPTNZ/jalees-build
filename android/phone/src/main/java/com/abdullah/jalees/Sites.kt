package com.abdullah.jalees

import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.os.Bundle
import android.util.Base64
import android.view.MotionEvent
import android.webkit.CookieManager
import android.webkit.RenderProcessGoneDetail
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import jalees.base.*
import jalees.library.Sites
import jalees.novels.Answer
import jalees.novels.Browser
import jalees.novels.Fetcher
import jalees.novels.NU
import jalees.novels.Novel
import jalees.novels.hostOf
import jalees.ui.*
import jalees.web.Net
import kotlinx.coroutines.*
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.io.IOException
import kotlin.coroutines.resume

/** What a piece of code says in a page, as JSON, or null. */
suspend fun WebView.says(code: String): Any? = suspendCancellableCoroutine { c -> evaluateJavascript(code) { s -> if (c.isActive) c.resume(s?.let(Json::parseOrNull)) } }
@SuppressLint("SetJavaScriptEnabled") fun WebView.asBrowser() = apply { layoutParams = android.view.ViewGroup.LayoutParams(android.view.ViewGroup.LayoutParams.MATCH_PARENT, android.view.ViewGroup.LayoutParams.MATCH_PARENT); settings.javaScriptEnabled = true; settings.domStorageEnabled = true; settings.allowFileAccess = false; settings.allowContentAccess = false; settings.loadWithOverviewMode = true; settings.useWideViewPort = true; settings.builtInZoomControls = true; settings.displayZoomControls = false; CookieManager.getInstance().setAcceptThirdPartyCookies(this, true) }

/** The phone's own browser for the sites that ask for one (SiteGate.swift, WebFetcher.swift): he passes a site's check himself in a page he sees, and that visit's cookies serve the app's own requests; where a site still takes nothing but its own page's requests, they are made from it. Nothing here solves a check or goes around one. */
@SuppressLint("StaticFieldLeak")
class SiteBrowser(private val app: Context, private val screen: () -> MainActivity?) : Browser {
    private val jar get() = CookieManager.getInstance()
    override fun cookies(url: String): String? = try { jar.getCookie(url) } catch (_: Exception) { null }
    override fun keep(url: String, set: List<String>) { try { for (c in set) jar.setCookie(url, c) } catch (_: Exception) {} }

    /** checks he closed: for two minutes the site is not asked again, so a long download does not bring the page up for every chapter */
    private val rests = HashMap<String, Long>()
    override suspend fun pass(url: String): Boolean = withContext(Dispatchers.Main.immediate) { val h = hostOf(url); val s = screen()
        if (s == null || !s.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED) || SiteActivity.now != null || (rests[h] ?: 0) > System.currentTimeMillis()) return@withContext false
        val done = CompletableDeferred<Boolean>(); SiteActivity.open(s, SiteAsk("check", url) { done.complete(it == true) }); val ok = done.await(); jar.flush(); if (!ok) rests[h] = System.currentTimeMillis() + 120_000; ok }
    fun signIn(url: String) { val s = screen() ?: return; rests.remove(hostOf(url)); SiteActivity.open(s, SiteAsk("sign", url) { jar.flush() }) }

    private val one = Mutex(); private var web: WebView? = null; private var at = ""; private var loaded: CompletableDeferred<Unit>? = null
    private fun page(): WebView = web ?: WebView(app).asBrowser().also { w -> web = w; val d = app.resources.displayMetrics.density; w.layout(0, 0, (390 * d).toInt(), (700 * d).toInt())
        w.webViewClient = object : WebViewClient() {
            override fun shouldOverrideUrlLoading(v: WebView, r: WebResourceRequest) = r.url.scheme?.lowercase() !in listOf("http", "https")
            override fun onPageFinished(v: WebView, url: String) { loaded?.complete(Unit) }
            override fun onRenderProcessGone(v: WebView, d: RenderProcessGoneDetail): Boolean { v.destroy(); if (v === web) { web = null; at = "" }; loaded?.complete(Unit); return true } } }
    private suspend fun load(w: WebView, url: String) { val d = CompletableDeferred<Unit>(); loaded = d; w.loadUrl(url); withTimeoutOrNull(25_000) { d.await() }; loaded = null; at = root(w.url ?: url) }
    private fun root(u: String) = u.substringBefore("://") + "://" + hostOf(u)
    /** the site's home open in the page, once (it may have sent us to another address of its own: requests go from where we are) */
    private suspend fun stand(url: String): WebView { val w = page(); val r = root(url); if (at != r && came[r] != at || w.url == null) { load(w, "$r/"); came[r] = at }; return w }
    private val came = HashMap<String, String>()
    /** runs it in the page and waits for what it promises: {v} or {e} */
    private suspend fun ask(w: WebView, body: String, args: JObj, most: Long): JObj? { val k = "__j" + uid().filter { it.isLetterOrDigit() }; w.evaluateJavascript("window.$k='';(async function(a){$body})(${Json.write(args)}).then(function(v){window.$k=JSON.stringify({v:v})},function(e){window.$k=JSON.stringify({e:String(e)})});0", null)
        val end = System.currentTimeMillis() + most; while (System.currentTimeMillis() < end) { delay(120); val s = w.says("window.$k||''") as? String; if (!s.isNullOrEmpty()) { w.evaluateJavascript("delete window.$k;0", null); return Json.obj(s) } }; return null }

    override suspend fun fetch(url: String, method: String, body: String?, headers: Map<String, String>): Answer = withContext(Dispatchers.Main.immediate) { one.withLock {
        val w = stand(url); val mine = headers.filterKeys { it.lowercase() !in listOf("user-agent", "accept-encoding", "accept-language", "cookie", "origin", "host") }
        val r = ask(w, "var c=new AbortController(),t=setTimeout(function(){c.abort()},45000);try{var o={method:a.m,credentials:'include',headers:a.h,redirect:'follow',signal:c.signal};if(a.b!=null)o.body=a.b;var r=await fetch(a.u,o);return{s:r.status,t:await r.text(),w:r.headers.get('retry-after')}}finally{clearTimeout(t)}", jobj("u" to url, "m" to method, "h" to mine, "b" to body), 50_000)
        r?.optObj("v")?.let { return@withLock Answer(it.int("s"), it.str("t"), it.optStr("w")?.toDoubleOrNull()) }
        // refused from there (the address is on another host of the site): opened as a page, and read from it
        if (method != "GET") throw IOException("رد فاضي من المتصفح الداخلي".tr); load(w, url)
        for (i in 0..7) { if (!Fetcher.isCheckTitle(w.says("document.title") as? String ?: "")) break; delay(1000) }
        val html = w.says("document.documentElement?document.documentElement.outerHTML:''") as? String ?: ""; if (html.length < 50) throw IOException("رد فاضي من المتصفح الداخلي".tr); Answer(200, html) } }
    override suspend fun picture(url: String): ByteArray? = withContext(Dispatchers.Main.immediate) { one.withLock {
        val r = ask(stand(url), "var c=new AbortController(),t=setTimeout(function(){c.abort()},20000);try{var r=await fetch(a.u,{credentials:'include',signal:c.signal});if(r.status!==200||(r.headers.get('content-type')||'').indexOf('image/')!==0)return'';var b=new Uint8Array(await r.arrayBuffer()),s='';for(var i=0;i<b.length;i+=32768)s+=String.fromCharCode.apply(null,b.subarray(i,i+32768));return btoa(s)}finally{clearTimeout(t)}", jobj("u" to url), 25_000)
        r?.optStr("v")?.takeIf { it.isNotEmpty() }?.let { s -> withContext(Dispatchers.Default) { Base64.decode(s, Base64.NO_WRAP) } } } }
}

/** What a site's page is opened for: its check («check»), signing in to it («sign»), a book's page to bring in («book»), a picture («picture»), what NovelUpdates says of [novel] («nu»: an NU.Info). */
class SiteAsk(val kind: String, val url: String, val query: String = "", val site: Int = 0, val novel: Novel? = null, val done: (Any?) -> Unit)

/** A site inside Jalees. */
class SiteActivity : ComponentActivity() {
    private var ask: SiteAsk? = null; private lateinit var web: WebView; private var over = false; private var clear = 0; private var mine = true
    private var title1 by mutableStateOf(""); private var part by mutableIntStateOf(0); private var back by mutableStateOf(false); private var fore by mutableStateOf(false); private var site by mutableIntStateOf(0); private var busy by mutableStateOf(false); private var note by mutableStateOf<String?>(null); private var query by mutableStateOf("")
    private var tx = 0f; private var ty = 0f

    override fun onCreate(b: Bundle?) {
        super.onCreate(b); enableEdgeToEdge(); val a = now; if (a == null) { over = true; finish(); return }; ask = a; query = a.query; site = a.site
        web = WebView(this).asBrowser(); web.webViewClient = object : WebViewClient() {
            // (the phone's other apps are not opened from a site)
            override fun shouldOverrideUrlLoading(v: WebView, r: WebResourceRequest) = r.url.scheme?.lowercase() !in listOf("http", "https")
            override fun doUpdateVisitedHistory(v: WebView, url: String?, again: Boolean) { back = v.canGoBack(); fore = v.canGoForward() }
            override fun onPageStarted(v: WebView, url: String?, icon: Bitmap?) { clear = 0; if (a.kind == "nu" && nu != "check") nu = "loading" }
            override fun onPageFinished(v: WebView, url: String?) { if (a.kind == "nu") look() }
            override fun onRenderProcessGone(v: WebView, d: RenderProcessGoneDetail): Boolean { end(null); return true } }
        web.webChromeClient = object : WebChromeClient() { override fun onProgressChanged(v: WebView, n: Int) { part = n }; override fun onReceivedTitle(v: WebView, t: String?) { title1 = t ?: "" } }
        if (a.kind == "picture") { mine = CookieManager.getInstance().getCookie(SEARCH) != null; @SuppressLint("ClickableViewAccessibility") web.setOnTouchListener { _, e -> if (e.actionMasked == MotionEvent.ACTION_DOWN) { tx = e.x; ty = e.y }; false }; web.setOnLongClickListener { take(); true }; search() } else if (a.kind == "book") open(site) else if (a.kind == "nu") named(a) else web.loadUrl(a.url)
        if (a.kind == "check") lifecycleScope.launch { while (!over) { delay(1000); if (isClear()) { if (++clear >= 2) end(true) } else clear = 0 } }
        setContent { Jalees { Screen(a) } }
    }
    // NovelUpdates: the novel's English name searched, its page recognised and read
    private var nu by mutableStateOf("looking"); private var many by mutableIntStateOf(0); private var found by mutableStateOf<NU.Info?>(null); private var english: String? = null; private var turn = 0
    private fun named(a: SiteAsk) { val n = a.novel ?: return; val was = NU.get(n.id); if (was != null) { english = was.title; query = was.title; web.loadUrl(was.url); return }; lifecycleScope.launch { english = NU.english(n); query = english ?: ""; if (english != null) find() else nu = "none" } }
    private fun find() { found = null; if (query.isNotBlank()) web.loadUrl("https://www.novelupdates.com/series-finder/?sf=1&sh=${Net.enc(query.trim())}&sort=srank&order=asc") }
    /** (while it checks that a person is looking, it is looked at again every second and a half) */
    private fun look() { val t = ++turn; lifecycleScope.launch { val o = (web.says(assets.open("www/reader/nu.js").bufferedReader().use { it.readText() }) as? String)?.let(Json::obj) ?: return@launch; if (t != turn || over) return@launch; nu = o.str("k")
        when (nu) { "check" -> { delay(1500); if (t == turn) look() }
            "series" -> { val i = NU.Info(o.obj("info")); val k = NU.key(english ?: ""); if (k.isNotEmpty() && (NU.key(i.title) == k || i.names.any { NU.key(it) == k })) end(i) else found = i }
            "results" -> { val l = o.objs("items"); many = l.size; val k = NU.key(english ?: ""); (l.singleOrNull() ?: l.firstOrNull { k.isNotEmpty() && NU.key(it.str("title")) == k })?.let { web.loadUrl(it.str("url")) } } } } }
    private fun nuSays() = when (nu) { "looking" -> "أدور على اسمها بالإنجليزي في صفحتها…"; "loading" -> "يفتح NovelUpdates…"; "check" -> "NovelUpdates يتأكد إنك إنسان: إذا طلع لك مربع اضغط عليه، مرّة وحدة وبس."; "results" -> if (many == 0) "ما لقيت شي بهالاسم، جرّب اسمها الثاني أو اسمها الأصلي." else "اختر الرواية من النتائج."; "series" -> "هذي صفحة الرواية."; "none" -> "ما لقيت اسمها بالإنجليزي في صفحتها: اكتبه فوق وابحث."; else -> "افتح صفحة الرواية." }
    /** Is this the site itself, and not its check? Titled, not by the check's name or marks, and with words in it. */
    private suspend fun isClear(): Boolean { val p = web.says("[document.readyState,document.title,document.querySelector('#challenge-form,#cf-challenge-running,.cf-turnstile,#challenge-stage,iframe[src*=\"challenges.cloudflare.com\"],#cf-chl-widget')?1:0,document.body?document.body.innerText.length:0]") as? List<*> ?: return false
        val t = p.getOrNull(1) as? String ?: ""; return p.getOrNull(0) != "loading" && t.isNotEmpty() && !Fetcher.isCheckTitle(t) && (p.getOrNull(2) as? Number)?.toInt() == 0 && ((p.getOrNull(3) as? Number)?.toInt() ?: 0) > 80 }
    /** closed by him: a check already answered counts as passed */
    private fun close() { val a = ask ?: return; if (a.kind == "check") lifecycleScope.launch { end(isClear()) } else end(if (a.kind == "sign") true else null) }
    private fun end(v: Any?) { if (over) return; over = true; finish(); told(v) }
    private fun told(v: Any?) { val a = ask ?: return; ask = null; if (now === a) now = null; if (a.kind == "picture" && !mine) forget(); a.done(v) }
    /** a picture search leaves no cookies behind it */
    private fun forget() { val j = CookieManager.getInstance(); for (c in (j.getCookie(SEARCH) ?: "").split(";")) { val n = c.substringBefore('=').trim(); if (n.isNotEmpty()) for (d in listOf("", "; Domain=.google.com")) j.setCookie(SEARCH, "$n=; Max-Age=0; Path=/$d") }; j.flush() }

    private fun open(i: Int) { site = i; web.loadUrl(BOOKS[i].second + Net.enc(query) + if (i == 3) "&i=stripbooks" else "") }
    private fun search() { if (query.isNotBlank()) web.loadUrl(SEARCH + "search?tbm=isch&q=" + Net.enc(query.trim())) }
    private fun bring() { if (busy) return; busy = true; lifecycleScope.launch { @Suppress("UNCHECKED_CAST") val o = web.says(assets.open("www/reader/bookpage.js").bufferedReader().use { it.readText() }) as? JObj ?: emptyMap(); busy = false
        if (o.str("title").isEmpty() && o.strs("images").isEmpty()) { note = "ما لقيت بيانات كتاب. افتح صفحة الكتاب نفسه (مو صفحة نتائج البحث)، ثم اضغط استيراد."; host.tick("no") } else { host.tick("ok"); end(o.with("url" to (web.url ?: ""), "site" to hostOf(web.url ?: "").ifEmpty { BOOKS[site].first })) } } }
    /** the picture under his finger, whatever covers it */
    @Suppress("DEPRECATION") private fun take() { if (busy) return; val k = web.scale; lifecycleScope.launch {
        val p = web.says("(function(x,y){var l=document.elementsFromPoint(x,y);for(var i=0;i<l.length;i++)if(l[i].tagName==='IMG')return[l[i].currentSrc||l[i].src,l[i].naturalWidth,l[i].naturalHeight];return null})(${tx / k},${ty / k})") as? List<*>; val u = p?.getOrNull(0) as? String ?: return@launch; val s = minOf((p.getOrNull(1) as? Number)?.toInt() ?: 0, (p.getOrNull(2) as? Number)?.toInt() ?: 0)
        if (s in 1..199) { note = "هذي صورة مصغّرة: اضغط عليها تنفتح كبيرة، وبعدها اضغط مطوّلاً."; host.tick("no"); return@launch }
        busy = true; note = null; host.tick(); val from = web.url; val d = withContext(Dispatchers.IO) { Net.bytes(u, from) }; busy = false; val side = d?.let { host.size(it) }?.let { minOf(it.first, it.second) }
        if (d != null && side != null && side >= 120) end(d) else { note = if (side == null) "ما قدرت أجيب هالصورة، جرّب ثانية أو افتحها أول." else "الصورة صغيرة مرّة: افتحها كبيرة أول."; host.tick("no") } } }

    @Composable private fun Screen(a: SiteAsk) { val l = L; val book = a.kind == "book"; val pic = a.kind == "picture"
        BackHandler { if (a.kind != "check" && web.canGoBack()) web.goBack() else close() }
        Column(Modifier.fillMaxSize().background(l.bg).padding(top = LocalInsets.current.top)) {
            Row(Modifier.fillMaxWidth().heightIn(min = 52.dp).padding(horizontal = 12.dp), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
                Box(Modifier.press { close() }.heightIn(min = 44.dp).padding(horizontal = 6.dp), Alignment.Center) { T(if (a.kind == "sign") "تم" else "إلغاء", body(16, if (a.kind == "sign") Semi else Regular, l.primary), lines = 1) }
                Box(Modifier.weight(1f), Alignment.Center) { if (book) MenuOf({ BOOKS.mapIndexed { i, (n, _) -> Pick(n, i == site) { open(i) } } }) { open -> Row(Modifier.press(run = open).heightIn(min = 44.dp), Arrangement.spacedBy(4.dp), Alignment.CenterVertically) { T(BOOKS[site].first, body(16, Semi), lines = 1); Icon(Ic.ChevronDown, 16, l.ink2) } } else if (a.kind == "sign") Plain(hostOf(a.url).removePrefix("www."), body(16, Semi), lines = 1) else T(if (pic) "صورة من النت" else if (a.kind == "nu") "NovelUpdates" else "تحقق الموقع", body(16, Semi), lines = 1) }
                if (back) RoundButton(backward, "رجوع", size = 36) { web.goBack() } else Spacer(Modifier.size(36.dp)); if (fore && !pic) RoundButton(forward, "قدّام", size = 36) { web.goForward() } }
            if (pic) Field(query, { query = it }, "اسم الشخصية", Modifier.padding(horizontal = 14.dp).padding(bottom = 8.dp), icon = Ic.Search, clear = true, ground = l.surface, keys = KeyboardOptions(imeAction = ImeAction.Search), actions = KeyboardActions { search() })
            if (a.kind == "nu") Field(query, { query = it }, "اسمها بالإنجليزي", Modifier.padding(horizontal = 14.dp).padding(bottom = 8.dp), icon = Ic.Search, clear = true, ground = l.surface, keys = KeyboardOptions(imeAction = ImeAction.Search), actions = KeyboardActions { english = null; find() })
            Box(Modifier.fillMaxWidth().height(2.dp)) { if (part in 1..99) Box(Modifier.fillMaxWidth(part / 100f).fillMaxHeight().background(l.primary)) }
            Box(Modifier.weight(1f).fillMaxWidth().background(Color.White)) { AndroidView({ web }, Modifier.fillMaxSize()); if (busy && pic) jalees.browse.BusyCard("أجيب الصورة…") }
            Column(Modifier.fillMaxWidth().background(l.bg).imePadding().padding(horizontal = 16.dp, vertical = 10.dp).padding(bottom = LocalInsets.current.bottom), Arrangement.spacedBy(6.dp), Alignment.CenterHorizontally) {
                if (book) JButton("استيراد هذا الكتاب", Modifier.fillMaxWidth(), primary = true, icon = Ic.Import, on = !busy) { bring() }
                found?.let { f -> Plain(f.title, body(16, Semi), Modifier.fillMaxWidth(), 2); f.rating?.let { Plain("★ ${NU.one(it)}" + (f.votes.takeIf { v -> v > 0 }?.let { v -> " · " + "{} تقييم".put(Words.n0(v.toDouble())) } ?: ""), body(13, color = l.ink2), Modifier.fillMaxWidth(), 1) }; Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) { JButton("هي هذي، احفظ معلوماتها", Modifier.weight(1f), primary = true) { end(f) }; JButton("مو هي") { found = null; web.goBack() } } }
                T(note ?: when (a.kind) { "nu" -> nuSays(); "check" -> "الموقع يتحقق إنك مو روبوت. إذا طلع لك تحقق حلّه، وأكمل لحالي."; "sign" -> "سجّل دخولك في الموقع، وبعدها اضغط «تم»."; "book" -> "افتح صفحة الكتاب نفسه، ثم اضغط استيراد"; else -> "اضغط مطوّلاً على الصورة اللي تبيها، وبعدها تحدد مكان الوجه." }, body(13, color = if (note == null) l.ink2 else l.danger), Modifier.fillMaxWidth(), align = TextAlign.Center) }
        } }
    override fun onDestroy() { if (isFinishing || isChangingConfigurations) { if (!over) { over = true; told(null) } }; if (::web.isInitialized) web.destroy(); super.onDestroy() }
    companion object {
        var now: SiteAsk? = null
        fun open(from: MainActivity, a: SiteAsk) { jalees.settings.Lock.errand = true; if (now != null) { a.done(null); return }; now = a; from.startActivity(Intent(from, SiteActivity::class.java)) }
        private const val SEARCH = "https://www.google.com/"
        /** the same numbers as Sites.all */
        private val BOOKS = listOf("Goodreads" to "https://www.goodreads.com/search?q=", "Google Books" to "https://www.google.com/search?tbm=bks&q=", "أبجد" to "https://www.abjjad.com/search?kw=", "أمازون" to "https://www.amazon.sa/s?k=", "Open Library" to "https://openlibrary.org/search?q=", "جملون" to "https://jamalon.com/ar/catalogsearch/result/?q=", "صور Google" to "https://www.google.com/search?tbm=isch&q=")
    }
}
