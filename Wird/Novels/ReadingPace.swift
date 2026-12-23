import Foundation

/// «كم باقي؟» (2.7): the time left in the chapter and the novel at the pace he really reads, from the time the reading clock
/// kept for each chapter and the length of its text. Nothing is said before there is enough to say it from.
enum ReadingPace {
    struct Sample { let chars: Double, secs: Double }

    /// Characters a minute, or nil. The slowest and the quickest tenth are left out: a chapter left open, one skimmed.
    static func rate(_ l: [Sample]) -> Double? {
        // (between a slow reading aloud and a very quick eye)
        let ok = l.filter { $0.secs >= 40 && $0.chars >= 400 && (150...9000).contains($0.chars / $0.secs * 60) }
        guard ok.count >= 3 else { return nil }
        let s = ok.sorted { $0.chars / $0.secs < $1.chars / $1.secs }, cut = s.count / 10
        let m = s.dropFirst(cut).dropLast(cut)
        return m.reduce(0) { $0 + $1.chars } / m.reduce(0) { $0 + $1.secs } * 60
    }

    /// The last chapters read to their end in this novel; too few, in any novel.
    static func rate(novel: Int) -> Double? {
        func read(_ one: Bool) -> [Sample] {
            DB.shared.query("""
            SELECT LENGTH(t.paras) AS n, SUM(h.secs) AS s, MAX(h.at) AS a FROM history h
            JOIN chapters c ON c.id = h.chapter AND c.read = 1 JOIN texts t ON t.chapter = h.chapter
            \(one ? "WHERE h.novel = \(novel)" : "") GROUP BY h.chapter HAVING s > 0 ORDER BY a DESC LIMIT 40
            """).map { Sample(chars: $0.dbl("n"), secs: $0.dbl("s")) }
        }
        return rate(read(true)) ?? rate(read(false))
    }

    /// The minutes left in the novel after `index` (this chapter's own part is counted from `part`, 0 to 1 read).
    static func left(_ novel: Int, chapters: Int, index: Int, part: Double = 0) -> Double? {
        guard index < chapters, let r = rate(novel: novel),
              let n = DB.shared.query("SELECT AVG(n) AS n FROM (SELECT LENGTH(t.paras) AS n FROM texts t JOIN chapters c ON c.id = t.chapter WHERE c.novel = ? ORDER BY c.idx DESC LIMIT 60)", [novel]).first?.dbl("n"), n > 0 else { return nil }
        return (Double(chapters - index - 1) + max(0, 1 - part)) * n / r
    }

    /// «7 دقائق», «نحو ساعتين», «نحو 38 ساعة»: a long time is not given to the minute.
    static func say(_ minutes: Double) -> String {
        if minutes < 1 { return "أقل من دقيقة".tr }
        if minutes < 60 { return Words.cnt(minutes.rounded(), Words.minutes) }
        if minutes < 600 { return Words.fmtMin((minutes / 5).rounded() * 5) }
        return Words.cnt((minutes / 60).rounded(), Words.hours)
    }
}
