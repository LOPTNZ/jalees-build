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
}
