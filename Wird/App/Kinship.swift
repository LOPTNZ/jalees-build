import Foundation
import CoreGraphics

// Who is under whom, and where each stands (2.7, his note: «شجرة الشخصيات والعلاقات لا تزال سيئة وغير مضبوطة»). A tree is
// made of marriages, not of rows: children hang under their own two parents, each wife has her own children, brothers
// and sisters share their parents without being told, and nobody stands over anybody. No drawing here (KinTree.swift);
// the checks are WirdTests/KinTests.swift.

/// People joined by who begot whom (or who taught whom), one connected family at a time.
struct KinGraph: Hashable {
    struct Union: Hashable {
        /// none (brothers and sisters whose parents he has not written), one, or the two of a couple
        var parents: [String]
        var kids: [String]
    }
    /// in the order they appear in the novel
    var people: [String] = []
    var couples: [[String]] = []
    /// two parents of the same child who were never written as married
    var loose: Set<String> = []
    var unions: [Union] = []
    /// a parent nobody wrote, between a grandchild and a grandparent
    var ghosts: Set<String> = []
    var gen: [String: Int] = [:]

    static func key(_ a: String, _ b: String) -> String { a < b ? a + "|" + b : b + "|" + a }
    var levels: Int { (gen.values.max() ?? -1) + 1 }

    func parents(of id: String) -> [String] { unions.filter { $0.kids.contains(id) }.flatMap(\.parents) }
    func kids(of id: String) -> [String] { unique(unions.filter { $0.parents.contains(id) }.flatMap(\.kids)) }
    func spouses(of id: String) -> [String] { couples.filter { $0.contains(id) }.compactMap { $0.first { $0 != id } } }
    /// brothers and sisters, of both parents or of one (his father's children by another wife are his brothers too)
    func siblings(of id: String) -> [String] {
        let up = Set(parents(of: id))
        return unique(unions.filter { $0.kids.contains(id) || !up.isDisjoint(with: $0.parents) }.flatMap(\.kids)).filter { $0 != id && !up.contains($0) }
    }

    // MARK: from what he wrote

    /// Every family of the book. `rels`: what each character's others are to it, from both sides (Relations.of).
    static func families(_ chars: [BookCharacter], _ rels: [String: [CharRel]]) -> [KinGraph] {
        let order = Dictionary(chars.enumerated().map { ($1.id, $0) }, uniquingKeysWith: { a, _ in a })
        func female(_ id: String) -> Bool? {
            guard let c = chars.first(where: { $0.id == id }) else { return nil }
            let g = c.raw.str("gender")
            if g == "f" { return true }
            if g == "m" { return false }
            for l in rels.values { for r in l where r.to == id { if let f = r.female { return f } } }
            return nil
        }
        var parents: [String: [String]] = [:]
        var couples: [[String]] = [], brothers: [(String, String)] = [], grands: [(String, String)] = []
        var seen = Set<String>()
        func add(_ p: String, to k: String) { if p != k && !(parents[k] ?? []).contains(p) && !(parents[p] ?? []).contains(k) { parents[k, default: []].append(p) } }
        func once(_ tag: String, _ a: String, _ b: String) -> Bool { a != b && order[a] != nil && order[b] != nil && seen.insert(tag + key(a, b)).inserted }
        for c in chars {
            for r in rels[c.id] ?? [] where order[r.to] != nil {
                switch r.kind {
                case .parent: add(r.to, to: c.id)
                case .child: add(c.id, to: r.to)
                case .spouse: if once("s", c.id, r.to) { couples.append([c.id, r.to]) }
                case .sibling: if once("b", c.id, r.to) { brothers.append((c.id, r.to)) }
                case .grandparent: if once("g", c.id, r.to) { grands.append((r.to, c.id)) }
                case .grandchild: if once("g", c.id, r.to) { grands.append((c.id, r.to)) }
                default: break
                }
            }
        }
        // a brother's parents are his brother's (until nothing more follows)
        var moved = true
        while moved {
            moved = false
            for (a, b) in brothers {
                if let p = parents[a], parents[b] == nil, !p.contains(b) { parents[b] = p; moved = true }
                if let p = parents[b], parents[a] == nil, !p.contains(a) { parents[a] = p; moved = true }
            }
        }
        // a grandparent with nobody between: a parent not written stands there (one for each grandchild's side)
        var ghosts = Set<String>()
        for (g, c) in grands {
            let ps = parents[c] ?? []
            if ps.contains(where: { (parents[$0] ?? []).contains(g) }) { continue }
            let ghost = "?" + c
            if ghosts.contains(ghost) { if (parents[ghost] ?? []).count < 2 { parents[ghost, default: []].append(g) } }
            else if ps.count < 2 { ghosts.insert(ghost); parents[c, default: []].append(ghost); parents[ghost] = [g] }
        }
        // the marriages, each with its children
        var loose = Set<String>(), unions: [Union] = [], at: [String: Int] = [:]
        func hang(_ k: String, _ ps: [String]) {
            let id = ps.sorted().joined(separator: "|")
            if let i = at[id] { if !unions[i].kids.contains(k) { unions[i].kids.append(k) } } else { at[id] = unions.count; unions.append(Union(parents: ps, kids: [k])) }
        }
        let all = chars.map(\.id) + ghosts.sorted()
        for k in all {
            var ps = parents[k] ?? []
            // the couple among them first; more than two (a father by blood and one by adoption) hang one by one
            if let c = couples.first(where: { ps.contains($0[0]) && ps.contains($0[1]) }) {
                hang(k, c)
                ps.removeAll { c.contains($0) }
            } else if ps.count == 2, female(ps[0]) != female(ps[1]) || female(ps[0]) == nil, !(parents[ps[0]] ?? []).contains(ps[1]), !(parents[ps[1]] ?? []).contains(ps[0]) {
                couples.append(ps)
                loose.insert(key(ps[0], ps[1]))
                hang(k, ps)
                ps = []
            }
            for p in ps { hang(k, [p]) }
        }
        // brothers and sisters of parents not written
        var group: [String: String] = [:]
        func root(_ x: String) -> String { var x = x; while let p = group[x], p != x { x = p }; return x }
        for (a, b) in brothers where parents[a] == nil && parents[b] == nil {
            for x in [a, b] where group[x] == nil { group[x] = x }
            group[root(a)] = root(b)
        }
        for (_, g) in Dictionary(grouping: chars.map(\.id).filter { group[$0] != nil }, by: root).sorted(by: { (order[$0.value[0]] ?? 0) < (order[$1.value[0]] ?? 0) }) where g.count > 1 {
            unions.append(Union(parents: [], kids: g))
        }
        return split(KinGraph(people: all, couples: couples, loose: loose, unions: unions, ghosts: ghosts))
    }

    /// Teacher over student, or master over servant: one above, many below, and no marriages.
    static func lines(_ chars: [BookCharacter], _ rels: [String: [CharRel]], up: RelKind) -> [KinGraph] {
        var under: [String: [String]] = [:]
        let ids = Set(chars.map(\.id))
        for c in chars {
            for r in rels[c.id] ?? [] where ids.contains(r.to) {
                let (a, b) = r.kind == up ? (r.to, c.id) : (r.kind == up.inverse ? (c.id, r.to) : ("", ""))
                if !a.isEmpty && !(under[a] ?? []).contains(b) && !(under[b] ?? []).contains(a) { under[a, default: []].append(b) }
            }
        }
        let unions = chars.compactMap { c in under[c.id].map { Union(parents: [c.id], kids: $0) } }
        return split(KinGraph(people: chars.map(\.id), unions: unions))
    }

    /// Each connected family by itself, its people in their generations.
    private static func split(_ g: KinGraph) -> [KinGraph] {
        var next: [String: Set<String>] = [:]
        func join(_ l: [String]) { for a in l { for b in l where a != b { next[a, default: []].insert(b) } } }
        g.couples.forEach(join)
        g.unions.forEach { join($0.parents + $0.kids) }
        var done = Set<String>(), out: [KinGraph] = []
        for p in g.people where next[p] != nil && !done.contains(p) {
            var stack = [p], mine = Set([p])
            while let x = stack.popLast() { for y in next[x] ?? [] where mine.insert(y).inserted { stack.append(y) } }
            done.formUnion(mine)
            out.append(g.only(mine))
        }
        return out
    }

    /// The part of the graph these people make, its generations counted again from 0.
    func only(_ keep: Set<String>) -> KinGraph {
        var g = KinGraph()
        g.people = people.filter(keep.contains)
        g.couples = couples.filter { keep.contains($0[0]) && keep.contains($0[1]) }
        g.loose = loose.filter { k in g.couples.contains { Self.key($0[0], $0[1]) == k } }
        g.ghosts = ghosts.filter(keep.contains)
        g.unions = unions.compactMap { u in
            let kids = u.kids.filter(keep.contains), ps = u.parents.filter(keep.contains)
            // (a bracket over one child alone says nothing)
            return kids.isEmpty || (ps.isEmpty && kids.count < 2) ? nil : Union(parents: ps, kids: kids)
        }
        g.count()
        return g
    }

    private mutating func count() {
        gen = [:]
        for start in people where gen[start] == nil {
            gen[start] = 0
            var queue = [start]
            while !queue.isEmpty {
                let x = queue.removeFirst(), at = gen[x] ?? 0
                func put(_ y: String, _ d: Int) { if gen[y] == nil { gen[y] = at + d; queue.append(y) } }
                spouses(of: x).forEach { put($0, 0) }
                for u in unions {
                    if u.kids.contains(x) { u.kids.forEach { put($0, 0) }; u.parents.forEach { put($0, -1) } }
                    if u.parents.contains(x) { u.parents.forEach { put($0, 0) }; u.kids.forEach { put($0, 1) } }
                }
            }
        }
        // whoever married up or down a generation: a child still stands under every parent
        for _ in 0..<(people.count + 1) {
            var moved = false
            for u in unions {
                let low = u.parents.compactMap { gen[$0] }.max() ?? -1000
                for k in u.kids where (gen[k] ?? 0) <= low { gen[k] = low + 1; moved = true }
            }
            for c in couples where gen[c[0]] != gen[c[1]] { let m = max(gen[c[0]] ?? 0, gen[c[1]] ?? 0); gen[c[0]] = m; gen[c[1]] = m; moved = true }
            if !moved { break }
        }
        let low = gen.values.min() ?? 0
        for k in gen.keys { gen[k]! -= low }
    }

    /// The family as it is around one of them: parents and grandparents, brothers and sisters, wives or husbands, children
    /// and grandchildren, and whoever shares a child shown with one of these.
    func around(_ id: String) -> KinGraph {
        var keep: Set<String> = [id]
        let up = parents(of: id)
        keep.formUnion(up)
        for p in up { keep.formUnion(parents(of: p)) }
        let brothers = siblings(of: id)
        keep.formUnion(brothers)
        for b in brothers { keep.formUnion(parents(of: b)) }
        keep.formUnion(spouses(of: id))
        for k in kids(of: id) {
            keep.insert(k)
            keep.formUnion(parents(of: k))
            for g in kids(of: k) { keep.insert(g); keep.formUnion(parents(of: g)) }
        }
        return only(keep)
    }

    /// What `x` is to `id`, when the tree says it and he did not (nil: nothing close).
    func kin(_ x: String, to id: String) -> RelKind? {
        if parents(of: id).contains(x) { return .parent }
        if kids(of: id).contains(x) { return .child }
        if spouses(of: id).contains(x) { return .spouse }
        if siblings(of: id).contains(x) { return .sibling }
        if parents(of: id).contains(where: { parents(of: $0).contains(x) }) { return .grandparent }
        if kids(of: id).contains(where: { kids(of: $0).contains(x) }) { return .grandchild }
        return nil
    }

    private func unique(_ l: [String]) -> [String] { var s = Set<String>(); return l.filter { s.insert($0).inserted } }
}

/// Where everyone stands and how the lines run. `x` is a person's middle, `y` the top of their place.
struct KinLayout {
    struct Metrics {
        var w: CGFloat = 84, h: CGFloat = 98, face: CGFloat = 46
        /// between two of a couple, and between two who are not
        var near: CGFloat = 10, far: CGFloat = 20
        var gap: CGFloat = 30, track: CGFloat = 9
        /// the first of a row at the right (Arabic)
        var mirrored = true
    }
    enum Tie { case couple, looseCouple, blood }
    struct Line { var tie: Tie; var points: [CGPoint]; var tint: Int }

    private(set) var at: [String: CGPoint] = [:]
    private(set) var lines: [Line] = []
    private(set) var size: CGSize = .zero

    private struct Cluster { var ids: [String]; var x: CGFloat = 0 }

    private static var kept: [KinGraph: KinLayout] = [:]
    /// the same tree is laid out once
    static func of(_ g: KinGraph) -> KinLayout {
        if let l = kept[g] { return l }
        let l = KinLayout(g)
        if kept.count > 40 { kept.removeAll() }
        kept[g] = l
        return l
    }

    init(_ g: KinGraph, _ m: Metrics = Metrics()) {
        guard !g.people.isEmpty else { return }
        let order = Dictionary(g.people.enumerated().map { ($1, $0) }, uniquingKeysWith: { a, _ in a })
        var rows = Self.clusters(g, order)
        Self.arrange(&rows, g)
        Self.place(&rows, g, m)
        draw(rows, g, m)
    }

    // MARK: who stands beside whom

    /// Each row's groups: one who married, with the wives or husbands at both sides, stay together.
    private static func clusters(_ g: KinGraph, _ order: [String: Int]) -> [[Cluster]] {
        var rows: [[Cluster]] = Array(repeating: [], count: g.levels), done = Set<String>()
        for p in g.people where !done.contains(p) {
            // the whole marriage group p is in
            var group = [p], stack = [p]
            done.insert(p)
            while let x = stack.popLast() { for s in g.spouses(of: x) where done.insert(s).inserted { group.append(s); stack.append(s) } }
            // the one with the most marriages in the middle; between equals, the one whose own parents are on the tree
            let hub = group.max { a, b in
                let na = g.spouses(of: a).count, nb = g.spouses(of: b).count
                if na != nb { return na < nb }
                let pa = g.parents(of: a).isEmpty ? 0 : 1, pb = g.parents(of: b).isEmpty ? 0 : 1
                return pa != pb ? pa < pb : (order[a] ?? 0) > (order[b] ?? 0)
            } ?? p
            var used: Set<String> = [hub], left: [String] = [], right: [String] = []
            func chain(_ s: String) -> [String] {
                used.insert(s)
                return [s] + g.spouses(of: s).filter { !used.contains($0) }.sorted { (order[$0] ?? 0) < (order[$1] ?? 0) }.flatMap(chain)
            }
            for (i, s) in g.spouses(of: hub).sorted(by: { (order[$0] ?? 0) < (order[$1] ?? 0) }).enumerated() where !used.contains(s) {
                if i % 2 == 0 { right += chain(s) } else { left = chain(s).reversed() + left }
            }
            rows[g.gen[hub] ?? 0].append(Cluster(ids: left + [hub] + right))
        }
        return rows
    }

    private static func slots(_ rows: [[Cluster]]) -> [String: Double] {
        var out: [String: Double] = [:]
        for r in rows {
            let ids = r.flatMap(\.ids)
            for (i, id) in ids.enumerated() { out[id] = Double(i) - Double(ids.count - 1) / 2 }
        }
        return out
    }

    /// how badly the lines run: each crossing, then how far children stand from their parents
    private static func cost(_ rows: [[Cluster]], _ g: KinGraph) -> Double {
        let s = slots(rows)
        var edges: [Int: [(Double, Double)]] = [:], far = 0.0
        for u in g.unions {
            let kids = u.kids.compactMap { s[$0] }
            if u.parents.isEmpty { far += (kids.max() ?? 0) - (kids.min() ?? 0); continue }
            let a = u.parents.compactMap { s[$0] }.reduce(0, +) / Double(u.parents.count)
            for k in u.kids { if let b = s[k], let l = g.gen[k] { edges[l, default: []].append((a, b)); far += abs(a - b) } }
            far += (kids.max() ?? 0) - (kids.min() ?? 0)
        }
        var n = 0.0
        for l in edges.values { for i in l.indices { for j in l.indices where j > i && (l[i].0 - l[j].0) * (l[i].1 - l[j].1) < 0 { n += 1 } } }
        return n * 1000 + far
    }

    /// The order in each row: under one's parents and over one's children, with the fewest crossings.
    private static func arrange(_ rows: inout [[Cluster]], _ g: KinGraph) {
        var best = rows, least = cost(rows, g)
        func sort(_ l: Int, _ toward: (String) -> [String]) {
            let s = slots(rows)
            let keyed = rows[l].enumerated().map { i, c -> (Cluster, Double, Int) in
                let wants = c.ids.compactMap { id -> Double? in
                    let v = toward(id).compactMap { s[$0] }
                    return v.isEmpty ? nil : v.reduce(0, +) / Double(v.count)
                }
                return (c, wants.isEmpty ? c.ids.compactMap { s[$0] }.reduce(0, +) / Double(c.ids.count) : wants.reduce(0, +) / Double(wants.count), i)
            }
            rows[l] = keyed.sorted { $0.1 != $1.1 ? $0.1 < $1.1 : $0.2 < $1.2 }.map(\.0)
        }
        /// two neighbours change places, or a couple turns round, wherever it straightens the lines
        func settle() {
            var now = cost(rows, g)
            for _ in 0..<8 {
                var moved = false
                for l in rows.indices {
                    for i in rows[l].indices where rows[l][i].ids.count > 1 {
                        rows[l][i].ids.reverse()
                        let c = cost(rows, g)
                        if c < now - 0.01 { now = c; moved = true } else { rows[l][i].ids.reverse() }
                    }
                    for i in rows[l].indices.dropLast() {
                        rows[l].swapAt(i, i + 1)
                        let c = cost(rows, g)
                        if c < now - 0.01 { now = c; moved = true } else { rows[l].swapAt(i, i + 1) }
                    }
                }
                if !moved { break }
            }
            if now < least { least = now; best = rows }
        }
        settle()
        for _ in 0..<3 {
            for l in rows.indices.dropFirst() { sort(l) { g.parents(of: $0) } }
            settle()
            for l in rows.indices.dropLast().reversed() { sort(l) { g.kids(of: $0) } }
            settle()
        }
        rows = best
    }

    // MARK: where

    private static func xs(_ rows: [[Cluster]], _ m: Metrics) -> [String: CGFloat] {
        var out: [String: CGFloat] = [:]
        for r in rows { for c in r { for (i, id) in c.ids.enumerated() { out[id] = c.x + (CGFloat(i) - CGFloat(c.ids.count - 1) / 2) * (m.w + m.near) } } }
        return out
    }

    /// where the children of a marriage hang from, and whose place that is: between the two when they stand side by side,
    /// else under the one further out
    private static func anchor(_ u: KinGraph.Union, _ x: [String: CGFloat], _ wives: [String: Int], _ m: Metrics) -> (x: CGFloat, by: [String])? {
        guard let p = u.parents.first, let a = x[p] else { return nil }
        guard u.parents.count > 1, let b = x[u.parents[1]] else { return (a, [p]) }
        if abs(a - b) < m.w + m.near + 1 { return ((a + b) / 2, u.parents) }
        // the one with a single marriage is the children's own mother (or father)
        return (wives[p] ?? 0) > (wives[u.parents[1]] ?? 0) ? (b, [u.parents[1]]) : (a, [p])
    }

    private static func place(_ rows: inout [[Cluster]], _ g: KinGraph, _ m: Metrics) {
        for l in rows.indices {
            var x: CGFloat = 0
            for i in rows[l].indices {
                let w = CGFloat(rows[l][i].ids.count) * (m.w + m.near) - m.near
                rows[l][i].x = x + w / 2
                x += w + m.far
            }
            for i in rows[l].indices { rows[l][i].x -= (x - m.far) / 2 }
        }
        // Least squares, row by row until it rests: a family's children stand with their middle under their parents (1), and
        // each of them is drawn a little towards that place too (0.12), so nobody pushed aside stays out there with his
        // whole branch. (Moving each row to where it wished instead never came to rest, and slid further out every time.)
        let whole: CGFloat = 1, each: CGFloat = 0.12
        let seats = rows.map { r in Dictionary(r.enumerated().flatMap { i, c in c.ids.map { ($0, i) } }, uniquingKeysWith: { a, _ in a }) }
        let wives = Dictionary(g.people.map { ($0, g.spouses(of: $0).count) }, uniquingKeysWith: { a, _ in a })
        /// one row into its place; how far the one who moved most went
        func settle(_ l: Int) -> CGFloat {
            let x = xs(rows, m), seat = seats[l]
            var pull = [CGFloat](repeating: 0, count: rows[l].count), weight = pull
            for u in g.unions {
                let mine = u.kids.compactMap { k in seat[k].map { (k, $0) } }
                guard !mine.isEmpty || u.parents.contains(where: { seat[$0] != nil }), let a = anchor(u, x, wives, m) else { continue }
                let kids = u.kids.compactMap { x[$0] }
                guard !kids.isEmpty else { continue }
                let middle = kids.reduce(0, +) / CGFloat(kids.count)
                var many: [Int: Int] = [:]
                for (k, c) in mine {
                    many[c, default: 0] += 1
                    pull[c] += each * (a.x - (x[k] ?? a.x)); weight[c] += each
                }
                for (c, n) in many {
                    let part = CGFloat(n) / CGFloat(kids.count)
                    pull[c] += whole * part * (a.x - middle); weight[c] += whole * part * part
                }
                for c in Set(a.by.compactMap { seat[$0] }) {
                    pull[c] += whole * (middle - a.x); weight[c] += whole
                    for v in kids { pull[c] += each * (v - a.x); weight[c] += each }
                }
            }
            let want: [(CGFloat, CGFloat)] = rows[l].indices.map { i in weight[i] > 0 ? (rows[l][i].x + pull[i] / weight[i], weight[i]) : (rows[l][i].x, 0.02) }
            let half = rows[l].map { (CGFloat($0.ids.count) * (m.w + m.near) - m.near) / 2 }
            let to = spread(want, rows[l].indices.map { $0 == 0 ? 0 : half[$0 - 1] + half[$0] + m.far })
            var most: CGFloat = 0
            for i in rows[l].indices { most = max(most, abs(rows[l][i].x - to[i])); rows[l][i].x = to[i] }
            return most
        }
        guard rows.count > 1 else { return }
        for _ in 0..<40 {
            var most: CGFloat = 0
            for l in Array(rows.indices) + rows.indices.reversed() { most = max(most, settle(l)) }
            if most < 0.05 { break }   // at rest
        }
    }

    /// The nearest places to the wanted ones that keep the order and the distances (least squares: pool the ones in each other's way).
    static func spread(_ want: [(CGFloat, CGFloat)], _ sep: [CGFloat]) -> [CGFloat] {
        var base: [CGFloat] = [], sum: CGFloat = 0
        for s in sep { sum += s; base.append(sum) }
        var pools: [(v: CGFloat, w: CGFloat, n: Int)] = []
        for i in want.indices {
            pools.append((want[i].0 - base[i], want[i].1, 1))
            while pools.count > 1, pools[pools.count - 2].v > pools[pools.count - 1].v {
                let b = pools.removeLast(), a = pools.removeLast()
                pools.append(((a.v * a.w + b.v * b.w) / (a.w + b.w), a.w + b.w, a.n + b.n))
            }
        }
        var out: [CGFloat] = []
        for p in pools { for _ in 0..<p.n { out.append(p.v + base[out.count]) } }
        return out
    }

    // MARK: the lines

    private mutating func draw(_ rows: [[Cluster]], _ g: KinGraph, _ m: Metrics) {
        var x = Self.xs(rows, m)
        let edge: CGFloat = 10, lo = (x.values.min() ?? 0) - m.w / 2 - edge, hi = (x.values.max() ?? 0) + m.w / 2 + edge
        for k in x.keys { x[k] = m.mirrored ? hi - x[k]! : x[k]! - lo }
        // each marriage's bar in its row's gap, on a track of its own when two would run over each other
        struct Bar { var u: Int; var row: Int; var from: CGFloat?; var lo: CGFloat; var hi: CGFloat; var track = 0 }
        var bars: [Bar] = []
        let wives = Dictionary(g.people.map { ($0, g.spouses(of: $0).count) }, uniquingKeysWith: { a, _ in a })
        for (i, u) in g.unions.enumerated() {
            let kids = u.kids.compactMap { x[$0] }, a = Self.anchor(u, x, wives, m)?.x
            guard let row = u.kids.compactMap({ g.gen[$0] }).min(), !kids.isEmpty else { continue }
            let all = kids + (a.map { [$0] } ?? [])
            bars.append(Bar(u: i, row: row, from: a, lo: all.min()!, hi: all.max()!))
        }
        var tracks: [Int: Int] = [:]
        for row in Set(bars.map(\.row)) {
            var ends: [[(CGFloat, CGFloat)]] = []
            for i in bars.indices.filter({ bars[$0].row == row }).sorted(by: { bars[$0].hi - bars[$0].lo < bars[$1].hi - bars[$1].lo }) where bars[i].hi - bars[i].lo > 1 {
                let free = ends.firstIndex { $0.allSatisfy { bars[i].hi + 8 < $0.0 || bars[i].lo - 8 > $0.1 } } ?? ends.count
                if free == ends.count { ends.append([]) }
                ends[free].append((bars[i].lo, bars[i].hi))
                bars[i].track = free
            }
            tracks[row] = max(1, ends.count)
        }
        // brackets above a row: a wife who does not stand beside him
        func apart(_ c: [String]) -> Bool { abs((x[c[0]] ?? 0) - (x[c[1]] ?? 0)) > m.w + m.near + 1 }
        let bracketed = Set(g.couples.filter(apart).compactMap { g.gen[$0[0]] })
        var top: [CGFloat] = [], y: CGFloat = 0
        for l in 0..<g.levels {
            let above = bars.contains { $0.row == l }
            if l == 0 { y = (above ? 18 : 4) + (bracketed.contains(0) ? 12 : 0) } else { y += m.h + m.gap + CGFloat((tracks[l] ?? 1) - 1) * m.track + (bracketed.contains(l) ? 12 : 0) }
            top.append(y)
        }
        for (k, v) in x { at[k] = CGPoint(x: v, y: top[g.gen[k] ?? 0]) }
        size = CGSize(width: hi - lo, height: y + m.h)

        for c in g.couples {
            guard let a = at[c[0]], let b = at[c[1]] else { continue }
            let tie: Tie = g.loose.contains(KinGraph.key(c[0], c[1])) ? .looseCouple : .couple
            if apart(c) {
                let yy = min(a.y, b.y) - 9, d: CGFloat = a.x < b.x ? 9 : -9
                lines.append(Line(tie: tie, points: [CGPoint(x: a.x + d, y: a.y + 2), CGPoint(x: a.x + d, y: yy), CGPoint(x: b.x - d, y: yy), CGPoint(x: b.x - d, y: b.y + 2)], tint: 0))
            } else {
                let r = m.face / 2 + 3, (l, h) = a.x < b.x ? (a, b) : (b, a)
                lines.append(Line(tie: tie, points: [CGPoint(x: l.x + r, y: a.y + m.face / 2), CGPoint(x: h.x - r, y: a.y + m.face / 2)], tint: 0))
            }
        }
        for b in bars {
            let u = g.unions[b.u], barY = top[b.row] - 10 - CGFloat(b.track) * m.track - (bracketed.contains(b.row) ? 12 : 0)
            // colours only where two families' lines share a gap
            let tint = bars.filter { $0.row == b.row && $0.from != nil }.count > 1 ? 1 + (bars.filter { $0.row == b.row }.firstIndex { $0.u == b.u } ?? 0) : 0
            if let a = b.from {
                let beside = u.parents.count > 1 && !apart(u.parents)
                let py = u.parents.compactMap { at[$0]?.y }.max() ?? 0
                // (from under the face: the name, on the card's own colour, covers the line and it comes out below it)
                let from = CGPoint(x: a, y: py + (beside ? m.face / 2 : m.face + 3))
                for k in u.kids { if let p = at[k] { lines.append(Line(tie: .blood, points: [from, CGPoint(x: a, y: barY), CGPoint(x: p.x, y: barY), CGPoint(x: p.x, y: p.y - 1)], tint: tint)) } }
            } else {
                // no parents written: a bracket over the brothers and sisters
                let ps = u.kids.compactMap { at[$0] }.sorted { $0.x < $1.x }
                for (p, q) in zip(ps, ps.dropFirst()) { lines.append(Line(tie: .blood, points: [CGPoint(x: p.x, y: p.y - 1), CGPoint(x: p.x, y: barY), CGPoint(x: q.x, y: barY), CGPoint(x: q.x, y: q.y - 1)], tint: tint)) }
            }
        }
    }
}
