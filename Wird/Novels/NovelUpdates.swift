import SwiftUI
import WebKit
import Translation

// MARK: - NovelUpdates inside the novel's page (2.6.2, his note: its information in «عن الرواية», not a link to it)
//
// NovelUpdates asks Cloudflare to check that a person is looking before it shows a page, and turns apps away. So Jalees
// opens it in a browser of its own: the novel's English name (from its site's page) is searched, he passes the check
// himself if it asks (once: the browser remembers it), and the novel's page he reaches is read and kept with the novel.

/// What NovelUpdates says about a novel, kept with it (DB «nu.<novel id>»).
struct NUInfo: Codable, Equatable {
    struct Link: Codable, Equatable, Hashable {
        var title: String
        var url: String
        /// «prequel», «sequel», «side story»…
        var note: String = ""
    }
    var url: String
    var title: String
    var names: [String] = []
    var type = ""
    var genres: [String] = []
    var tags: [String] = []
    var lang = ""
    var authors: [String] = []
    var year = ""
    var status = ""
    var licensed = ""
    var translated = ""
    var publisher: [String] = []
    var desc = ""
    var rating: Double?
    var ratingMax: Double?
    var votes: Int?
    var readers: Int?
    var cover = ""
    var related: [Link] = []
    var recs: [Link] = []
    var fetched: Double = 0
}

enum NUStore {
    static func get(_ novel: Int) -> NUInfo? {
        guard let s = DB.shared.get("nu.\(novel)"), let d = s.data(using: .utf8) else { return nil }
        return try? JSONDecoder().decode(NUInfo.self, from: d)
    }

    static func save(_ i: NUInfo, novel: Int) {
        guard let d = try? JSONEncoder().encode(i) else { return }
        DB.shared.set("nu.\(novel)", String(data: d, encoding: .utf8))
    }

    static func remove(_ novel: Int) { DB.shared.set("nu.\(novel)", nil) }

    /// The novel's English name, from its own site's page (ملوك الروايات writes it under the Arabic one), kept once found.
    @MainActor
    static func englishName(_ n: Novel) async -> String? {
        if let s = DB.shared.get("nu.alt.\(n.id)"), !s.isEmpty { return s }
        guard n.source != "epub", n.source != "sample", let page = try? await Fetcher.html(n.url),
              let info = try? await SourceEngine.shared.run(n.source, "series", html: page, url: n.url) as? [String: Any] else { return nil }
        // «Reverend Insanity | Master of GU»: the first of its names
        let alt = ((info["alt"] as? String) ?? "").split(whereSeparator: { "|/،,".contains($0) }).first
            .map { String($0).trimmingCharacters(in: .whitespaces) } ?? ""
        guard alt.range(of: "[A-Za-z]{2}", options: .regularExpression) != nil else { return nil }
        DB.shared.set("nu.alt.\(n.id)", alt)
        return alt
    }

    /// letters and digits only, lower case: «Reverend Insanity» = «reverend-insanity»
    static func key(_ s: String) -> String { s.lowercased().filter { $0.isLetter || $0.isNumber } }
}

/// NovelUpdates' words in Jalees's (its genres are a fixed list; tags stay as they are, there are hundreds).
enum NUWords {
    static let genres: [String: String] = [
        "Action": "أكشن", "Adult": "للكبار", "Adventure": "مغامرة", "Comedy": "كوميديا", "Drama": "دراما", "Ecchi": "إيتشي",
        "Fantasy": "فانتازيا", "Gender Bender": "تبدّل الجنس", "Harem": "حريم", "Historical": "تاريخية", "Horror": "رعب",
        "Josei": "جوسي", "Martial Arts": "فنون قتالية", "Mature": "ناضجة", "Mecha": "ميكا", "Mystery": "غموض",
        "Psychological": "نفسية", "Romance": "رومانسية", "School Life": "حياة مدرسية", "Sci-fi": "خيال علمي", "Seinen": "سينين",
        "Shoujo": "شوجو", "Shoujo Ai": "شوجو آي", "Shounen": "شونين", "Shounen Ai": "شونين آي", "Slice of Life": "حياة يومية",
        "Smut": "للكبار", "Sports": "رياضة", "Supernatural": "خارقة للطبيعة", "Tragedy": "مأساة", "Wuxia": "ووشيا",
        "Xianxia": "شيانشيا", "Xuanhuan": "شوانهوان", "Yaoi": "ياوي", "Yuri": "يوري"
    ]
    static func genre(_ g: String) -> String { genres[g] ?? g }
    static func type(_ t: String) -> String {
        ["Web Novel": "رواية ويب", "Light Novel": "رواية خفيفة", "Published Novel": "رواية منشورة"][t] ?? t
    }
    static func lang(_ l: String) -> String {
        ["Chinese": "الصينية", "Korean": "الكورية", "Japanese": "اليابانية", "English": "الإنجليزية", "Vietnamese": "الفيتنامية",
         "Thai": "التايلندية", "Indonesian": "الإندونيسية", "Filipino": "الفلبينية", "Malaysian": "الماليزية", "Spanish": "الإسبانية"][l] ?? l
    }
    static func yesNo(_ s: String) -> String {
        let t = s.lowercased()
        return t.hasPrefix("yes") ? "نعم" : (t.hasPrefix("no") ? "لا" : s)
    }
    /// «2334 Chapters (Completed)» → «2334 فصل (مكتملة)»
    static func status(_ s: String) -> String {
        var t = s
        for (a, b) in [("Chapters", "فصل"), ("Chapter", "فصل"), ("Volumes", "مجلد"), ("Volume", "مجلد"), ("Side Stories", "قصة جانبية"),
                       ("Completed", "مكتملة"), ("Complete", "مكتملة"), ("Ongoing", "مستمرة"), ("Hiatus", "متوقفة مؤقتًا"), ("Dropped", "متروكة")] {
            t = t.replacingOccurrences(of: a, with: b)
        }
        return t
    }
    static func note(_ s: String) -> String {
        ["prequel": "قبلها", "sequel": "بعدها", "side story": "قصة جانبية", "spin-off": "متفرّعة منها", "spin off": "متفرّعة منها",
         "alternate setting": "عالم بديل", "same franchise": "نفس السلسلة", "original work": "الأصل"][s.lowercased()] ?? s
    }
    static func number(_ n: Int) -> String { n.formatted(.number.locale(Locale(identifier: "en_US"))) }
}

// MARK: - «من NovelUpdates» in «عن الرواية»

struct NUSection: View {
    let novel: Novel
    @Environment(\.look) private var L
    @State private var info: NUInfo?
    @State private var fetching = false
    @State private var longDesc = false
    @State private var allTags = false
    @State private var translate = false
    @State private var askRemove = false

    var body: some View {
        VStack(alignment: .leading, spacing: 12) {
            HStack(alignment: .firstTextBaseline) {
                JHeading(look: L, title: "من NovelUpdates")
                Spacer()
                if info != nil {
                    Menu {
                        Button { fetching = true } label: { Label("حدّث المعلومات", systemImage: "arrow.clockwise") }
                        if let u = info?.url { Button { NovelBridge.openSite(u) } label: { Label("صفحتها في NovelUpdates", systemImage: "safari") } }
                        Button(role: .destructive) { askRemove = true } label: { Label("شيل المعلومات", systemImage: "trash") }
                    } label: {
                        Image(systemName: "ellipsis").font(.system(size: 15, weight: .semibold)).foregroundStyle(Color(L.ink2))
                            .frame(width: 44, height: 44)
                    }
                    .accessibilityLabel("خيارات معلومات NovelUpdates")
                }
            }
            if let i = info { content(i) } else { empty }
        }
        .onAppear { info = NUStore.get(novel.id) }
        .sheet(isPresented: $fetching) {
            NUFetchSheet(novel: novel, saved: info) { got in
                fetching = false
                guard let g = got else { return }
                NUStore.save(g, novel: novel.id)
                withAnimation { info = g }
                ToastCenter.shared.show("انحفظت معلومات NovelUpdates")
            }
            .environment(\.look, L)
        }
        .confirmationDialog("تشيل معلومات NovelUpdates من الرواية؟", isPresented: $askRemove, titleVisibility: .visible) {
            Button("شيلها", role: .destructive) { NUStore.remove(novel.id); withAnimation { info = nil } }
            Button("إلغاء", role: .cancel) {}
        }
    }

    private var empty: some View {
        VStack(alignment: .leading, spacing: 10) {
            Text("تقييمها عند القرّاء، اسمها الأصلي، حالتها في بلدها، وسومها، والروايات اللي تشبهها: يجيبها جليس من NovelUpdates ويحفظها هنا.")
                .font(JFont.body(14)).foregroundStyle(Color(L.ink2)).fixedSize(horizontal: false, vertical: true)
            Button { fetching = true } label: { Label("جيب معلوماتها", systemImage: "arrow.down.circle").frame(maxWidth: .infinity) }
                .buttonStyle(JButtonStyle(look: L))
                .accessibilityIdentifier("nu-fetch")
        }
        .padding(14)
        .background(RoundedRectangle(cornerRadius: JRadius.card, style: .continuous).fill(Color(L.surface)))
        .overlay(RoundedRectangle(cornerRadius: JRadius.card, style: .continuous).strokeBorder(Color(L.line), lineWidth: 1))
    }

    @ViewBuilder private func content(_ i: NUInfo) -> some View {
        // its names: the English one, then the others (the original among them)
        VStack(alignment: .leading, spacing: 4) {
            Text(verbatim: i.title).font(JFont.body(17, .semibold)).foregroundStyle(Color(L.ink))
            let others = i.names.filter { NUStore.key($0) != NUStore.key(i.title) }
            if !others.isEmpty {
                Text(verbatim: others.prefix(6).joined(separator: " · ")).font(JFont.body(13)).foregroundStyle(Color(L.ink2))
                    .fixedSize(horizontal: false, vertical: true)
            }
        }
        .accessibilityElement(children: .combine)
        if let r = i.rating {
            HStack(spacing: 6) {
                Image(systemName: "star.fill").foregroundStyle(Color(L.star))
                Text(verbatim: String(format: "%.1f", r)).font(JFont.body(17, .semibold)).foregroundStyle(Color(L.ink)).monospacedDigit()
                Text(verbatim: "من " + String(format: "%.0f", i.ratingMax ?? 5)).font(JFont.body(13)).foregroundStyle(Color(L.ink2))
                if let v = i.votes { Text(verbatim: "· " + NUWords.number(v) + " تقييم").font(JFont.body(13)).foregroundStyle(Color(L.ink2)) }
                Spacer(minLength: 0)
            }
            .accessibilityElement(children: .combine)
            if let n = i.readers, n > 0 {
                Text(verbatim: "في قوائم قراءة " + NUWords.number(n) + " قارئ").font(JFont.body(13)).foregroundStyle(Color(L.ink2))
            }
        }
        JGroup {
            if !i.type.isEmpty { JRowContent(title: "النوع", value: NUWords.type(i.type)) }
            if !i.lang.isEmpty { JRowContent(title: "لغتها الأصلية", value: NUWords.lang(i.lang)) }
            if !i.authors.isEmpty { JRowContent(title: "المؤلف", value: i.authors.joined(separator: "، ")) }
            if !i.year.isEmpty { JRowContent(title: "سنة صدورها", value: i.year) }
            if !i.status.isEmpty { JRowContent(title: "في بلدها", value: NUWords.status(i.status)) }
            if !i.translated.isEmpty { JRowContent(title: "مترجمة للإنجليزي كاملة", value: NUWords.yesNo(i.translated)) }
            if !i.licensed.isEmpty { JRowContent(title: "مرخّصة بالإنجليزي", value: NUWords.yesNo(i.licensed)) }
            if !i.publisher.isEmpty { JRowContent(title: "الناشر الأصلي", value: i.publisher.joined(separator: "، ")) }
        }
        if !i.genres.isEmpty {
            Flow(spacing: 6) { ForEach(i.genres, id: \.self) { g in JMeta(look: L, text: NUWords.genre(g)) } }
        }
        if !i.tags.isEmpty {
            VStack(alignment: .leading, spacing: 6) {
                Text("الوسوم").font(JFont.body(14, .semibold)).foregroundStyle(Color(L.ink))
                Flow(spacing: 6) { ForEach(allTags ? i.tags : Array(i.tags.prefix(12)), id: \.self) { t in JMeta(look: L, text: t) } }
                    .environment(\.layoutDirection, .leftToRight)
                if i.tags.count > 12 {
                    Button(allTags ? "أقل" : "كل الوسوم (\(i.tags.count))") { withAnimation { allTags.toggle() } }
                        .font(JFont.body(13, .medium)).foregroundStyle(Color(L.primary))
                }
            }
        }
        if !i.desc.isEmpty {
            VStack(alignment: .leading, spacing: 6) {
                Text("وصفها في NovelUpdates").font(JFont.body(14, .semibold)).foregroundStyle(Color(L.ink))
                Text(verbatim: i.desc).font(.system(size: 15)).foregroundStyle(Color(L.ink2)).lineSpacing(3)
                    .lineLimit(longDesc ? nil : 5)
                    .multilineTextAlignment(.leading)
                    .frame(maxWidth: .infinity, alignment: .leading)
                    .environment(\.layoutDirection, .leftToRight)
                HStack(spacing: 16) {
                    Button(longDesc ? "أقل" : "اقرأ كله") { withAnimation { longDesc.toggle() } }
                    if #available(iOS 17.4, *) { Button("ترجمه") { translate = true } }
                }
                .font(JFont.body(13, .medium)).foregroundStyle(Color(L.primary))
            }
            .modifier(TranslateCard(on: $translate, text: i.desc))
        }
        links("ضمن سلسلتها", i.related)
        links("روايات تشبهها", Array(i.recs.prefix(8)))
        Text(verbatim: "حُدّثت " + Self.when(i.fetched)).font(JFont.body(12)).foregroundStyle(Color(L.ink2))
    }

    @ViewBuilder private func links(_ title: String, _ list: [NUInfo.Link]) -> some View {
        if !list.isEmpty {
            VStack(alignment: .leading, spacing: 6) {
                Text(title).font(JFont.body(14, .semibold)).foregroundStyle(Color(L.ink))
                JGroup {
                    ForEach(list, id: \.self) { l in
                        Button { NovelBridge.openSite(l.url) } label: {
                            JRowContent(title: l.title, value: l.note.isEmpty ? nil : NUWords.note(l.note), chevron: true)
                        }
                        .buttonStyle(.plain)
                    }
                }
            }
        }
    }

    /// «6 ديسمبر 2026» in Western digits
    static func when(_ t: Double) -> String {
        let f = DateFormatter()
        f.locale = Locale(identifier: "ar")
        f.dateFormat = "d MMMM yyyy"
        let s = f.string(from: Date(timeIntervalSince1970: t))
        let east = Array("٠١٢٣٤٥٦٧٨٩")
        return String(s.map { c in east.firstIndex(of: c).map { Character(String($0)) } ?? c })
    }
}

/// The system's translation card for English words (iOS 17.4 and later; nothing before).
struct TranslateCard: ViewModifier {
    @Binding var on: Bool
    let text: String
    func body(content: Content) -> some View {
        if #available(iOS 17.4, *) {
            content.translationPresentation(isPresented: $on, text: text)
        } else {
            content
        }
    }
}

// MARK: - the browser that finds it

/// NovelUpdates in a browser of Jalees's own: the English name searched, the novel's page recognised and read. If
/// NovelUpdates asks whether a person is looking, he answers it there himself.
struct NUFetchSheet: View {
    let novel: Novel
    let saved: NUInfo?
    let done: (NUInfo?) -> Void
    @Environment(\.look) private var L
    @StateObject private var page = NUPage()
    @State private var query = ""
    @State private var english: String?

    var body: some View {
        NavigationStack {
            VStack(spacing: 0) {
                HStack(spacing: 8) {
                    Image(systemName: "magnifyingglass").foregroundStyle(Color(L.ink2))
                    TextField("اسمها بالإنجليزي", text: $query)
                        .textInputAutocapitalization(.never).autocorrectionDisabled()
                        .submitLabel(.search)
                        .onSubmit { page.search(query) }
                        .environment(\.layoutDirection, .leftToRight)
                        .accessibilityIdentifier("nu-query")
                }
                .padding(.horizontal, 12).frame(height: 42)
                .background(RoundedRectangle(cornerRadius: 12, style: .continuous).fill(Color(L.surface)))
                .padding(.horizontal, 14).padding(.top, 8)
                Text(status).font(JFont.body(13)).foregroundStyle(Color(page.state == .check ? L.accentInk : L.ink2))
                    .multilineTextAlignment(.center).frame(maxWidth: .infinity).padding(.horizontal, 16).padding(.vertical, 8)
                    .accessibilityIdentifier("nu-status")
                ZStack(alignment: .bottom) {
                    NUWebView(page: page)
                    if let f = page.found { confirm(f) }
                }
            }
            .background(Color(L.bg).ignoresSafeArea())
            .navigationTitle("NovelUpdates")
            .navigationBarTitleDisplayMode(.inline)
            .toolbar { ToolbarItem(placement: .cancellationAction) { Button("إلغاء") { done(nil) } } }
        }
        .task {
            if let u = saved?.url {
                page.open(u)
                english = saved?.title
                query = saved?.title ?? ""
                return
            }
            page.state = .looking
            let en = await NUStore.englishName(novel)
            english = en
            query = en ?? ""
            page.want = en
            // no English name on its page: he writes it above (an empty search would list every novel there)
            if let q = en { page.search(q) } else { page.state = .other }
        }
        .onChange(of: page.found) { f in
            // its own page, the name it goes by here: kept without asking
            guard let f = f, let e = english, !e.isEmpty else { return }
            let k = NUStore.key(e)
            if NUStore.key(f.title) == k || f.names.contains(where: { NUStore.key($0) == k }) { keep(f) }
        }
    }

    private var status: String {
        switch page.state {
        case .looking: return "أدور على اسمها بالإنجليزي في صفحتها…"
        case .loading: return "يفتح NovelUpdates…"
        case .check: return "NovelUpdates يتأكد إنك إنسان: إذا طلع لك مربع اضغط عليه، مرّة وحدة وبس."
        case .results(let n): return n == 0 ? "ما لقيت شي بهالاسم، جرّب اسمها الثاني أو اسمها الأصلي." : "اختر الرواية من النتائج."
        case .series: return "هذي صفحة الرواية."
        case .other: return english == nil ? "ما لقيت اسمها بالإنجليزي في صفحتها: اكتبه فوق وابحث." : "افتح صفحة الرواية."
        }
    }

    private func confirm(_ f: NUInfo) -> some View {
        VStack(alignment: .leading, spacing: 10) {
            Text(verbatim: f.title).font(JFont.body(16, .semibold)).foregroundStyle(Color(L.ink)).lineLimit(2)
            if let r = f.rating {
                Text(verbatim: String(format: "★ %.1f", r) + (f.votes.map { " · " + NUWords.number($0) + " تقييم" } ?? ""))
                    .font(JFont.body(13)).foregroundStyle(Color(L.ink2))
            }
            HStack(spacing: 10) {
                Button { keep(f) } label: { Text("هي هذي، احفظ معلوماتها").frame(maxWidth: .infinity) }
                    .buttonStyle(JButtonStyle(look: L, primary: true))
                    .accessibilityIdentifier("nu-keep")
                Button("مو هي") { page.found = nil; page.back() }.buttonStyle(JButtonStyle(look: L))
            }
        }
        .padding(14)
        .background(RoundedRectangle(cornerRadius: 18, style: .continuous).fill(Color(L.surface)))
        .overlay(RoundedRectangle(cornerRadius: 18, style: .continuous).strokeBorder(Color(L.line), lineWidth: 1))
        .padding(12)
        .transition(.move(edge: .bottom).combined(with: .opacity))
    }

    private func keep(_ f: NUInfo) {
        var g = f
        g.fetched = Date().timeIntervalSince1970
        done(g)
    }
}

/// The page, what kind of page it is, and the novel read from it.
@MainActor
final class NUPage: NSObject, ObservableObject, WKNavigationDelegate {
    enum State: Equatable { case looking, loading, check, results(Int), series, other }
    let web: WKWebView
    @Published var state: State = .loading
    @Published var found: NUInfo?
    /// the English name searched (a result with it opens by itself)
    var want: String?
    private var poll: Timer?

    override init() {
        let c = WKWebViewConfiguration()
        // the default store: a check he passed once is remembered
        c.websiteDataStore = .default()
        c.applicationNameForUserAgent = "Version/18.0 Mobile/15E148 Safari/604.1"
        web = WKWebView(frame: .zero, configuration: c)
        super.init()
        web.navigationDelegate = self
        web.allowsBackForwardNavigationGestures = true
    }

    deinit { poll?.invalidate() }

    func open(_ u: String) {
        guard let url = URL(string: u) else { return }
        state = .loading
        web.load(URLRequest(url: url))
    }

    func search(_ q: String) {
        found = nil
        let t = q.trimmingCharacters(in: .whitespacesAndNewlines)
        var c = URLComponents(string: "https://www.novelupdates.com/series-finder/")!
        c.queryItems = [URLQueryItem(name: "sf", value: "1"), URLQueryItem(name: "sh", value: t),
                        URLQueryItem(name: "sort", value: "srank"), URLQueryItem(name: "order", value: "asc")]
        if let u = c.url { open(u.absoluteString) }
    }

    func back() { if web.canGoBack { web.goBack() } }

    func webView(_ w: WKWebView, didStartProvisionalNavigation n: WKNavigation!) { if state != .check { state = .loading } }
    func webView(_ w: WKWebView, didFinish n: WKNavigation!) { look() }
    func webView(_ w: WKWebView, didFail n: WKNavigation!, withError e: Error) { look() }

    /// what the page is; while NovelUpdates checks, it is looked at again every second and a half
    private func look() {
        web.evaluateJavaScript(Self.read) { [weak self] v, _ in
            guard let self = self else { return }
            let d = (v as? String).flatMap { $0.data(using: .utf8) }.flatMap { try? JSONSerialization.jsonObject(with: $0) as? [String: Any] } ?? [:]
            self.poll?.invalidate()
            switch d["k"] as? String {
            case "check":
                self.state = .check
                self.poll = Timer.scheduledTimer(withTimeInterval: 1.5, repeats: false) { [weak self] _ in Task { @MainActor in self?.look() } }
            case "series":
                self.state = .series
                if let i = d["info"] as? [String: Any], let data = try? JSONSerialization.data(withJSONObject: i),
                   let info = try? JSONDecoder().decode(NUInfo.self, from: data) {
                    withAnimation { self.found = info }
                }
            case "results":
                let items = (d["items"] as? [[String: Any]]) ?? []
                self.state = .results(items.count)
                // the one result, or the one with the name searched, opens by itself
                let k = self.want.map(NUStore.key) ?? ""
                let named = items.first(where: { !k.isEmpty && NUStore.key(($0["title"] as? String) ?? "") == k })
                let pick = items.count == 1 ? items.first : named
                if let u = pick?["url"] as? String { self.open(u) }
            default:
                self.state = .other
            }
        }
    }

    /// Reads the page: NovelUpdates' check, a list of results, or a novel's page (its fields by their ids, as
    /// NovelUpdates has kept them for years).
    private static let read = """
    (function () {
      function t(sel) { var e = document.querySelector(sel); return e ? e.textContent.replace(/\\s+/g, ' ').trim() : ''; }
      function list(sel) { return Array.prototype.map.call(document.querySelectorAll(sel), function (a) { return a.textContent.replace(/\\s+/g, ' ').trim(); }).filter(Boolean); }
      if (/just a moment|attention required/i.test(document.title) || document.querySelector('#challenge-form, .cf-turnstile, #cf-wrapper, [name="cf-turnstile-response"]')) return JSON.stringify({ k: 'check' });
      var title = t('.seriestitlenu');
      if (title) {
        var a = document.querySelector('#editassociated'), names = [];
        if (a) a.innerHTML.split(/<br\\s*\\/?>/i).forEach(function (h) { var d = document.createElement('div'); d.innerHTML = h; var s = d.textContent.trim(); if (s) names.push(s); });
        var votes = t('.seriesother .uvotes, .uvotes'), m = votes.match(/([\\d.]+)\\s*\\/\\s*([\\d.]+)\\s*,\\s*([\\d,]+)\\s*votes?/i);
        var img = document.querySelector('.seriesimg img, .serieseditimg img');
        var rl = (t('b.rlist') || '').replace(/[^\\d]/g, '');
        function after(label) {
          var hs = document.querySelectorAll('h5.seriesother'), out = [];
          for (var i = 0; i < hs.length; i++) {
            if (hs[i].textContent.trim().toLowerCase().indexOf(label) !== 0) continue;
            for (var n = hs[i].nextSibling; n && !(n.nodeType === 1 && /^H[1-5]$/.test(n.tagName)); n = n.nextSibling) {
              var links = n.nodeType !== 1 ? [] : (n.tagName === 'A' ? [n] : Array.prototype.slice.call(n.querySelectorAll('a')));
              links.forEach(function (l) {
                if (!/\\/series\\//.test(l.href)) return;
                var note = '', s = l.nextSibling;
                if (s && s.nodeType === 3) { var mm = s.textContent.match(/\\(([^)]+)\\)/); if (mm) note = mm[1].trim(); }
                out.push({ title: l.textContent.replace(/\\s+/g, ' ').trim(), url: l.href, note: note });
              });
            }
            break;
          }
          return out;
        }
        var desc = document.querySelector('#editdescription');
        return JSON.stringify({ k: 'series', info: {
          url: location.href.split('#')[0], title: title, names: names, type: t('#showtype'), genres: list('#seriesgenre a'),
          tags: list('#showtags a'), lang: t('#showlang'), authors: list('#showauthors a'), year: t('#edityear'),
          status: t('#editstatus'), licensed: t('#showlicensed'), translated: t('#showtranslated'), publisher: list('#showopublisher a'),
          desc: desc ? desc.innerText.trim() : '', rating: m ? +m[1] : null, ratingMax: m ? +m[2] : null,
          votes: m ? +m[3].replace(/,/g, '') : null, readers: rl ? +rl : null, cover: img ? img.src : '',
          related: after('related series'), recs: after('recommendations'), fetched: 0 } });
      }
      var rs = document.querySelectorAll('.search_main_box_nu .search_title a');
      if (rs.length || document.querySelector('.search_main_box_nu, .search_body_nu')) {
        return JSON.stringify({ k: 'results', items: Array.prototype.map.call(rs, function (a) { return { title: a.textContent.trim(), url: a.href }; }) });
      }
      return JSON.stringify({ k: 'other' });
    })()
    """
}

private struct NUWebView: UIViewRepresentable {
    let page: NUPage
    func makeUIView(context: Context) -> WKWebView { page.web }
    func updateUIView(_ v: WKWebView, context: Context) {}
}
