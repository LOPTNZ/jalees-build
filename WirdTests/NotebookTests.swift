import XCTest
@testable import Wird

/// دفتري 2.4's index (NotebookModel.swift): one entry per thing kept (a quote taken from the text is the quote, with
/// its highlight's colour and place, never also a highlight), a book's journal in the novel's chapter order, today's
/// passages the same all day, and the data a backup from before 2.4 holds still read.
@MainActor
final class NotebookTests: XCTestCase {
    private func book(_ o: JSONObject) -> Book { Book(Library.fixBook(Library.blankBook().merging(o) { $1 })) }

    /// a novel's book: two highlights (one is a quote's place), the quote, a word, a character, a bookmark
    private func sample() -> Book {
        let mark: JSONObject = ["id": .string("m1"), "color": .string("purple"), "style": .string("hl"), "ch": .number(12), "chLabel": .string("الفصل 3: الباب"),
                                "p": .number(4), "s": .number(0), "text": .string("سطر مظلل"), "note": .string("ملاحظتي"), "at": .number(1000)]
        let linked: JSONObject = ["id": .string("m2"), "color": .string("yellow"), "style": .string("hl"), "ch": .number(10), "chLabel": .string("الفصل 1"),
                                  "p": .number(2), "s": .number(5), "text": .string("اقتباس من النص"), "kind": .string("quote"), "item": .string("q1"), "at": .number(2000)]
        let quote: JSONObject = ["id": .string("q1"), "text": .string("اقتباس من النص"), "at": .number(2000), "fav": .bool(true), "mark": .string("m2"),
                                 "loc": .number(1), "tags": .array([.string("حبكة")])]
        let word: JSONObject = ["id": .string("w1"), "word": .string("الإملاق"), "meaning": .string("الفقر"), "tr": .string(""), "at": .number(3000),
                                "srs": .object(["ivl": .number(30), "due": .number(0), "ease": .number(2.5), "reps": .number(4)])]
        let char: JSONObject = ["id": .string("c1"), "name": .string("سالم"), "role": .string("main"), "first": .number(2), "at": .number(500)]
        let bmark: JSONObject = ["id": .string("b1"), "ch": .number(11), "chLabel": .string("الفصل 2"), "p": .number(0), "at": .number(400)]
        return book([
            "id": .string("bk"), "title": .string("حارس المكتبة"), "structure": .string("chapters"), "format": .string("web"),
            "novel": .object(["id": .number(7), "site": .string("x")]),
            "marks": .array([.object(mark), .object(linked)]), "bmarks": .array([.object(bmark)]),
            "quotes": .array([.object(quote)]), "words": .array([.object(word)]), "chars": .array([.object(char)])
        ])
    }

    func testOneEntryPerThingKept() {
        let list = NBIndex.entries(of: sample(), now: 10_000)
        // the quote's highlight is the quote: not listed twice
        XCTAssertEqual(list.filter { $0.kind == .mark }.map(\.rawID), ["m1"])
        let q = list.first { $0.kind == .quote }
        XCTAssertEqual(q?.color, "yellow", "a quote taken from the text carries its highlight's colour")
        XCTAssertEqual(q?.ch, 10)
        XCTAssertEqual(q?.markID, "m2")
        XCTAssertEqual(q?.tags, ["حبكة"])
        XCTAssertEqual(q?.fav, true)
        let w = list.first { $0.kind == .word }
        XCTAssertEqual(w?.stage, 2, "a word reviewed past three weeks is known")
        XCTAssertEqual(w?.due, true)
        XCTAssertEqual(list.first { $0.kind == .char }?.num, 2)
        XCTAssertEqual(list.filter { $0.kind == .bmark }.count, 1)
        XCTAssertTrue(list.first { $0.kind == .mark }?.hay.contains(Words.norm("ملاحظتي")) ?? false, "a highlight is found by its note")
    }

    func testIndexLeavesBookmarksOutOfTheNotebook() {
        var st = AppState(Library.empty())
        st.books = [sample()]
        let ix = NBIndex.build(st)
        XCTAssertEqual(ix.all.count, 4, "highlight, quote, word, character")
        XCTAssertEqual(ix.byBook["bk"]?.count, 5, "the book's own list keeps its bookmark")
        XCTAssertEqual(ix.books.first?.total, 4)
        XCTAssertEqual(ix.tagCounts["حبكة"], 1)
        XCTAssertEqual(ix.all.first?.kind, .word, "newest first")
    }

    func testJournalFollowsTheChapters() {
        let list = NBIndex.entries(of: sample(), now: 10_000).filter(\.isPassage)
        var chapters = NBChapters()
        chapters.order = [10: 0, 11: 1, 12: 2]
        chapters.lines = [10: "الفصل 1", 11: "الفصل 2", 12: "الفصل 3: الباب"]
        let groups = NBIndex.journal(list, chapters: chapters, pages: false, byDay: false)
        XCTAssertEqual(groups.map(\.id), ["c10", "c12"], "by the novel's order, not by when they were kept")
        XCTAssertEqual(groups.first?.title, "الفصل 1")
        let days = NBIndex.journal(list, chapters: chapters, pages: false, byDay: true)
        XCTAssertFalse(days.isEmpty)
    }

    func testTodayIsTheSameAllDay() {
        var st = AppState(Library.empty())
        var books: [Book] = []
        for i in 0..<6 {
            var q: [JSONValue] = []
            for j in 0..<5 { q.append(.object(["id": .string("q\(i)-\(j)"), "text": .string("نص \(i) \(j)"), "at": .number(Double(i * 10 + j))])) }
            books.append(book(["id": .string("b\(i)"), "title": .string("كتاب \(i)"), "quotes": .array(q)]))
        }
        st.books = books
        let ix = NBIndex.build(st)
        let a = ix.today(5).map(\.id), b = ix.today(5).map(\.id)
        XCTAssertEqual(a, b)
        XCTAssertEqual(a.count, 5)
        XCTAssertNotEqual(ix.today(5, shuffle: 1).map(\.id), a, "another set when asked for others")
    }

    /// An undo puts back only what the deletion took: the quote and its highlight return, and what changed in the book
    /// in the meantime (the place read) stays.
    func testUndoPutsBackOnlyWhatWasTaken() {
        var b = sample()
        var r = NoteItems.Removal(book: "bk")
        NoteItems.take(.quote, "q1", from: &b, into: &r)
        XCTAssertTrue(b.quotes.isEmpty)
        XCTAssertFalse(b.marks.contains { $0.str("id") == "m2" }, "the quote's highlight goes with it")
        b.pos = 42
        NoteItems.put(r, into: &b)
        XCTAssertEqual(b.quotes.map(\.id), ["q1"])
        XCTAssertEqual(b.marks.map { $0.str("id") }, ["m1", "m2"], "back in its place")
        XCTAssertEqual(b.pos, 42, "the rest of the book is not rolled back")

        // a character: the others' relations and its quotes' speaker come back too
        var c = book(["id": .string("c"), "title": .string("ك"),
                      "chars": .array([.object(["id": .string("a"), "name": .string("أ"), "rel": .array([.object(["to": .string("b"), "label": .string("أخوه")])])]),
                                       .object(["id": .string("b"), "name": .string("ب"), "rel": .array([])])]),
                      "quotes": .array([.object(["id": .string("q"), "text": .string("نص"), "speakerId": .string("b")])])])
        var rc = NoteItems.Removal(book: "c")
        NoteItems.take(.char, "b", from: &c, into: &rc)
        XCTAssertEqual(c.chars.first?.rel.count, 0)
        XCTAssertEqual(c.quotes.first?.raw.str("speakerName"), "ب")
        NoteItems.put(rc, into: &c)
        XCTAssertEqual(c.chars.map(\.id), ["a", "b"])
        XCTAssertEqual(c.chars.first?.rel.first?.str("to"), "b")
        XCTAssertEqual(c.quotes.first?.raw.str("speakerId"), "b")

        // two with one id (an old import): the one taken comes back beside its twin
        var t = book(["id": .string("t"), "title": .string("ت"), "quotes": .array([.object(["id": .string("x"), "text": .string("أول")]), .object(["id": .string("x"), "text": .string("ثاني")])])])
        var rt = NoteItems.Removal(book: "t")
        NoteItems.take(.quote, "x", from: &t, into: &rt)
        XCTAssertEqual(t.quotes.map(\.text), ["ثاني"])
        NoteItems.put(rt, into: &t)
        XCTAssertEqual(t.quotes.map(\.text), ["أول", "ثاني"])

        // an empty id takes nothing
        var e = NoteItems.Removal(book: "bk")
        var d = sample()
        NoteItems.take(.mark, "", from: &d, into: &e)
        XCTAssertEqual(d.marks.count, 2)
    }

    /// Chapters the novel's list does not hold, at the same rank, stay separate groups with ids of their own.
    func testJournalGroupIdsAreUnique() {
        var a = NBEntry(kind: .mark, book: "x", rawID: "1")
        a.ch = 500; a.place = "الفصل 9"; a.num = 9
        var b = NBEntry(kind: .mark, book: "x", rawID: "2")
        b.ch = 501; b.place = "الفصل 9"; b.num = 9
        var c = NBEntry(kind: .mark, book: "x", rawID: "3")
        c.ch = 500; c.place = "الفصل 9"; c.num = 9; c.p = 3
        let groups = NBIndex.journal([a, b, c], chapters: NBChapters(), pages: false, byDay: false)
        XCTAssertEqual(groups.count, 2)
        XCTAssertEqual(Set(groups.map(\.id)).count, groups.count)
        var huge = NBEntry(kind: .quote, book: "x", rawID: "4")
        huge.num = 1e300
        XCTAssertEqual(NBIndex.journal([huge], chapters: NBChapters(), pages: false, byDay: false).first?.id, "none", "no trap on a huge number")
    }

    /// a library written before 2.4 (no tags, no links): read as before
    func testOldDataStillReads() {
        let old = book(["id": .string("o"), "title": .string("قديم"), "quotes": .array([.object(["id": .string("x"), "text": .string("نص"), "loc": .number(12)])])])
        let list = NBIndex.entries(of: old, now: 0)
        XCTAssertEqual(list.count, 1)
        XCTAssertEqual(list.first?.tags, [])
        XCTAssertEqual(list.first?.num, 12)
        XCTAssertEqual(list.first?.ch, 0)
    }

    // MARK: the real notebook (2.8)

    /// How a sheet lies as it turns: flat, standing, turned over; always as long as it was, never through the page under it.
    func testASheetOfTheNotebook() {
        let flat = Bend(0), over = Bend(1)
        XCTAssertEqual(flat.x.last!, 1, accuracy: 1e-6)
        XCTAssertEqual(flat.z.max()!, 0, accuracy: 1e-6)
        XCTAssertEqual(over.x.last!, -1, accuracy: 1e-6)
        XCTAssertEqual(over.z.last!, 0, accuracy: 1e-6)
        var was: CGFloat = 1.1
        for i in 0...50 {
            let b = Bend(CGFloat(i) / 50)
            let long = (0..<Bend.n).reduce(CGFloat(0)) { $0 + hypot(b.x[$1 + 1] - b.x[$1], b.z[$1 + 1] - b.z[$1]) }
            XCTAssertEqual(long, 1, accuracy: 1e-6)
            XCTAssertLessThanOrEqual(b.x.last!, was + 1e-6, "its free edge only goes one way")
            XCTAssertGreaterThanOrEqual(b.z.min()!, -1e-6)
            was = b.x.last!
        }
    }

    /// A page's picture is cut in strips, the first at the spine: at the right in Arabic, at the left in English.
    func testThePagesPictureIsCutFromTheSpine() {
        let f = UIGraphicsImageRendererFormat()
        f.scale = 1
        let img = UIGraphicsImageRenderer(size: CGSize(width: 101, height: 10), format: f).image { c in UIColor.red.setFill(); c.fill(CGRect(x: 0, y: 0, width: 101, height: 10)) }
        XCTAssertEqual(Strips(img, rtl: true)?.images.count, Bend.n)
        XCTAssertEqual(Strips(img, rtl: false)?.images.count, Bend.n)
        XCTAssertNil(Strips(nil, rtl: true))
    }

    /// Where he goes in it: shut, opened at a page, the next by hand, back when let go too early, shut again.
    @MainActor func testGoingThroughTheNotebook() {
        let old = Library.shared.state.settings.raw["nb"]
        defer { OpenNotebook.shared.clear(); Library.shared.change { $0.settings.raw["nb"] = old } }
        RealBook.set("style", "index"); RealBook.set("pace", "quick")
        let b = OpenNotebook.shared
        b.clear()
        XCTAssertEqual(OpenNotebook.first, .index)
        XCTAssertEqual(OpenNotebook.order.first, .index)
        func settle() { let e = Date().addingTimeInterval(4); while b.busy && Date() < e { RunLoop.main.run(until: Date().addingTimeInterval(0.02)) }; XCTAssertFalse(b.busy, "it never stays held") }
        b.go(.index); settle()
        XCTAssertEqual(b.at, .index)
        XCTAssertEqual(b.motion.p, 1, accuracy: 1e-4)
        XCTAssertFalse(b.hold(forward: false), "nothing before the first")
        XCTAssertTrue(b.hold(forward: true)); b.move(0.6); b.letGo(part: 0.6, speed: 0); settle()
        XCTAssertEqual(b.at, .today)
        XCTAssertTrue(b.hold(forward: true)); b.move(0.2); b.letGo(part: 0.2, speed: 0); settle()
        XCTAssertEqual(b.at, .today, "let go too early it falls back")
        XCTAssertTrue(b.hold(forward: true)); b.move(0.2); b.letGo(part: 0.2, speed: 900); settle()
        XCTAssertEqual(b.at, .quote, "a flick is enough")
        XCTAssertTrue(b.hold(forward: false)); b.move(0.7); b.letGo(part: 0.7, speed: 0); settle()
        XCTAssertEqual(b.at, .today)
        b.go(.books); settle()
        XCTAssertEqual(b.at, .books)
        XCTAssertNil(b.motion.flight)
        b.go(nil); settle()
        XCTAssertNil(b.at)
        XCTAssertEqual(b.motion.p, 0, accuracy: 1e-4)
    }

    /// On its cover it is shut when it is first seen, whatever size the screen says before it is laid out; a phone on its
    /// side opens it on its index, and upright again it is shut.
    @MainActor func testShutUntilHeChooses() {
        let old = Library.shared.state.settings.raw["nb"], b = OpenNotebook.shared, upright = CGSize(width: 390, height: 844)
        defer { b.fits(upright); b.clear(); Library.shared.change { $0.settings.raw["nb"] = old } }
        RealBook.set("style", "cover")
        b.clear(); b.fits(upright)
        b.fits(.zero)
        b.fits(CGSize(width: 390, height: 90))
        XCTAssertFalse(b.low, "not laid out yet is not a phone on its side")
        XCTAssertNil(OpenNotebook.first)
        b.fits(CGSize(width: 844, height: 390))
        XCTAssertEqual(OpenNotebook.first, .index)
        b.set(.index); b.motion.p = 1
        b.fits(upright)
        XCTAssertNil(b.at, "shut again")
        XCTAssertEqual(b.motion.p, 0, accuracy: 1e-4)
        // a page he was reading stays open
        b.fits(CGSize(width: 844, height: 390)); b.set(.word); b.motion.p = 1
        b.fits(upright)
        XCTAssertEqual(b.at, .word)
        XCTAssertEqual(b.motion.p, 1, accuracy: 1e-4)
    }

    /// «ملخص الكتاب»: a relation says its word, for a man or a woman; in English the page reads from the left, in English
    /// but for what he wrote himself.
    @MainActor func testTheSummarysRelationsAndLanguage() {
        let b = book(["id": .string("s"), "title": .string("المعلومات"), "author": .string("مؤلف"), "status": .string("reading"),
                      "quotes": .array([.object(["id": .string("q"), "text": .string("الصفات")])]),
                      "chars": .array([.object(["id": .string("a"), "name": .string("هوا"), "gender": .string("m"), "rel": .array([.object(["to": .string("b"), "type": .string("parent")])])]),
                                       .object(["id": .string("b"), "name": .string("تشينغ"), "gender": .string("f")])])])
        let ar = PDFSummary.html(b, ["quotes", "chars"], [:])
        XCTAssertTrue(ar.contains("أم تشينغ"), "the mother's word")
        XCTAssertTrue(ar.contains("dir=\"rtl\""))
        let was = Lang.english
        LangState.shared.set(english: true)
        defer { LangState.shared.set(english: was) }
        let en = PDFSummary.html(b, ["quotes", "chars"], [:])
        XCTAssertTrue(en.contains("dir=\"ltr\""))
        XCTAssertTrue(en.contains("Characters"), "Jalees's words in English")
        XCTAssertTrue(en.contains("«الصفات»") && en.contains("<h1>المعلومات</h1>"), "his own words as he wrote them")
        XCTAssertFalse(en.contains("\u{2063}"))
    }
}
