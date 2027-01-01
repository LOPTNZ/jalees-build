import SwiftUI
import UIKit

// A character's page (2.6.2, his note: «مبعثرة وغير مرتبة»; the fields he adds himself took an odd place at the top;
// the relations' map was chaotic and a relation showed from one side). In order: who it is (face, name, title, what it
// is in the story, where it belongs), what it is like, the details in one card under his own headings, then its
// relations: its family as a tree around it, the others by kind, and the whole novel's map a tap away.

struct CharacterCard: View {
    let bookID: String
    @State var charID: String
    @ObservedObject private var lib = Library.shared
    @Environment(\.look) private var L
    @State private var edit: ItemRef?
    @State private var reveal = false
    @State private var showMap = false
    /// the sheet that adds a relation, with the other one chosen already or not
    @State private var relate: RelPick?

    private struct RelPick: Identifiable { let id: String }

    init(bookID: String, charID: String) {
        self.bookID = bookID
        _charID = State(initialValue: charID)
    }

    var body: some View {
        if let b = lib.state.book(bookID), let c = b.chars.first(where: { $0.id == charID }) {
            let rels = Relations.of(c, among: b.chars)
            JSheet(title: b.title, action: ("تعديل", { edit = ItemRef(book: bookID, kind: "char", item: charID) })) {
                profile(b, c)
                if !c.desc.isEmpty { textCard(c.desc) }
                details(c)
                relations(b, c, rels)
                quotes(b, c)
            }
            .sheet(item: $edit) { r in ItemForm(ref: r).environment(\.look, L).environment(\.layoutDirection, Lang.direction) }
            .sheet(item: $relate) { r in
                RelationAdd(bookID: bookID, charID: charID, other: r.id).environment(\.look, L).environment(\.layoutDirection, Lang.direction)
            }
            .sheet(isPresented: $showMap) {
                RelationsPage(bookID: bookID) { id in go(id) }
                    .environment(\.look, L).environment(\.layoutDirection, Lang.direction)
            }
        }
    }

    private func go(_ id: String) {
        withAnimation(.easeOut(duration: 0.2)) { charID = id; reveal = false }
    }

    private func female(_ c: BookCharacter) -> Bool { c.raw.str("gender") == "f" }

    // MARK: who it is

    private func profile(_ b: Book, _ c: BookCharacter) -> some View {
        let r = c.raw
        let org = r.str("org").trimmingCharacters(in: .whitespacesAndNewlines)
        let post = r.str("orgRole").trimmingCharacters(in: .whitespacesAndNewlines)
        return VStack(spacing: 8) {
            Avatar(name: c.name, photo: c.photo, size: 104)
                .overlay(Circle().strokeBorder(c.role == "main" ? Color(L.primary) : Color.clear, lineWidth: 3))
                .padding(.bottom, 4)
            Text(verbatim: c.name).font(JFont.display(26, .bold)).foregroundStyle(Color(L.ink)).multilineTextAlignment(.center)
            if !c.alias.isEmpty {
                Text(verbatim: c.alias).font(JFont.body(15)).foregroundStyle(Color(L.ink2)).multilineTextAlignment(.center)
            }
            let chips = [["main": "رئيسية", "secondary": "ثانوية"][c.role], ["m": "ذكر", "f": "أنثى"][r.str("gender")],
                         c.first.map { "أول ظهور: " + (b.unit.time ? Words.hm($0) : b.unit.abbr + " " + Words.n0($0)) }].compactMap { $0 }
            if !chips.isEmpty {
                HStack(spacing: 6) { ForEach(chips, id: \.self) { JMeta(look: L, text: $0) } }
            }
            if !org.isEmpty || !post.isEmpty {
                HStack(spacing: 7) {
                    Image(systemName: "flag.fill").font(.system(size: 11, weight: .semibold)).foregroundStyle(Color(L.primary))
                    Text(verbatim: [org, post].filter { !$0.isEmpty }.joined(separator: " · "))
                        .font(JFont.body(14.5, .medium)).foregroundStyle(Color(L.ink)).multilineTextAlignment(.center)
                }
                .padding(.horizontal, 14).padding(.vertical, 7)
                .background(Capsule().fill(Color(L.surface)))
                .overlay(Capsule().strokeBorder(Color(L.line), lineWidth: 1))
                .accessibilityElement(children: .combine)
                .accessibilityLabel(Text("الانتماء: " + [org, post].filter { !$0.isEmpty }.joined(separator: "، ")))
            }
        }
        .frame(maxWidth: .infinity)
        .padding(.top, 4)
    }

    private func textCard(_ text: String) -> some View {
        Text(verbatim: text).font(JFont.body(15.5)).foregroundStyle(Color(L.ink)).lineSpacing(4)
            .frame(maxWidth: .infinity, alignment: .leading)
            .padding(14)
            .background(RoundedRectangle(cornerRadius: JRadius.card, style: .continuous).fill(Color(L.surface)))
            .overlay(RoundedRectangle(cornerRadius: JRadius.card, style: .continuous).strokeBorder(Color(L.line), lineWidth: 1))
    }

    // MARK: the details, in one card

    private enum Line: Hashable { case heading(String), field(String, String), death(String) }

    private func detailLines(_ c: BookCharacter) -> [Line] {
        let r = c.raw
        var lines: [Line] = []
        for (k, key) in [("العمر", "age"), ("الأهمية", "importance")] {
            let v = r.str(key).trimmingCharacters(in: .whitespacesAndNewlines)
            if !v.isEmpty { lines.append(.field(k, v)) }
        }
        // his own fields, under his own headings, in his order
        for f in Relations.fields(c) { lines.append(f.heading ? .heading(f.key) : .field(f.key, f.value)) }
        for (k, key) in [("الشكل", "appearance"), ("الصفات", "traits"), ("العيوب", "flaws")] {
            let v = r.str(key).trimmingCharacters(in: .whitespacesAndNewlines)
            if !v.isEmpty { lines.append(.field(k, v)) }
        }
        let d = r.str("death").trimmingCharacters(in: .whitespacesAndNewlines)
        if !d.isEmpty { lines.append(.death(d)) }
        return lines
    }

    private func isHeading(_ l: Line) -> Bool {
        if case .heading = l { return true }
        return false
    }

    @ViewBuilder private func details(_ c: BookCharacter) -> some View {
        let lines = detailLines(c)
        if !lines.isEmpty {
            VStack(alignment: .leading, spacing: 10) {
                Text("التفاصيل").font(JFont.display(17, .semibold)).foregroundStyle(Color(L.ink))
                VStack(spacing: 0) {
                    ForEach(Array(lines.enumerated()), id: \.offset) { i, l in
                        line(l, first: i == 0, last: i == lines.count - 1, nextIsHeading: i + 1 < lines.count && isHeading(lines[i + 1]))
                    }
                }
                .background(RoundedRectangle(cornerRadius: JRadius.card, style: .continuous).fill(Color(L.surface)))
                .clipShape(RoundedRectangle(cornerRadius: JRadius.card, style: .continuous))
                .overlay(RoundedRectangle(cornerRadius: JRadius.card, style: .continuous).strokeBorder(Color(L.line), lineWidth: 1))
            }
        }
    }

    @ViewBuilder private func line(_ l: Line, first: Bool, last: Bool, nextIsHeading: Bool) -> some View {
        switch l {
        case .heading(let t):
            Text(verbatim: t).font(JFont.body(13.5, .semibold)).foregroundStyle(Color(L.primary))
                .frame(maxWidth: .infinity, alignment: .leading)
                .padding(.horizontal, 14).padding(.top, first ? 12 : 10).padding(.bottom, 2)
                .accessibilityAddTraits(.isHeader)
        case .field(let k, let v):
            field(k, Text(verbatim: v), long: v.count > 26 || v.contains("\n"), last: last || nextIsHeading)
        case .death(let d):
            let hide = lib.state.settings.raw.bool("spoilers", true) && !reveal
            // the word «الموت» stays readable, only what happens is covered until a tap
            field("الموت", hide ? Text("مخفي، اضغط تشوفه").foregroundColor(Color(L.ink2)) : Text(verbatim: d), long: !hide && d.count > 26, last: last)
                .contentShape(Rectangle())
                .onTapGesture { withAnimation { reveal = true } }
                .accessibilityLabel(hide ? "الموت: مخفي، اضغط لإظهاره" : "الموت: " + d)
        }
    }

    private func field(_ k: String, _ v: Text, long: Bool, last: Bool) -> some View {
        Group {
            if long {
                VStack(alignment: .leading, spacing: 3) {
                    Text(verbatim: k).font(JFont.body(13.5)).foregroundStyle(Color(L.ink2))
                    v.font(JFont.body(15)).foregroundStyle(Color(L.ink)).lineSpacing(3).fixedSize(horizontal: false, vertical: true)
                }
                .frame(maxWidth: .infinity, alignment: .leading)
            } else {
                HStack(alignment: .firstTextBaseline, spacing: 12) {
                    Text(verbatim: k).font(JFont.body(14)).foregroundStyle(Color(L.ink2))
                    Spacer(minLength: 8)
                    v.font(JFont.body(15, .medium)).foregroundStyle(Color(L.ink)).multilineTextAlignment(.trailing)
                }
            }
        }
        .padding(.horizontal, 14).padding(.vertical, 11)
        .overlay(alignment: .bottom) { if !last { Rectangle().fill(Color(L.line)).frame(height: 1).padding(.leading, 14) } }
        .accessibilityElement(children: .combine)
    }

    // MARK: relations

    @ViewBuilder private func relations(_ b: Book, _ c: BookCharacter, _ rels: [CharRel]) -> some View {
        let all = Dictionary(b.chars.map { ($0.id, Relations.of($0, among: b.chars)) }, uniquingKeysWith: { a, _ in a })
        // its own part of its family, as the whole novel knows it: a son's mother stands beside him though he never said so
        let tree = KinGraph.families(b.chars, all).first { $0.people.contains(c.id) }?.around(c.id)
        // (uncles, cousins, and whoever the tree has no sure place for)
        let near = rels.filter { r in r.kind.family && !(tree?.people.contains(r.to) ?? false) }
        let groups = Dictionary(grouping: rels.filter { !$0.kind.family }, by: { $0.kind.group.0 }).sorted { $0.key < $1.key }
        if b.chars.count > 1 {
            VStack(alignment: .leading, spacing: 12) {
                HStack(spacing: 14) {
                    // (one line, a little smaller in English if it must be: «Relationship / s»)
                    Text("العلاقات").font(JFont.display(17, .semibold)).foregroundStyle(Color(L.ink)).lineLimit(1).minimumScaleFactor(0.7)
                    Spacer(minLength: 0)
                    Button { showMap = true } label: {
                        Label("كل الرواية", systemImage: "point.3.connected.trianglepath.dotted").font(JFont.body(13.5, .medium)).lineLimit(1).fixedSize()
                    }
                    .foregroundStyle(Color(L.primary))
                    .accessibilityIdentifier("char-novel-map")
                    Button { relate = RelPick(id: "") } label: { Label("علاقة", systemImage: "plus").font(JFont.body(13.5, .medium)).lineLimit(1).fixedSize() }
                        .foregroundStyle(Color(L.primary))
                        .accessibilityIdentifier("char-relate")
                }
                if rels.isEmpty {
                    Text("ما فيه علاقات بعد. اضغط «علاقة» واختر الشخصية ووش تكون، وتطلع عند الطرف الثاني لحالها.")
                        .font(JFont.body(13.5)).foregroundStyle(Color(L.ink2)).fixedSize(horizontal: false, vertical: true)
                }
                if let t = tree {
                    KinCard { KinTree(graph: t, chars: b.chars, focus: c.id, words: Relations.words(t, about: c, rels, b.chars), title: c.name, open: go).padding(.vertical, 14) }
                        .accessibilityIdentifier("char-family")
                }
                if !near.isEmpty { group("أقارب", near, b) }
                ForEach(groups, id: \.key) { g in group(g.value.first?.kind.group.1 ?? "", g.value, b) }
            }
        }
    }

    @ViewBuilder private func group(_ title: String, _ list: [CharRel], _ b: Book) -> some View {
        VStack(alignment: .leading, spacing: 6) {
            Text(title).font(JFont.body(13.5, .semibold)).foregroundStyle(Color(L.ink2))
            NBList {
                ForEach(Array(list.enumerated()), id: \.offset) { i, rel in
                    if let o = b.chars.first(where: { $0.id == rel.to }) { relRow(o, rel, last: i == list.count - 1) }
                }
            }
        }
    }

    private func relRow(_ o: BookCharacter, _ rel: CharRel, last: Bool) -> some View {
        let word = rel.kind == .other ? rel.label : rel.kind.word(female: Relations.female(o, hint: rel.female))
        return Button { go(o.id) } label: {
            HStack(spacing: 12) {
                Avatar(name: o.name, photo: o.photo, size: 40)
                VStack(alignment: .leading, spacing: 2) {
                    Text(verbatim: o.name).font(JFont.body(15.5, .semibold)).foregroundStyle(Color(L.ink)).lineLimit(1)
                    Text(verbatim: word).font(JFont.body(13, .medium)).foregroundStyle(Color(L.primary)).lineLimit(1)
                }
                Spacer(minLength: 8)
                Image(systemName: "chevron.forward").font(.system(size: 13, weight: .semibold)).foregroundStyle(Color(L.ink2))
            }
            .padding(.horizontal, 14).padding(.vertical, 9)
            .contentShape(Rectangle())
            .overlay(alignment: .bottom) { if !last { Rectangle().fill(Color(L.line)).frame(height: 1).padding(.leading, 66) } }
        }
        .buttonStyle(.plain)
        .contextMenu {
            Button { relate = RelPick(id: o.id) } label: { Label("غيّر العلاقة", systemImage: "pencil") }
            Button(role: .destructive) { Relations.drop(bookID, charID, o.id) } label: { Label("احذف العلاقة", systemImage: "trash") }
        }
        .accessibilityLabel(Text(word + ": " + o.name))
    }

    // MARK: its quotes

    @ViewBuilder private func quotes(_ b: Book, _ c: BookCharacter) -> some View {
        let quotes = b.quotes.filter { $0.raw.str("speakerId") == c.id }
        if !quotes.isEmpty {
            Text(female(c) ? "اقتباساتها" : "اقتباساته").font(JFont.display(17, .semibold)).foregroundStyle(Color(L.ink))
            VStack(spacing: 0) { ForEach(quotes) { QuoteRow(book: b, item: $0, kind: .quote, showBook: false) } }
        }
    }
}
