package jalees.ui

import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.ImageBitmap

/** What the phone does for the screens: Android's own in the app, a plain stand-in in the preview. */
interface Host {
    /** a picture decoded once, no bigger than `max` on its longer side */
    fun decode(bytes: ByteArray, max: Int): ImageBitmap?
    /** width and height, without decoding it */
    fun size(bytes: ByteArray): Pair<Int, Int>?
    /** the part of a picture inside [x], [y], [w], [h] (in its own pixels), no bigger than [max] on its longer side, as a JPEG */
    fun cut(bytes: ByteArray, x: Double, y: Double, w: Double, h: Double, max: Int): ByteArray?
    /** the largest face in a picture, in its own pixels, when the phone can find one */
    suspend fun face(bytes: ByteArray): androidx.compose.ui.geometry.Rect?
    /** the words in a photographed page, or null when they can't be read */
    suspend fun words(bytes: ByteArray): String?
    fun bitmap(argb: IntArray, w: Int, h: Int): ImageBitmap
    /** a small tap felt: "sel" (a choice), "ok", "no" */
    fun tick(kind: String = "sel")
    /** the phone's back button or gesture, while this is on the screen */
    /** the phone's own file picker ([types] as MIME); nothing comes when he backs out of it */
    fun pickFile(types: List<String>, got: (name: String, open: () -> java.io.InputStream) -> Unit)
    /** a file that stays where it is ([ref] finds it again after a restart): its bytes from anywhere in it, and its size and date */
    fun pickKept(types: List<String>, got: (name: String, ref: String) -> Unit) {}
    fun channel(ref: String): java.nio.channels.SeekableByteChannel? = null
    fun stamp(ref: String): Pair<Long, Long> = 0L to 0L
    /** a folder of his */
    fun pickFolder(got: (jalees.novels.Folder) -> Unit) {}
    /** a new file, where he chooses to put it */
    fun saveFile(name: String, type: String, write: (java.io.OutputStream) -> Unit, done: (Boolean) -> Unit)
    /** a picture of his own, or one taken now */
    fun pickPicture(camera: Boolean, got: (ByteArray) -> Unit)
    /** the camera on a book's barcode, or ([many]) on book after book: what it read */
    fun scan(many: Boolean = false, got: (List<String>) -> Unit)
    /** whether the phone can blur what is on the screen (Android 12 on) */
    val blurs: Boolean get() = true
    /** the screen stays awake */
    fun awake(on: Boolean) {}
    /** the running session where the phone shows one (a notification with a clock), or none */
    fun session(s: SessionShown?) {}
    /** a sound that goes round (rain, cafe, fire, waves), or none */
    fun sound(kind: String?, volume: Float) {}
    /** two soft tones */
    fun chime() {}
    /** a notification at its time, and its end */
    fun later(id: String, at: Double, title: String, text: String) {}
    fun cancel(id: String) {}
    /** a notification now ([link]: what a press on it opens), and asking whether Jalees may show them */
    fun tell(id: String, title: String, text: String, link: String) {}
    fun mayTell() {}
    /** asked because he turned something on: whether it may */
    fun mayTell(said: (Boolean) -> Unit) = said(true)
    /** the daily reminder; [skip]: today's goal is met */
    fun remind(on: Boolean, time: String, text: String, skip: Boolean) {}
    /** the phone has a code, a finger or a face to open with; and asking for it */
    val locks: Boolean get() = true
    fun unlock(why: String, done: (Boolean) -> Unit) = done(true)
    /** nothing of Jalees in the list of open apps */
    fun hide(on: Boolean) {}
    /** out to the phone's home screen */
    fun leave() {}
    fun widgets() {}
    /** the language is kept, for the next start and for the names of its notifications */
    fun language(english: Boolean) {}
    /** the phone's own clock to pick a time of day */
    fun pickTime(h: Int, m: Int, got: (Int, Int) -> Unit) {}
    fun paste(): String = ""
    /** the edition that comes with a sample library */
    val demo: Boolean get() = false
    val version: String get() = ""
    /** new chapters looked for with the app closed, or not */
    fun checks(on: Boolean) {}
    /** a folder for what can always be fetched again (the sites' icons) */
    val cache: java.io.File get() = java.io.File(System.getProperty("java.io.tmpdir"), "jalees")
    /** a site in the phone's own browser, or in Jalees's to sign in to it */
    fun site(url: String, signIn: Boolean = false) {}
    /** chapters are coming down: the phone lets it go on with the app away, and says [text]; null when it is over */
    fun working(text: String?) {}
    /** the reading page; what it says goes to [said] */
    fun page(said: (jalees.base.JObj) -> Unit): jalees.reader.Page = error("no page here")
    /** a PDF's pages; null when the file is not there, a NovelError when it can't be read */
    fun pdf(ref: String): jalees.reader.Pdf? = null
    fun jpeg(i: ImageBitmap): ByteArray? = null
    /** words (or a link) to another app, to the clipboard, to the phone's translator */
    fun share(text: String) {}
    fun shareFile(f: java.io.File, type: String) = shareFiles(listOf(f), type)
    fun shareFiles(l: List<java.io.File>, type: String) {}
    /** an html page of our own (its fonts at [jalees.web.Net.HOME]) printed on A4 into a PDF; and shown, 595 wide, as small as [k], with its height told */
    suspend fun print(html: String, to: java.io.File): Boolean = false
    @Composable fun Html(html: String, k: Float, m: androidx.compose.ui.Modifier, tall: (Float) -> Unit) {}
    fun copy(text: String) {}
    /** a file the app itself carries, or null */
    fun asset(path: String): ByteArray? = null
    fun translate(text: String) {}
    /** a word said aloud by the phone's own voice, in its language («en-US») */
    fun say(text: String, lang: String) {}
    /** the phone's own name, as his account lists where it is signed in */
    val device: String get() = "Android"
    /** reading aloud */
    val speaker: jalees.gemini.Speaker? get() = null
    /** the screen's brightness, while Jalees is on it */
    var bright: Float get() = 1f; set(v) {}
    /** the screen stays upright, however the phone is held */
    fun upright(on: Boolean) {}
    @Composable fun Back(on: Boolean, back: () -> Unit)
}
/** [start]: when its clock began, as if it had never stopped (ms); [elapsed] in ms. */
class SessionShown(val title: String, val place: String, val listening: Boolean, val start: Double, val elapsed: Double, val paused: Boolean, val cover: String?)
lateinit var host: Host
