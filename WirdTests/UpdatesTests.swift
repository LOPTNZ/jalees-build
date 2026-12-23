import XCTest
@testable import Wird

/// «التحديثات» by day and novel (2.7): what a card says, and what a tap opens.
final class UpdatesTests: XCTestCase {
    private func ch(_ n: Int, read: Bool = false, saved: Bool = false) -> UpdateItem.Chapter {
        .init(id: n, num: String(n), name: "الفصل \(n)", idx: n - 1, read: read, saved: saved)
    }
    private func item(_ l: [UpdateItem.Chapter], at: Int) -> UpdateItem {
        UpdateItem(day: Date(), novel: 1, book: "b", title: "ر", cover: "", chapters: l, at: at, atName: String(at + 1))
    }

    func testTheFirstNewOneWhenHeIsUpToThem() {
        // he has read 689 (its place is 688): 690 is next
        XCTAssertEqual(item([ch(690), ch(691)], at: 688).next?.num, "690")
        // 690 read since: 691
        XCTAssertEqual(item([ch(690, read: true), ch(691)], at: 689).next?.num, "691")
    }

    func testNothingFarAheadIsOpenedByATap() {
        XCTAssertNil(item([ch(690), ch(691)], at: 400).next, "he is at 401: a tap goes on from there")
        XCTAssertNil(item([ch(690, read: true)], at: 689).next)
    }

    func testWhatItSays() {
        XCTAssertEqual(item([ch(690)], at: 0).what, "الفصل 690".tr)
        XCTAssertTrue(item([ch(690), ch(691), ch(692)], at: 0).what.contains("690"))
        XCTAssertEqual(item([ch(1, read: true, saved: true)], at: 0).facts, "مقروءة".tr + " · " + "محمّلة".tr)
        XCTAssertEqual(item([ch(1), ch(2)], at: 0).facts, "")
    }
}
