import XCTest
@testable import Wird

/// Commenters' names (the same scheme as server/names.js: the values below are what the server's names.js gives) and the
/// server-first decisions.
@MainActor
final class CommenterNamesTests: XCTestCase {
    func testHashAndCandidatesMatchTheServer() {
        XCTAssertEqual(CommenterNames.fnv("kolnovel|abc123"), 33684791)
        XCTAssertEqual(CommenterNames.candidate(lang: "ar", key: "kolnovel|abc123", k: 0), "هيفاء")
        XCTAssertEqual(CommenterNames.candidate(lang: "ar", key: "kolnovel|abc123", k: 1), "هيا الأبيض")
        XCTAssertEqual(CommenterNames.candidate(lang: "ar", key: "kolnovel|abc123", k: 7), "ياسمين الطحان")
        XCTAssertEqual(CommenterNames.candidate(lang: "ar", key: "kolnovel|abc123", k: 45), "ناصر الأنصاري 6")
        XCTAssertEqual(CommenterNames.candidate(lang: "en", key: "wtrlab|x9", k: 2), "Debra Campbell")
    }

    func testATakenNameMovesOnAndNamesStayDistinctForThousands() {
        // three writers of one scope, in the server's order
        var used = Set<String>()
        var out: [String] = []
        for _ in 0..<3 { let n = CommenterNames.pick(lang: "ar", key: "s|u", used: used); used.insert(n); out.append(n) }
        XCTAssertEqual(out, ["فؤاد", "غسان الوفي", "مرتضى المطيري"])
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
        XCTAssertTrue(ServerFirst.serverEpubFits(scope: "all", wantsJaleesLook: false, serverComplete: true))
        XCTAssertFalse(ServerFirst.serverEpubFits(scope: "saved", wantsJaleesLook: false, serverComplete: true))
        XCTAssertFalse(ServerFirst.serverEpubFits(scope: "all", wantsJaleesLook: true, serverComplete: true))
        XCTAssertFalse(ServerFirst.serverEpubFits(scope: "all", wantsJaleesLook: false, serverComplete: false))
    }

    func testCommentsFromTheServerAreKeptOnceWithTheirNames() {
        // a chapter id that no novel owns: the comments table only needs the number
        let chapter = 800_000_000 + Int.random(in: 0..<1_000_000)
        defer { DB.shared.run("DELETE FROM comments WHERE chapter=?", [chapter]) }
        let payload: [String: Any] = ["total": 2, "items": [
            ["id": "a", "created": "2026-01-02 00:00:00.000Z", "who": "هيفاء", "text": "one", "spoiler": false, "replies": []],
            ["id": "b", "created": "2026-01-01 00:00:00.000Z", "who": "فؤاد", "text": "two", "spoiler": false, "replies": []]]]
        Comments.keepFromServer(chapter, payload)
        Comments.keepFromServer(chapter, payload)
        let r = Comments.saved(chapter)
        XCTAssertEqual(r?.items.count, 2)
        XCTAssertEqual(r?.items.first?["who"] as? String, "هيفاء")
        XCTAssertEqual(r?.total, 2)
    }
}
