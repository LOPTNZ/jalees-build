import SwiftUI

/// What came of one novel in one day.
struct UpdateItem: Identifiable, Equatable {
    struct Chapter: Identifiable, Equatable { let id: Int, num: String, name: String, idx: Int; var read: Bool, saved: Bool }
    let day: Date
    let novel: Int
    let book: String, title: String, cover: String
    /// in reading order
    var chapters: [Chapter] = []
    /// how far he is: the last chapter read to its end, or the one he is in (its place in the list); -1: not begun
    var at = -1
    var atName = ""
    var id: String { "\(day.timeIntervalSince1970)-\(novel)" }

    var left: [Chapter] { chapters.filter { !$0.read } }
    /// he has read up to these: the first of them not read yet is what a tap opens. Behind them, a tap goes on from his place
    /// (the newest chapter opened by a tap would tell him what he has not reached).
    var next: Chapter? { chapters.first.map { $0.idx <= at + 1 } == true ? left.first : nil }

    /// «الفصل 690», «12 فصلًا جديدًا · من 690 إلى 701»
    var what: String {
        if chapters.count == 1 { return chapters[0].name.tr }
        let n = Words.cnt(chapters.count, ["فصل جديد", "فصلان جديدان", "فصول جديدة", "فصلًا جديدًا"])
        guard let a = chapters.first?.num, let b = chapters.last?.num, !a.isEmpty, !b.isEmpty else { return n }
        return n + " · " + "من {}".with(a) + " " + "إلى {}".with(b)
    }
    var facts: String {
        var out: [String] = []
        if left.isEmpty { out.append("مقروءة".tr) } else if left.count < chapters.count { out.append("باقي {}".with(Words.cnt(left.count, Unit.chapter.forms))) }
        let s = chapters.filter(\.saved).count
        if s == chapters.count { out.append("محمّلة".tr) } else if s > 0 { out.append("{} محمّلة".with("\(s)")) }
        return out.joined(separator: " · ")
    }

    static func read(limit: Int) -> [UpdateItem] {
        let rows = DB.shared.query("""
        SELECT c.id, c.novel, c.idx, c.num, c.title AS ctitle, c.read, c.found, n.title, n.book, n.cover, n.cur_chapter AS cur,
               (SELECT 1 FROM texts t WHERE t.chapter = c.id) AS saved
        FROM chapters c JOIN novels n ON n.id = c.novel
        WHERE c.found IS NOT NULL AND n.book IS NOT NULL AND n.book != '' ORDER BY c.found DESC, c.idx DESC LIMIT ?
        """, [limit])
        var out: [UpdateItem] = [], place: [String: Int] = [:], at: [Int: (Int, String)] = [:]
        for r in rows {
            let day = Calendar.current.startOfDay(for: Date(timeIntervalSince1970: r.dbl("found"))), n = r.int("novel")
            let key = "\(day.timeIntervalSince1970)-\(n)", num = r.str("num") == "0" ? "" : r.str("num"), t = r.str("ctitle")
            if place[key] == nil {
                if at[n] == nil {
                    let x = DB.shared.query("SELECT MAX(c.idx) AS i FROM chapters c WHERE c.novel=? AND (c.read=1 OR c.id=?)", [n, r.int("cur")]).first
                    let c = DB.shared.query("SELECT idx, num, title FROM chapters WHERE id=?", [r.int("cur")]).first
                    at[n] = (x?["i"] is NSNull || x?["i"] == nil ? -1 : x!.int("i"), c.map { $0.str("num").isEmpty ? $0.str("title") : $0.str("num") } ?? "")
                }
                place[key] = out.count
                out.append(UpdateItem(day: day, novel: n, book: r.str("book"), title: r.str("title"), cover: r.str("cover"), at: at[n]?.0 ?? -1, atName: at[n]?.1 ?? ""))
            }
            out[place[key]!].chapters.insert(.init(id: r.int("id"), num: num, name: num.isEmpty ? t : "الفصل \(num)" + (t.isEmpty ? "" : ": \(t)"),
                                                   idx: r.int("idx"), read: r.int("read") != 0, saved: r.int("saved") != 0), at: 0)
        }
        return out
    }
}

/// «التحديثات»: the chapters that came after a novel was added, as the history's page shows what was read (2.7): each day a
/// card for each novel, its cover and how many came, one tap to read the first of them; the chapters open under it.
struct UpdatesTab: View {
    let look: JLook
    var visit = 0
    @State private var items: [UpdateItem] = []
    @State private var open = Set<String>()
    @State private var checking = false
    @State private var status = ""
    /// «المحمّلة»: only what is on the phone already (to read without a connection)
    @State private var onlySaved = false
    @State private var reach = 400

    private struct Day: Identifiable { let day: Date; var items: [UpdateItem]; var id: Double { day.timeIntervalSince1970 } }

    var body: some View {
        let shown = days
        VStack(spacing: 0) {
            NovelTabHeader(title: "التحديثات", look: look).padding(.horizontal, 20).padding(.top, 8)
            ScrollView {
                LazyVStack(alignment: .leading, spacing: 18) {
                    HStack(spacing: 10) {
                        if checking { ProgressView().controlSize(.small) }
                        Text(checking ? status : lastCheck).font(JFont.body(14)).foregroundStyle(Color(look.ink2)).lineLimit(1)
                        Spacer(minLength: 8)
                        Button { Task { await check() } } label: { Label("افحص الحين", systemImage: "arrow.clockwise").font(JFont.body(14, .medium)) }
                            .disabled(checking).foregroundStyle(Color(checking ? look.ink2 : look.primary)).frame(minHeight: 44)
                    }
                    if items.contains(where: { $0.chapters.contains(where: \.saved) }) {
                        JSeg(options: [(false, "الكل"), (true, "المحمّلة")], value: $onlySaved)
                    }
                    if shown.isEmpty && !checking { empty }
                    ForEach(shown) { d in
                        VStack(alignment: .leading, spacing: 10) {
                            HStack(alignment: .firstTextBaseline, spacing: 8) {
                                JSectionTitle(text: name(d.day))
                                Spacer(minLength: 0)
                                Text(Words.cnt(d.items.reduce(0) { $0 + $1.chapters.count }, Unit.chapter.forms)).font(JFont.body(13)).foregroundStyle(Color(look.ink2)).monospacedDigit()
                            }
                            ForEach(d.items) { card($0) }
                        }
                        .onAppear { if d.id == shown.last?.id, items.reduce(0, { $0 + $1.chapters.count }) >= reach { reach += 400; load() } }
                    }
                }
                .padding(.horizontal, 16).padding(.top, 6).padding(.bottom, 120)
                .readableColumn(720)
            }
            .refreshable { await check() }
        }
        .background(Color(look.bg).ignoresSafeArea())
        .toolbar(.hidden, for: .navigationBar)
        .statusBarBackdrop(Color(look.bg))
        .tint(Color(look.primary))
        .preferredColorScheme(look.dark ? .dark : .light)
        .environment(\.look, look)
        .onAppear(perform: arrive)
        .onChange(of: visit) { _ in arrive() }
    }

    private var days: [Day] {
        var out: [Day] = []
        for var it in items {
            if onlySaved { it.chapters = it.chapters.filter(\.saved); if it.chapters.isEmpty { continue } }
            if out.last?.day == it.day { out[out.count - 1].items.append(it) } else { out.append(Day(day: it.day, items: [it])) }
        }
        return out
    }

    private var empty: some View {
        VStack(spacing: 10) {
            Image(systemName: "bell").font(.system(size: 34, weight: .light)).foregroundStyle(Color(look.primary))
            Text("ما فيه جديد بعد").font(JFont.body(16, .semibold)).foregroundStyle(Color(look.ink))
            Text("لما ينزل فصل جديد في أي رواية في مكتبتك يطلع هنا. اسحب الصفحة لتحت عشان تفحص.")
                .font(JFont.body(13.5)).foregroundStyle(Color(look.ink2)).multilineTextAlignment(.center)
        }
        .frame(maxWidth: .infinity).padding(.vertical, 40).padding(.horizontal, 20)
    }

    // MARK: one novel in one day

    private func card(_ it: UpdateItem) -> some View {
        let isOpen = open.contains(it.id), done = it.left.isEmpty
        return VStack(spacing: 0) {
            Button { go(it) } label: {
                HStack(alignment: .top, spacing: 14) {
                    cover(it).opacity(done ? 0.6 : 1)
                    VStack(alignment: .leading, spacing: 5) {
                        Text(verbatim: it.title).font(JFont.body(16, .semibold)).foregroundStyle(Color(done ? look.ink2 : look.ink)).lineLimit(2).multilineTextAlignment(.leading)
                        Text(it.what).font(JFont.body(14)).foregroundStyle(Color(done ? look.ink2 : look.ink)).lineLimit(2).multilineTextAlignment(.leading)
                        if !it.facts.isEmpty { Text(it.facts).font(JFont.body(12.5)).foregroundStyle(Color(look.ink2)).monospacedDigit() }
                    }
                    Spacer(minLength: 0)
                    if !done { Circle().fill(Color(look.primary)).frame(width: 8, height: 8).padding(.top, 7).accessibilityLabel("غير مقروء") }
                }
                .padding(12)
                .contentShape(Rectangle())
            }
            .buttonStyle(JRowPress())
            .accessibilityIdentifier("update-card")
            .contextMenu {
                Button { page(it) } label: { Label("صفحة الرواية", systemImage: "info.circle") }
                Button { mark(it, read: !done) } label: { Label(done ? "علّمها غير مقروءة" : "علّمها مقروءة", systemImage: done ? "circle" : "checkmark.circle") }
            }
            // (one chapter, read and on the phone: nothing to offer, so no line over nothing)
            if !done || it.chapters.count > 1 || it.chapters.contains(where: { !$0.saved }) { Rectangle().fill(Color(look.line)).frame(height: 1) }
            HStack(spacing: 0) {
                // what a tap on the card opens, in words
                if !done { foot(it.next.map { "اقرأ الفصل {}".with($0.num.isEmpty ? "" : $0.num) } ?? (it.at < 0 ? "ابدأ القراءة".tr : "كمّل من {}".with(it.atName)), "book") { go(it) } }
                if it.chapters.contains(where: { !$0.saved }) {
                    foot("حمّلها".tr, "arrow.down.circle") { Downloads.shared.add(it.chapters.filter { !$0.saved }.map(\.id)); Haptics.play("soft"); ToastCenter.shared.show("تنزل الحين") }
                }
                if it.chapters.count > 1 {
                    foot("الفصول".tr, "chevron.down", turned: isOpen) {
                        Haptics.play("sel")
                        withAnimation(.spring(response: 0.32, dampingFraction: 0.86)) { if isOpen { open.remove(it.id) } else { open.insert(it.id) } }
                    }
                    .accessibilityIdentifier("update-chapters")
                }
            }
            if isOpen { VStack(spacing: 0) { ForEach(it.chapters) { line($0, it) } }.transition(.opacity) }
        }
        .background(Color(look.surface))
        .clipShape(RoundedRectangle(cornerRadius: JRadius.card, style: .continuous))
        .overlay(RoundedRectangle(cornerRadius: JRadius.card, style: .continuous).strokeBorder(Color(look.line), lineWidth: 1))
    }

    private func foot(_ t: String, _ icon: String, turned: Bool = false, _ run: @escaping () -> Void) -> some View {
        Button(action: run) {
            HStack(spacing: 6) {
                Image(systemName: icon).font(.system(size: 12, weight: .semibold)).rotationEffect(.degrees(turned ? 180 : 0))
                Text(verbatim: t).font(JFont.body(13.5, .medium)).lineLimit(1).minimumScaleFactor(0.85)
            }
            .foregroundStyle(Color(look.primary)).frame(maxWidth: .infinity, minHeight: 42).contentShape(Rectangle())
        }
        .buttonStyle(JRowPress())
    }

    private func line(_ c: UpdateItem.Chapter, _ it: UpdateItem) -> some View {
        Button { NovelBridge.openReader(novel: it.novel, book: it.book, index: nil, chapter: c.id, paragraph: nil) } label: {
            HStack(spacing: 10) {
                Circle().fill(Color(look.primary)).frame(width: 6, height: 6).opacity(c.read ? 0 : 1)
                Text(c.name).font(JFont.body(14.5)).foregroundStyle(Color(c.read ? look.ink2 : look.ink)).lineLimit(1)
                Spacer(minLength: 8)
                if c.saved { Image(systemName: "arrow.down.circle.fill").font(.system(size: 13)).foregroundStyle(Color(look.ink2)).accessibilityLabel("محمّل") }
            }
            .padding(.horizontal, 14).frame(minHeight: 44).contentShape(Rectangle())
            .overlay(alignment: .top) { Rectangle().fill(Color(look.line)).frame(height: 1).padding(.leading, 14) }
        }
        .buttonStyle(JRowPress())
        .contextMenu {
            Button { set([c.id], read: !c.read, it.novel) } label: { Label(c.read ? "غير مقروء" : "مقروء", systemImage: c.read ? "circle" : "checkmark.circle") }
            if !c.saved { Button { Downloads.shared.add([c.id]) } label: { Label("حمّل", systemImage: "arrow.down.circle") } }
        }
    }

    private func cover(_ it: UpdateItem) -> some View {
        Group {
            if let b = Library.shared.state.book(it.book) { BookCover(book: b, radius: 6, marks: false) } else {
                RemoteImage(url: it.cover) { ZStack { Color(look.line); Image(systemName: "book.closed").foregroundStyle(Color(look.ink2)) } }
            }
        }
        .frame(width: 48, height: 72)
        .clipShape(RoundedRectangle(cornerRadius: 6, style: .continuous))
        .shadow(color: .black.opacity(look.dark ? 0.35 : 0.12), radius: 3, y: 1)
        .accessibilityHidden(true)
    }

    private func name(_ d: Date) -> String { HistoryDay(day: d, items: []).name }

    // MARK: what a tap does

    private func go(_ it: UpdateItem) { NovelBridge.openReader(novel: it.novel, book: it.book, index: nil, chapter: it.next?.id, paragraph: nil) }
    private func page(_ it: UpdateItem) { NovelBridge.showPage(novel: it.novel, book: Library.shared.state.book(it.book) == nil ? "" : it.book, openIndex: nil) }
    private func mark(_ it: UpdateItem, read: Bool) { set(it.chapters.map(\.id), read: read, it.novel) }
    private func set(_ ids: [Int], read: Bool, _ novel: Int) {
        DB.shared.transaction { for i in ids { DB.shared.run("UPDATE chapters SET read=? WHERE id=?", [read ? 1 : 0, i]) } }
        NovelBridge.sync(novel)
        Haptics.play("sel")
        load()
    }

    /// shown (first time or again): the list in place, marked seen, a check if the last is over an hour old
    private func arrive() {
        load()
        NewChapters.seen()
        let last = Double(DB.shared.get("updates.checked") ?? "") ?? 0
        if Date().timeIntervalSince1970 - last > 3600 { Task { await check() } }
    }

    private func load() { items = UpdateItem.read(limit: reach) }

    private var lastCheck: String {
        guard let t = Double(DB.shared.get("updates.checked") ?? ""), t > 0 else { return "ما فحصت بعد" }
        // a check this very minute said «خلال 0 ثانية» (in 0 seconds) and, in English, «Last checked1 second ago»: QA #10, #60
        let now = Date(), at = Date(timeIntervalSince1970: min(t, now.timeIntervalSince1970))
        if now.timeIntervalSince(at) < 60 { return "آخر فحص: " + "قبل لحظات".tr }
        let f = RelativeDateTimeFormatter()
        f.locale = Lang.locale
        f.unitsStyle = .full
        return "آخر فحص: " + f.localizedString(for: at, relativeTo: now)
    }

    private func check() async {
        guard !checking else { return }
        checking = true
        status = "أفحص رواياتك"
        let k = await Novels.shared.checkAll { s in status = s }
        checking = false
        load()
        NewChapters.afterCheck()
        NewChapters.seen()
        if k > 0 { Haptics.play("soft") }
    }
}
