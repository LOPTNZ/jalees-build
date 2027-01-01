import XCTest
@testable import Wird

/// What a backup carries beside the library, there and back.
@MainActor
final class BackupTests: XCTestCase {
    private let url = "https://backup.test/novel/one"
    private var db: DB { DB.shared }

    override func tearDown() {
        for r in db.query("SELECT id FROM novels WHERE url=?", [url]) {
            for t in ["history", "terms", "says", "mirrors"] { db.run("DELETE FROM \(t) WHERE novel=?", [r.int("id")]) }
            db.run("DELETE FROM kv WHERE k LIKE ?", ["%." + String(r.int("id"))])
        }
        db.run("DELETE FROM novels WHERE url=?", [url])
        Novels.shared.reload()
        super.tearDown()
    }

    private func made() -> Int {
        Int(db.run("INSERT INTO novels(source,url,title,total,added) VALUES('kolnovel',?,?,2,0)", [url, "رواية النسخة"]))
    }

    func testWhatIsKept() {
        XCTAssertEqual(BackupMore.kind("reader.themes"), .setting)
        XCTAssertEqual(BackupMore.kind("tts.voice.ar"), .setting)
        XCTAssertEqual(BackupMore.kind("replace.all"), .setting)
        XCTAssertEqual(BackupMore.kind("replace.12"), .novel("replace.", 12))
        XCTAssertEqual(BackupMore.kind("alert.last.7"), .novel("alert.last.", 7))
        // a key, a token, a password, his server's address: never
        for k in ["gemini.key", "gemini.keys", "server.token", "server.url", "social.url", "social.user", "downloads.waiting", "trail.7", "packs"] {
            XCTAssertEqual(BackupMore.kind(k), .no, k)
        }
    }

    func testThereAndBack() throws {
        let id = made()
        for (i, u) in ["a", "b"].enumerated() {
            let found: Double? = i == 1 ? 99 : nil
            let args: [Any?] = [id, i, String(i + 1), "", url + "/" + u, i * 7, found]
            db.run("INSERT INTO chapters(novel,idx,num,title,url,read,pos_p,pos_o,found) VALUES(?,?,?,?,?,1,?,0.5,?)", args)
        }
        let b = db.query("SELECT id FROM chapters WHERE novel=? AND idx=1", [id]).first!.int("id")
        db.run("INSERT INTO history(novel,chapter,at,secs) VALUES(?,?,1000,65)", [id, b])
        db.run("INSERT INTO says(novel,name,say,mine) VALUES(?,?,?,1)", [id, "لين", "لِينْ"])
        db.run("INSERT INTO terms(novel,s,t,k,g,mine) VALUES(?,?,?,NULL,'m',1)", [id, "Lin", "لين"])
        db.run("INSERT INTO translations(chapter,title,paras,mode,at) VALUES(?,?,?,?,5)", [b, "عنوان", "[\"نص\"]", "rich"])
        db.set("replace.\(id)", "[]"); db.set("nu.\(id)", "{}")

        // as a file: the whole way through JSON
        let file = try JSONSerialization.data(withJSONObject: ["novels": Novels.shared.exportAll().filter { $0["url"] as? String == url }, "more": BackupMore.export()])
        db.run("DELETE FROM history WHERE novel=?", [id]); db.run("DELETE FROM says WHERE novel=?", [id]); db.run("DELETE FROM terms WHERE novel=?", [id])
        db.run("DELETE FROM novels WHERE id=?", [id]); db.set("replace.\(id)", nil); db.set("nu.\(id)", nil)

        let o = try XCTUnwrap(JSONSerialization.jsonObject(with: file) as? [String: Any])
        Novels.shared.importAll(try XCTUnwrap(o["novels"] as? [[String: Any]]))
        BackupMore.restore(try XCTUnwrap(o["more"] as? [String: Any]))

        let new = try XCTUnwrap(db.query("SELECT id FROM novels WHERE url=?", [url]).first).int("id")
        XCTAssertNotEqual(new, id, "a new number: everything is found by its address")
        let ch = try XCTUnwrap(db.query("SELECT * FROM chapters WHERE novel=? AND idx=1", [new]).first)
        XCTAssertEqual(ch.int("pos_p"), 7)
        XCTAssertEqual(ch.dbl("found"), 99)
        let h = db.query("SELECT * FROM history WHERE novel=?", [new])
        XCTAssertEqual(h.count, 1)
        XCTAssertEqual(h.first?.int("chapter"), ch.int("id"))
        XCTAssertEqual(h.first?.dbl("secs"), 65)
        XCTAssertEqual(db.query("SELECT say FROM says WHERE novel=?", [new]).first?.str("say"), "لِينْ")
        XCTAssertEqual(db.query("SELECT t FROM terms WHERE novel=?", [new]).first?.str("t"), "لين")
        XCTAssertEqual(db.query("SELECT paras FROM translations WHERE chapter=?", [ch.int("id")]).first?.str("paras"), "[\"نص\"]")
        XCTAssertEqual(db.get("nu.\(new)"), "{}")
    }

    /// Another phone: the same chapters under other numbers. A highlight finds its chapter by the numbers the backup
    /// carries, and in an older backup by the chapter's own words kept with it; one already right stays (2.8).
    @MainActor func testHighlightsFindTheirChaptersOnAnotherPhone() throws {
        func row(_ id: Int, _ num: String, _ title: String) -> ChapterRow {
            ChapterRow(row: ["id": Int64(id), "novel": Int64(1), "idx": Int64(id), "num": num, "title": title, "url": "u\(id)"])
        }
        let here = [row(501, "", "المقدمة"), row(502, "1", "باب"), row(503, "12", "باب"), row(504, "125", "")]
        func mark(_ ch: Int, _ label: String) -> JSONObject { ["id": .string("m"), "ch": .number(Double(ch)), "chLabel": .string(label), "p": .number(3)] }
        func to(_ ch: Int, _ label: String, _ moved: [Int: Int] = [:]) -> Int {
            Relink.one(["marks": .array([.object(mark(ch, label))])], here, moved).objs("marks")[0].int("ch")
        }
        XCTAssertEqual(to(7, "الفصل 12: باب"), 503)
        XCTAssertEqual(to(7, "الفصل 12: عنوان تغيّر"), 503, "the number, when the site changed the title")
        XCTAssertEqual(to(7, "الفصل 125"), 504)
        XCTAssertEqual(to(7, "المقدمة"), 501)
        XCTAssertEqual(to(502, "الفصل 12: باب"), 503, "another chapter stands under its old number")
        XCTAssertEqual(to(502, "الفصل 1: باب"), 502)
        XCTAssertEqual(to(502, ""), 502)
        XCTAssertEqual(to(7, "الفصل 1: باب", [7: 504]), 504, "the backup's own numbers first")
        XCTAssertEqual(to(7, "شي ما نعرفه"), 7)
        let q = Relink.one(["quotes": .array([.object(["id": .string("q"), "nv": .object(["ch": .number(7), "label": .string("الفصل 12")])])])], here, [:])
        XCTAssertEqual(q.objs("quotes")[0].obj("nv").int("ch"), 503)
    }
}
