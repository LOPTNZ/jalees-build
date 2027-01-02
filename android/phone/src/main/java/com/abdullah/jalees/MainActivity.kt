package com.abdullah.jalees

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.Manifest
import android.net.Uri
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.systemBars
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.ExperimentalTextApi
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.LayoutDirection
import androidx.core.content.FileProvider
import androidx.lifecycle.lifecycleScope
import jalees.app.Root
import jalees.base.Lang
import jalees.data.Library
import jalees.novels.AddNovel
import jalees.novels.Downloads
import jalees.novels.Epub
import jalees.novels.NewChapters
import jalees.novels.backupIfDue
import jalees.reading.Reading
import jalees.settings.Language
import jalees.settings.Lock
import jalees.reader.Keys
import jalees.ui.*
import kotlinx.coroutines.launch
import java.io.File

@OptIn(ExperimentalTextApi::class)
private fun kufi(w: Int) = Font(R.font.reemkufi, FontWeight(w), variationSettings = FontVariation.Settings(FontVariation.weight(w)))
internal val fonts = Fonts(
    FontFamily(Font(R.font.ibmplexsansarabic_regular), Font(R.font.ibmplexsansarabic_medium, FontWeight.Medium), Font(R.font.ibmplexsansarabic_semibold, FontWeight.SemiBold), Font(R.font.ibmplexsansarabic_bold, FontWeight.Bold)),
    FontFamily(kufi(500), kufi(600), kufi(700)), FontFamily(Font(R.font.amiri_regular_ar), Font(R.font.amiri_bold_ar, FontWeight.Bold)))

/** Jalees's look, fonts and direction around a screen. */
@Composable fun Jalees(what: @Composable () -> Unit) {
    val bars = WindowInsets.systemBars.asPaddingValues()
    CompositionLocalProvider(LocalLook provides Look.of(Library.state.settings, isSystemInDarkTheme()), LocalFonts provides fonts, LocalInsets provides Insets(bars.calculateTopPadding(), bars.calculateBottomPadding()), LocalLayoutDirection provides if (Lang.english) LayoutDirection.Ltr else LayoutDirection.Rtl, content = what)
}

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            Language.turn; val look = Look.of(Library.state.settings, isSystemInDarkTheme()); val light = Root.barsLight(look)
            androidx.compose.runtime.LaunchedEffect(light) { val s = if (light) SystemBarStyle.dark(0) else SystemBarStyle.light(0, 0); enableEdgeToEdge(s, if (look.dark) SystemBarStyle.dark(0) else SystemBarStyle.light(0, 0)) }
            androidx.compose.runtime.key(Language.turn) { Jalees { Root.Screen() } }
        }
        if (savedInstanceState == null) go(intent)
    }
    /** a keyboard's keys, and the volume buttons when they turn pages (a key held repeats; its going up is taken too, so the phone's own volume bar stays away) */
    override fun dispatchKeyEvent(e: android.view.KeyEvent): Boolean { if (Lock.locked) return super.dispatchKeyEvent(e); val k = when (e.keyCode) { android.view.KeyEvent.KEYCODE_DPAD_LEFT -> Keys.Key.Left; android.view.KeyEvent.KEYCODE_DPAD_RIGHT -> Keys.Key.Right; android.view.KeyEvent.KEYCODE_DPAD_UP, android.view.KeyEvent.KEYCODE_PAGE_UP -> Keys.Key.Up; android.view.KeyEvent.KEYCODE_DPAD_DOWN, android.view.KeyEvent.KEYCODE_PAGE_DOWN -> Keys.Key.Down; android.view.KeyEvent.KEYCODE_SPACE -> Keys.Key.Space
            android.view.KeyEvent.KEYCODE_LEFT_BRACKET -> Keys.Key.Back; android.view.KeyEvent.KEYCODE_RIGHT_BRACKET -> Keys.Key.Next; android.view.KeyEvent.KEYCODE_F -> Keys.Key.F; android.view.KeyEvent.KEYCODE_B -> Keys.Key.B; android.view.KeyEvent.KEYCODE_W -> Keys.Key.W; android.view.KeyEvent.KEYCODE_S -> Keys.Key.S; android.view.KeyEvent.KEYCODE_VOLUME_UP -> Keys.Key.VolumeUp; android.view.KeyEvent.KEYCODE_VOLUME_DOWN -> Keys.Key.VolumeDown; else -> null }
        if (k != null && typing()) return super.dispatchKeyEvent(e)
        if (k != null && e.action == android.view.KeyEvent.ACTION_DOWN && Keys.press(k, e.isCtrlPressed, e.isShiftPressed, e.isAltPressed)) { taken.add(e.keyCode); return true }; if (e.action == android.view.KeyEvent.ACTION_UP && taken.remove(e.keyCode)) return true; return super.dispatchKeyEvent(e) }
    private val taken = HashSet<Int>()
    /** words are being typed (the panel's search, a note): the keys are theirs */
    private fun typing() = androidx.core.view.ViewCompat.getRootWindowInsets(window.decorView)?.isVisible(androidx.core.view.WindowInsetsCompat.Type.ime()) == true || jalees.ui.Typing.on > 0
    override fun onNewIntent(intent: Intent) { super.onNewIntent(intent); go(intent) }
    /** opened by a notification or a widget */
    private fun go(i: Intent?) {
        // a link, or a name, shared from another app; a book's file opened with Jalees
        if (i?.action == Intent.ACTION_SEND) { i.getStringExtra(Intent.EXTRA_TEXT)?.let { t -> if (AddNovel.link(t) != null) AddNovel.shared(t) else AddNovel.open(t) }; return }
        if (i?.action == Intent.ACTION_VIEW && i.data?.scheme in listOf("content", "file")) { val u = i.data!!; val h = host as PhoneHost; h.kept(u); Epub.add(h.nameOf(u), u.toString()); return }
        i?.data?.let { jalees.app.Links.open(it.toString()) } }
    // Android's own pages for files and pictures: one is open at a time, and what waits for it is told when it comes back
    private var waiting: ((Uri) -> Unit)? = null
    private val back = { u: Uri? -> val w = waiting; waiting = null; if (u != null) w?.invoke(u); Unit }
    private val files = registerForActivityResult(ActivityResultContracts.OpenDocument(), back)
    private val folders = registerForActivityResult(ActivityResultContracts.OpenDocumentTree(), back)
    private val made = registerForActivityResult(object : ActivityResultContracts.CreateDocument("application/json") {
        override fun createIntent(context: Context, input: String) = super.createIntent(context, input).setType(newType)
    }, back)
    private var newType = "application/json"
    private val pictures = registerForActivityResult(ActivityResultContracts.PickVisualMedia(), back)
    private var shot: Uri? = null
    private val camera = registerForActivityResult(ActivityResultContracts.TakePicture()) { ok -> back(if (ok) shot else null) }

    private var codes: ((List<String>) -> Unit)? = null
    private val scanner = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { r -> val g = codes; codes = null; r.data?.getStringArrayListExtra("codes")?.takeIf { r.resultCode == RESULT_OK && it.isNotEmpty() }?.let { g?.invoke(it) } }
    fun scan(many: Boolean, got: (List<String>) -> Unit) { Lock.errand = true; codes = got; scanner.launch(Intent(this, ScanActivity::class.java).putExtra("many", many)) }
    /** asked once, when something first needs it (the running session, the countdown) */
    private val may = registerForActivityResult(ActivityResultContracts.RequestPermission()) { answered?.invoke(it); answered = null; if (it) SessionNote.last?.let { s -> SessionNote.show(this, s) } }
    fun notices(@Suppress("UNUSED_PARAMETER") asked: Boolean, said: (Boolean) -> Unit) { if (SessionNote.allowed(this) || Build.VERSION.SDK_INT < 33) { said(SessionNote.allowed(this)); return }; answered = said; may.launch(Manifest.permission.POST_NOTIFICATIONS) }
    private var answered: ((Boolean) -> Unit)? = null
    fun notices() { if (Build.VERSION.SDK_INT >= 33 && !SessionNote.allowed(this) && !getSharedPreferences("jalees", MODE_PRIVATE).getBoolean("asked.notices", false)) { getSharedPreferences("jalees", MODE_PRIVATE).edit().putBoolean("asked.notices", true).apply(); may.launch(Manifest.permission.POST_NOTIFICATIONS) } }

    /** his finger or face, or the phone's own code: Android's page for it */
    private var opened: ((Boolean) -> Unit)? = null
    private val code = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { r -> val o = opened; opened = null; o?.invoke(r.resultCode == RESULT_OK) }
    /** (asked as he comes in, before the page is his: it waits until it is, or Android calls the question off) */
    fun unlock(why: String, done: (Boolean) -> Unit) { if (lifecycle.currentState.isAtLeast(androidx.lifecycle.Lifecycle.State.RESUMED)) ask(why, done) else window.decorView.post { ask(why, done) } }
    private fun ask(why: String, done: (Boolean) -> Unit) {
        if (Build.VERSION.SDK_INT >= 30) { val b = android.hardware.biometrics.BiometricPrompt.Builder(this).setTitle(why).setAllowedAuthenticators(android.hardware.biometrics.BiometricManager.Authenticators.BIOMETRIC_WEAK or android.hardware.biometrics.BiometricManager.Authenticators.DEVICE_CREDENTIAL).build(); var said = false; fun say(v: Boolean) { if (!said) { said = true; done(v) } }
            try { b.authenticate(android.os.CancellationSignal(), mainExecutor, object : android.hardware.biometrics.BiometricPrompt.AuthenticationCallback() { override fun onAuthenticationSucceeded(r: android.hardware.biometrics.BiometricPrompt.AuthenticationResult?) = say(true); override fun onAuthenticationError(c: Int, m: CharSequence?) = say(false) }) } catch (_: RuntimeException) { say(false) } }
        else { @Suppress("DEPRECATION") val i = getSystemService(android.app.KeyguardManager::class.java)?.createConfirmDeviceCredentialIntent(why, null); if (i == null) done(false) else { opened = done; code.launch(i) } }
    }

    fun pickFile(types: List<String>, got: (Uri) -> Unit) = open(got) { files.launch(types.toTypedArray()) }
    fun pickFolder(got: (Uri) -> Unit) = open(got) { folders.launch(null) }
    fun saveFile(name: String, type: String, got: (Uri) -> Unit) = open(got) { newType = type; made.launch(name) }
    fun pickPicture(take: Boolean, got: (Uri) -> Unit) = open(got) {
        if (take) { val f = File(cacheDir, "shot").apply { mkdirs() }.resolve("shot.jpg"); shot = FileProvider.getUriForFile(this, "$packageName.files", f); camera.launch(shot!!) }
        else pictures.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
    }
    private fun open(got: (Uri) -> Unit, go: () -> Unit) { Lock.errand = true; waiting = got; try { go() } catch (_: ActivityNotFoundException) { waiting = null; Toasts.shared.say("ما لقيت في جوالك تطبيق يفتحها") } }

    override fun onStart() { super.onStart(); jalees.social.Social.start(); jalees.social.Social.front(); lifecycleScope.launch { kotlinx.coroutines.delay(15_000); jalees.novels.Comments.fill { lifecycle.currentState.isAtLeast(androidx.lifecycle.Lifecycle.State.STARTED) } }; (host as PhoneHost).let { it.screen = this; it.hide(it.hidden) }; Lock.back(); Reading.awake(); jalees.reader.Readers.now?.clock?.touch(); jalees.reader.PdfBooks.now?.clock?.touch(); if (!went) { went = true; Downloads.back() }; lifecycleScope.launch { NewChapters.checkIfDue() }; lifecycleScope.launch { kotlinx.coroutines.delay(20_000); jalees.novels.Server.backupIfDue() } }
    private companion object { /** the queue left from last time has gone on, in this run of the app */ var went = false }
    override fun onDestroy() { super.onDestroy(); (host as PhoneHost).let { if (it.screen === this) it.screen = null } }
    override fun onStop() { super.onStop(); if (!isChangingConfigurations) Lock.away(); host.widgets(); jalees.reader.Readers.now?.away(); jalees.reader.PdfBooks.now?.clock?.away(); lifecycleScope.launch { Library.saveNow() } }
}
