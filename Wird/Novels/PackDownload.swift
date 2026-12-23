import Compression
import SwiftUI
import UserNotifications

/// A whole novel brought down by the system itself (2.7): his server packs the chapters the phone lacks into one file
/// (server/pack.js), and iOS downloads it with Jalees closed, on through a lost connection, and wakes Jalees to put the
/// chapters in their places. For a few chapters, or a novel his server does not hold, the queue (Downloads) does as before.
@MainActor
final class PackDownload: NSObject, ObservableObject {
    static let shared = PackDownload()
    /// from how many chapters a pack is worth asking for
    static let least = 40

    struct Job: Codable, Equatable {
        var novel: Int, title: String
        /// the chapters it brings, and the ones to fetch one by one after it
        var ids: [Int]
        var pack = ""
        var state = "packing"       // packing, coming, saving
        var bytes = 0.0, total = 0.0
    }
    @Published private(set) var jobs: [Job] = []
    /// being put in their places now (a job left «saving» by a Jalees that was closed meanwhile is not)
    private var saving = Set<Int>()

    private static let key = "packs", session = "com.abdullah.wird.reader.packs"
    /// iOS's own «done with this session» (AppDelegate), called once everything it woke Jalees for is saved
    var finished: (() -> Void)?

    private lazy var web: URLSession = {
        let c = URLSessionConfiguration.background(withIdentifier: Self.session)
        c.sessionSendsLaunchEvents = true
        c.isDiscretionary = false
        c.timeoutIntervalForResource = 3 * 86_400
        return URLSession(configuration: c, delegate: self, delegateQueue: nil)
    }()

    override private init() {
        super.init()
        jobs = (DB.shared.get(Self.key)?.data(using: .utf8)).flatMap { try? JSONDecoder().decode([Job].self, from: $0) } ?? []
    }

    private func save() {
        DB.shared.set(Self.key, jobs.isEmpty ? nil : (try? JSONEncoder().encode(jobs)).map { String(decoding: $0, as: UTF8.self) })
    }
    private func change(_ novel: Int, _ f: (inout Job) -> Void) { if let i = jobs.firstIndex(where: { $0.novel == novel }) { f(&jobs[i]); save() } }

    /// At launch: the system's session is taken up again (it calls back for what finished meanwhile), and a job the phone
    /// knows but the system does not (the app was removed from memory while it was packed) goes to the queue.
    func restore() {
        guard !jobs.isEmpty else { return }
        web.getAllTasks { tasks in
            let alive = Set(tasks.compactMap(\.taskDescription))
            Task { @MainActor in
                // (what finished while Jalees was closed is told a moment after the session is taken up)
                try? await Task.sleep(nanoseconds: 5_000_000_000)
                for j in self.jobs where !alive.contains(String(j.novel)) && !self.saving.contains(j.novel) { self.giveUp(j.novel) }
            }
        }
    }

    func has(_ only: Set<Int>?) -> Bool { jobs.contains { j in only.map { o in j.ids.contains(where: o.contains) } ?? true } }
    func coming(_ chapter: Int) -> Bool { jobs.contains { $0.ids.contains(chapter) } }

    /// Asks the server for these chapters of one novel as a file. False: it cannot (not there, off, too few), so the queue
    /// takes them.
    func start(_ ids: [Int]) async -> Bool {
        guard ids.count >= Self.least, ServerFirst.usable, let first = ids.first, let ch = Novels.shared.chapter(first), let n = Novels.shared.novel(ch.novel),
              RemovalPlan.followable(n.source), !jobs.contains(where: { $0.novel == n.id }) else { return false }
        let mine = Set(ids), rows = Novels.shared.chapters(n.id).filter { mine.contains($0.id) && !$0.saved && !$0.locked }
        guard rows.count >= Self.least else { return false }
        jobs.append(Job(novel: n.id, title: n.title, ids: rows.map(\.id)))
        save()
        let comments = Comments.supported(n.source) && ReaderSettings.shared.prefs.comments
        let body = try? JSONSerialization.data(withJSONObject: ["url": n.url, "urls": rows.map(\.url), "comments": comments])
        guard let d = try? await ServerLink.request("/pack", method: "POST", body: body, timeout: 300),
              let o = (try? JSONSerialization.jsonObject(with: d)) as? [String: Any], let id = o["id"] as? String, let r = ServerLink.plain("/pack/" + id),
              jobs.contains(where: { $0.novel == n.id }) else {
            jobs.removeAll { $0.novel == n.id }
            save()
            return false
        }
        change(n.id) { $0.pack = id; $0.state = "coming"; $0.total = o.dbl("bytes") }
        let t = web.downloadTask(with: r)
        t.taskDescription = String(n.id)
        t.countOfBytesClientExpectsToReceive = Int64(o.dbl("bytes"))
        t.resume()
        return true
    }

    func cancel(_ only: Set<Int>? = nil) {
        let gone = jobs.filter { j in only.map { o in j.ids.contains(where: o.contains) } ?? true }
        guard !gone.isEmpty else { return }
        jobs.removeAll { j in gone.contains { $0.novel == j.novel } }
        save()
        web.getAllTasks { l in for t in l where gone.contains(where: { String($0.novel) == t.taskDescription }) { t.cancel() } }
    }

    /// it did not come: the chapters still lacking go to the queue, one by one
    private func giveUp(_ novel: Int) {
        guard let j = jobs.first(where: { $0.novel == novel }) else { return }
        jobs.removeAll { $0.novel == novel }
        save()
        Downloads.shared.queue(j.ids)
    }

    // MARK: the file arrived

    fileprivate func arrived(_ novel: Int, _ file: URL) {
        guard let j = jobs.first(where: { $0.novel == novel }) else { try? FileManager.default.removeItem(at: file); done(); return }
        change(novel) { $0.state = "saving" }
        saving.insert(novel)
        let rows = Novels.shared.chapters(novel)
        let byURL = Dictionary(rows.map { ($0.url, $0.id) }, uniquingKeysWith: { a, _ in a })
        Task.detached(priority: .userInitiated) {
            let n = Self.unpack(file, byURL)
            try? FileManager.default.removeItem(at: file)
            await MainActor.run {
                self.jobs.removeAll { $0.novel == novel }
                self.saving.remove(novel)
                self.save()
                NSLog("jalees pack: %d chapters of novel %d saved", n, novel)
                NovelBridge.pageNeedsReload()
                NovelShelf.refreshAll()
                let left = j.ids.filter { id in Novels.shared.chapter(id).map { !$0.saved } ?? false }
                if !left.isEmpty { Downloads.shared.queue(left) }
                if UIApplication.shared.applicationState != .active, n > 0 { Self.tell(j, n) }
                self.done()
            }
        }
    }

    private func done() { if saving.isEmpty { finished?(); finished = nil } }

    private static func tell(_ j: Job, _ n: Int) {
        let c = UNMutableNotificationContent()
        c.title = j.title
        c.body = "نزلت كاملة على جوالك: {}".with(Words.cnt(n, Unit.chapter.forms))
        c.userInfo = ["novel": j.novel, "book": Novels.shared.novel(j.novel)?.book ?? ""]
        UNUserNotificationCenter.current().add(UNNotificationRequest(identifier: "wird.pack.\(j.novel)", content: c, trigger: nil))
    }

    /// The chapters of a pack into their places, some at a time, never the whole file in memory. How many went in.
    nonisolated static func unpack(_ file: URL, _ ids: [String: Int]) -> Int {
        var n = 0, batch: [(Int, ChapterText, [String: Any]?)] = []
        func put() {
            guard !batch.isEmpty else { return }
            let b = batch
            batch = []
            DB.shared.transaction { for x in b { DB.shared.keepText(x.0, x.1) } }
            for x in b { if let c = x.2 { Comments.keepFromServer(x.0, c) } }
            n += b.count
        }
        GzipLines.read(file) { line in
            guard let o = (try? JSONSerialization.jsonObject(with: line)) as? [String: Any], let u = o["url"] as? String, let id = ids[u],
                  let ps = o["paras"] as? [String], !ps.isEmpty else { return }
            batch.append((id, ChapterText(title: o["title"] as? String ?? "", paras: ps, removed: 0, breaks: o["breaks"] as? [Int]), o["comments"] as? [String: Any]))
            if batch.count >= 40 { put() }
        }
        put()
        return n
    }
}

extension PackDownload: URLSessionDownloadDelegate {
    nonisolated func urlSession(_ s: URLSession, downloadTask t: URLSessionDownloadTask, didWriteData _: Int64, totalBytesWritten w: Int64, totalBytesExpectedToWrite e: Int64) {
        guard let n = t.taskDescription.flatMap(Int.init) else { return }
        Task { @MainActor in if let i = self.jobs.firstIndex(where: { $0.novel == n }) { self.jobs[i].bytes = Double(w); if e > 0 { self.jobs[i].total = Double(e) } } }
    }

    nonisolated func urlSession(_ s: URLSession, downloadTask t: URLSessionDownloadTask, didFinishDownloadingTo at: URL) {
        // (the system's file goes the moment this returns: moved first)
        guard let n = t.taskDescription.flatMap(Int.init) else { return }
        let ok = (t.response as? HTTPURLResponse).map { $0.statusCode == 200 || $0.statusCode == 206 } ?? false
        let mine = FileManager.default.temporaryDirectory.appendingPathComponent("pack-\(n)-\(UUID().uuidString).gz")
        let moved = ok && (try? FileManager.default.moveItem(at: at, to: mine)) != nil
        Task { @MainActor in if moved { self.arrived(n, mine) } else { self.giveUp(n) } }
    }

    nonisolated func urlSession(_ s: URLSession, task t: URLSessionTask, didCompleteWithError e: Error?) {
        guard let e = e as NSError?, let n = t.taskDescription.flatMap(Int.init) else { return }
        if e.code == NSURLErrorCancelled { return }
        Task { @MainActor in self.giveUp(n) }
    }

    nonisolated func urlSessionDidFinishEvents(forBackgroundURLSession s: URLSession) { Task { @MainActor in self.done() } }
}

/// A gzip file read line by line (server/pack.js writes the plain ten-byte header and one JSON object to a line).
enum GzipLines {
    static func read(_ file: URL, _ line: (Data) -> Void) {
        guard let h = try? FileHandle(forReadingFrom: file) else { return }
        defer { try? h.close() }
        guard let head = try? h.read(upToCount: 10), head.count == 10, head[0] == 0x1f, head[1] == 0x8b, head[3] == 0 else { return }
        let cap = 1 << 16
        let out = UnsafeMutablePointer<UInt8>.allocate(capacity: cap)
        defer { out.deallocate() }
        let st = UnsafeMutablePointer<compression_stream>.allocate(capacity: 1)
        defer { st.deallocate() }
        guard compression_stream_init(st, COMPRESSION_STREAM_DECODE, COMPRESSION_ZLIB) == COMPRESSION_STATUS_OK else { return }
        defer { compression_stream_destroy(st) }
        var rest = Data(), over = false
        func take(_ d: Data) {
            rest.append(d)
            var from = rest.startIndex
            while let nl = rest[from...].firstIndex(of: 0x0a) {
                if nl > from { autoreleasepool { line(rest.subdata(in: from..<nl)) } }
                from = nl + 1
            }
            rest = rest.subdata(in: from..<rest.endIndex)
        }
        while !over {
            let piece = (try? h.read(upToCount: cap)) ?? Data()
            let last = piece.isEmpty
            piece.withUnsafeBytes { (b: UnsafeRawBufferPointer) in
                st.pointee.src_ptr = b.bindMemory(to: UInt8.self).baseAddress ?? UnsafePointer(out)
                st.pointee.src_size = piece.count
                while true {
                    st.pointee.dst_ptr = out
                    st.pointee.dst_size = cap
                    let r = compression_stream_process(st, last ? Int32(COMPRESSION_STREAM_FINALIZE.rawValue) : 0)
                    let n = cap - st.pointee.dst_size
                    if n > 0 { take(Data(bytes: out, count: n)) }
                    if r != COMPRESSION_STATUS_OK { over = true; return }
                    if st.pointee.src_size == 0 && n < cap { return }
                }
            }
            if last { over = true }
        }
        if !rest.isEmpty { line(rest) }
    }
}
