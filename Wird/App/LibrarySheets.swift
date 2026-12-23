import SwiftUI
import UIKit

// The library's sheets (inventory-1, section 3.4): adding, the view, the options, the status filter, progress, notes.

/// «إضافة» (design-2.5.md 3.4): three groups (a web novel first, what he adds most, then a book and a file), each with its colour. Restoring a backup
/// left this sheet: it replaces the whole library and adds nothing (it is in Settings → الخصوصية والبيانات, and on the
/// welcome page).
struct AddMenu: View {
    @Environment(\.dismiss) private var dismiss
    @State private var novel = false
    /// the next time it opens, it opens «رواية من موقع» over it (the simulator's pictures)
    static var novelFirst = false

    var body: some View {
        JSheet(title: "إضافة") {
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
            JFormSection(title: "كتاب") {
                JButtonRow(icon: "barcode.viewfinder", hue: .teal, title: "امسح باركود الكتاب", sub: "بالكاميرا، وأختار طبعتك من اللي ألقاه") { dismiss(); Flows.scanAdd() }
                JButtonRow(icon: "book", hue: .teal, title: "كتاب واحد", sub: "بحث بالإنترنت أو يدويًا") { dismiss(); Flows.addBook() }
                JButtonRow(icon: "square.stack.3d.down.right", hue: .teal, title: "مسح متتابع", sub: "امسح كتاب ورا كتاب، وتنضاف كلها مرة وحدة") { dismiss(); Flows.scanBatch() }
                JButtonRow(icon: "list.bullet", hue: .teal, title: "عدة كتب دفعة واحدة", sub: "اكتب العناوين وكمّل تفاصيلها لاحقًا") { dismiss(); Flows.multiAdd() }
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
        .onAppear { if Self.novelFirst { Self.novelFirst = false; DispatchQueue.main.asyncAfter(deadline: .now() + 0.4) { novel = true } } }
    }
}

extension Notification.Name {
    /// the library's «إضافة» (object "novel": with «رواية من موقع» over it)
    static let libraryAdd = Notification.Name("jalees.libraryAdd")
}

// An EPUB from the Files app: read in place, added as a book, then its page.
@MainActor
enum EpubPick {
    static func run() {
        guard let h = NovelBridge.host else { return }
        EpubStore.pick(from: NovelBridge.top(h)) { url in
            guard let u = url else { return }
            NovelBridge.importEpub(u)
        }
    }
}

/// «رواية من موقع» (2.5.1, his note: the old screens looked abandoned): paste a novel's link (or any of its chapters), with a
/// paste button; the site is named as soon as it is recognised, with how well Jalees reads it; the sites Jalees reads are
/// cards that open their lists in تصفّح; and one line says what happens with a site that is not there yet.
struct NovelAddSheet: View {
    var done: () -> Void
    @Environment(\.dismiss) private var dismiss
    @Environment(\.look) private var L
    @State private var url = ""
    @State private var busy = false
    @State private var msg = ""
    @State private var err = ""

    /// the sites Jalees reads itself: id, name, home, language, whether it reads their comments
    static let sites: [(id: String, name: String, home: String, lang: String, comments: Bool)] = [
        ("kolnovel", "ملوك الروايات", "https://kolnovel.com/", "ar", true),
        ("rewayat", "نادي الروايات", "https://rewayat.club/", "ar", true),
        ("cenele", "فضاء الروايات", "https://cenele.com/", "ar", true),
        ("layl", "Layl", "https://layl.io/", "ar", true),
        ("realmnovel", "realmnovel", "https://realmnovel.com/", "ar", false),
        ("wtrlab", "WTR-LAB", "https://wtr-lab.com/", "en", false),
        ("wetriedtls", "We Tried TLs", "https://wetriedtls.com/", "en", true),
        ("ranobes", "Ranobes", "https://ranobes.top/", "en", true),
    ]
    private static let hosts: [String: String] = ["kolnovel.com": "kolnovel", "rewayat.club": "rewayat", "cenele.com": "cenele", "layl.io": "layl",
                                                  "realmnovel.com": "realmnovel", "wtr-lab.com": "wtrlab", "wetriedtls.com": "wetriedtls",
                                                  "ranobes.top": "ranobes", "ranobes.net": "ranobes"]

    /// The link in what was pasted or typed: a link alone, one inside a message somebody sent, or one without its https.
    nonisolated static func link(in text: String) -> String? {
        let t = text.trimmingCharacters(in: .whitespacesAndNewlines)
        if let r = t.range(of: #"https?://[^\s<>"“”«»]+"#, options: [.regularExpression, .caseInsensitive]) {
            let l = String(t[r]).trimmingCharacters(in: CharacterSet(charactersIn: ".,،؛)]"))
            return URL(string: l)?.host != nil || URL(string: l.addingPercentEncoding(withAllowedCharacters: CharacterSet(charactersIn: "%#").union(.urlFragmentAllowed)) ?? "")?.host != nil ? l : nil
        }
        guard t.range(of: #"^(www\.)?[a-z0-9-]+(\.[a-z0-9-]+)*\.[a-z]{2,}(/\S*)?$"#, options: [.regularExpression, .caseInsensitive]) != nil else { return nil }
        return "https://" + t
    }

    /// the site of a link, when Jalees reads it itself
    static func site(of text: String) -> (id: String, name: String, home: String, lang: String, comments: Bool)? {
        guard let l = link(in: text), let h = URL(string: l.components(separatedBy: "/").prefix(3).joined(separator: "/"))?.host?.lowercased() else { return nil }
        let host = h.hasPrefix("www.") ? String(h.dropFirst(4)) : h
        guard let id = hosts[host] else { return nil }
        return sites.first { $0.id == id }
    }

    private var looksLikeLink: Bool { Self.link(in: url) != nil }
    /// a novel's name typed where its link goes: looked for in the sites
    private var name: String? {
        let t = url.trimmingCharacters(in: .whitespacesAndNewlines)
        return !looksLikeLink && t.count >= 2 && !t.lowercased().hasPrefix("http") ? t : nil
    }

    var body: some View {
        JSheet(title: "رواية من موقع") {
            Text("الصق رابط صفحة الرواية أو رابط أي فصل منها، وتصير الرواية كتاب في مكتبتك بفصولها. أو اكتب اسمها وأدوّر عليها لك.").font(JFont.body(14.5)).foregroundStyle(Color(L.ink2))
            HStack(spacing: 8) {
                Image(systemName: "link").foregroundStyle(Color(L.ink2))
                TextField("https://…", text: $url).font(JFont.body(16)).keyboardType(.URL).textInputAutocapitalization(.never)
                    .autocorrectionDisabled().disabled(busy).submitLabel(.go).onSubmit { add() }
                if url.isEmpty {
                    PasteButton(payloadType: String.self) { got in
                        if let t = got.first { url = t.trimmingCharacters(in: .whitespacesAndNewlines) }
                    }
                    .labelStyle(.titleOnly).buttonBorderShape(.capsule).controlSize(.small).tint(Color(L.primary))
                } else if !busy {
                    Button { url = ""; err = "" } label: { Image(systemName: "xmark.circle.fill").foregroundStyle(Color(L.ink2)) }
                        .buttonStyle(.plain).accessibilityLabel("امسح الرابط")
                }
            }
            .environment(\.layoutDirection, .leftToRight)
            .padding(.horizontal, 12).frame(height: 50)
            .background(RoundedRectangle(cornerRadius: 12, style: .continuous).fill(Color(L.bg)))
            .overlay(RoundedRectangle(cornerRadius: 12, style: .continuous).strokeBorder(Color(L.line), lineWidth: 1))
            // what the link is, as soon as it is one
            if let s = Self.site(of: url) {
                HStack(spacing: 10) {
                    SiteIcon(home: s.home, name: s.name, look: L, size: 30)
                    VStack(alignment: .leading, spacing: 2) {
                        Text(s.name).font(JFont.body(14.5, .semibold)).foregroundStyle(Color(L.ink))
                        Text(s.comments ? "يقرأ فصولها وتعليقاتها" : "يقرأ فصولها").font(JFont.body(12.5)).foregroundStyle(Color(L.ink2))
                    }
                    Spacer(minLength: 0)
                    Image(systemName: "checkmark.circle.fill").foregroundStyle(Color(L.primary))
                }
                .accessibilityElement(children: .combine)
            } else if looksLikeLink {
                Label("موقع جديد على جليس: يحاول يقرأ صفحتها بشكل عام", systemImage: "sparkle.magnifyingglass")
                    .font(JFont.body(13)).foregroundStyle(Color(L.ink2))
            }
            if !err.isEmpty {
                Text(err).font(JFont.body(14)).foregroundStyle(Color(L.ink)).padding(12).frame(maxWidth: .infinity, alignment: .leading)
                    .background(RoundedRectangle(cornerRadius: 14, style: .continuous).fill(Color(L.accentSoft)))
            }
            if busy {
                HStack(spacing: 10) { ProgressView(); Text(msg.isEmpty ? "أتصل بالموقع" : msg).font(JFont.body(14)).foregroundStyle(Color(L.ink2)) }
            } else if let n = name {
                Button { find(n) } label: { Label("دوّر على «{}» في المواقع".with(n), systemImage: "magnifyingglass").lineLimit(1).frame(maxWidth: .infinity) }
                    .buttonStyle(JButtonStyle(look: L, primary: true))
            } else {
                Button { add() } label: { Label("أضف الرواية", systemImage: "plus").frame(maxWidth: .infinity) }
                    .buttonStyle(JButtonStyle(look: L, primary: true))
                    .disabled(!looksLikeLink)
            }
            JLabel(text: "المواقع اللي يقرأها جليس")
            LazyVGrid(columns: [GridItem(.flexible(), spacing: 10), GridItem(.flexible(), spacing: 10)], spacing: 10) {
                ForEach(Self.sites, id: \.id) { s in
                    Button { browse(s.id) } label: {
                        HStack(spacing: 10) {
                            SiteIcon(home: s.home, name: s.name, look: L, size: 34)
                            VStack(alignment: .leading, spacing: 1) {
                                Text(s.name).font(JFont.body(14, .semibold)).foregroundStyle(Color(L.ink)).lineLimit(1).minimumScaleFactor(0.8)
                                Text(s.lang == "ar" ? "عربي" : "English").font(JFont.body(11.5)).foregroundStyle(Color(L.ink2))
                            }
                            Spacer(minLength: 0)
                        }
                        .padding(10)
                        .background(RoundedRectangle(cornerRadius: 14, style: .continuous).fill(Color(L.surface)))
                        .overlay(RoundedRectangle(cornerRadius: 14, style: .continuous).strokeBorder(Color(L.line), lineWidth: 1))
                        .contentShape(Rectangle())
                    }
                    .buttonStyle(.plain)
                    .accessibilityHint(Text("يفتح رواياته في تصفّح"))
                }
            }
            Text("موقع مو هنا؟ الصق رابط رواية منه وجليس يحاول يقرأها بشكل عام. القراءة الكاملة (تصفّح وبحث وتعليقات) تحتاج تعريف خاص للموقع، يوصل جليس من مستودع المواقع بدون تحديث.")
                .font(JFont.body(12.5)).foregroundStyle(Color(L.ink2)).fixedSize(horizontal: false, vertical: true)
        }
        .interactiveDismissDisabled(busy)
    }

    /// the sites Jalees reads itself, and the ones the server adds (kept for the places that still show it as a line)
    static var supported: String {
        let own = sites.map(\.name)
        if Lang.english { return "Reads from: " + own.joined(separator: ", ") + ", and the sites your server adds. Others: it tries to read the page in a general way." }
        return "يقرأ من: " + own.joined(separator: "، ") + "، ومن المواقع اللي يضيفها سيرفرك. غيرها يجرّب يقرأ صفحتها بشكل عام."
    }

    /// a site's card: its novels in تصفّح
    private func browse(_ id: String) {
        dismiss()
        done()
        Router.shared.select(.browse)
        DispatchQueue.main.asyncAfter(deadline: .now() + 0.4) { NotificationCenter.default.post(name: .browseSite, object: id) }
    }

    /// a name, not a link: «تصفّح» looks for it in every site
    private func find(_ n: String) {
        BrowseTab.asked = n
        dismiss()
        done()
        Router.shared.select(.browse)
        DispatchQueue.main.asyncAfter(deadline: .now() + 0.4) { NotificationCenter.default.post(name: .browseSearch, object: nil) }
    }

    private func add() {
        if let n = name { find(n); return }
        guard let u = Self.link(in: url) else { err = "الصق رابط الرواية أو رابط فصل منها."; return }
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
            JSheet(title: "تحديث التقدم", subtitle: b.title, fit: true) {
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

/// «أضف إلى «…»»: a quote, a thought, a piece of information, a character, a word, or the progress.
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
                JMenuRow(icon: "info.circle", title: "معلومة", sub: "عن عالمه أو نظامه أو تاريخه") { dismiss(); Flows.note(bookID, kind: "info") }
                JMenuRow(icon: "person", title: "شخصية", sub: "اسمها ووصفها وعلاقاتها") { dismiss(); Flows.note(bookID, kind: "char") }
                JMenuRow(icon: "character.book.closed", title: "كلمة", sub: "كلمة جديدة ومعناها") { dismiss(); Flows.note(bookID, kind: "word") }
                if let b = b, !b.isNovel {
                    JMenuRow(icon: "flag", title: "تحديث التقدم", sub: b.posLabel) { progress = true }
                }
            }
        }
        .sheet(isPresented: $progress, onDismiss: { dismiss() }) { QuickProgress(bookID: bookID) }
    }
}
