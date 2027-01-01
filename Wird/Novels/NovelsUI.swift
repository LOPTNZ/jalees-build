import UIKit
import SwiftUI

/// Screens for pictures and checks on the simulator. Launch with `-JaleesRoute <route>`:
/// `tab-<tab>` (a tab: library, notebook, progress, settings, browse, updates, downloads, history), `notebook-home`,
/// `notebook-marks`, `notebook-book|chars|words|time` (دفتري and the sample novel's notebook page), `site-<id>` (a
/// site's list in تصفّح), `page` (the
/// built-in sample novel's page), `reader` and `reader-<what>` (see ReaderViewController.debug), `epub` / `epub-read`,
/// and `live <series url> <chapter number>` (adds a real novel and opens that chapter).
@MainActor
enum DebugRoute {
    static func run() {
        let args = ProcessInfo.processInfo.arguments
        guard let i = args.firstIndex(of: "-JaleesRoute"), i + 1 < args.count else { return }
        let route = args[i + 1]
        Task { @MainActor in
            try? await Task.sleep(nanoseconds: 800_000_000)
            // -JaleesTheme light: the screen in the light look (each picture says its own; without it, as the phone is)
            let theme = args.firstIndex(of: "-JaleesTheme").flatMap { $0 + 1 < args.count ? args[$0 + 1] : nil } ?? "system"
            if Library.shared.state.settings.raw.str("theme", "system") != theme { Library.shared.change { $0.settings.raw.set("theme", theme) } }
            // -JaleesPage light: the reading page in one of its themes (day, night, grey, warm, paper, light)
            ReaderSettings.shared.select(args.firstIndex(of: "-JaleesPage").flatMap { $0 + 1 < args.count ? args[$0 + 1] : nil } ?? "day")
            if route == "live", i + 2 < args.count {
                do {
                    let r = try await Novels.shared.add(url: args[i + 2]) { s in NSLog("jalees live: %@", s) }
                    let book = ensureBook(r.novel)
                    let chs = Novels.shared.chapters(r.novel.id)
                    let want = i + 3 < args.count ? args[i + 3] : "1"
                    let at = chs.firstIndex { $0.num == want } ?? 0
                    NovelBridge.openReader(novel: r.novel.id, book: book, index: at, chapter: nil, paragraph: nil)
                } catch {
                    NSLog("jalees live: failed %@", error.localizedDescription)
                }
                return
            }
            if route.hasPrefix("epub") {
                // the simulator check copies tools/sim/sample.epub into the app's Documents folder
                let f = FileManager.default.urls(for: .documentDirectory, in: .userDomainMask)[0].appendingPathComponent("sample.epub")
                NovelBridge.importEpub(f)
                if route == "epub-page" {
                    // the EPUB's page: its parts named as its contents say, nothing to download (2.5.1)
                    try? await Task.sleep(nanoseconds: 2_500_000_000)
                    if let n = Novels.shared.list.first(where: { $0.source == "epub" }) { NovelBridge.showPage(novel: n.id, book: n.book, openIndex: nil) }
                }
                if route == "epub-read" {
                    for _ in 0..<20 where !Novels.shared.list.contains(where: { $0.source == "epub" }) { try? await Task.sleep(nanoseconds: 500_000_000) }
                    try? await Task.sleep(nanoseconds: 2_500_000_000)
                    if let n = Novels.shared.list.first(where: { $0.source == "epub" }) {
                        NovelBridge.openReader(novel: n.id, book: n.book, index: 0, chapter: nil, paragraph: nil)
                    }
                }
                return
            }
            // (the real notebook only where a route asks for it)
            if !route.hasPrefix("nb-"), RealBook.style != "list" { RealBook.set("style", "list") }
            // every check starts with the iPad's sidebar out (pad-nosidebar folds it), and the default way of reading
            UserDefaults.standard.set(route != "pad-nosidebar", forKey: "pad.sidebar")
            if !route.contains("paged") && !route.contains("curl") { ReaderSettings.shared.prefs.mode = route.contains("swipe") ? "continuous" : "chapter" }
            // readeren, readeren-guide, readeren-paged…: the reader on an English book (the sample's English text)
            Sample.english = route.hasPrefix("readeren")
            Sample.scene = route.hasPrefix("readerscene")
            guard let sample = Sample.ensure() else { return }
            let book = ensureBook(sample)
            if route.hasPrefix("tab-") {
                guard let t = Router.Tab(rawValue: String(route.dropFirst(4))) else { return }
                if t == .history { for c in Novels.shared.chapters(sample.id).prefix(3) { Novels.shared.logHistory(novel: sample.id, chapter: c.id) } }
                if t == .updates {
                    let ids = Novels.shared.chapters(sample.id).suffix(3).map(\.id)
                    for (k, id) in ids.enumerated() { DB.shared.run("UPDATE chapters SET found=? WHERE id=?", [Date().timeIntervalSince1970 - Double(k * 90_000), id]) }
                    DB.shared.set("updates.checked", String(Date().timeIntervalSince1970))
                }
                Router.shared.select(t)
            } else if route.hasPrefix("nb-") {
                // the real notebook (2.8): nb-cover, nb-index, nb-tabs; nb-cover:quote (open there); nb-cover:word@0.45 (held half way
                // as it opens), nb-index:info~0.4 (a page held half way as it turns); nb-look (its sheet); +indigo+frame… its make
                fillNotebook(sample, book: book)
                var parts = route.dropFirst(3).split(separator: "+").map(String.init)
                let what = parts.removeFirst()
                for x in parts {
                    if Binding1.all.contains(where: { $0.id == x }) { RealBook.set("cover", x) } else if ["star", "frame", "plain"].contains(x) { RealBook.set("ornament", x) }
                    else if ["lines", "dots"].contains(x) { RealBook.set("paper", x) } else if ["white", "night"].contains(x) { RealBook.set("tone", x) }
                }
                let bits = what.split(whereSeparator: { ":@~".contains($0) }).map(String.init)
                RealBook.set("style", bits[0] == "look" ? "cover" : bits[0])
                Router.shared.select(.notebook)
                if bits.count > 1, let x = Leaf(rawValue: bits[1]) {
                    try? await Task.sleep(nanoseconds: 2_200_000_000)
                    if bits.count > 2, let t = Double(bits[2]) { OpenNotebook.shared.still(x, CGFloat(t), turning: what.contains("~")) } else { OpenNotebook.shared.go(x) }
                }
            } else if route.hasPrefix("notebook") {
                // دفتري (2.4): notebook-home, notebook-marks (every book's highlights), and the sample novel's own notebook
                // (a few things kept from it first): notebook-book, notebook-chars, notebook-words, notebook-time
                fillNotebook(sample, book: book)
                switch route {
                case "notebook-marks": Router.shared.openNotebook(book: nil, kind: "marks")
                case "notebook-book": Router.shared.openNotebook(book: book, kind: nil)
                case "notebook-chars": Router.shared.openNotebook(book: book, kind: "char")
                case "notebook-words": Router.shared.openNotebook(book: book, kind: "word")
                case "notebook-time": Router.shared.openNotebook(book: book, kind: "time")
                default: Router.shared.openNotebook(book: nil, kind: "home")
                }
            } else if route.hasPrefix("form") {
                // the book form: adding (form), searching online (formsearch), editing (formedit), many (multi)
                if route == "formedit" { Flows.editBook(Library.shared.state.lastBookId() ?? "") } else { Flows.addBook() }
                if route == "formsearch" {
                    try? await Task.sleep(nanoseconds: 3_000_000_000)
                    NotificationCenter.default.post(name: .formQuery, object: "البؤساء")
                }
            } else if route.hasPrefix("session") {
                // a reading session on the book read last (sessionend: its end sheet too)
                let st = Library.shared.state
                if let id = st.books.first(where: { $0.status == .reading && !$0.isNovel })?.id {
                    SessionModel.shared.start(id)
                    if route == "sessionend" { try? await Task.sleep(nanoseconds: 2_500_000_000); SessionModel.shared.beginEnd() }
                }
            } else if route == "finish" {
                if let b = Library.shared.state.books.first(where: { $0.status == .done }) { Flows.finish(b.id, volume: nil) }
            } else if route.hasPrefix("note-") {
                // the notebook's forms and cards: note-quote (a new quote), note-char (a character's card), note-review (words)
                let st = Library.shared.state
                let what = String(route.dropFirst(5))
                if what == "char", let b = st.books.first(where: { !$0.chars.isEmpty }), let c = b.chars.first {
                    Router.shared.select(.notebook)
                    Present.shared.open(.character(b.id, c.id))
                } else if what == "review" {
                    Present.shared.open(.review(nil))
                } else if let b = st.books.first(where: { $0.status == .reading }) {
                    Flows.note(b.id, kind: what)
                }
            } else if route == "card" || route == "pdf" || route == "quotecard" {
                // بطاقة الكتاب, ملخص PDF, بطاقة الاقتباس: on the first book that has quotes
                let st = Library.shared.state
                if let b = st.books.first(where: { !$0.items(.quote).isEmpty }) ?? st.books.first {
                    if route == "card" { Flows.bookCard(b.id) } else if route == "pdf" { Flows.pdf(b.id) }
                    else if let q = b.items(.quote).first { Flows.quoteCard(b.id, quote: q.id) }
                }
            } else if route.hasPrefix("settings") {
                // الإعدادات: settings, settings-reset (its confirmation), settings-data (scrolled to the data section)
                Router.shared.select(.settings)
                try? await Task.sleep(nanoseconds: 700_000_000)
                if route == "settings-reset" { NotificationCenter.default.post(name: .settingsDebug, object: "reset") }
                // 2.5: the search over every setting (settings-search), a topic's page (settings-library, -reading…)
                else if route == "settings-search" { NotificationCenter.default.post(name: .settingsDebug, object: "search:اشعار") }
                else if route.hasPrefix("settings-") { NotificationCenter.default.post(name: .settingsDebug, object: "topic:" + route.dropFirst(9)) }
            } else if route.hasPrefix("prog") {
                // إنجازاتي: prog-goals, prog-goals:ach, prog-stats, prog-stats:facts
                Router.shared.select(.progress)
                try? await Task.sleep(nanoseconds: 700_000_000)
                NotificationCenter.default.post(name: .progressShow, object: String(route.dropFirst(5)))
            } else if route == "addmenu" || route == "addnovel" {
                // the library's «إضافة», and «رواية من موقع» (2.5.1)
                Router.shared.select(.library)
                try? await Task.sleep(nanoseconds: 900_000_000)
                NotificationCenter.default.post(name: .libraryAdd, object: route == "addnovel" ? "novel" : "menu")
            } else if route.hasPrefix("chars-") {
                // 2.6.2: his characters as he has them in القس المجنون (relations written the old way, from one side or both;
                // his own fields under a heading written as dashes), on the sample novel's book
                if route.hasPrefix("chars-clan") { CharDemo.clan(book) } else { CharDemo.seed(book) }
                try? await Task.sleep(nanoseconds: 600_000_000)
                switch route {
                case "chars-daughter": Router.shared.select(.notebook); Present.shared.open(.character(book, "d-jin"))
                case "chars-fang": Router.shared.select(.notebook); Present.shared.open(.character(book, "d-fang"))
                case "chars-kang": Router.shared.select(.notebook); Present.shared.open(.character(book, "d-kang"))
                case "chars-clan-son": Router.shared.select(.notebook); Present.shared.open(.character(book, "s1"))
                case "chars-map", "chars-clan":
                    if let h = NovelBridge.host {
                        NovelBridge.top(h).present(UIHostingController(rootView: RelationsPage(bookID: book) { _ in }
                            .environment(\.look, Appearance.shared.look).environment(\.layoutDirection, Lang.direction)), animated: true)
                    }
                case "chars-edit":
                    if let h = NovelBridge.host {
                        NovelBridge.top(h).present(UIHostingController(rootView: ItemForm(ref: ItemRef(book: book, kind: "char", item: "d-fang"))
                            .environment(\.look, Appearance.shared.look).environment(\.layoutDirection, Lang.direction)), animated: true)
                    }
                case "chars-list": Router.shared.openNotebook(book: book, kind: "char")
                default: break
                }
            } else if route == "webpic" || route == "webpic-local" {
                // «من النت» (2.6.2): the search with a character's name; -local: a page of the walk's own with a picture
                if let h = NovelBridge.host { NovelBridge.top(h).present(UIHostingController(rootView: WebPicCheck(local: route == "webpic-local")
                    .environment(\.look, Appearance.shared.look).environment(\.layoutDirection, Lang.direction)), animated: true) }
            } else if route == "facecrop" {
                // «حدد مكان الوجه» (2.6.2) on a drawn picture, wider than tall; «تم» shows the cut and its size
                if let h = NovelBridge.host { NovelBridge.top(h).present(UIHostingController(rootView: FaceCropCheck()), animated: true) }
            } else if route == "recap", let n = Novels.shared.list.first(where: { $0.source == "sample" }), let h = NovelBridge.host {
                let cs = Novels.shared.chapters(n.id)
                NovelBridge.top(h).present(UIHostingController(rootView: RecapSheet(novel: n, chapter: cs[2], read: 3) {}
                    .environment(\.look, Appearance.shared.look).environment(\.layoutDirection, Lang.direction)), animated: true)
            } else if route == "says", let h = NovelBridge.host {
                // «نطق الأسماء» (2.7), with a few names said and one of his own
                for (n, v, mine) in [("لين شاو", "لِينْ شَاوْ", false), ("كايلو", "كَايْلُو", false), ("مو تشين", "مُو تْشِينْ", true), ("ظل العبد", "ظِلُّ العَبْدِ", false)] {
                    if mine { Says.set(sample.id, Say(name: n, say: v)) } else { Says.learn(sample.id, [Say(name: n, say: v)]) }
                }
                NovelBridge.top(h).present(UIHostingController(rootView: SaysPage(novel: sample.id, title: sample.title)
                    .environment(\.look, Appearance.shared.look).environment(\.layoutDirection, Lang.direction)), animated: true)
            } else if route == "export", let h = NovelBridge.host {
                NovelBridge.top(h).present(UIHostingController(rootView: EpubExportSheet(novel: sample)
                    .environment(\.look, Appearance.shared.look).environment(\.layoutDirection, Lang.direction)), animated: true)
            } else if route == "multi" {
                Flows.multiAdd()
            } else if route == "shelfedit" {
                Library.shared.change { $0.settings.view = "shelf" }
                Router.shared.select(.library)
                try? await Task.sleep(nanoseconds: 800_000_000)
                ShelfEditor.shared.begin(width: UIScreen.main.bounds.width)
                if let first = ShelfEditor.shared.draft.first?.first { ShelfEditor.shared.setPose(first.id, "face") }
            } else if route.hasPrefix("lib-") {
                // the library in one of its views: carousel, grid, shelf
                let v = String(route.dropFirst(4))
                Library.shared.change { st in
                    st.settings.view = v == "flow" ? "carousel" : v
                    st.settings.carStyle = v == "flow" ? "flow" : "stack"
                }
                Router.shared.select(.library)
            } else if route.hasPrefix("book") {
                // a book's page: the one read last, or the n-th book (book-3)
                Router.shared.select(.library)
                let st = Library.shared.state
                let n = Int(route.split(separator: "-").last ?? "") ?? -1
                let id = n >= 0 && n < st.books.count ? st.books[n].id : (st.lastBookId() ?? "")
                if let b = st.book(id) { try? await Task.sleep(nanoseconds: 600_000_000); OpenBook.open(b) }
            } else if route.hasPrefix("site-") {
                // a site's list in تصفّح (site-wtrlab), as a tap on its card opens it
                Router.shared.select(.browse)
                try? await Task.sleep(nanoseconds: 1_500_000_000)
                NotificationCenter.default.post(name: .browseSite, object: String(route.dropFirst(5)))
            } else if route.hasPrefix("downloaded") || route == "page-dl" || route == "page-remove" || route == "downloads-tab" {
                // 2.5: the sample with chapters on the phone: the library with the mark on its cover (downloaded), the
                // library's «المحمّلة» in a grid (downloaded-filter), the page's «على جوالك» (page-dl), and its
                // «حذف من المكتبة» (page-remove)
                await downloadSample(sample)
                if route == "downloaded-filter" {
                    Library.shared.change { st in
                        st.settings.view = "grid"
                        var f = st.settings.filter
                        f.set("status", "dl")
                        st.settings.filter = f
                    }
                }
                if route == "downloads-tab" {
                    // 2.5.1: the Downloads tab with the sample on the phone
                    Router.shared.select(.downloads)
                } else if route.hasPrefix("downloaded") {
                    Router.shared.select(.library)
                } else {
                    Router.shared.select(.browse)
                    NovelBridge.showPage(novel: sample.id, book: book, openIndex: nil)
                    if route == "page-remove" {
                        try? await Task.sleep(nanoseconds: 1_500_000_000)
                        NotificationCenter.default.post(name: .novelRemoveAsk, object: nil)
                    }
                }
            } else if route.hasPrefix("pad-") {
                // the iPad (design-2.5.md 5): a book's page in the column beside the library (pad-book), a novel's
                // (pad-novel), the sidebar folded to its rail (pad-nosidebar)
                Router.shared.select(.library)
                try? await Task.sleep(nanoseconds: 900_000_000)
                let st = Library.shared.state
                if route == "pad-novel" {
                    BookLayer.shared.openNovel(sample.id, book: book)
                } else if let b = st.books.first(where: { !$0.isNovel && $0.status == .reading }) ?? st.books.first {
                    BookLayer.shared.open(b.id)
                }
            } else if route == "reader-panel" {
                // the reader's side panel on the iPad (the chapters and the book's notebook beside the page)
                NovelBridge.openReader(novel: sample.id, book: book, index: 2, chapter: nil, paragraph: nil)
                try? await Task.sleep(nanoseconds: 3_200_000_000)
                if let h = NovelBridge.host, let r = NovelBridge.top(h) as? ReaderViewController { r.openPadPanel() }
            } else if route == "page" || route == "page-nu" {
                Router.shared.select(.browse)
                if route == "page-nu" {
                    // «من NovelUpdates» (2.6.2) filled as it would be for a novel found there
                    var i = NUInfo(url: "https://www.novelupdates.com/series/reverend-insanity/", title: "Reverend Insanity")
                    i.names = ["Gu Zhen Ren", "蛊真人", "القس المجنون"]
                    i.type = "Web Novel"; i.lang = "Chinese"; i.authors = ["Gu Zhen Ren"]; i.year = "2012"
                    i.status = "2334 Chapters (Completed)"; i.translated = "Yes"; i.licensed = "No"; i.publisher = ["Qidian"]
                    i.genres = ["Action", "Adventure", "Drama", "Fantasy", "Martial Arts", "Mature", "Mystery", "Xianxia"]
                    i.tags = ["Anti-Hero Lead", "Cunning Protagonist", "Evil Protagonist", "Ruthless Protagonist", "Time Travel", "Reincarnation",
                              "Cultivation", "Sect Development", "Calm Protagonist", "Strategist", "Schemes And Conspiracies", "Alchemy",
                              "Insects", "Ancient China", "Beast Companions"]
                    i.desc = "Humans are clever in tens of thousands of ways, Gu are the true refined essences of Heaven and Earth. The Three Temples are unrighteous, the demon is reborn. Former days are but an old dream, an identical name is made anew."
                    i.rating = 4.5; i.ratingMax = 5; i.votes = 12_345; i.readers = 61_204
                    i.related = [NUInfo.Link(title: "Reverend Insanity: Fragments", url: "https://www.novelupdates.com/series/x/", note: "side story")]
                    i.recs = [NUInfo.Link(title: "Lord of the Mysteries", url: "https://www.novelupdates.com/series/lord-of-the-mysteries/"),
                              NUInfo.Link(title: "A Will Eternal", url: "https://www.novelupdates.com/series/a-will-eternal/")]
                    i.fetched = Date().timeIntervalSince1970
                    NUStore.save(i, novel: sample.id)
                    NovelPageView.startPart = "about"
                }
                NovelBridge.showPage(novel: sample.id, book: book, openIndex: nil)
                if route == "page-nu", let n = Novels.shared.novel(sample.id) {
                    // the section itself, for the pictures (it sits low on the page)
                    try? await Task.sleep(nanoseconds: 1_500_000_000)
                    let look = Appearance.shared.look
                    let v = ScrollView { NUSection(novel: n).padding(16) }
                        .background(Color(look.bg).ignoresSafeArea())
                        .environment(\.look, look).environment(\.layoutDirection, Lang.direction)
                    if let h = NovelBridge.host { NovelBridge.top(h).present(UIHostingController(rootView: v), animated: true) }
                }
            } else if route.hasPrefix("reader") {
                NovelBridge.openReader(novel: sample.id, book: book, index: 2, chapter: nil, paragraph: nil)
                let parts = route.split(separator: "-")
                if parts.count > 1, let h = NovelBridge.host {
                    try? await Task.sleep(nanoseconds: 2_500_000_000)
                    // a cold start (an iPad turned sideways) can take longer to bring the reader up: wait for it
                    var waited = 0
                    while !(NovelBridge.top(h) is ReaderViewController) && waited < 20 {
                        try? await Task.sleep(nanoseconds: 400_000_000)
                        waited += 1
                    }
                    try? await Task.sleep(nanoseconds: 600_000_000)
                    (NovelBridge.top(h) as? ReaderViewController)?.debug(String(parts[1]))
                }
            }
        }
    }

    /// A few things kept from the sample novel, for the notebook's pictures: highlights in his named colours (one with
    /// a note), quotes and a word taken from the text (each linked to its highlight), a thought, characters with their
    /// first appearance and relations. Once: the sample's book keeps them.
    static func fillNotebook(_ n: Novel, book: String) {
        // (once: other routes may have left a highlight or a word there already; they stay)
        guard let b = Library.shared.state.book(book), b.chars.isEmpty, b.quotes.isEmpty, b.thoughts.isEmpty else { return }
        let chs = Array(Novels.shared.chapters(n.id).prefix(6))
        guard chs.count >= 4 else { return }
        let now = Millis.now
        func para(_ c: ChapterRow, _ i: Int) -> String {
            let t = Sample.text(c).paras
            return t.isEmpty ? "" : t[i % t.count]
        }
        func mark(_ c: ChapterRow, _ i: Int, _ color: String, note: String = "", style: String = "hl", len: Int = 90, ago: Double) -> JSONObject {
            let text = String(para(c, i).prefix(len))
            return ["id": .string(uid()), "color": .string(color), "style": .string(style), "ch": .number(Double(c.id)), "chLabel": .string(c.line),
                    "p": .number(Double(i)), "s": .number(0), "pe": .number(Double(i)), "e": .number(Double(text.count)), "text": .string(text),
                    "note": .string(note), "at": .number(now - ago * DAY)]
        }
        func nv(_ c: ChapterRow, _ i: Int) -> JSONValue {
            .object(["ch": .number(Double(c.id)), "p": .number(Double(i)), "s": .number(0), "label": .string(c.line)])
        }
        var marks: [JSONObject] = [
            mark(chs[0], 0, "purple", note: "المكتبة نفسها شخصية في الرواية؟", ago: 9),
            mark(chs[0], 5, "blue", ago: 9),
            mark(chs[1], 1, "pink", ago: 6),
            mark(chs[2], 4, "yellow", note: "المفتاح الصغير: أكيد له دور بعدين.", ago: 3),
            mark(chs[3], 2, "green", ago: 1)
        ]
        var quotes: [JSONObject] = []
        for (c, i, color, fav, ago) in [(chs[0], 1, "yellow", true, 8.0), (chs[2], 3, "orange", false, 2.0)] {
            var m = mark(c, i, color, len: 120, ago: ago)
            let qid = uid()
            m.set("kind", "quote")
            m.set("item", qid)
            marks.append(m)
            quotes.append(["id": .string(qid), "at": m["at"] ?? .number(now), "text": m["text"] ?? .string(""), "loc": .number(Double(Int(c.num) ?? 1)),
                           "vol": .number(0), "read": .number(1), "speakerId": .string(""), "speakerName": .string(""), "fav": .bool(fav),
                           "nv": nv(c, i), "mark": m["id"] ?? .string(""), "tags": .array([.string("أجواء")])])
        }
        var w = mark(chs[1], 3, "blue", style: "ul", len: 7, ago: 5)
        let wid = uid()
        w.set("kind", "word")
        w.set("item", wid)
        w.set("text", "الفانوس")
        marks.append(w)
        let words: [JSONObject] = [
            ["id": .string(wid), "at": w["at"] ?? .number(now), "word": .string("الفانوس"), "lang": .string("ar"), "tr": .string("lantern"),
             "meaning": .string("مصباح تحيط به جدران من زجاج"), "ex": .string(String(para(chs[0], 0).prefix(80))), "loc": .number(2), "vol": .number(0),
             "nv": nv(chs[1], 3), "mark": w["id"] ?? .string(""), "srs": .null],
            ["id": .string(uid()), "at": .number(now - 4 * DAY), "word": .string("المواسم"), "lang": .string("ar"), "tr": .string(""),
             "meaning": .string("الأوقات التي تتكرر كل عام"), "ex": .string(""), "loc": .number(1), "vol": .number(0),
             "srs": .object(["ease": .number(2.5), "ivl": .number(3), "reps": .number(2), "due": .number(now + 2 * DAY)])]
        ]
        let thoughts: [JSONObject] = [
            ["id": .string(uid()), "at": .number(now - 2 * DAY), "text": .string("كل باب في هذه المكتبة يسأل سؤال قبل ما ينفتح."),
             "passage": .string(String(para(chs[2], 5).prefix(100))), "loc": .number(3), "vol": .number(0), "read": .number(1), "nv": nv(chs[2], 5)]
        ]
        let ids = (0..<4).map { _ in uid() }
        func person(_ i: Int, _ name: String, _ alias: String, _ role: String, _ first: Int, _ rel: [(Int, String)], _ desc: String) -> JSONObject {
            ["id": .string(ids[i]), "at": .number(now - Double(8 - i) * DAY), "name": .string(name), "alias": .string(alias), "role": .string(role),
             "gender": .string(""), "age": .string(""), "desc": .string(desc), "importance": .string(""), "death": .string(""), "appearance": .string(""),
             "traits": .string(""), "flaws": .string(""), "change": .string(""), "challenges": .string(""), "photo": .null, "first": .number(Double(first)),
             "firstVol": .number(0), "rel": .array(rel.map { JSONValue.object(["to": .string(ids[$0.0]), "label": .string($0.1)]) }), "custom": .array([])]
        }
        let chars: [JSONObject] = [
            person(0, "سالم", "الضيف", "main", 1, [(1, "تلميذه"), (2, "صديقته")], "يدخل المكتبة كل ليلة بحثًا عن كتاب وُعد به."),
            person(1, "العجوز", "حارس المكتبة", "main", 1, [(0, "معلّمه"), (3, "خصمه")], "لا يرفع عينه عن دفتره."),
            person(2, "ليلى", "", "secondary", 3, [(0, "صديقها")], "تعرف طريق الرف السابع."),
            person(3, "صاحب الفانوس", "", "secondary", 4, [(1, "خصمه")], "علّق الفانوس النحاسي فوق المدخل.")
        ]
        Library.shared.changeBook(book) { bb in
            bb.marks = bb.marks + marks
            bb.raw.set("quotes", objects: bb.raw.objs("quotes") + quotes)
            bb.raw.set("words", objects: bb.raw.objs("words") + words)
            bb.raw.set("thoughts", objects: bb.raw.objs("thoughts") + thoughts)
            bb.raw.set("chars", objects: chars)
            let bm: JSONObject = ["id": .string(uid()), "ch": .number(Double(chs[2].id)), "chLabel": .string(chs[2].line), "p": .number(6), "o": .number(0), "at": .number(now - DAY)]
            bb.bmarks = bb.bmarks + [bm]
        }
    }

    /// The sample's first eight chapters on the phone, the first two read (the sample's text is made, then kept, as a
    /// download keeps a site's), and its book told so.
    static func downloadSample(_ n: Novel) async {
        let chs = Novels.shared.chapters(n.id)
        for c in chs.prefix(8) where !c.saved { _ = try? await Novels.shared.text(c, source: "sample") }
        Novels.shared.setRead(chs.prefix(2).map(\.id), true)
        NovelBridge.sync(n.id)
    }

    /// Makes (or finds) the library book for a novel, the same way adding one does.
    static func ensureBook(_ n: Novel) -> String {
        if !n.book.isEmpty, Library.shared.state.book(n.book) != nil { return n.book }
        return NovelLibrary.ensureBook(["id": n.id, "title": n.title, "author": n.author, "url": n.url, "site": n.source,
                                        "total": n.total, "complete": n.complete, "translator": n.translator, "genres": n.genres])
    }
}

/// The face circle on a drawn picture for the walk (route facecrop): after «تم», the cut picture and its size.
struct FaceCropCheck: View {
    @State private var cut: UIImage?
    @State private var cancelled = false
    private static let picture: UIImage = {
        let size = CGSize(width: 900, height: 600)
        let f = UIGraphicsImageRendererFormat()
        f.scale = 1
        return UIGraphicsImageRenderer(size: size, format: f).image { c in
            UIColor(hex: "#2f6b5f").setFill(); c.fill(CGRect(origin: .zero, size: size))
            UIColor(hex: "#f0ae48").setFill(); c.cgContext.fillEllipse(in: CGRect(x: 520, y: 140, width: 220, height: 280))
            UIColor(hex: "#16211e").setFill()
            c.cgContext.fillEllipse(in: CGRect(x: 575, y: 230, width: 30, height: 22))
            c.cgContext.fillEllipse(in: CGRect(x: 655, y: 230, width: 30, height: 22))
        }
    }()

    var body: some View {
        if let i = cut {
            VStack(spacing: 16) {
                Image(uiImage: i).resizable().scaledToFill().frame(width: 160, height: 160).clipShape(Circle())
                Text(verbatim: "\(Int(i.size.width))x\(Int(i.size.height))").accessibilityIdentifier("face-result")
            }
            .frame(maxWidth: .infinity, maxHeight: .infinity).background(Color.black)
        } else if cancelled {
            Text(verbatim: "cancelled").accessibilityIdentifier("face-result")
        } else {
            FaceCropView(image: Self.picture) { img in if let i = img { cut = i } else { cancelled = true } }
        }
    }
}

/// «من النت» for the walk (routes webpic, webpic-local): the picture a long press gives, and its size.
struct WebPicCheck: View {
    let local: Bool
    @State private var got: UIImage?
    @State private var cancelled = false
    /// a page with a 400-point picture and a 90-point one (a result's preview), drawn here
    private static let page: String = {
        func png(_ side: CGFloat, _ hex: String) -> String {
            let f = UIGraphicsImageRendererFormat()
            f.scale = 1
            let img = UIGraphicsImageRenderer(size: CGSize(width: side, height: side), format: f).image { c in
                UIColor(hex: hex).setFill(); c.fill(CGRect(x: 0, y: 0, width: side, height: side))
            }
            return img.pngData()?.base64EncodedString() ?? ""
        }
        return """
        <html><head><meta name="viewport" content="width=device-width,initial-scale=1"></head>
        <body style="margin:0;background:#111">
        <img id="small" src="data:image/png;base64,\(png(90, "#a98bf0"))" style="display:block;width:90px;height:90px;margin:20px">
        <div style="position:relative;width:300px;height:300px;margin:20px">
        <img id="big" src="data:image/png;base64,\(png(400, "#f0ae48"))" style="width:300px;height:300px">
        <div style="position:absolute;inset:0"></div>
        </div></body></html>
        """
    }()

    var body: some View {
        if let i = got {
            Text(verbatim: "\(Int(i.size.width))x\(Int(i.size.height))").accessibilityIdentifier("face-result")
        } else if cancelled {
            Text(verbatim: "cancelled").accessibilityIdentifier("face-result")
        } else {
            WebImagePicker(query: "فانغ يوان القس المجنون", testPage: local ? Self.page : nil) { img in
                if let i = img { got = i } else { cancelled = true }
            }
        }
    }
}

/// His characters from القس المجنون as the pictures and the walks use them (2.6.2): the Feng family written the old way
/// (the daughter «ابنة» from both parents, «أم» from her side), Fang Yuan's own fields under «التحصيلات: ———», Kang Yu in
/// her sect with her rank, and relations of other kinds.
@MainActor
enum CharDemo {
    /// A clan as web novels have them: a patriarch with two wives, each with children of her own, his brother's side, a son
    /// married into another family, a master with his disciples, a sect.
    static func clan(_ bookID: String) {
        func c(_ id: String, _ name: String, _ g: String, _ rel: [(String, RelKind)] = [], role: String = "secondary", org: String = "", post: String = "") -> JSONObject {
            ["id": .string(id), "at": .number(Millis.now), "name": .string(name), "alias": .string(""), "role": .string(role), "gender": .string(g), "photo": .null,
             "first": .number(Double(id.unicodeScalars.reduce(0) { $0 + Int($1.value) })), "org": .string(org), "orgRole": .string(post),
             "rel": .array(rel.map { .object(["to": .string($0.0), "type": .string($0.1.rawValue)]) })]
        }
        let cast = [
            c("g", "لي تشانغ الكبير", "m"),
            c("p", "لي وي", "m", [("g", .parent), ("w1", .spouse), ("w2", .spouse), ("b", .sibling)], org: "عشيرة لي", post: "رأس العشيرة"),
            c("b", "لي هونغ", "m", [("n1", .child)], org: "عشيرة لي", post: "شيخ"),
            c("n1", "لي مين", "f"),
            c("w1", "تشاو يان", "f"), c("w2", "سو مي", "f"),
            c("s1", "لي فنغ", "m", [("p", .parent), ("w1", .parent), ("h", .spouse), ("m", .master), ("e1", .enemy), ("e2", .rival), ("f1", .friend), ("f2", .friend)], role: "main", org: "طائفة السحاب", post: "تلميذ داخلي"),
            c("s2", "لي شيويه", "f", [("p", .parent), ("w1", .parent)]),
            c("s3", "لي تيان", "m", [("p", .parent), ("w2", .parent), ("e1", .ally)]),
            c("h", "باي لينغ", "f", [("hf", .parent), ("hm", .parent)]),
            c("hf", "باي رونغ", "m", [("hm", .spouse)]), c("hm", "يو تشينغ", "f"),
            c("k1", "لي أن", "m", [("s1", .parent), ("h", .parent)]), c("k2", "لي نينغ", "f", [("s1", .parent), ("h", .parent)]),
            c("m", "الشيخ مو", "m", org: "طائفة السحاب", post: "شيخ"),
            c("d2", "تشن يو", "m", [("m", .master)], org: "طائفة السحاب"), c("d3", "هوا رو", "f", [("m", .master)]),
            c("e1", "وانغ جيان", "m"), c("e2", "دونغ هاي", "m", [("e1", .colleague)]), c("f1", "سون الصغير", "m"), c("f2", "مي لان", "f")
        ]
        Library.shared.changeBook(bookID) { b in b.raw.set("chars", objects: cast) }
    }

    static func seed(_ bookID: String) {
        func ch(_ id: String, _ name: String, _ g: String, role: String = "secondary", first: Double, alias: String = "", desc: String = "",
                org: String = "", orgRole: String = "", rel: [(String, String)] = [], custom: [(String, String)] = [], death: String = "") -> JSONObject {
            var o: JSONObject = ["id": .string(id), "at": .number(Millis.now), "name": .string(name), "alias": .string(alias), "role": .string(role),
                                 "gender": .string(g), "age": .string(""), "desc": .string(desc), "importance": .string(""), "death": .string(death),
                                 "appearance": .string(""), "traits": .string(""), "flaws": .string(""), "photo": .null, "first": .number(first),
                                 "firstVol": .number(0), "org": .string(org), "orgRole": .string(orgRole)]
            o["rel"] = .array(rel.map { .object(["to": .string($0.0), "label": .string($0.1)]) })
            o["custom"] = .array(custom.map { .object(["k": .string($0.0), "v": .string($0.1)]) })
            return o
        }
        let cast: [JSONObject] = [
            ch("d-fang", "فانغ يوان", "m", role: "main", first: 1, desc: "البطل، شاب بارد الطبع يعرف ما سيأتي ويخطط له.",
               rel: [("d-cheng", "أخ"), ("d-mo", "عدو")],
               custom: [("الرتبة", "6"), ("التحصيلات:", "——————"), ("مسار الدم", "سيد كبير"), ("مسار القوة", "سيد كبير"), ("الطيران", "شبه سيد كبير")]),
            ch("d-cheng", "فانغ تشنغ", "m", first: 1, rel: [("d-fang", "")]),
            ch("d-mo", "مو ياو", "f", first: 300, rel: [("d-fang", "")]),
            ch("d-jiu", "فنغ جيو جي", "m", first: 640, rel: [("d-jin", "ابنة"), ("d-bai", "زوجة")]),
            ch("d-bai", "باي تشينغ", "f", first: 640, rel: [("d-jin", "ابنة")]),
            ch("d-jin", "فنغ جين هوانغ", "f", first: 630, desc: "ابنة فنغ جيو جي وباي تشينغ، موهوبة في عالم الأحلام.",
               rel: [("d-bai", "أم"), ("d-fang", "صديق")]),
            ch("d-kang", "كانغ يو", "f", first: 669, desc: "امرأة شابة فاتنة، ذات قوام رشيق ووجه متورد كزهور الخوخ.",
               org: "طائفة الكركي الخالدة", orgRole: "عضوة", rel: [("d-he", "زميلة")], custom: [("الرتبة", "6"), ("المسار", "الماء")],
               death: "تموت في الفصل 1500 وهي تحمي الطائفة"),
            ch("d-he", "هي فنغ يانغ", "f", first: 669, org: "طائفة الكركي الخالدة"),
        ]
        Library.shared.changeBook(bookID) { b in b.raw.set("chars", objects: cast) }
    }
}
