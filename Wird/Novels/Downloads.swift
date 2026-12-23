import Network
import SwiftUI

/// Is there a connection at all? Heard from the system; a download waits for it instead of failing chapter after chapter.
@MainActor
final class Connection {
    static let shared = Connection()
    private(set) var online = true
    private let monitor = NWPathMonitor()
    private var waiters: [CheckedContinuation<Void, Never>] = []

    private init() {
        monitor.pathUpdateHandler = { path in
            let on = path.status == .satisfied
            Task { @MainActor in Connection.shared.heard(on) }
        }
        monitor.start(queue: .global(qos: .utility))
    }

    private func heard(_ on: Bool) {
        online = on
        if on { wake() }
    }

    func untilOnline() async {
        guard !online else { return }
        await withCheckedContinuation { waiters.append($0) }
    }

    /// Lets whoever waits look again (the connection is back, or the queue it waited for was stopped).
    func wake() {
        let w = waiters
        waiters = []
        w.forEach { $0.resume() }
    }
}

/// Downloads chapters one after another, quietly, so they can be read without a connection. The queue is kept: it goes on
/// after Jalees was closed, waits while there is no connection, and stops (never empties) when a site refuses.
@MainActor
final class Downloads: ObservableObject {
    static let shared = Downloads()

    @Published private(set) var waiting: [Int] = []
    @Published private(set) var done = 0
    /// chapters that did not come in this run: «أعد المحاولة» puts them back
    @Published private(set) var failed: [Int] = []
    /// how many of `done` came from your server (ServerFirst), shown in the progress line
    @Published private(set) var fromServer = 0
    /// stopped for now, by him or by a site that refuses: the queue stays, «كمّل» goes on from where it stopped
    @Published private(set) var paused = false
    /// no connection: the queue goes on by itself when it is back
    @Published private(set) var offline = false
    /// chapters asked for again from their site (the saved copy stays until the new one is here)
    private var anew = Set<Int>()
    private var running = false
    private static let key = "downloads.waiting", anewKey = "downloads.anew"

    /// downloading now (a paused queue is not)
    var active: Bool { !waiting.isEmpty && !paused }

    /// What the queue is doing, for the line over its bar.
    func line(_ left: Int) -> String {
        if paused { return "التحميل موقّف · باقي \(left)" }
        return offline ? "ينتظر الاتصال · باقي \(left)" : "يحمّل · باقي \(left)"
    }

    func add(_ ids: [Int]) {
        // many chapters of one novel: his server packs them and iOS brings them down, with Jalees closed too
        if ids.count >= PackDownload.least, ServerFirst.usable, !ids.contains(where: anew.contains),
           DB.shared.query("SELECT DISTINCT novel FROM chapters WHERE id IN (" + ids.map(String.init).joined(separator: ",") + ")").count == 1 {
            Task { if !(await PackDownload.shared.start(ids)) { queue(ids) } }
            return
        }
        queue(ids)
    }

    /// One after another, here.
    func queue(_ ids: [Int]) {
        let queued = Set(waiting)
        let fresh = ids.filter { !queued.contains($0) && !PackDownload.shared.coming($0) }
        guard !fresh.isEmpty else { return }
        if waiting.isEmpty { begin() }
        failed.removeAll { fresh.contains($0) }
        waiting.append(contentsOf: fresh)
        // a new download goes on at once, also after a pause
        paused = false
        save()
        start()
    }

    /// These chapters again from the site (his note: the site corrected chapters he had saved). Each saved copy is replaced
    /// when the new one arrives, never before: a site that does not answer costs nothing.
    func again(_ ids: [Int]) {
        anew.formUnion(ids)
        waiting.removeAll { ids.contains($0) }
        add(ids)
    }

    func retry(_ ids: [Int]) {
        failed.removeAll { ids.contains($0) }
        add(ids)
    }

    func pause() {
        paused = true
        save()
        Connection.shared.wake()
    }

    func resume() {
        paused = false
        guard !waiting.isEmpty else { return }
        save()
        start()
    }

    /// Drops these chapters from the queue (a novel's page: only its own), or all of them.
    func cancel(_ ids: Set<Int>? = nil) {
        PackDownload.shared.cancel(ids)
        waiting.removeAll { ids?.contains($0) ?? true }
        failed.removeAll { ids?.contains($0) ?? true }
        anew.formIntersection(waiting)
        if waiting.isEmpty { paused = false }
        save()
        Connection.shared.wake()
    }

    /// The queue left when Jalees was closed (or put away by the system): it goes on by itself.
    func restore() {
        PackDownload.shared.restore()
        func ids(_ k: String) -> [Int] { (DB.shared.get(k) ?? "").split(separator: ",").compactMap { Int($0) } }
        let left = ids(Self.key)
        guard waiting.isEmpty, !left.isEmpty else { return }
        anew = Set(ids(Self.anewKey)).intersection(left)
        let still = left.filter { id in anew.contains(id) || Novels.shared.chapter(id).map { !$0.saved } ?? false }
        guard !still.isEmpty else { save(); return }
        NSLog("jalees downloads: %d left from before, going on", still.count)
        begin()
        waiting = still
        start()
    }

    private func begin() { done = 0; failed = []; fromServer = 0; ServerFirst.newRun() }

    private func save() {
        func keep(_ k: String, _ ids: [Int]) { DB.shared.set(k, ids.isEmpty ? nil : ids.map(String.init).joined(separator: ",")) }
        keep(Self.key, waiting)
        keep(Self.anewKey, waiting.filter(anew.contains))
    }

    private func start() {
        guard !running, !paused, !waiting.isEmpty else { return }
        running = true
        Task { await run() }
    }

    /// The extra time the system gives after he leaves Jalees (about half a minute), held where its own ending can reach it.
    private final class BackgroundTime: @unchecked Sendable { var id: UIBackgroundTaskIdentifier = .invalid }

    private func run() async {
        let bg = BackgroundTime()
        bg.id = UIApplication.shared.beginBackgroundTask(withName: "jalees downloads") {
            UIApplication.shared.endBackgroundTask(bg.id)
            bg.id = .invalid
        }
        defer { if bg.id != .invalid { UIApplication.shared.endBackgroundTask(bg.id) } }
        var shown = 0, silent = 0
        // the pages reload on real progress only, every ten chapters
        func progressed() { if done >= shown + 10 { shown = done; NovelBridge.pageNeedsReload() } }
        while !paused, let id = waiting.first {
            guard Connection.shared.online else {
                offline = true
                await Connection.shared.untilOnline()
                offline = false
                continue
            }
            guard let ch = Novels.shared.chapter(id), anew.contains(id) || !ch.saved else { finish(id); done += 1; continue }
            // the server first: this novel's next chapters it holds come in one request (60 at a time), the rest from the site
            if !anew.contains(id), ServerFirst.usable, !ServerFirst.skip(id) {
                let got = await ServerFirst.fill(startingAt: ch, queue: waiting.filter { !anew.contains($0) })
                if !got.isEmpty {
                    done += got.count; fromServer += got.count
                    waiting.removeAll { got.contains($0) }
                    save()
                    progressed()
                    continue
                }
            }
            // each chapter's own novel decides the site (the queue can hold chapters of several novels)
            let source = Novels.shared.novel(ch.novel)?.source ?? ""
            do {
                _ = try await Novels.shared.text(ch, source: source, refresh: anew.contains(id))
                done += 1
                silent = 0
                if Comments.keptWithDownloads(source), ReaderSettings.shared.prefs.comments, anew.contains(id) || Comments.saved(ch.id) == nil {
                    await Comments.keepAll(source: source, chapterURL: ch.url, chapter: ch.id, novel: ch.novel)
                }
            } catch NovelError.blocked {
                // the site wants its check and it was not passed: the run stops where it is, with one message
                paused = true
                Toaster.show("الموقع طلب تحقق ما انحل، ووقفت التحميل مؤقتًا. افتح فصل من الموقع وحلّ التحقق، وبعدها اضغط «كمّل».")
                break
            } catch {
                if case NovelError.network = error {
                    // the connection went while it was asked: the chapter waits its turn again
                    if !Connection.shared.online { continue }
                    silent += 1
                }
                if silent >= 4 {
                    silent = 0
                    paused = true
                    Toaster.show("الموقع ما يرد، ووقفت التحميل مؤقتًا. «كمّل» في تبويب التحميلات يرجّعه.")
                    break
                }
                if waiting.first == id { failed.append(id) }
            }
            finish(id)
            if done % 5 == 0 { save() }
            progressed()
            try? await Task.sleep(nanoseconds: 350_000_000)
        }
        running = false
        save()
        NovelBridge.pageNeedsReload()
        // 2.5: the books in the library hear what is on the phone now (their «المحمّلة» mark and filter)
        NovelShelf.refreshAll()
        // stopped and started again while the last chapter was still on its way
        if active { start() }
    }

    /// cancel() may have emptied the queue (or add() refilled it) while this chapter loaded: only it leaves.
    private func finish(_ id: Int) {
        if waiting.first == id { waiting.removeFirst() }
        anew.remove(id)
    }
}

/// The queue where it shows (a novel's page, «على جوالك», the downloads tab): what it is doing, stop and go on, drop it; and
/// the chapters that did not come, with another try. `only`: a novel's own chapters (its buttons touch only them).
struct DownloadLine: View {
    let look: JLook
    var only: Set<Int>? = nil
    /// the bar of the whole run (the downloads tab)
    var bar = false
    @ObservedObject private var q = Downloads.shared
    @ObservedObject private var packs = PackDownload.shared

    var body: some View {
        let whole = packs.jobs.filter { j in only.map { o in j.ids.contains(where: o.contains) } ?? true }
        let left = only.map { o in q.waiting.filter(o.contains).count } ?? q.waiting.count
        let lost = only.map { o in q.failed.filter(o.contains) } ?? q.failed
        VStack(alignment: .leading, spacing: 8) {
            ForEach(whole, id: \.novel) { j in pack(j) }
            if left > 0 {
                HStack(spacing: 12) {
                    Image(systemName: q.paused ? "pause.circle.fill" : q.offline ? "wifi.slash" : "arrow.down.circle.fill").foregroundStyle(Color(look.primary))
                    Text(q.line(left)).font(JFont.body(14, .medium)).foregroundStyle(Color(look.ink)).monospacedDigit().lineLimit(1).minimumScaleFactor(0.85)
                    Spacer(minLength: 0)
                    Button(q.paused ? "كمّل" : "إيقاف مؤقت") { Haptics.play("sel"); q.paused ? q.resume() : q.pause() }
                        .font(JFont.body(14, .semibold)).foregroundStyle(Color(look.primary)).accessibilityIdentifier("dl-pause")
                    Button("ألغِ") { q.cancel(only) }.font(JFont.body(14)).foregroundStyle(Color(look.ink2))
                }
                if bar { ProgressView(value: Double(q.done), total: Double(max(1, q.done + q.waiting.count))).tint(Color(look.primary)) }
                // ServerFirst: how many came from your server instead of the site
                if q.fromServer > 0 {
                    Text("من سيرفرك: {}".tr.replacingOccurrences(of: "{}", with: "\(q.fromServer)")).font(JFont.body(12.5)).foregroundStyle(Color(look.ink2))
                }
            }
            if !lost.isEmpty {
                HStack(spacing: 12) {
                    Image(systemName: "exclamationmark.circle").foregroundStyle(Color(look.ink2))
                    Text("ما نزل \(lost.count) \(Words.fasl(lost.count))").font(JFont.body(14)).foregroundStyle(Color(look.ink)).monospacedDigit()
                    Spacer(minLength: 0)
                    Button("حاول مرة ثانية") { q.retry(lost) }.font(JFont.body(14, .semibold)).foregroundStyle(Color(look.primary))
                }
            }
        }
        // (a list's row gives one tap to all its buttons unless each has its own)
        .buttonStyle(.borderless)
    }

    /// a whole novel on its way as one file
    private func pack(_ j: PackDownload.Job) -> some View {
        let p = j.total > 0 ? min(1, j.bytes / j.total) : 0
        return VStack(alignment: .leading, spacing: 6) {
            HStack(spacing: 12) {
                Image(systemName: "shippingbox.fill").foregroundStyle(Color(look.primary))
                Text(verbatim: (only == nil ? j.title + " · " : "") + (j.state == "packing" ? "سيرفرك يجهّزها…".tr : j.state == "saving" ? "تنحفظ…".tr : "تنزل كاملة · {}".with(Words.pct(p))))
                    .font(JFont.body(14, .medium)).foregroundStyle(Color(look.ink)).monospacedDigit().lineLimit(1).minimumScaleFactor(0.85)
                Spacer(minLength: 0)
                Button("ألغِ") { packs.cancel(Set(j.ids)) }.font(JFont.body(14)).foregroundStyle(Color(look.ink2))
            }
            if j.state == "coming" { ProgressView(value: p).tint(Color(look.primary)) }
            Text("تقدر تطلع من جليس أو تقفل الجوال، وتكمل وحدها.").font(JFont.body(12.5)).foregroundStyle(Color(look.ink2))
        }
        .accessibilityIdentifier("dl-pack")
    }

    /// Is there anything to show here?
    static func has(_ only: Set<Int>? = nil) -> Bool {
        if PackDownload.shared.has(only) { return true }
        let q = Downloads.shared
        guard let o = only else { return !q.waiting.isEmpty || !q.failed.isEmpty }
        return q.waiting.contains(where: o.contains) || q.failed.contains(where: o.contains)
    }
}
