package com.abdullah.jalees

import android.app.Application
import android.app.NotificationChannel
import android.app.KeyguardManager
import android.app.NotificationManager
import android.app.TimePickerDialog
import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.pm.ActivityInfo
import android.content.pm.ShortcutInfo
import android.content.pm.ShortcutManager
import android.graphics.drawable.Icon
import android.database.Cursor
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.graphics.PointF
import android.media.AudioManager
import android.media.FaceDetector
import android.media.ToneGenerator
import android.media.ExifInterface
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.ParcelFileDescriptor
import android.os.VibrationEffect
import android.os.Vibrator
import android.provider.DocumentsContract
import android.provider.OpenableColumns
import android.view.WindowManager
import android.webkit.WebSettings
import androidx.activity.compose.BackHandler
import androidx.compose.runtime.Composable
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.asImageBitmap
import jalees.base.JObj
import jalees.base.Lang
import jalees.base.tr
import jalees.data.Library
import jalees.library.Sites
import jalees.notes.NoteForms
import jalees.novels.Db
import jalees.novels.Folder
import jalees.novels.NU
import jalees.novels.NewChapters
import jalees.novels.NovelShelf
import jalees.novels.Novels
import jalees.novels.Sample
import jalees.novels.SiteRepo
import jalees.novels.browser
import jalees.novels.secrets
import jalees.reader.ChapterPictures
import jalees.reader.FontFiles
import jalees.reader.ReaderSettings
import jalees.reader.ReadingClock
import jalees.reading.Reading
import jalees.ui.*
import jalees.web.Net
import jalees.web.engine
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.InputStream
import java.io.OutputStream
import java.nio.channels.SeekableByteChannel
import kotlin.math.roundToInt

class App : Application() {
    override fun onCreate() {
        super.onCreate()
        val phone = PhoneHost(this); host = phone
        // the sites: what reads them, and the phone's own browser where one asks for it
        Net.agent = { try { WebSettings.getDefaultUserAgent(this) } catch (_: Exception) { System.getProperty("http.agent") ?: "Jalees" } }
        val sites = EnginePage(this); engine = sites; browser = phone.sites; SiteRepo.folder = File(filesDir, "jalees/sites"); SiteRepo.changed = sites::restart; FontFiles.folder = File(filesDir, "jalees/fonts"); ChapterPictures.folder = File(filesDir, "jalees/pics")
        Sites.browser = { q, s, got -> phone.screen?.let { a -> SiteActivity.open(a, SiteAsk("book", "", q, s) { @Suppress("UNCHECKED_CAST") (it as? JObj)?.let(got) }) } }
        NU.browser = { n, got -> phone.screen?.let { a -> SiteActivity.open(a, SiteAsk("nu", "", novel = n) { (it as? NU.Info)?.let(got) }) } }
        NoteForms.webPicture = { q, got -> phone.screen?.let { a -> SiteActivity.open(a, SiteAsk("picture", "", q) { (it as? ByteArray)?.let(got) }) } }
        Lang.source = { assets.open("en.json").bufferedReader().use { it.readText() } }
        Lang.set(getSharedPreferences("jalees", MODE_PRIVATE).getString("lang", "ar") == "en")
        channels()
        Library.onFailed = { Toasts.shared.say("ما قدرت أحفظ. تأكد إن فيه مساحة في جوالك.") }
        Library.open(File(filesDir, "jalees"), if (BuildConfig.DEMO) Library.seed(assets.open("seed/seed.json").bufferedReader().use { it.readText() }) else null)
        if (BuildConfig.DEMO && Library.firstRun) for (i in listOf("s_mis", "s_lotm", "s_lotm_sp", "s_aga")) Library.putImage(assets.open("seed/$i.jpg").use { it.readBytes() }, id = i)
        secrets = PhoneSecrets(this); Sample.source = { assets.open("www/reader/sample.json").bufferedReader().use { it.readText() } }
        Db.open(PhoneSql(File(filesDir, "jalees/novels.sqlite"))); Novels.open(); NovelShelf.all()
        Reading.back(); ReaderSettings.load(); ReadingClock.recover(); watchConnection(this); CheckJob.set(this, NewChapters.background); jalees.settings.Lock.started(); jalees.settings.Reminder.sync(); carryOn()
    }
    /** «كمّل قراءتي» in the menu of Jalees's icon */
    fun carryOn() { try { getSystemService(ShortcutManager::class.java)?.dynamicShortcuts = listOf(ShortcutInfo.Builder(this, "continue").setShortLabel("كمّل قراءتي".tr).setIcon(Icon.createWithResource(this, R.drawable.shortcut_book)).setIntent(Intent(Intent.ACTION_VIEW, Uri.parse("wird://continue"), this, MainActivity::class.java)).build()) } catch (_: RuntimeException) {} }
    /** what its notifications are called in the phone's settings, in the app's language */
    fun channels() = getSystemService(NotificationManager::class.java)?.run {
        createNotificationChannel(NotificationChannel(REMIND, "التذكير اليومي".tr, NotificationManager.IMPORTANCE_DEFAULT)); createNotificationChannel(NotificationChannel(TIMER, "انتهاء العد التنازلي".tr, NotificationManager.IMPORTANCE_HIGH))
        createNotificationChannel(NotificationChannel(SESSION, "جلسة القراءة".tr, NotificationManager.IMPORTANCE_LOW).apply { setShowBadge(false); setSound(null, null); enableVibration(false) })
        createNotificationChannel(NotificationChannel(CHAPTERS, "الفصول الجديدة".tr, NotificationManager.IMPORTANCE_DEFAULT))
        createNotificationChannel(NotificationChannel(DOWNLOADS, "تحميل الفصول".tr, NotificationManager.IMPORTANCE_LOW).apply { setShowBadge(false); setSound(null, null); enableVibration(false) })
        createNotificationChannel(NotificationChannel(ALOUD, "القراءة الصوتية".tr, NotificationManager.IMPORTANCE_LOW).apply { setShowBadge(false); setSound(null, null); enableVibration(false) })
    }
    companion object { const val REMIND = "remind"; const val TIMER = "timer"; const val SESSION = "session"; const val DOWNLOADS = "downloads"; const val CHAPTERS = "chapters"; const val ALOUD = "aloud" }
}

class PhoneHost(private val app: Application) : Host {
    override fun decode(bytes: ByteArray, max: Int): ImageBitmap? = try {
        val o = BitmapFactory.Options().apply { inJustDecodeBounds = true }; BitmapFactory.decodeByteArray(bytes, 0, bytes.size, o)
        val big = maxOf(o.outWidth, o.outHeight); var half = 1; while (big / (half * 2) >= max) half *= 2
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, BitmapFactory.Options().apply { inSampleSize = half })?.let { b ->
            val k = max.toFloat() / maxOf(b.width, b.height)
            (if (k < 1) Bitmap.createBitmap(b, 0, 0, b.width, b.height, Matrix().apply { setScale(k, k) }, true) else b).asImageBitmap()
        }
    } catch (_: Exception) { null }
    override fun size(bytes: ByteArray): Pair<Int, Int>? = BitmapFactory.Options().apply { inJustDecodeBounds = true }.also { BitmapFactory.decodeByteArray(bytes, 0, bytes.size, it) }.let { if (it.outWidth > 0) it.outWidth to it.outHeight else null }
    override fun cut(bytes: ByteArray, x: Double, y: Double, w: Double, h: Double, max: Int): ByteArray? = try {
        var half = 1; while (maxOf(w, h) / (half * 2) >= max) half *= 2
        val b = BitmapFactory.decodeByteArray(bytes, 0, bytes.size, BitmapFactory.Options().apply { inSampleSize = half })!!
        val l = (x / half).toInt().coerceIn(0, b.width - 1); val t = (y / half).toInt().coerceIn(0, b.height - 1); val bw = (w / half).roundToInt().coerceIn(1, b.width - l); val bh = (h / half).roundToInt().coerceIn(1, b.height - t)
        val k = minOf(1f, max.toFloat() / maxOf(bw, bh))
        val r = Bitmap.createBitmap(b, l, t, bw, bh, Matrix().apply { setScale(k, k) }, true)
        ByteArrayOutputStream().also { r.compress(Bitmap.CompressFormat.JPEG, 90, it) }.toByteArray()
    } catch (_: Exception) { null } catch (_: OutOfMemoryError) { null }
    override fun scan(many: Boolean, got: (List<String>) -> Unit) { screen?.scan(many, got) }
    /** Android's own finder (two faces at most, in a small copy of the picture); a drawn face may not be found */
    override suspend fun face(bytes: ByteArray): Rect? = withContext(Dispatchers.Default) { try {
        val (w, _) = size(bytes)!!; var half = 1; while (w / (half * 2) >= 480) half *= 2
        val b = BitmapFactory.decodeByteArray(bytes, 0, bytes.size, BitmapFactory.Options().apply { inSampleSize = half; inPreferredConfig = Bitmap.Config.RGB_565 })!!; val even = Bitmap.createBitmap(b, 0, 0, b.width and 1.inv(), b.height).copy(Bitmap.Config.RGB_565, false)
        val f = arrayOfNulls<FaceDetector.Face>(2); val n = FaceDetector(even.width, even.height, 2).findFaces(even, f); val m = PointF()
        f.take(n).filterNotNull().filter { it.confidence() > 0.4f }.maxByOrNull { it.eyesDistance() }?.let { it.getMidPoint(m); val e = it.eyesDistance(); val k = w.toFloat() / b.width; Rect((m.x - e * 1.1f) * k, (m.y - e * 0.9f) * k, (m.x + e * 1.1f) * k, (m.y + e * 1.5f) * k) }
    } catch (_: Exception) { null } }
    override suspend fun words(bytes: ByteArray): String? = withContext(Dispatchers.Default) { Ocr.read(app, bytes) }
    override val blurs get() = Build.VERSION.SDK_INT >= 31
    override fun awake(on: Boolean) { screen?.window?.let { if (on) it.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON) else it.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON) } }
    override fun session(s: SessionShown?) { if (s != null) screen?.notices(); SessionNote.show(app, s) }
    override fun sound(kind: String?, volume: Float) = SoundService.set(app, kind, volume)
    override fun chime() { try { ToneGenerator(AudioManager.STREAM_NOTIFICATION, 70).let { it.startTone(ToneGenerator.TONE_PROP_ACK, 350); Handler(Looper.getMainLooper()).postDelayed(it::release, 700) } } catch (_: RuntimeException) {} }
    override fun tell(id: String, title: String, text: String, link: String) = Alarms.show(app, 1000 + (id.hashCode() and 0xffff), App.CHAPTERS, title, text, link)
    override fun page(said: (JObj) -> Unit): jalees.reader.Page = PhonePage(screen ?: app, said)
    override fun pdf(ref: String): jalees.reader.Pdf? = try { app.contentResolver.openFileDescriptor(Uri.parse(ref), "r") } catch (_: Exception) { null }?.let(::PhonePdf)
    override fun jpeg(i: ImageBitmap): ByteArray? = ByteArrayOutputStream().also { i.asAndroidBitmap().compress(Bitmap.CompressFormat.JPEG, 90, it) }.toByteArray()
    override fun upright(on: Boolean) { screen?.requestedOrientation = if (on) ActivityInfo.SCREEN_ORIENTATION_PORTRAIT else ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED }
    override fun share(text: String) { try { screen?.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, text), null)) } catch (_: ActivityNotFoundException) {} }
    override fun shareFiles(l: List<File>, type: String) { val s = screen ?: return; if (l.isEmpty()) return; try { val u = ArrayList(l.map { androidx.core.content.FileProvider.getUriForFile(s, "${app.packageName}.files", it) }); val i = if (u.size == 1) Intent(Intent.ACTION_SEND).putExtra(Intent.EXTRA_STREAM, u[0]) else Intent(Intent.ACTION_SEND_MULTIPLE).putParcelableArrayListExtra(Intent.EXTRA_STREAM, u)
        s.startActivity(Intent.createChooser(i.setType(type).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION).apply { clipData = ClipData.newRawUri("", u[0]).also { c -> u.drop(1).forEach { c.addItem(ClipData.Item(it)) } } }, null)) } catch (_: Exception) { Toasts.shared.say("ما لقيت في جوالك تطبيق يفتحها") } }
    override suspend fun print(html: String, to: File) = Sheets.print(screen ?: app, html, to)
    @androidx.compose.runtime.Composable override fun Html(html: String, k: Float, m: androidx.compose.ui.Modifier, tall: (Float) -> Unit) = Sheets.Shown(html, k, m, tall)
    override val speaker by lazy { PhoneSpeaker(app) }
    override val device get() = (android.os.Build.MANUFACTURER.replaceFirstChar { it.uppercase() } + " " + android.os.Build.MODEL).take(40)
    private var voice: android.speech.tts.TextToSpeech? = null; private var ready = false; private var next: (() -> Unit)? = null
    override fun say(text: String, lang: String) { val go = { voice?.let { it.language = java.util.Locale.forLanguageTag(lang); it.setSpeechRate(0.9f); it.speak(text, android.speech.tts.TextToSpeech.QUEUE_FLUSH, null, "word") }; Unit }
        if (voice == null) { next = go; voice = android.speech.tts.TextToSpeech(app) { r -> if (r == android.speech.tts.TextToSpeech.SUCCESS) { ready = true; next?.invoke() } else { voice = null; Toasts.shared.say("ما فيه صوت للنطق في جوالك") }; next = null } } else if (ready) go() else next = go }
    override fun asset(path: String): ByteArray? = try { app.assets.open(path).use { it.readBytes() } } catch (_: java.io.IOException) { null }
    override fun copy(text: String) { app.getSystemService(ClipboardManager::class.java)?.setPrimaryClip(ClipData.newPlainText("", text)) }
    /** the phone's own translator (Google Translate and its like), else its page on the web */
    override fun translate(text: String) { try { screen?.startActivity(Intent(Intent.ACTION_PROCESS_TEXT).setType("text/plain").setPackage("com.google.android.apps.translate").putExtra(Intent.EXTRA_PROCESS_TEXT, text).putExtra(Intent.EXTRA_PROCESS_TEXT_READONLY, true)) } catch (_: ActivityNotFoundException) { site("https://translate.google.com/?op=translate&sl=auto&tl=" + (if (Lang.english) "en" else "ar") + "&text=" + Net.enc(text.take(1500))) } }
    override var bright: Float get() = screen?.window?.attributes?.screenBrightness?.takeIf { it >= 0 } ?: try { android.provider.Settings.System.getInt(app.contentResolver, android.provider.Settings.System.SCREEN_BRIGHTNESS) / 255f } catch (_: Exception) { 0.5f }; set(v) { screen?.window?.let { w -> w.attributes = w.attributes.apply { screenBrightness = v.coerceIn(0.01f, 1f) } } }
    override fun mayTell() { screen?.notices() }
    override fun mayTell(said: (Boolean) -> Unit) { val s = screen; if (s == null) said(SessionNote.allowed(app)) else s.notices(true, said) }
    override fun remind(on: Boolean, time: String, text: String, skip: Boolean) = Alarms.remind(app, on, time, text, skip)
    override val locks get() = app.getSystemService(KeyguardManager::class.java)?.isDeviceSecure == true
    override fun unlock(why: String, done: (Boolean) -> Unit) { val s = screen; if (s == null) done(false) else s.unlock(why, done) }
    /** from Android 13 the list of open apps alone is told; before it, nothing may be photographed while the lock is on */
    override fun hide(on: Boolean) { hidden = on; val s = screen ?: return; if (Build.VERSION.SDK_INT >= 33) s.setRecentsScreenshotEnabled(!on) else if (on) s.window.addFlags(WindowManager.LayoutParams.FLAG_SECURE) else s.window.clearFlags(WindowManager.LayoutParams.FLAG_SECURE) }
    var hidden = false; private set
    override fun leave() { screen?.moveTaskToBack(true) }
    override fun language(english: Boolean) { app.getSharedPreferences("jalees", Context.MODE_PRIVATE).edit().putString("lang", if (english) "en" else "ar").apply(); (app as App).run { channels(); carryOn() }; Widgets.update(app) }
    override fun pickTime(h: Int, m: Int, got: (Int, Int) -> Unit) { val s = screen ?: return; TimePickerDialog(s, if (Look.of(Library.state.settings, s.resources.configuration.isNightModeActive()).dark) android.R.style.Theme_Material_Dialog_Alert else android.R.style.Theme_Material_Light_Dialog_Alert, { _, a, b -> got(a, b) }, h, m, android.text.format.DateFormat.is24HourFormat(s)).show() }
    override fun paste() = app.getSystemService(ClipboardManager::class.java)?.primaryClip?.takeIf { it.itemCount > 0 }?.getItemAt(0)?.coerceToText(app)?.toString() ?: ""
    override val demo get() = BuildConfig.DEMO
    override fun widgets() = Widgets.update(app)
    override val version: String get() = BuildConfig.VERSION_NAME
    override fun checks(on: Boolean) = CheckJob.set(app, on)
    val sites = SiteBrowser(app) { screen }
    override val cache: File get() = app.cacheDir
    override fun working(text: String?) { if (text != null) screen?.notices(); WorkService.set(app, text) }
    /** in the phone's browser, over Jalees where it can be (a «custom tab»); or in Jalees's own, to sign in */
    override fun site(url: String, signIn: Boolean) { if (signIn) { sites.signIn(url); return }; val s = screen ?: return; if (!url.startsWith("http")) return
        try { s.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)).putExtras(Bundle().apply { putBinder("android.support.customtabs.extra.SESSION", null) })) } catch (_: ActivityNotFoundException) { Toasts.shared.say("ما لقيت في جوالك تطبيق يفتحها") } }
    override fun later(id: String, at: Double, title: String, text: String) = Alarms.later(app, id, at.toLong(), title, text)
    override fun cancel(id: String) = Alarms.cancel(app, id)
    override fun bitmap(argb: IntArray, w: Int, h: Int) = Bitmap.createBitmap(argb, w, h, Bitmap.Config.ARGB_8888).asImageBitmap()
    private val motor = app.getSystemService(Vibrator::class.java)
    override fun tick(kind: String) { try { if (Build.VERSION.SDK_INT >= 29) motor?.vibrate(VibrationEffect.createPredefined(if (kind == "sel") VibrationEffect.EFFECT_TICK else VibrationEffect.EFFECT_CLICK)) } catch (_: Exception) {} }
    /** what the open screen asks Android for (files, pictures): only it can show their pages */
    var screen: MainActivity? = null
    override fun pickFile(types: List<String>, got: (String, () -> InputStream) -> Unit) { screen?.pickFile(types) { u -> got(nameOf(u)) { app.contentResolver.openInputStream(u) ?: error("gone") } } }
    // a file read from where it is: its address is the way to it, and Android is asked to keep letting Jalees read it
    override fun pickKept(types: List<String>, got: (String, String) -> Unit) { screen?.pickFile(types) { u -> kept(u); got(nameOf(u), u.toString()) } }
    fun kept(u: Uri) { try { app.contentResolver.takePersistableUriPermission(u, Intent.FLAG_GRANT_READ_URI_PERMISSION) } catch (_: SecurityException) {} }
    override fun channel(ref: String): SeekableByteChannel? = try { val u = Uri.parse(ref); val c = app.contentResolver.openFileDescriptor(u, "r")?.let { ParcelFileDescriptor.AutoCloseInputStream(it).channel }
        // (a cloud's file may only come from its start to its end: it is brought down whole, among what can be fetched again)
        if (c != null && try { c.size() > 0 && c.position(1).position() == 1L } catch (_: java.io.IOException) { false }) c.position(0) else { c?.close(); val f = File(app.cacheDir, "kept/" + ref.hashCode().toUInt()); if (!f.exists()) { f.parentFile?.mkdirs(); val t = File(f.path + ".part"); app.contentResolver.openInputStream(u)!!.use { i -> t.outputStream().use { i.copyTo(it) } }; t.renameTo(f) }; java.io.FileInputStream(f).channel } } catch (_: Exception) { null }
    override fun stamp(ref: String): Pair<Long, Long> { fun Cursor.n(k: String): Long { val i = getColumnIndex(k); return if (i < 0 || isNull(i)) 0L else getLong(i) }
        return try { app.contentResolver.query(Uri.parse(ref), null, null, null, null)?.use { c -> if (c.moveToFirst()) c.n(OpenableColumns.SIZE) to c.n(DocumentsContract.Document.COLUMN_LAST_MODIFIED) else null } } catch (_: Exception) { null } ?: (0L to 0L) }
    override fun pickFolder(got: (Folder) -> Unit) { screen?.pickFolder { u -> got(Tree(app, u)) } }
    override fun saveFile(name: String, type: String, write: (OutputStream) -> Unit, done: (Boolean) -> Unit) { screen?.saveFile(name, type) { u ->
        ui.launch { done(withContext(Dispatchers.IO) { try { app.contentResolver.openOutputStream(u, "wt")!!.use(write); true } catch (_: Exception) { false } }) }
    } }
    override fun pickPicture(camera: Boolean, got: (ByteArray) -> Unit) { screen?.pickPicture(camera) { u ->
        ui.launch { withContext(Dispatchers.IO) { upright(u) }?.let(got) ?: Toasts.shared.say("ما قدرت أفتح الصورة") }
    } }
    fun nameOf(u: Uri) = try { app.contentResolver.query(u, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { if (it.moveToFirst()) it.getString(0) else null } } catch (_: Exception) { null } ?: u.lastPathSegment ?: ""
    /** the picture standing up as it was taken, at most 2400 on its longer side */
    private fun upright(u: Uri): ByteArray? = try {
        val d = app.contentResolver.openInputStream(u)!!.use { it.readBytes() }
        val turn = when (ExifInterface(d.inputStream()).getAttributeInt(ExifInterface.TAG_ORIENTATION, 1)) { 3, 4 -> 180f; 5, 6 -> 90f; 7, 8 -> 270f; else -> 0f }
        val o = BitmapFactory.Options().apply { inJustDecodeBounds = true }; BitmapFactory.decodeByteArray(d, 0, d.size, o)
        val big = maxOf(o.outWidth, o.outHeight)
        if (turn == 0f && big in 1..2400 && d.size < 3_000_000 && o.outMimeType in listOf("image/jpeg", "image/png", "image/webp")) d else {
            var half = 1; while (big / (half * 2) >= 2400) half *= 2
            val b = BitmapFactory.decodeByteArray(d, 0, d.size, BitmapFactory.Options().apply { inSampleSize = half })!!; val k = minOf(1f, 2400f / maxOf(b.width, b.height))
            val r = Bitmap.createBitmap(b, 0, 0, b.width, b.height, Matrix().apply { setScale(k, k); postRotate(turn) }, true)
            ByteArrayOutputStream().also { r.compress(Bitmap.CompressFormat.JPEG, 90, it) }.toByteArray()
        }
    } catch (_: Exception) { null } catch (_: OutOfMemoryError) { null }
    @Composable override fun Back(on: Boolean, back: () -> Unit) = BackHandler(on, back)
}

private fun android.content.res.Configuration.isNightModeActive() = uiMode and android.content.res.Configuration.UI_MODE_NIGHT_MASK == android.content.res.Configuration.UI_MODE_NIGHT_YES

/** A folder he chose, read through Android's documents. */
private class Tree(private val c: Context, private val root: Uri) : Folder {
    private val top = DocumentsContract.getTreeDocumentId(root)
    private val known = HashMap<String, Map<String, String>>()
    private fun inside(id: String): Map<String, String> = known.getOrPut(id) { try { c.contentResolver.query(DocumentsContract.buildChildDocumentsUriUsingTree(root, id), arrayOf(DocumentsContract.Document.COLUMN_DISPLAY_NAME, DocumentsContract.Document.COLUMN_DOCUMENT_ID), null, null, null)?.use { q -> buildMap { while (q.moveToNext()) put(q.getString(0), q.getString(1)) } } } catch (_: Exception) { null } ?: emptyMap() }
    private fun find(path: String): String? { var id = top; for (p in path.split("/")) { if (p.isNotEmpty()) id = inside(id)[p] ?: return null }; return id }
    override val name = top.substringAfterLast(':').substringAfterLast('/')
    override fun list(path: String) = find(path)?.let { inside(it).keys.toList() } ?: emptyList()
    override fun open(path: String): ByteArray? = find(path)?.let { try { c.contentResolver.openInputStream(DocumentsContract.buildDocumentUriUsingTree(root, it))?.use { i -> i.readBytes() } } catch (_: Exception) { null } }
}
