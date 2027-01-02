package jalees.data

import jalees.base.*
import kotlin.math.abs

// Who is under whom, and where each stands (Kinship.swift, his note: «شجرة الشخصيات والعلاقات لا تزال سيئة وغير مضبوطة»). A tree is made of marriages, not of rows: children hang under their own two parents, each wife has her own children, brothers and sisters share their parents without being told, and nobody stands over anybody. No drawing here; the checks are tests/KinTest.kt.

/** People joined by who begot whom (or who taught whom), one connected family at a time, in the order they appear in the novel. */
class KinGraph(val people: List<String>, val couples: List<List<String>> = emptyList(), /** two parents of the same child who were never written as married */ val loose: Set<String> = emptySet(), val unions: List<Union> = emptyList(), /** a parent nobody wrote, between a grandchild and a grandparent */ val ghosts: Set<String> = emptySet()) {
    /** [parents]: none (brothers and sisters whose parents he has not written), one, or the two of a couple */
    data class Union(val parents: List<String>, val kids: List<String>)
    val gen = HashMap<String, Int>()
    val levels get() = (gen.values.maxOrNull() ?: -1) + 1
    fun parents(id: String) = unions.filter { id in it.kids }.flatMap { it.parents }
    fun kids(id: String) = unions.filter { id in it.parents }.flatMap { it.kids }.distinct()
    fun spouses(id: String) = couples.filter { id in it }.mapNotNull { c -> c.firstOrNull { it != id } }
    /** of both parents or of one (his father's children by another wife are his brothers too) */
    fun siblings(id: String): List<String> { val up = parents(id).toSet(); return unions.filter { u -> id in u.kids || u.parents.any { it in up } }.flatMap { it.kids }.distinct().filter { it != id && it !in up } }

    /** The part of the graph these people make, its generations counted again from 0. */
    fun only(keep: Set<String>): KinGraph { val c = couples.filter { it[0] in keep && it[1] in keep }; val keys = c.map { key(it[0], it[1]) }.toSet()
        // (a bracket over one child alone says nothing)
        return KinGraph(people.filter { it in keep }, c, loose.filter { it in keys }.toSet(), unions.mapNotNull { u -> val k = u.kids.filter { it in keep }; val p = u.parents.filter { it in keep }; if (k.isEmpty() || p.isEmpty() && k.size < 2) null else Union(p, k) }, ghosts.filter { it in keep }.toSet()).also { it.count() } }
    private fun count() { gen.clear()
        for (start in people) if (start !in gen) { gen[start] = 0; val queue = ArrayDeque(listOf(start)); while (queue.isNotEmpty()) { val x = queue.removeFirst(); val at = gen.getValue(x); fun put(y: String, d: Int) { if (y !in gen) { gen[y] = at + d; queue.add(y) } }
            spouses(x).forEach { put(it, 0) }; for (u in unions) { if (x in u.kids) { u.kids.forEach { put(it, 0) }; u.parents.forEach { put(it, -1) } }; if (x in u.parents) { u.parents.forEach { put(it, 0) }; u.kids.forEach { put(it, 1) } } } } }
        // whoever married up or down a generation: a child still stands under every parent
        for (i in 0..people.size) { var moved = false; for (u in unions) { val low = u.parents.mapNotNull { gen[it] }.maxOrNull() ?: -1000; for (k in u.kids) if ((gen[k] ?: 0) <= low) { gen[k] = low + 1; moved = true } }; for (c in couples) if (gen[c[0]] != gen[c[1]]) { val m = maxOf(gen[c[0]] ?: 0, gen[c[1]] ?: 0); gen[c[0]] = m; gen[c[1]] = m; moved = true }; if (!moved) break }
        val low = gen.values.minOrNull() ?: 0; for (k in gen.keys.toList()) gen[k] = gen.getValue(k) - low }
    /** The family as it is around one of them: parents and grandparents, brothers and sisters, wives or husbands, children and grandchildren, and whoever shares a child shown with one of these. */
    fun around(id: String): KinGraph { val keep = hashSetOf(id); val up = parents(id); keep += up; for (p in up) keep += parents(p); val b = siblings(id); keep += b; for (x in b) keep += parents(x); keep += spouses(id); for (k in kids(id)) { keep += k; keep += parents(k); for (g in kids(k)) { keep += g; keep += parents(g) } }; return only(keep) }
    /** What [x] is to [id], when the tree says it and he did not (null: nothing close). */
    fun kin(x: String, id: String): RelKind? = when { x in parents(id) -> RelKind.Parent; x in kids(id) -> RelKind.Child; x in spouses(id) -> RelKind.Spouse; x in siblings(id) -> RelKind.Sibling; parents(id).any { x in parents(it) } -> RelKind.Grandparent; kids(id).any { x in kids(it) } -> RelKind.Grandchild; else -> null }

    companion object {
        fun key(a: String, b: String) = if (a < b) "$a|$b" else "$b|$a"
        /** Every family of the book. [rels]: what each character's others are to it, from both sides (Relations.of). */
        fun families(chars: List<Person>, rels: Map<String, List<CharRel>>): List<KinGraph> { val ids = chars.map { it.id }.toSet(); val sex = chars.associate { it.id to it.gender }
            fun female(id: String): Boolean? { return when (sex[id]) { "f" -> true; "m" -> false; null -> null; else -> rels.values.firstNotNullOfOrNull { l -> l.firstNotNullOfOrNull { if (it.to == id) it.female else null } } } }
            val parents = LinkedHashMap<String, ArrayList<String>>(); val couples = ArrayList<List<String>>(); val brothers = ArrayList<Pair<String, String>>(); val grands = ArrayList<Pair<String, String>>(); val seen = HashSet<String>()
            fun add(p: String, k: String) { if (p != k && p !in (parents[k] ?: emptyList()) && k !in (parents[p] ?: emptyList())) parents.getOrPut(k) { ArrayList() }.add(p) }; fun once(t: String, a: String, b: String): Boolean { return a != b && a in ids && b in ids && seen.add(t + key(a, b)) }
            for (c in chars) for (r in rels[c.id] ?: emptyList()) if (r.to in ids) when (r.kind) { RelKind.Parent -> add(r.to, c.id); RelKind.Child -> add(c.id, r.to); RelKind.Spouse -> if (once("s", c.id, r.to)) couples.add(listOf(c.id, r.to)); RelKind.Sibling -> if (once("b", c.id, r.to)) brothers.add(c.id to r.to); RelKind.Grandparent -> if (once("g", c.id, r.to)) grands.add(r.to to c.id); RelKind.Grandchild -> if (once("g", c.id, r.to)) grands.add(c.id to r.to); else -> {} }
            // a brother's parents are his brother's (until nothing more follows)
            var moved = true; while (moved) { moved = false; for ((a, b) in brothers) { parents[a]?.let { p -> if (b !in parents && b !in p) { parents[b] = ArrayList(p); moved = true } }; parents[b]?.let { p -> if (a !in parents && a !in p) { parents[a] = ArrayList(p); moved = true } } } }
            // a grandparent with nobody between: a parent not written stands there (one for each grandchild's side)
            val ghosts = sortedSetOf<String>(); for ((g, c) in grands) { val ps = parents[c] ?: emptyList<String>(); if (ps.any { g in (parents[it] ?: emptyList()) }) continue; val ghost = "?$c"; if (ghost in ghosts) { if ((parents[ghost]?.size ?: 0) < 2) parents.getOrPut(ghost) { ArrayList() }.add(g) } else if (ps.size < 2) { ghosts.add(ghost); parents.getOrPut(c) { ArrayList() }.add(ghost); parents[ghost] = arrayListOf(g) } }
            // the marriages, each with its children
            val loose = HashSet<String>(); val unions = LinkedHashMap<String, Union>(); fun hang(k: String, ps: List<String>) { val id = ps.sorted().joinToString("|"); val u = unions[id]; unions[id] = if (u == null) Union(ps, listOf(k)) else if (k in u.kids) u else Union(u.parents, u.kids + k) }; val all = chars.map { it.id } + ghosts
            for (k in all) { var ps: List<String> = parents[k] ?: emptyList()
                // the couple among them first; more than two (a father by blood and one by adoption) hang one by one
                val c = couples.firstOrNull { it[0] in ps && it[1] in ps }; if (c != null) { hang(k, c); ps = ps - c.toSet() }
                else if (ps.size == 2 && (female(ps[0]) != female(ps[1]) || female(ps[0]) == null) && ps[1] !in (parents[ps[0]] ?: emptyList()) && ps[0] !in (parents[ps[1]] ?: emptyList())) { couples.add(ps.toList()); loose.add(key(ps[0], ps[1])); hang(k, ps.toList()); ps = emptyList() }
                for (p in ps) hang(k, listOf(p)) }
            // brothers and sisters of parents not written
            val group = HashMap<String, String>(); fun root(a: String): String { var x = a; while (true) { val p = group[x]; if (p == null || p == x) return x; x = p } }
            for ((a, b) in brothers) if (a !in parents && b !in parents) { group.putIfAbsent(a, a); group.putIfAbsent(b, b); group[root(a)] = root(b) }; val own = chars.map { it.id }.filter { it in group }.groupBy(::root).values.filter { it.size > 1 }.map { Union(emptyList(), it) }
            return split(KinGraph(all, couples, loose, unions.values + own, ghosts)) }
        /** Teacher over student, or master over servant: one above, many below, and no marriages. */
        fun lines(chars: List<Person>, rels: Map<String, List<CharRel>>, up: RelKind): List<KinGraph> { val under = HashMap<String, ArrayList<String>>(); val ids = chars.map { it.id }.toSet()
            for (c in chars) for (r in rels[c.id] ?: emptyList()) if (r.to in ids) { val (a, b) = if (r.kind == up) r.to to c.id else if (r.kind == up.inverse) c.id to r.to else continue; if (b !in (under[a] ?: emptyList()) && a !in (under[b] ?: emptyList())) under.getOrPut(a) { ArrayList() }.add(b) }
            return split(KinGraph(chars.map { it.id }, unions = chars.mapNotNull { c -> under[c.id]?.let { Union(listOf(c.id), it) } })) }
        /** Each connected family by itself, its people in their generations. */
        private fun split(g: KinGraph): List<KinGraph> { val next = HashMap<String, HashSet<String>>(); fun join(l: List<String>) { for (a in l) for (b in l) if (a != b) next.getOrPut(a) { HashSet() }.add(b) }; g.couples.forEach(::join); g.unions.forEach { join(it.parents + it.kids) }; val done = HashSet<String>(); val out = ArrayList<KinGraph>()
            for (p in g.people) if (p in next && p !in done) { val stack = arrayListOf(p); val mine = hashSetOf(p); while (stack.isNotEmpty()) for (y in next[stack.removeAt(stack.size - 1)] ?: emptySet<String>()) if (mine.add(y)) stack.add(y); done += mine; out.add(g.only(mine)) }; return out }
    }
}

/** Where everyone stands and how the lines run: a person's middle, and the top of their place. */
class KinLayout(g: KinGraph) {
    class Pt(val x: Float, val y: Float)
    enum class Tie { Couple, Loose, Blood }
    class Line(val tie: Tie, val points: List<Pt>, val tint: Int)
    val at = HashMap<String, Pt>(); val lines = ArrayList<Line>(); var width = 0f; private set; var height = 0f; private set
    private class Cluster(var ids: List<String>) { var x = 0.0 }
    private val rows: List<ArrayList<Cluster>>; private val wives = g.people.associateWith { g.spouses(it).size }

    init { rows = clusters(g); if (g.people.isNotEmpty()) { arrange(g); place(g); draw(g) } }

    /** Each row's groups: one who married, with the wives or husbands at both sides, stay together. */
    private fun clusters(g: KinGraph): List<ArrayList<Cluster>> { val order = g.people.withIndex().associate { (i, p) -> p to i }; val rows = List(g.levels) { ArrayList<Cluster>() }; val done = HashSet<String>()
        for (p in g.people) { if (!done.add(p)) continue; val group = arrayListOf(p); val stack = arrayListOf(p); while (stack.isNotEmpty()) for (s in g.spouses(stack.removeAt(stack.size - 1))) if (done.add(s)) { group.add(s); stack.add(s) }
            // the one with the most marriages in the middle; between equals, the one whose own parents are on the tree
            val hub = group.maxWith(compareBy({ g.spouses(it).size }, { if (g.parents(it).isEmpty()) 0 else 1 }, { -(order[it] ?: 0) })); val used = hashSetOf(hub); var left = emptyList<String>(); var right = emptyList<String>()
            fun chain(s: String): List<String> { used.add(s); return listOf(s) + g.spouses(s).filter { it !in used }.sortedBy { order[it] }.flatMap(::chain) }
            g.spouses(hub).sortedBy { order[it] }.forEachIndexed { i, s -> if (s !in used) { if (i % 2 == 0) right = right + chain(s) else left = chain(s).reversed() + left } }; rows[g.gen[hub] ?: 0].add(Cluster(left + hub + right)) }
        return rows }
    private fun slots(): Map<String, Double> { val o = HashMap<String, Double>(); for (r in rows) { val ids = r.flatMap { it.ids }; ids.forEachIndexed { i, id -> o[id] = i - (ids.size - 1) / 2.0 } }; return o }
    /** how badly the lines run: each crossing, then how far children stand from their parents */
    private fun cost(g: KinGraph): Double { val s = slots(); val edges = HashMap<Int, ArrayList<DoubleArray>>(); var far = 0.0
        for (u in g.unions) { val kids = u.kids.mapNotNull { s[it] }; val wide = (kids.maxOrNull() ?: 0.0) - (kids.minOrNull() ?: 0.0); far += wide; if (u.parents.isEmpty()) continue; val a = u.parents.mapNotNull { s[it] }.sum() / u.parents.size; for (k in u.kids) { val b = s[k] ?: continue; val l = g.gen[k] ?: continue; edges.getOrPut(l) { ArrayList() }.add(doubleArrayOf(a, b)); far += abs(a - b) } }
        var n = 0; for (l in edges.values) for (i in l.indices) for (j in i + 1 until l.size) if ((l[i][0] - l[j][0]) * (l[i][1] - l[j][1]) < 0) n++; return n * 1000 + far }
    /** The order in each row: under one's parents and over one's children, with the fewest crossings. */
    private fun arrange(g: KinGraph) { fun copy(): List<List<Cluster>> { return rows.map { r -> r.map { Cluster(it.ids) } } }; var best = copy(); var least = cost(g)
        fun sort(l: Int, toward: (String) -> List<String>) { val s = slots(); val k = rows[l].map { c -> val w = c.ids.mapNotNull { id -> toward(id).mapNotNull { s[it] }.takeIf { it.isNotEmpty() }?.average() }; c to (w.takeIf { it.isNotEmpty() } ?: c.ids.mapNotNull { s[it] }).average() }.sortedBy { it.second }; rows[l].clear(); rows[l].addAll(k.map { it.first }) }
        /* two neighbours change places, or a couple turns round, wherever it straightens the lines */
        fun settle() { var now = cost(g); for (n in 0 until 8) { var moved = false; for (r in rows) { for (c in r) if (c.ids.size > 1) { c.ids = c.ids.reversed(); val k = cost(g); if (k < now - 0.01) { now = k; moved = true } else c.ids = c.ids.reversed() }; for (i in 0 until r.size - 1) { java.util.Collections.swap(r, i, i + 1); val k = cost(g); if (k < now - 0.01) { now = k; moved = true } else java.util.Collections.swap(r, i, i + 1) } }; if (!moved) break }; if (now < least) { least = now; best = copy() } }
        settle(); repeat(3) { for (l in 1 until rows.size) sort(l, g::parents); settle(); for (l in rows.size - 2 downTo 0) sort(l, g::kids); settle() }; rows.forEachIndexed { i, r -> r.clear(); r.addAll(best[i]) } }

    private fun xs(): HashMap<String, Double> { val o = HashMap<String, Double>(); for (r in rows) for (c in r) c.ids.forEachIndexed { i, id -> o[id] = c.x + (i - (c.ids.size - 1) / 2.0) * (PW + NEAR) }; return o }
    /** where the children of a marriage hang from, and whose place that is: between the two when they stand side by side, else under the one further out */
    private fun anchor(u: KinGraph.Union, x: Map<String, Double>): Pair<Double, List<String>>? { val p = u.parents.firstOrNull() ?: return null; val a = x[p] ?: return null; val q = u.parents.getOrNull(1) ?: return a to listOf(p); val b = x[q] ?: return a to listOf(p); if (abs(a - b) < PW + NEAR + 1) return (a + b) / 2 to u.parents
        // the one with a single marriage is the children's own mother (or father)
        return if ((wives[p] ?: 0) > (wives[q] ?: 0)) b to listOf(q) else a to listOf(p) }
    private fun half(c: Cluster) = (c.ids.size * (PW + NEAR) - NEAR) / 2
    private fun place(g: KinGraph) { for (r in rows) { var x = 0.0; for (c in r) { c.x = x + half(c); x += half(c) * 2 + FAR }; for (c in r) c.x -= (x - FAR) / 2 }; if (rows.size < 2) return
        // Least squares, row by row until it rests: a family's children stand with their middle under their parents (1), and each of them is drawn a little towards that place too (0.12), so nobody pushed aside stays out there with his whole branch.
        val each = 0.12; val seats = rows.map { r -> HashMap<String, Int>().apply { r.forEachIndexed { i, c -> c.ids.forEach { put(it, i) } } } }
        fun settle(l: Int): Double { val x = xs(); val seat = seats[l]; val r = rows[l]; val pull = DoubleArray(r.size); val weight = DoubleArray(r.size)
            for (u in g.unions) { val mine = u.kids.mapNotNull { k -> seat[k]?.let { k to it } }; if (mine.isEmpty() && u.parents.none { it in seat }) continue; val a = anchor(u, x) ?: continue; val kids = u.kids.mapNotNull { x[it] }; if (kids.isEmpty()) continue; val middle = kids.average(); val many = HashMap<Int, Int>()
                for ((k, c) in mine) { many.merge(c, 1, Int::plus); pull[c] += each * (a.first - (x[k] ?: a.first)); weight[c] += each }; for ((c, n) in many) { val part = n.toDouble() / kids.size; pull[c] += part * (a.first - middle); weight[c] += part * part }
                for (c in a.second.mapNotNull { seat[it] }.toSet()) { pull[c] += middle - a.first; weight[c] += 1.0; for (v in kids) { pull[c] += each * (v - a.first); weight[c] += each } } }
            val to = spread(r.indices.map { if (weight[it] > 0) r[it].x + pull[it] / weight[it] to weight[it] else r[it].x to 0.02 }, r.indices.map { if (it == 0) 0.0 else half(r[it - 1]) + half(r[it]) + FAR }); var most = 0.0; for (i in r.indices) { most = maxOf(most, abs(r[i].x - to[i])); r[i].x = to[i] }; return most }
        for (n in 0 until 40) { var most = 0.0; for (l in rows.indices.toList() + rows.indices.reversed()) most = maxOf(most, settle(l)); if (most < 0.05) break } }

    private fun draw(g: KinGraph) { val x = xs(); val edge = 10.0; val lo = x.values.min() - PW / 2 - edge; val hi = x.values.max() + PW / 2 + edge
        // the first of a row at the right (Arabic)
        for (k in x.keys.toList()) x[k] = hi - x.getValue(k)
        // each marriage's bar in its row's gap, on a track of its own when two would run over each other
        class Bar(val u: Int, val row: Int, val from: Double?, val lo: Double, val hi: Double) { var track = 0 }
        val bars = g.unions.withIndex().mapNotNull { (i, u) -> val kids = u.kids.mapNotNull { x[it] }; val a = anchor(u, x)?.first; val row = u.kids.mapNotNull { g.gen[it] }.minOrNull(); if (row == null || kids.isEmpty()) null else (kids + listOfNotNull(a)).let { Bar(i, row, a, it.min(), it.max()) } }
        val tracks = HashMap<Int, Int>(); for ((row, l) in bars.groupBy { it.row }) { val ends = ArrayList<ArrayList<Pair<Double, Double>>>(); for (b in l.sortedBy { it.hi - it.lo }) if (b.hi - b.lo > 1) { var free = ends.indexOfFirst { e -> e.all { b.hi + 8 < it.first || b.lo - 8 > it.second } }; if (free < 0) { free = ends.size; ends.add(ArrayList()) }; ends[free].add(b.lo to b.hi); b.track = free }; tracks[row] = maxOf(1, ends.size) }
        // brackets above a row: a wife who does not stand beside him
        fun apart(c: List<String>): Boolean { return abs((x[c[0]] ?: 0.0) - (x[c[1]] ?: 0.0)) > PW + NEAR + 1 }; val bracketed = g.couples.filter(::apart).mapNotNull { g.gen[it[0]] }.toSet(); val top = ArrayList<Double>(); var y = 0.0
        for (l in 0 until g.levels) { val b = if (l in bracketed) 12 else 0; if (l == 0) y = (if (bars.any { it.row == 0 }) 18.0 else 4.0) + b else y += PH + GAP + ((tracks[l] ?: 1) - 1) * TRACK + b; top.add(y) }
        fun pt(a: Double, b: Double): Pt { return Pt(a.toFloat(), b.toFloat()) }; for ((k, v) in x) at[k] = pt(v, top[g.gen[k] ?: 0]); width = (hi - lo).toFloat(); height = (y + PH).toFloat()
        for (c in g.couples) { val a = at[c[0]] ?: continue; val b = at[c[1]] ?: continue; val tie = if (KinGraph.key(c[0], c[1]) in g.loose) Tie.Loose else Tie.Couple
            if (apart(c)) { val yy = minOf(a.y, b.y) - 9; val d = if (a.x < b.x) 9f else -9f; lines.add(Line(tie, listOf(Pt(a.x + d, a.y + 2), Pt(a.x + d, yy), Pt(b.x - d, yy), Pt(b.x - d, b.y + 2)), 0)) } else { val r = FACE / 2 + 3f; val (l, h) = if (a.x < b.x) a to b else b to a; lines.add(Line(tie, listOf(Pt(l.x + r, a.y + FACE / 2f), Pt(h.x - r, a.y + FACE / 2f)), 0)) } }
        for (b in bars) { val u = g.unions[b.u]; val barY = (top[b.row] - 10 - b.track * TRACK - if (b.row in bracketed) 12 else 0).toFloat(); val same = bars.filter { it.row == b.row }
            // colours only where two families' lines share a gap
            val tint = if (same.count { it.from != null } > 1) 1 + same.indexOf(b) else 0
            if (b.from != null) { val ax = b.from.toFloat(); val beside = u.parents.size > 1 && !apart(u.parents); val py = u.parents.mapNotNull { at[it]?.y }.maxOrNull() ?: 0f
                // (from under the face: the name, on the card's own colour, covers the line and it comes out below it)
                val from = Pt(ax, py + if (beside) FACE / 2f else FACE + 3f); for (k in u.kids) at[k]?.let { p -> lines.add(Line(Tie.Blood, listOf(from, Pt(ax, barY), Pt(p.x, barY), Pt(p.x, p.y - 1)), tint)) } }
            // no parents written: a bracket over the brothers and sisters
            else u.kids.mapNotNull { at[it] }.sortedBy { it.x }.zipWithNext { p, q -> lines.add(Line(Tie.Blood, listOf(Pt(p.x, p.y - 1), Pt(p.x, barY), Pt(q.x, barY), Pt(q.x, q.y - 1)), tint)) } } }

    companion object { const val PW = 84.0; const val PH = 98.0; const val FACE = 46; private const val NEAR = 10.0; private const val FAR = 20.0; private const val GAP = 30.0; private const val TRACK = 9.0
        /** The nearest places to the wanted ones that keep the order and the distances (least squares: pool the ones in each other's way). */
        fun spread(want: List<Pair<Double, Double>>, sep: List<Double>): List<Double> { var sum = 0.0; val base = sep.map { sum += it; sum }; class Pool(val v: Double, val w: Double, val n: Int); val pools = ArrayList<Pool>()
            for (i in want.indices) { pools.add(Pool(want[i].first - base[i], want[i].second, 1)); while (pools.size > 1 && pools[pools.size - 2].v > pools.last().v) { val b = pools.removeAt(pools.size - 1); val a = pools.removeAt(pools.size - 1); pools.add(Pool((a.v * a.w + b.v * b.w) / (a.w + b.w), a.w + b.w, a.n + b.n)) } }
            val out = ArrayList<Double>(); for (p in pools) repeat(p.n) { out.add(p.v + base[out.size]) }; return out } }
}

/** What is said of everyone around one character, and the relations that make no tree. */
object Kin {
    fun all(chars: List<Person>) = chars.associate { it.id to Relations.of(it, chars) }
    fun word(r: CharRel, o: Person?) = if (r.kind == RelKind.Other) r.label else r.kind.word(Relations.female(o, r.female)).tr
    /** What everyone on a tree is to the one it is about: his own words first, then what the tree itself says («أخ من الأب» when they share a father alone, «زوجة ابنه» beside a son). */
    fun words(g: KinGraph, c: Person, rels: List<CharRel>, chars: List<Person>): Map<String, String> { val by = chars.associateBy { it.id }; val her = Relations.female(c, null); val out = HashMap<String, String>()
        for (id in g.people) { if (id == c.id || id in g.ghosts) continue; val own = rels.firstOrNull { it.to == id && it.kind.tree }; val f = Relations.female(by[id], own?.female); val k = own?.kind ?: g.kin(id, c.id)
            if (k != null) { out[id] = k.word(f).tr; if (k == RelKind.Sibling) { val a = g.parents(c.id).toSet(); val b = g.parents(id).toSet(); val both = a intersect b; if (a.size > 1 && b.size > 1 && both.size == 1) by[both.first()]?.let { out[id] = (if (Relations.female(it, null)) "{} من الأم" else "{} من الأب").put(k.word(f).tr) } } }
            else { val kid = g.kids(c.id).firstOrNull { id in g.spouses(it) }?.let(by::get); val b = g.siblings(c.id).firstOrNull { id in g.parents(it) }?.let(by::get)
                if (Lang.english && (kid ?: b) != null) out[id] = (if (kid != null) (if (Relations.female(kid, null)) "daughter" else "son") else if (Relations.female(b, null)) "sister" else "brother") + "’s " + (if (kid != null) (if (f) "wife" else "husband") else if (f) "mother" else "father") else if (kid != null) out[id] = (if (f) "زوجة" else "زوج").tr + " " + (if (Relations.female(kid, null)) (if (her) "ابنتها" else "ابنته") else if (her) "ابنها" else "ابنه").tr else if (b != null) out[id] = (if (f) "أم" else "أب").tr + " " + (if (Relations.female(b, null)) (if (her) "أختها" else "أخته") else if (her) "أخيها" else "أخيه").tr } }
        return out }
    class Hub(val c: Person, val others: List<Pair<Person, String>>)
    /** Relations of one group, told around whoever has the most of them, so nobody's face comes twice for nothing. */
    fun hubs(chars: List<Person>, rels: Map<String, List<CharRel>>, group: Int): List<Hub> { val by = chars.associateBy { it.id }; val left = chars.associateTo(HashMap()) { c -> c.id to (rels[c.id] ?: emptyList()).filter { !it.kind.family && it.kind.group == group && it.to in by } }; val out = ArrayList<Hub>()
        while (true) { val c = chars.filter { !left[it.id].isNullOrEmpty() }.maxWithOrNull(compareBy({ left.getValue(it.id).size }, { if (it.role == "main") 1 else 0 })) ?: return out; val mine = left.getValue(c.id); out.add(Hub(c, mine.distinctBy { it.to }.map { r -> by.getValue(r.to).let { it to word(r, it) } })); left[c.id] = emptyList(); for (r in mine) left[r.to] = (left[r.to] ?: emptyList()).filter { it.to != c.id } } }
    /** who belongs to the same place, the ones he wrote a rank for first */
    fun orgs(chars: List<Person>): List<Pair<String, List<Person>>> = chars.filter { it.raw.str("org").isNotBlank() }.groupBy { Words.norm(it.raw.str("org")) }.values.map { l -> l[0].raw.str("org").trim() to l.sortedWith(compareBy({ if (it.raw.str("orgRole").isEmpty()) 1 else 0 }, { it.first ?: 1e9 })) }.sortedByDescending { it.second.size }
    /** «[b] is [a]'s [kind]», on both their pages; the one there was between them goes */
    fun set(book: String, a: String, b: String, kind: RelKind, label: String = "") = Library.changeBook(book) { x -> val list = x.raw.objs("chars"); val me = list.firstOrNull { it.str("id") == a } ?: return@changeBook x
        // all of a's relations as its page shows them, so the mirror keeps the others
        val mine = Relations.of(Person(me), list.map(::Person)).filter { it.to != b } + CharRel(b, kind, label); val now = me.with("rel" to mine.map { it.raw }); x.edit("chars" to Relations.mirror(list.map { if (it.str("id") == a) now else it }, now)) }
    fun drop(book: String, a: String, b: String) = Library.changeBook(book) { x -> x.edit("chars" to x.raw.objs("chars").map { c -> val other = when (c.str("id")) { a -> b; b -> a; else -> return@map c }; c.with("rel" to c.objs("rel").filter { it.str("to") != other }) }) }
}
