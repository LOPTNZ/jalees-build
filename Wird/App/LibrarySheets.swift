import SwiftUI
import UIKit

// The library's sheets (inventory-1, section 3.4): adding, the view, the options, the status filter, progress, notes.

//// «إضافة» (design-2.5.md 3.4): three groups (a book, a web novel, a file), each with its colour. Restoring a backup
/// left this sheet: it replaces the whole library and adds nothing (it is in Settings → الخصوصية والبيانات, and on the
/// welcome page).
struct AddMenu: View {
    @Environment(\.dismiss) private var dismiss
    @State private var novel = false

    var body: some View {
        JSheet(title: "إضافة") {
            JFormSection(title: "كتاب") {
                JButtonRow(icon: "book", hue: .teal, title: "كتاب واحد", sub: "بحث بالإنترنت أو يدويًا") { dismiss(); Flows.addBook() }
                JButtonRow(icon: "barcode.viewfinder", hue: .teal, title: "امسح باركود الكتاب", sub: "بالكاميرا، وأختار طبعتك من اللي ألقاه") { dismiss(); Flows.scanAdd() }
                JButtonRow(icon: "square.stack.3d.down.right", hue: .teal, title: "مسح متتابع", sub: "امسح كتاب ورا كتاب، وتنضاف كلها مرة وحدة") { dismiss(); Flows.scanBatch() }
                JButtonRow(icon: "list.bullet", hue: .teal, title: "عدة كتب دفعة واحدة", sub: "اكتب العناوين وكمّل تفاصيلها لاحقًا") { dismiss(); Flows.multiAdd() }
            }
            JFormSection(title: "رواية ويب") {
                JButtonRow(icon: "globe", hue: .blue, title: "رواية من موقع", sub: "الصق رابطها، وتنضاف بفصولها لمكتبتك") { novel = true }
                JButtonRow(icon: "safari", hue: .blue, title: "تصفّح المواقع", sub: "ابحث في كل المواقع اللي يقرأ منها جليس") {
                    dismiss()
                    if Router.shared.tab != .browse { Router.shared.select(.browse) }
                }
                JButtonRow(icon: "folder", hue: .blue, title: "رواية من أداتك", sub: "مجلد الرواية من Novel Scraper، وفصولها تنحفظ كلها") {
                    dismiss()
                    Present.whenClear { NovelArchive.pick() }
                }
            }
            JFormSection(title: "ملف") {
                JButtonRow(icon: "doc.richtext", hue: .amber, title: "كتاب EPUB من ملفاتك", sub: "ينقرأ من مكانه، بدون نسخة ثانية") {
                    dismiss()
                    Present.whenClear { EpubPick.run() }
                }
                JButtonRow(icon: "doc.text", hue: .amber, title: "كتاب PDF من ملفاتك", sub: "ينقرأ من مكانه، وصفحتك تنحفظ") {
                    dismiss()
                    Present.whenClear { PDFBooks.pick() }
                }
            }
        }
        .sheet(isPresented: $novel) { NovelAddSheet { dismiss() } }
    }
}

// An EPUB from the Files app: read in place, added as a book, then its page.
@MainActor
enum EpubPick {
    static func run() {
        guard let h = NovelBridge.host else { return }
        EpubStore.pick(from: NovelBridge.top(h)) { url in
            guard let u = url else { return }
            NovelLibrary.epubAdded(NovelBridge.epubInfo(u))
        }
    }
}

/// «رواية من موقع»: paste a novel's link (or any of its chapters) and it joins the library with its chapters.
struct NovelAddSheet: View {
    var done: () -> Void
    @Environment(\.dismiss) private var dismiss
    @Environment(\.look) private var L
    @State private var url = ""
    @State private var busy = false
    @State private var msg = ""
    @State private var err = ""

    var body: some View {
        JSheet(title: "رواية من موقع") {
            Text("الصق رابط صفحة الرواية أو رابط أي فصل منها، وتصير الرواية كتاب في مكتبتك.").font(JFont.body(14.5)).foregroundStyle(Color(L.ink2))
            VStack(alignment: .leading, spacing: 6) {
                JLabel(text: "الرابط")
                TextField("https://kolnovel.com/series/…", text: $url).font(JFont.body(16)).keyboardType(.URL).textInputAutocapitalization(.never)
                    .autocorrectionDisabled().disabled(busy).environment(\.layoutDirection, .leftToRight)
                    .padding(.horizontal, 12).frame(height: 48)
                    .background(RoundedRectangle(cornerRadius: 12, style: .continuous).fill(Color(L.bg)))
                    .overlay(RoundedRectangle(cornerRadius: 12, style: .continuous).strokeBorder(Color(L.line), lineWidth: 1))
            }
            Text(Self.supported).font(JFont.body(12.5)).foregroundStyle(Color(L.ink2))
            if !err.isEmpty {
                Text(err).font(JFont.body(14)).foregroundStyle(Color(L.ink)).padding(12).frame(maxWidth: .infinity, alignment: .leading)
                    .background(RoundedRectangle(cornerRadius: 14, style: .continuous).fill(Color(L.accentSoft)))
            }
            if busy {
                HStack(spacing: 10) { ProgressView(); Text(msg.isEmpty ? "أتصل بالموقع" : msg).font(JFont.body(14)).foregroundStyle(Color(L.ink2)) }
            } else {
                Button { add() } label: { Label("أضف الرواية", systemImage: "plus").frame(maxWidth: .infinity) }
                    .buttonStyle(JButtonStyle(look: L, primary: true))
            }
        }
        .interactiveDismissDisabled(busy)
    }

    /// the sites Jalees reads itself, and the ones the server adds
    static var supported: String {
        let own = ["kolnovel", "cenele", "rewayat", "layl", "wetriedtls", "wtrlab", "ranobes", "realmnovel"].compactMap { Novel.siteNames[$0] }
        if Lang.english {
            return "Reads from: Kolnovel, Cenele, Rewayat Club, " + own.suffix(5).joined(separator: ", ")
                + ", and the sites your server adds. Others: it tries to read the page in a general way."
        }
        return "يقرأ من: " + own.joined(separator: "، ") + "، ومن المواقع اللي يضيفها سيرفرك. غيرها يجرّب يقرأ صفحتها بشكل عام."
    }

    private func add() {
        let u = url.trimmingCharacters(in: .whitespacesAndNewlines)
        guard u.contains(".") else { err = "الصق رابط الرواية أو رابط فصل منها."; return }
        busy = true; err = ""; msg = "أتصل بالموقع"
        Task {
            let r = await NovelBridge.add(u) { s in msg = s }
            busy = false
            if let e = r["error"] as? String { err = e; return }
            let book = (r["book"] as? String) ?? ""
            dismiss()
            done()
            // the novel's page, and the chapter the link pointed at over it
            NovelBridge.showPage(novel: NovelBridge.num(r["id"]), book: book, openIndex: r["open"].map { NovelBridge.num($0) })
            ToastCenter.shared.show("انضافت «\((r["title"] as? String) ?? "")»")
        }
    }
}

/// «تحديث التقدم»: the volume (for a series) and where you are, in pages, chapters or time.
struct QuickProgress: View {
    let bookID: String
    @ObservedObject private var lib = Library.shared
    @Environment(\.dismiss) private var dismiss
    @Environment(\.look) private var L
    @State private var vi = 0
    @State private var pos: Double = 0
    @State private var err = ""
    @State private var loaded = false

    var body: some View {
        if let b = lib.state.book(bookID) {
            JSheet(title: "تحديث التقدم", subtitle: b.title) {
                if b.series {
                    JLabel(text: "المجلد")
                    Picker("المجلد", selection: $vi) {
                        ForEach(b.volumes.indices, id: \.self) { i in
                            Text("المجلد \(i + 1)" + (b.volumes[i].title.isEmpty ? "" : " · " + b.volumes[i].title)).tag(i)
                        }
                    }
                    .pickerStyle(.menu).tint(Color(L.ink))
                }
                let total = b.volumes.indices.contains(vi) ? b.volumes[vi].total : nil
                JLabel(text: b.unit.time ? "وين وصلت (ساعات ودقائق)" : "وين وصلت (" + b.unit.name + ")")
                PositionField(unitTime: b.unit.time, value: $pos, total: total)
                if let t = total { Text("من " + b.uv(t)).font(JFont.body(13)).foregroundStyle(Color(L.ink2)) }
                if !err.isEmpty { Text(err).font(JFont.body(14)).foregroundStyle(Color(L.danger)) }
                Button { afterEditing(save) } label: { Text("حفظ").frame(maxWidth: .infinity) }.buttonStyle(JButtonStyle(look: L, primary: true))
            }
            .onAppear {
                guard !loaded else { return }
                loaded = true; vi = b.vi; pos = b.pos
            }
        }
    }

    private func save() {
        if let e = ProgressRules.save(bookID, vi: vi, pos: pos) { err = e; return }
        dismiss()
    }
}

/// A position: a number with − and + (pages, chapters), or hours and minutes (audio by time).
struct PositionField: View {
    let unitTime: Bool
    @Binding var value: Double
    var total: Double?
    @Environment(\.look) private var L

    var body: some View {
        if unitTime {
            HStack(spacing: 10) {
                numberBox(Binding(get: { Double(iv(value) / 60) }, set: { value = min(1e6, max(0, $0)) * 60 + Double(iv(value) % 60) }), label: "ساعات")
                Text(":").font(JFont.body(20, .medium))
                numberBox(Binding(get: { Double(iv(value) % 60) }, set: { value = Double(iv(value) / 60) * 60 + min(59, max(0, $0)) }), label: "دقائق")
            }
            .environment(\.layoutDirection, .leftToRight)
        } else {
            HStack(spacing: 10) {
                stepButton("minus") { value = max(0, value - 1) }
                numberBox($value, label: "الموضع")
                stepButton("plus") { value = total.map { min($0, value + 1) } ?? value + 1 }
            }
        }
    }

    /// a whole number of minutes that can't crash Int() (a very long typed number, or a negative one)
    private func iv(_ v: Double) -> Int { v.isFinite ? Int(min(max(v, 0), 1e9)) : 0 }

    private func numberBox(_ v: Binding<Double>, label: String) -> some View {
        TextField(label, value: v, format: .number.grouping(.never).locale(Locale(identifier: "en_US_POSIX")))
            .keyboardType(.asciiCapableNumberPad).multilineTextAlignment(.center).font(JFont.body(20, .medium)).monospacedDigit()
            .frame(height: 48).frame(maxWidth: .infinity)
            .background(RoundedRectangle(cornerRadius: 12, style: .continuous).fill(Color(L.bg)))
            .overlay(RoundedRectangle(cornerRadius: 12, style: .continuous).strokeBorder(Color(L.line), lineWidth: 1))
            .accessibilityLabel(label)
    }

    private func stepButton(_ icon: String, _ action: @escaping () -> Void) -> some View {
        Button(action: { action(); Haptics.play("sel") }) {
            Image(systemName: icon).font(.system(size: 20, weight: .medium)).foregroundStyle(Color(L.ink))
                .frame(width: 48, height: 48)
                .background(RoundedRectangle(cornerRadius: 12, style: .continuous).fill(Color(L.surface)))
                .overlay(RoundedRectangle(cornerRadius: 12, style: .continuous).strokeBorder(Color(L.line), lineWidth: 1))
        }
        .buttonStyle(.plain)
    }
}

/// «أضف إلى «…»»: a quote, a thought, a character, a word, or the progress.
struct AddNoteMenu: View {
    let bookID: String
    @ObservedObject private var lib = Library.shared
    @Environment(\.dismiss) private var dismiss
    @State private var progress = false

    var body: some View {
        let b = lib.state.book(bookID)
        JSheet(title: "أضف إلى «" + (b?.title ?? "") + "»") {
            VStack(spacing: 0) {
                JMenuRow(icon: "quote.opening", title: "اقتباس", sub: "جملة أعجبتك") { dismiss(); Flows.note(bookID, kind: "quote") }
                JMenuRow(icon: "lightbulb", title: "فكرة", sub: "شي خطر في بالك وأنت تقرأ") { dismiss(); Flows.note(bookID, kind: "thought") }
                JMenuRow(icon: "person", title: "شخصية", sub: "اسمها ووصفها وعلاقاتها") { dismiss(); Flows.note(bookID, kind: "char") }
                JMenuRow(icon: "character.book.closed", title: "كلمة", sub: "كلمة جديدة ومعناها") { dismiss(); Flows.note(bookID, kind: "word") }
                if let b = b, !b.isNovel {
                    JMenuRow(icon: "flag", title: "تحديث التقدم", sub: b.posLabel) { progress = true }
                }
            }
        }
        .sheet(isPresented: $progress, onDismiss: { dismiss() }) { QuickProgress(bookID: bookID).presentationDetents([.medium]) }
    }
}
