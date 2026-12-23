import XCTest
@testable import Wird

/// Web novels and EPUB books as books of the library (2.5): the chapter number outside the reader is the reader's
/// own, what is on the phone is counted and filtered, and taking a novel out of the library does what was chosen.
@MainActor
final class NovelShelfTests: XCTestCase {
    private func ch(_ id: Int, idx: Int, num: String, title: String = "", read: Bool = false, saved: Bool = false, locked: Bool = false) -> ChapterRow {
        ChapterRow(row: ["id": Int64(id), "novel": Int64(1), "idx": Int64(idx), "num": num, "title": title, "url": "https://x.test/\(id)",
                         "read": Int64(read ? 1 : 0), "saved": Int64(saved ? 1 : 0), "locked": Int64(locked ? 1 : 0)])
    }

    /// A list the way sites give it: a preface without a number, numbered chapters, a side story, a gap in idx.
    private var list: [ChapterRow] {
        [ch(1, idx: 0, num: "", title: "المقدمة"), ch(2, idx: 1, num: "1"), ch(3, idx: 2, num: "2"), ch(4, idx: 3, num: "0", title: "قصة جانبية"),
         ch(5, idx: 5, num: "3"), ch(6, idx: 6, num: "690")]
    }

    // MARK: the chapter number

    /// The reader's pill: the site's number of the chapter «من» the last numbered one.
    /// a site's placeholder far past the chapter before it is not the novel's last chapter (QA 2.5 #63: «300/99999»)
    func testLastNumberLeavesOutAPlaceholder() {
        XCTAssertEqual(ChapterPlace.lastNumber(["1298", "1299", "1300", "99999"]), "1300")
        XCTAssertEqual(ChapterPlace.lastNumber(["3356", "3357", "3358"]), "3358")
        XCTAssertEqual(ChapterPlace.lastNumber(["40"]), "40")
        // the first chapters and the latest: real
        XCTAssertEqual(ChapterPlace.lastNumber(["1", "2", "3", "690"]), "690")
        XCTAssertEqual(ChapterPlace.lastNumber(["12", "13", "9999"]), "13")
        XCTAssertNil(ChapterPlace.lastNumber([]))
        // a thousand chapters, then extras numbered past three thousand (نادي الروايات, 2026-12-23)
        let run = { (top: Double) -> Double? in (Array(0...1018).map(Double.init) + [3149, 3150, 3151, 3152]).filter { $0 <= top }.max() }
        XCTAssertEqual(ChapterPlace.own("3152", count: 1024, run), "1018")
        XCTAssertEqual(ChapterPlace.own("1018", count: 1019, run), "1018")
        XCTAssertEqual(ChapterPlace.own("690", count: 4, { _ in 3 }), "690")
        XCTAssertEqual(ChapterPlace.own("2334", count: 300, { _ in 150 }), "2334", "the first ones and the latest: the latest is the novel's")
    }

    func testPillIsTheSitesNumber() {
        let p = ChapterPlace.of(list, at: 5)
        XCTAssertEqual(p?.pill, "690 من 690")
        XCTAssertEqual(p?.label, "الفصل 690")
        XCTAssertEqual(p?.loc, 690)
        XCTAssertEqual(ChapterPlace.of(list, at: 1)?.pill, "1 من 690")
    }

    /// A chapter without a number: its place in the list «من» the list's length, its title as its heading, and a
    /// note taken there placed at idx + 1 (the reader's own rule).
    func testChapterWithoutANumber() {
        let p = ChapterPlace.of(list, at: 3)
        XCTAssertEqual(p?.pill, "4 من 6")
        XCTAssertEqual(p?.label, "قصة جانبية")
        XCTAssertEqual(ChapterPlace.of(list, at: 0)?.label, "المقدمة")
        XCTAssertEqual(ChapterPlace.of(list, at: 0)?.loc, 1)
        XCTAssertEqual(ChapterPlace.of(list, at: 4)?.pill, "3 من 690", "the gap in idx changes nothing")
        XCTAssertNil(ChapterPlace.of(list, at: 9))
    }

    /// The library works it out from the database (the chapter, how many come before it, the last number); it must be
    /// what the reader works out from its whole list, for every chapter.
    func testOutsideEqualsInsideForEveryChapter() {
        let l = list
        let last = l.last(where: { $0.numbered })?.num
        for i in l.indices {
            XCTAssertEqual(ChapterPlace.make(cur: l[i], index: i, count: l.count, lastNumbered: last), ChapterPlace.of(l, at: i), "chapter \(i)")
        }
    }

    /// The book of a novel takes the reader's place: «ف 690 / 2334», «تابع · الفصل 690», the progress where the reader
    /// is (not the 5 chapters marked read), and a note taken from the library placed in chapter 690.
    func testBookSaysWhatTheReaderSays() {
        var b = Book(novelBook("رواية", saved: 0))
        NovelLibrary.apply(["total": 2334, "read": 5, "unread": 2329, "cur": 689, "curLabel": "الفصل 690", "curNum": "690", "lastNum": "2334",
                            "place": 690, "loc": 690], to: &b)
        XCTAssertEqual(b.posLabel, b.unit.abbr + " 690 / 2334")
        XCTAssertEqual(b.shortPos, "690/2334")
        XCTAssertEqual(b.pos, 690)
        XCTAssertEqual(NovelLibrary.hereChapter(b), 690)
        XCTAssertEqual(AppState(Library.empty()).readLabel(b), "تابع · الفصل 690")
        XCTAssertEqual(b.pct ?? 0, 690.0 / 2334.0, accuracy: 0.0001)
    }

    /// Never opened: where you are is the chapters marked read, as before.
    func testBeforeTheFirstChapterIsOpened() {
        var b = Book(novelBook("رواية", saved: 0))
        NovelLibrary.apply(["total": 40, "read": 3, "unread": 37], to: &b)
        XCTAssertEqual(b.pos, 3)
        XCTAssertEqual(AppState(Library.empty()).readLabel(b), "ابدأ القراءة")
    }

    // MARK: what is on the phone

    func testDownloadCounts() {
        let l = [ch(1, idx: 0, num: "1", read: true, saved: true), ch(2, idx: 1, num: "2", saved: true), ch(3, idx: 2, num: "3"),
                 ch(4, idx: 3, num: "4", locked: true), ch(5, idx: 4, num: "5", read: true)]
        XCTAssertEqual(NovelOffline.missing(l), [3, 5], "a locked chapter can't be downloaded")
        XCTAssertEqual(NovelOffline.ahead(l, current: 1), [3], "after where you are, unread, not on the phone")
        XCTAssertEqual(NovelOffline.ahead(l, current: nil), [3], "not started: every unread one")
        XCTAssertEqual(NovelOffline.readSaved(l), [1])
        XCTAssertEqual(NovelOffline.size(3_200_000), "3.2 م.ب")
        XCTAssertEqual(NovelOffline.size(400), "1 ك.ب")
    }

    /// «المحمّلة» in the library: web novels with chapters on the phone; not an EPUB (a file on the phone already),
    /// not a paper book. «رواية ويب» in the format filter.
    func testDownloadedFilterAndWebFormat() {
        var paper = Library.blankBook()
        paper.set("title", "ورقي")
        var s = Library.empty()
        s.set("books", objects: [novelBook("محمّلة", saved: 12, unread: 4), novelBook("بدون تحميل", saved: 0), novelBook("كتاب EPUB", saved: 30, epub: true), Library.fixBook(paper)])
        var st = AppState(Library.upgrade(s))
        XCTAssertEqual(st.books.filter(\.hasDownloads).map(\.title), ["محمّلة"])
        var f = st.settings.filter
        f.set("status", "dl")
        st.settings.filter = f
        XCTAssertEqual(st.libList(query: "").map(\.title), ["محمّلة"])
        f.set("status", "all")
        f.set("format", "web")
        st.settings.filter = f
        XCTAssertEqual(Set(st.libList(query: "").map(\.title)), ["محمّلة", "بدون تحميل"])
    }

    // MARK: taking a novel out of the library

    func testRemovalSteps() {
        let url = "https://kolnovel.com/series/x/"
        // kept downloads: it only stops being a library book
        var r = RemovalPlan.steps(source: "kolnovel", url: url, choice: RemovalChoice(), serverOn: true)
        XCTAssertEqual(r.now, [.unlink])
        XCTAssertEqual(r.later, [])
        // its downloads go: the novel goes, once the undo has passed
        r = RemovalPlan.steps(source: "kolnovel", url: url, choice: RemovalChoice(dropDownloads: true, stopFollowing: false), serverOn: true)
        XCTAssertEqual(r.later, [.deleteNovel])
        // the server stops following it only when there is a server
        r = RemovalPlan.steps(source: "kolnovel", url: url, choice: RemovalChoice(dropDownloads: false, stopFollowing: true), serverOn: true)
        XCTAssertEqual(r.later, [.stopFollowing(url)])
        r = RemovalPlan.steps(source: "kolnovel", url: url, choice: RemovalChoice(dropDownloads: false, stopFollowing: true), serverOn: false)
        XCTAssertEqual(r.later, [])
        // an EPUB: nothing downloaded to keep, nothing on the server; Jalees forgets the file's place (the file stays)
        r = RemovalPlan.steps(source: "epub", url: "epub:1", choice: RemovalChoice(dropDownloads: false, stopFollowing: true), serverOn: true)
        XCTAssertEqual(r.later, [.deleteNovel, .forgetFile])
        // an imported archive is not followed by the server
        r = RemovalPlan.steps(source: "archive", url: "archive:1", choice: RemovalChoice(dropDownloads: true, stopFollowing: true), serverOn: true)
        XCTAssertEqual(r.later, [.deleteNovel])
        XCTAssertFalse(RemovalPlan.followable("sample"))
        XCTAssertTrue(RemovalPlan.followable("wtrlab"))
    }

    // MARK: helpers

    private func novelBook(_ title: String, saved: Int, unread: Int = 0, epub: Bool = false) -> JSONObject {
        var o = Library.blankBook()
        o.set("title", title)
        o.set("format", epub ? "ebook" : "web")
        o.set("structure", "chapters")
        o["novel"] = .object(["id": .number(7), "site": .string(epub ? "epub" : "kolnovel"), "total": .number(40), "read": .number(0),
                              "unread": .number(40), "cur": .number(-1), "curLabel": .string(""),
                              "saved": .number(Double(saved)), "savedUnread": .number(Double(unread))])
        o["volumes"] = .array([.object(["id": .string("v"), "title": .string(""), "total": .number(40)])])
        return Library.fixBook(o)
    }
}
