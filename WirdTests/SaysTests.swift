import XCTest
@testable import Wird

/// How names are said (2.7)
final class SaysTests: XCTestCase {
    private let lin = Say(name: "لين شاو", say: "لِينْ شَاوْ"), mo = Say(name: "مو", say: "مُو")

    func testANameIsSaidItsWay() {
        XCTAssertEqual(Says.apply("وَقَفَ لِينٌ شَاوٌ هُنَا", [lin]), "وَقَفَ لِينْ شَاوْ هُنَا")
        XCTAssertEqual(Says.apply("قال لين شاو.", [lin]), "قال لِينْ شَاوْ.")
    }

    func testJoinedLettersStay() {
        XCTAssertEqual(Says.apply("وَلِلِين شاو سيف", [lin]), "وَلِلِينْ شَاوْ سيف")
        XCTAssertEqual(Says.apply("فَلين شاو", [lin]), "فَلِينْ شَاوْ")
    }

    func testWholeWordsOnly() {
        XCTAssertEqual(Says.apply("مَوْتُ الشيخِ", [mo]), "مَوْتُ الشيخِ")
        XCTAssertEqual(Says.apply("الشيخ مو يانغ", [mo]), "الشيخ مُو يانغ")
    }

    func testOnlyANameWithItsOwnLettersIsLearnt() {
        XCTAssertTrue(Says.good(lin))
        XCTAssertFalse(Says.good(Say(name: "لين شاو", say: "لِينْ شُو")), "other letters")
        XCTAssertFalse(Says.good(Say(name: "لين", say: "لين")), "no vowels at all")
        XCTAssertEqual(Says.plain("لِينْ شَاوْ"), "لين شاو")
    }
}

/// A pack read line by line, whatever its size (server/pack.js)
final class GzipLinesTests: XCTestCase {
    func testLinesOfAPack() throws {
        // «{"a":1}\n{"a":"لين"}\n» as Node's gzip writes it
        let b = "H4sIAAAAAAAAAKtWSlSyMqzlqgbRSjdbbnbdbFOq5QIARkstbxcAAAA="
        guard let d = Data(base64Encoded: b) else { return XCTFail("the sample") }
        let f = FileManager.default.temporaryDirectory.appendingPathComponent("lines.gz")
        try d.write(to: f)
        var got: [String] = []
        GzipLines.read(f) { got.append(String(decoding: $0, as: UTF8.self)) }
        XCTAssertEqual(got, ["{\"a\":1}", "{\"a\":\"لين\"}"])
    }
}
