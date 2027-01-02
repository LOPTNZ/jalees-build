package jalees.reader

import jalees.base.*
import kotlin.math.abs

/** The places left by jumping: back to where he was reading, and forward again. Two jumps in a row are one absence: back goes to the page he was reading, and every stop stays in the list a hold opens. The way back is offered three minutes after the last jump, then leaves the screen; its places stay in the list for a day (ReaderTrail.swift). Times in seconds. */
data class Trail(val back: List<Spot> = emptyList(), val fwd: List<Spot> = emptyList(), /** stops he did not stay at */ val stops: List<Spot> = emptyList(), /** where the last jump landed; none once he reads there */ private val landed: Spot? = null) {
    data class Spot(val ch: Int, val p: Int, val o: Double, val at: Double = 0.0) { constructor(x: JObj) : this(x.int("ch"), x.int("p"), x.num("o"), x.num("at")); val json get() = jobj("ch" to ch, "p" to p, "o" to o, "at" to at); fun like(s: Spot) = ch == s.ch && abs(p - s.p) < 3 }
    constructor(x: JObj) : this(x.objs("back").map(::Spot), x.objs("fwd").map(::Spot), x.objs("stops").map(::Spot), x.optObj("landed")?.let(::Spot))
    val json get() = jobj("back" to back.map { it.json }, "fwd" to fwd.map { it.json }, "stops" to stops.map { it.json }, "landed" to landed?.json)
    val isEmpty get() = back.isEmpty() && fwd.isEmpty()
    val places get() = (back + stops + fwd).sortedByDescending { it.at }

    fun jump(from: Spot, now: Double): Trail { val h = from.copy(at = now)
        // the place he jumps from is the last jump's landing, a moment ago: a glance, and not where he was reading
        val glance = landed != null && landed.ch == from.ch && now - landed.at < GLANCE && back.isNotEmpty(); return if (glance) copy(stops = add(h, stops), fwd = emptyList(), landed = null) else copy(back = add(h, back), fwd = emptyList(), landed = null) }
    fun land(ch: Int, now: Double) = copy(landed = Spot(ch, 0, 0.0, now))
    /** the chapter he landed in was read to its end: he is reading here now */
    fun read(ch: Int) = if (landed?.ch == ch) copy(landed = null) else this
    /** the place to go to, and the trail after it */
    fun goBack(from: Spot, now: Double): Pair<Spot, Trail>? = step(back, fwd, from, now)?.let { (s, a, b) -> s to copy(back = a, fwd = b, landed = null) }
    fun goForward(from: Spot, now: Double): Pair<Spot, Trail>? = step(fwd, back, from, now)?.let { (s, a, b) -> s to copy(fwd = a, back = b, landed = null) }
    /** one of the list: the place he is at is kept behind him */
    fun go(to: Spot, from: Spot, now: Double) = Trail(add(from.copy(at = now), back - to), fwd - to, stops - to)
    /** when the way back stops being offered; none when there is none */
    val ends get() = if (isEmpty) null else places.first().at + OFFERED
    /** three minutes after the last jump he has settled: nothing to go back to any more */
    fun settle(now: Double): Trail { val e = ends ?: return this; return if (now < e) this else Trail(stops = (stops + back + fwd).sortedBy { it.at }.takeLast(20)) }
    /** what is a day old goes, and so does a chapter the novel no longer has */
    fun clean(now: Double, has: (Int) -> Boolean): Trail { fun ok(s: Spot): Boolean { return now - s.at < KEEP && has(s.ch) }; return copy(back = back.filter(::ok), fwd = fwd.filter(::ok), stops = stops.filter(::ok)) }

    companion object { const val GLANCE = 180.0; const val KEEP = 86_400.0; const val OFFERED = 180.0
        private fun add(s: Spot, l: List<Spot>) = (l.filter { !it.like(s) } + s).takeLast(20)
        /** (a place he is already at is no step) */
        private fun step(a: List<Spot>, b: List<Spot>, here: Spot, now: Double): Triple<Spot, List<Spot>, List<Spot>>? { val from = a.dropLastWhile { it.like(here) }; val s = from.lastOrNull() ?: return null; val h = here.copy(at = now); return Triple(s, from.dropLast(1), if (b.lastOrNull()?.like(h) == true) b else b + h) }
    }
}
