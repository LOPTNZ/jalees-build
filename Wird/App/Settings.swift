import SwiftUI
import UIKit
import UniformTypeIdentifiers

// الإعدادات (design-2.5.md section 4): a search over every setting, then seven topics in three groups, each its own
// page (SettingsPages.swift) with a line saying how it is set. On a wide iPad window the topics and the open topic sit
// side by side. The data tools behind them (backup, restore, start from zero, the demo again) and the daily reminder
// are below.

struct SettingsView: View {
    @ObservedObject private var lib = Library.shared
    @Environment(\.look) private var L
    @Environment(\.horizontalSizeClass) private var hsc
    /// the reset confirmation asked for by the debug hook (the data page takes it when it appears)
    @State private var openReset = false
    @State private var query = ""
    /// the phone: the topic pushed, and the setting to show in it
    @State private var pushed: SettingsTopic?
    @State private var pushedFocus: String?
    /// the iPad's two columns: the topic open beside the list
    @State private var picked: SettingsTopic = .look
    @State private var pickedFocus: String?
    /// the two columns are on screen (a wide enough window, not only a regular size class: an iPad in portrait or in
    /// Split View is regular but too narrow, and a tap there must push the topic)
    @State private var twoColumns = false

    var body: some View {
        GeometryReader { g in
            let wide = PadLayout.on && hsc == .regular && UIDevice.current.userInterfaceIdiom == .pad && g.size.width > 760
            Group {
                if wide {
                    split(g.size.width)
                } else {
                    list(split: false)
                }
            }
            .onAppear { twoColumns = wide }
            .onChange(of: wide) { w in
                twoColumns = w
                // a topic pushed in the narrow window goes beside the list when the window widens
                if w, let t = pushed { picked = t; pickedFocus = pushedFocus; pushed = nil; pushedFocus = nil }
            }
        }
        .statusBarBackdrop(Color(L.bg))
        .background(Color(L.bg).ignoresSafeArea())
        .toolbar(.hidden, for: .navigationBar)
        .navigationDestination(isPresented: Binding(get: { pushed != nil }, set: { if !$0 { pushed = nil; pushedFocus = nil } })) {
            if let t = pushed { SettingsTopicPage(topic: t, focus: pushedFocus, openReset: $openReset) }
        }
        // a topic asked for from elsewhere before this tab was ever opened (the library's «إعدادات المكتبة…»)
        .onAppear { if let t = SettingsNav.pending { SettingsNav.pending = nil; open(t, focus: nil) } }
        .onReceive(NotificationCenter.default.publisher(for: .settingsDebug)) { n in
            SettingsNav.pending = nil
            let s = (n.object as? String) ?? ""
            // the confirmation lives on the data page: open it first, it takes the request when it appears
            if s == "reset" { openReset = true; open(.data, focus: nil) }
            // simulator pictures: a search typed (search:<words>), or a topic open (topic:<id>)
            if s.hasPrefix("search:") { query = String(s.dropFirst(7)) }
            if s.hasPrefix("topic:"), let t = SettingsTopic(rawValue: String(s.dropFirst(6))) { open(t, focus: nil) }
        }
    }

    static var version: String { (Bundle.main.object(forInfoDictionaryKey: "CFBundleShortVersionString") as? String) ?? "" }

    private var wideNow: Bool { twoColumns }

    /// a topic opens: pushed on the phone, beside the list on the iPad
    private func open(_ t: SettingsTopic, focus: String?) {
        if wideNow {
            picked = t
            pickedFocus = focus
        } else {
            pushedFocus = focus
            pushed = t
        }
        Haptics.play("sel")
    }

    // MARK: the iPad: the topics, and the open topic beside them

    private func split(_ w: CGFloat) -> some View {
        HStack(spacing: 0) {
            list(split: true).frame(width: min(380, max(300, w * 0.36)))
            Rectangle().fill(Color(L.line)).frame(width: 1).ignoresSafeArea()
            SettingsTopicPage(topic: picked, focus: pickedFocus, openReset: $openReset)
                .id(picked.rawValue + "|" + (pickedFocus ?? ""))
                .environment(\.settingsInline, true)
                .frame(maxWidth: .infinity)
        }
    }

    // MARK: the list of topics (and the search)

    private func list(split: Bool) -> some View {
        ScrollViewReader { proxy in
            ScrollView {
                VStack(alignment: .leading, spacing: JSpace.xl) {
                    HStack(spacing: 12) {
                        Text("الإعدادات").font(JFont.display(28, .bold)).foregroundStyle(Color(L.ink))
                        HeaderSessionChip()
                        Spacer(minLength: 0)
                    }
                    .id("top")

                    JSearchField(prompt: "ابحث في الإعدادات", text: $query)
                        .padding(.top, -JSpace.s)

                    if query.trimmingCharacters(in: .whitespaces).isEmpty {
                        ForEach(SettingsTopic.groups.indices, id: \.self) { i in
                            let g = SettingsTopic.groups[i]
                            JFormSection(title: g.title) {
                                ForEach(g.topics) { t in topicRow(t, split: split) }
                            }
                        }
                    } else {
                        results(split: split)
                    }

                    VStack(spacing: 4) {
                        Text("جَليس " + Self.version).font(JFont.body(13)).foregroundStyle(Color(L.ink2))
                        Text("أعزُّ مكانٍ في الدُّنى سرجُ سابحٍ ... وخيرُ جليسٍ في الزمانِ كتابُ")
                            .font(JFont.quote(15 * 0.9)).foregroundStyle(Color(L.ink2)).multilineTextAlignment(.center)
                    }
                    .frame(maxWidth: .infinity)
                    .padding(.top, JSpace.xs)
                }
                .padding(.horizontal, JSpace.l).padding(.bottom, 110)
                .readableColumn()
            }
            .scrollDismissesKeyboard(.interactively)
            .onReceive(NotificationCenter.default.publisher(for: .tabRetap)) { n in
                // a second tap on the tab closes the open topic (at the list, it goes to its top: Router)
                if (n.object as? String) == "settings", pushed != nil { Router.retapTaken = true; pushed = nil; pushedFocus = nil }
            }
        }
    }

    private func topicRow(_ t: SettingsTopic, split: Bool) -> some View {
        let on = split && picked == t
        return JButtonRow(icon: t.icon, hue: t.hue, title: t.title, sub: t.summary, chevron: !split) { open(t, focus: nil) }
            .background(on ? Color(L.primary).opacity(0.13) : Color.clear)
            .accessibilityAddTraits(on ? [.isSelected] : [])
    }

    @ViewBuilder private func results(split: Bool) -> some View {
        let hits = SettingsIndex.search(query)
        if hits.isEmpty {
            Text("ما لقيت إعداد بهذا الاسم. جرّب كلمة ثانية.").font(JFont.body(15)).foregroundStyle(Color(L.ink2))
        } else {
            JFormSection(title: "النتائج") {
                ForEach(hits) { e in
                    JButtonRow(icon: e.topic.icon, hue: e.topic.hue, title: e.title,
                               sub: Lang.tr(e.topic.title) + " · " + Lang.tr(e.section), chevron: !split) {
                        open(e.topic, focus: e.id)
                    }
                }
            }
        }
    }
}

extension Notification.Name {
    /// debug routes: open the settings' sheets
    static let settingsDebug = Notification.Name("jalees.settingsDebug")
}

/// Opens one topic of the settings from elsewhere in the app (the library's «إعدادات المكتبة…»).
@MainActor
enum SettingsNav {
    static var pending: SettingsTopic?

    static func open(_ t: SettingsTopic) {
        pending = t
        if Router.shared.tab != .settings { Router.shared.select(.settings) }
        // the tab already built takes it now; one built later takes `pending` when it appears
        DispatchQueue.main.async { NotificationCenter.default.post(name: .settingsDebug, object: "topic:" + t.rawValue) }
    }
}

struct BackupFile: Identifiable {
    let id = UUID()
    let data: JSONObject
}

/// The file picker for a backup, opened from the settings, the library's + menu or the welcome page.
@MainActor
final class BackupImport: ObservableObject {
    static let shared = BackupImport()
    @Published var picking = false
}

/// استعادة نسخة: it replaces everything.
struct RestoreSheet: View {
    let file: BackupFile
    @Environment(\.dismiss) private var dismiss
    @Environment(\.look) private var L
    var body: some View {
        let n = file.data.obj("state").arr("books").count
        JSheet(title: "استعادة نسخة") {
            Text("النسخة فيها \(Words.cnt(Double(n), Words.books)) من \(Words.date(file.data.num("exported"), year: true)).")
                .font(JFont.body(15)).foregroundStyle(Color(L.ink))
            Text("بتحل محل كل بياناتك الحالية في التطبيق. قبل الاستعادة نحفظ نسخة من بياناتك الحالية داخل التطبيق، وإذا تبي نسخة معك صدّرها أول.")
                .font(JFont.body(15 * 0.93)).foregroundStyle(Color(L.ink))
                .padding(.horizontal, 14).padding(.vertical, 12).frame(maxWidth: .infinity, alignment: .leading)
                .background(RoundedRectangle(cornerRadius: 14, style: .continuous).fill(Color(L.accentSoft)))
            Button { dismiss(); Backup.restore(file.data) } label: { Text("استعادة").frame(maxWidth: .infinity) }
                .buttonStyle(JButtonStyle(look: L, primary: true))
        }
    }
}

/// ابدأ من الصفر: books, sessions, notes and pictures go; settings and achievements stay.
struct ResetSheet: View {
    @Environment(\.dismiss) private var dismiss
    @Environment(\.look) private var L
    var body: some View {
        JSheet(title: "ابدأ من الصفر") {
            Text("تنحذف كل الكتب والجلسات والملاحظات والصور والروايات المحمّلة. الإعدادات والإنجازات تبقى.").font(JFont.body(15)).foregroundStyle(Color(L.ink))
            Text("إذا تبي تحتفظ فيها، صدّر نسخة احتياطية أول.").font(JFont.body(15 * 0.86)).foregroundStyle(Color(L.ink2))
            Button { dismiss(); Backup.reset() } label: {
                Text("احذف كل شيء").font(JFont.body(16, .semibold)).foregroundStyle(.white)
                    .frame(maxWidth: .infinity, minHeight: 50)
                    .background(RoundedRectangle(cornerRadius: 14, style: .continuous).fill(Color(L.danger)))
            }
            .buttonStyle(.plain)
            Button { dismiss() } label: { Text("تراجع").frame(maxWidth: .infinity) }.buttonStyle(JButtonStyle(look: L))
        }
    }
}

// MARK: - backup, restore, reset, reseed

@MainActor
enum Backup {
    /// The backup file, in the same shape as the web and Android apps: {app, v, exported, state, images, novels}.
    static func export() async -> (Data, String)? {
        let st = Library.shared.state
        var ids: [String] = []
        for b in st.books {
            for i in [b.cover, b.raw.optStr("spine")].compactMap({ $0 }) where !i.isEmpty { ids.append(i) }
            ids += pictures(b)
        }
        let more = BackupMore.export()
        let stateObj = st.json
        let novels = Novels.shared.exportAll()
        return await Task.detached(priority: .userInitiated) { () -> (Data, String)? in
            var images: [String: Any] = [:]
            for id in Set(ids) {
                guard let d = Store.shared.imageData(id) else { continue }
                images[id] = "data:" + Store.mime(of: d) + ";base64," + d.base64EncodedString()
            }
            var out: [String: Any] = ["app": "jalees", "v": 3, "exported": Millis.now, "state": JSONValue.object(stateObj).any, "images": images]
            if !novels.isEmpty { out["novels"] = novels }
            out["more"] = more
            guard let data = try? JSONSerialization.data(withJSONObject: out) else { return nil }
            return (data, "jalees-backup-\(Words.dkey(Millis.now)).json")
        }.value
    }

    /// The pictures in a book's notes: its characters' faces, and whatever was put in any other note.
    private static func pictures(_ b: Book) -> [String] {
        NoteKind.allCases.flatMap { k in b.raw.objs(k.listKey).compactMap { $0.optStr(k == .char ? "photo" : "img") } }.filter { !$0.isEmpty }
    }

    /// A picked file: a Jalees (or Wird) backup goes to the confirmation; anything else is refused.
    static func open(_ url: URL) {
        let ok = url.startAccessingSecurityScopedResource()
        defer { if ok { url.stopAccessingSecurityScopedResource() } }
        guard let d = try? Data(contentsOf: url), let o = JSONValue.parse(d)?.object,
              ["wird", "jalees"].contains(o.str("app")), o.obj("state")["books"]?.array != nil else {
            ToastCenter.shared.show("الملف ما هو نسخة احتياطية من جليس")
            return
        }
        Present.shared.open(.restore(BackupFile(data: o)))
    }

    /// Replaces everything with the backup (pictures not in it stay on disk, as before).
    static func restore(_ data: JSONObject) {
        // what is there now is kept as a copy first (state.before-restore-<time>.json next to the library file)
        if let d = JSONValue.object(Library.shared.state.json).data(), let j = String(data: d, encoding: .utf8) {
            Store.shared.keepSnapshot(j, as: "state.before-restore-\(Int(Date().timeIntervalSince1970)).json")
        }
        var moved: [Int: Int] = [:]
        if let nv = data["novels"]?.array, !nv.isEmpty {
            moved = Novels.shared.importAll(nv.compactMap { $0.any as? [String: Any] })
        }
        if let m = data["more"]?.any as? [String: Any] { BackupMore.restore(m) }
        for (id, v) in data.obj("images") {
            if case .string(let s) = v, s.hasPrefix("data:") { Store.shared.putImage(id, dataURL: s) }
        }
        Library.shared.forgetImages()
        var s = Library.upgrade(data.obj("state"))
        s["timer"] = .null
        s["imgMig"] = .bool(true)
        SessionModel.shared.clear()
        Library.shared.change { $0 = AppState(s); Relink.all(&$0.books, moved) }
        // what the backup's novels have on this phone (downloads are not in a backup) and where their readers are
        NovelShelf.refreshAll()
        home()
        ToastCenter.shared.show("تمت الاستعادة")
        Reminder.sync()
        WidgetFeed.update()
    }

    static func reset() {
        let lib = Library.shared
        // the pictures are only collected here: they are deleted once the empty library is saved, so a stop in between
        // can't leave a library whose covers are gone
        var pictures: [String?] = []
        for b in lib.state.books {
            pictures.append(b.cover)
            pictures.append(b.raw.optStr("spine"))
            pictures += Self.pictures(b)
        }
        let old = lib.state
        SessionModel.shared.clear()
        lib.change { st in
            var o: JSONObject = ["v": .number(3), "demo": .bool(false), "books": .array([]), "sessions": .array([]),
                                 "shelf": .null, "timer": .null, "lastBook": .null, "achInit": .bool(true), "imgMig": .bool(true)]
            o["goals"] = old.rest["goals"] ?? .object(["daily": .number(30), "year": .number(12)])
            o["set"] = .object(old.settings.raw)
            o["ach"] = .object(old.ach)
            st = AppState(Library.upgrade(o))
        }
        lib.saveNow { for p in pictures { lib.deleteImage(p) } }
        Novels.shared.deleteAll()
        home()
        ToastCenter.shared.show("بدأت من الصفر")
        Reminder.sync()
        WidgetFeed.update()
    }

    static func reseed() {
        let lib = Library.shared
        let keep = lib.state.settings.raw, ach = lib.state.ach
        var s = Library.upgrade(Library.seed())
        s["set"] = .object(keep)
        s["ach"] = .object(ach)
        s["achInit"] = .bool(true)
        lib.change { $0 = AppState(s) }
        ShelfStore.ensure(width: UIScreen.main.bounds.width)
        home()
        WidgetFeed.update()
    }

    /// Back to the library's first page, every tab's pages closed.
    private static func home() {
        Present.shared.modal = nil
        Router.shared.paths = [:]
        Router.shared.select(.library)
    }
}

// MARK: - the daily reminder

@MainActor
enum Reminder {
    /// One a day for three weeks, none today once today's goal is met. `ask`: the owner just turned it on.
    static func sync(ask: Bool = false) {
        let st = Library.shared.state
        let r = st.settings.raw.obj("remind")
        // the notification shows on the lock screen, so with the app lock on it names no book
        let b = AppLock.shared.enabled ? nil : st.lastBookId().flatMap { st.book($0) }
        let body = (b.map { $0.status == .reading ? "«\($0.title)» بانتظارك · " : "" } ?? "") + "هدفك {}".with(Words.cnt(st.goals.daily, Words.minutes))
        Notify.remind(["on": r.bool("on"), "time": r.str("time", "21:00"), "skipToday": st.todayMin >= Double(st.goals.daily),
                       "title": "حان وقت القراءة", "body": body]) { granted in
            guard ask, !granted else { return }
            DispatchQueue.main.async { ToastCenter.shared.show("اسمح لجليس بالإشعارات من إعدادات الجوال") }
        }
    }
}

// MARK: - share sheet for files

extension Share {
    /// Writes the data to a temporary file and opens the share sheet (Save to Files, AirDrop…); done(true) when shared.
    @MainActor static func data(_ data: Data, name: String, done: @escaping @MainActor (Bool) -> Void) {
        let url = FileManager.default.temporaryDirectory.appendingPathComponent(name.replacingOccurrences(of: "/", with: "-"))
        guard (try? data.write(to: url, options: .atomic)) != nil, let h = NovelBridge.host else { done(false); return }
        let vc = UIActivityViewController(activityItems: [url], applicationActivities: nil)
        vc.completionWithItemsHandler = { _, completed, _, _ in DispatchQueue.main.async { done(completed) } }
        vc.popoverPresentationController?.sourceView = h.view
        vc.popoverPresentationController?.sourceRect = CGRect(x: h.view.bounds.midX, y: h.view.bounds.maxY - 80, width: 1, height: 1)
        NovelBridge.top(h).present(vc, animated: true)
    }
}
