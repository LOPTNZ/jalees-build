import XCTest
@testable import Wird

/// Commenters' names (the same scheme as server/names.js: the values below are what the server's names.js gives) and the
/// server-first decisions.
@MainActor
final class CommenterNamesTests: XCTestCase {
    func testHashAndCandidatesMatchTheServer() {
        XCTAssertEqual(CommenterNames.fnv("kolnovel|abc123"), 33684791)
        XCTAssertEqual(CommenterNames.candidate(lang: "ar", key: "kolnovel|abc123", k: 0), "نصر")
        XCTAssertEqual(CommenterNames.candidate(lang: "ar", key: "kolnovel|abc123", k: 1), "عوض الأبيض")
        XCTAssertEqual(CommenterNames.candidate(lang: "ar", key: "kolnovel|abc123", k: 7), "بهزاد الطحان")
        XCTAssertEqual(CommenterNames.candidate(lang: "ar", key: "kolnovel|abc123", k: 45), "صهيب الأنصاري 6")
        XCTAssertEqual(CommenterNames.candidate(lang: "en", key: "wtrlab|x9", k: 2), "Mark Campbell")
    }

    /// 2.5.1: no woman's first name in either pool, thousands of writers in a row get men's names, and a name given before
    /// from a retired first name is given again once and kept.
    func testOnlyMensFirstNamesAndOldWomensNamesAreRenamed() {
        XCTAssertTrue(CommenterNamePools.arFirst.allSatisfy { !CommenterNamePools.retired.contains($0) })
        XCTAssertTrue(CommenterNamePools.enFirst.allSatisfy { !CommenterNamePools.retired.contains($0) })
        for w in ["سعاد", "وجدان", "هيفاء", "نورة", "Mary", "Emma"] { XCTAssertTrue(CommenterNames.isRetired(w + " العتيبي"), w) }
        var used = Set<String>()
        for i in 0..<3000 {
            let n = CommenterNames.pick(lang: "ar", key: "kolnovel|w\(i)", used: used)
            used.insert(n)
            XCTAssertFalse(CommenterNames.isRetired(n), n)
        }
        let scope = "test-\(UUID().uuidString)"
        DB.shared.run("CREATE TABLE IF NOT EXISTS commenter_names(scope TEXT NOT NULL, author TEXT NOT NULL, name TEXT NOT NULL, PRIMARY KEY(scope, author))")
        _ = CommenterNames.name(scope: scope, author: "first")      // the tables exist
        DB.shared.run("INSERT OR REPLACE INTO commenter_names(scope, author, name) VALUES(?,?,?)", [scope, "old", "سعاد العتيبي"])
        let fresh = CommenterNames.name(scope: scope, author: "old")
        XCTAssertFalse(CommenterNames.isRetired(fresh))
        XCTAssertEqual(CommenterNames.name(scope: scope, author: "old"), fresh)
        // a stored comment that still says the old name reads with the new one, and one this phone never gave reads as a man
        XCTAssertEqual(CommenterNames.current("سعاد العتيبي", scopes: [scope]), fresh)
        XCTAssertFalse(CommenterNames.isRetired(CommenterNames.current("وجدان", scopes: [scope])))
    }

    func testATakenNameMovesOnAndNamesStayDistinctForThousands() {
        // three writers of one scope, in the server's order
        var used = Set<String>()
        var out: [String] = []
        for _ in 0..<3 { let n = CommenterNames.pick(lang: "ar", key: "s|u", used: used); used.insert(n); out.append(n) }
        XCTAssertEqual(out, ["أسامة", "مختار الوفي", "ثابت المطيري"])
        // thousands of ids: no name twice, and none carries a number
        var seen = Set<String>()
        for i in 0..<4000 {
            let n = CommenterNames.pick(lang: "ar", key: "kolnovel|id\(i)", used: seen)
            XCTAssertTrue(seen.insert(n).inserted, "repeated: \(n)")
            XCTAssertFalse(n.contains(where: \.isNumber))
        }
    }

    func testNamesAreKeptPerSiteAndNeverChange() {
        let scope = "test-\(UUID().uuidString)"
        let a = CommenterNames.name(scope: scope, author: "writer-1")
        XCTAssertEqual(CommenterNames.name(scope: scope, author: "writer-1"), a)
        let b = CommenterNames.name(scope: scope, author: "writer-2")
        XCTAssertNotEqual(a, b)
        // a comment with no writer id is its own person within the novel
        let x = CommenterNames.label(site: scope, novel: 7, author: "", commentID: "c1")
        let y = CommenterNames.label(site: scope, novel: 7, author: "", commentID: "c2")
        XCTAssertNotEqual(x, y)
        XCTAssertEqual(CommenterNames.label(site: scope, novel: 9, author: "writer-1", commentID: "zz"), a)
        // not an old label: nothing to migrate
        XCTAssertNil(CommenterNames.migrated("أحمد", site: scope, novel: 7))
        XCTAssertNil(CommenterNames.migrated("قارئ", site: scope, novel: 7))
    }

    func testOldLabelsMigrateThroughTheCommentersTable() {
        let novel = 900_000 + Int.random(in: 0..<90_000)
        DB.shared.run("INSERT OR REPLACE INTO commenters(novel,author,n) VALUES(?,?,?)", [novel, "old-writer", 3])
        defer { DB.shared.run("DELETE FROM commenters WHERE novel=?", [novel]) }
        let site = "test-\(UUID().uuidString)"
        let name = CommenterNames.migrated("قارئ 3", site: site, novel: novel)
        XCTAssertNotNil(name)
        XCTAssertEqual(name, CommenterNames.name(scope: site, author: "old-writer"))
        XCTAssertNil(CommenterNames.migrated("قارئ 4", site: site, novel: novel))
    }

    func testServerFirstDecisions() {
        let now = Date()
        XCTAssertTrue(ServerFirst.shouldAsk(isOn: true, offlineUntil: .distantPast, now: now))
        XCTAssertFalse(ServerFirst.shouldAsk(isOn: false, offlineUntil: .distantPast, now: now))
        XCTAssertFalse(ServerFirst.shouldAsk(isOn: true, offlineUntil: now.addingTimeInterval(30), now: now))
        XCTAssertTrue(ServerFirst.shouldAsk(isOn: true, offlineUntil: now.addingTimeInterval(-1), now: now))
        // the server's file goes as it is only for the whole novel, when the reader did not ask for the Jalees look and the server is complete
        // the export's server requests: 1,234 chapters in three (500, 500, 234), none lost or repeated
        let b = ServerFirst.exportBatches(Array(1...1234))
        XCTAssertEqual(b.map(\.count), [500, 500, 234])
        XCTAssertEqual(b.flatMap { $0 }, Array(1...1234))
        XCTAssertEqual(ServerFirst.exportBatches([Int]()).count, 0)
    }

    func testCommentsFromTheServerAreKeptOnceWithTheirNames() {
        // a chapter id that no novel owns: the comments table only needs the number
        let chapter = 800_000_000 + Int.random(in: 0..<1_000_000)
        defer { DB.shared.run("DELETE FROM comments WHERE chapter=?", [chapter]) }
        let payload: [String: Any] = ["total": 2, "items": [
            ["id": "a", "created": "2026-01-02 00:00:00.000Z", "who": "فؤاد", "text": "one", "spoiler": false, "replies": []],
            ["id": "b", "created": "2026-01-01 00:00:00.000Z", "who": "هيفاء", "text": "two", "spoiler": false, "replies": []]]]
        Comments.keepFromServer(chapter, payload)
        Comments.keepFromServer(chapter, payload)
        let r = Comments.saved(chapter)
        XCTAssertEqual(r?.items.count, 2)
        XCTAssertEqual(r?.items.first?["who"] as? String, "فؤاد")
        XCTAssertEqual(r?.total, 2)
        // 2.5.1 (his order): a woman's name Jalees once gave a ملوك reader never shows; it reads as a man's name now
        let renamed = r?.items.last?["who"] as? String ?? ""
        XCTAssertFalse(renamed.isEmpty)
        XCTAssertNotEqual(renamed, "هيفاء")
        XCTAssertFalse(CommenterNames.isRetired(renamed))
    }

    /// 2.5.1: every site's comment times read (ملوك's PocketBase form, the ISO times of the others), a site's words are not a
    /// time, and a form body is encoded the way WordPress's admin-ajax reads it (Arabic in the key included)
    func testCommentTimesFromEverySiteAndFormBodies() {
        XCTAssertNotNil(Comments.date("2026-01-02 03:04:05.678Z"))
        XCTAssertNotNil(Comments.date("2025-06-21T05:31:29.162Z"))
        XCTAssertNotNil(Comments.date("2026-10-18T18:34:09+01:00"))
        XCTAssertNil(Comments.date("قبل 21 ساعات"))
        let a = Comments.date("2026-10-18T18:34:09+01:00"), b = Comments.date("2026-10-18T17:34:09Z")
        XCTAssertEqual(a, b, "an offset is honoured")
        XCTAssertEqual(Fetcher.formBody(["offset": "0", "action": "rspc_load_more", "entity_key": "chapter:1:الفصل-2"]),
                       "action=rspc_load_more&entity_key=chapter%3A1%3A%D8%A7%D9%84%D9%81%D8%B5%D9%84-2&offset=0")
    }
}
