import XCTest
@testable import Wird

/// EPUB chapters follow the table of contents (several files in one chapter, entries pointing into a file), and the
/// reader page's extraction cuts a file at those entries and keeps its pictures.
@MainActor
final class EpubStructureTests: XCTestCase {
    private let big: (String) -> Int = { _ in 5_000 }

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
}
