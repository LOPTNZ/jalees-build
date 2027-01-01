import SwiftUI

/// «السجل»: what was read, day by day (his note: «شكله غريب ومب عملي»). It had a line for every chapter opened, so an
/// evening with one novel filled the screen with its name. Now each day is a card for each book read in it: the chapters it
/// covered, how long, and one tap back to where he is; the chapters themselves open under it. Books read on paper, by ear or
/// from a file are here too, from their sessions.
struct HistoryTab: View {
    let look: JLook
    var visit = 0
    @State private var days: [HistoryDay] = []
    @State private var query = ""
    @State private var kind = 0
    @State private var open = Set<String>()
    @State private var asking = false
    /// how many lines of the history are read (more as the end comes near)
    @State private var reach = HistoryDay.page
    @State private var more = false

    var body: some View {
        let shown = days.compactMap { $0.keeping(query: query, kind: kind) }
        VStack(spacing: 0) {
            NovelTabHeader(title: "السجل", look: look, action: days.isEmpty ? nil : ("مسح", { asking = true }))
                .padding(.horizontal, 20).padding(.top, 8)
            ScrollView {
                LazyVStack(alignment: .leading, spacing: 18) {
                    if !days.isEmpty {
                        JSearchField(prompt: "ابحث عن رواية أو كتاب أو فصل", text: $query)
                        if days.contains(where: { $0.has(novels: true) }) && days.contains(where: { $0.has(novels: false) }) {
                            JSeg(options: [(0, "الكل"), (1, "روايات".label), (2, "كتب".label)], value: $kind)
                        }
                    }
                    if shown.isEmpty { empty }
                    ForEach(shown) { d in
                        VStack(alignment: .leading, spacing: 10) {
                            HStack(alignment: .firstTextBaseline, spacing: 8) {
                                JSectionTitle(text: d.name)
                                Spacer(minLength: 0)
                                if d.minutes >= 1 {
                                    Label(Words.fmtMin(d.minutes), systemImage: "clock").labelStyle(.titleAndIcon)
                                        .font(JFont.body(13)).foregroundStyle(Color(look.ink2)).monospacedDigit()
                                }
                            }
                            ForEach(d.items) { it in card(it) }
                        }
                        .onAppear { if more, d.id == shown.last?.id { reach += HistoryDay.page; load() } }
                    }
                }
                .padding(.horizontal, 16).padding(.top, 10).padding(.bottom, 120)
                .readableColumn(720)
            }
            .scrollDismissesKeyboard(.interactively)
        }
        .background(Color(look.bg).ignoresSafeArea())
        .toolbar(.hidden, for: .navigationBar)
        .statusBarBackdrop(Color(look.bg))
        .tint(Color(look.primary))
        .preferredColorScheme(look.dark ? .dark : .light)
        .environment(\.look, look)
        .onAppear(perform: load)
        .onChange(of: visit) { _ in load() }
        .confirmationDialog("وش أمسح من السجل؟", isPresented: $asking, titleVisibility: .visible) {
            Button("سجل اليوم", role: .destructive) { clear(from: Calendar.current.startOfDay(for: Date())) }
            Button("آخر أسبوع", role: .destructive) { clear(from: Date().addingTimeInterval(-7 * 86_400)) }
            Button("السجل كله", role: .destructive) { clear(from: .distantPast) }
            Button("إلغاء", role: .cancel) {}
        } message: { Text("ينمسح من السجل بس. مكانك في كل رواية وجلساتك وإحصائياتك تبقى.") }
    }

    private var empty: some View {
        VStack(spacing: 10) {
            Image(systemName: days.isEmpty ? "clock.arrow.circlepath" : "magnifyingglass").font(.system(size: 34, weight: .light)).foregroundStyle(Color(look.primary))
            Text(days.isEmpty ? "ما فيه شي في السجل بعد" : "ما لقيت شي").font(JFont.body(16, .semibold)).foregroundStyle(Color(look.ink))
            if days.isEmpty {
                Text("كل رواية وكتاب تقرأه يطلع هنا بيومه: وين وصلت، وكم فصل، وكم جلست. وترجع له بضغطة.")
                    .font(JFont.body(13.5)).foregroundStyle(Color(look.ink2)).multilineTextAlignment(.center)
            }
        }
        .frame(maxWidth: .infinity).padding(.vertical, 40).padding(.horizontal, 20)
    }

    // MARK: one book in one day

    private func card(_ it: HistoryItem) -> some View {
        let isOpen = open.contains(it.id)
        return VStack(spacing: 0) {
            Button { resume(it) } label: {
                HStack(alignment: .top, spacing: 14) {
                    cover(it)
                    VStack(alignment: .leading, spacing: 5) {
                        Text(verbatim: it.title).font(JFont.body(16, .semibold)).foregroundStyle(Color(look.ink)).lineLimit(2).multilineTextAlignment(.leading)
                        Text(it.what).font(JFont.body(14)).foregroundStyle(Color(look.ink)).lineLimit(2).multilineTextAlignment(.leading)
                        Text(it.facts).font(JFont.body(12.5)).foregroundStyle(Color(look.ink2)).monospacedDigit()
                    }
                    Spacer(minLength: 0)
                }
                .padding(12)
                .contentShape(Rectangle())
            }
            .buttonStyle(JRowPress())
            .accessibilityIdentifier("history-card")
            .contextMenu {
                Button { resume(it) } label: { Label("كمّل القراءة", systemImage: "book") }
                Button { page(it) } label: { Label(it.novel != 0 ? "صفحة الرواية" : "صفحة الكتاب", systemImage: "info.circle") }
                if it.novel != 0 { Button(role: .destructive) { forget(it) } label: { Label("احذفها من سجل هذا اليوم", systemImage: "trash") } }
            }
            if it.chapters.count > 1 {
                Rectangle().fill(Color(look.line)).frame(height: 1)
                Button {
                    Haptics.play("sel")
                    withAnimation(.spring(response: 0.32, dampingFraction: 0.86)) { if isOpen { open.remove(it.id) } else { open.insert(it.id) } }
                } label: {
                    HStack(spacing: 6) {
                        Text(isOpen ? "أخفِ الفصول" : "فصول هذا اليوم").font(JFont.body(13.5, .medium))
                        Image(systemName: "chevron.down").font(.system(size: 11, weight: .semibold)).rotationEffect(.degrees(isOpen ? 180 : 0))
                    }
                    .foregroundStyle(Color(look.primary)).frame(maxWidth: .infinity, minHeight: 40).contentShape(Rectangle())
                }
                .buttonStyle(JRowPress())
                .accessibilityIdentifier("history-chapters")
                if isOpen { VStack(spacing: 0) { ForEach(it.chapters) { c in line(c, it) } }.transition(.opacity) }
            }
        }
        .background(Color(look.surface))
        .clipShape(RoundedRectangle(cornerRadius: JRadius.card, style: .continuous))
        .overlay(RoundedRectangle(cornerRadius: JRadius.card, style: .continuous).strokeBorder(Color(look.line), lineWidth: 1))
    }

    private func line(_ c: HistoryItem.Chapter, _ it: HistoryItem) -> some View {
        Button { NovelBridge.openReader(novel: it.novel, book: it.book.isEmpty ? nil : it.book, index: nil, chapter: c.id, paragraph: nil) } label: {
            HStack(spacing: 10) {
                Text(c.name).font(JFont.body(14.5)).foregroundStyle(Color(look.ink)).lineLimit(1)
                Spacer(minLength: 8)
                Text((c.secs >= 60 ? Words.fmtMin((c.secs / 60).rounded()) + " · " : "") + HistoryDay.clock(c.at))
                    .font(JFont.body(12.5)).foregroundStyle(Color(look.ink2)).monospacedDigit()
            }
            .padding(.horizontal, 14).frame(minHeight: 44).contentShape(Rectangle())
            .overlay(alignment: .top) { Rectangle().fill(Color(look.line)).frame(height: 1).padding(.leading, 14) }
        }
        .buttonStyle(JRowPress())
    }

    private func cover(_ it: HistoryItem) -> some View {
        Group {
            if let b = Library.shared.state.book(it.book) { BookCover(book: b, radius: 6, marks: false) } else {
                RemoteImage(url: it.coverURL) {
                    ZStack { Color(look.line); Image(systemName: "book.closed").foregroundStyle(Color(look.ink2)) }
                }
            }
        }
        .frame(width: 48, height: 72)
        .clipShape(RoundedRectangle(cornerRadius: 6, style: .continuous))
        .shadow(color: .black.opacity(look.dark ? 0.35 : 0.12), radius: 3, y: 1)
        .accessibilityHidden(true)
    }

    // MARK: what a tap does

    /// Back to where he is in it: the reader at his place, or the book's page for one read outside Jalees.
    private func resume(_ it: HistoryItem) {
        if it.novel != 0 { NovelBridge.openReader(novel: it.novel, book: it.book.isEmpty ? nil : it.book, index: nil, chapter: nil, paragraph: nil) } else { page(it) }
    }

    private func page(_ it: HistoryItem) {
        if it.novel != 0 { NovelBridge.showPage(novel: it.novel, book: Library.shared.state.book(it.book) == nil ? "" : it.book, openIndex: nil) } else { BookLayer.shared.open(it.book) }
    }

    private func forget(_ it: HistoryItem) {
        DB.shared.run("DELETE FROM history WHERE novel=? AND at>=? AND at<?", [it.novel, it.day.timeIntervalSince1970, it.day.addingTimeInterval(86_400).timeIntervalSince1970])
        load()
    }

    private func clear(from d: Date) {
        DB.shared.run("DELETE FROM history WHERE at>=?", [d == .distantPast ? 0 : d.timeIntervalSince1970])
        DB.shared.set("history.cleared", String(Date().timeIntervalSince1970))
        DB.shared.set("history.clearedFrom", String(d == .distantPast ? 0 : d.timeIntervalSince1970))
        Haptics.play("soft")
        load()
    }

    private func load() {
        let r = HistoryDay.read(reach)
        days = r.days
        more = r.more
    }
}

// MARK: - the days

/// A book or novel in one day.
struct HistoryItem: Identifiable, Equatable {
    struct Chapter: Identifiable, Equatable { let id: Int; let num: String; let name: String; var at: Double; var secs: Double; let idx: Int }
    let day: Date
    /// the novel (or EPUB), 0 for a book read outside Jalees or a PDF
    let novel: Int
    let book: String
    let title: String
    var coverURL = ""
    var last: Double
    var minutes: Double
    /// the chapters opened that day, in reading order
    var chapters: [Chapter] = []
    /// a book's own words («24 صفحة»)
    var words = ""
    var id: String { "\(Int(day.timeIntervalSince1970))-\(novel)-\(book)" }

    /// «الفصول 747 إلى 760», «الفصل 747: المزاد»
    var what: String {
        guard let a = chapters.first, let b = chapters.last else { return words }
        if chapters.count == 1 { return a.name }
        if !a.num.isEmpty, !b.num.isEmpty { return "الفصول \(a.num) إلى \(b.num)" }
        return "\(a.name) … \(b.name)"
    }

    /// «14 فصلًا · 1 س 20 د · آخرها 11:24 م»
    var facts: String {
        var p: [String] = []
        if chapters.count > 1 { p.append(Words.cnt(Double(chapters.count), Unit.chapter.forms)) }
        if minutes >= 1 { p.append(Words.fmtMin(minutes)) }
        p.append(HistoryDay.clock(last))
        return p.joined(separator: " · ")
    }
}

struct HistoryDay: Identifiable, Equatable {
    static let page = 600
    let day: Date
    var items: [HistoryItem]
    var id: Date { day }
    var minutes: Double { items.reduce(0) { $0 + $1.minutes } }

    var name: String {
        if Calendar.current.isDateInToday(day) { return "اليوم" }
        if Calendar.current.isDateInYesterday(day) { return "أمس" }
        if Date().timeIntervalSince(day) < 6 * 86_400 { return Self.say("EEEE", day) }
        return Words.date(Millis.ms(day))
    }

    // (made once for each language: the language can change while Jalees is open)
    private static var made: [String: DateFormatter] = [:]
    private static func say(_ format: String, _ d: Date) -> String {
        let k = Lang.locale.identifier + format
        if let f = made[k] { return f.string(from: d) }
        let f = DateFormatter()
        f.locale = Lang.locale
        f.dateFormat = format
        made[k] = f
        return f.string(from: d)
    }
    static func clock(_ t: Double) -> String { say("h:mm a", Date(timeIntervalSince1970: t)) }

    func has(novels: Bool) -> Bool { items.contains { ($0.novel != 0) == novels } }

    /// This day with only what is asked for, or nil.
    func keeping(query: String, kind: Int) -> HistoryDay? {
        let q = Words.norm(query).trimmingCharacters(in: .whitespaces)
        guard !q.isEmpty || kind != 0 else { return self }
        var d = self
        d.items = items.filter { it in
            if kind == 1 && it.novel == 0 || kind == 2 && it.novel != 0 { return false }
            return q.isEmpty || Words.norm(it.title).contains(q) || it.chapters.contains { $0.num == q || Words.norm($0.name).contains(q) }
        }
        return d.items.isEmpty ? nil : d
    }

    /// The last `n` lines of the history (chapters opened in the reader), and the sessions of the books read elsewhere in
    /// the same days, newest day first.
    @MainActor
    static func read(_ n: Int) -> (days: [HistoryDay], more: Bool) {
        let rows = DB.shared.query("""
            SELECT h.novel, h.chapter, h.at, COALESCE(h.secs, 0) AS secs, n.title, n.book, n.cover, c.num, c.title AS ctitle, c.idx
            FROM history h JOIN novels n ON n.id = h.novel JOIN chapters c ON c.id = h.chapter ORDER BY h.at DESC LIMIT ?
            """, [n])
        let st = Library.shared.state, cal = Calendar.current
        var items: [String: HistoryItem] = [:]
        for r in rows {
            let day = cal.startOfDay(for: Date(timeIntervalSince1970: r.dbl("at"))), nid = r.int("novel")
            // the library's own name for it (he may have renamed it)
            let b = st.book(r.str("book"))
            var it = HistoryItem(day: day, novel: nid, book: b?.id ?? "", title: b?.title ?? r.str("title"), coverURL: r.str("cover"), last: r.dbl("at"), minutes: 0)
            if let have = items[it.id] { it = have }
            let cid = r.int("chapter"), secs = r.dbl("secs")
            it.minutes += secs / 60
            if let i = it.chapters.firstIndex(where: { $0.id == cid }) { it.chapters[i].secs += secs } else {
                let num = r.str("num") == "0" ? "" : r.str("num"), t = r.str("ctitle")
                it.chapters.append(.init(id: cid, num: num, name: num.isEmpty ? (t.isEmpty ? "فصل إضافي" : t) : "الفصل \(num)" + (t.isEmpty ? "" : ": \(t)"),
                                         at: r.dbl("at"), secs: secs, idx: r.int("idx")))
            }
            items[it.id] = it
        }
        let more = rows.count == n
        // the books read outside the reader, as far back as the history goes here
        let since = more ? (rows.last?.dbl("at") ?? 0) * 1000 : 0
        let cleared = (Double(DB.shared.get("history.cleared") ?? "") ?? 0) * 1000, clearedFrom = (Double(DB.shared.get("history.clearedFrom") ?? "") ?? 0) * 1000
        for s in st.sessions where s.start >= since && !(s.start < cleared && s.start >= clearedFrom) {
            guard let b = st.book(s.bookId), b.novel == nil else { continue }
            let day = cal.startOfDay(for: Millis.date(s.start)), at = s.start / 1000 + s.minutes * 60
            var it = HistoryItem(day: day, novel: 0, book: b.id, title: b.title, last: at, minutes: 0)
            if let have = items[it.id] { it = have }
            it.minutes += s.minutes
            it.last = max(it.last, at)
            // the units of the day's sessions together, in the book's own words
            let u = st.sessions.filter { $0.bookId == b.id && cal.isDate(Millis.date($0.start), inSameDayAs: day) }.reduce(0) { $0 + $1.units }
            it.words = u > 0 ? (b.unit.time ? "استمعت إلى " + Words.fmtMin(u) : "قرأت " + Words.cnt(u, b.unit.forms)) : b.posLabel
            items[it.id] = it
        }
        for k in items.keys { items[k]?.chapters.sort { $0.idx < $1.idx } }
        let days = Dictionary(grouping: items.values, by: \.day).map { HistoryDay(day: $0.key, items: $0.value.sorted { $0.last > $1.last }) }
        return (days.sorted { $0.day > $1.day }, more)
    }
}
