package jalees.app

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.dp
import jalees.base.*
import jalees.data.*
import jalees.library.BookLayer
import jalees.ui.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Taking a copy of everything out, and bringing one back (from this phone or from the iPhone). */
object Backups {
    /** (some phones give a .json no type of its own, so any file may be picked; what is not ours is refused) */
    fun pick() = host.pickFile(listOf("application/json", "application/octet-stream", "text/plain", "*/*")) { _, open ->
        ui.launch {
            val f = withContext(Dispatchers.IO) { Backup.look(open) }
            if (f == null) Toasts.shared.say("الملف ما هو نسخة احتياطية من جليس") else Over.sheet { RestoreSheet(f, it) }
        }
    }
    fun save() = host.saveFile(Backup.name, "application/json", Backup::write) { ok -> Toasts.shared.say(if (ok) "انحفظت النسخة الاحتياطية" else "ما قدرت أحفظ النسخة") }

    private fun home() { Over.clear(); BookLayer.close(); Nav.clear(); Nav.go(Tab.Library); jalees.settings.Reminder.sync(); host.widgets() }
    /** books, sessions, notes, pictures and novels go; the settings and the achievements stay. The pictures go once the empty library is written, so a stop in between can't leave books whose covers are gone. */
    fun reset() { val old = Library.state; val pictures = old.books.flatMap(Backup::pictures); jalees.reading.Reading.stop(); jalees.reader.Readers.close(); jalees.novels.Downloads.cancel()
        Library.replace(Library.upgrade(Library.empty().with("goals" to old.rest["goals"], "ach" to old.rest["ach"], "set" to old.settings.raw).filterValues { it != null })); if (jalees.novels.Db.open) { jalees.novels.Db.run("DELETE FROM novels WHERE source != 'sample'"); jalees.novels.Novels.reload() }
        home(); Toasts.shared.say("بدأت من الصفر"); ui.launch { Library.saveNow(); withContext(Dispatchers.IO) { for (p in pictures) Library.deleteImage(p) }; Images.forget() } }
    /** the sample library again (only in the edition that came with it) */
    fun sample() { val old = Library.state; val s = host.asset("seed/seed.json")?.toString(Charsets.UTF_8) ?: return; Library.replace(Library.upgrade(Library.seed(s)).with("set" to old.settings.raw, "ach" to old.rest["ach"], "achInit" to true)); for (i in listOf("s_mis", "s_lotm", "s_lotm_sp", "s_aga")) host.asset("seed/$i.jpg")?.let { Library.putImage(it, id = i) }; Images.forget(); home() }

    suspend fun restore(f: Backup.Found) {
        val ok = withContext(Dispatchers.IO) { Backup.restore(f) }
        if (!ok) { Toasts.shared.say("ما قدرت أقرأ الملف. بياناتك ما تغيّرت."); return }
        jalees.reading.Reading.stop(); Images.forget(); BookLayer.close(); Nav.go(Tab.Library); Toasts.shared.say("تمت الاستعادة"); jalees.settings.Reminder.sync(); host.widgets()
    }
}

@Composable fun RestoreSheet(f: Backup.Found, close: () -> Unit) {
    var busy by remember { mutableStateOf(false) }; val l = L
    SheetPage("استعادة نسخة", close) {
        T("النسخة فيها ${Words.cnt(f.books, Words.books)} من ${Words.date(f.at, year = true)}.", body(15))
        T("بتحل محل كل بياناتك الحالية في التطبيق. قبل الاستعادة نحفظ نسخة من بياناتك الحالية داخل التطبيق، وإذا تبي نسخة معك صدّرها أول.", body(14), Modifier.fillMaxWidth().clip(Corner.control).background(l.accentSoft).padding(horizontal = 14.dp, vertical = 12.dp), line = 1.6f)
        JButton(if (busy) "جاري الاستعادة…" else "استعادة", Modifier.fillMaxWidth(), primary = true, on = !busy) { busy = true; ui.launch { Backups.restore(f); close() } }
    }
}
