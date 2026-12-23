import SwiftUI
import XCTest
@testable import Wird

/// The time read: only while there is reading, in one session until a long break.
@MainActor
final class ReadingClockTests: XCTestCase {
    private let t0 = Date(timeIntervalSince1970: 1_700_000_000)

    /// the reader's timer, every ten seconds from one time to another
    private func run(_ c: ReadingClock, _ from: Double, _ to: Double) { for s in stride(from: from, through: to, by: 10) { c.tick(t0 + s) } }

    func testAStillScreenStopsTheClock() {
        let c = ReadingClock(book: nil, novel: 0, now: t0) { 5 }
        run(c, 10, 120)
        XCTAssertEqual(c.draft.seconds, 120, accuracy: 0.1)
        XCTAssertTrue(c.running)
        run(c, 130, 400)
        // three still minutes: only the first of them was reading (and ten seconds, the timer's own step)
        XCTAssertFalse(c.running)
        XCTAssertEqual(c.draft.seconds, 70, accuracy: 0.1)
    }

    func testAShortBreakStaysInTheSession() {
        let c = ReadingClock(book: nil, novel: 0, now: t0) { 5 }
        run(c, 10, 100)
        c.away(t0 + 100)
        c.touch(t0 + 900)
        XCTAssertTrue(c.running)
        run(c, 910, 960)
        XCTAssertEqual(c.draft.seconds, 160, accuracy: 0.1, "the break itself is not reading")
        XCTAssertEqual(c.draft.start, t0.timeIntervalSince1970)
    }

    func testALongBreakBeginsAnother() {
        var at = 5
        let c = ReadingClock(book: nil, novel: 0, now: t0) { at }
        run(c, 10, 100)
        c.away(t0 + 100)
        at = 7
        c.touch(t0 + 100 + ReadingClock.breakAfter + 60)
        XCTAssertEqual(c.draft.seconds, 0)
        XCTAssertEqual(c.draft.from, 7)
        XCTAssertEqual(c.draft.start, t0.timeIntervalSince1970 + 100 + ReadingClock.breakAfter + 60)
    }
}

/// The history's days, and what a search leaves of them.
final class HistoryDayTests: XCTestCase {
    private let day = Calendar.current.startOfDay(for: Date())

    private func novel(_ title: String, _ chapters: [(String, String)]) -> HistoryItem {
        var it = HistoryItem(day: day, novel: title.count, book: "", title: title, last: day.timeIntervalSince1970 + 3600, minutes: 12)
        for (i, c) in chapters.enumerated() { it.chapters.append(HistoryItem.Chapter(id: i + 1, num: c.0, name: c.1, at: 0, secs: 60, idx: i)) }
        return it
    }

    func testSearchByNameOrChapter() {
        let d = HistoryDay(day: day, items: [novel("ظل العبد", [("747", "الفصل 747: المزاد")]), novel("القس المجنون الأخير", [("12", "الفصل 12: الباب")])])
        XCTAssertEqual(d.keeping(query: "", kind: 0)?.items.count, 2)
        XCTAssertEqual(d.keeping(query: "المزاد", kind: 0)?.items.map(\.title), ["ظل العبد"])
        XCTAssertEqual(d.keeping(query: "12", kind: 0)?.items.map(\.title), ["القس المجنون الأخير"])
        XCTAssertNil(d.keeping(query: "٩٩٩", kind: 0))
        XCTAssertNil(d.keeping(query: "", kind: 2), "no book was read outside the reader that day")
        XCTAssertEqual(d.minutes, 24)
    }

    func testWhatWasRead() {
        XCTAssertEqual(novel("أ", [("747", "الفصل 747: المزاد")]).what, "الفصل 747: المزاد")
        XCTAssertEqual(novel("أ", [("747", "الفصل 747"), ("760", "الفصل 760")]).what, "الفصول 747 إلى 760")
        XCTAssertEqual(novel("أ", [("", "مقدمة"), ("1", "الفصل 1")]).what, "مقدمة … الفصل 1")
        XCTAssertEqual(HistoryDay(day: day, items: []).name, "اليوم")
    }

    /// 90 written in the minutes' box is an hour and a half, not 59 minutes.
    func testHoursAndMinutes() {
        typealias T = HoursMinutes<EmptyView>
        XCTAssertEqual(T.total(0, 90), 90)
        XCTAssertEqual(T.total(1, 90), 150)
        XCTAssertEqual(T.total(-2, -5), 0)
        XCTAssertTrue(T.parts(90) == (1, 30))
        XCTAssertTrue(T.parts(25) == (0, 25))
        XCTAssertTrue(T.parts(.nan) == (0, 0))
        XCTAssertLessThanOrEqual(T.total(1e12, 1e12), 1e9)
    }
}
