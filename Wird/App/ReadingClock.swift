import UIKit

/// The time really read in a reader (a novel, an EPUB, a PDF), as a session of the library's.
///
/// It counts only while there is reading: three still minutes stop it and only the first of them is kept, a locked phone
/// stops it at once, and it goes on by itself (his answers, round 2, س8.1). A short break stays in the same session; after
/// half an hour away the next page begins a new one, so tonight's reading and tomorrow's are each on their own day.
///
/// The session is written down as it goes (it was saved only by closing the book: hours were lost when the system closed
/// Jalees behind his back while the book was still open). What was left unfinished is saved the next time Jalees opens.
@MainActor
final class ReadingClock {
    struct Draft: Codable, Equatable {
        var book: String
        /// when it began (seconds since 1970), and the seconds read
        var start: Double
        var seconds: Double
        /// where it began: chapters read (a novel, an EPUB) or pages (a PDF)
        var from: Int
        /// the novel, or 0 for a PDF
        var novel: Int
    }

    static let still: TimeInterval = 180, breakAfter: TimeInterval = 1800
    private static let key = "reading.draft"

    private(set) var draft: Draft
    private(set) var running = true
    private var last: Date
    private var touched: Date
    private var kept: Date
    /// where the reader is now, in the draft's terms
    private let place: () -> Int
    /// the chapter on the screen and the seconds read in it since they were last written down (the history keeps them)
    private var chapter = 0
    private var inChapter: Double = 0

    init(book: String?, novel: Int, now: Date = Date(), place: @escaping () -> Int) {
        self.place = place
        draft = Draft(book: book ?? "", start: now.timeIntervalSince1970, seconds: 0, from: place(), novel: novel)
        last = now; touched = now; kept = now
    }

    /// The novel joined the library while it was being read.
    func belongs(to book: String) { draft.book = book }

    /// A touch, a page turned, words moving under the finger.
    func touch(_ now: Date = Date()) {
        if !running {
            if now.timeIntervalSince(touched) > Self.breakAfter { close(now) }
            running = true
            last = now
        }
        touched = now
    }

    /// Every few seconds, from the reader's timer.
    func tick(_ now: Date = Date()) {
        if running {
            count(now.timeIntervalSince(last))
            if now.timeIntervalSince(touched) > Self.still {
                running = false
                count(-(Self.still - 60))
                keep(now)
            }
        }
        last = now
        if now.timeIntervalSince(kept) >= 30 { keep(now) }
    }

    /// The screen stays on while there is reading (or `moving`: the page scrolls by itself); ten still minutes, and the
    /// phone sleeps when it usually does (a novel kept it on until the battery was empty when he slept over it, and a PDF
    /// never kept it on at all).
    func keepScreenOn(moving: Bool = false, _ now: Date = Date()) {
        let on = moving || now.timeIntervalSince(touched) < 600
        if UIApplication.shared.isIdleTimerDisabled != on { UIApplication.shared.isIdleTimerDisabled = on }
    }

    /// The phone was locked, or Jalees left: nothing counts until it is back.
    func away(_ now: Date = Date()) {
        tick(now)
        running = false
        touched = now
        keep(now)
    }

    private func count(_ s: Double) {
        draft.seconds = max(0, draft.seconds + s)
        inChapter += s
    }

    /// Another chapter is on the screen: what was read of the one before is written to its line in the history.
    func reading(_ id: Int, _ now: Date = Date()) {
        guard id != chapter else { return }
        tick(now)
        writeChapter()
        chapter = id
    }

    private func writeChapter() {
        if chapter != 0, inChapter != 0 {
            DB.shared.run("UPDATE history SET secs = MAX(0, COALESCE(secs, 0) + ?) WHERE id = (SELECT MAX(id) FROM history WHERE chapter = ?)", [inChapter, chapter])
        }
        inChapter = 0
    }

    private func keep(_ now: Date) {
        kept = now
        writeChapter()
        guard !draft.book.isEmpty, draft.seconds >= 30, let d = try? JSONEncoder().encode(draft) else { return }
        DB.shared.set(Self.key, String(data: d, encoding: .utf8))
    }

    /// Ends the session here (a long break) and begins the next.
    private func close(_ now: Date) {
        writeChapter()
        Self.save(draft, end: place())
        draft = Draft(book: draft.book, start: now.timeIntervalSince1970, seconds: 0, from: place(), novel: draft.novel)
    }

    /// The book is closed: the session is saved. Returns the minutes and how far it went, when it was long enough to keep.
    @discardableResult
    func finish(_ now: Date = Date()) -> (minutes: Double, units: Int)? {
        tick(now)
        running = false
        writeChapter()
        return Self.save(draft, end: place())
    }

    // MARK: saving

    @discardableResult
    private static func save(_ d: Draft, end: Int) -> (minutes: Double, units: Int)? {
        DB.shared.set(key, nil)
        let minutes = d.seconds / 60, units = max(0, end - d.from)
        guard minutes >= 0.5, let b = Library.shared.state.book(d.book) else { return nil }
        let pdf = d.novel == 0
        var o: JSONObject = ["id": .string(uid()), "bookId": .string(b.id), "start": .number(d.start * 1000), "minutes": .number((minutes * 10).rounded() / 10),
                             "units": .number(Double(units)), "unit": .string(pdf ? "page" : "chapter"), "vi": .number(0),
                             "from": .number(Double(d.from)), "to": .number(Double(end)), "read": .number(Double(b.readNo))]
        if !pdf { o["novel"] = .number(1) }
        Library.shared.change { $0.sessions.append(Session(o)) }
        Achievements.check()
        WidgetFeed.update()
        return (minutes, units)
    }

    /// A session Jalees was closed in the middle of, saved now (when Jalees opens, before any reader).
    static func recover() {
        guard let s = DB.shared.get(key), let d = s.data(using: .utf8).flatMap({ try? JSONDecoder().decode(Draft.self, from: $0) }) else { return }
        save(d, end: d.novel == 0 ? Int(Library.shared.state.book(d.book)?.pos ?? 0) : Novels.shared.readCount(d.novel))
        NSLog("jalees reading: a session of %.0f min left open, saved", d.seconds / 60)
    }

    /// «جلسة قراءة: 24 دقيقة · 3 فصول»
    static func line(_ r: (minutes: Double, units: Int), pages: Bool = false) -> String {
        let u = r.units == 0 ? "" : " · " + Words.cnt(Double(r.units), (pages ? Unit.page : Unit.chapter).forms)
        return "جلسة قراءة: " + Words.fmtMin(r.minutes.rounded() < 1 ? 0.5 : r.minutes.rounded()) + u
    }
}
