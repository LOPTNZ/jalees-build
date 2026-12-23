import XCTest
@testable import Wird

/// A whole novel brought down in one file, the whole way (2.7): asked of a server on a Tailscale address, downloaded by the
/// system's own background session, unpacked, and every chapter in its place. (tools/sim/testserver.py stands for his server.)
@MainActor
final class PackTests: XCTestCase {
    private let novel = "https://pack.test/novel"
    private var db: DB { DB.shared }

    func testAWholeNovelComesDown() async throws {
        let base = "http://100.64.0.1:8790"
        guard let (_, r) = try? await URLSession.shared.data(for: URLRequest(url: URL(string: base + "/health")!, timeoutInterval: 6)), (r as? HTTPURLResponse)?.statusCode == 200
        else { throw XCTSkip("no test server") }
        let was = (db.get("server.url"), ServerLink.token)
        ServerLink.url = base
        ServerLink.token = "test"
        let id = Int(db.run("INSERT INTO novels(source,url,title,total,added) VALUES('kolnovel',?,?,60,0)", [novel, "رواية كاملة"]))
        for i in 0..<60 { db.run("INSERT INTO chapters(novel,idx,num,title,url) VALUES(?,?,?,'',?)", [id, i, String(i + 1), "\(novel)/\(i + 1)"]) }
        Novels.shared.reload()
        let ids = Novels.shared.chapters(id).map(\.id)
        defer {
            Downloads.shared.cancel(Set(ids))
            db.run("DELETE FROM novels WHERE id=?", [id])
            db.set("server.url", was.0)
            ServerLink.token = was.1
            Novels.shared.reload()
        }

        let started = await PackDownload.shared.start(ids)
        XCTAssertTrue(started, "the server has it, so the system brings it")
        XCTAssertTrue(PackDownload.shared.coming(ids[0]) || Novels.shared.chapter(ids[0])?.saved == true)
        func saved() -> Int { db.query("SELECT COUNT(*) AS n FROM chapters c JOIN texts t ON t.chapter=c.id WHERE c.novel=?", [id]).first?.int("n") ?? 0 }
        for _ in 0..<180 { if saved() >= 59 { break }; try await Task.sleep(nanoseconds: 500_000_000) }

        XCTAssertEqual(saved(), 59, "every chapter it holds is on the phone")
        let t = try XCTUnwrap(Novels.shared.stored(ids[4]))
        XCTAssertEqual(t.title, "عنوان 5")
        XCTAssertEqual(t.paras.first, "السطر الأول من 5.")
        XCTAssertEqual(t.breaks, [1])
        for _ in 0..<20 { if !PackDownload.shared.has(Set(ids)) { break }; try await Task.sleep(nanoseconds: 250_000_000) }
        XCTAssertFalse(PackDownload.shared.has(Set(ids)), "and the job is over")
        XCTAssertFalse(Novels.shared.chapter(ids[59])?.saved ?? true, "the one it lacks is left to the site")
    }

    func testAFewChaptersAreNotWorthAPack() async {
        let few = await PackDownload.shared.start([1, 2, 3])
        XCTAssertFalse(few)
    }
}
