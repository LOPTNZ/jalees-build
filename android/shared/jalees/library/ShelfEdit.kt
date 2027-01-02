package jalees.library

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import jalees.base.Json
import jalees.data.Library
import jalees.ui.Toasts
import jalees.ui.host

/** Editing the shelf (ShelfEditor.swift): a copy of its rows to change, then kept or left. All places are in centimetres from a row's start. */
object ShelfEdit {
    var rows by mutableStateOf<List<List<Spot>>?>(null); private set
    /** where what is being dragged would land: a row, and before the book at [index], or at a free place */
    class Mark(val row: Int, val index: Int?, val at: Double?)
    var mark by mutableStateOf<Mark?>(null)
    val on get() = rows != null
    val gaps get() = rows?.any { r -> r.any { it.gap > 0 } } == true

    fun begin(now: List<List<Spot>>) { rows = now; mark = null }
    fun leave() { rows = null; mark = null }
    fun keep() { rows?.let { Shelf.save(it.filter { r -> r.isNotEmpty() }) }; leave(); Toasts.shared.say("تم حفظ ترتيب الرف") }
    /** the books close together */
    fun pack() { rows = rows?.map { r -> r.map { it.copy(gap = 0.0) } } }
    fun find(id: String): Pair<Int, Int>? { rows?.forEachIndexed { r, l -> val i = l.indexOfFirst { it.id == id }; if (i >= 0) return r to i }; return null }
    fun pose(id: String, p: String) { rows = rows?.map { r -> r.map { if (it.id == id) it.copy(pose = p) else it } } }
    fun toRow(id: String, by: Int) { val (r, i) = find(id) ?: return; val l = rows!!.map { it.toMutableList() }.toMutableList(); val x = l[r].removeAt(i).copy(gap = 0.0); val to = (r + by).coerceAtLeast(0); while (to >= l.size) l.add(mutableListOf()); l[to].add(x); rows = l }

    data class Slot(val off: Double, val w: Double, val items: List<Spot>)
    private const val NEXT = 2 / ShelfSize.K
    /** Where each slot of a row stands; a pile is one. */
    fun slots(row: List<Spot>): List<Slot> { val out = ArrayList<Slot>(); for (x in row) { val w = Library.state.book(x.id)?.let { ShelfSize.width(it, x.pose) / ShelfSize.K } ?: 0.0; val last = out.lastOrNull()
        if (x.pose == "flat" && x.gap == 0.0 && last?.items?.first()?.pose == "flat") out[out.size - 1] = last.copy(w = maxOf(last.w, w), items = last.items + x) else out.add(Slot((last?.let { it.off + it.w + NEXT } ?: 0.0) + x.gap, w, listOf(x))) }; return out }
    /** Gaps from wanted places; books never stand over one another, and a gap under a quarter of a centimetre closes. */
    fun regap(l: List<Slot>): List<Spot> { var end = 0.0; val out = ArrayList<Spot>(); for (p in l.sortedBy { it.off }) { var g = maxOf(0.0, p.off - end); if (g < 0.25) g = 0.0; g = Math.round(g * 10) / 10.0; p.items.forEachIndexed { k, x -> out.add(x.copy(gap = if (k == 0) g else 0.0)) }; end += g + p.w + NEXT }; return out }

    /** Where a finger [x] centimetres from the start of row [r] would put [ids]: before or after the book under it, or a free place for their middle. */
    fun aim(ids: List<String>, r: Int, x: Double): Mark {
        val row = rows?.getOrNull(r) ?: emptyList()
        for (s in slots(row)) { val left = s.items.filter { it.id !in ids }; if (left.isNotEmpty() && x >= s.off - 1 / ShelfSize.K && x <= s.off + s.w) return Mark(r, if (x < s.off + s.w / 2) row.indexOfFirst { it.id == left.first().id } else row.indexOfFirst { it.id == left.last().id } + 1, null) }
        val w = slots(rows.orEmpty().flatten().filter { it.id in ids }.map { it.copy(gap = 0.0) }).maxOfOrNull { it.w } ?: 0.0
        return Mark(r, null, maxOf(0.0, x - w / 2))
    }
    fun drop(ids: List<String>, m: Mark) { mark = null; if (m.index != null) between(ids, m.row, m.index) else free(ids, m.row, m.at ?: 0.0); host.tick() }
    private fun between(ids: List<String>, r: Int, index: Int) { val l = (rows ?: return).map { it.toMutableList() }.toMutableList(); var at = index; val x = ArrayList<Spot>()
        for (id in ids) for ((ri, row) in l.withIndex()) { val i = row.indexOfFirst { it.id == id }; if (i >= 0) { if (ri == r && i < at) at--; x.add(row.removeAt(i).copy(gap = 0.0)); break } }
        if (x.isEmpty()) return; while (r >= l.size) l.add(mutableListOf()); l[r].addAll(at.coerceIn(0, l[r].size), x); rows = l }
    /** Into an empty place: they stay where they are put, and every other book keeps its own. */
    private fun free(ids: List<String>, r: Int, at: Double) { val l = (rows ?: return).toMutableList(); val x = ids.mapNotNull { id -> l.flatten().firstOrNull { it.id == id } }; if (x.isEmpty()) return; val from = find(ids[0])?.first
        fun rest(row: List<Spot>) = slots(row).mapNotNull { s -> s.copy(items = s.items.filter { it.id !in ids }).takeIf { it.items.isNotEmpty() } }
        while (r >= l.size) l.add(emptyList()); if (from != null && from != r) l[from] = regap(rest(l[from])); l[r] = regap(rest(l[r]) + Slot(maxOf(0.0, at), slots(x.map { it.copy(gap = 0.0) }).maxOf { it.w }, x)); rows = l }
}
