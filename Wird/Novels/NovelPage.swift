import SwiftUI
import UIKit

/// The novel's page: the same layout and look as a book's page in Jalees (cover, status, progress, notes, sessions),
/// with its chapters and highlights. It is a page in the open tab; the book's own data comes from the library.
@MainActor
final class NovelPageModel: ObservableObject {
    @Published var look: JLook
    @Published var novel: Novel
    @Published var chapters: [ChapterRow] = []
    @Published var book: [String: Any] = [:]
    @Published var filter = "all"
    @Published var newestFirst = false
    @Published var selecting = false
    @Published var selA: Int?
    @Published var selB: Int?
    @Published var note: String?
    @Published var checking = false
    @Published var hideNext: Bool { didSet { DB.shared.set("nv.hideNext", hideNext ? "1" : nil) } }
    @Published var markColor = ""
    @Published var allMarks = false
    @Published var namingColors = false
    @Published var rules = false
    /// backup sources (other sites' pages of this novel) and their names
    @Published var mirrors: [Novels.Mirror] = []
    @Published var mirrorBusy: String?
    /// volumes folded away in the chapter list (all but the one being read, at first)
    @Published var folded: Set<String> = []
    private var foldedOnce = false
    /// each chapter's volume as the list shows it, and how many chapters each volume has
    private(set) var dvol: [Int: String] = [:]
    private(set) var volumeCounts: [String: Int] = [:]

    /// A chapter or two with another volume's name (or none, or a general «الفصول») between chapters of one volume
    /// belong to that volume in the list, so it is not split into two with the same heading.
    static func displayVolumes(_ chs: [ChapterRow]) -> [String] {
        var v = chs.map(\.volume)
        var runs: [(start: Int, end: Int, name: String)] = []
        for i in v.indices {
            if let last = runs.last, last.name == v[i] { runs[runs.count - 1].end = i } else { runs.append((i, i, v[i])) }
        }
        if runs.count >= 3 {
            for r in 1..<(runs.count - 1) {
                let prev = runs[r - 1], next = runs[r + 1], cur = runs[r]
                if prev.name == next.name, !prev.name.isEmpty, cur.end - cur.start < 3 {
                    for i in cur.start...cur.end { v[i] = prev.name }
                }
            }
        }
        return v
    }

    private func groupVolumes() {
        let v = Self.displayVolumes(chapters)
        var d: [Int: String] = [:], counts: [String: Int] = [:]
        for (c, name) in zip(chapters, v) { d[c.id] = name; counts[name, default: 0] += 1 }
        dvol = d
        volumeCounts = counts
        shownCache = nil
    }

    func volume(_ c: ChapterRow) -> String { dvol[c.id] ?? c.volume }
    private var shownCache: (key: String, list: [ChapterRow])?

    func toggleVolume(_ v: String) {
        if folded.contains(v) { folded.remove(v) } else { folded.insert(v) }
    }
    let bookID: String
    var close: () -> Void = {}

    init(novel: Novel, book: String, look: JLook) {
        self.novel = novel
        self.bookID = book
        self.look = look
        hideNext = DB.shared.get("nv.hideNext") == "1"
        reload()
        watcher = NotificationCenter.default.addObserver(forName: .novelPageReload, object: nil, queue: .main) { [weak self] _ in
            Task { @MainActor in self?.reload() }
        }
        coverIfMissing()
    }

    /// A novel in the library without a picture (its site refused the plain download it used to get): fetched again.
    private func coverIfMissing() {
        let site = novel.cover, id = bookID
        guard !id.isEmpty, !site.isEmpty, Library.shared.state.book(id)?.cover == nil else { return }
        Task { @MainActor [weak self] in
            guard let d = await RemoteImages.data(site), let img = await Library.decoded(d, max: 1200), Library.shared.state.book(id)?.cover == nil else { return }
            NovelLibrary.setCover(id, img)
            self?.reload()
        }
    }

    private var watcher: NSObjectProtocol?
    deinit { if let w = watcher { NotificationCenter.default.removeObserver(w) } }

    func reload() {
        if let n = Novels.shared.novel(novel.id) { novel = n }
        chapters = Novels.shared.chapters(novel.id)
        groupVolumes()
        if !foldedOnce {
            foldedOnce = true
            let vols = Set(chapters.map { volume($0) }.filter { !$0.isEmpty })
            let here = currentIndex.map { volume(chapters[$0]) } ?? chapters.first.map { volume($0) } ?? ""
            if vols.count > 1 { folded = vols.subtracting([here]) }
        }
        book = NovelLibrary.book(bookID) ?? [:]
        let l = Appearance.shared.look
        if look != l { look = l }
    }

    // book fields
    func s(_ k: String) -> String { book[k] as? String ?? "" }
    var status: String { s("status").isEmpty ? "want" : s("status") }
    var marks: [[String: Any]] { book["marks"] as? [[String: Any]] ?? [] }
    var labels: [[String: Any]] { book["labels"] as? [[String: Any]] ?? [] }
    func label(_ c: String) -> (name: String, hex: String) {
        let l = labels.first { ($0["c"] as? String) == c }
        return ((l?["name"] as? String) ?? "", (l?["hex"] as? String) ?? "#f5c84c")
    }

    var currentIndex: Int? { chapters.firstIndex { $0.id == novel.curChapter } }
    /// an EPUB book rather than a web novel
    /// EPUB books and archives imported from the tool: no site to check or comment on
    var isBook: Bool { novel.source == "epub" || novel.source == "archive" }
    /// an EPUB you added: every part is on the phone, nothing to download or export
    var isEpub: Bool { novel.source == "epub" }
    /// the book's parts: chapters, or sections (an EPUB set so on its edit page, 2.5.1)
    var unit: Unit { isBook ? (Library.shared.state.book(bookID)?.unit ?? .chapter) : .chapter }
    var unitsTitle: String { unit == .section || (isBook && unit == .page) ? "الأقسام" : "الفصول" }
    /// a row's name: a section with no title of its own is «القسم n» or «الفصل n», as the book is counted
    func rowName(_ c: ChapterRow) -> String? {
        guard isBook, c.title.hasPrefix("القسم "), Int(c.title.dropFirst(6)) != nil else { return nil }
        return (unit == .chapter ? "الفصل " : "القسم ") + String(c.title.dropFirst(6))
    }
    /// what the chapters are searched by (a number goes to that chapter, words look in the titles)
    @Published var query = ""
    var readCount: Int { chapters.filter(\.read).count }
    var markedChapters: Set<Int> { Set(marks.compactMap { NovelBridge.num($0["ch"]) }) }

    var shown: [ChapterRow] {
        let key = "\(chapters.count)|\(chapters.last?.id ?? 0)|\(filter)|\(newestFirst)|\(marks.count)|\(chapters.filter(\.read).count)|\(chapters.filter(\.saved).count)|\(query)"
        if let c = shownCache, c.key == key { return c.list }
        let mk = markedChapters
        var list = chapters
        switch filter {
        case "unread": list = list.filter { !$0.read }
        case "saved": list = list.filter(\.saved)
        case "marked": list = list.filter { mk.contains($0.id) }
        default: break
        }
        let q = Words.norm(query)
        if !q.isEmpty { list = list.filter { String($0.idx + 1) == q || $0.matches(q) } }
        let out = newestFirst ? Array(list.reversed()) : list
        shownCache = (key, out)
        return out
    }

    var picked: ClosedRange<Int>? {
        guard let a = selA else { return nil }
        let b = selB ?? a
        return min(a, b)...max(a, b)
    }

    /// as a book's page: finishing opens the finish sheet, a lost rating can be undone (Flows.setStatus)
    func setStatus(_ st: String) {
        guard !bookID.isEmpty else { return }
        Flows.setStatus(bookID, st)
        reload()
    }

    func read(_ idx: Int?) {
        // a novel only looked at is read without joining the library (his order, 2.5.1: adding is his action only); it goes
        // to History, and keeping something from it in its notebook asks to add it first (ReaderViewController.askToAdd)
        NovelBridge.openReader(novel: novel.id, book: bookID.isEmpty ? nil : bookID, index: idx, chapter: nil, paragraph: nil)
    }

    /// «أضف لمكتبتك» on a novel only being looked at.
    func addToLibrary() {
        let n = novel.id, title = novel.title
        Task { @MainActor in
            let b = await NovelBridge.adopt(novel: n)
            Haptics.play("success")
            ToastCenter.shared.show("انضافت «\(title)» لمكتبتك")
            BookLayer.shared.replace(.novel(n, b))
        }
    }

    /// the notebook list of a kind, over the page (it doesn't leave for the notebook tab)
    @Published var list: String?

    func loadMirrors() { mirrors = Novels.shared.mirrors(novel.id) }

    func addMirror(_ url: String) {
        let u = url.trimmingCharacters(in: .whitespacesAndNewlines)
        guard !u.isEmpty else { return }
        mirrorBusy = "أقرأ المصدر"
        Task {
            do {
                let name = try await Novels.shared.addMirror(novel, url: u) { s in self.mirrorBusy = s }
                note = "انضاف «\(name)» مصدر احتياطي. لو فصل ما انفتح من الأساسي، أجيبه منه."
            } catch { note = error.localizedDescription }
            mirrorBusy = nil
            loadMirrors()
        }
    }

    func move(_ url: String) {
        let u = url.trimmingCharacters(in: .whitespacesAndNewlines)
        guard !u.isEmpty else { return }
        mirrorBusy = "أنقل الرواية"
        Task {
            do {
                try await Novels.shared.move(novel, to: u) { s in self.mirrorBusy = s }
                if let n = Novels.shared.novel(novel.id) { novel = n }
                NovelBridge.sync(novel.id)
                note = "انتقلت الرواية. اللي قريته وحمّلته وظللته باقي، والموقع القديم صار مصدر احتياطي."
            } catch { note = error.localizedDescription }
            mirrorBusy = nil
            loadMirrors()
            reload()
        }
    }

    func check() {
        guard !checking else { return }
        checking = true
        Task {
            do {
                let f = try await Novels.shared.refresh(novel)
                note = f == 0 ? "ما فيه فصول جديدة" : (f == 1 ? "وصل فصل جديد" : "وصل الجديد: {}".with(Words.cnt(f, Unit.chapter.forms)))
                NovelBridge.sync(novel.id)
                NewChapters.afterCheck()
            } catch {
                note = error.localizedDescription
            }
            checking = false
            reload()
        }
    }

    func act(_ what: String, _ ids: [Int]) {
        guard !ids.isEmpty else { return }
        switch what {
        case "download":
            Downloads.shared.add(ids)
            note = ids.count == 1 ? "الفصل في قائمة التحميل" : "{} في قائمة التحميل".with(Words.cnt(ids.count, Unit.chapter.forms))
        case "undownload": Novels.shared.undownload(ids)
        case "redownload":
            // (2.6.2, his note) the chapters come again from the site, each in place of its saved copy
            Downloads.shared.again(ids)
            note = ids.count == 1 ? "الفصل ينحمّل من جديد" : "تنحمّل من جديد: {}".with(Words.cnt(ids.count, Unit.chapter.forms))
        case "read": Novels.shared.setRead(ids, true)
        case "unread": Novels.shared.setRead(ids, false)
        default: break
        }
        selecting = false; selA = nil; selB = nil
        NovelBridge.sync(novel.id)
        reload()
        Haptics.play("success")
    }

    func pick(_ i: Int) {
        if selA == nil || selB != nil { selA = i; selB = nil } else { selB = i }
        Haptics.play("sel")
    }

    func openMark(_ m: [String: Any]) {
        NovelBridge.openReader(novel: novel.id, book: bookID, index: nil, chapter: NovelBridge.num(m["ch"]), paragraph: NovelBridge.num(m["p"]))
    }

    func openNotebook(_ kind: String) {
        list = kind
    }

    /// The library's own form for a book's name, author and cover (what the owner changes stays).
    func edit() {
        Flows.editBook(bookID)
    }

    func saveNames(_ names: [String: String]) {
        NovelLibrary.labelsSet(names)
        reload()
    }
}

struct NovelPageView: View {
    @ObservedObject var model: NovelPageModel
    @ObservedObject private var downloads = Downloads.shared
    /// the chapters' search field is open
    @State private var searching = false
    @State private var wide = false
    /// the page's three parts (design-2.5.md 3.1): its chapters (an EPUB's sections), its notebook, about it; it opens on
    /// the chapters (the owner's answer, 2.5), whatever was chosen on the last novel
    @State private var part = NovelPageView.takeStartPart()
    /// the part a page opens on, once (the build's pictures: «عن الرواية»)
    static var startPart: String?
    static func takeStartPart() -> String { defer { startPart = nil }; return startPart ?? "chapters" }

    private var L: JLook { model.look }
    private var inLibrary: Bool { !model.bookID.isEmpty }

    var body: some View {
        // a wide page (the iPad's page opened wide): the details on one side, the chapters always beside them
        GeometryReader { g in
            if BookPage.twoParts(g.size.width) && inLibrary { twoColumns(g.size.width) } else { oneColumn }
        }
        .background(Color(L.bg).ignoresSafeArea())
        .statusBarBackdrop(Color(L.bg), on: scrolled || !inLibrary)
        .overlay(alignment: .bottom) { if model.selecting { selectionBar } }
        .environment(\.layoutDirection, Lang.direction)
        .environment(\.locale, Lang.locale)
        .preferredColorScheme(L.dark ? .dark : .light)
        .tint(Color(L.primary))
        .alert(model.note ?? "", isPresented: Binding(get: { model.note != nil }, set: { if !$0 { model.note = nil } })) {
            Button("تمام", role: .cancel) {}
        }
        .sheet(isPresented: $model.namingColors) { ColorNames(model: model) }
        .sheet(item: Binding(get: { model.list.map { ListKind(id: $0) } }, set: { model.list = $0?.id })) { k in
            ItemListSheet(bookID: model.bookID, kind: k.id).environment(\.look, L).environment(\.layoutDirection, Lang.direction)
                .presentationDetents([.medium, .large])
        }
        .sheet(isPresented: $model.rules) {
            NavigationStack { ReplaceRulesView(scope: String(model.novel.id), title: model.novel.title) }
                .environment(\.layoutDirection, Lang.direction).preferredColorScheme(L.dark ? .dark : .light)
        }
        .onAppear { arabicText = Translation.isArabic(novel: model.novel) }
        .sheet(isPresented: $translating) {
            TranslationSheet(novel: model.novel).environment(\.look, L).environment(\.layoutDirection, Lang.direction).presentationDetents([.large])
        }
        .sheet(isPresented: $exportEpub) {
            EpubExportSheet(novel: model.novel).environment(\.look, L).environment(\.layoutDirection, Lang.direction)
                .presentationDetents([.medium, .large])
        }
        // 2.5: «حذف من المكتبة» (NovelShelfViews), and a session's length or its deletion (as on a book's page)
        .sheet(isPresented: $askRemove) {
            NovelRemoveSheet(bookID: model.bookID, novel: model.novel) {
                if BookLayer.shared.isOpen { BookLayer.shared.dismissNow() } else { model.close() }
            }
            .environment(\.look, L).environment(\.layoutDirection, Lang.direction)
            .presentationDetents([.medium, .large])
        }
        .sheet(item: Binding(get: { editSession.map { IDBox(id: $0) } }, set: { editSession = $0?.id }), onDismiss: { model.reload() }) { x in
            SessionEditSheet(sessionID: x.id).presentationDetents([.medium]).environment(\.look, L).environment(\.layoutDirection, Lang.direction)
        }
        .onReceive(NotificationCenter.default.publisher(for: .novelRemoveAsk)) { _ in if !model.bookID.isEmpty { askRemove = true } }
    }

    @State private var askRemove = false
    /// the page has been scrolled: the strip under the clock is on (HeroAtTop)
    @State private var scrolled = true
    @State private var editSession: String?

    // MARK: the two layouts

    private var oneColumn: some View {
        ScrollViewReader { proxy in
            ScrollView {
                LazyVStack(alignment: .leading, spacing: 22) {
                    top
                    if !inLibrary {
                        // only being looked at: what it is, add it or read it, and its chapters
                        if !model.novel.summary.isEmpty { summary }
                        previewActions
                        chaptersHeader(proxy)
                        chapterRows
                    } else {
                        statusCard
                        actions
                        extras
                        removeRow
                        JSeg(options: partOptions, value: $part)
                            .accessibilityIdentifier("novel-parts")
                        switch part {
                        case "notes": notesPart
                        case "about": aboutPart
                        default: chaptersPart(proxy)
                        }
                    }
                    Color.clear.frame(height: model.selecting ? 120 : 24)
                }
                .padding(.horizontal, 16)
                .readableColumn()
                .background(PullToClose(bookID: model.bookID))
            }
            .scrollIndicators(.hidden)
            .modifier(HeroAtTop(scrolled: $scrolled, hero: inLibrary))
        }
    }

    /// The iPad's novel page in two parts (2.5.1, his pick «صفحة بجزئين»): the novel itself on one side (its cover, your
    /// state, what it can do), its chapters, notebook and details on the wider side, each scrolling on its own.
    private func twoColumns(_ width: CGFloat) -> some View {
        HStack(alignment: .top, spacing: 0) {
            ScrollView {
                LazyVStack(alignment: .leading, spacing: 22) {
                    top
                    statusCard
                    actions
                    extras
                    removeRow
                    Color.clear.frame(height: 110)
                }
                .padding(.horizontal, 18)
                .background(PullToClose(bookID: model.bookID))
            }
            .scrollIndicators(.hidden)
            .frame(width: BookPage.sideWidth(width))
            Rectangle().fill(Color(L.line)).frame(width: 1).ignoresSafeArea()
            ScrollViewReader { proxy in
                ScrollView {
                    LazyVStack(alignment: .leading, spacing: 18) {
                        JSeg(options: partOptions, value: $part)
                            .accessibilityIdentifier("novel-parts")
                        switch part {
                        case "notes": notesPart
                        case "about": aboutPart
                        default: chaptersPart(proxy)
                        }
                        Color.clear.frame(height: model.selecting ? 140 : 110)
                    }
                    .frame(maxWidth: 760)
                    .padding(.horizontal, 28).padding(.top, 22)
                    .frame(maxWidth: .infinity)
                }
                .scrollIndicators(.hidden)
            }
            .frame(maxWidth: .infinity)
        }
    }

    private var partOptions: [(String, String)] {
        [("chapters", model.unitsTitle), ("notes", "دفتري"), ("about", aboutTitle)]
    }

    private var aboutTitle: String { model.isBook ? "عن الكتاب" : "عن الرواية" }

    // MARK: top

    /// one design with a book's page: the same top (a novel only being looked at has no book yet)
    @ViewBuilder private var top: some View {
        if let bk = Library.shared.state.book(model.bookID) {
            // the page's close at the moment of the tap (it is set once the page has appeared)
            BookHero(book: bk, extra: novelChips, close: { model.close() })
                .padding(.horizontal, -16)
        } else {
            topBar
            hero
        }
    }

    private var topBar: some View {
        // as the book page: back to the tab it opened over, by name
        HStack {
            Button(action: model.close) {
                HStack(spacing: 4) {
                    Image(systemName: "chevron.forward").font(.system(size: 15, weight: .semibold))
                    Text(Router.shared.tab.title).font(JFont.body(15, .medium))
                }
                .foregroundStyle(Color(L.ink2))
                .padding(.vertical, 6)
            }
            .buttonStyle(.plain)
            Spacer(minLength: 0)
            HeaderSessionChip()
        }
        .padding(.top, 4)
    }

    private var bookColor: UIColor { UIColor.hslParts(model.s("hue")) ?? L.primary }

    private var hero: some View {
        HStack(alignment: .top, spacing: 18) {
            VStack(alignment: .leading, spacing: 8) {
                Text(model.s("title").isEmpty ? model.novel.title : model.s("title"))
                    .font(JFont.display(26, .bold)).foregroundStyle(Color(L.ink))
                    .fixedSize(horizontal: false, vertical: true)
                let by = [model.novel.author.isEmpty ? "" : "بقلم \(model.novel.author)", model.novel.translator.isEmpty ? "" : "ترجمة \(model.novel.translator)"].filter { !$0.isEmpty }
                if !by.isEmpty {
                    Text(by.joined(separator: " · ")).font(JFont.body(15)).foregroundStyle(Color(L.ink2)).lineLimit(3)
                }
                Flow(spacing: 6) {
                    if model.isBook {
                        JMeta(look: L, text: "كتاب EPUB", symbol: "doc.richtext")
                    } else {
                        JMeta(look: L, text: "رواية ويب", symbol: "globe")
                        JMeta(look: L, text: model.novel.complete ? "مكتملة" : "مستمرة")
                        JMeta(look: L, text: model.novel.siteName)
                    }
                    ForEach(model.novel.genres.prefix(5), id: \.self) { g in JMeta(look: L, text: g) }
                }
            }
            .frame(maxWidth: .infinity, alignment: .leading)
            CoverView(id: model.s("cover"), title: model.novel.title, author: model.novel.author, color: bookColor, remote: model.novel.cover)
                .frame(width: 116, height: 116 / 0.66)
                .heroSpot(model.bookID)
                .shadow(color: .black.opacity(0.55), radius: 11, y: 10)
        }
        .padding(.vertical, 14)
        .padding(.horizontal, 16)
        .background(
            LinearGradient(colors: [Color(bookColor).opacity(0.28), Color(L.bg).opacity(0)], startPoint: .top, endPoint: .bottom)
                .padding(.horizontal, -16)
        )
    }

    /// what a book's chips don't say about a novel
    private var novelChips: [String] {
        model.isBook ? [] : [model.novel.complete ? "مكتملة" : "مستمرة", model.novel.siteName]
    }

    private var summary: some View {
        VStack(alignment: .leading, spacing: 6) {
            Text(model.novel.summary).font(JFont.body(15)).foregroundStyle(Color(L.ink2)).lineLimit(wide ? nil : 4)
            Button(wide ? "أقل" : "المزيد") { withAnimation(.easeOut(duration: 0.2)) { wide.toggle() } }
                .font(JFont.body(14, .medium)).foregroundStyle(Color(L.primary))
        }
    }

    // MARK: «حالتك»: the status, where the reader is, the one main button

    private var statusCard: some View {
        VStack(alignment: .leading, spacing: 14) {
            // the same five as a book's page, in the shared control (it was drawn by hand)
            JSeg(options: [("want", "أريد"), ("reading", "أقرأه"), ("paused", "وقفت"), ("done", "أنهيته"), ("dnf", "تركته")],
                 value: Binding(get: { model.status }, set: { model.setStatus($0) }))

            // 2.5: where the reader is, as its pill says it (ChapterPlace), not the count of chapters marked read: the
            // two differed whenever a chapter was jumped to; before the first chapter, the chapters marked read
            let total = model.chapters.count
            let here = model.currentIndex.flatMap { ChapterPlace.of(model.chapters, at: $0) }
            let at = model.status == "done" ? total : (here.map { $0.index + 1 } ?? model.readCount)
            VStack(alignment: .leading, spacing: 8) {
                HStack {
                    let word = model.unit == .section ? "القسم " : "الفصل "
                    // finished: the last of them (it said «الفصل 3 من 40» beside 100%); not begun: how many there are
                    let done = model.status == "done"
                    Text(at == 0 ? Words.cnt(total, model.unit.forms) : (done ? nil : here).map { word + $0.pill } ?? word + "\(at) من \(total)").font(JFont.body(15, .medium)).foregroundStyle(Color(L.ink)).monospacedDigit()
                        .accessibilityIdentifier("novel-place")
                    Spacer()
                    if total > 0 { Text(verbatim: Words.pct(Double(at) / Double(total))).font(JFont.body(13)).foregroundStyle(Color(L.ink2)).monospacedDigit() }
                }
                JBar(value: total > 0 ? Double(min(at, total)) / Double(total) : 0)
                    .environment(\.layoutDirection, Lang.direction)
                if let m = timeLeft, model.status != "done" {
                    Text("باقي {} بسرعتك".with(ReadingPace.say(m))).font(JFont.body(13)).foregroundStyle(Color(L.ink2))
                        .accessibilityIdentifier("novel-left")
                }
            }
            .task(id: "\(at)/\(total)") {
                let id = model.novel.id
                timeLeft = await Task.detached { ReadingPace.left(id, chapters: total, index: max(0, at - 1), part: at == 0 ? 0 : 0.5) }.value
            }

            // the chapters being downloaded (they were a card of their own in the middle of the page)
            let mine = Set(model.chapters.map(\.id))
            if DownloadLine.has(mine) { DownloadLine(look: L, only: mine) }

            Button { model.read(nil) } label: {
                Text(model.currentIndex.map { "تابع القراءة · \(model.chapters[$0].label)" } ?? "ابدأ القراءة").frame(maxWidth: .infinity)
            }
            .buttonStyle(JButtonStyle(look: L, primary: true))
            .disabled(model.chapters.isEmpty)
            // back after days away: what happened, before he goes on
            if !model.isBook, model.status == "reading", let i = model.currentIndex, Recap.offers(days: away, read: i + 1) {
                Button { recapping = true } label: {
                    HStack(spacing: 10) {
                        Image(systemName: "clock.arrow.circlepath").font(.system(size: 16, weight: .semibold)).foregroundStyle(Color(L.accentInk))
                        VStack(alignment: .leading, spacing: 1) {
                            Text("وين وصلنا؟").font(JFont.body(15.5, .semibold)).foregroundStyle(Color(L.ink))
                            Text("لك {} عنها. أذكّرك باللي صار؟".with(Words.cnt(away ?? 0, Words.days))).font(JFont.body(13)).foregroundStyle(Color(L.ink2))
                        }
                        Spacer(minLength: 4)
                        Image(systemName: "chevron.forward").font(.system(size: 13, weight: .semibold)).foregroundStyle(Color(L.ink2))
                    }
                    .padding(.horizontal, 14).padding(.vertical, 11)
                    .background(RoundedRectangle(cornerRadius: JRadius.control, style: .continuous).fill(Color(L.accentSoft)))
                    .contentShape(Rectangle())
                }
                .buttonStyle(.plain)
                .accessibilityIdentifier("novel-recap")
            }
        }
        .jCard()
        .onAppear { away = Recap.daysAway(model.novel.id) }
        .sheet(isPresented: $recapping) {
            if let i = model.currentIndex {
                RecapSheet(novel: model.novel, chapter: model.chapters[i], read: i + 1) { model.read(nil) }
                    .environment(\.look, L).environment(\.layoutDirection, Lang.direction)
            }
        }
    }

    // MARK: everything it can do, in one place

    /// the minutes left at his own pace (nil until he has read a few chapters)
    @State private var timeLeft: Double?
    /// days since he last read it, and «وين وصلنا؟» open
    @State private var away: Int?
    @State private var recapping = false
    @State private var exportEpub = false
    @State private var translating = false
    /// it is Arabic already: proofread, not translated (looked at once, as the page comes)
    @State private var arabicText = true
    @State private var askMirror = false
    @State private var askMove = false
    @State private var linkText = ""

    /// The page's actions as one grid of the same tiles (they were in five places, in four sizes): checking for new
    /// chapters, the alert, the replacement rules, editing, the card, the PDF summary, the rest in «المزيد», and taking
    /// it out of the library.
    private var actions: some View {
        JActionGrid {
            if !model.isBook {
                JActionTile(icon: "arrow.clockwise", title: "افحص الجديد", busy: model.checking) { model.check() }
                alertTile
                JActionTile(icon: "textformat.alt", title: "قواعد الاستبدال") { model.rules = true }
            }
            JActionTile(icon: "pencil", title: "تعديل المعلومات") { model.edit() }
            JActionTile(icon: "doc.richtext", title: model.isBook ? "ملخص الكتاب" : "ملخص الرواية") { Flows.summary(model.bookID) }
            if model.isEpub {
                // an EPUB you added is already a file: nothing to export
            } else if model.isBook {
                JActionTile(icon: "square.and.arrow.up.on.square", title: "تصدير EPUB") { exportEpub = true }
            } else {
                // its own tiles (2.6.2, his note: «المزيد» held three options there was room for, and hid them); the
                // NovelUpdates link became the novel's information itself, in «عن الرواية»
                JActionTile(icon: "square.and.arrow.up.on.square", title: "تصدير EPUB") { exportEpub = true }
                JActionTile(icon: "character.bubble", title: arabicText ? "تدقيق جليس" : "ترجمة جليس", on: Translation.on(model.novel.id)) { translating = true }
                if (model.currentIndex ?? 0) >= 2 { JActionTile(icon: "clock.arrow.circlepath", title: "وين وصلنا؟") { recapping = true } }
                JActionTile(icon: "safari", title: "صفحتها في الموقع") { NovelBridge.openSite(model.novel.url) }
                RecommendTile(bookID: model.bookID)
            }
        }
    }

    /// Taking it out of the library, apart from the everyday actions: under them, before the page's parts (QA 2.5 #22;
    /// at the very end it would sit under every chapter)
    private var removeRow: some View {
        Button { askRemove = true } label: { Label("حذف من المكتبة", systemImage: "trash").frame(maxWidth: .infinity) }
            .buttonStyle(JButtonStyle(look: L, danger: true))
            .padding(.top, 8)
    }

    /// «نبهني»: a notification for this novel once this many new chapters have gathered (س45.1، س60).
    @State private var alertN = -1

    private var alertTile: some View {
        let id = model.novel.id
        let n = alertN >= 0 ? alertN : NewChapters.threshold(id)
        return Menu {
            Picker("نبهني بالفصول الجديدة", selection: Binding(get: { n }, set: { v in NewChapters.setThreshold(id, v); alertN = v; Haptics.play("sel") })) {
                Text("بدون تنبيه").tag(0)
                ForEach(NewChapters.thresholds, id: \.self) { k in
                    Text(k == 1 ? "مع كل فصل جديد" : "لما يتجمع {}".with(Words.cnt(k, Unit.chapter.forms))).tag(k)
                }
            }
        } label: {
            JActionTileLabel(icon: n > 0 ? "bell.fill" : "bell", title: n > 0 ? "التنبيه شغال" : "التنبيه", on: n > 0)
        }
        .accessibilityLabel(n > 0 ? "التنبيه شغال" : "نبهني بالفصول الجديدة")
    }

    /// the date to finish by, the stars and review, the lists, keeping it from friends (as on a book's page)
    @ViewBuilder private var extras: some View {
        // 2.5 (NovelShelfViews): as a book's page has it, a date to finish by while it is read
        NovelGoalRow(bookID: model.bookID, look: L, feminine: !model.isBook)
        NovelReview(bookID: model.bookID)
        ListsRow(bookID: model.bookID)
        // 2.5: as a book's page, keep it from friends (shows only when signed in, Wird/Social)
        SocialBookRow(bookID: model.bookID)
    }

    // MARK: the three parts

    @ViewBuilder private func chaptersPart(_ proxy: ScrollViewProxy) -> some View {
        // 2.5: what of it is on the phone («على جوالك»); an EPUB is a file on the phone already
        if model.novel.source != "epub" { NovelStorageCard(model: model).jCard() }
        chaptersHeader(proxy)
        chapterRows
    }

    @ViewBuilder private var notesPart: some View {
        notebook
        highlights
        sessions
    }

    @ViewBuilder private var aboutPart: some View {
        if !model.novel.summary.isEmpty { summary }
        details
        // what NovelUpdates says about it, kept with it (2.6.2, his note: the information here, not a link)
        if !model.isBook && model.novel.source != "epub" && (model.novel.source != "sample" || NUStore.get(model.novel.id) != nil) { NUSection(novel: model.novel) }
        if model.novel.source != "epub" && model.novel.source != "sample" { sourcesSection }
    }

    /// what it is: its kind, its state and site, its genres, who wrote and translated it
    private var details: some View {
        VStack(alignment: .leading, spacing: 10) {
            JHeading(look: L, title: "التفاصيل")
            Flow(spacing: 6) {
                if model.isBook {
                    JMeta(look: L, text: "كتاب EPUB", symbol: "doc.richtext")
                } else {
                    JMeta(look: L, text: "رواية ويب", symbol: "globe")
                    JMeta(look: L, text: model.novel.complete ? "مكتملة" : "مستمرة")
                    JMeta(look: L, text: model.novel.siteName)
                }
                ForEach(model.novel.genres, id: \.self) { g in JMeta(look: L, text: g) }
            }
            if !model.novel.translator.isEmpty {
                Text("ترجمة \(model.novel.translator)").font(JFont.body(14)).foregroundStyle(Color(L.ink2))
            }
        }
    }

    /// «المصادر»: the main site, backup sources, and moving the novel (س29).
    private var sourcesSection: some View {
        VStack(alignment: .leading, spacing: JSpace.s) {
            JSectionTitle(text: "المصادر")
            JGroup {
                JCell {
                    HStack(spacing: 8) {
                        Image(systemName: "star.fill").font(.system(size: 11)).foregroundStyle(Color(L.primary))
                        Text(model.novel.siteName).font(JFont.body(15, .semibold)).foregroundStyle(Color(L.ink))
                        Text("الأساسي").font(JFont.body(13)).foregroundStyle(Color(L.ink2))
                        Spacer()
                    }
                }
                ForEach(model.mirrors, id: \.url) { m in
                    JCell {
                        HStack(spacing: 8) {
                            Image(systemName: "arrow.triangle.2.circlepath").font(.system(size: 12)).foregroundStyle(Color(L.ink2))
                            Text(URL(string: m.url)?.host ?? m.source).font(JFont.body(15)).foregroundStyle(Color(L.ink))
                            Text("احتياطي").font(JFont.body(13)).foregroundStyle(Color(L.ink2))
                            Spacer()
                            Button { Novels.shared.removeMirror(model.novel.id, url: m.url); model.loadMirrors() } label: {
                                Image(systemName: "xmark.circle.fill").foregroundStyle(Color(L.ink2)).frame(width: 32, height: 32)
                            }
                            .buttonStyle(.plain).accessibilityLabel("شيل المصدر")
                        }
                    }
                }
                if let b = model.mirrorBusy {
                    JCell { HStack(spacing: 8) { ProgressView(); Text(b).font(JFont.body(13)).foregroundStyle(Color(L.ink2)) } }
                }
                JButtonRow(icon: "plus", hue: .blue, title: "أضف مصدر احتياطي") { linkText = ""; askMirror = true }
                JButtonRow(icon: "arrow.right.arrow.left", hue: .blue, title: "انقلها لموقع ثاني") { linkText = ""; askMove = true }
            }
            Text("الاحتياطي يجيب الفصل لو ما انفتح من الأساسي، أو لما تختار «الفصل من مصدر ثاني» في القارئ.")
                .font(JFont.body(13)).foregroundStyle(Color(L.ink2)).padding(.horizontal, JSpace.xxs)
            if SiteTranslation.has(model.novel.source) { translationRow.padding(.top, 6) }
        }
        .onAppear { model.loadMirrors() }
        .alert("مصدر احتياطي", isPresented: $askMirror) {
            TextField("رابط نفس الرواية في موقع ثاني", text: $linkText).textInputAutocapitalization(.never).autocorrectionDisabled()
            Button("أضف") { model.addMirror(linkText) }
            Button("إلغاء", role: .cancel) {}
        } message: { Text("الصق رابط صفحة الرواية (أو أي فصل منها) في الموقع الثاني.") }
        .alert("انقل الرواية لموقع ثاني", isPresented: $askMove) {
            TextField("رابط الرواية في الموقع الجديد", text: $linkText).textInputAutocapitalization(.never).autocorrectionDisabled()
            Button("انقلها") { model.move(linkText) }
            Button("إلغاء", role: .cancel) {}
        } message: { Text("تقدّمك وتحميلك وتظليلك يبقون، والفصول تتطابق بأرقامها.") }
    }

    /// «ترجمة الموقع»: a site that translates each chapter twice (WTR-LAB: its AI translation and Google's), the one
    /// this novel comes in.
    @State private var trPick: String?
    @State private var askRefetch = false

    private var translationRow: some View {
        let src = model.novel.source, id = model.novel.id
        let list = SiteTranslation.choices[src] ?? []
        let cur = trPick ?? SiteTranslation.get(id, source: src)
        // the shared control in a card (it was the system's segmented control)
        return JGroup {
            JChoiceRow(title: "ترجمة الموقع", sub: "الموقع نفسه يترجم كل فصل ترجمتين آليتين، اختر اللي ترتاح لها. الفصول تجي بها من الحين.",
                       options: list.map { ($0.id, $0.label) },
                       value: Binding(get: { cur }, set: { v in
                           guard v != cur else { return }
                           SiteTranslation.set(id, v); trPick = v; Haptics.play("sel"); askRefetch = true
                       }))
        }
        .confirmationDialog("الفصول المحفوظة بالترجمة الثانية", isPresented: $askRefetch, titleVisibility: .visible) {
            // each comes in place of its saved copy (they were all deleted at once, and came back only as each was opened)
            Button("نزّلها من جديد بالترجمة الجديدة") { Downloads.shared.again(model.chapters.filter(\.saved).map(\.id)) }
            Button("خلّها مثل ما هي", role: .cancel) {}
        } message: { Text("المحفوظ يبقى مثل ما هو، أو ينزل من الموقع من جديد، كل فصل مكان نسخته القديمة.") }
    }

    // MARK: highlights

    private var highlights: some View {
        // a quote's (thought's, word's) highlight is counted in the notebook, not twice
        let linked = Set((model.book["linked"] as? [String]) ?? [])
        let all = model.marks.filter { !linked.contains(($0["id"] as? String) ?? "") }
        let counts = Dictionary(grouping: all, by: { ($0["color"] as? String) ?? "yellow" }).mapValues(\.count)
        let list = model.markColor.isEmpty ? all : all.filter { ($0["color"] as? String) == model.markColor }
        return VStack(alignment: .leading, spacing: 10) {
            HStack {
                JHeading(look: L, title: "التظليلات", count: all.count)
                Spacer()
                Button("أسماء الألوان") { model.namingColors = true }.font(JFont.body(14, .medium)).foregroundStyle(Color(L.primary))
            }
            if all.isEmpty {
                Text("حدد نص وأنت تقرأ واختر «تظليل». لكل لون اسم تختاره، مثل «معلومة» أو «مضحك»، وكل اللي ظلّلته يتجمّع هنا.")
                    .font(JFont.body(14)).foregroundStyle(Color(L.ink2))
            } else {
                Flow(spacing: 8) {
                    JChip(look: L, text: "الكل", on: model.markColor.isEmpty) { model.markColor = "" }
                    ForEach(model.labels.indices, id: \.self) { i in
                        let l = model.labels[i]
                        let c = l["c"] as? String ?? ""
                        if let n = counts[c] {
                            let name = (l["name"] as? String) ?? ""
                            JChip(look: L, text: name.isEmpty ? ((l["plain"] as? String) ?? c) : name, count: n,
                                  dot: UIColor.css(l["hex"] as? String ?? ""), on: model.markColor == c) { model.markColor = c }
                        }
                    }
                }
                ForEach(Array(list.prefix(model.allMarks ? 300 : 4).enumerated()), id: \.offset) { _, m in
                    Button { model.openMark(m) } label: { MarkCard(look: L, mark: m, label: model.label((m["color"] as? String) ?? "")) }
                        .buttonStyle(.plain)
                }
                if list.count > 4 && !model.allMarks {
                    Button("عرض الكل (\(list.count))") { model.allMarks = true }.buttonStyle(JButtonStyle(look: L, small: true))
                }
            }
        }
    }

    // MARK: notebook, sessions

    /// A novel only being looked at: add it, or start reading (which adds it too).
    private var previewActions: some View {
        VStack(alignment: .leading, spacing: 10) {
            HStack(spacing: 10) {
                Button { model.addToLibrary() } label: { Label("أضف لمكتبتك", systemImage: "plus").frame(maxWidth: .infinity) }
                    .buttonStyle(JButtonStyle(look: L, primary: true))
                Button { model.read(0) } label: { Text("اقرأ الفصل الأول") }
                    .buttonStyle(JButtonStyle(look: L))
                    .disabled(model.chapters.isEmpty)
            }
            Text("\(model.chapters.count) \(Words.fasl(model.chapters.count)) · \(model.novel.siteName)").font(JFont.body(13)).foregroundStyle(Color(L.ink2))
        }
    }

    private var notebook: some View {
        let counts = model.book["counts"] as? [String: Any] ?? [:]
        let kinds: [(String, String, String, String)] = [("quote", "الاقتباسات", "quotes", "text.quote"), ("thought", "الأفكار", "thoughts", "lightbulb"),
                                                         ("info", "المعلومات", "infos", "info.circle"), ("char", "الشخصيات", "charsTop", "person.2"),
                                                         ("word", "الكلمات", "words", "character.book.closed")]
        return VStack(alignment: .leading, spacing: 10) {
            JHeading(look: L, title: "دفتري")
            LazyVGrid(columns: [GridItem(.flexible(), spacing: 10), GridItem(.flexible(), spacing: 10)], spacing: 10) {
                ForEach(kinds, id: \.0) { k, title, listKey, icon in
                    let n = NovelBridge.num(counts[k])
                    let first = ((model.book[listKey] as? [[String: Any]]) ?? []).first?["text"] as? String
                    Button { model.openNotebook(k) } label: {
                        VStack(alignment: .leading, spacing: 6) {
                            HStack(spacing: 6) {
                                Image(systemName: icon).font(.system(size: 13)).foregroundStyle(Color(L.primary))
                                Text(title).font(JFont.body(14, .medium)).foregroundStyle(Color(L.ink))
                                Spacer()
                                Text("\(n)").font(JFont.body(13)).foregroundStyle(Color(L.ink2)).monospacedDigit()
                            }
                            Text(first ?? "ما فيه شي بعد").font(JFont.body(13)).foregroundStyle(Color(L.ink2)).lineLimit(2)
                                .frame(maxWidth: .infinity, minHeight: 34, alignment: .topLeading)
                        }
                        .jCard(padding: 12)
                    }
                    .buttonStyle(.plain)
                    .hoverEffect(.lift)
                }
            }
            if !model.bookID.isEmpty {
                // the novel's whole notebook in دفتري (2.4): by chapter, the characters' map, the words' review
                Button {
                    // opened over دفتري itself: the page goes, the novel's notebook is under it
                    if BookLayer.shared.isOpen && BookLayer.shared.tab == .notebook { BookLayer.shared.close() }
                    Router.shared.openNotebook(book: model.bookID, kind: nil)
                } label: {
                    Label(model.novel.source == "epub" ? "دفتر الكتاب كاملًا" : "دفتر الرواية كاملًا", systemImage: "book.closed").frame(maxWidth: .infinity)
                }
                .buttonStyle(JButtonStyle(look: L))
            }
        }
    }

    private var sessions: some View {
        let s = model.book["sessions"] as? [String: Any] ?? [:]
        let count = NovelBridge.num(s["count"]), mins = NovelBridge.num(s["minutes"])
        let last = s["last"] as? [[String: Any]] ?? []
        return VStack(alignment: .leading, spacing: 10) {
            JHeading(look: L, title: "الجلسات", count: count)
            if count == 0 {
                Text("الجلسة تبدأ لحالها لما تفتح فصل، وتنحسب هنا وفي أهدافك.").font(JFont.body(14)).foregroundStyle(Color(L.ink2))
            } else {
                Text("{} في ".with(minutesText(mins)) + Words.cnt(count, Words.sessions)).font(JFont.body(15, .medium)).foregroundStyle(Color(L.ink))
                JGroup {
                    ForEach(Array(last.prefix(3).enumerated()), id: \.offset) { _, x in
                        // 2.5: a tap edits its length or deletes it, as on a book's page (SessionEditSheet)
                        Button { editSession = x["id"] as? String } label: {
                            JCell {
                                HStack {
                                    Text(dateText(NovelBridge.num(x["start"]))).font(JFont.body(15)).foregroundStyle(Color(L.ink))
                                    Spacer()
                                    Text(minutesText(Int((x["minutes"] as? Double) ?? Double(NovelBridge.num(x["minutes"]))))).font(JFont.body(14)).foregroundStyle(Color(L.ink2))
                                    let u = NovelBridge.num(x["units"])
                                    if u > 0 { Text("· " + Words.cnt(u, Unit.chapter.forms)).font(JFont.body(14)).foregroundStyle(Color(L.ink2)) }
                                }
                                .monospacedDigit()
                            }
                            .contentShape(Rectangle())
                        }
                        .buttonStyle(JRowPress())
                    }
                }
            }
        }
    }

    // MARK: chapters

    /// The chapters' header (2.5.1, his note: four round buttons, four chips, a field and «اذهب» in three rows were a mess):
    /// the title and two buttons (search, and everything else in one menu), one row of filters that scrolls sideways, and the
    /// search field only while searching. A number in the field goes straight to that chapter; words look in the titles.
    private func chaptersHeader(_ proxy: ScrollViewProxy) -> some View {
        let mk = model.markedChapters
        let marked = model.chapters.filter { mk.contains($0.id) }.count
        let unread = model.chapters.filter { !$0.read }.count
        let saved = model.chapters.filter(\.saved).count
        return VStack(alignment: .leading, spacing: 12) {
            HStack(spacing: 10) {
                JHeading(look: L, title: model.unitsTitle, count: model.chapters.count)
                Spacer(minLength: 8)
                if let i = model.currentIndex {
                    Button {
                        model.filter = "all"; model.query = ""; searching = false
                        model.folded.remove(model.volume(model.chapters[i]))
                        DispatchQueue.main.async { withAnimation { proxy.scrollTo(model.chapters[i].id, anchor: .center) } }
                    } label: {
                        Label(model.unit == .section ? "القسم الحالي" : "الفصل الحالي", systemImage: "scope")
                            .font(JFont.body(13.5, .medium)).foregroundStyle(Color(L.primary)).labelStyle(.titleAndIcon)
                    }
                    .buttonStyle(.plain)
                }
                JCircle(look: L, symbol: "magnifyingglass", on: searching, label: "ابحث في الفصول") {
                    withAnimation(.easeOut(duration: 0.2)) { searching.toggle() }
                    if !searching { model.query = "" }
                }
                chaptersMenu
            }
            if searching {
                HStack(spacing: 8) {
                    Image(systemName: "magnifyingglass").foregroundStyle(Color(L.ink2))
                    TextField(model.unit == .section ? "رقم القسم أو كلمة من عنوانه" : "رقم الفصل أو كلمة من عنوانه", text: $model.query)
                        .submitLabel(.go).onSubmit { go(proxy) }
                        .font(JFont.body(15))
                    if !model.query.isEmpty {
                        Button { model.query = "" } label: { Image(systemName: "xmark.circle.fill").foregroundStyle(Color(L.ink2)) }
                            .buttonStyle(.plain).accessibilityLabel("امسح البحث")
                    }
                }
                .padding(.horizontal, 12).frame(height: 44)
                .background(RoundedRectangle(cornerRadius: JRadius.control, style: .continuous).fill(Color(L.surface)))
                .overlay(RoundedRectangle(cornerRadius: JRadius.control, style: .continuous).strokeBorder(Color(L.line), lineWidth: 1))
                .transition(.opacity.combined(with: .move(edge: .top)))
            }
            // one row of filters (a chip with nothing in it is left out; an EPUB is all on the phone: no «المحمّل»)
            ScrollView(.horizontal, showsIndicators: false) {
                HStack(spacing: 8) {
                    JChip(look: L, text: "الكل", on: model.filter == "all") { model.filter = "all" }
                    if unread > 0 && unread < model.chapters.count {
                        JChip(look: L, text: "غير المقروء", count: unread, on: model.filter == "unread") { model.filter = "unread" }
                    }
                    if !model.isEpub && saved > 0 {
                        JChip(look: L, text: "المحمّل", count: saved, on: model.filter == "saved") { model.filter = "saved" }
                    }
                    if marked > 0 {
                        JChip(look: L, text: "فيه تظليل", count: marked, on: model.filter == "marked") { model.filter = "marked" }
                    }
                }
            }
            .environment(\.layoutDirection, Lang.direction)
            if !model.query.isEmpty && model.shown.isEmpty {
                Text("ما لقيت شي بهذا").font(JFont.body(14)).foregroundStyle(Color(L.ink2))
            }
            if model.selecting {
                Text(model.selA == nil ? "اضغط أول فصل في المجموعة." : (model.selB == nil ? "اضغط آخر فصل." : "محدد: {}".with(Words.cnt(model.picked?.count ?? 0, Unit.chapter.forms))))
                    .font(JFont.body(14)).foregroundStyle(Color(L.primary))
            }
        }
    }

    /// Everything else about the list, in one menu: its order, choosing a range, what is shown, downloads, marking read.
    private var chaptersMenu: some View {
        Menu {
            Picker("الترتيب", selection: $model.newestFirst) {
                Label("الأقدم أولًا", systemImage: "arrow.down").tag(false)
                Label("الأحدث أولًا", systemImage: "arrow.up").tag(true)
            }
            Button { model.selecting.toggle(); model.selA = nil; model.selB = nil } label: {
                Label(model.selecting ? "إلغاء التحديد" : "حدد مجموعة", systemImage: "checkmark.circle")
            }
            Toggle(isOn: $model.hideNext) { Label("أخفِ عناوين الجاية", systemImage: "eye.slash") }
            if !model.isEpub {
                Section {
                    // (downloading all, and deleting what was read, are in «على جوالك» above; a novel only looked at has no
                    // «على جوالك», so it keeps «حمّل كل الفصول» here)
                    if !inLibrary {
                        Button { model.act("download", model.chapters.filter { !$0.saved && !$0.locked }.map(\.id)) } label: { Label("حمّل كل الفصول", systemImage: "arrow.down.circle.fill") }
                    }
                    Button { model.act("download", nextIDs(10)) } label: { Label("حمّل العشرة الجاية", systemImage: "arrow.down.circle") }
                }
            }
            if let i = model.currentIndex {
                Button { model.act("read", model.chapters[..<i].filter { !$0.read }.map(\.id)) } label: { Label("علّم كل اللي قبل الحالي مقروء", systemImage: "checkmark") }
            }
        } label: {
            Image(systemName: "ellipsis").font(.system(size: 15, weight: .medium)).foregroundStyle(Color(L.ink))
                .frame(width: 36, height: 36).background(Circle().fill(Color(L.surface))).overlay(Circle().strokeBorder(Color(L.line), lineWidth: 1))
        }
        .accessibilityLabel("خيارات الفصول")
    }

    private func nextIDs(_ n: Int) -> [Int] {
        let from = (model.currentIndex ?? -1) + 1
        return model.chapters.dropFirst(max(0, from)).prefix(n).filter { !$0.saved }.map(\.id)
    }

    /// Return in the search field: a chapter's number goes to it (the filter cleared so it shows in its place).
    private func go(_ proxy: ScrollViewProxy) {
        let q = Words.norm(model.query)
        guard !q.isEmpty else { return }
        guard let c = model.chapters.first(where: { $0.num == q }) ?? model.chapters.first(where: { String($0.idx + 1) == q }) else { return }
        model.query = ""
        searching = false
        model.filter = "all"
        // a chapter inside a folded volume is not drawn: open the volume first
        model.folded.remove(model.volume(c))
        UIApplication.shared.sendAction(#selector(UIResponder.resignFirstResponder), to: nil, from: nil, for: nil)
        DispatchQueue.main.async { withAnimation { proxy.scrollTo(c.id, anchor: .center) } }
    }

    private var chapterRows: some View {
        let list = model.shown
        // the current chapter's idx (not its place in the list: they differ when idx has gaps)
        let cur = model.currentIndex.map { model.chapters[$0].idx } ?? -1
        let mk = model.markedChapters
        let range = model.picked
        let showVol = !model.newestFirst && model.filter == "all"
        // lazy: a long novel's thousands of rows are made as they scroll into view
        return LazyVStack(spacing: 0) {
            ForEach(Array(list.enumerated()), id: \.element.id) { k, c in
                let vol = model.volume(c)
                if showVol, !vol.isEmpty, k == 0 || model.volume(list[k - 1]) != vol {
                    let open = !model.folded.contains(vol)
                    Button { withAnimation(.easeOut(duration: 0.2)) { model.toggleVolume(vol) } } label: {
                        HStack(spacing: 8) {
                            Text(vol).font(JFont.display(16, .semibold)).foregroundStyle(Color(L.ink)).multilineTextAlignment(.leading)
                            Spacer(minLength: 6)
                            Text("\(model.volumeCounts[vol] ?? 0)").font(JFont.body(13)).foregroundStyle(Color(L.ink2)).monospacedDigit()
                            Image(systemName: "chevron.down").font(.system(size: 13, weight: .semibold)).foregroundStyle(Color(L.ink2))
                                .rotationEffect(.degrees(open ? 0 : 90))
                        }
                        .padding(.horizontal, 12).frame(minHeight: 46)
                        .background(RoundedRectangle(cornerRadius: JRadius.control, style: .continuous).fill(Color(L.surface)))
                        .overlay(RoundedRectangle(cornerRadius: JRadius.control, style: .continuous).strokeBorder(Color(L.line), lineWidth: 1))
                    }
                    .buttonStyle(.plain)
                    .padding(.top, 10).padding(.bottom, 4)
                }
                if !(showVol && model.folded.contains(vol)) {
                ChapterRowView(look: L, ch: c, current: c.idx == cur, marked: mk.contains(c.id),
                               hideTitle: model.hideNext && cur >= 0 && c.idx > cur + 1,
                               picked: range?.contains(c.idx) ?? false, name: model.rowName(c), file: model.isEpub)
                    .id(c.id)
                    .contentShape(Rectangle())
                    .hoverEffect(.highlight)
                    .onTapGesture { if model.selecting { model.pick(c.idx) } else { model.read(c.idx) } }
                    .contextMenu {
                        Button { model.read(c.idx) } label: { Label("افتح", systemImage: "book") }
                        if model.isEpub {
                            // a part of a file you added: nothing to download or delete
                        } else if c.saved {
                            Button { model.act("redownload", [c.id]) } label: { Label("أعد تحميله", systemImage: "arrow.clockwise") }
                            Button(role: .destructive) { model.act("undownload", [c.id]) } label: { Label("احذف التحميل", systemImage: "trash") }
                        } else {
                            Button { model.act("download", [c.id]) } label: { Label("حمّل", systemImage: "arrow.down.circle") }
                        }
                        Button { model.act(c.read ? "unread" : "read", [c.id]) } label: { Label(c.read ? "علّمه غير مقروء" : "علّمه مقروء", systemImage: c.read ? "circle" : "checkmark.circle") }
                        Button { model.act("read", model.chapters.filter { $0.idx < c.idx && !$0.read }.map(\.id)) } label: { Label("علّم كل اللي قبله مقروء", systemImage: "checkmark") }
                        if !model.isBook { Button { NovelBridge.openSite(c.url) } label: { Label("افتحه في الموقع", systemImage: "safari") } }
                    }
                Rectangle().fill(Color(L.line).opacity(0.6)).frame(height: 0.5)
                }
            }
        }
    }

    private var selectionBar: some View {
        let ids = model.picked.map { r in model.chapters.filter { r.contains($0.idx) }.map(\.id) } ?? []
        let savedIDs = model.picked.map { r in model.chapters.filter { r.contains($0.idx) && $0.saved }.map(\.id) } ?? []
        return VStack(spacing: 10) {
            if !model.isEpub {
                HStack(spacing: 8) {
                    Button { model.act("download", ids) } label: { Label("تحميل", systemImage: "arrow.down.circle").frame(maxWidth: .infinity) }.buttonStyle(JButtonStyle(look: L, primary: true, small: true))
                    // (2.6.2, his note) the chapters picked, again from the site
                    Button { model.act("redownload", savedIDs) } label: { Label("إعادة تحميل", systemImage: "arrow.clockwise").frame(maxWidth: .infinity) }
                        .buttonStyle(JButtonStyle(look: L, small: true)).disabled(savedIDs.isEmpty)
                        .accessibilityIdentifier("range-redownload")
                    Button { model.act("undownload", ids) } label: { Label("حذف", systemImage: "trash").frame(maxWidth: .infinity) }.buttonStyle(JButtonStyle(look: L, small: true))
                }
                .disabled(ids.isEmpty)
            }
            HStack(spacing: 8) {
                Button { model.act("read", ids) } label: { Text("مقروءة").frame(maxWidth: .infinity) }.buttonStyle(JButtonStyle(look: L, small: true))
                Button { model.act("unread", ids) } label: { Text("غير مقروءة").frame(maxWidth: .infinity) }.buttonStyle(JButtonStyle(look: L, small: true))
            }
            .disabled(ids.isEmpty)
            Button("إلغاء التحديد") { model.selecting = false; model.selA = nil; model.selB = nil }
                .font(JFont.body(14, .medium)).foregroundStyle(Color(L.primary))
        }
        .padding(14)
        .background(RoundedRectangle(cornerRadius: 20, style: .continuous).fill(Color(L.surface)).shadow(color: .black.opacity(0.35), radius: 16, y: 6))
        .padding(.horizontal, 12)
        .padding(.bottom, 10)
        .readableColumn()
    }

    private func minutesText(_ m: Int) -> String {
        Words.long(m)
    }

    private func dateText(_ ms: Int) -> String {
        let d = Date(timeIntervalSince1970: Double(ms) / 1000)
        let f = DateFormatter()
        f.locale = Lang.locale
        f.dateFormat = "d MMMM"
        return f.string(from: d)
    }
}

// MARK: - pieces

struct ChapterRowView: View {
    let look: JLook
    let ch: ChapterRow
    let current: Bool
    let marked: Bool
    let hideTitle: Bool
    let picked: Bool
    /// the name to show instead of the stored one (an untitled EPUB part: «الفصل n» or «القسم n», as the book is counted)
    var name: String? = nil
    /// a part of a file you added: always on the phone, so no download mark
    var file = false

    var body: some View {
        HStack(spacing: 10) {
            if current { Capsule().fill(Color(look.primary)).frame(width: 3, height: 30) }
            VStack(alignment: .leading, spacing: 2) {
                Text(name ?? ch.label).font(JFont.body(15, current ? .semibold : .medium))
                if ch.numbered, !ch.title.isEmpty, !hideTitle {
                    Text(verbatim: ch.title).font(JFont.body(13)).foregroundStyle(Color(look.ink2)).lineLimit(1)
                }
            }
            Spacer(minLength: 8)
            if marked { Circle().fill(Color(look.primary)).frame(width: 7, height: 7).accessibilityLabel("فيه تظليل") }
            if ch.locked && !ch.saved { Image(systemName: "lock.fill").font(.system(size: 12)).foregroundStyle(Color(look.ink2)).accessibilityLabel("مقفل في الموقع") }
            if ch.saved && !file { Image(systemName: "arrow.down.circle.fill").font(.system(size: 13)).foregroundStyle(Color(look.ink2)).accessibilityLabel("محمّل") }
            if !ch.date.isEmpty { Text(ChapterRowView.shortDate(ch.date)).font(JFont.body(12)).foregroundStyle(Color(look.ink2)).monospacedDigit() }
        }
        .foregroundStyle(Color(look.ink).opacity(ch.read && !current ? 0.5 : 1))
        .padding(.vertical, 11)
        .padding(.horizontal, 8)
        .background(picked ? Color(look.primary).opacity(0.18) : (current ? Color(look.surface2) : Color.clear))
        .clipShape(RoundedRectangle(cornerRadius: 10, style: .continuous))
    }

    static func shortDate(_ iso: String) -> String {
        let p = iso.prefix(10).split(separator: "-")
        guard p.count == 3, let y = Int(p[0]), let m = Int(p[1]), let d = Int(p[2]) else { return "" }
        return "\(d)/\(m)/\(y % 100)"
    }
}

struct MarkCard: View {
    let look: JLook
    let mark: [String: Any]
    let label: (name: String, hex: String)

    var body: some View {
        HStack(alignment: .top, spacing: 10) {
            RoundedRectangle(cornerRadius: 2).fill(Color(UIColor.css(label.hex) ?? .systemYellow)).frame(width: 4)
            VStack(alignment: .leading, spacing: 6) {
                Text((mark["text"] as? String) ?? "").font(JFont.body(15)).foregroundStyle(Color(look.ink)).lineLimit(4)
                if let n = mark["note"] as? String, !n.isEmpty {
                    Text(n).font(JFont.body(14)).foregroundStyle(Color(look.ink2)).lineLimit(3)
                }
                Text([label.name, (mark["chLabel"] as? String) ?? ""].filter { !$0.isEmpty }.joined(separator: " · "))
                    .font(JFont.body(12)).foregroundStyle(Color(look.ink2))
            }
            Spacer(minLength: 0)
        }
        .padding(12)
        .background(RoundedRectangle(cornerRadius: 14, style: .continuous).fill(Color(look.surface)))
        .overlay(RoundedRectangle(cornerRadius: 14, style: .continuous).strokeBorder(Color(look.line), lineWidth: 1))
    }
}

/// The book's cover from the library's images, or a drawn one like the web's.
struct CoverView: View {
    let id: String
    let title: String
    let author: String
    let color: UIColor
    /// the site's cover, for a novel only being looked at (not in the library yet, so it has no picture of its own)
    var remote = ""

    var body: some View {
        ZStack {
            LinearGradient(colors: [Color(color), Color(color).opacity(0.6)], startPoint: .topLeading, endPoint: .bottomTrailing)
            RoundedRectangle(cornerRadius: 3).strokeBorder(Color.white.opacity(0.28), lineWidth: 1).padding(7)
            VStack {
                Spacer()
                Text(title).font(JFont.display(15, .semibold)).foregroundStyle(Color.white).multilineTextAlignment(.center).padding(.horizontal, 10)
                Spacer()
                Text(author).font(JFont.body(10)).foregroundStyle(Color.white.opacity(0.85)).padding(.bottom, 12)
            }
            if !id.isEmpty, let img = Store.shared.image(id) {
                Image(uiImage: img).resizable().scaledToFill()
            } else if !remote.isEmpty {
                RemoteImage(url: remote) { EmptyView() }
            }
        }
        .clipShape(RoundedRectangle(cornerRadius: 6, style: .continuous))
        .accessibilityHidden(true)
    }
}

/// Names for the highlight colours (معلومة، مضحك، تلميح…).
struct ColorNames: View {
    @ObservedObject var model: NovelPageModel
    @State private var names: [String: String] = [:]
    @Environment(\.dismiss) private var dismiss

    var body: some View {
        let L = model.look
        // Jalees's sheet (its close, its title, «حفظ»), as every sheet outside the reader (it had the system's bar)
        JSheet(title: "أسماء ألوان التظليل", action: ("حفظ", { model.saveNames(names); dismiss() })) {
            JFormSection(note: "سمّ كل لون باللي يعنيه لك. الاسم يطلع وأنت تظلّل، وهنا، وفي دفتري.") {
                ForEach(model.labels.indices, id: \.self) { i in
                    let l = model.labels[i]
                    let c = l["c"] as? String ?? ""
                    JCell(inset: 48) {
                        HStack(spacing: 12) {
                            Circle().fill(Color(UIColor.css(l["hex"] as? String ?? "") ?? .systemYellow)).frame(width: 22, height: 22)
                            TextField((l["plain"] as? String) ?? c, text: Binding(get: { names[c] ?? "" }, set: { names[c] = $0 }))
                                .font(JFont.body(16)).foregroundStyle(Color(L.ink))
                        }
                    }
                }
            }
        }
        .onAppear {
            for l in model.labels { if let c = l["c"] as? String { names[c] = (l["name"] as? String) ?? "" } }
        }
        .environment(\.look, L)
        .environment(\.layoutDirection, Lang.direction)
        .preferredColorScheme(L.dark ? .dark : .light)
        .tint(Color(L.primary))
    }
}

/// The novel's page as a page of the open tab: its own bar on top, the edge swipe to go back.
struct NovelPageScreen: View {
    let novelID: Int
    let bookID: String

    var body: some View {
        if let n = Novels.shared.novel(novelID) {
            NovelPageHolder(novel: n, bookID: bookID)
        } else {
            Text("ما لقيت الرواية").font(JFont.body(16)).frame(maxWidth: .infinity, maxHeight: .infinity)
        }
    }
}

private struct NovelPageHolder: View {
    @StateObject private var model: NovelPageModel
    @Environment(\.dismiss) private var dismiss
    @Environment(\.inBookLayer) private var inLayer

    init(novel: Novel, bookID: String) {
        _model = StateObject(wrappedValue: NovelPageModel(novel: novel, book: bookID, look: Appearance.shared.look))
    }

    var body: some View {
        NovelPageView(model: model)
            .toolbar(.hidden, for: .navigationBar)
            .onAppear {
                let layer = inLayer
                model.close = { if layer { BookLayer.shared.close() } else { dismiss() } }
                model.reload()
            }
    }
}

/// A notebook list's kind, for a sheet.
struct ListKind: Identifiable { let id: String }

/// A finished (or left) novel's stars and review, as on a book's page; it follows the library (the finish sheet).
private struct NovelReview: View {
    let bookID: String
    @ObservedObject private var lib = Library.shared

    var body: some View {
        // no wrapper: nothing at all (no gap) on a novel still being read
        if let b = lib.state.book(bookID) {
            if b.status == .done || b.status == .dnf { RatingRow(book: b) }
            if b.status == .done || !b.review.isEmpty || !b.moods.isEmpty { ReviewPanel(book: b) }
        }
    }
}
