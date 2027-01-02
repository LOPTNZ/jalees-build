package jalees.data

import jalees.base.*
import jalees.novels.BackupMore
import jalees.novels.Db
import jalees.novels.NovelShelf
import jalees.novels.Novels
import jalees.novels.Relink
import java.io.File
import java.io.InputStream
import java.io.OutputStream
import java.util.Base64

/** One file that opens on both: {app, v, exported, state, images, novels, more} (Backup in Settings.swift, BackupMore.swift).
 *  Read and written piece by piece: a library's covers are tens of megabytes. */
object Backup {
    /** What a picked file says of itself, before anything is changed. */
    class Found(val books: Int, val at: Double, val novels: Int, val open: () -> InputStream)

    val name get() = "jalees-backup-${Words.dkey(now())}.json"

    private fun read(i: InputStream, each: (String, Any?) -> Unit = { _, _ -> }): JObj? = try {
        @Suppress("UNCHECKED_CAST") (i.bufferedReader().use { Json.read(it, "images", each) } as? JObj)?.takeIf { it.str("app") in listOf("jalees", "wird") && it.obj("state")["books"] is List<*> }
    } catch (_: Exception) { null } catch (_: OutOfMemoryError) { null }

    /** A file he picked: what it holds, or null when it is not Jalees's (or is cut short). */
    fun look(open: () -> InputStream): Found? = try { read(open()) } catch (_: Exception) { null }?.let { Found(it.obj("state").arr("books").size, it.num("exported"), it.arr("novels").size, open) }

    /** Everything is replaced by the backup. What is there now is kept as a copy first, and nothing is touched until the
     *  whole file has been read well. */
    suspend fun restore(f: Found): Boolean {
        val o = read(f.open()) ?: return false
        Library.saveNow(); Library.keep("state.before-restore-${System.currentTimeMillis() / 1000}.json")
        // (the same id is the same picture: a second reading only writes them down)
        read(f.open()) { id, v -> (v as? String)?.let(::bytes)?.let { Library.putImage(it, id = id) } }
        val moved = if (Db.open) Novels.import(o.objs("novels")).also { BackupMore.restore(o.obj("more")) } else emptyMap()
        Library.replace(Library.upgrade(o.obj("state")).with("timer" to null, "imgMig" to true))
        if (Db.open) { Library.change { it.copy(books = Relink.all(it.books, moved)) }; NovelShelf.all() }
        Library.saveNow()
        return true
    }

    /** The whole library into a file. */
    fun write(out: OutputStream) {
        val s = Library.state; val w = out.bufferedWriter()
        w.append("{\"app\":\"jalees\",\"v\":3,\"exported\":").append(Json.num(now())).append(",\"state\":"); Json.put(w, s.json)
        w.append(",\"images\":{"); var first = true
        for (id in s.books.flatMap(::pictures).distinct()) {
            val d = Library.imageBytes(id) ?: continue
            if (!first) w.append(','); first = false
            Json.put(w, id); w.append(":\"data:").append(mime(d)).append(";base64,").append(Base64.getEncoder().encodeToString(d)).append('"')
        }
        w.append('}')
        if (Db.open) { w.append(",\"novels\":"); Json.put(w, Novels.export()); w.append(",\"more\":"); Json.put(w, BackupMore.export()) }
        w.append('}'); w.flush()
    }

    /** A book's pictures: its cover and spine, its characters' faces, and whatever was put in any other note. */
    fun pictures(b: Book): List<String> = (listOf(b.raw.optStr("cover"), b.raw.optStr("spine")) +
        listOf("quotes", "thoughts", "infos", "words", "chars").flatMap { k -> b.raw.objs(k).map { it.optStr(if (k == "chars") "photo" else "img") } }).filterNotNull().filter { it.isNotEmpty() }

    private fun bytes(url: String): ByteArray? = url.takeIf { it.startsWith("data:") }?.substringAfter(',', "")?.takeIf { it.isNotEmpty() }?.let { try { Base64.getMimeDecoder().decode(it) } catch (_: IllegalArgumentException) { null } }
    fun mime(d: ByteArray) = when {
        d.size > 3 && d[0] == 0x89.toByte() && d[1] == 0x50.toByte() -> "image/png"
        d.size > 11 && d[0] == 'R'.code.toByte() && d[8] == 'W'.code.toByte() -> "image/webp"
        d.size > 2 && d[0] == 'G'.code.toByte() && d[1] == 'I'.code.toByte() -> "image/gif"
        else -> "image/jpeg"
    }
}
