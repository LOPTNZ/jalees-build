import SwiftUI
import UIKit

// The characters' relations (2.6.2, his notes of 2026-12-06): a relation reads from both sides (فنغ جين هوانغ is daughter
// to both her parents, and both are her parents: one side showed «أم» on the line instead). The trees are Kinship.swift
// (who stands where) and KinTree.swift (drawing); the whole novel's page is at the end of this file.

// MARK: - what one character is to another

enum RelKind: String, CaseIterable, Identifiable {
    case parent, child, sibling, spouse, grandparent, grandchild, uncle, nephew, cousin
    case master, disciple, leader, follower
    case friend, lover, ally, colleague
    case rival, enemy
    case other

    var id: String { rawValue }

    /// the same relation seen from the other side
    var inverse: RelKind {
        switch self {
        case .parent: return .child
        case .child: return .parent
        case .grandparent: return .grandchild
        case .grandchild: return .grandparent
        case .uncle: return .nephew
        case .nephew: return .uncle
        case .master: return .disciple
        case .disciple: return .master
        case .leader: return .follower
        case .follower: return .leader
        default: return self
        }
    }

    /// drawn as a family tree (the rest are listed by kind)
    var tree: Bool { [.parent, .child, .sibling, .spouse, .grandparent, .grandchild].contains(self) }
    var family: Bool { tree || [.uncle, .nephew, .cousin].contains(self) }
    var order: Int { Self.allCases.firstIndex(of: self) ?? 99 }

    private static let words: [RelKind: (String, String)] = [
        .parent: ("أب", "أم"), .child: ("ابن", "ابنة"), .sibling: ("أخ", "أخت"), .spouse: ("زوج", "زوجة"),
        .grandparent: ("جد", "جدة"), .grandchild: ("حفيد", "حفيدة"), .uncle: ("عم أو خال", "عمة أو خالة"),
        .nephew: ("ابن أخ أو أخت", "ابنة أخ أو أخت"), .cousin: ("ابن عم", "ابنة عم"),
        .master: ("معلّم", "معلّمة"), .disciple: ("تلميذ", "تلميذة"), .leader: ("سيد", "سيدة"), .follower: ("تابع", "تابعة"),
        .friend: ("صديق", "صديقة"), .lover: ("حبيب", "حبيبة"), .ally: ("حليف", "حليفة"), .colleague: ("زميل", "زميلة"),
        .rival: ("منافس", "منافسة"), .enemy: ("عدو", "عدوة"), .other: ("علاقة", "علاقة")
    ]

    /// what the other person is, in his or her gender: «أب» or «أم»
    func word(female: Bool) -> String {
        let w = Self.words[self] ?? ("", "")
        return female ? w.1 : w.0
    }

    /// in the picker of the edit page: both forms
    var choice: String {
        switch self {
        case .other: return "علاقة أخرى تكتبها"
        case .uncle: return "عم أو خال (عمة أو خالة)"
        case .nephew: return "ابن أو ابنة الأخ أو الأخت"
        case .cousin: return "ابن أو ابنة العم"
        default:
            let w = Self.words[self] ?? ("", "")
            return w.0 + " أو " + w.1
        }
    }

    /// where it is listed on a character's page and on the map
    var group: (Int, String) {
        switch self {
        case .parent, .child, .sibling, .spouse, .grandparent, .grandchild, .uncle, .nephew, .cousin: return (0, "العائلة")
        case .master, .disciple: return (1, "المعلّمون والتلاميذ")
        case .leader, .follower: return (2, "السادة والأتباع")
        case .friend, .lover, .ally: return (3, "المقرّبون")
        case .colleague: return (4, "الزملاء")
        case .rival, .enemy: return (5, "الخصوم")
        case .other: return (6, "علاقات أخرى")
        }
    }

    // MARK: a relation written by hand before 2.6.2 («أم», «زميلة»…)

    static func norm(_ s: String) -> String {
        var t = s.trimmingCharacters(in: .whitespacesAndNewlines)
        t = t.replacingOccurrences(of: "[\u{064B}-\u{0652}\u{0640}]", with: "", options: .regularExpression)
        for (a, b) in [("أ", "ا"), ("إ", "ا"), ("آ", "ا"), ("ة", "ه"), ("ى", "ي")] { t = t.replacingOccurrences(of: a, with: b) }
        t = t.trimmingCharacters(in: CharacterSet(charactersIn: ":：.،, "))
        if t.hasPrefix("ال") && t.count > 3 { t = String(t.dropFirst(2)) }
        return t
    }

    private static let read: [String: (RelKind, Bool)] = [
        "اب": (.parent, false), "والد": (.parent, false), "ابو": (.parent, false), "ام": (.parent, true), "والده": (.parent, true),
        "ابن": (.child, false), "ولد": (.child, false), "ابنه": (.child, true), "بنت": (.child, true),
        "اخ": (.sibling, false), "اخت": (.sibling, true), "شقيق": (.sibling, false), "شقيقه": (.sibling, true),
        "زوج": (.spouse, false), "زوجه": (.spouse, true),
        "جد": (.grandparent, false), "جده": (.grandparent, true), "حفيد": (.grandchild, false), "حفيده": (.grandchild, true),
        "عم": (.uncle, false), "خال": (.uncle, false), "عمه": (.uncle, true), "خاله": (.uncle, true),
        "ابن عم": (.cousin, false), "ابن خال": (.cousin, false), "ابنه عم": (.cousin, true), "بنت عم": (.cousin, true),
        "ابنه خال": (.cousin, true), "بنت خال": (.cousin, true),
        "معلم": (.master, false), "استاذ": (.master, false), "مرشد": (.master, false), "معلمه": (.master, true), "استاذه": (.master, true),
        "تلميذ": (.disciple, false), "طالب": (.disciple, false), "تلميذه": (.disciple, true), "طالبه": (.disciple, true),
        "سيد": (.leader, false), "قائد": (.leader, false), "زعيم": (.leader, false), "سيده": (.leader, true), "قائده": (.leader, true),
        "تابع": (.follower, false), "خادم": (.follower, false), "تابعه": (.follower, true), "خادمه": (.follower, true),
        "صديق": (.friend, false), "رفيق": (.friend, false), "صديقه": (.friend, true), "رفيقه": (.friend, true),
        "حبيب": (.lover, false), "عشيق": (.lover, false), "حبيبه": (.lover, true), "عشيقه": (.lover, true),
        "حليف": (.ally, false), "حليفه": (.ally, true), "زميل": (.colleague, false), "زميله": (.colleague, true),
        "منافس": (.rival, false), "غريم": (.rival, false), "منافسه": (.rival, true), "غريمه": (.rival, true),
        "عدو": (.enemy, false), "عدوه": (.enemy, true)
    ]

    /// «أخوه», «أمها», «زوجته»: the same words said as his or hers (only the ones that can mean nothing else: «ابنه» may be a
    /// daughter without her dots)
    private static let theirs: [String: (RelKind, Bool)] = {
        var o: [String: (RelKind, Bool)] = [:]
        for (w, k, f) in [("اخو", RelKind.sibling, false), ("ابو", .parent, false), ("ام", .parent, true), ("اخت", .sibling, true), ("زوجت", .spouse, true),
                          ("جدت", .grandparent, true), ("ابنت", .child, true), ("بنت", .child, true), ("حفيدت", .grandchild, true), ("معلمت", .master, true),
                          ("تلميذت", .disciple, true), ("صديقت", .friend, true), ("حبيبت", .lover, true), ("عمت", .uncle, true), ("خالت", .uncle, true)] {
            o[w + "ه"] = (k, f); o[w + "ها"] = (k, f)
        }
        for (w, k) in [("زوج", RelKind.spouse), ("ابن", .child), ("جد", .grandparent), ("حفيد", .grandchild), ("عم", .uncle), ("خال", .uncle), ("معلم", .master),
                       ("استاذ", .master), ("تلميذ", .disciple), ("صديق", .friend), ("حبيب", .lover), ("عدو", .enemy), ("منافس", .rival), ("سيد", .leader)] {
            o[w + "ها"] = (k, false)
        }
        return o
    }()

    /// the kind of a relation written as a word, and whether the word was a woman's
    static func read(_ text: String) -> (kind: RelKind, female: Bool)? {
        if let r = read[norm(text)] { return (r.0, r.1) }
        return theirs[norm(text)]
    }
}

/// One relation of a character: `to` is its `kind` («to is my mother»).
struct CharRel: Hashable {
    var to: String
    var kind: RelKind
    /// his own words, for a relation of no kind in the list
    var label = ""
    /// the other person is a woman, as the old word said («أم»), when the other's own page does not say
    var female: Bool?

    var raw: JSONObject {
        var o: JSONObject = ["to": .string(to), "type": .string(kind.rawValue)]
        if kind == .other { o["label"] = .string(label) }
        if let f = female { o["g"] = .string(f ? "f" : "m") }
        return o
    }
}

enum Relations {
    static func parse(_ r: JSONObject) -> CharRel? {
        let to = r.str("to")
        guard !to.isEmpty else { return nil }
        let g = r.str("g")
        let hint: Bool? = g == "f" ? true : (g == "m" ? false : nil)
        if let k = RelKind(rawValue: r.str("type")) { return CharRel(to: to, kind: k, label: r.str("label"), female: hint) }
        let label = r.str("label").trimmingCharacters(in: .whitespacesAndNewlines)
        // an empty one was only the other side's copy (before 2.6.2): read from that side instead
        guard !label.isEmpty else { return nil }
        if let k = RelKind.read(label) { return CharRel(to: to, kind: k.kind, female: k.female) }
        return CharRel(to: to, kind: .other, label: label)
    }

    static func own(_ c: BookCharacter) -> [CharRel] { c.rel.compactMap(parse) }

    /// What every other character is to `c`, from both sides: c's own relations first, then any another one holds
    /// towards c and c does not, turned round. In the order of the kinds (family first).
    static func of(_ c: BookCharacter, among chars: [BookCharacter]) -> [CharRel] {
        let ids = Set(chars.map(\.id))
        var out = own(c).filter { ids.contains($0.to) && $0.to != c.id }
        var have = Set(out.map(\.to))
        for o in chars where o.id != c.id && !have.contains(o.id) {
            let back = own(o).filter { $0.to == c.id }
            // o says «c is my r.kind»: so o is c's r.kind turned round (o's gender is o's own page's)
            for r in back { out.append(CharRel(to: o.id, kind: r.kind.inverse, label: r.label)) }
            if !back.isEmpty { have.insert(o.id) }
        }
        return out.sorted { $0.kind.order != $1.kind.order ? $0.kind.order < $1.kind.order : $0.to < $1.to }
    }

    /// Whether `c` is a woman: her page's own word, else what a relation's word said of her.
    static func female(_ c: BookCharacter?, hint: Bool?) -> Bool {
        guard let c = c else { return hint ?? false }
        switch c.raw.str("gender") {
        case "f": return true
        case "m": return false
        default: return hint ?? false
        }
    }

    /// After `a` is saved (its relations as its page shows them): every other character's relations to a become a's
    /// turned round, a's edit being the latest word on them; one a no longer has goes from the other side too.
    static func mirror(_ list: inout [JSONObject], a: JSONObject) {
        let aid = a.str("id")
        let mine = a.objs("rel").compactMap(parse)
        let aGender = a.str("gender")
        for j in list.indices where list[j].str("id") != aid {
            let oid = list[j].str("id")
            let before = list[j].objs("rel")
            var rl = before.filter { $0.str("to") != aid }
            for r in mine where r.to == oid {
                rl.append(CharRel(to: aid, kind: r.kind.inverse, label: r.label,
                                  female: aGender == "f" ? true : (aGender == "m" ? false : nil)).raw)
            }
            if rl.count != before.count || mine.contains(where: { $0.to == oid }) { list[j].set("rel", objects: rl) }
        }
    }

    /// The fields he adds himself, with his own headings: a field marked as one, or written as one before 2.6.2 (a name
    /// with no value, or a value of only dashes: «التحصيلات: ———»).
    struct Field: Hashable { let key: String; let value: String; let heading: Bool }

    static func fields(_ c: BookCharacter) -> [Field] {
        c.custom.compactMap { o in
            let k = o.str("k").trimmingCharacters(in: .whitespacesAndNewlines)
            let v = o.str("v").trimmingCharacters(in: .whitespacesAndNewlines)
            guard !k.isEmpty || !v.isEmpty else { return nil }
            let dashes = !v.isEmpty && v.allSatisfy { "—–-_ـ.·=~ ".contains($0) }
            let heading = o.bool("h") || (!k.isEmpty && (v.isEmpty || dashes))
            return Field(key: k.trimmingCharacters(in: CharacterSet(charactersIn: ":：")).trimmingCharacters(in: .whitespaces),
                         value: dashes ? "" : v, heading: heading)
        }
    }
}

// MARK: - the whole novel's map

extension Relations {
    /// What everyone on a tree is to the one it is about: his own words first, then what the tree itself says («أخ من
    /// الأب» when they share a father alone, «زوجة ابنه» beside a son).
    static func words(_ g: KinGraph, about c: BookCharacter, _ rels: [CharRel], _ chars: [BookCharacter]) -> [String: String] {
        let byID = Dictionary(chars.map { ($0.id, $0) }, uniquingKeysWith: { a, _ in a })
        let him = female(c, hint: nil)
        var out: [String: String] = [:]
        for id in g.people where id != c.id && !g.ghosts.contains(id) {
            let own = rels.first { $0.to == id && $0.kind.tree }
            let f = female(byID[id], hint: own?.female)
            if let k = own?.kind ?? g.kin(id, to: c.id) {
                out[id] = k.word(female: f).tr
                if k == .sibling {
                    let a = Set(g.parents(of: c.id)), b = Set(g.parents(of: id)), both = a.intersection(b)
                    if a.count > 1, b.count > 1, both.count == 1, let p = byID[both.first!] {
                        out[id] = (female(p, hint: nil) ? "{} من الأم" : "{} من الأب").with(k.word(female: f).tr)
                    }
                }
            } else if let k = g.kids(of: c.id).first(where: { g.spouses(of: $0).contains(id) }), let kid = byID[k] {
                out[id] = (f ? "زوجة" : "زوج").tr + " " + (female(kid, hint: nil) ? (him ? "ابنتها" : "ابنته") : (him ? "ابنها" : "ابنه")).tr
            } else if let b = g.siblings(of: c.id).first(where: { g.parents(of: $0).contains(id) }), let o = byID[b] {
                out[id] = (f ? "أم" : "أب").tr + " " + (female(o, hint: nil) ? (him ? "أختها" : "أخته") : (him ? "أخيها" : "أخيه")).tr
            }
        }
        return out
    }

    /// Relations of one group, told around whoever has the most of them, so nobody's face comes twice for nothing.
    struct Hub { var c: BookCharacter; var others: [(c: BookCharacter, word: String)] }

    static func hubs(_ chars: [BookCharacter], _ rels: [String: [CharRel]], group: Int) -> [Hub] {
        let byID = Dictionary(chars.map { ($0.id, $0) }, uniquingKeysWith: { a, _ in a })
        var left: [String: [CharRel]] = [:]
        for c in chars { left[c.id] = (rels[c.id] ?? []).filter { !$0.kind.family && $0.kind.group.0 == group && byID[$0.to] != nil } }
        var out: [Hub] = []
        while let c = chars.filter({ !(left[$0.id] ?? []).isEmpty }).max(by: { a, b in
            let na = left[a.id]!.count, nb = left[b.id]!.count
            return na != nb ? na < nb : (a.role == "main" ? 1 : 0) < (b.role == "main" ? 1 : 0)
        }) {
            let mine = left[c.id] ?? []
            var had = Set<String>()
            out.append(Hub(c: c, others: mine.compactMap { r in
                guard let o = byID[r.to], had.insert(r.to).inserted else { return nil }
                return (o, r.kind == .other ? r.label : r.kind.word(female: female(o, hint: r.female)))
            }))
            left[c.id] = []
            for r in mine { left[r.to]?.removeAll { $0.to == c.id } }
        }
        return out
    }
}

/// Every relation of the book's characters, in order (2.7): each family as one tree, who taught whom and who serves whom as
/// trees too, who belongs to what, then the friends, colleagues and enemies around whoever has the most of them. Opened
/// from a character's page and from the book's characters.
struct RelationsPage: View {
    let bookID: String
    let open: (String) -> Void
    @ObservedObject private var lib = Library.shared
    @Environment(\.look) private var L
    @Environment(\.dismiss) private var dismiss
    @State private var part = ""
    @State private var adding = false

    private struct Part: Identifiable { let id: String; let name: String }

    var body: some View {
        let chars = lib.state.book(bookID)?.chars ?? []
        let rels = Dictionary(chars.map { ($0.id, Relations.of($0, among: chars)) }, uniquingKeysWith: { a, _ in a })
        let families = KinGraph.families(chars, rels)
        let schools = KinGraph.lines(chars, rels, up: .master), courts = KinGraph.lines(chars, rels, up: .leader)
        let orgs = Self.orgs(chars)
        let hubs = [3, 4, 5, 6].map { ($0, Relations.hubs(chars, rels, group: $0)) }.filter { !$0.1.isEmpty }
        let alone = chars.filter { (rels[$0.id] ?? []).isEmpty }
        let parts = [families.isEmpty ? nil : Part(id: "family", name: "العائلات"), schools.isEmpty ? nil : Part(id: "school", name: "المعلّمون"),
                     courts.isEmpty ? nil : Part(id: "court", name: "الأتباع"), orgs.isEmpty ? nil : Part(id: "org", name: "الانتماء")].compactMap { $0 }
            + hubs.map { h in Part(id: "g\(h.0)", name: RelKind.allCases.first { $0.group.0 == h.0 }?.group.1 ?? "") }
        JSheet(title: "العلاقات", subtitle: lib.state.book(bookID)?.title, action: chars.count > 1 ? ("علاقة +", { adding = true }) : nil) {
            if parts.isEmpty {
                Text(chars.count > 1 ? "ما فيه علاقات بعد. اضغط «علاقة +» واختر شخصيتين، والشجرة ترتب نفسها." : "أضف شخصيتين على الأقل عشان تربطهم ببعض.")
                    .font(JFont.body(14.5)).foregroundStyle(Color(L.ink2)).fixedSize(horizontal: false, vertical: true)
            }
            if parts.count > 1 {
                ScrollView(.horizontal, showsIndicators: false) {
                    HStack(spacing: 8) {
                        JChip(look: L, text: "الكل", on: part.isEmpty) { part = "" }
                        ForEach(parts) { p in JChip(look: L, text: p.name, on: part == p.id) { part = part == p.id ? "" : p.id; Haptics.play("sel") } }
                    }
                    .padding(.horizontal, 18)
                }
                .padding(.horizontal, -18)
            }
            if shown("family", parts) { trees(families, "العائلة", chars, id: "map-family") }
            if shown("school", parts) { trees(schools, "المعلّمون والتلاميذ", chars, id: "map-school") }
            if shown("court", parts) { trees(courts, "السادة والأتباع", chars, id: "map-court") }
            if shown("org", parts) {
                heading("الانتماء")
                ForEach(orgs, id: \.name) { o in
                    KinCard {
                        VStack(alignment: .leading, spacing: 12) {
                            HStack(spacing: 8) {
                                Image(systemName: "flag.fill").font(.system(size: 12, weight: .semibold)).foregroundStyle(Color(L.primary))
                                Text(verbatim: o.name).font(JFont.body(15.5, .semibold)).foregroundStyle(Color(L.ink))
                                Spacer(minLength: 6)
                                Text(verbatim: "\(o.people.count)").font(JFont.body(13.5)).foregroundStyle(Color(L.ink2)).monospacedDigit()
                            }
                            LazyVGrid(columns: [GridItem(.adaptive(minimum: CharNode.width, maximum: 110), spacing: 6, alignment: .top)], alignment: .leading, spacing: 12) {
                                ForEach(o.people) { c in Button { pick(c.id) } label: { CharNode(c: c, word: c.raw.str("orgRole"), size: 42) }.buttonStyle(.plain) }
                            }
                        }
                        .padding(14)
                    }
                }
            }
            ForEach(hubs, id: \.0) { g, list in
                if shown("g\(g)", parts) {
                    heading(RelKind.allCases.first { $0.group.0 == g }?.group.1 ?? "")
                    ForEach(list, id: \.c.id) { h in KinHub(c: h.c, others: h.others, open: pick) }
                }
            }
            if !alone.isEmpty && !parts.isEmpty && part.isEmpty {
                heading("بلا علاقات بعد")
                LazyVGrid(columns: [GridItem(.adaptive(minimum: CharNode.width, maximum: 110), spacing: 6, alignment: .top)], alignment: .leading, spacing: 12) {
                    ForEach(alone) { c in Button { pick(c.id) } label: { CharNode(c: c, size: 40) }.buttonStyle(.plain) }
                }
            }
        }
        .accessibilityIdentifier("relations-page")
        .sheet(isPresented: $adding) {
            RelationAdd(bookID: bookID, charID: "").environment(\.look, L).environment(\.layoutDirection, Lang.direction)
        }
    }

    private func shown(_ id: String, _ parts: [Part]) -> Bool { parts.contains { $0.id == id } && (part.isEmpty || part == id || !parts.contains { $0.id == part }) }
    private func heading(_ t: String) -> some View { Text(t).font(JFont.display(17, .semibold)).foregroundStyle(Color(L.ink)).accessibilityAddTraits(.isHeader) }

    @ViewBuilder private func trees(_ l: [KinGraph], _ title: String, _ chars: [BookCharacter], id: String) -> some View {
        ForEach(Array(l.enumerated()), id: \.offset) { i, g in
            let name = l.count > 1 ? "\(title.tr) · \(Self.eldest(g, chars))" : title.tr
            VStack(alignment: .leading, spacing: 10) {
                Text(verbatim: name).font(JFont.display(17, .semibold)).foregroundStyle(Color(L.ink)).accessibilityAddTraits(.isHeader)
                KinCard { KinTree(graph: g, chars: chars, title: name, open: pick).padding(.vertical, 14) }
            }
            .accessibilityIdentifier("\(id)-\(i)")
        }
    }

    /// a family is called by its main character, else by its eldest
    private static func eldest(_ g: KinGraph, _ chars: [BookCharacter]) -> String {
        let l = g.people.compactMap { id in chars.first { $0.id == id } }
        return (l.first { $0.role == "main" } ?? l.min { (g.gen[$0.id] ?? 0) < (g.gen[$1.id] ?? 0) })?.name ?? ""
    }

    struct Org { let name: String; let people: [BookCharacter] }
    /// who belongs to the same place, the ones he wrote a rank for first
    static func orgs(_ chars: [BookCharacter]) -> [Org] {
        var names: [String: String] = [:], by: [String: [BookCharacter]] = [:], order: [String] = []
        for c in chars {
            let n = c.raw.str("org").trimmingCharacters(in: .whitespacesAndNewlines), k = Words.norm(n)
            guard !k.isEmpty else { continue }
            if by[k] == nil { order.append(k); names[k] = n }
            by[k, default: []].append(c)
        }
        return order.map { k in Org(name: names[k] ?? "", people: (by[k] ?? []).sorted { ($0.raw.str("orgRole").isEmpty ? 1 : 0, $0.first ?? 1e9) < ($1.raw.str("orgRole").isEmpty ? 1 : 0, $1.first ?? 1e9) }) }
            .sorted { $0.people.count > $1.people.count }
    }

    private func pick(_ id: String) {
        dismiss()
        DispatchQueue.main.asyncAfter(deadline: .now() + 0.35) { open(id) }
    }
}
