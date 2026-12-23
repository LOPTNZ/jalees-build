import SwiftUI
import UIKit
import UniformTypeIdentifiers

// The wooden shelf (inventory-1, sections 1.6, 2.7, 5.6): books standing (spine), facing out (cover) or lying in piles.

/// Sizes in centimetres, drawn at 8.2 points a centimetre, like the web app.
enum ShelfSize {
    static let K: CGFloat = 8.2

    static func autoThick(_ b: Book) -> Double {
        if b.unit == .page { return min(7.5, max(1.6, b.sumTotal * 0.0062 + 0.7)) }
        // a web novel: thicker the more chapters it has (40 chapters 1.9 cm, 1,000 about 4 cm, 2,100 and over 6.4 cm)
        if b.unit == .chapter && !b.series && b.sumTotal > 0 { return min(6.4, max(1.8, 1.8 + b.sumTotal * 0.0022)) }
        return min(7.5, max(1.8, 2.6 + Double(b.series ? b.volumes.count : 0) * 0.45))
    }

    /// The same small number for a book on every launch (Swift's own hash changes each launch).
    static func seed(_ id: String) -> UInt32 { id.utf8.reduce(2166136261 as UInt32) { ($0 ^ UInt32($1)) &* 16777619 } }

    static func defH(_ b: Book) -> Double {
        let s = seed(b.id)
        // books differ in height on a real shelf: up to 0.6 cm either way around their size, or 19.6 to 23.1 cm
        guard b.unit == .page else { return 19.6 + Double(s % 36) / 10 }
        let jitter = Double(Int(s % 13) - 6) / 10
        return ((21 + min(2.6, max(-1.6, (b.sumTotal - 300) / 220)) + jitter) * 10).rounded() / 10
    }

    /// height, width, thickness
    static func dims(_ b: Book) -> (h: Double, w: Double, t: Double) {
        let d = b.dims ?? [:]
        let h = d.optNum("h") ?? defH(b)
        let w = d.optNum("w") ?? (b.coverRatio.map { $0 * h } ?? 0.66 * h)
        let t = d.optNum("t") ?? (b.spineRatio.map { $0 * h } ?? autoThick(b))
        return (h, w, t)
    }

    static func width(_ b: Book, _ pose: String) -> CGFloat {
        let d = dims(b)
        switch pose {
        case "face": return CGFloat(d.w) * K
        case "flat": return CGFloat(d.h) * K
        default: return max(18, CGFloat(d.t) * K)
        }
    }
}

/// One place on the shelf.
struct ShelfItem: Hashable {
    var id: String
    var pose: String
    var gap: Double

    init(_ o: JSONObject) { id = o.str("id"); pose = o.str("pose", "spine"); gap = o.num("gap") }
    var json: JSONObject {
        var o: JSONObject = ["id": .string(id), "pose": .string(pose)]
        if gap > 0 { o.set("gap", gap) }
        return o
    }
}

@MainActor
enum ShelfStore {
    static func rows() -> [[ShelfItem]] {
        (Library.shared.state.shelf?["rows"]?.array ?? []).map { r in (r.array ?? []).compactMap { $0.object.map(ShelfItem.init) } }
    }

    static func save(_ rows: [[ShelfItem]]) {
        Library.shared.change { $0.shelf = ["rows": .array(rows.map { .array($0.map { .object($0.json) }) })] }
    }

    /// Books missing from the shelf join the last rows (wrapping at the shelf's width); books gone leave it (ensureShelf).
    static func ensure(width: CGFloat) {
        let st = Library.shared.state
        let old = rows()
        var seen = Set<String>()
        var rows = old.map { r in r.filter { st.book($0.id) != nil && seen.insert($0.id).inserted } }.filter { !$0.isEmpty }
        let missing = st.books.filter { !seen.contains($0.id) }.sorted { $0.added < $1.added }
        if rows.isEmpty { rows = [[]] }
        let avail = min(width, 812) - 64
        func used(_ r: [ShelfItem]) -> CGFloat { r.reduce(0) { a, it in a + (st.book(it.id).map { ShelfSize.width($0, it.pose) } ?? 0) + CGFloat(it.gap) * ShelfSize.K + 2 } }
        for b in missing {
            let w = ShelfSize.width(b, "spine")
            if used(rows[rows.count - 1]) + w > avail && !rows[rows.count - 1].isEmpty { rows.append([]) }
            rows[rows.count - 1].append(ShelfItem(["id": .string(b.id), "pose": .string("spine")]))
        }
        rows = rows.flatMap { fit($0, avail) }
        if rows != old { save(rows) }
    }

    /// A row as wide as the shelf at most: its last places (a pile is one) move to a row of their own under it.
    static func fit(_ r: [ShelfItem], _ avail: CGFloat) -> [[ShelfItem]] {
        func wide(_ r: [ShelfItem]) -> CGFloat { (ShelfEditor.slots(r).last.map { $0.off + $0.w } ?? 0) * ShelfSize.K }
        var head = r, tail: [ShelfItem] = []
        while wide(head) > avail, ShelfEditor.slots(head).count > 1, let last = ShelfEditor.slots(head).last {
            head.removeLast(last.items.count)
            tail.insert(contentsOf: last.items, at: 0)
        }
        return tail.isEmpty ? [head] : [head] + fit(tail, avail)
    }
}

struct ShelfView: View {
    let books: [Book]
    let ns: Namespace.ID
    @ObservedObject private var lib = Library.shared
    @ObservedObject private var editor = ShelfEditor.shared
    @Environment(\.look) private var L

    var body: some View {
        GeometryReader { g in
            ScrollView {
                VStack(alignment: .leading, spacing: 12) {
                    if editor.editing {
                        ShelfEditBar()
                    } else {
                        HStack {
                            Text(Words.cnt(Double(books.count), Words.books)).font(JFont.body(14)).foregroundStyle(Color(L.ink2))
                            Spacer()
                            Button("تعديل الرف") { editor.begin(width: g.size.width) }.font(JFont.body(14.5, .medium)).foregroundStyle(Color(L.primary))
                        }
                    }
                    ShelfBoard(books: editor.editing ? lib.state.books : books, ns: ns, width: g.size.width - 32)
                }
                .padding(.horizontal, 16).padding(.bottom, 110)
            }
            .onAppear { ShelfStore.ensure(width: g.size.width) }
            .onChange(of: lib.state.books.map(\.id)) { _ in ShelfStore.ensure(width: g.size.width) }
        }
    }
}

/// The wood with its rows of books.
struct ShelfBoard: View {
    let books: [Book]
    let ns: Namespace.ID
    let width: CGFloat
    @ObservedObject private var lib = Library.shared
    @ObservedObject private var editor = ShelfEditor.shared
    @Environment(\.look) private var L

    private var theme: (wall: [Color], top: Color, front: [Color], gold: Color?) {
        if lib.state.settings.shelfTheme == "library" {
            return ([Color(hex: "#1f3a33"), Color(hex: "#152923")], Color(hex: "#8a4630"), [Color(hex: "#62301e"), Color(hex: "#3d1c10")], Color(hex: "#c9a24a"))
        }
        return ([Color(hex: "#2e2119"), Color(hex: "#211812")], Color(hex: "#9a6a43"), [Color(hex: "#6f482b"), Color(hex: "#452b19")], nil)
    }

    var body: some View {
        let visible = Set(books.map(\.id))
        let editing = editor.editing
        let rows = editing ? editor.draft : ShelfStore.rows().map { $0.filter { visible.contains($0.id) } }.filter { !$0.isEmpty }
        let lights = lib.state.settings.lights
        VStack(spacing: 0) {
            if lights {
                LinearGradient(colors: [Color(hex: "#ffe2a8"), Color(hex: "#ffc46e").opacity(0)], startPoint: .top, endPoint: .bottom).frame(height: 14)
            }
            if rows.isEmpty && !editing {
                Text("ما فيه كتب تطابق التصفية").font(JFont.body(14)).foregroundStyle(.white.opacity(0.7)).frame(maxWidth: .infinity).padding(30)
            }
            ForEach(rows.indices, id: \.self) { r in
                row(rows[r], r: r, lights: lights)
                    .onDrop(of: [UTType.text], delegate: ShelfRowDrop(row: r, width: width, editor: editor))
            }
            if editing { newRow }
        }
        .padding(.top, 10)
        .background(LinearGradient(colors: theme.wall, startPoint: .top, endPoint: .bottom))
        .clipShape(RoundedRectangle(cornerRadius: 16, style: .continuous))
        .environment(\.layoutDirection, Lang.direction)
        .sheet(item: Binding(get: { editor.picked.map { IDBox(id: $0) } }, set: { editor.picked = $0?.id })) { x in
            ShelfItemSheet(bookID: x.id).presentationDetents([.medium]).environment(\.look, L).environment(\.layoutDirection, Lang.direction)
        }
    }

    private func row(_ items: [ShelfItem], r: Int, lights: Bool) -> some View {
        VStack(spacing: 0) {
            HStack(alignment: .bottom, spacing: 2) {
                if items.isEmpty && editor.editing {
                    Text("صف فارغ، اسحب كتابًا هنا").font(JFont.body(13)).foregroundStyle(.white.opacity(0.6)).frame(maxWidth: .infinity, minHeight: 90)
                }
                ForEach(Array(groups(items).enumerated()), id: \.offset) { _, g in
                    if let h = editor.hint, h.row == r, let at = h.index, at == indexOf(g.first?.id, in: items) {
                        Capsule().fill(Color(L.accent)).frame(width: 4, height: 120)
                    }
                    if g.count > 1 || g.first?.pose == "flat" {
                        pile(g)
                    } else if let it = g.first, let b = lib.state.book(it.id) {
                        standing(b, it)
                    }
                }
                if let h = editor.hint, h.row == r, h.index == items.count, !items.isEmpty {
                    Capsule().fill(Color(L.accent)).frame(width: 4, height: 120)
                }
                Spacer(minLength: 0)
            }
            .padding(.horizontal, 12).padding(.top, 14)
            .overlay(alignment: .bottomLeading) {
                if let h = editor.hint, h.row == r, h.index == nil {
                    Capsule().fill(Color(L.accent)).frame(width: 4, height: 120).padding(.leading, 12 + CGFloat(h.gap ?? 0) * ShelfSize.K)
                        .allowsHitTesting(false)
                }
            }
            .background(alignment: .bottom) {
                if lights { RadialGradient(colors: [Color(hex: "#ffc46e").opacity(0.36), .clear], center: .top, startRadius: 0, endRadius: 140).frame(height: 160) }
            }
            ZStack(alignment: .top) {
                LinearGradient(colors: theme.front, startPoint: .top, endPoint: .bottom)
                theme.top.frame(height: 3)
                if let gold = theme.gold { gold.frame(height: 1).padding(.top, 5) }
            }
            .frame(height: 15)
            .shadow(color: .black.opacity(0.6), radius: 7, y: 10)
        }
    }

    private func indexOf(_ id: String?, in items: [ShelfItem]) -> Int? { id.flatMap { i in items.firstIndex { $0.id == i } } }

    /// «اسحب كتابًا هنا لصف جديد», and a button for an empty row.
    private var newRow: some View {
        HStack {
            Text("اسحب كتابًا هنا لصف جديد").font(JFont.body(13.5)).foregroundStyle(.white.opacity(0.75))
            Spacer()
            Button { editor.addRow() } label: {
                Image(systemName: "plus").foregroundStyle(.white).frame(width: 36, height: 36).background(Circle().fill(Color.white.opacity(0.15)))
            }
            .buttonStyle(.plain).accessibilityLabel("إضافة صف فارغ")
        }
        .padding(14)
        .overlay(RoundedRectangle(cornerRadius: 12).strokeBorder(style: StrokeStyle(lineWidth: 1.5, dash: [6, 5])).foregroundStyle(.white.opacity(0.35)))
        .padding(12)
        .onDrop(of: [UTType.text], isTargeted: nil) { providers in
            guard let p = providers.first else { return false }
            p.loadObject(ofClass: NSString.self) { obj, _ in
                guard let s = obj as? String else { return }
                Task { @MainActor in ShelfEditor.shared.move(s.split(separator: ",").map(String.init), toRow: ShelfEditor.shared.draft.count, index: nil, gap: nil) }
            }
            return true
        }
    }

    /// Consecutive flat books form one pile.
    private func groups(_ items: [ShelfItem]) -> [[ShelfItem]] {
        var out: [[ShelfItem]] = []
        for it in items {
            if it.pose == "flat", let last = out.last, last.first?.pose == "flat", it.gap == 0 { out[out.count - 1].append(it) } else { out.append([it]) }
        }
        return out
    }

    private func standing(_ b: Book, _ it: ShelfItem) -> some View {
        let d = ShelfSize.dims(b)
        return Button { if editor.editing { editor.picked = b.id } else { OpenBook.open(b) } } label: {
            Group {
                if it.pose == "face" {
                    BookCover(book: b, radius: 3, marks: false).frame(width: CGFloat(d.w) * ShelfSize.K, height: CGFloat(d.h) * ShelfSize.K)
                } else {
                    Spine(book: b, width: ShelfSize.width(b, "spine"), height: CGFloat(d.h) * ShelfSize.K)
                }
            }
            .overlay(alignment: .top) { badge(b) }
            .coverSpot(b.id)
        }
        .buttonStyle(.plain)
        .onDrag { editor.dragIDs = [b.id]; return NSItemProvider(object: b.id as NSString) }
        .padding(.leading, CGFloat(it.gap) * ShelfSize.K)
        .accessibilityLabel(b.title)
        .accessibilityIdentifier("shelf-book-" + b.id)
    }

    private func pile(_ g: [ShelfItem]) -> some View {
        VStack(spacing: 1) {
            ForEach(g, id: \.self) { it in
                if let b = lib.state.book(it.id) {
                    let d = ShelfSize.dims(b)
                    Button { if editor.editing { editor.picked = b.id } else { OpenBook.open(b) } } label: {
                        FlatSpine(book: b, width: CGFloat(d.h) * ShelfSize.K, height: max(12, CGFloat(d.t) * ShelfSize.K))
                    }
                    .buttonStyle(.plain)
                    .onDrag { editor.dragIDs = [b.id]; return NSItemProvider(object: b.id as NSString) }
                    .accessibilityLabel(b.title)
                    .accessibilityIdentifier("shelf-book-" + b.id)
                }
            }
        }
        .overlay(alignment: .topLeading) {
            if editor.editing && g.count > 1 {
                // the grip moves the whole pile
                Image(systemName: "arrow.up.and.down.and.arrow.left.and.right").font(.system(size: 11, weight: .bold)).foregroundStyle(.white)
                    .frame(width: 26, height: 26).background(Circle().fill(Color(L.accent))).offset(x: -8, y: -12)
                    .onDrag { editor.dragIDs = g.map(\.id); return NSItemProvider(object: g.map(\.id).joined(separator: ",") as NSString) }
                    .accessibilityLabel("نقل المجموعة")
            }
        }
        .padding(.leading, CGFloat(g.first?.gap ?? 0) * ShelfSize.K)
    }

    @ViewBuilder private func badge(_ b: Book) -> some View {
        if lib.state.settings.show.bool("shelfBadge"), b.format == .audio || b.format == .ebook {
            Image(systemName: b.format == .audio ? "headphones" : "ipad").font(.system(size: 9, weight: .bold)).foregroundStyle(.white)
                .frame(width: 16, height: 16).background(Circle().fill(Color.black.opacity(0.6))).padding(.top, 4)
        }
    }
}

/// A book standing: its spine picture, or one drawn in its colour with its title (and author when there is room).
struct Spine: View {
    let book: Book
    let width: CGFloat
    let height: CGFloat
    private var lib: Library { Library.shared }

    var body: some View {
        let c = UIColor.hslParts(book.hslString) ?? .darkGray
        ZStack {
            if let img = lib.image(book.spine) {
                Image(uiImage: img).resizable().scaledToFill()
            } else {
                LinearGradient(colors: [Color(c).opacity(0.8), Color(c), Color(c).opacity(0.75)], startPoint: .leading, endPoint: .trailing)
                VStack(spacing: 0) {
                    rule
                    Spacer(minLength: 0)
                    rule
                }
                .padding(.vertical, 10)
                label
                .foregroundStyle(.white)
                .frame(width: height - 34, height: max(10, width - 6))
                .rotationEffect(.degrees(lib.state.settings.spineUp ? -90 : 90))
            }
        }
        .frame(width: width, height: height)
        .clipShape(RoundedRectangle(cornerRadius: 2, style: .continuous))
        .shadow(color: .black.opacity(0.35), radius: 1, x: -1)
    }

    /// The spine's words: the title with its author when there is room, the title alone, or the title on two lines and
    /// smaller, ending in «…» (it was cut wherever the spine ended: «Soul Land: Koi Fish Martial Soul, Luck-»).
    @ViewBuilder private var label: some View {
        let size = min(14, max(9.5, width * 0.42))
        let one = Text(verbatim: book.title).font(JFont.display(size, .semibold)).lineLimit(1).fixedSize()
        let wrapped = Text(verbatim: book.title).font(JFont.display(size, .semibold))
            .lineLimit(width >= 34 ? 2 : 1).minimumScaleFactor(0.7).truncationMode(.tail).multilineTextAlignment(.center)
        if height > 160, !book.author.isEmpty {
            ViewThatFits {
                HStack(spacing: 6) {
                    Text(verbatim: book.title).font(JFont.display(size, .semibold))
                    Text(verbatim: book.author).font(JFont.body(min(10, max(7.5, width * 0.3)))).opacity(0.8)
                }
                .lineLimit(1).fixedSize()
                one
                wrapped
            }
        } else {
            ViewThatFits { one; wrapped }
        }
    }

    private var rule: some View {
        VStack(spacing: 2) {
            Rectangle().fill(Color(red: 232 / 255, green: 200 / 255, blue: 120 / 255).opacity(0.75)).frame(height: 1)
            Rectangle().fill(Color(red: 232 / 255, green: 200 / 255, blue: 120 / 255).opacity(0.75)).frame(height: 1)
        }
    }
}

/// A book lying flat in a pile.
struct FlatSpine: View {
    let book: Book
    let width: CGFloat
    let height: CGFloat
    private var lib: Library { Library.shared }

    var body: some View {
        let c = UIColor.hslParts(book.hslString) ?? .darkGray
        ZStack {
            if let img = lib.image(book.spine) {
                Image(uiImage: img).resizable().scaledToFill().frame(width: height, height: width).rotationEffect(.degrees(90))
            } else {
                LinearGradient(colors: [Color(c).opacity(0.8), Color(c)], startPoint: .top, endPoint: .bottom)
                Text(verbatim: book.title).font(JFont.display(min(12, max(8, height * 0.55)), .semibold)).foregroundStyle(.white).lineLimit(1).padding(.horizontal, 8)
            }
        }
        .frame(width: width, height: height)
        .clipShape(RoundedRectangle(cornerRadius: 2, style: .continuous))
    }
}
