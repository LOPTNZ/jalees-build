import SwiftUI
import Combine

// A novel's page, the parts that make it a book of the library like any other (2.5, NovelShelf): what of it is on the
// phone, a date to finish it by, and taking it out of the library. The page's own layout places them.

/// «على جوالك»: how much of the novel is on the phone and its size, how much can be read without a connection, and
/// «حمّل الكل» · «حمّل الجديد» · «احذف التحميل».
struct NovelStorageCard: View {
    @ObservedObject var model: NovelPageModel
    @ObservedObject private var downloads = Downloads.shared
    @State private var bytes = 0
    @State private var askDrop = false
    @State private var askAgain = false

    private var L: JLook { model.look }

    var body: some View {
        let chs = model.chapters
        let saved = chs.filter(\.saved).count
        let missing = NovelOffline.missing(chs)
        let ahead = NovelOffline.ahead(chs, current: model.currentIndex)
        let readSaved = NovelOffline.readSaved(chs)
        VStack(alignment: .leading, spacing: 10) {
            JHeading(look: L, title: "على جوالك")
            HStack(spacing: 8) {
                Image(systemName: saved > 0 && missing.isEmpty ? "checkmark.circle.fill" : "arrow.down.circle")
                    .font(.system(size: 15, weight: .semibold)).foregroundStyle(Color(saved > 0 ? L.primary : L.ink2))
                Text(saved == 0 ? "ما فيه فصول محمّلة" : "محمّل \(saved) من \(chs.count) \(Words.fasl(chs.count)) · " + NovelOffline.size(bytes))
                    .font(JFont.body(14.5, .medium)).foregroundStyle(Color(L.ink))
                Spacer(minLength: 0)
            }
            .accessibilityElement(children: .combine)
            .accessibilityIdentifier("novel-storage")
            // (2.6.2, his note: «تقدر تقرأ N بدون نت» said nothing more than what is saved, and differed between screens)
            Text("الفصول المحمّلة تنقرأ بدون نت وتنفتح على طول.")
                .font(JFont.body(13)).foregroundStyle(Color(L.ink2))
            // this novel's chapters in the queue: how many are left, and stopping or going on (2.6.2, his note)
            let ids = Set(chs.map(\.id))
            let left = downloads.waiting.filter { ids.contains($0) }.count
            if left > 0 {
                HStack(spacing: 10) {
                    Image(systemName: downloads.paused ? "pause.circle.fill" : "arrow.down.circle.fill").foregroundStyle(Color(L.primary))
                    Text(downloads.paused ? "التحميل موقّف · باقي \(left)" : "يحمّل · باقي \(left)")
                        .font(JFont.body(14, .medium)).foregroundStyle(Color(L.ink)).monospacedDigit()
                    Spacer(minLength: 4)
                    Button(downloads.paused ? "كمّل" : "إيقاف مؤقت") { downloads.paused ? downloads.resume() : downloads.pause() }
                        .font(JFont.body(14, .semibold)).foregroundStyle(Color(L.primary)).buttonStyle(.plain)
                        .accessibilityIdentifier("dl-pause")
                    Button("ألغِ") { downloads.cancel() }.font(JFont.body(14)).foregroundStyle(Color(L.ink2)).buttonStyle(.plain)
                }
                .padding(10)
                .background(RoundedRectangle(cornerRadius: 12, style: .continuous).fill(Color(L.surface2)))
            }
            Flow(spacing: 8) {
                if !missing.isEmpty {
                    Button { model.act("download", missing) } label: { Label("حمّل الكل", systemImage: "arrow.down.circle.fill") }
                        .buttonStyle(JButtonStyle(look: L, small: true))
                }
                if !ahead.isEmpty && ahead.count < missing.count {
                    Button { model.act("download", ahead) } label: { Label("حمّل الجديد", systemImage: "arrow.down.circle") }
                        .buttonStyle(JButtonStyle(look: L, small: true))
                }
                if saved > 0 {
                    // (2.6.2, his note: the site corrected chapters he had saved, and the only way was to delete everything)
                    Button { askAgain = true } label: { Label("أعد التحميل", systemImage: "arrow.clockwise") }
                        .buttonStyle(JButtonStyle(look: L, small: true))
                        .accessibilityIdentifier("dl-again")
                    Button { askDrop = true } label: { Label("احذف التحميل", systemImage: "trash") }
                        .buttonStyle(JButtonStyle(look: L, small: true, danger: true))
                }
            }
        }
        .confirmationDialog("أعد تحميل الفصول من الموقع؟", isPresented: $askAgain, titleVisibility: .visible) {
            Button("كل المحمّل (\(saved))") { model.act("redownload", chs.filter(\.saved).map(\.id)) }
            Button("فصول أختارها من القائمة") { model.selecting = true; model.selA = nil; model.selB = nil }
            Button("إلغاء", role: .cancel) {}
        } message: { Text("نصها المحفوظ يتبدّل بنصها الحين في الموقع (لو صُحّحت). تقدر تحدد من فصل إلى فصل من قائمة الفصول.") }
        .confirmationDialog("احذف التحميل؟", isPresented: $askDrop, titleVisibility: .visible) {
            if !readSaved.isEmpty && readSaved.count < saved {
                Button("المقروء فقط (\(readSaved.count))", role: .destructive) { model.act("undownload", readSaved) }
            }
            Button("كل المحمّل (\(saved))", role: .destructive) { model.act("undownload", chs.filter(\.saved).map(\.id)) }
            Button("إلغاء", role: .cancel) {}
        } message: { Text("الفصول تبقى في القائمة، وترجع من الموقع لما تفتحها.") }
        // the size is read away from the screen's thread, again whenever what is on the phone changes
        .task(id: saved) {
            let id = model.novel.id
            bytes = await Task.detached(priority: .utility) { NovelShelf.storage(id).bytes }.value
        }
    }
}

/// «حدد موعد تبي تنهيها قبله» and «بهذا المعدل تنهيها تقريبًا», as a book's page has them, while it is being read.
struct NovelGoalRow: View {
    let bookID: String
    let look: JLook
    /// a web novel («تنهيها»), or an EPUB book («تنهيه»)
    var feminine = true
    @State private var key = ""
    @State private var setting = false

    var body: some View {
        // (read here so a change of it draws the row again)
        let _ = key
        let st = Library.shared.state
        VStack(alignment: .leading, spacing: 8) {
            if let b = st.book(bookID), b.status == .reading {
                if let est = st.estFinishDate(b) {
                    pill("flag", feminine ? "بهذا المعدل تنهيها تقريبًا" : "بهذا المعدل تنهيه تقريبًا", Words.date(est))
                }
                if let t = Words.fromIso(b.target) {
                    Button { setting = true } label: {
                        pill("flag.checkered", (feminine ? "هدفك تنهيها قبل " : "هدفك تنهيه قبل ") + Words.date(t), need(b, st, days: ((t - Millis.now) / DAY).rounded(.up)))
                    }
                    .buttonStyle(.plain)
                } else {
                    Button { setting = true } label: {
                        Label(feminine ? "حدد موعد تبي تنهيها قبله" : "حدد موعد تبي تنهيه قبله", systemImage: "flag").font(JFont.body(14.5))
                    }
                    .buttonStyle(.plain).foregroundStyle(Color(look.ink))
                }
            }
        }
        // only what this row shows: the library's other changes don't redraw it
        .onReceive(Library.shared.$state.map { s -> String in
            guard let b = s.book(bookID) else { return "" }
            return "\(b.status.rawValue)|\(b.target)|\(b.pos)|\(s.sessions.count)"
        }.removeDuplicates()) { key = $0 }
        .sheet(isPresented: $setting) {
            TargetSheet(bookID: bookID).presentationDetents([.medium]).environment(\.look, look).environment(\.layoutDirection, Lang.direction)
        }
    }

    private func need(_ b: Book, _ st: AppState, days: Double) -> String {
        if days <= 0 { return "انتهى الموعد" }
        if let r = st.remainUnits(b) { return "تحتاج " + Words.cnt((r / days).rounded(.up), b.unit.forms) + " يوميًا" }
        return Words.cnt(days, Words.days) + " باقية"
    }

    private func pill(_ icon: String, _ text: String, _ value: String) -> some View {
        HStack(spacing: 8) {
            Image(systemName: icon).foregroundStyle(Color(look.primary))
            Text(text).font(JFont.body(13.5)).foregroundStyle(Color(look.ink))
            Spacer(minLength: 4)
            Text(value).font(JFont.body(13.5, .semibold)).foregroundStyle(Color(look.ink))
        }
        .padding(.horizontal, 12).frame(minHeight: 44)
        .background(RoundedRectangle(cornerRadius: 12, style: .continuous).fill(Color(look.surface)))
        .overlay(RoundedRectangle(cornerRadius: 12, style: .continuous).strokeBorder(Color(look.line), lineWidth: 1))
    }
}

/// «حذف من المكتبة»: what goes with a web novel or an EPUB book. Its sessions and its notebook go with the book and
/// come back with «تراجع»; its downloaded chapters stay unless asked; your server can stop following it.
struct NovelRemoveSheet: View {
    let bookID: String
    let novel: Novel
    /// runs as the book leaves (the page closes)
    let removed: () -> Void
    @Environment(\.dismiss) private var dismiss
    @Environment(\.look) private var L
    @State private var choice = RemovalChoice()
    @State private var saved = 0
    @State private var bytes = 0

    var body: some View {
        let st = Library.shared.state
        let b = st.book(bookID)
        let epub = novel.source == "epub"
        let server = ServerLink.isOn && RemovalPlan.followable(novel.source)
        let notes = Self.noteCount(b)
        let sessions = st.sessions(of: bookID).count
        JSheet(title: epub ? "حذف الكتاب من المكتبة" : "حذف الرواية من المكتبة", subtitle: b?.title) {
            Text(epub ? "يطلع من مكتبتك مع جلساته (\(sessions)) وكل ما في دفتره." : "تطلع من مكتبتك مع جلساتها (\(sessions)) وكل ما في دفترها.")
                .font(JFont.body(15)).foregroundStyle(Color(L.ink))
            if notes > 0 {
                Label(epub ? "دفتره (\(notes) من الاقتباسات والأفكار والكلمات والشخصيات والتظليلات) محفوظ على الكتاب نفسه: ينحذف معه، و«تراجع» يرجّعه كامل."
                           : "دفترها (\(notes) من الاقتباسات والأفكار والكلمات والشخصيات والتظليلات) محفوظ على الكتاب نفسه: ينحذف معه، و«تراجع» يرجّعه كامل.",
                      systemImage: "book.closed")
                    .font(JFont.body(13.5)).foregroundStyle(Color(L.ink2))
            }
            if epub {
                Label("ملف الكتاب نفسه يبقى في مكانه في «الملفات»، وتقدر تفتحه في جليس مرة ثانية.", systemImage: "doc")
                    .font(JFont.body(13.5)).foregroundStyle(Color(L.ink2))
            } else if saved > 0 {
                JSwitchRow(title: "احذف الفصول المحمّلة أيضًا",
                           sub: "\(saved) \(Words.fasl(saved)) · " + NovelOffline.size(bytes) + ". لو خليتها، تبقى في «التحميلات» وترجع معها لو أضفتها مرة ثانية.",
                           on: $choice.dropDownloads)
            }
            if server {
                JSwitchRow(title: "أوقف متابعتها في سيرفرك", sub: "يوقفها سيرفرك مؤقتًا وأرشيفها يبقى عنده، وتقدر ترجّعها من صفحة السيرفر.",
                           on: $choice.stopFollowing)
            }
            Button(role: .destructive) { confirm() } label: {
                Label("احذف من المكتبة", systemImage: "trash").frame(maxWidth: .infinity)
            }
            .buttonStyle(JButtonStyle(look: L, danger: true))
            .accessibilityIdentifier("remove-confirm")
            Text("تقدر تتراجع خلال ثواني من الرسالة اللي تطلع تحت.").font(JFont.body(12.5)).foregroundStyle(Color(L.ink2))
        }
        .onAppear {
            let id = novel.id
            Task {
                let s = await Task.detached(priority: .userInitiated) { NovelShelf.storage(id) }.value
                saved = s.saved
                bytes = s.bytes
                counted = true
            }
        }
    }

    /// everything in the book's notebook (counted in steps: one long sum was too much for the compiler)
    private static func noteCount(_ b: Book?) -> Int {
        guard let b = b else { return 0 }
        var n: Int = b.quotes.count
        n += b.thoughts.count
        n += b.words.count
        n += b.chars.count
        n += b.marks.count
        n += b.bmarks.count
        return n
    }

    /// what is on the phone has been counted (until then nothing is decided from it)
    @State private var counted = false

    private func confirm() {
        var c = choice
        // nothing of it on the phone: nothing to keep, so the novel goes whole (its chapter list, history, comments)
        // once the undo has passed, and «السجل» doesn't keep a novel that is gone
        if counted && saved == 0 && novel.source != "epub" { c.dropDownloads = true }
        let id = bookID, done = removed, chosen = c
        Haptics.play("warn")
        dismiss()
        // once the sheet has gone: the page closes, then the book leaves (and its undo shows)
        DispatchQueue.main.asyncAfter(deadline: .now() + 0.35) {
            done()
            NovelShelf.remove(id, choice: chosen)
        }
    }
}

extension Notification.Name {
    /// for the simulator's pictures (route `page-remove`): the open novel page asks «حذف من المكتبة»
    static let novelRemoveAsk = Notification.Name("jalees.novelRemoveAsk")
}
