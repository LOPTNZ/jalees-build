import Foundation

/// The places left by jumping (the chapter list, the slider, search, a note's place): back to where he was reading, and
/// forward again. Two jumps in a row are one absence: back goes to the page he was reading, not to the stop between
/// (his note of 2026-12-23), and every stop stays in the list a hold opens. The way back is offered three minutes after the
/// last jump and then leaves the screen (his note of 2027-01-01: for good, it would be in the way); the places it led to
/// stay in the list for a day, seen with the next jump.
struct ReaderTrail: Codable, Equatable {
    struct Spot: Codable, Equatable {
        var ch: Int, p: Int, o: Double
        /// when he left it (seconds since 1970)
        var at = 0.0
    }
    private(set) var back: [Spot] = []
    private(set) var fwd: [Spot] = []
    /// stops on the way that he did not stay at
    private(set) var stops: [Spot] = []
    /// where the last jump landed, and when; nil once he reads there
    private var landed: Spot?

    static let glance = 180.0, keep = 86_400.0
    /// (JALEES_TRAIL: the walk that waits for it to leave cannot wait three minutes)
    static let offered = Double(ProcessInfo.processInfo.environment["JALEES_TRAIL"] ?? "") ?? 180

    var isEmpty: Bool { back.isEmpty && fwd.isEmpty }
    var places: [Spot] { (back + stops + fwd).sorted { $0.at > $1.at } }

    mutating func jump(from here: Spot, now: Double) {
        var h = here
        h.at = now
        // the place he jumps from is the last jump's landing, a moment ago: a glance, and not where he was reading
        if let l = landed, l.ch == here.ch, now - l.at < Self.glance, !back.isEmpty { stops = Self.adding(h, to: stops) } else { back = Self.adding(h, to: back) }
        fwd.removeAll()
        landed = nil
    }

    mutating func land(_ ch: Int, now: Double) { landed = Spot(ch: ch, p: 0, o: 0, at: now) }

    /// the chapter he landed in was read to its end: he is reading here now
    mutating func read(_ ch: Int) { if landed?.ch == ch { landed = nil } }

    mutating func goBack(from here: Spot, now: Double) -> Spot? {
        guard let r = Self.step(back, fwd, here, now) else { return nil }
        back = r.from; fwd = r.to; landed = nil
        return r.spot
    }
    mutating func goForward(from here: Spot, now: Double) -> Spot? {
        guard let r = Self.step(fwd, back, here, now) else { return nil }
        fwd = r.from; back = r.to; landed = nil
        return r.spot
    }

    /// one of the list: the place he is at is kept behind him
    mutating func go(to s: Spot, from here: Spot, now: Double) {
        back.removeAll { $0 == s }; fwd.removeAll { $0 == s }; stops.removeAll { $0 == s }
        var h = here
        h.at = now
        back = Self.adding(h, to: back)
        landed = nil
    }

    /// when the way back stops being offered; nil when none is
    var ends: Double? { isEmpty ? nil : places.first.map { $0.at + Self.offered } }

    /// Three minutes after the last jump (or step back) he has settled: nothing to go back to any more, and the next jump
    /// starts from there. True when something was put away.
    @discardableResult
    mutating func settle(now: Double) -> Bool {
        guard let e = ends, now >= e else { return false }
        stops = Array((stops + back + fwd).sorted { $0.at < $1.at }.suffix(20))
        back = []; fwd = []; landed = nil
        return true
    }

    /// what is a day old goes, and so does a chapter the novel no longer has
    mutating func clean(now: Double, has: (Int) -> Bool) {
        func ok(_ s: Spot) -> Bool { now - s.at < Self.keep && has(s.ch) }
        back = back.filter(ok); fwd = fwd.filter(ok); stops = stops.filter(ok)
    }

    private static func same(_ a: Spot, _ b: Spot) -> Bool { a.ch == b.ch && abs(a.p - b.p) < 3 }

    private static func step(_ from: [Spot], _ to: [Spot], _ here: Spot, _ now: Double) -> (spot: Spot, from: [Spot], to: [Spot])? {
        var from = from, to = to, h = here
        // (a place he is already at is no step)
        while let s = from.last, same(s, here) { from.removeLast() }
        guard let s = from.popLast() else { return nil }
        h.at = now
        if to.last.map({ !same($0, h) }) ?? true { to.append(h) }
        return (s, from, to)
    }

    private static func adding(_ s: Spot, to l: [Spot]) -> [Spot] { Array((l.filter { !same($0, s) } + [s]).suffix(20)) }
}
