package jalees.novels

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import jalees.base.*
import jalees.ui.host

/** New chapters of his novels: looked for when Jalees opens (once an hour at most), when he asks, and in the background; a novel he chose says so once that many have gathered (NewChapters.swift). */
object NewChapters {
    val thresholds = listOf(1, 3, 5, 10, 20)
    /** 0: nothing is said for this novel; else once this many have gathered */
    fun threshold(n: Int) = Db.get("alert.$n")?.toIntOrNull() ?: 0
    /** (only chapters from now on count) */
    fun setThreshold(n: Int, k: Int) { Db.set("alert.$n", if (k > 0) "$k" else null); if (k > 0) { Db.set("alert.last.$n", "${secs()}"); host.mayTell() }; turn++ }
    var turn by mutableIntStateOf(0); private set
    var background: Boolean get() = Db.get("updates.background") != "0"; set(v) { Db.set("updates.background", if (v) "1" else "0"); host.checks(v) }

    var checking by mutableStateOf(false); private set
    var line by mutableStateOf(""); private set
    val last get() = Db.get("updates.checked")?.toDoubleOrNull() ?: 0.0
    /** How many came. One check at a time. */
    suspend fun check(): Int { if (checking) return 0; checking = true; line = "أفحص رواياتك"; return try { Novels.checkAll { line = it } } finally { checking = false; tell(); turn++ } }
    suspend fun checkIfDue(age: Double = 3600.0) { if (!checking && secs() - last > age && Novels.list.any { it.fromSite && it.book.isNotEmpty() }) check() }

    /** «وصل فصل جديد», «وصلت 7 فصول جديدة», «وصل 100 فصل جديد» */
    fun said(k: Int): String { if (k == 1) return "وصل فصل جديد".tr; if (k == 2) return "وصل فصلان جديدان".tr; val m = k % 100; return (if (m in 3..10) "وصلت {} فصول جديدة" else if (m <= 2) "وصل {} فصل جديد" else "وصل {} فصلًا جديدًا").put("$k") }
    private fun tell() { val at = secs(); for (n in Novels.list) { val k = threshold(n.id); if (k == 0 || n.book.isEmpty()) continue
        val rows = Db.query("SELECT num FROM chapters WHERE novel=? AND read=0 AND found IS NOT NULL AND found>? ORDER BY idx DESC", n.id, Db.get("alert.last.${n.id}")?.toDoubleOrNull() ?: at); if (rows.size < k) continue
        host.tell("ch.${n.id}", n.title, said(rows.size) + (rows[0].str("num").takeIf { it.isNotEmpty() && it != "0" }?.let { " · " + "آخرها الفصل {}".put(it) } ?: ""), "wird://novel/${n.id}"); Db.set("alert.last.${n.id}", "$at") } }
    /** «التحديثات» was opened: what is in it is seen */
    fun seen() { Db.set("updates.seen", "${secs()}"); turn++ }
    /** come since then, and not read */
    fun unseen() = Db.count("SELECT COUNT(*) FROM chapters c JOIN novels n ON n.id=c.novel WHERE c.read=0 AND c.found IS NOT NULL AND c.found>? AND n.book IS NOT NULL AND n.book!=''", Db.get("updates.seen")?.toDoubleOrNull() ?: 0.0)
}
