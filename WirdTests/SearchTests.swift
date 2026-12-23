import XCTest
@testable import Wird

/// «بحث في الرواية» finds the words as the page shows them (TextSearch; the page's half is tools/tests/find.js).
final class SearchTests: XCTestCase {
    private func found(_ q: String, _ p: String) -> [SearchHit] { TextSearch.hits(TextSearch.fold(q).text, in: p, chapter: 1, para: 0) }

    func testLettersAreComparedLoosely() {
        XCTAssertEqual(found("اميليا", "قالت إميليا، وضحكت اميليا.").map(\.match), ["إميليا", "اميليا"])
        XCTAssertEqual(found("أهلاً", "أهلًا وسهلًا").map(\.match), ["أهلًا"], "the last letter's marks go with it")
        XCTAssertEqual(found("747", "الفصل ٧٤٧").map(\.match), ["٧٤٧"])
        XCTAssertEqual(found("don't", "I Don’t know").map(\.match), ["Don’t"])
        XCTAssertEqual(found("كبير", "كبيــر").map(\.match), ["كبيــر"])
        XCTAssertTrue(found("سيد", "لا شيء هنا").isEmpty)
    }

    func testPlacesAreCountedInTheirParagraph() {
        let h = found("سيد", "سيد عظيم وسيد كبير وسيد")
        XCTAssertEqual(h.map(\.nth), [0, 1, 2])
        XCTAssertEqual(h[0].before, "")
        XCTAssertEqual(h[1].before, "سيد عظيم و")
        XCTAssertEqual(h[2].after, "")
    }

    func testLongParagraphsAreCutAroundTheWords() {
        let h = found("هنا", String(repeating: "كلام طويل ", count: 20) + "هنا" + String(repeating: " وبعده كلام", count: 20))
        XCTAssertEqual(h.count, 1)
        XCTAssertTrue(h[0].before.hasPrefix("…") && h[0].before.count <= 42)
        XCTAssertTrue(h[0].after.hasSuffix("…") && h[0].after.count <= 62)
    }

    /// a name a rule writes is looked for in the site's text by the word it changes, through two rules too
    func testNamesTheRulesWrite() {
        func rule(_ a: String, _ b: String) -> ReplaceRule { var r = ReplaceRule(); r.from = a; r.to = b; return r }
        func words(_ q: String, _ r: [ReplaceRule]) -> [String] { TextSearch.needles(q, rules: r).map { String(decoding: $0, as: UTF16.self) } }
        XCTAssertEqual(words("إميليا", []), ["اميليا"])
        XCTAssertEqual(Set(words("قالت إميليا", [rule("اميريا", "إميليا")])), ["قالت اميليا", "قالت اميريا"])
        XCTAssertTrue(words("إمي", [rule("اميريا", "إميليا")]).contains("اميريا"), "part of the name")
        XCTAssertTrue(words("السيد", [rule("اللورد", "النبيل"), rule("النبيل", "السيد")]).contains("اللورد"))
        var off = rule("اميريا", "إميليا")
        off.on = false
        XCTAssertEqual(words("إميليا", [off]), ["اميليا"])
        // two rules that undo each other do not go round for ever
        XCTAssertLessThan(words("نار", [rule("نار", "نار"), rule("نور", "نار"), rule("نار", "نور")]).count, 10)
    }

    func testWhereWordsAre() {
        let t = Array("ababab".utf16)
        XCTAssertEqual(TextSearch.index(of: Array("ab".utf16), in: t, from: 1), 2)
        XCTAssertEqual(TextSearch.index(of: Array("abc".utf16), in: t), -1)
        XCTAssertEqual(TextSearch.index(of: [], in: t), -1)
        XCTAssertEqual(TextSearch.index(of: Array("abababab".utf16), in: t), -1)
    }
}
