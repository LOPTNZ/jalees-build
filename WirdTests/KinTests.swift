import XCTest
@testable import Wird

/// The family trees (2.7): who is under whom, and that nobody stands over anybody.
final class KinTests: XCTestCase {
    private func c(_ id: String, _ g: String, _ rel: [(String, RelKind)] = []) -> BookCharacter {
        BookCharacter(["id": .string(id), "name": .string(id), "gender": .string(g),
                       "rel": .array(rel.map { .object(["to": .string($0.0), "type": .string($0.1.rawValue)]) })])
    }
    private func families(_ l: [BookCharacter]) -> [KinGraph] { KinGraph.families(l, rels(l)) }
    private func rels(_ l: [BookCharacter]) -> [String: [CharRel]] { Dictionary(uniqueKeysWithValues: l.map { ($0.id, Relations.of($0, among: l)) }) }

    private var clan: [BookCharacter] {
        [c("g", "m"), c("p", "m", [("g", .parent), ("w1", .spouse), ("w2", .spouse), ("b", .sibling)]), c("b", "m", [("n", .child)]), c("n", "f"),
         c("w1", "f"), c("w2", "f"), c("s1", "m", [("p", .parent), ("w1", .parent), ("h", .spouse)]), c("s2", "f", [("p", .parent), ("w1", .parent)]),
         c("s3", "m", [("p", .parent), ("w2", .parent)]), c("h", "f", [("hf", .parent), ("hm", .parent)]), c("hf", "m"), c("hm", "f"),
         c("k1", "m", [("s1", .parent), ("h", .parent)]), c("k2", "f", [("s1", .parent), ("h", .parent)])]
    }

    /// Nobody over anybody, couples side by side, children under their own parents.
    /// `sane`: what he wrote does not contradict itself (thrown together at random, a father can be his son's grandson)
    private func check(_ g: KinGraph, sane: Bool = true, file: StaticString = #filePath, line: UInt = #line) {
        let m = KinLayout.Metrics(), l = KinLayout(g, m)
        XCTAssertEqual(Set(l.at.keys), Set(g.people), file: file, line: line)
        for (i, a) in g.people.enumerated() {
            for b in g.people.dropFirst(i + 1) {
                guard let p = l.at[a], let q = l.at[b] else { continue }
                if abs(p.y - q.y) < m.h { XCTAssertEqual(p.y, q.y, "\(a) and \(b) are half over each other", file: file, line: line); XCTAssertGreaterThanOrEqual(abs(p.x - q.x), m.w - 0.5, "\(a) and \(b)", file: file, line: line) }
            }
        }
        for p in l.at.values { XCTAssertGreaterThanOrEqual(p.x, m.w / 2); XCTAssertLessThanOrEqual(p.x, l.size.width - m.w / 2) }
        if sane { for u in g.unions { for k in u.kids { for p in u.parents { XCTAssertLessThan(l.at[p]!.y, l.at[k]!.y, "\(p) over \(k)", file: file, line: line) } } } }
    }

    func testThreeOfOneFamily() {
        let l = [c("jiu", "m", [("jin", .child), ("bai", .spouse)]), c("bai", "f", [("jin", .child)]), c("jin", "f")]
        let f = families(l)
        XCTAssertEqual(f.count, 1)
        XCTAssertEqual(f[0].unions.count, 1)
        XCTAssertEqual(Set(f[0].unions[0].parents), ["jiu", "bai"])
        check(f[0])
        let at = KinLayout(f[0]).at
        XCTAssertEqual(at["jin"]!.x, (at["jiu"]!.x + at["bai"]!.x) / 2, accuracy: 0.5, "the daughter is between them")
    }

    func testEachWifeHasHerOwnChildren() {
        let f = families(clan)
        XCTAssertEqual(f.count, 1)
        let g = f[0]
        check(g)
        XCTAssertEqual(Set(g.unions.first { Set($0.parents) == ["p", "w1"] }?.kids ?? []), ["s1", "s2"])
        XCTAssertEqual(g.unions.first { Set($0.parents) == ["p", "w2"] }?.kids, ["s3"])
        XCTAssertEqual(g.parents(of: "b"), ["g"], "a brother's father is his brother's")
        XCTAssertEqual(g.gen["g"], 0); XCTAssertEqual(g.gen["k1"], 3); XCTAssertEqual(g.gen["hf"], g.gen["p"])
        // he stands between his wives, and no lines cross
        let at = KinLayout(g).at
        XCTAssertEqual((at["w1"]!.x - at["p"]!.x) * (at["w2"]!.x - at["p"]!.x) < 0, true)
        XCTAssertLessThan(KinLayout(g).size.width, 640, "nobody is left far out")
        XCTAssertEqual((at["k1"]!.x + at["k2"]!.x) / 2, (at["s1"]!.x + at["h"]!.x) / 2, accuracy: 1)
    }

    func testAroundOne() {
        let l = clan, g = families(l)[0].around("s1")
        XCTAssertEqual(Set(g.people), ["s1", "p", "w1", "w2", "g", "s2", "s3", "h", "k1", "k2"])
        check(g)
        let s1 = l.first { $0.id == "s1" }!
        let w = Relations.words(g, about: s1, rels(l)["s1"]!, l)
        XCTAssertEqual(w["g"], RelKind.grandparent.word(female: false).tr)
        XCTAssertEqual(w["s2"], RelKind.sibling.word(female: true).tr)
        XCTAssertEqual(w["s3"], "{} من الأب".with("أخ".tr), "they share the father alone")
        XCTAssertEqual(w["k2"], RelKind.child.word(female: true).tr)
    }

    func testAGrandparentWithNobodyBetween() {
        let f = families([c("a", "m", [("old", .grandparent), ("dad", .parent)]), c("old", "f"), c("dad", "m")])
        XCTAssertEqual(f.count, 1)
        XCTAssertEqual(f[0].ghosts.count, 1)
        check(f[0])
    }

    func testBrothersOfNoParents() {
        let f = families([c("a", "m", [("b", .sibling)]), c("b", "f", [("d", .sibling)]), c("d", "m")])
        XCTAssertEqual(f.count, 1)
        XCTAssertEqual(f[0].unions, [KinGraph.Union(parents: [], kids: ["a", "b", "d"])])
        XCTAssertEqual(f[0].siblings(of: "a"), ["b", "d"], "a brother's brother")
        check(f[0])
    }

    func testMarriedToHisAunt() {
        // whatever he writes, the page is drawn: a wife who is a generation above, a circle of parents
        let f = families([c("a", "m", [("dad", .parent), ("aunt", .spouse)]), c("dad", "m", [("aunt", .sibling), ("old", .parent)]), c("aunt", "f"), c("old", "m")])
        XCTAssertEqual(f.count, 1)
        let l = KinLayout(f[0])
        XCTAssertEqual(l.at.count, 4)
        let round = families([c("x", "m", [("y", .parent)]), c("y", "m", [("z", .parent)]), c("z", "m", [("x", .parent)])])
        XCTAssertEqual(round.reduce(0) { $0 + KinLayout($1).at.count }, 3)
    }

    func testTeachers() {
        let l = [c("m", "m"), c("a", "m", [("m", .master)]), c("b", "f", [("m", .master)]), c("c", "f", [("b", .master)])]
        let t = KinGraph.lines(l, rels(l), up: .master)
        XCTAssertEqual(t.count, 1)
        XCTAssertEqual(t[0].gen["c"], 2)
        check(t[0])
    }

    func testAllAroundOneHub() {
        let l = [c("hero", "m", [("a", .enemy), ("b", .rival), ("d", .enemy)]), c("a", "m", [("b", .rival)]), c("b", "f"), c("d", "f")]
        let h = Relations.hubs(l, rels(l), group: 5)
        XCTAssertEqual(h.map(\.c.id), ["hero", "a"])
        XCTAssertEqual(h[0].others.map(\.c.id).sorted(), ["a", "b", "d"])
        XCTAssertEqual(h[0].others.first { $0.c.id == "d" }?.word, "عدوة")
    }

    /// A clan of sixty, thrown together at random: still nobody over anybody, and quickly.
    func testABigClan() {
        var l: [BookCharacter] = [], seed: UInt64 = 7
        func r(_ n: Int) -> Int { seed = seed &* 6364136223846793005 &+ 1442695040888963407; return Int((seed >> 33) % UInt64(n)) }
        for i in 0..<60 {
            var rel: [(String, RelKind)] = []
            if i > 2 { rel.append(("n\(r(i))", .parent)) }
            if i > 6 && r(3) == 0 { rel.append(("n\(r(i))", .spouse)) }
            l.append(c("n\(i)", r(2) == 0 ? "m" : "f", rel))
        }
        let t = Date()
        for g in families(l) { check(g, sane: false) }
        XCTAssertLessThan(Date().timeIntervalSince(t), 4)
    }
}
