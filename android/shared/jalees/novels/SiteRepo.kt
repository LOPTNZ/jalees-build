package jalees.novels

import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import jalees.base.*
import jalees.library.*
import jalees.ui.*
import jalees.web.Net
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest

/** «مستودع المواقع»: a link to an index of sites' definitions that Jalees downloads and keeps, so a site that changed its pages, or a new one, works without a new version. One downloaded takes the place of the app's own unless the app's is newer (SiteRepo.swift). */
object SiteRepo {
    class Site(val raw: JObj) { val id get() = raw.str("id"); val name get() = raw.str("name"); val version get() = raw.int("version", 1) }
    var url: String get() = Db.get("repo.url") ?: ""; set(v) = Db.set("repo.url", v.trim().ifEmpty { null })
    var installed: List<Site> get() = @Suppress("UNCHECKED_CAST") ((Json.parseOrNull(Db.get("repo.sites") ?: "") as? List<*>) ?: emptyList<Any>()).mapNotNull { (it as? JObj)?.let(::Site) }; private set(v) = Db.set("repo.sites", Json.write(v.map { it.raw }))
    private var last: Double get() = Db.get("repo.updated")?.toDoubleOrNull() ?: 0.0; set(v) = Db.set("repo.updated", "$v")
    /** where the definitions are kept, set by the phone with what starts the sites' page again after a change */
    var folder: File? = null; var changed: () -> Unit = {}
    private fun file(id: String) = File(folder!!.apply { mkdirs() }, "$id.js")
    /** each downloaded definition, as it is run after the app's own: an old copy never undoes a newer one of the app's (by their `updated` day) */
    fun scripts(): List<String> = if (folder == null) emptyList() else installed.mapNotNull { s -> file(s.id).takeIf(File::exists)?.readText() }.map { "var before={},k;for(k in (window.Sources||{}))before[k]=window.Sources[k];try{(function(){$it\n})()}catch(e){}for(k in before){var now=window.Sources[k];if(now&&now!==before[k]&&String(before[k].updated||'')>String(now.updated||''))window.Sources[k]=before[k]}" }

    /** (the tests put their own) */
    var wire: suspend (String) -> Pair<Int, ByteArray> = { u -> withContext(Dispatchers.IO) { (URL(u).openConnection() as HttpURLConnection).run { try { connectTimeout = 15_000; readTimeout = 30_000; setRequestProperty("User-Agent", Net.AGENT); val c = responseCode; c to if (c == 200) inputStream.use { it.readBytes() } else ByteArray(0) } finally { disconnect() } } } }
    private fun tailscale(h: String) = h.endsWith(".ts.net") || h.split(".").mapNotNull { it.toIntOrNull() }.let { it.size == 4 && it[0] == 100 && it[1] in 64..127 }

    /** Reads the index and takes every site that is new or has a higher version: the names added, and updated. https only (a definition is code), or his own server inside Tailscale; a file from another host than the index's is not taken, nor one that is not what the index says it is. */
    suspend fun update(): Pair<List<String>, List<String>> {
        val base = try { URL(url) } catch (_: Exception) { throw NovelError("الرابط مو صحيح") }; val h = base.host.lowercase(); val secure = base.protocol.lowercase() == "https"; if (h.isEmpty() || !secure && !(base.protocol.lowercase() == "http" && tailscale(h))) throw NovelError("الرابط مو صحيح")
        val (c, d) = wire(url); if (c != 200) throw NovelError("المستودع ردّ بالرمز {}".put("$c")); val list = Json.obj(d.toString(Charsets.UTF_8))?.takeIf { it["sites"] is List<*> }?.objs("sites") ?: throw NovelError("الرابط ما فيه قائمة مواقع (index.json) يفهمها جليس")
        val have = installed.associateBy { it.id }.toMutableMap(); val added = ArrayList<String>(); val updated = ArrayList<String>()
        for (s in list) { val id = s.str("id"); if (!Regex("^[a-z0-9_-]{2,40}$").matches(id) || s.str("file").isEmpty()) continue; val u = try { URL(base, s.str("file")) } catch (_: Exception) { continue }; val v = s["version"]?.toString()?.toDoubleOrNull()?.toInt() ?: 1
            if (have[id]?.let { it.version >= v } == true || u.protocol != base.protocol || u.host.lowercase() != h || u.port != base.port) continue
            val (k, b) = try { wire(u.toString()) } catch (e: CancellationException) { throw e } catch (_: Exception) { continue }; val t = b.toString(Charsets.UTF_8); if (k != 200 || b.size >= 600_000 || "Sources" !in t) continue
            val sum = s.str("sha256").lowercase(); if (sum.isNotEmpty() && MessageDigest.getInstance("SHA-256").digest(b).joinToString("") { "%02x".format(it) } != sum) continue
            withContext(Dispatchers.IO) { file(id).writeText(t) }; val name = s.str("name").ifEmpty { id }; (if (have[id] == null) added else updated).add(name); have[id] = Site(jobj("id" to id, "name" to name, "version" to v, "file" to u.toString(), "lang" to s.optStr("lang"))) }
        installed = have.values.sortedBy { it.name }; last = secs(); if (added.isNotEmpty() || updated.isNotEmpty()) again(); return added to updated }
    private fun again() { Sources.forget(); changed() }
    /** once a day, quietly, when «تصفّح» opens */
    suspend fun updateIfDue() { if (folder == null || url.isEmpty() || secs() - last < 86_400) return; try { update() } catch (e: CancellationException) { throw e } catch (_: Exception) {} }
    fun remove(id: String) { file(id).delete(); installed = installed.filter { it.id != id }; again() }
}

@Composable fun SiteRepoSheet(close: () -> Unit) { var link by remember { mutableStateOf(SiteRepo.url) }; var sites by remember { mutableStateOf(SiteRepo.installed) }; var busy by remember { mutableStateOf(false) }; var note by remember { mutableStateOf<String?>(null) }
    SheetPage("مستودع المواقع", close, action = "تم" to close) {
        Field(link, { link = it }, "https://…/index.json", icon = Ic.Link, clear = true, label = "رابط المستودع", keys = androidx.compose.foundation.text.KeyboardOptions(keyboardType = androidx.compose.ui.text.input.KeyboardType.Uri))
        JButton(if (busy) "يحدّث…" else "حدّث من المستودع", Modifier.fillMaxWidth(), primary = true, icon = Ic.Refresh, on = link.isNotBlank() && !busy) { busy = true; note = null; SiteRepo.url = link; ui.launch { note = try { val (a, u) = SiteRepo.update(); if (a.isEmpty() && u.isEmpty()) "كل المواقع على آخر نسخة".tr else listOfNotNull(a.takeIf { it.isNotEmpty() }?.let { "انضاف: ".tr + it.joinToString("، ") }, u.takeIf { it.isNotEmpty() }?.let { "تحدّث: ".tr + it.joinToString("، ") }).joinToString("\n") } catch (e: CancellationException) { throw e } catch (e: Exception) { (e as? NovelError)?.say ?: "تعذّر الاتصال بالموقع" }; sites = SiteRepo.installed; busy = false } }
        note?.let { T(it, body(14, Medium)) }; Hint("قائمة مواقع (index.json) وملفاتها. جليس يحدّثها لحاله مرة باليوم، والموقع المنزّل ياخذ مكان اللي داخل التطبيق. أضف مستودع تثق فيه بس.")
        if (sites.isNotEmpty()) FormSection("المنزّلة") { sites.forEachIndexed { i, s -> Cell(last = i == sites.size - 1) { Plain(s.name, body(15), Modifier.weight(1f), 1); Plain("v${s.version}", body(13, color = L.ink2), lines = 1); Box(Modifier.press(label = "احذف") { Over.ask("احذف «${s.name}»؟", "يرجع تعريف الموقع اللي داخل التطبيق، لو كان فيه.", "احذف") { SiteRepo.remove(s.id); sites = SiteRepo.installed } }.size(36.dp), Alignment.Center) { Icon(Ic.Trash, 18, L.ink2) } } } }
    } }
