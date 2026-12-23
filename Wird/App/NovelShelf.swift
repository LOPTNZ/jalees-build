import Foundation
import UIKit

// Web novels and EPUB books as books of the library (2.5, docs/plan/novels-in-library-2.5.md): where you are, said the
// way the reader says it; what of a novel is on the phone; taking one out of the library.

// MARK: - where the reader is

/// Where a novel's reader is, as the reader itself says it: the chapter's heading («الفصل 690», or the chapter's own
/// title when the site gives it no number) and the pill under the page («690 من 2334»). The reader and every place
/// outside it (the library's «تابع · …», the novel's page, the widget, a note's place) use this one rule.
struct ChapterPlace: Equatable {
    /// the chapter's place in the list (0-based)
    let index: Int
    /// «الفصل 690», or the title of a chapter without a number (ChapterRow.label)
    let label: String
    /// the pill's first number: the site's number, or the place in the list for a chapter without one
    let num: String
    /// the pill's second number: the last numbered chapter's number, or the length of the list
    let last: String
    /// where a note taken in this chapter is placed (the reader's rule for «loc»): the site's number, else idx + 1
    let loc: Int

    /// «690 من 2334»
    var pill: String { "\(num) من \(last)" }

    /// The rule itself. `index` is the chapter's place in the list, `count` the list's length, `lastNumbered` the
    /// number of the last chapter that has one.
    static func make(cur: ChapterRow, index: Int, count: Int, lastNumbered: String?) -> ChapterPlace {
        let loc = Int(cur.num) ?? (cur.idx + 1)
        if cur.numbered, let last = lastNumbered, !last.isEmpty {
            return ChapterPlace(index: index, label: cur.label, num: cur.num, last: last, loc: loc)
        }
        return ChapterPlace(index: index, label: cur.label, num: "\(index + 1)", last: "\(count)", loc: loc)
    }

    /// From the whole list, as the reader holds it.
    static func of(_ chapters: [ChapterRow], at index: Int) -> ChapterPlace? {
        guard chapters.indices.contains(index) else { return nil }
        let tail = chapters.filter(\.numbered).suffix(4).map(\.num)
        let last = own(lastNumber(Array(tail)), count: chapters.count) { top in chapters.compactMap { Double($0.num) }.filter { $0 <= top }.max() }
        return make(cur: chapters[index], index: index, count: chapters.count, lastNumbered: last)
    }

    /// A few extras numbered far past the novel's own run (a site had 1 to 1018, then 3149 to 3152: the library said
    /// «300/3152» of a thousand chapters): the run's own last number. `best(top)`: the greatest number up to that one. Only
    /// for a long list whose run is nearly all of it; the first chapters and the latest of a novel stay as they are.
    static func own(_ last: String?, count: Int, _ best: (Double) -> Double?) -> String? {
        guard count >= 100, let l = last.flatMap(Double.init), l > Double(count) * 1.5,
              let b = best(Double(count) * 1.1), b >= Double(count) * 0.95 else { return last }
        return b == b.rounded() ? String(Int(b)) : String(b)
    }

    /// The last chapter's number, from the last few numbered chapters in reading order. A placeholder far past the one
    /// before it (a site's «الفصل 99999» notice after chapter 1300) is not the novel's last chapter: the library said
    /// «300/99999» (QA 2.5 #63). A true next number (3358 after 3357) is kept.
    static func lastNumber(_ tail: [String]) -> String? {
        var t = tail.filter { !$0.isEmpty }
        // only what can't be a chapter: all nines (9999, 99999), or more than ten times the one before and 5000 past it.
        // A list of the first chapters and the latest (1, 2, 3, then 690) is real: 690 stays (the walks' tests say so)
        func placeholder(_ a: Double, after b: Double) -> Bool {
            guard a.isFinite, a < 1e12 else { return true }
            let s = String(Int(a))
            return (s.count >= 4 && s.allSatisfy { $0 == "9" }) || (b > 0 && a > b * 10 && a - b > 5000)
        }
        while t.count >= 2, let a = Double(t[t.count - 1]), let b = Double(t[t.count - 2]), placeholder(a, after: b) {
            t.removeLast()
        }
        return t.last
    }
}

// MARK: - what is on the phone

/// The chapters of a novel as downloading sees them (pure: the novel's page, the tests).
enum NovelOffline {
    /// «حمّل الكل»: every chapter not on the phone yet (a chapter the site keeps for subscribers can't come)
    static func missing(_ chapters: [ChapterRow]) -> [Int] {
        chapters.filter { !$0.saved && !$0.locked }.map(\.id)
    }

    /// «حمّل الجديد»: the chapters after the one you are in that you haven't read and that are not on the phone yet
    /// (every unread one when you haven't started)
    static func ahead(_ chapters: [ChapterRow], current: Int?) -> [Int] {
        let from = (current ?? -1) + 1
        return chapters.dropFirst(max(0, from)).filter { !$0.read && !$0.saved && !$0.locked }.map(\.id)
    }

    /// downloaded and already read: what «المقروء فقط» takes off the phone
    static func readSaved(_ chapters: [ChapterRow]) -> [Int] {
        chapters.filter { $0.read && $0.saved }.map(\.id)
    }

    /// «3.2 م.ب»; nothing on the phone is «0 ك.ب» (QA 2.6: the empty downloads tab said «1 ك.ب» with no novel)
    static func size(_ bytes: Int) -> String {
        if bytes <= 0 { return "0 ك.ب" }
        return bytes > 1_000_000 ? String(format: "%.1f م.ب", Double(bytes) / 1_000_000) : "\(max(1, bytes / 1000)) ك.ب"
    }
}

extension Book {
    /// A web novel with chapters on the phone: the library's «المحمّلة» and the mark on its cover.
    var hasDownloads: Bool {
        guard let n = novel, !n.isEpub else { return false }
        return n.saved > 0
    }
}

// MARK: - taking a book out of the library

/// What goes with a web novel when its book leaves the library.
struct RemovalChoice: Equatable {
    /// its downloaded chapters go too (otherwise they stay on the phone, under «التحميلات», and come back with it if
    /// it is added again)
    var dropDownloads = false
    /// your server stops following it (paused there; its archive stays)
    var stopFollowing = false
}

enum RemovalStep: Equatable {
    /// the novel stays in the novels database, no longer a library book
    case unlink
    /// the novel, its chapters, downloads, history, comments and backup sources go
    case deleteNovel
    /// an EPUB: Jalees forgets where the file is (the file itself stays where it is, in Files)
    case forgetFile
    /// paused on your server
    case stopFollowing(String)
}

enum RemovalPlan {
    /// a novel from a site your server can follow (not a file, the built-in sample or an imported archive)
    static func followable(_ source: String) -> Bool { !["epub", "sample", "archive", ""].contains(source) }

    /// `now`: at once (the undo links it again); `later`: once the undo has passed.
    static func steps(source: String, url: String, choice: RemovalChoice, serverOn: Bool) -> (now: [RemovalStep], later: [RemovalStep]) {
        var later: [RemovalStep] = []
        if source == "epub" {
            later = [.deleteNovel, .forgetFile]
        } else if choice.dropDownloads {
            later = [.deleteNovel]
        }
        if choice.stopFollowing, serverOn, followable(source), !url.isEmpty { later.append(.stopFollowing(url)) }
        return ([.unlink], later)
    }
}

// MARK: - the library side

@MainActor
enum NovelShelf {
    /// At launch, a moment after the library is up: every novel's book takes the reader's place and its downloads
    /// (books saved before 2.5 have neither).
    static func boot() {
        InfoType.load()
        NovelLibrary.followLines()
        ReadingClock.recover()
        DispatchQueue.main.asyncAfter(deadline: .now() + 2) { refreshAll() }
        // a download left unfinished when Jalees was closed goes on (2.6.2, his note)
        DispatchQueue.main.asyncAfter(deadline: .now() + 4) { Downloads.shared.restore() }
    }

    /// The chapter a novel's reader is in and what of it is on the phone, for its library book (NovelLibrary.apply).
    static func facts(_ novel: Int) -> [String: Any] {
        let db = DB.shared
        guard let n = db.query("SELECT source, cur_chapter FROM novels WHERE id=?", [novel]).first else { return [:] }
        var out: [String: Any] = [:]
        let cur = n.int("cur_chapter")
        if cur != 0, let row = db.query("""
            SELECT c.*, (SELECT COUNT(*) FROM chapters x WHERE x.novel = c.novel AND x.idx < c.idx) AS before
            FROM chapters c WHERE c.id=? AND c.novel=?
            """, [cur, novel]).first {
            let ch = ChapterRow(row: row)
            let count = db.query("SELECT COUNT(*) AS n FROM chapters WHERE novel=?", [novel]).first?.int("n") ?? 0
            // the same last number as the reader's (ChapterPlace.of): the last few numbered chapters, a placeholder left out
            let tail = db.query("SELECT num FROM chapters WHERE novel=? AND num IS NOT NULL AND num != '' AND num != '0' ORDER BY idx DESC LIMIT 4",
                                [novel]).map { $0.str("num") }.reversed()
            let last = ChapterPlace.own(ChapterPlace.lastNumber(Array(tail)), count: count) { top in
                db.query("SELECT MAX(CAST(num AS REAL)) AS n FROM chapters WHERE novel=? AND CAST(num AS REAL) <= ?", [novel, top]).first?.dbl("n")
            }
            let p = ChapterPlace.make(cur: ch, index: row.int("before"), count: count, lastNumbered: last)
            out["cur"] = ch.idx
            out["curLabel"] = p.label
            out["curNum"] = p.num
            out["lastNum"] = p.last
            out["place"] = p.index + 1
            out["loc"] = p.loc
        }
        if n.str("source") == "epub" {
            // a book read from its file: nothing to download
            out["saved"] = 0
            out["savedUnread"] = 0
        } else {
            let s = db.query("SELECT COUNT(*) AS n, SUM(CASE WHEN c.read=0 THEN 1 ELSE 0 END) AS u FROM chapters c JOIN texts t ON t.chapter=c.id WHERE c.novel=?",
                             [novel]).first
            out["saved"] = s?.int("n") ?? 0
            out["savedUnread"] = s?.int("u") ?? 0
        }
        return out
    }

    /// the chapter each novel's book was last told about, so the reader moving inside a chapter costs nothing
    private static var lastPlace: [Int: Int] = [:]

    /// The reader keeps its place (Novels.savePlace): when it is another chapter, the library hears it at once. Before,
    /// the library heard only when the reader closed, and before the reader's last place was written (that place is
    /// asked of the page, and answers a moment later), or never when the app went away with the reader open: the
    /// library said «الفصل 680» while the reader, opened from it, went to 690.
    static func placeMoved(novel: Int, chapter: Int) {
        guard lastPlace[novel] != chapter else { return }
        lastPlace[novel] = chapter
        NovelBridge.sync(novel)
    }

    /// Every novel's book again, in one change (launch, a restored backup, a finished download).
    static func refreshAll() {
        let st = Library.shared.state
        var fresh: [String: Book] = [:]
        for b in st.books {
            guard let n = b.novel, let nv = Novels.shared.novel(n.novelID), nv.book == b.id else { continue }
            var s = Novels.shared.stats(n.novelID)
            s.merge(facts(n.novelID)) { _, new in new }
            var x = b
            NovelLibrary.apply(s, to: &x)
            if x.raw != b.raw { fresh[b.id] = x }
        }
        guard !fresh.isEmpty else { return }
        Library.shared.change { st in
            for i in st.books.indices { if let x = fresh[st.books[i].id] { st.books[i] = x } }
        }
    }

    // MARK: what is on the phone

    /// How many chapters of a novel are on the phone and their size (read on the second connection: a long novel's
    /// texts are megabytes).
    nonisolated static func storage(_ novel: Int) -> (saved: Int, bytes: Int) {
        let r = DB.shared.queryAside("SELECT COUNT(*) AS n, COALESCE(SUM(LENGTH(t.paras)), 0) AS b FROM chapters c JOIN texts t ON t.chapter=c.id WHERE c.novel=?",
                                    [novel]).first
        return (r?.int("n") ?? 0, r?.int("b") ?? 0)
    }

    /// Chapters taken off the phone (they stay in the list and come back from the site when opened); the book and the
    /// open page hear it.
    static func undownload(_ novel: Int, _ ids: [Int]) {
        Novels.shared.undownload(ids)
        NovelBridge.sync(novel)
        NovelBridge.pageNeedsReload()
    }

    // MARK: taking a book out of the library

    private final class Pending { var undone = false }

    /// A book leaves the library (its page's «حذف»): with its sessions and everything in its notebook (its quotes,
    /// thoughts, words, characters, highlights and bookmarks are kept on the book), all of which come back with
    /// «تراجع». A web novel or an EPUB stops being a library book at once; what the owner chose to take off the phone
    /// and to stop on his server goes once the undo has passed.
    static func remove(_ bookID: String, choice: RemovalChoice = RemovalChoice()) {
        let lib = Library.shared
        let st = lib.state
        guard let idx = st.index(of: bookID) else { return }
        let snap = st.books[idx]
        let ss = st.sessions.filter { $0.bookId == bookID }
        // where the book stood on the shelf (row, place and its entry): only that goes back on undo, not the whole shelf
        var place: (row: Int, at: Int, item: JSONValue)?
        for (r, row) in (st.shelf?["rows"]?.array ?? []).enumerated() {
            if let a = row.array?.firstIndex(where: { $0.object?.str("id") == snap.id }), let item = row.array?[a] { place = (r, a, item) }
        }
        let shelfPlace = place
        let hadTimer = st.timer?.str("bookId") == bookID
        let novel = snap.novel.flatMap { Novels.shared.novel($0.novelID) }
        let plan = novel.map { RemovalPlan.steps(source: $0.source, url: $0.url, choice: choice, serverOn: ServerLink.isOn) }
        lib.change { s in
            s.books.removeAll { $0.id == bookID }
            s.sessions.removeAll { $0.bookId == bookID }
            if hadTimer { s.timer = nil }
        }
        if let n = novel, let p = plan { run(p.now, novel: n, bookID: bookID) }
        let pending = Pending()
        ToastCenter.shared.show("تم حذف «" + snap.title + "»") {
            pending.undone = true
            Library.shared.change { s in
                guard s.book(snap.id) == nil else { return }
                s.books.insert(Book(Library.fixBook(snap.raw)), at: min(idx, s.books.count))
                s.sessions.append(contentsOf: ss)
                guard let p = shelfPlace else { return }
                var sh = s.shelf ?? [:]
                var rows = sh["rows"]?.array ?? []
                guard !rows.contains(where: { ($0.array ?? []).contains { $0.object?.str("id") == snap.id } }) else { return }
                if rows.isEmpty { rows = [.array([])] }
                let r = min(p.row, rows.count - 1)
                var row = rows[r].array ?? []
                row.insert(p.item, at: min(p.at, row.count))
                rows[r] = .array(row)
                sh["rows"] = .array(rows)
                s.shelf = sh
            }
            if let n = novel { Novels.shared.link(n.id, book: snap.id) }
            NovelBridge.pageNeedsReload()
            WidgetFeed.update()
        }
        if let n = novel, let p = plan, !p.later.isEmpty {
            // the undo lasts 5.2 seconds (ToastCenter)
            DispatchQueue.main.asyncAfter(deadline: .now() + 6) {
                guard !pending.undone else { return }
                run(p.later, novel: n, bookID: bookID)
            }
        }
        NovelBridge.pageNeedsReload()
        WidgetFeed.update()
    }

    private static func run(_ steps: [RemovalStep], novel n: Novel, bookID: String) {
        let db = DB.shared
        for s in steps {
            switch s {
            case .unlink:
                db.run("UPDATE novels SET book='' WHERE id=? AND book=?", [n.id, bookID])
            case .deleteNovel:
                // added to the library again meanwhile: it stays
                guard let now = Novels.shared.novel(n.id), now.book.isEmpty else { continue }
                db.run("DELETE FROM history WHERE novel=?", [n.id])
                db.run("DELETE FROM comments WHERE chapter IN (SELECT id FROM chapters WHERE novel=?)", [n.id])
                db.run("DELETE FROM commenters WHERE novel=?", [n.id])
                db.run("DELETE FROM mirrors WHERE novel=?", [n.id])
                db.run("DELETE FROM terms WHERE novel=?", [n.id])
                db.run("DELETE FROM says WHERE novel=?", [n.id])
                // its chapters and their texts go with it (ON DELETE CASCADE)
                db.run("DELETE FROM novels WHERE id=?", [n.id])
            case .forgetFile:
                guard Novels.shared.novel(n.id) == nil else { continue }
                db.set("epub." + EpubStore.id(of: n), nil)
                db.run("DELETE FROM kv WHERE k LIKE 'epubsame.%' AND v=?", [String(n.id)])
            case .stopFollowing(let url):
                Task { await stopFollowing(url) }
            }
        }
        lastPlace[n.id] = nil
        Novels.shared.reload()
    }

    /// Your server stops following a novel: it is paused there (its archive stays, and the server's page can start it
    /// again). Quietly: the server may be away.
    static func stopFollowing(_ url: String) async {
        guard ServerLink.isOn, let d = try? await ServerLink.request("/novels"),
              let list = (try? JSONSerialization.jsonObject(with: d)) as? [[String: Any]],
              let row = list.first(where: { ($0["url"] as? String) == url }) else { return }
        let id = (row["id"] as? String) ?? (row["id"] as? NSNumber)?.stringValue ?? ""
        guard !id.isEmpty else { return }
        try? await ServerLink.novelAction(id, "pause")
    }
}
