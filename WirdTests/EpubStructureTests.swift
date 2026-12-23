import XCTest
@testable import Wird

/// EPUB chapters follow the table of contents (several files in one chapter, entries pointing into a file), and the
/// reader page's extraction cuts a file at those entries and keeps its pictures.
@MainActor
final class EpubStructureTests: XCTestCase {
    private let big: (String) -> Int = { _ in 5_000 }

    /// The hidden page that reads the books starts slowly on a build machine just made (a minute, once): it is waited for
    /// here, so each test is about the book and not about that machine.
    override func setUp() async throws {
        for _ in 0..<12 {
            if (try? await SourceEngine.shared.run("epub", "chapter", html: "<body><p>س</p></body>", url: "wirdapp://app/epub/none/a.xhtml")) != nil { return }
        }
    }

    func testChaptersSplitAcrossSeveralFilesBecomeOneChapter() {
        let spine = ["T/a1.xhtml", "T/a2.xhtml", "T/a3.xhtml", "T/b1.xhtml", "T/b2.xhtml"]
        let toc = [EpubTocEntry(path: "T/a1.xhtml", frag: nil, title: "الأول"), EpubTocEntry(path: "T/b1.xhtml", frag: nil, title: "الثاني")]
        let plan = EpubStore.plan(spine: spine, toc: toc, size: big)
        XCTAssertEqual(plan.map(\.title), ["الأول", "الثاني"])
        XCTAssertEqual(plan[0].spec.files, ["T/a1.xhtml", "T/a2.xhtml", "T/a3.xhtml"])
        XCTAssertEqual(plan[1].spec.files, ["T/b1.xhtml", "T/b2.xhtml"])
    }

    func testFilesBeforeTheFirstEntryFormTheBeginning() {
        let spine = ["cover.xhtml", "title.xhtml", "c1.xhtml", "c2.xhtml"]
        let toc = [EpubTocEntry(path: "c1.xhtml", frag: nil, title: "١"), EpubTocEntry(path: "c2.xhtml", frag: nil, title: "٢")]
        let plan = EpubStore.plan(spine: spine, toc: toc, size: big)
        XCTAssertEqual(plan.map(\.title), ["البداية", "١", "٢"])
        XCTAssertEqual(plan[0].spec.files, ["cover.xhtml", "title.xhtml"])
    }

    func testEntriesWithFragmentsSplitAFile() {
        let spine = ["f1.xhtml", "f2.xhtml"]
        let toc = [EpubTocEntry(path: "f1.xhtml", frag: "c1", title: "A"), EpubTocEntry(path: "f1.xhtml", frag: "c2", title: "B"),
                   EpubTocEntry(path: "f2.xhtml", frag: "c3", title: "C")]
        let plan = EpubStore.plan(spine: spine, toc: toc, size: big)
        XCTAssertEqual(plan.map(\.title), ["البداية", "A", "B", "C"])
        XCTAssertEqual(plan[0].spec, EpubSpec(files: ["f1.xhtml"], from: nil, to: "c1"))
        XCTAssertEqual(plan[1].spec, EpubSpec(files: ["f1.xhtml"], from: "c1", to: "c2"))
        XCTAssertEqual(plan[2].spec, EpubSpec(files: ["f1.xhtml", "f2.xhtml"], from: "c2", to: "c3"))
        XCTAssertEqual(plan[3].spec, EpubSpec(files: ["f2.xhtml"], from: "c3", to: nil))
    }

    func testAnEmptyPartPageJoinsTheNextChapter() {
        let spine = ["part1.xhtml", "c1.xhtml", "c2.xhtml"]
        let toc = [EpubTocEntry(path: "part1.xhtml", frag: nil, title: "الجزء الأول"), EpubTocEntry(path: "c1.xhtml", frag: nil, title: "١"),
                   EpubTocEntry(path: "c2.xhtml", frag: nil, title: "٢")]
        let plan = EpubStore.plan(spine: spine, toc: toc, size: { $0 == "part1.xhtml" ? 0 : 3_000 })
        XCTAssertEqual(plan.map(\.title), ["١", "٢"])
        XCTAssertEqual(plan[0].spec.files, ["part1.xhtml", "c1.xhtml"])
    }

    func testWithoutATableOfContentsTinyFilesAreGrouped() {
        let spine = (1...10).map { "p\($0).xhtml" }
        let plan = EpubStore.plan(spine: spine, toc: [], size: { _ in 800 })
        XCTAssertEqual(plan.count, 3)   // 4 files + 4 files + the last 2
        XCTAssertEqual(plan.flatMap(\.spec.files), spine)
    }

    func testSpecRoundTripAndTheOldBarePath() {
        let s = EpubSpec(files: ["a/b c.xhtml", "a/d.xhtml"], from: "x1", to: "y2")
        XCTAssertEqual(EpubSpec(s.encoded), s)
        let old = EpubSpec("OEBPS/Text/two b.xhtml")
        XCTAssertEqual(old, EpubSpec(files: ["OEBPS/Text/two b.xhtml"]))
        XCTAssertEqual(old.encoded, "OEBPS/Text/two b.xhtml")
    }

    func testNavTocKeepsOnlyTheTocWithFragmentsAndTitles() {
        let nav = """
        <html xmlns:epub="http://www.idpf.org/2007/ops"><body>
        <nav epub:type="toc"><ol><li><a href="Text/c1.xhtml">One &amp; only</a></li><li><a href="Text/c2.xhtml#s2"><span>Two</span></a></li></ol></nav>
        <nav epub:type="landmarks"><ol><li><a href="Text/c1.xhtml">Start</a></li></ol></nav>
        </body></html>
        """
        let e = EpubTOC.fromNav(Data(nav.utf8), base: "OEBPS")
        XCTAssertEqual(e, [EpubTocEntry(path: "OEBPS/Text/c1.xhtml", frag: nil, title: "One & only"),
                           EpubTocEntry(path: "OEBPS/Text/c2.xhtml", frag: "s2", title: "Two")])
    }

    func testNCXPointsInReadingOrder() {
        let ncx = """
        <ncx><navMap>
        <navPoint><navLabel><text>Part</text></navLabel><content src="p.xhtml"/>
          <navPoint><navLabel><text>Child</text></navLabel><content src="c.xhtml#k"/></navPoint></navPoint>
        </navMap></ncx>
        """
        let e = EpubTOC.fromNCX(Data(ncx.utf8), base: "")
        XCTAssertEqual(e.map(\.title), ["Part", "Child"])
        XCTAssertEqual(e[1].frag, "k")
    }

    // MARK: what the reader page makes of a file

    private let page = "wirdapp://app/epub/book/OEBPS/Text/ch1.xhtml"

    func testAFileIsCutAtTheEntriesFragments() async throws {
        let html = """
        <html><body><h2 id="c1">First</h2><p>one a</p><p>one b</p><h2 id="c2">Second</h2><p>two a</p><div><p>two b</p></div></body></html>
        """
        let (_, first) = try await EpubStore.paragraphs(html: html, url: page + "#jfrom=c1&jto=c2") { _ in nil }
        XCTAssertEqual(first, ["one a", "one b"])   // the heading is the chapter's title, not a paragraph
        let (_, second) = try await EpubStore.paragraphs(html: html, url: page + "#jfrom=c2") { _ in nil }
        XCTAssertEqual(second, ["two a", "two b"])
        let (_, head) = try await EpubStore.paragraphs(html: html, url: page + "#jto=c1") { _ in nil }
        XCTAssertTrue(head.isEmpty)
    }

    /// Calibre's books put the contents' anchor inside the heading: the heading's words are still the title
    func testAnAnchorInsideTheHeadingKeepsTheHeading() async throws {
        let html = """
        <html><body><h2><a id="c1"></a>First</h2><p>one a</p><h2><a id="c2"></a>Second</h2><p><span id="x"></span>two a</p></body></html>
        """
        let (_, first) = try await EpubStore.paragraphs(html: html, url: page + "#jfrom=c1&jto=c2") { _ in nil }
        XCTAssertEqual(first, ["one a"])
        let (_, second) = try await EpubStore.paragraphs(html: html, url: page + "#jfrom=c2") { _ in nil }
        XCTAssertEqual(second, ["two a"])
        let (_, para) = try await EpubStore.paragraphs(html: html, url: page + "#jfrom=x") { _ in nil }
        XCTAssertEqual(para, ["two a"])   // an anchor inside a paragraph: that paragraph is the first
    }

    func testPicturesArriveAsParagraphsWithTheirOwnAddress() async throws {
        let html = """
        <html><body><div><svg xmlns:xlink="http://www.w3.org/1999/xlink" viewBox="0 0 600 800"><image width="600" height="800" xlink:href="../Images/cover big.jpg"/></svg></div>
        <p>Text</p><p><img src="../Images/tiny.png" width="8" height="8" alt=""/></p></body></html>
        """
        let (_, paras) = try await EpubStore.paragraphs(html: html, url: page) { _ in nil }
        let pics = paras.filter { $0.hasPrefix("\u{FFFC}img:") }
        XCTAssertEqual(pics.count, 2)
        XCTAssertTrue(pics[0].hasSuffix("/OEBPS/Images/cover%20big.jpg"))
        XCTAssertTrue(pics[1].hasSuffix("/OEBPS/Images/tiny.png"))
        XCTAssertTrue(paras.contains("Text"))
    }

    /// A book's own line (<hr>) stands before the paragraph after it and is no paragraph; one at the start or the end is none.
    func testABooksOwnLinesStandBesideItsParagraphs() async throws {
        let html = "<html><body><h2>عنوان</h2><hr/><p>أول</p><p>ثانٍ</p><hr/><p>ثالث</p><hr/></body></html>"
        let (title, paras, _, lines) = try await EpubStore.paragraphsWithLook(html: html, url: page) { _ in nil }
        XCTAssertEqual(title, "عنوان")
        XCTAssertEqual(paras.filter { !$0.hasPrefix(EpubStore.notesPrefix) }, ["أول", "ثانٍ", "ثالث"])
        XCTAssertEqual(lines, [2])
    }

    /// 2.5.1: a section drawn with its book's stylesheet gives each paragraph the book's look (a centred line, a big bold
    /// one, a heading the book keeps as small as its text and at the start), sizes against the book's usual paragraph
    func testTheBooksOwnLookComesWithTheParagraphs() async throws {
        let html = """
        <html dir="rtl"><head><style>
        body { font-size: 14px } p { font-size: 1em } .c { text-align: center } h3 { font-size: 1em; font-weight: normal; text-align: right }
        .big { font-size: 1.5em; font-weight: bold }
        </style></head><body><h3>(كلمة موجهة من المؤلف)</h3><p>نص أول طويل نوعًا ما ليكون هو الحجم الغالب في الصفحة.</p>
        <p class="c">١</p><p class="big">سطر كبير</p><p>نص ثانٍ طويل أيضًا حتى يغلب حجمه.</p></body></html>
        """
        let (title, paras, look, _) = try await EpubStore.paragraphsWithLook(html: html, url: page) { _ in nil }
        XCTAssertEqual(title, "(كلمة موجهة من المؤلف)")
        XCTAssertEqual(paras.count, 4)
        XCTAssertEqual(paras.first, "نص أول طويل نوعًا ما ليكون هو الحجم الغالب في الصفحة.")
        let p = (look?["p"] as? [String: Any]) ?? [:]
        func at(_ i: Int) -> [String: Any]? { p[String(i)] as? [String: Any] }
        XCTAssertNil(at(0), "the usual paragraph has no look of its own")
        XCTAssertEqual(at(1)?["a"] as? String, "c", "«١» centred, as the book does")
        XCTAssertEqual((at(2)?["z"] as? NSNumber)?.doubleValue ?? 0, 1.5, accuracy: 0.01)
        XCTAssertEqual((at(2)?["b"] as? NSNumber)?.intValue, 1)
        let t = look?["t"] as? [String: Any]
        XCTAssertNotNil(t, "the title was the first paragraph: its look comes apart")
        XCTAssertNil(t?["z"]); XCTAssertNil(t?["b"]); XCTAssertNil(t?["a"])
    }

    /// 2.7: a book's own fonts and its titles' colour come with the section's look, and an older kept section is read again.
    func testBookFontsAndColours() async throws {
        let html = """
        <html><head><style>@font-face{font-family:"Book Text";src:url(../Fonts/t.woff2)} @font-face{font-family:'Titles';font-weight:600;src:url("../Fonts/k.woff2") format("woff2")}
        body{direction:rtl;font-family:"Book Text",serif} h2{font-family:Titles,sans-serif;color:#e8731a} h1{color:#222}</style></head>
        <body><h1>الباب الأول</h1><p>كان المساء هادئًا حين فتح سالم الكتاب أول مرة.</p><h2>عنوان بلون</h2><p>قرأ السطر الأول مرتين، ثم ابتسم.</p></body></html>
        """
        let (_, paras, look, _) = try await EpubStore.paragraphsWithLook(html: html, url: "wirdapp://app/epub/none/OEBPS/Text/a.xhtml") { _ in nil }
        XCTAssertEqual(look?["f"] as? String, "Book Text")
        let fonts = (look?["fonts"] as? [[String: Any]]) ?? []
        XCTAssertEqual(fonts.compactMap { $0["u"] as? String }, ["wirdapp://app/epub/none/OEBPS/Fonts/t.woff2", "wirdapp://app/epub/none/OEBPS/Fonts/k.woff2"])
        let at = String(paras.firstIndex(of: "عنوان بلون") ?? -1)
        let title = (look?["p"] as? [String: Any])?[at] as? [String: Any]
        XCTAssertEqual(title?["f"] as? String, "Titles")
        XCTAssertEqual(title?["c"] as? String, "#e8731a")
        XCTAssertNil((look?["t"] as? [String: Any])?["c"], "a dark gray is the page's own ink")
        let old = ChapterText(title: "", paras: ["س", EpubStore.notesPrefix + "{\"_look\":\"{\\\"p\\\":{}}\"}"], removed: 0, breaks: [])
        XCTAssertFalse(EpubStore.hasLook(old), "kept before 2.7: read once more from its book")
    }

    /// A page's letters, counted byte by byte: spaces as one, no scripts or styles, a share for a picture.
    func testLetters() {
        func n(_ h: String) -> Int { EpubStore.letters([UInt8](h.utf8)) }
        XCTAssertEqual(n("<html><head><title>اسم</title></head><body class='a'><p>أهلا  بك</p>\n<p>هنا</p></body></html>"), 11)
        XCTAssertEqual(n("<html><head><title>اسم</title></head><body><style>p{a:b}</style><script>if(a<b){}</script></body></html>"), 0)
        XCTAssertEqual(n("<body><p><IMG src='a.jpg'/></p></body>"), 200)
        XCTAssertEqual(n("<body><imgx/></body>"), 0)
        XCTAssertEqual(n(""), 0)
        XCTAssertEqual(n("<body"), 0)
    }

    /// «من فصل … إلى فصل …» in the EPUB he makes: by the chapters' own numbers.
    func testExportRange() {
        var all: [ChapterRow] = []
        for i in 0..<10 {
            let num: String = i == 0 ? "" : String(i + 99), title: String = i == 0 ? "مقدمة" : ""
            let row: [String: Any] = ["id": Int64(i), "novel": Int64(1), "idx": Int64(i), "num": num, "title": title]
            all.append(ChapterRow(row: row))
        }
        XCTAssertEqual(EpubExport.range(all, 101, 103), 2...4)
        XCTAssertEqual(EpubExport.range(all, 103, 101), 2...4)     // typed the other way round
        XCTAssertEqual(EpubExport.range(all, 1, 102), 0...3)       // no chapter 1: the first place
        XCTAssertEqual(EpubExport.range(all, 105, 9999), 6...9)
        XCTAssertEqual(EpubExport.range([], 1, 5), 0...0)
    }
}
