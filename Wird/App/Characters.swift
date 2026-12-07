import SwiftUI
import UIKit

// The characters (2.6.2, his notes of 2026-12-06, taken as he wrote them): a relation reads from both sides (فنغ جين
// هوانغ is daughter to both her parents, and both are her parents: one side showed «أم» on the line instead), a
// character's page in order, its own family tree, and the whole novel's map as a page of its own, laid out in
// generations and rows, never thrown about, with no words over each other.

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

    /// the kind of a relation written as a word, and whether the word was a woman's
    static func read(_ text: String) -> (kind: RelKind, female: Bool)? {
        guard let r = read[norm(text)] else { return nil }
        return (r.0, r.1)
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

// MARK: - a face with a name

/// A character in a tree or a list: its face, its name, and what it is to the one in the middle.
struct CharNode: View {
    let c: BookCharacter
    var word = ""
    var size: CGFloat = 46
    var ringed = false
    @Environment(\.look) private var L

    static let width: CGFloat = 84

    var body: some View {
        VStack(spacing: 4) {
            Avatar(name: c.name, photo: c.photo, size: size)
                .overlay(Circle().strokeBorder(ringed ? Color(L.primary) : Color(L.bg), lineWidth: ringed ? 2.5 : 2))
            Text(verbatim: c.name).font(JFont.body(12.5, .semibold)).foregroundStyle(Color(L.ink))
                .lineLimit(2).multilineTextAlignment(.center).minimumScaleFactor(0.85)
            if !word.isEmpty {
                Text(verbatim: word).font(JFont.body(11, .medium)).foregroundStyle(Color(L.primary)).lineLimit(1).minimumScaleFactor(0.8)
            }
        }
        .frame(width: Self.width)
        .accessibilityElement(children: .combine)
    }
}

// MARK: - a character's own family tree

/// The one in the middle, its grandparents and parents above (its uncles and aunts beside them), its brothers and
/// sisters and its spouse on its own row (its cousins beside them), its children and grandchildren below. Every word
/// sits under its own face, never on a line.
struct FamilyTree: View {
    let center: BookCharacter
    let rels: [CharRel]
    let chars: [BookCharacter]
    let open: (String) -> Void
    @Environment(\.look) private var L

    private struct Row { var items: [(BookCharacter, String)]; var tail: [(BookCharacter, String)] = [] }

    private static let nodeH: CGFloat = 104
    private static let gap: CGFloat = 30
    private static let space: CGFloat = 10

    private func people(_ kinds: [RelKind]) -> [(BookCharacter, String)] {
        rels.filter { kinds.contains($0.kind) }.compactMap { r in
            guard let c = chars.first(where: { $0.id == r.to }) else { return nil }
            return (c, r.kind.word(female: Relations.female(c, hint: r.female)))
        }
    }

    var hasTree: Bool { rels.contains { $0.kind.tree } }

    /// as wide as its card at least (it was drawn from one side: build 114), wider ones scroll sideways
    var body: some View {
        var n = 1
        if !people([.grandparent]).isEmpty { n += 1 }
        if !people([.parent, .uncle]).isEmpty { n += 1 }
        if !people([.child, .nephew]).isEmpty { n += 1 }
        if !people([.grandchild]).isEmpty { n += 1 }
        let h = CGFloat(n) * Self.nodeH + CGFloat(max(0, n - 1)) * Self.gap
        return GeometryReader { g in content(avail: g.size.width) }.frame(height: h)
    }

    private func content(avail: CGFloat) -> some View {
        let grand = people([.grandparent]), parents = people([.parent]), uncles = people([.uncle])
        let siblings = people([.sibling]), spouses = people([.spouse]), cousins = people([.cousin])
        let children = people([.child]), nephews = people([.nephew]), grandkids = people([.grandchild])
        // rows top to bottom; the middle row: spouses, the one in the middle, brothers and sisters (cousins after a gap)
        var rows: [(key: String, items: [(BookCharacter, String)], gapAt: Int?)] = []
        if !grand.isEmpty { rows.append(("grand", grand, nil)) }
        if !parents.isEmpty || !uncles.isEmpty { rows.append(("parents", parents + uncles, uncles.isEmpty || parents.isEmpty ? nil : parents.count)) }
        let mid = spouses + [(center, "")] + siblings + cousins
        rows.append(("mid", mid, cousins.isEmpty ? nil : spouses.count + 1 + siblings.count))
        if !children.isEmpty || !nephews.isEmpty { rows.append(("kids", children + nephews, nephews.isEmpty || children.isEmpty ? nil : children.count)) }
        if !grandkids.isEmpty { rows.append(("grandkids", grandkids, nil)) }

        let W = CharNode.width, S = Self.space, H = Self.nodeH, G = Self.gap
        func rowWidth(_ n: Int, _ gap: Int?) -> CGFloat { CGFloat(n) * W + CGFloat(max(0, n - 1)) * S + (gap == nil ? 0 : 18) }
        let total = max(rows.map { rowWidth($0.items.count, $0.gapAt) }.max() ?? W, avail)
        // the centre of each face, row by row
        func xs(_ r: (key: String, items: [(BookCharacter, String)], gapAt: Int?)) -> [CGFloat] {
            var x = (total - rowWidth(r.items.count, r.gapAt)) / 2 + W / 2
            var out: [CGFloat] = []
            for i in r.items.indices {
                if let g = r.gapAt, i == g { x += 18 }
                out.append(x)
                x += W + S
            }
            return out
        }
        let height = CGFloat(rows.count) * H + CGFloat(max(0, rows.count - 1)) * G
        let rowY: (Int) -> CGFloat = { CGFloat($0) * (H + G) }
        let midIndex = rows.firstIndex { $0.key == "mid" } ?? 0
        let midX = xs(rows[midIndex])
        let centerAt = spouses.count
        let avatarMid: (Bool) -> CGFloat = { big in big ? 29 : 23 }

        return ScrollView(.horizontal, showsIndicators: false) {
            ZStack(alignment: .topLeading) {
                Canvas { ctx, _ in
                    var path = Path()
                    let line = Color(L.line)
                    // parents (not uncles) to the one in the middle and its brothers and sisters
                    if let pi = rows.firstIndex(where: { $0.key == "parents" }), !parents.isEmpty {
                        let px = Array(xs(rows[pi]).prefix(parents.count))
                        let kids = [midX[centerAt]] + Array(midX.dropFirst(centerAt + 1).prefix(siblings.count))
                        let barY = rowY(pi) + H + G / 2
                        let lo = (px + kids).min() ?? 0, hi = (px + kids).max() ?? 0
                        for x in px { path.move(to: CGPoint(x: x, y: rowY(pi) + H - 6)); path.addLine(to: CGPoint(x: x, y: barY)) }
                        path.move(to: CGPoint(x: lo, y: barY)); path.addLine(to: CGPoint(x: hi, y: barY))
                        for x in kids { path.move(to: CGPoint(x: x, y: barY)); path.addLine(to: CGPoint(x: x, y: rowY(midIndex))) }
                    }
                    // grandparents to the parents
                    if let gi = rows.firstIndex(where: { $0.key == "grand" }), let pi = rows.firstIndex(where: { $0.key == "parents" }), !parents.isEmpty {
                        let gx = xs(rows[gi]), px = Array(xs(rows[pi]).prefix(parents.count))
                        let barY = rowY(gi) + H + G / 2
                        let lo = (gx + px).min() ?? 0, hi = (gx + px).max() ?? 0
                        for x in gx { path.move(to: CGPoint(x: x, y: rowY(gi) + H - 6)); path.addLine(to: CGPoint(x: x, y: barY)) }
                        path.move(to: CGPoint(x: lo, y: barY)); path.addLine(to: CGPoint(x: hi, y: barY))
                        for x in px { path.move(to: CGPoint(x: x, y: barY)); path.addLine(to: CGPoint(x: x, y: rowY(pi))) }
                    }
                    // the spouse beside: one line between the two faces
                    let cy = rowY(midIndex) + avatarMid(true)
                    for i in 0..<spouses.count {
                        let a = midX[i], b = midX[i + 1]
                        path.move(to: CGPoint(x: a + 24, y: cy)); path.addLine(to: CGPoint(x: b - (i + 1 == centerAt ? 30 : 24), y: cy))
                    }
                    // children below: from between the couple (or the one in the middle) to each child
                    if let ki = rows.firstIndex(where: { $0.key == "kids" }), !children.isEmpty {
                        let from = spouses.isEmpty ? midX[centerAt] : (midX[centerAt - 1] + midX[centerAt]) / 2
                        let fromY = spouses.isEmpty ? rowY(midIndex) + H - 6 : cy
                        let cx = Array(xs(rows[ki]).prefix(children.count))
                        let barY = rowY(midIndex) + H + G / 2
                        let lo = (cx + [from]).min() ?? 0, hi = (cx + [from]).max() ?? 0
                        path.move(to: CGPoint(x: from, y: fromY)); path.addLine(to: CGPoint(x: from, y: barY))
                        path.move(to: CGPoint(x: lo, y: barY)); path.addLine(to: CGPoint(x: hi, y: barY))
                        for x in cx { path.move(to: CGPoint(x: x, y: barY)); path.addLine(to: CGPoint(x: x, y: rowY(ki))) }
                    }
                    // grandchildren under the children
                    if let gi = rows.firstIndex(where: { $0.key == "grandkids" }), let ki = rows.firstIndex(where: { $0.key == "kids" }) {
                        let kx = xs(rows[ki]), gx = xs(rows[gi])
                        let barY = rowY(ki) + H + G / 2
                        let lo = (kx + gx).min() ?? 0, hi = (kx + gx).max() ?? 0
                        let mx = (kx.first! + kx.last!) / 2
                        path.move(to: CGPoint(x: mx, y: rowY(ki) + H - 6)); path.addLine(to: CGPoint(x: mx, y: barY))
                        path.move(to: CGPoint(x: lo, y: barY)); path.addLine(to: CGPoint(x: hi, y: barY))
                        for x in gx { path.move(to: CGPoint(x: x, y: barY)); path.addLine(to: CGPoint(x: x, y: rowY(gi))) }
                    }
                    ctx.stroke(path, with: .color(line), lineWidth: 1.5)
                }
                .frame(width: total, height: height)
                ForEach(Array(rows.enumerated()), id: \.offset) { ri, r in
                    let x = xs(r)
                    ForEach(Array(r.items.enumerated()), id: \.offset) { i, it in
                        let isCenter = r.key == "mid" && i == centerAt
                        Button { if !isCenter { open(it.0.id) } } label: {
                            // the face at the top of its place, so the lines reach it
                            CharNode(c: it.0, word: it.1, size: isCenter ? 58 : 46, ringed: isCenter)
                                .frame(width: CharNode.width, height: H, alignment: .top)
                        }
                        .buttonStyle(.plain)
                        .allowsHitTesting(!isCenter)
                        .position(x: x[i], y: rowY(ri) + H / 2)
                    }
                }
            }
            .frame(width: total, height: height)
            .environment(\.layoutDirection, .leftToRight)
        }
        .accessibilityIdentifier("char-family")
    }
}

// MARK: - the whole novel's map

/// Every relation of the book's characters, in order: each family as a tree of generations (couples side by side,
/// children under their parents), then the other relations kind by kind, each as two faces with what each is to the
/// other, then the characters with none. Opened from a character's page and from the book's characters.
struct RelationsPage: View {
    let bookID: String
    let open: (String) -> Void
    @ObservedObject private var lib = Library.shared
    @Environment(\.look) private var L
    @Environment(\.dismiss) private var dismiss

    var body: some View {
        let chars = lib.state.book(bookID)?.chars ?? []
        let rels = Dictionary(chars.map { ($0.id, Relations.of($0, among: chars)) }, uniquingKeysWith: { a, _ in a })
        let families = Self.families(chars, rels)
        let pairs = Self.pairs(chars, rels)
        let related = Set(rels.filter { !$0.value.isEmpty }.map(\.key))
        let alone = chars.filter { !related.contains($0.id) }
        JSheet(title: "خريطة العلاقات", subtitle: lib.state.book(bookID)?.title) {
            if related.isEmpty {
                Text("ما فيه علاقات بعد. أضفها من صفحة أي شخصية ← «تعديل» ← «العلاقات»، وتنضاف عند الطرف الثاني لحالها.")
                    .font(JFont.body(14.5)).foregroundStyle(Color(L.ink2)).fixedSize(horizontal: false, vertical: true)
            }
            ForEach(Array(families.enumerated()), id: \.offset) { i, f in
                VStack(alignment: .leading, spacing: 10) {
                    Text(families.count > 1 ? "عائلة \(f.title)" : "العائلة").font(JFont.display(17, .semibold)).foregroundStyle(Color(L.ink))
                    GenerationTree(family: f, open: pick)
                        .padding(.vertical, 12)
                        .frame(maxWidth: .infinity)
                        .background(RoundedRectangle(cornerRadius: JRadius.card, style: .continuous).fill(Color(L.surface)))
                        .overlay(RoundedRectangle(cornerRadius: JRadius.card, style: .continuous).strokeBorder(Color(L.line), lineWidth: 1))
                }
                .accessibilityIdentifier("map-family-\(i)")
            }
            let groups = Dictionary(grouping: pairs, by: { $0.kind.group.0 }).sorted { $0.key < $1.key }
            ForEach(groups, id: \.key) { g in
                VStack(alignment: .leading, spacing: 10) {
                    Text(g.value.first?.kind.group.1 ?? "").font(JFont.display(17, .semibold)).foregroundStyle(Color(L.ink))
                    NBList {
                        ForEach(Array(g.value.enumerated()), id: \.offset) { i, p in pairRow(p, last: i == g.value.count - 1) }
                    }
                }
            }
            if !alone.isEmpty && !related.isEmpty {
                VStack(alignment: .leading, spacing: 10) {
                    Text("بلا علاقات بعد").font(JFont.display(17, .semibold)).foregroundStyle(Color(L.ink))
                    Flow(spacing: 8) {
                        ForEach(alone) { c in
                            Button { pick(c.id) } label: { CharNode(c: c, size: 40) }.buttonStyle(.plain)
                        }
                    }
                }
            }
        }
        .accessibilityIdentifier("relations-page")
    }

    private func pick(_ id: String) {
        dismiss()
        DispatchQueue.main.asyncAfter(deadline: .now() + 0.35) { open(id) }
    }

    // MARK: families

    struct Family {
        var title: String
        /// the generations, oldest first, each in its order
        var rows: [[BookCharacter]]
        /// couples (both ids), and each child's parents
        var spouses: Set<String>
        var parents: [String: Set<String>]
        var siblings: Set<String>
    }

    static func key(_ a: String, _ b: String) -> String { a < b ? a + "|" + b : b + "|" + a }

    static func families(_ chars: [BookCharacter], _ rels: [String: [CharRel]]) -> [Family] {
        let byID = Dictionary(chars.map { ($0.id, $0) }, uniquingKeysWith: { a, _ in a })
        // who is in a family with whom (the tree's relations only)
        var groupOf: [String: Int] = [:]
        var groups: [[String]] = []
        for c in chars {
            guard rels[c.id]?.contains(where: { $0.kind.tree }) == true, groupOf[c.id] == nil else { continue }
            var stack = [c.id], members: [String] = []
            groupOf[c.id] = groups.count
            while let x = stack.popLast() {
                members.append(x)
                for r in rels[x] ?? [] where r.kind.tree && groupOf[r.to] == nil && byID[r.to] != nil {
                    groupOf[r.to] = groups.count
                    stack.append(r.to)
                }
            }
            groups.append(members)
        }
        return groups.compactMap { members -> Family? in
            guard members.count > 1 else { return nil }
            // generations: a parent one above, a grandparent two, a child one below, a spouse or sibling the same
            var gen: [String: Int] = [members[0]: 0]
            var queue = [members[0]]
            var spouses = Set<String>(), siblings = Set<String>()
            var parents: [String: Set<String>] = [:]
            while !queue.isEmpty {
                let x = queue.removeFirst()
                for r in rels[x] ?? [] where r.kind.tree && byID[r.to] != nil {
                    let d: Int
                    switch r.kind {
                    case .parent: d = -1; parents[x, default: []].insert(r.to)
                    case .child: d = 1; parents[r.to, default: []].insert(x)
                    case .grandparent: d = -2
                    case .grandchild: d = 2
                    case .spouse: d = 0; spouses.insert(key(x, r.to))
                    default: d = 0; siblings.insert(key(x, r.to))
                    }
                    if gen[r.to] == nil { gen[r.to] = (gen[x] ?? 0) + d; queue.append(r.to) }
                }
            }
            let low = gen.values.min() ?? 0
            let levels = (gen.values.max() ?? 0) - low + 1
            var rows: [[BookCharacter]] = Array(repeating: [], count: levels)
            // the oldest generation: couples side by side, by first appearance
            func firstAt(_ c: BookCharacter) -> Double { c.first ?? 1e9 }
            var placed: [String: Double] = [:]
            for level in 0..<levels {
                var row = members.filter { (gen[$0] ?? 0) - low == level }.compactMap { byID[$0] }
                if level == 0 {
                    row.sort { firstAt($0) < firstAt($1) }
                } else {
                    // under their parents: each by where its parents stand above
                    func pos(_ c: BookCharacter) -> Double {
                        let ps = (parents[c.id] ?? []).compactMap { placed[$0] }
                        return ps.isEmpty ? 1e6 + firstAt(c) : ps.reduce(0, +) / Double(ps.count)
                    }
                    row.sort { pos($0) != pos($1) ? pos($0) < pos($1) : firstAt($0) < firstAt($1) }
                }
                // a spouse right after the other
                var ordered: [BookCharacter] = []
                for c in row where !ordered.contains(where: { $0.id == c.id }) {
                    ordered.append(c)
                    for o in row where o.id != c.id && spouses.contains(key(c.id, o.id)) && !ordered.contains(where: { $0.id == o.id }) {
                        ordered.append(o)
                    }
                }
                for (i, c) in ordered.enumerated() { placed[c.id] = Double(i) }
                rows[level] = ordered
            }
            let oldest = rows.first?.first?.name ?? ""
            return Family(title: oldest, rows: rows, spouses: spouses, parents: parents, siblings: siblings)
        }
    }

    // MARK: the other relations

    struct Pair { let a: BookCharacter; let b: BookCharacter; let kind: RelKind; let aWord: String; let bWord: String }

    static func pairs(_ chars: [BookCharacter], _ rels: [String: [CharRel]]) -> [Pair] {
        let byID = Dictionary(chars.map { ($0.id, $0) }, uniquingKeysWith: { a, _ in a })
        var seen = Set<String>(), out: [Pair] = []
        for c in chars {
            for r in rels[c.id] ?? [] where !r.kind.tree {
                guard let o = byID[r.to] else { continue }
                let k = key(c.id, o.id) + "#" + String(r.kind.group.0)
                guard !seen.contains(k) else { continue }
                seen.insert(k)
                // r: o is c's r.kind; so c is o's r.kind.inverse
                let oWord = r.kind == .other ? r.label : r.kind.word(female: Relations.female(o, hint: r.female))
                let cWord = r.kind == .other ? r.label : r.kind.inverse.word(female: Relations.female(c, hint: nil))
                out.append(Pair(a: c, b: o, kind: r.kind, aWord: cWord, bWord: oWord))
            }
        }
        return out
    }

    private func pairRow(_ p: Pair, last: Bool) -> some View {
        HStack(spacing: 10) {
            side(p.a, p.aWord)
            Image(systemName: "arrow.left.arrow.right").font(.system(size: 12, weight: .semibold)).foregroundStyle(Color(L.ink2))
            side(p.b, p.bWord)
        }
        .padding(.horizontal, 12).padding(.vertical, 10)
        .overlay(alignment: .bottom) { if !last { Rectangle().fill(Color(L.line)).frame(height: 1) } }
    }

    private func side(_ c: BookCharacter, _ word: String) -> some View {
        Button { pick(c.id) } label: {
            HStack(spacing: 8) {
                Avatar(name: c.name, photo: c.photo, size: 34)
                VStack(alignment: .leading, spacing: 1) {
                    Text(verbatim: c.name).font(JFont.body(14, .semibold)).foregroundStyle(Color(L.ink)).lineLimit(1)
                    Text(verbatim: word).font(JFont.body(12, .medium)).foregroundStyle(Color(L.primary)).lineLimit(1)
                }
                Spacer(minLength: 0)
            }
            .frame(maxWidth: .infinity)
            .contentShape(Rectangle())
        }
        .buttonStyle(.plain)
    }
}

/// One family's generations: each row centred, couples joined by a line, each group of children hanging from a bar
/// under their parents (from the middle of the couple), brothers and sisters with no parents given joined above.
struct GenerationTree: View {
    let family: RelationsPage.Family
    let open: (String) -> Void
    @Environment(\.look) private var L

    private static let H: CGFloat = 100
    private static let G: CGFloat = 34
    private static let S: CGFloat = 12

    var body: some View {
        let n = family.rows.count
        return GeometryReader { g in content(avail: g.size.width) }
            .frame(height: 14 + CGFloat(n) * Self.H + CGFloat(max(0, n - 1)) * Self.G)
    }

    private func content(avail: CGFloat) -> some View {
        let W = CharNode.width, S = Self.S, H = Self.H, G = Self.G
        let rows = family.rows
        let total = max(rows.map { CGFloat($0.count) * W + CGFloat(max(0, $0.count - 1)) * S }.max().map { $0 + 24 } ?? W, avail)
        let top: CGFloat = 14
        var at: [String: CGPoint] = [:]
        for (ri, row) in rows.enumerated() {
            let w = CGFloat(row.count) * W + CGFloat(max(0, row.count - 1)) * S
            var x = (total - w) / 2 + W / 2
            for c in row {
                at[c.id] = CGPoint(x: x, y: top + CGFloat(ri) * (H + G))
                x += W + S
            }
        }
        let height = top + CGFloat(rows.count) * H + CGFloat(max(0, rows.count - 1)) * G
        let avatarY: CGFloat = 23
        return ScrollView(.horizontal, showsIndicators: false) {
            ZStack(alignment: .topLeading) {
                Canvas { ctx, _ in
                    var path = Path()
                    // couples
                    for k in family.spouses {
                        let ids = k.split(separator: "|").map(String.init)
                        guard ids.count == 2, let a = at[ids[0]], let b = at[ids[1]], a.y == b.y else { continue }
                        let lo = min(a.x, b.x), hi = max(a.x, b.x)
                        path.move(to: CGPoint(x: lo + 25, y: a.y + avatarY)); path.addLine(to: CGPoint(x: hi - 25, y: a.y + avatarY))
                    }
                    // children hang from their parents, one bar per set of parents
                    var byParents: [String: [String]] = [:]
                    for (child, ps) in family.parents where at[child] != nil {
                        let known = ps.filter { at[$0] != nil }.sorted()
                        guard !known.isEmpty else { continue }
                        byParents[known.joined(separator: "|"), default: []].append(child)
                    }
                    for (pk, kids) in byParents {
                        let ps = pk.split(separator: "|").compactMap { at[String($0)] }
                        guard let py = ps.first?.y else { continue }
                        let fromX = ps.map(\.x).reduce(0, +) / CGFloat(ps.count)
                        // two parents side by side: from their line; one: from under the face
                        let fromY = ps.count > 1 ? py + avatarY : py + H - 8
                        let kxs = kids.compactMap { at[$0]?.x }
                        guard let ky = kids.compactMap({ at[$0]?.y }).min() else { continue }
                        let barY = ky - G / 2
                        path.move(to: CGPoint(x: fromX, y: fromY)); path.addLine(to: CGPoint(x: fromX, y: barY))
                        let lo = (kxs + [fromX]).min() ?? fromX, hi = (kxs + [fromX]).max() ?? fromX
                        path.move(to: CGPoint(x: lo, y: barY)); path.addLine(to: CGPoint(x: hi, y: barY))
                        for x in kxs { path.move(to: CGPoint(x: x, y: barY)); path.addLine(to: CGPoint(x: x, y: ky)) }
                    }
                    // brothers and sisters with no parents on the map: a bracket over them
                    for k in family.siblings {
                        let ids = k.split(separator: "|").map(String.init)
                        guard ids.count == 2, family.parents[ids[0]] == nil, family.parents[ids[1]] == nil,
                              let a = at[ids[0]], let b = at[ids[1]], a.y == b.y else { continue }
                        let y = a.y - 8
                        path.move(to: CGPoint(x: a.x, y: a.y)); path.addLine(to: CGPoint(x: a.x, y: y))
                        path.addLine(to: CGPoint(x: b.x, y: y)); path.addLine(to: CGPoint(x: b.x, y: b.y))
                    }
                    ctx.stroke(path, with: .color(Color(L.line)), lineWidth: 1.5)
                }
                .frame(width: total, height: height)
                ForEach(rows.flatMap { $0 }, id: \.id) { c in
                    if let p = at[c.id] {
                        Button { open(c.id) } label: {
                            CharNode(c: c, ringed: c.role == "main").frame(width: CharNode.width, height: H, alignment: .top)
                        }
                            .buttonStyle(.plain)
                            .position(x: p.x, y: p.y + H / 2)
                    }
                }
            }
            .frame(width: total, height: height)
            .environment(\.layoutDirection, .leftToRight)
        }
    }
}
