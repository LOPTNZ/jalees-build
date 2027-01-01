import XCTest
@testable import Wird

/// The reader's way back after jumps (his note of 2026-12-23).
final class TrailTests: XCTestCase {
    private func at(_ ch: Int, _ p: Int = 0) -> ReaderTrail.Spot { .init(ch: ch, p: p, o: 0) }

    func testTwoJumpsGoBackToWhereHeWasReading() {
        var t = ReaderTrail()
        t.jump(from: at(690, 40), now: 1000); t.land(5, now: 1000)
        t.jump(from: at(5), now: 1020); t.land(720, now: 1020)
        // the glance at 5 is not the place he was reading
        XCTAssertEqual(t.back.map(\.ch), [690])
        XCTAssertEqual(t.places.map(\.ch), [5, 690])
        let b = t.goBack(from: at(720), now: 1030)
        XCTAssertEqual(b?.ch, 690); XCTAssertEqual(b?.p, 40)
        // and forward again to where he jumped
        XCTAssertEqual(t.fwd.map(\.ch), [720])
        XCTAssertEqual(t.goForward(from: at(690, 40), now: 1040)?.ch, 720)
        XCTAssertEqual(t.back.last?.ch, 690)
    }

    func testAPlaceHeStayedAtIsAPlace() {
        var t = ReaderTrail()
        t.jump(from: at(690), now: 1000); t.land(5, now: 1000)
        t.jump(from: at(5, 60), now: 1000 + ReaderTrail.glance + 1); t.land(720, now: 1300)
        XCTAssertEqual(t.back.map(\.ch), [690, 5])
        // read to its end at once: also a place
        var r = ReaderTrail()
        r.jump(from: at(690), now: 1000); r.land(5, now: 1000); r.read(5)
        r.jump(from: at(5, 99), now: 1010)
        XCTAssertEqual(r.back.map(\.ch), [690, 5])
    }

    func testBackAtTheSamePlaceIsNoStep() {
        var t = ReaderTrail()
        t.jump(from: at(10), now: 1); t.jump(from: at(20), now: 2)
        XCTAssertEqual(t.goBack(from: at(20, 1), now: 3)?.ch, 10)
        XCTAssertNil(t.goBack(from: at(10), now: 4))
    }

    func testPickedFromTheList() {
        var t = ReaderTrail()
        t.jump(from: at(690), now: 1000); t.land(5, now: 1000)
        t.jump(from: at(5), now: 1010); t.land(720, now: 1010)
        let five = t.places.first { $0.ch == 5 }!
        t.go(to: five, from: at(720), now: 1020)
        XCTAssertEqual(t.back.map(\.ch), [690, 720])
        XCTAssertFalse(t.places.contains(five))
    }

    func testTheWayBackLeavesAfterThreeMinutes() {
        var t = ReaderTrail()
        t.jump(from: at(690, 40), now: 1000); t.land(5, now: 1000)
        XCTAssertEqual(t.ends, 1180)
        XCTAssertFalse(t.settle(now: 1179)); XCTAssertEqual(t.back.map(\.ch), [690])
        // another jump, or a step back, and the three minutes begin again
        t.jump(from: at(5), now: 1100); t.land(720, now: 1100)
        XCTAssertEqual(t.ends, 1280, "counted from the last jump"); XCTAssertEqual(t.back.map(\.ch), [690])
        _ = t.goBack(from: at(720), now: 1150)
        XCTAssertEqual(t.ends, 1330)
        XCTAssertTrue(t.settle(now: 1330))
        XCTAssertTrue(t.isEmpty); XCTAssertNil(t.ends)
        XCTAssertNil(t.goBack(from: at(690), now: 1331))
        // the places are still in the list the next jump's pill opens, and that jump goes back to where he is now
        XCTAssertEqual(Set(t.places.map(\.ch)), [5, 720])
        t.jump(from: at(700), now: 2000)
        XCTAssertEqual(t.back.map(\.ch), [700])
    }

    func testADayLaterItIsForgotten() {
        var t = ReaderTrail()
        t.jump(from: at(1), now: 0); t.jump(from: at(2), now: ReaderTrail.keep)
        t.clean(now: ReaderTrail.keep + 5) { _ in true }
        XCTAssertEqual(t.places.map(\.ch), [2])
        t.clean(now: ReaderTrail.keep + 6) { $0 != 2 }
        XCTAssertTrue(t.isEmpty)
    }
}
