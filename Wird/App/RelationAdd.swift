import SwiftUI

// A relation added where he looks at it (2.7): two faces, what one is to the other as a sentence, saved on both sides. A
// character not there yet is written by its name alone. (In a character's own form the relations stay as they were.)

extension Relations {
    /// `a`'s relation to `b` set («b is a's kind»), on both their pages; the one there was between them goes.
    @MainActor
    static func set(_ bookID: String, _ a: String, _ b: String, _ kind: RelKind, label: String = "") {
        Library.shared.changeBook(bookID) { bb in
            var list = bb.raw.objs("chars")
            guard let i = list.firstIndex(where: { $0.str("id") == a }) else { return }
            var me = list[i]
            // all of a's relations as its page shows them, so the mirror keeps the others
            var mine = Relations.of(BookCharacter(me), among: list.map(BookCharacter.init)).filter { $0.to != b }
            mine.append(CharRel(to: b, kind: kind, label: label))
            me.set("rel", objects: mine.map(\.raw))
            list[i] = me
            Relations.mirror(&list, a: me)
            bb.raw.set("chars", objects: list)
        }
    }

    @MainActor
    static func drop(_ bookID: String, _ a: String, _ b: String) {
        Library.shared.changeBook(bookID) { bb in
            var list = bb.raw.objs("chars")
            for i in list.indices where list[i].str("id") == a || list[i].str("id") == b {
                let other = list[i].str("id") == a ? b : a
                list[i].set("rel", objects: list[i].objs("rel").filter { $0.str("to") != other })
            }
            bb.raw.set("chars", objects: list)
        }
        Haptics.play("sel")
    }
}

struct RelationAdd: View {
    let bookID: String
    @State var charID: String
    @State var other: String
    @ObservedObject private var lib = Library.shared
    @Environment(\.look) private var L
    @Environment(\.dismiss) private var dismiss
    /// which of the two the faces below are for
    @State private var picking = 0
    @State private var kind: RelKind?
    @State private var label = ""
    @State private var name = ""
    @FocusState private var naming: Bool

    init(bookID: String, charID: String, other: String = "") {
        self.bookID = bookID
        _charID = State(initialValue: charID)
        _other = State(initialValue: other)
        _picking = State(initialValue: charID.isEmpty ? 0 : (other.isEmpty ? 1 : 2))
    }

    private var chars: [BookCharacter] { lib.state.book(bookID)?.chars ?? [] }
    private func who(_ id: String) -> BookCharacter? { chars.first { $0.id == id } }
    private var ready: Bool { !charID.isEmpty && !other.isEmpty && kind != nil && (kind != .other || !label.trimmingCharacters(in: .whitespaces).isEmpty) }

    var body: some View {
        JSheet(title: "علاقة", action: ready ? ("حفظ", save) : nil) {
            HStack(alignment: .top, spacing: 8) {
                face(1, other)
                Text(sentence).font(JFont.body(15, .medium)).foregroundStyle(Color(kind == nil ? L.ink2 : L.primary)).multilineTextAlignment(.center)
                    .frame(maxWidth: .infinity).padding(.top, 22)
                face(0, charID)
            }
            .padding(14)
            .background(RoundedRectangle(cornerRadius: JRadius.card, style: .continuous).fill(Color(L.surface)))
            .overlay(RoundedRectangle(cornerRadius: JRadius.card, style: .continuous).strokeBorder(Color(L.line), lineWidth: 1))
            if picking < 2 { faces } else { kinds }
        }
        .onAppear { if let r = current { kind = r.kind; label = r.label } }
    }

    private var current: CharRel? { who(charID).flatMap { c in Relations.of(c, among: chars).first { $0.to == other } } }

    /// «باي تشينغ أم فنغ جين هوانغ»: the first is the second's
    private var sentence: String {
        guard let k = kind, let o = who(other) else { return other.isEmpty || charID.isEmpty ? "اختر الشخصيتين".tr : "وش تكون له؟".tr }
        if k == .other { return label.isEmpty ? "علاقة أخرى".tr : label }
        return k.word(female: Relations.female(o, hint: nil)).tr
    }

    private func face(_ i: Int, _ id: String) -> some View {
        Button { withAnimation(.easeOut(duration: 0.2)) { picking = i } } label: {
            VStack(spacing: 6) {
                if let c = who(id) { CharNode(c: c, size: 54, ringed: picking == i) } else {
                    VStack(spacing: 4) {
                        Image(systemName: "plus").font(.system(size: 18, weight: .semibold)).foregroundStyle(Color(picking == i ? L.primary : L.ink2)).frame(width: 54, height: 54)
                            .overlay(Circle().strokeBorder(Color(picking == i ? L.primary : L.line), style: StrokeStyle(lineWidth: 1.8, dash: [4, 4])))
                        Text(i == 1 ? "هذا يكون" : "لمن؟").font(JFont.body(12.5)).foregroundStyle(Color(L.ink2))
                    }
                    .frame(width: CharNode.width)
                }
            }
            .contentShape(Rectangle())
        }
        .buttonStyle(.plain)
        .accessibilityIdentifier("rel-face-\(i)")
    }

    // MARK: who

    @ViewBuilder private var faces: some View {
        let taken = picking == 0 ? other : charID
        let q = Words.norm(name)
        let list = chars.filter { $0.id != taken && (q.isEmpty || Words.norm($0.name + " " + $0.alias).contains(q)) }
        HStack(spacing: 8) {
            TextField("ابحث، أو اكتب اسم شخصية جديدة", text: $name).font(JFont.body(16)).focused($naming).jField().accessibilityIdentifier("rel-name")
            if !q.isEmpty && !chars.contains(where: { Words.norm($0.name) == q }) {
                Button("أضفها") { add() }.buttonStyle(JButtonStyle(look: L, primary: true, small: true))
            }
        }
        LazyVGrid(columns: [GridItem(.adaptive(minimum: CharNode.width, maximum: 110), spacing: 6, alignment: .top)], alignment: .leading, spacing: 14) {
            ForEach(list) { c in
                Button { choose(c.id) } label: { CharNode(c: c, size: 48) }.buttonStyle(.plain)
            }
        }
    }

    private func choose(_ id: String) {
        naming = false
        name = ""
        if picking == 0 { charID = id } else { other = id }
        if let r = current { kind = r.kind; label = r.label }
        withAnimation(.easeOut(duration: 0.2)) { picking = charID.isEmpty ? 0 : (other.isEmpty ? 1 : 2) }
        Haptics.play("sel")
    }

    private func add() {
        guard let b = lib.state.book(bookID) else { return }
        var o = NovelLibrary.blankItem(.char, b)
        o.set("name", name.trimmingCharacters(in: .whitespacesAndNewlines))
        let id = o.str("id")
        Library.shared.changeBook(bookID) { bb in bb.raw.set("chars", objects: bb.raw.objs("chars") + [o]) }
        choose(id)
    }

    // MARK: what

    @ViewBuilder private var kinds: some View {
        let o = who(other)
        if let c = o, c.raw.str("gender").isEmpty {
            HStack {
                Text(verbatim: c.name).font(JFont.body(15)).foregroundStyle(Color(L.ink)).lineLimit(1)
                Spacer(minLength: 8)
                JSeg(options: [("m", "ذكر"), ("f", "أنثى")], value: Binding(get: { "" }, set: { g in setGender(c.id, g) })).frame(width: 170)
            }
        }
        let f = Relations.female(o, hint: nil)
        ForEach(Dictionary(grouping: RelKind.allCases, by: { $0.group.0 }).sorted { $0.key < $1.key }, id: \.key) { g in
            VStack(alignment: .leading, spacing: 8) {
                Text(g.value.first?.group.1 ?? "").font(JFont.body(13.5, .semibold)).foregroundStyle(Color(L.ink2))
                Flow(spacing: 8) {
                    ForEach(g.value) { k in
                        JChip(look: L, text: k == .other ? "أكتبها بنفسي" : k.word(female: f), on: kind == k) { kind = k; Haptics.play("sel") }
                    }
                }
            }
        }
        if kind == .other {
            TextField("مثل: خطيبته، رفيق السلاح", text: $label).font(JFont.body(16)).jField()
        }
        if current != nil {
            Button { Relations.drop(bookID, charID, other); dismiss() } label: { Text("احذف العلاقة").frame(maxWidth: .infinity) }.buttonStyle(JButtonStyle(look: L, danger: true))
        }
    }

    private func setGender(_ id: String, _ g: String) {
        Library.shared.changeBook(bookID) { bb in
            var l = bb.raw.objs("chars")
            if let i = l.firstIndex(where: { $0.str("id") == id }) { l[i].set("gender", g) }
            bb.raw.set("chars", objects: l)
        }
    }

    private func save() {
        guard let k = kind else { return }
        Relations.set(bookID, charID, other, k, label: label.trimmingCharacters(in: .whitespaces))
        Haptics.play("success")
        dismiss()
    }
}
