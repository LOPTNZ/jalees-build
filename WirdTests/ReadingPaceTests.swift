import XCTest
@testable import Wird

/// «كم باقي؟» (2.7)
final class ReadingPaceTests: XCTestCase {
    func testHisOwnPace() {
        let s = ReadingPace.Sample(chars: 6000, secs: 400)      // 900 characters a minute
        XCTAssertNil(ReadingPace.rate([s, s]), "two chapters are too few to say")
        XCTAssertEqual(ReadingPace.rate([s, s, s])!, 900, accuracy: 0.1)
        // one left open for an hour and one skipped through do not count
        XCTAssertEqual(ReadingPace.rate([s, s, s, .init(chars: 6000, secs: 36_000), .init(chars: 6000, secs: 12)])!, 900, accuracy: 0.1)
        // the quickest and the slowest tenth are left out
        let many = Array(repeating: s, count: 18) + [ReadingPace.Sample(chars: 6000, secs: 60), ReadingPace.Sample(chars: 6000, secs: 2000)]
        XCTAssertEqual(ReadingPace.rate(many)!, 900, accuracy: 0.1)
    }

    func testHowItIsSaid() {
        XCTAssertEqual(ReadingPace.say(0.4), "أقل من دقيقة".tr)
        XCTAssertEqual(ReadingPace.say(7.2), Words.cnt(7, Words.minutes))
        XCTAssertEqual(ReadingPace.say(2280), Words.cnt(38, Words.hours))
    }
}
