import SwiftUI
import UIKit

/// The novels' own tabs (تصفّح · التحديثات · التحميلات · السجل). Each sits in its tab's navigation stack (RootView),
/// in Jalees's look: its colours, fonts and cards.

// MARK: - تصفّح: the sites, then a site's novels

struct BrowseTab: View {
    let look: JLook
    @State private var sources: [[String: Any]] = []
    @State private var query = ""
    @State private var results: [(site: String, items: [[String: Any]])] = []
    @State private var searching = false
    /// each site's search while it runs: "" asking, a count, "-" nothing, "!" it failed
    @State private var siteState: [String: String] = [:]
    @State private var searchToken = 0
    @State private var busy: String?
    @State private var note: String?
    @State private var repo = false
    /// «رتّب المواقع»: the owner's own order of the sites (and the ones he hid)
    @State private var ordering = false
    @State private var orderVersion = 0
    /// an Arabic search on its way to English for the English sites (EnglishQuery), and what it became
    @State private var toEnglish: String?
    @State private var asked = ""
    @State private var english: String?
    /// a search that found nothing, said in the page (an alert came up over whatever tab was open by then)
    @State private var nothing: String?
    @ObservedObject private var novels = Novels.shared
    /// the simulator check's route `site-<id>`: that site's list, opened as a tap on its card does
    @State private var debugSite: String?

    var body: some View {
        ScrollView {
            VStack(alignment: .leading, spacing: 18) {
                Text("تصفّح").font(JFont.display(28, .bold)).foregroundStyle(Color(look.ink))
                HStack(spacing: 8) {
                    Image(systemName: "magnifyingglass").foregroundStyle(Color(look.ink2))
                    TextField("ابحث في كل المواقع", text: $query).font(JFont.body(16)).submitLabel(.search).onSubmit { search() }
                    if !query.isEmpty { Button { query = ""; results = []; searchToken += 1; searching = false; english = nil; nothing = nil; siteState = [:] } label: { Image(systemName: "xmark.circle.fill").foregroundStyle(Color(look.ink2)) } }
                }
                .padding(.horizontal, 14).frame(minHeight: 46)
                .background(RoundedRectangle(cornerRadius: 14, style: .continuous).fill(Color(look.surface)))
                .overlay(RoundedRectangle(cornerRadius: 14, style: .continuous).strokeBorder(Color(look.line), lineWidth: 1))

                if searching || !siteState.isEmpty { searchProgress }
                if let e = english {
                    Label("في المواقع الإنجليزية بحثت عن «\(e)»", systemImage: "character.bubble").font(JFont.body(13)).foregroundStyle(Color(look.ink2))
                }
                if let q = nothing {
                    Text("ما لقيت «\(q)» في المواقع. جرّب كلمة وحدة من الاسم، أو اسمه بالإنجليزي.").font(JFont.body(14)).foregroundStyle(Color(look.ink2))
                }
                ForEach(results.indices, id: \.self) { i in
                    let g = results[i]
                    JHeading(look: look, title: siteName(g.site), count: g.items.count)
                    NovelGrid(look: look, items: g.items) { open($0) }
                }

                let groups = siteGroups
                if groups.isEmpty && results.isEmpty {
                    // the very first time (nothing seen yet): say the sites are on their way
                    HStack(spacing: 10) {
                        ProgressView()
                        Text("يجهّز المواقع…").font(JFont.body(14)).foregroundStyle(Color(look.ink2))
                    }
                    .frame(maxWidth: .infinity, minHeight: 120)
                }
                ForEach(groups.indices, id: \.self) { gi in
                    HStack(alignment: .firstTextBaseline) {
                        JHeading(look: look, title: groups[gi].title)
                        Spacer(minLength: 0)
                        if gi == 0 {
                            Button { ordering = true } label: {
                                Label("رتّب", systemImage: "arrow.up.arrow.down").font(JFont.body(14, .medium))
                            }
                            .foregroundStyle(Color(look.primary))
                            .accessibilityLabel("رتّب المواقع")
                        }
                    }
                    LazyVGrid(columns: [GridItem(.flexible(), spacing: 12), GridItem(.flexible(), spacing: 12)], spacing: 12) {
                        ForEach(groups[gi].sites.indices, id: \.self) { i in siteCard(groups[gi].sites[i]) }
                    }
                }

                // the site repository and the hint, in one card, clear of the tab bar
                VStack(alignment: .leading, spacing: 10) {
                    Button { repo = true } label: { Label("مستودع المواقع", systemImage: "shippingbox").frame(maxWidth: .infinity) }
                        .buttonStyle(JButtonStyle(look: look))
                    Text("اضغط مطوّلًا على موقع لتسجيل الدخول فيه، لو كان يطلب حساب أو يتحقق إنك مو روبوت.").font(JFont.body(13)).foregroundStyle(Color(look.ink2))
                    Text("رابط موقع ما يعرفه جليس؟ الصقه من «إضافة ← رواية من موقع» ويحاول يقرأه لحاله.").font(JFont.body(13)).foregroundStyle(Color(look.ink2))
                }
                .padding(14)
                .background(RoundedRectangle(cornerRadius: 16, style: .continuous).fill(Color(look.surface)))
            }
            .padding(.horizontal, 16).padding(.top, 8)
            .padding(.bottom, 130)
            .readableColumn(900)
        }
        .scrollDismissesKeyboard(.interactively)
        .background(Color(look.bg).ignoresSafeArea())
        .toolbar(.hidden, for: .navigationBar)
        .tint(Color(look.primary))
        .preferredColorScheme(look.dark ? .dark : .light)
        .overlay { if let b = busy { BusyCard(look: look, text: b) } }
        .alert(note ?? "", isPresented: Binding(get: { note != nil }, set: { if !$0 { note = nil } })) { Button("تمام", role: .cancel) {} }
        .task { await loadSources(); await SiteRepo.updateIfDue() }
        .sheet(isPresented: $ordering, onDismiss: { orderVersion += 1 }) {
            SiteOrderSheet(look: look, sources: sources, name: shortName)
        }
        .sheet(isPresented: $repo, onDismiss: { Task { try? await Task.sleep(nanoseconds: 800_000_000); await loadSources() } }) { SiteRepoSheet(look: look) }
        .modifier(EnglishQuery(request: $toEnglish) { en in run(asked, english: en) })
        .onReceive(NotificationCenter.default.publisher(for: .browseSite)) { n in debugSite = n.object as? String }
        .navigationDestination(isPresented: Binding(get: { debugSite != nil && debugSource != nil }, set: { if !$0 { debugSite = nil } })) {
            if let s = debugSource {
                SourceBrowse(look: look, site: debugSite ?? "", name: shortName(s), english: (s["lang"] as? String) == "en")
            }
        }
    }

    private var debugSource: [String: Any]? { sources.first { ($0["id"] as? String) == debugSite } }

    // MARK: the sites

    private struct SiteGroup { let title: String; let sites: [[String: Any]] }

    /// The owner's own order when he set one (one list, as he arranged it, without the ones he hid); until then the
    /// sites you read from first (most novels first), then Arabic sites, then English ones.
    private var siteGroups: [SiteGroup] {
        _ = orderVersion
        let shown = SiteOrder.visible(sources)
        if SiteOrder.isSet { return shown.isEmpty ? [] : [SiteGroup(title: "المواقع", sites: shown)] }
        let sources = shown
        let counts = Dictionary(grouping: novels.list.filter { !$0.book.isEmpty }, by: \.source).mapValues(\.count)
        let id = { (s: [String: Any]) in s["id"] as? String ?? "" }
        let mine = sources.filter { (counts[id($0)] ?? 0) > 0 }.sorted { (counts[id($0)] ?? 0) > (counts[id($1)] ?? 0) }
        let rest = sources.filter { (counts[id($0)] ?? 0) == 0 }
        let ar = rest.filter { ($0["lang"] as? String) != "en" }
        let en = rest.filter { ($0["lang"] as? String) == "en" }
        return [SiteGroup(title: "مواقع تقرأ منها", sites: mine), SiteGroup(title: "مواقع عربية", sites: ar), SiteGroup(title: "مواقع إنجليزية", sites: en)]
            .filter { !$0.sites.isEmpty }
    }

    private func siteCard(_ s: [String: Any]) -> some View {
        let site = s["id"] as? String ?? "", home = s["home"] as? String ?? ""
        let mine = novels.list.filter { $0.source == site && !$0.book.isEmpty }.count
        return NavigationLink {
            SourceBrowse(look: look, site: site, name: shortName(s), english: (s["lang"] as? String) == "en")
        } label: {
            VStack(alignment: .leading, spacing: 10) {
                HStack(alignment: .top) {
                    SiteIcon(home: home, name: shortName(s), look: look, logo: (s["icon"] as? String) == "og")
                    Spacer(minLength: 0)
                    Text((s["lang"] as? String) == "en" ? "English" : "عربي").font(JFont.body(11, .medium))
                        .foregroundStyle(Color(look.ink2))
                        .padding(.horizontal, 8).padding(.vertical, 3)
                        .background(Capsule().fill(Color(look.surface2)))
                }
                VStack(alignment: .leading, spacing: 2) {
                    Text(shortName(s)).font(JFont.body(15.5, .semibold)).foregroundStyle(Color(look.ink)).lineLimit(1)
                    Text(URL(string: home)?.host?.replacingOccurrences(of: "www.", with: "") ?? "").font(JFont.body(12)).foregroundStyle(Color(look.ink2)).lineLimit(1)
                        .environment(\.layoutDirection, .leftToRight)
                }
                Text(mine > 0 ? "\(mine) في مكتبتك" : " ").font(JFont.body(12)).foregroundStyle(Color(look.primary))
            }
            .padding(12)
            .frame(maxWidth: .infinity, alignment: .leading)
            .background(RoundedRectangle(cornerRadius: 16, style: .continuous).fill(Color(look.surface)))
            .overlay(RoundedRectangle(cornerRadius: 16, style: .continuous).strokeBorder(Color(look.line), lineWidth: 1))
            .contentShape(RoundedRectangle(cornerRadius: 16, style: .continuous))
        }
        .buttonStyle(.plain)
        .contextMenu {
            Button { SiteGate.signIn(home) } label: { Label("دخول للموقع", systemImage: "person.crop.circle") }
            Button { NovelBridge.openSite(home) } label: { Label("افتح الموقع", systemImage: "safari") }
        }
    }

    /// the site's name without its tagline («Layl | روايات ويب…» → «Layl»)
    private func shortName(_ s: [String: Any]) -> String {
        let id = s["id"] as? String ?? ""
        if let n = Novel.siteNames[id], n != id { return n }
        let full = s["name"] as? String ?? id
        return full.components(separatedBy: CharacterSet(charactersIn: "|—–")).first?.trimmingCharacters(in: .whitespaces) ?? full
    }

    private func siteName(_ id: String) -> String { sources.first { ($0["id"] as? String) == id }.map(shortName) ?? id }

    /// The sites as last seen, shown at once (the sites' engine takes a few seconds to start, and the page stood empty
    /// with no sign of anything coming: QA 2.5 #8); the fresh list replaces them when it comes.
    private static let cacheKey = "browse.sources.cache"
    private static var cachedSources: [[String: Any]] {
        guard let d = UserDefaults.standard.data(forKey: cacheKey),
              let a = (try? JSONSerialization.jsonObject(with: d)) as? [[String: Any]] else { return [] }
        return a
    }

    private func loadSources() async {
        if sources.isEmpty { sources = Self.cachedSources }
        for _ in 0..<3 {
            let fresh = await SourceEngine.shared.list()
            if !fresh.isEmpty {
                sources = fresh
                if JSONSerialization.isValidJSONObject(fresh), let d = try? JSONSerialization.data(withJSONObject: fresh) {
                    UserDefaults.standard.set(d, forKey: Self.cacheKey)
                }
                return
            }
            try? await Task.sleep(nanoseconds: 1_000_000_000)
        }
    }

    // MARK: searching every site

    /// every site at once, each with its own chip: asking, found N, nothing, or failed
    private var searchProgress: some View {
        let sites = sources.compactMap { $0["id"] as? String }.filter { siteState[$0] != nil }
        return Flow(spacing: 6) {
            ForEach(sites, id: \.self) { site in
                let st = siteState[site] ?? ""
                HStack(spacing: 5) {
                    if st.isEmpty { ProgressView().controlSize(.mini) }
                    else if st == "!" { Image(systemName: "exclamationmark.triangle").font(.system(size: 11)) }
                    else if st == "-" { Image(systemName: "minus").font(.system(size: 11)) }
                    else { Image(systemName: "checkmark").font(.system(size: 11, weight: .semibold)) }
                    Text(siteName(site) + (Int(st).map { " · \($0)" } ?? "")).font(JFont.body(13))
                }
                .foregroundStyle(Color(st == "!" || st == "-" ? look.ink2 : look.ink))
                .padding(.horizontal, 10).frame(height: 30)
                .background(Capsule().fill(Color(look.surface)))
                .overlay(Capsule().strokeBorder(Color(look.line), lineWidth: 1))
            }
        }
        .animation(.easeOut(duration: 0.2), value: siteState)
    }

    private func search() {
        let q = query.trimmingCharacters(in: .whitespaces)
        guard !q.isEmpty, !sources.isEmpty else { return }
        english = nil
        let hasEnglishSites = sources.contains { ($0["lang"] as? String) == "en" }
        if SearchWords.hasArabic(q) && hasEnglishSites {
            // the English sites get it in English: translated first (EnglishQuery calls run)
            asked = q
            searching = true
            toEnglish = q
        } else {
            run(q, english: nil)
        }
    }

    private func run(_ q: String, english en: String?) {
        let sites = SiteOrder.visible(sources).compactMap { $0["id"] as? String }.filter { !$0.isEmpty }
        let langs = Dictionary(uniqueKeysWithValues: sources.compactMap { s -> (String, String)? in
            guard let id = s["id"] as? String else { return nil }
            return (id, s["lang"] as? String ?? "ar")
        })
        if let e = en, !e.isEmpty { english = e }
        searchToken += 1
        let mine = searchToken
        searching = true
        nothing = nil
        results = []
        siteState = sites.reduce(into: [:]) { $0[$1] = "" }
        Task { @MainActor in
            // all the sites at once (the network waits overlap); each result takes its site's place in the list
            await withTaskGroup(of: (String, [[String: Any]]?).self) { group in
                for site in sites {
                    let asked = langs[site] == "en" ? (en ?? q) : q
                    group.addTask { @MainActor in
                        var r = try? await SourceEngine.shared.browse(site, kind: "search", page: 1, query: asked)
                        // a site that matches a title's words in order: the other orders of the words, when nothing came
                        if r?.items.isEmpty ?? false {
                            for alt in SearchWords.rotations(asked) {
                                if let a = try? await SourceEngine.shared.browse(site, kind: "search", page: 1, query: alt), !a.items.isEmpty { r = a; break }
                            }
                        }
                        return (site, r?.items)
                    }
                }
                for await (site, items) in group {
                    guard mine == searchToken else { continue }
                    if var items = items, !items.isEmpty {
                        items = SearchWords.ranked(items, for: langs[site] == "en" ? (en ?? q) : q)
                        let rank = { (s: String) in sites.firstIndex(of: s) ?? 0 }
                        let at = results.firstIndex { rank($0.site) > rank(site) } ?? results.count
                        withAnimation(.easeOut(duration: 0.2)) { results.insert((site, items), at: at) }
                        siteState[site] = "\(items.count)"
                    } else {
                        siteState[site] = items == nil ? "!" : "-"
                    }
                }
            }
            guard mine == searchToken else { return }
            searching = false
            if results.isEmpty { nothing = q }
        }
    }

    private func open(_ item: [String: Any]) {
        guard let u = item["url"] as? String else { return }
        busy = "أجيب الرواية"
        Task {
            do { try await NovelBridge.open(u) { s in busy = s } } catch { note = error.localizedDescription }
            busy = nil
        }
    }
}

/// The owner's own order of the sites on «تصفّح», and the sites he hid (kept on the phone; a site added later goes
/// at the end of his list).
enum SiteOrder {
    static var order: [String] {
        get { (DB.shared.get("browse.order")?.data(using: .utf8)).flatMap { try? JSONSerialization.jsonObject(with: $0) as? [String] } ?? [] }
        set { DB.shared.set("browse.order", (try? JSONSerialization.data(withJSONObject: newValue)).flatMap { String(data: $0, encoding: .utf8) }) }
    }
    static var hidden: Set<String> {
        get { Set((DB.shared.get("browse.hidden")?.data(using: .utf8)).flatMap { try? JSONSerialization.jsonObject(with: $0) as? [String] } ?? []) }
        set { DB.shared.set("browse.hidden", (try? JSONSerialization.data(withJSONObject: Array(newValue).sorted())).flatMap { String(data: $0, encoding: .utf8) }) }
    }
    static var isSet: Bool { !order.isEmpty }

    /// All the sites in his order (the ones he never placed after, as they came).
    static func arranged(_ sources: [[String: Any]]) -> [[String: Any]] {
        let rank = Dictionary(order.enumerated().map { ($1, $0) }, uniquingKeysWith: { a, _ in a })
        return sources.enumerated().sorted { a, b in
            let ra = rank[(a.element["id"] as? String) ?? ""] ?? Int.max, rb = rank[(b.element["id"] as? String) ?? ""] ?? Int.max
            return ra != rb ? ra < rb : a.offset < b.offset
        }.map(\.element)
    }

    /// The sites shown on «تصفّح» and searched together: his order, without the hidden ones.
    static func visible(_ sources: [[String: Any]]) -> [[String: Any]] {
        let h = hidden
        return arranged(sources).filter { !h.contains(($0["id"] as? String) ?? "") }
    }
}

/// «رتّب المواقع»: drag the sites into the order you want; the eye hides one from «تصفّح» and from searching every
/// site. «رجّع الترتيب» goes back to the automatic order.
struct SiteOrderSheet: View {
    let look: JLook
    let sources: [[String: Any]]
    let name: ([String: Any]) -> String
    @State private var ids: [String] = []
    @State private var hidden: Set<String> = []
    @Environment(\.dismiss) private var dismiss

    private func site(_ id: String) -> [String: Any]? { sources.first { ($0["id"] as? String) == id } }

    var body: some View {
        NavigationStack {
            List {
                Section {
                    ForEach(ids, id: \.self) { id in
                        if let s = site(id) {
                            HStack(spacing: 12) {
                                SiteIcon(home: s["home"] as? String ?? "", name: name(s), look: look, size: 34, logo: (s["icon"] as? String) == "og")
                                    .opacity(hidden.contains(id) ? 0.4 : 1)
                                VStack(alignment: .leading, spacing: 2) {
                                    Text(name(s)).font(JFont.body(15.5, .medium)).foregroundStyle(Color(look.ink).opacity(hidden.contains(id) ? 0.5 : 1))
                                    Text((s["lang"] as? String) == "en" ? "English" : "عربي").font(JFont.body(12)).foregroundStyle(Color(look.ink2))
                                }
                                Spacer(minLength: 0)
                                Button {
                                    if hidden.contains(id) { hidden.remove(id) } else { hidden.insert(id) }
                                } label: {
                                    Image(systemName: hidden.contains(id) ? "eye.slash" : "eye").font(.system(size: 17))
                                        .foregroundStyle(Color(hidden.contains(id) ? look.ink2 : look.primary)).frame(width: 36, height: 36)
                                }
                                .buttonStyle(.plain)
                                .accessibilityLabel(hidden.contains(id) ? "أظهر الموقع" : "أخفِ الموقع")
                            }
                            .listRowBackground(Color(look.surface))
                        }
                    }
                    .onMove { from, to in ids.move(fromOffsets: from, toOffset: to) }
                } footer: {
                    Text("اسحب المواقع بالترتيب اللي تبيه. المخفي ما يطلع في «تصفّح» ولا في البحث في كل المواقع.").font(JFont.body(12.5))
                }
                if SiteOrder.isSet {
                    Section {
                        Button("رجّع الترتيب التلقائي") {
                            SiteOrder.order = []
                            SiteOrder.hidden = []
                            dismiss()
                        }
                        .foregroundStyle(Color(look.primary))
                        .listRowBackground(Color(look.surface))
                    }
                }
            }
            .environment(\.editMode, .constant(.active))
            .scrollContentBackground(.hidden)
            .background(Color(look.bg).ignoresSafeArea())
            .navigationTitle("رتّب المواقع")
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .confirmationAction) {
                    Button("تم") {
                        SiteOrder.order = ids
                        SiteOrder.hidden = hidden
                        dismiss()
                    }
                    .font(JFont.body(16, .semibold))
                }
                ToolbarItem(placement: .cancellationAction) { Button("إلغاء") { dismiss() } }
            }
        }
        .tint(Color(look.primary))
        .preferredColorScheme(look.dark ? .dark : .light)
        .onAppear {
            ids = SiteOrder.arranged(sources).compactMap { $0["id"] as? String }
            hidden = SiteOrder.hidden
        }
    }
}

struct SourceBrowse: View {
    let look: JLook
    let site: String
    let name: String
    /// an English site: an Arabic search goes to it in English (Apple's translation on the phone)
    var english = false
    @State private var kind = "latest"
    @State private var items: [[String: Any]] = []
    @State private var page = 1
    @State private var more = false
    @State private var loading = false
    @State private var query = ""
    @State private var busy: String?
    @State private var note: String?
    @State private var filter = BrowseFilter()
    @State private var filtering = false
    /// the list didn't come (or its next page): said under the list with a retry, never as an alert (an alert from a
    /// page in another tab came up over whatever was open)
    @State private var failed: String?
    /// the page the end of the list last asked for on its own (it asks once per page, never in a loop)
    @State private var autoAsked = 0
    /// what the site is asked: the typed words, or their English, or another order of them that found something
    @State private var asked = ""
    @State private var toEnglish: String?
    @State private var saidAs: String?
    /// the site has a «most read» list of its own (else one tab, «الكل»)
    @State private var popular = true

    var body: some View {
        let shown = items.filter { filter.keeps($0) }
        ScrollView {
            // a plain stack around the (lazy) grid: a lazy stack around a lazy grid froze the app on a site with short
            // pages (WTR-LAB: ten novels), its end just under the screen. The end is found from the scroll position.
            VStack(alignment: .leading, spacing: 14) {
                HStack(spacing: 0) {
                    ForEach(popular ? ["latest", "popular"] : ["latest"], id: \.self) { k in
                        Button { kind = k; query = ""; asked = ""; saidAs = nil; reload() } label: {
                            Text(k == "popular" ? "الأشهر" : popular ? "الأحدث" : "الكل").font(JFont.body(15, kind == k ? .medium : .regular))
                                .foregroundStyle(Color(kind == k ? look.onPrimary : look.ink))
                                .frame(maxWidth: .infinity, minHeight: 40)
                                .background(kind == k ? Color(look.primary) : Color.clear)
                        }
                        .buttonStyle(.plain)
                    }
                }
                .background(Color(look.surface))
                .clipShape(RoundedRectangle(cornerRadius: 12, style: .continuous))
                .overlay(RoundedRectangle(cornerRadius: 12, style: .continuous).strokeBorder(Color(look.line), lineWidth: 1))
                HStack(spacing: 8) {
                    Image(systemName: "magnifyingglass").foregroundStyle(Color(look.ink2))
                    TextField("ابحث في \(name)", text: $query).font(JFont.body(15)).submitLabel(.search).onSubmit { search() }
                        .clearButton($query, Color(look.ink2)) { if kind == "search" { search() } }
                    Button { filtering = true } label: {
                        Image(systemName: filter.isOn ? "line.3.horizontal.decrease.circle.fill" : "line.3.horizontal.decrease.circle")
                            .font(.system(size: 20)).foregroundStyle(Color(filter.isOn ? look.primary : look.ink2))
                    }
                    .accessibilityLabel("التصفية")
                }
                .padding(.horizontal, 12).frame(minHeight: 42)
                .background(RoundedRectangle(cornerRadius: 12, style: .continuous).fill(Color(look.surface)))
                if kind == "search", let a = saidAs {
                    Label("بحثت عن «\(a)»", systemImage: "character.bubble").font(JFont.body(13)).foregroundStyle(Color(look.ink2))
                }
                if filter.isOn {
                    HStack {
                        Text("يطابق \(shown.count) من \(items.count)").font(JFont.body(13)).foregroundStyle(Color(look.ink2))
                        Spacer()
                        Button("إلغاء التصفية") { filter = BrowseFilter() }.font(JFont.body(13, .medium)).foregroundStyle(Color(look.primary))
                    }
                }
                NovelGrid(look: look, items: shown, open: { open($0) }, last: NearEnd.byScroll ? nil : { nearEnd() })
                listEnd
            }
            // (how many novels the list holds, for the walk-through tests: it must not keep loading on its own)
            .accessibilityElement(children: .contain)
            .accessibilityIdentifier("browse-list")
            .accessibilityValue("\(items.count)")
            .padding(16)
            .padding(.bottom, 120)
            .readableColumn(1000)
        }
        // the next page when the end of the list comes within half a screen of view (once per page)
        .modifier(NearEnd { nearEnd() })
        .scrollDismissesKeyboard(.interactively)
        .background(Color(look.bg).ignoresSafeArea())
        .navigationTitle(name)
        .navigationBarTitleDisplayMode(.inline)
        .overlay { if let b = busy { BusyCard(look: look, text: b) } }
        .alert(note ?? "", isPresented: Binding(get: { note != nil }, set: { if !$0 { note = nil } })) { Button("تمام", role: .cancel) {} }
        .task {
            if items.isEmpty && !loading { reload() }
            popular = await SourceEngine.shared.hasPopular(site)
        }
        .sheet(isPresented: $filtering) { BrowseFilterSheet(look: look, filter: $filter).presentationDetents([.medium, .large]) }
        .modifier(EnglishQuery(request: $toEnglish) { en in
            asked = (en ?? "").isEmpty ? query.trimmingCharacters(in: .whitespaces) : en!
            saidAs = asked == query.trimmingCharacters(in: .whitespaces) ? nil : asked
            reload()
        })
    }

    private func search() {
        let q = query.trimmingCharacters(in: .whitespaces)
        guard !q.isEmpty else { kind = "latest"; asked = ""; saidAs = nil; reload(); return }
        kind = "search"
        saidAs = nil
        if english && SearchWords.hasArabic(q) {
            // an English site: the Arabic words in English first (EnglishQuery calls reload)
            items = []; loading = true
            toEnglish = q
        } else {
            asked = q
            reload()
        }
    }

    /// Under the list: loading, what went wrong (with a retry), the next page, or the end.
    @ViewBuilder private var listEnd: some View {
        if loading {
            ProgressView().frame(maxWidth: .infinity).padding()
        } else if let f = failed {
            VStack(spacing: 10) {
                Text(f).font(JFont.body(13.5)).foregroundStyle(Color(look.ink2)).multilineTextAlignment(.center)
                Button("حاول مرة ثانية") { failed = nil; if items.isEmpty { load() } else { next() } }.buttonStyle(JButtonStyle(look: look))
            }
            .frame(maxWidth: .infinity).padding(.vertical, 12)
        } else if more {
            // the next page comes on its own as the end nears (nearEnd); the button is for a slow site
            Button("المزيد") { next() }.buttonStyle(JButtonStyle(look: look)).frame(maxWidth: .infinity)
        } else if items.isEmpty {
            Text(kind == "search" ? "ما لقيت شي بهذا الاسم في \(name)" : "ما فيه روايات هنا")
                .font(JFont.body(14)).foregroundStyle(Color(look.ink2)).frame(maxWidth: .infinity).padding(.vertical, 24)
        }
    }

    private func reload() { page = 1; items = []; more = false; failed = nil; autoAsked = 0; load() }

    /// The end of the list is near: its next page, once (a page that brings the end near again asks for one more,
    /// so a short page fills the screen; nothing is asked while a page is on its way or one failed).
    private func nearEnd() {
        guard more, !loading, failed == nil, !items.isEmpty, autoAsked < page + 1 else { return }
        autoAsked = page + 1
        next()
    }

    private func next() {
        guard !loading, more, failed == nil else { return }
        page += 1
        load()
    }

    private func load() {
        loading = true
        let (k, p, q) = (kind, page, asked)
        Task {
            do {
                var r = try await SourceEngine.shared.browse(site, kind: k, page: p, query: q)
                // a site that matches a name's words in order: other orders of them, when nothing came
                if k == "search", p == 1, r.items.isEmpty {
                    for alt in SearchWords.rotations(q) {
                        if let a = try? await SourceEngine.shared.browse(site, kind: k, page: 1, query: alt), !a.items.isEmpty {
                            r = (a.items, false)
                            saidAs = alt
                            break
                        }
                    }
                }
                // the list was switched meanwhile (another tab or search): this answer is stale
                guard k == kind, p == page, q == asked else { return }
                let have = Set(items.compactMap { $0["url"] as? String })
                var fresh = r.items.filter { !have.contains(($0["url"] as? String) ?? "") }
                // a search: the closest names first within each page (sites sort theirs by date or by views)
                if k == "search" { fresh = SearchWords.ranked(fresh, for: q) }
                items += fresh
                // a page that brought nothing new is the end, whatever the site says (no asking forever)
                more = r.more && !fresh.isEmpty
                NSLog("jalees browse: %@ %@ p%ld +%ld = %ld more %@", site, k, p, fresh.count, items.count, more ? "yes" : "no")
            } catch {
                guard k == kind, p == page, q == asked else { return }
                NSLog("jalees browse: %@ %@ p%ld failed %@", site, k, p, error.localizedDescription)
                if p > 1 {
                    // the page after the last one: some sites answer «not found» there
                    page = p - 1
                    if (error as? NovelError)?.notFound == true { more = false } else { failed = "ما جاء الباقي. \(error.localizedDescription)" }
                } else {
                    failed = error.localizedDescription
                }
            }
            loading = false
        }
    }

    private func open(_ item: [String: Any]) {
        guard let u = item["url"] as? String else { return }
        busy = "أجيب الرواية"
        Task {
            do { try await NovelBridge.open(u) { s in busy = s } } catch { note = error.localizedDescription }
            busy = nil
        }
    }
}

/// البحث المتقدّم (س62): what a site's listing shows, narrowed by status, chapter count, genres and rating. Sites
/// give these in each novel's line («مستمرة · 120 فصل · أكشن»), so the filter reads that line; «المزيد» brings more to
/// filter.
struct BrowseFilter: Equatable {
    var status = ""          // "" | ongoing | completed | paused
    var minCh = ""
    var maxCh = ""
    var want = ""            // genres to have, comma separated
    var skip = ""            // genres to leave out
    var minRating = 0.0

    var isOn: Bool { self != BrowseFilter() }

    private static func words(_ s: String) -> [String] {
        s.split(whereSeparator: { $0 == "," || $0 == "،" }).map { Words.norm(String($0)).trimmingCharacters(in: .whitespaces) }.filter { !$0.isEmpty }
    }

    func keeps(_ it: [String: Any]) -> Bool {
        guard isOn else { return true }
        let meta = (it["meta"] as? String) ?? ""
        let text = Words.norm(meta + " " + ((it["title"] as? String) ?? "") + " " + ((it["genres"] as? [String]) ?? []).joined(separator: " "))
        switch status {
        case "ongoing": if text.range(of: "مستمر|ongoing|جاري", options: .regularExpression) == nil { return false }
        case "completed": if text.range(of: "مكتمل|منتهي|complete|finished", options: .regularExpression) == nil { return false }
        case "paused": if text.range(of: "متوقف|hiatus|dropped|paused", options: .regularExpression) == nil { return false }
        default: break
        }
        if !minCh.isEmpty || !maxCh.isEmpty {
            guard let c = (it["chapters"] as? Int) ?? Self.chapters(meta) else { return false }
            if let lo = Int(minCh), c < lo { return false }
            if let hi = Int(maxCh), c > hi { return false }
        }
        for w in Self.words(want) where !text.contains(w) { return false }
        for w in Self.words(skip) where text.contains(w) { return false }
        if minRating > 0 {
            guard let r = (it["rating"] as? Double) ?? Self.rating(meta), r >= minRating else { return false }
        }
        return true
    }

    /// «120 فصل» / «120 chapters»
    static func chapters(_ meta: String) -> Int? {
        guard let r = meta.range(of: "[0-9]+\\s*(فصل|فصول|فصلا|chapters?|ch)", options: [.regularExpression, .caseInsensitive]) else { return nil }
        return Int(meta[r].filter(\.isNumber))
    }

    /// «★ 4.5»
    static func rating(_ meta: String) -> Double? {
        guard let r = meta.range(of: "★\\s*[0-9]+(\\.[0-9]+)?", options: .regularExpression) else { return nil }
        return Double(meta[r].filter { $0.isNumber || $0 == "." })
    }
}

struct BrowseFilterSheet: View {
    let look: JLook
    @Binding var filter: BrowseFilter
    @Environment(\.dismiss) private var dismiss

    var body: some View {
        NavigationStack {
            Form {
                Section("الحالة") {
                    Picker("الحالة", selection: $filter.status) {
                        Text("الكل").tag(""); Text("مستمرة").tag("ongoing"); Text("مكتملة").tag("completed"); Text("متوقفة").tag("paused")
                    }
                    .pickerStyle(.segmented)
                }
                Section("عدد الفصول") {
                    HStack {
                        TextField("من", text: $filter.minCh).keyboardType(.asciiCapableNumberPad)
                        Text("إلى").foregroundStyle(.secondary)
                        TextField("إلى", text: $filter.maxCh).keyboardType(.asciiCapableNumberPad)
                    }
                }
                Section {
                    TextField("تصنيفات أبيها (أكشن، فانتازيا)", text: $filter.want)
                    TextField("تصنيفات ما أبيها", text: $filter.skip)
                } header: { Text("التصنيفات") } footer: { Text("افصل بينها بفاصلة.") }
                Section("التقييم") {
                    Picker("أقل تقييم", selection: $filter.minRating) {
                        Text("أي تقييم").tag(0.0); Text("★ 3+").tag(3.0); Text("★ 4+").tag(4.0); Text("★ 4.5+").tag(4.5)
                    }
                }
                Section { Text("التصفية على اللي ظاهر من الموقع، و«المزيد» يجيب روايات أكثر تتصفّى معها. بعض المواقع ما تكتب الحالة أو التقييم في قائمتها، فتختفي رواياتها لو اخترتها.").font(.footnote).foregroundStyle(.secondary) }
            }
            .navigationTitle("التصفية")
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .cancellationAction) { Button("مسح") { filter = BrowseFilter() } }
                ToolbarItem(placement: .confirmationAction) { Button("تم") { dismiss() } }
            }
        }
        .environment(\.layoutDirection, Lang.direction)
        .preferredColorScheme(look.dark ? .dark : .light)
        .tint(Color(look.primary))
    }
}

/// Covers in a grid, three across, with their names under them. Every cell is the same: a cover of one shape (the
/// picture fills it and is cut to it), two lines for the name, one for the details, so the rows line up.
struct NovelGrid: View {
    let look: JLook
    let items: [[String: Any]]
    var open: ([String: Any]) -> Void
    /// the last cell came into view (a site's list on iOS before 18 asks for its next page then: NearEnd)
    var last: (() -> Void)? = nil

    /// each novel by its address (a cell keeps its own novel's picture when the list changes); a repeat gets a number
    private var keyed: [(key: String, item: [String: Any])] {
        var seen = Set<String>()
        return items.enumerated().map { n, it in
            var k = (it["url"] as? String) ?? ""
            if k.isEmpty || seen.contains(k) { k += "#\(n)" }
            seen.insert(k)
            return (k, it)
        }
    }

    var body: some View {
        // three across on a phone, more on an iPad
        LazyVGrid(columns: [GridItem(.adaptive(minimum: 98, maximum: 160), spacing: 14, alignment: .top)], alignment: .leading, spacing: 20) {
            ForEach(keyed, id: \.key) { k in
                NovelCell(look: look, item: k.item) { open(k.item) }
                    .onAppear { if let l = last, k.key == keyed.last?.key { l() } }
            }
        }
    }
}

private struct NovelCell: View {
    let look: JLook
    let item: [String: Any]
    let tap: () -> Void

    /// An English site's line in Jalees's words: «Ongoing · 87 chapters» → «مستمرة · 87 فصل» (it showed in English, and
    /// cut: QA 2.5 #15)
    static func inJalees(_ meta: String) -> String {
        guard !Lang.english, !meta.isEmpty else { return meta }
        var m = meta
        for (en, ar) in [("Ongoing", "مستمرة"), ("Completed", "مكتملة"), ("Hiatus", "متوقفة"), ("Dropped", "متروكة")] {
            m = m.replacingOccurrences(of: en, with: ar, options: .caseInsensitive)
        }
        m = m.replacingOccurrences(of: #"(\d[\d,]*)\s+chapters?"#, with: "$1 فصل", options: [.regularExpression, .caseInsensitive])
        return m
    }

    var body: some View {
        let title = item["title"] as? String ?? ""
        let meta = Self.inJalees(item["meta"] as? String ?? "")
        Button(action: tap) {
            VStack(alignment: .leading, spacing: 7) {
                Color(look.surface2)
                    .aspectRatio(0.68, contentMode: .fit)
                    .overlay {
                        RemoteImage(url: item["cover"] as? String ?? "") {
                            Text(title).font(JFont.display(12, .semibold)).foregroundStyle(Color(look.ink2))
                                .multilineTextAlignment(.center).lineLimit(4).padding(8)
                        }
                    }
                    .clipShape(RoundedRectangle(cornerRadius: 9, style: .continuous))
                    .overlay(RoundedRectangle(cornerRadius: 9, style: .continuous).strokeBorder(Color(look.line), lineWidth: 0.5))
                    .shadow(color: .black.opacity(look.dark ? 0.35 : 0.12), radius: 5, y: 3)
                Text(title).font(JFont.body(13, .medium)).foregroundStyle(Color(look.ink))
                    .lineLimit(2).multilineTextAlignment(.leading)
                    .frame(maxWidth: .infinity, minHeight: 36, alignment: .topLeading)
                Text(meta.isEmpty ? " " : meta).font(JFont.body(11)).foregroundStyle(Color(look.ink2)).lineLimit(1)
                    .frame(maxWidth: .infinity, alignment: .leading)
            }
            .contentShape(Rectangle())
        }
        .buttonStyle(.plain)
        .accessibilityElement(children: .ignore)
        .accessibilityLabel(title)
        .accessibilityAddTraits(.isButton)
    }
}

struct BusyCard: View {
    let look: JLook
    let text: String
    var body: some View {
        ZStack {
            Color.black.opacity(0.4).ignoresSafeArea()
            VStack(spacing: 12) {
                ProgressView().controlSize(.large)
                Text(text).font(JFont.body(14, .medium)).foregroundStyle(Color(look.ink)).multilineTextAlignment(.center)
            }
            .padding(24).frame(minWidth: 220)
            .background(RoundedRectangle(cornerRadius: 20, style: .continuous).fill(Color(look.surface)))
        }
    }
}

// MARK: - التحميلات

struct DownloadsTab: View {
    let look: JLook
    /// counts up each time the tab is shown: the list refreshes in place (it is not rebuilt, so it keeps its scroll)
    var visit = 0
    @ObservedObject private var downloads = Downloads.shared
    @State private var rows: [[String: Any]] = []
    /// chapters waiting in the download queue, per novel (the novel downloading now shows its own progress)
    @State private var queued: [Int: Int] = [:]

    var body: some View {
        VStack(spacing: 0) {
            // the title above the list, where every other tab has it (inside the list it sat 60 points lower: QA #9)
            NovelTabHeader(title: "التحميلات", look: look).padding(.horizontal, 20).padding(.top, 8)
            List {
                // 2.5.1: what is on the phone at a glance, and the download running now (the tab was a bare list of names)
                Section { summary }
                if rows.isEmpty {
                    Section {
                        VStack(spacing: 10) {
                            Image(systemName: "arrow.down.circle").font(.system(size: 34, weight: .light)).foregroundStyle(Color(look.primary))
                            Text("ما فيه روايات محمّلة بعد").font(JFont.body(16, .semibold)).foregroundStyle(Color(look.ink))
                            Text("من صفحة أي رواية في مكتبتك: «على جوالك ← حمّل الكل» أو «حمّل الجديد»، وتقرأها بعدها بدون نت.")
                                .font(JFont.body(13.5)).foregroundStyle(Color(look.ink2)).multilineTextAlignment(.center)
                        }
                        .frame(maxWidth: .infinity).padding(.vertical, 18)
                        .listRowBackground(Color(look.surface))
                    }
                } else {
                    Section {
                        ForEach(rows.indices, id: \.self) { i in card(rows[i]) }
                    } header: {
                        Text("الروايات").font(JFont.body(13, .semibold)).foregroundStyle(Color(look.ink2))
                    }
                }
            }
        }
        .scrollContentBackground(.hidden)
        // room for the floating tab bar under the last row
        .safeAreaInset(edge: .bottom) { Color.clear.frame(height: 96) }
        .environment(\.defaultMinListRowHeight, 52)
        .background(Color(look.bg).ignoresSafeArea())
        // the tab's own title, as every tab has it (it was the system's large title)
        .toolbar(.hidden, for: .navigationBar)
        .statusBarBackdrop(Color(look.bg))
        .tint(Color(look.primary))
        .preferredColorScheme(look.dark ? .dark : .light)
        .onAppear(perform: load)
        .onChange(of: visit) { _ in load() }
        // the sizes scan every saved text: refresh every ten chapters and at the end, not after each one
        .onReceive(downloads.$waiting) { w in if w.isEmpty || w.count % 10 == 0 { load() } }
    }

    // MARK: the top card

    private var summary: some View {
        let bytes = rows.reduce(0) { $0 + $1.int("bytes") }
        let savedAll = rows.reduce(0) { $0 + $1.int("saved") }
        return VStack(alignment: .leading, spacing: 14) {
            // the figures on one line whatever their labels wrap to (an English label of two lines lifted its figure)
            HStack(alignment: .top, spacing: 0) {
                stat(NovelOffline.size(bytes), "على جوالك")
                divider
                stat("\(rows.count)", rows.count == 1 || rows.count > 10 && !Words.few(rows.count) ? "رواية" : "روايات")
                divider
                stat("\(savedAll)", Words.few(savedAll) ? "فصول محفوظة" : "فصل محفوظ")
            }
            if !downloads.waiting.isEmpty {
                let total = downloads.done + downloads.waiting.count
                VStack(alignment: .leading, spacing: 8) {
                    HStack(spacing: 14) {
                        Text(downloads.paused ? "التحميل موقّف · باقي \(downloads.waiting.count)" : "يحمّل الحين · باقي \(downloads.waiting.count)")
                            .font(JFont.body(14, .medium)).foregroundStyle(Color(look.ink)).monospacedDigit()
                        Spacer(minLength: 0)
                        // (2.6.2, his note) stop for now and go on later; or drop the queue
                        Button(downloads.paused ? "كمّل" : "إيقاف مؤقت") { downloads.paused ? downloads.resume() : downloads.pause() }
                            .font(JFont.body(14, .semibold)).foregroundStyle(Color(look.primary)).buttonStyle(.borderless)
                        Button("ألغِ") { downloads.cancel() }.font(JFont.body(14)).foregroundStyle(Color(look.ink2)).buttonStyle(.borderless)
                    }
                    ProgressView(value: Double(downloads.done), total: Double(max(1, total))).tint(Color(look.primary))
                    // ServerFirst: how many came from your server instead of the site
                    if downloads.fromServer > 0 {
                        Text("من سيرفرك: {}".tr.replacingOccurrences(of: "{}", with: "\(downloads.fromServer)")).font(JFont.body(12.5)).foregroundStyle(Color(look.ink2))
                    }
                }
                .padding(.top, 2)
            }
        }
        .padding(.vertical, 8)
        .listRowBackground(Color(look.surface))
        .accessibilityElement(children: .contain)
        .accessibilityIdentifier("downloads-summary")
    }

    private var divider: some View { Rectangle().fill(Color(look.line)).frame(width: 1, height: 34) }

    private func stat(_ value: String, _ label: String) -> some View {
        VStack(spacing: 3) {
            Text(value).font(JFont.display(20, .bold)).foregroundStyle(Color(look.ink)).monospacedDigit().lineLimit(1).minimumScaleFactor(0.7)
            Text(label).font(JFont.body(12)).foregroundStyle(Color(look.ink2)).lineLimit(2).multilineTextAlignment(.center)
        }
        .frame(maxWidth: .infinity)
    }

    // MARK: one novel

    private func card(_ r: [String: Any]) -> some View {
        // 2.5: a novel taken out of the library keeps its downloads here (NovelShelf.remove)
        let book = r.str("book").isEmpty ? nil : Library.shared.state.book(r.str("book"))
        let saved = r.int("saved"), total = max(r.int("total"), saved), waitingHere = queued[r.int("id")] ?? 0
        return Button { NovelBridge.showPage(novel: r.int("id"), book: book == nil ? "" : r.str("book"), openIndex: nil) } label: {
            HStack(alignment: .top, spacing: 14) {
                cover(r, book: book)
                VStack(alignment: .leading, spacing: 6) {
                    Text(r.str("title")).font(JFont.body(16, .semibold)).foregroundStyle(Color(look.ink)).lineLimit(2).multilineTextAlignment(.leading)
                    bar(saved, total)
                    // one line: what is saved and its size (a whole novel says so); a download still going under it
                    HStack(spacing: 6) {
                        if saved >= total && total > 0 {
                            Label("كلها على جوالك", systemImage: "checkmark.circle.fill").foregroundStyle(Color(look.primary))
                        } else {
                            Text("محفوظ \(saved) من \(total)").foregroundStyle(Color(look.ink2))
                        }
                        Text("·").foregroundStyle(Color(look.ink2))
                        Text(NovelOffline.size(r.int("bytes"))).foregroundStyle(Color(look.ink2))
                    }
                    .font(JFont.body(12.5)).monospacedDigit().lineLimit(1)
                    if waitingHere > 0 {
                        Label("يحمّل · باقي \(waitingHere)", systemImage: "arrow.down.circle")
                            .font(JFont.body(12.5)).foregroundStyle(Color(look.primary)).monospacedDigit()
                    }
                    if book == nil {
                        Text("مو في مكتبتك").font(JFont.body(11.5, .medium)).foregroundStyle(Color(look.ink2))
                            .padding(.horizontal, 8).padding(.vertical, 3)
                            .background(Capsule().fill(Color(look.line).opacity(0.6)))
                    }
                }
                Spacer(minLength: 0)
            }
            .padding(.vertical, 6)
            .contentShape(Rectangle())
        }
        .buttonStyle(.plain)
        .accessibilityIdentifier("downloaded-novel")
        .listRowBackground(Color(look.surface)).listRowSeparatorTint(Color(look.line))
        .swipeActions {
            Button("احذف المحفوظ", role: .destructive) { drop(r.int("id"), readOnly: false) }
            Button("اقرأ") { read(r, book: book) }.tint(Color(look.primary))
        }
        // read it straight away (what is saved opens without a connection), or take off what was read
        .contextMenu {
            Button { read(r, book: book) } label: { Label("اقرأ", systemImage: "book") }
            Button(role: .destructive) { drop(r.int("id"), readOnly: true) } label: { Label("احذف تحميل المقروء", systemImage: "checkmark.circle") }
            Button(role: .destructive) { drop(r.int("id"), readOnly: false) } label: { Label("احذف المحفوظ", systemImage: "trash") }
        }
    }

    @ViewBuilder private func cover(_ r: [String: Any], book: Book?) -> some View {
        Group {
            if let b = book {
                BookCover(book: b, radius: 6, marks: false)
            } else {
                RemoteImage(url: r.str("cover")) {
                    ZStack {
                        Color(look.line)
                        Image(systemName: "book.closed").foregroundStyle(Color(look.ink2))
                    }
                }
            }
        }
        .frame(width: 56, height: 84)
        .clipShape(RoundedRectangle(cornerRadius: 6, style: .continuous))
        .shadow(color: .black.opacity(look.dark ? 0.35 : 0.12), radius: 3, y: 1)
    }

    /// saved of all the novel's chapters (from the right in Arabic)
    private func bar(_ saved: Int, _ total: Int) -> some View {
        let f = total > 0 ? min(1, Double(saved) / Double(total)) : 0
        return Capsule().fill(Color(look.line)).frame(height: 5)
            .overlay(alignment: .leading) {
                GeometryReader { g in Capsule().fill(Color(look.primary)).frame(width: max(5, g.size.width * f)) }
            }
            .accessibilityHidden(true)
    }

    private func read(_ r: [String: Any], book: Book?) {
        NovelBridge.openReader(novel: r.int("id"), book: book == nil ? nil : r.str("book"), index: nil, chapter: nil, paragraph: nil)
    }

    private func load() {
        // (an EPUB's sections are read from its file: they are not downloads; the built-in sample shows only in the
        // simulator's checks). «unread»: saved chapters not read from the current one on (the chapters skipped before
        // it are not «to read offline»: QA 2.5 #31)
        rows = DB.shared.query("""
        SELECT n.id, n.title, n.book, n.cover, n.total, COUNT(t.chapter) AS saved, COALESCE(SUM(LENGTH(t.paras)), 0) AS bytes,
               SUM(CASE WHEN c.read=0 AND c.idx >= COALESCE((SELECT idx FROM chapters WHERE id=n.cur_chapter), 0) THEN 1 ELSE 0 END) AS unread
        FROM novels n JOIN chapters c ON c.novel = n.id JOIN texts t ON t.chapter = c.id
        WHERE n.source != 'epub' GROUP BY n.id
        """)
        var q: [Int: Int] = [:]
        let w = downloads.waiting
        if !w.isEmpty {
            for chunk in stride(from: 0, to: w.count, by: 500).map({ Array(w[$0..<min(w.count, $0 + 500)]) }) {
                let marks = chunk.map { _ in "?" }.joined(separator: ",")
                for r in DB.shared.query("SELECT novel, COUNT(*) AS n FROM chapters WHERE id IN (\(marks)) GROUP BY novel", chunk.map { $0 as Any? }) { q[r.int("novel"), default: 0] += r.int("n") }
            }
        }
        queued = q
        // the one downloading now first, then the most left to read offline, then the most saved
        rows.sort { a, b in
            let (qa, qb) = (q[a.int("id")] ?? 0, q[b.int("id")] ?? 0)
            if (qa > 0) != (qb > 0) { return qa > 0 }
            return a.int("saved") > b.int("saved")
        }
    }

    /// Takes a novel's downloads (or only the chapters already read) off the phone; its book hears it.
    private func drop(_ novel: Int, readOnly: Bool) {
        let ids = DB.shared.query("SELECT c.id FROM chapters c JOIN texts t ON t.chapter=c.id WHERE c.novel=?" + (readOnly ? " AND c.read=1" : ""), [novel]).map { $0.int("id") }
        NovelShelf.undownload(novel, ids)
        load()
    }
}

// MARK: - السجل

struct HistoryTab: View {
    let look: JLook
    var visit = 0
    @State private var rows: [[String: Any]] = []

    var body: some View {
        VStack(spacing: 0) {
            // the title above the list, where every other tab has it (inside the list it sat 60 points lower: QA #9)
            NovelTabHeader(title: "السجل", look: look, action: rows.isEmpty ? nil : ("مسح", { DB.shared.run("DELETE FROM history"); load() }))
                .padding(.horizontal, 20).padding(.top, 8)
        List {
            if rows.isEmpty {
                // its own card (it was glued to the title: QA #12)
                Section {
                    Text("كل فصل تفتحه ينحفظ هنا، عشان ترجع له بضغطة.").font(JFont.body(14)).foregroundStyle(Color(look.ink2)).listRowBackground(Color(look.surface)).listRowSeparatorTint(Color(look.line))
                }
            }
            let gs = groups
            ForEach(gs.indices, id: \.self) { g in
                Section(gs[g].0) {
                    ForEach(gs[g].1.indices, id: \.self) { i in
                        let r = gs[g].1[i]
                        Button { NovelBridge.openReader(novel: r.int("novel"), book: r.str("book"), index: nil, chapter: r.int("chapter"), paragraph: nil) } label: {
                            HStack {
                                VStack(alignment: .leading, spacing: 3) {
                                    Text(r.str("title")).font(JFont.body(15, .semibold)).foregroundStyle(Color(look.ink))
                                    Text(label(r)).font(JFont.body(13)).foregroundStyle(Color(look.ink2))
                                }
                                Spacer()
                                Text(time(r.dbl("at"))).font(JFont.body(12)).foregroundStyle(Color(look.ink2)).monospacedDigit()
                            }
                        }
                        .listRowBackground(Color(look.surface)).listRowSeparatorTint(Color(look.line))
                    }
                }
            }
        }
        }
        .scrollContentBackground(.hidden)
        // room for the floating tab bar under the last row
        .safeAreaInset(edge: .bottom) { Color.clear.frame(height: 96) }
        .environment(\.defaultMinListRowHeight, 52)
        .background(Color(look.bg).ignoresSafeArea())
        // the tab's own title, its «مسح» beside it (it was the system's large title and bar)
        .toolbar(.hidden, for: .navigationBar)
        .statusBarBackdrop(Color(look.bg))
        .tint(Color(look.primary))
        .preferredColorScheme(look.dark ? .dark : .light)
        .onAppear(perform: load)
        .onChange(of: visit) { _ in load() }
    }

    private var groups: [(String, [[String: Any]])] {
        var out: [(String, [[String: Any]])] = []
        for r in rows {
            let d = day(r.dbl("at"))
            if let i = out.firstIndex(where: { $0.0 == d }) { out[i].1.append(r) } else { out.append((d, [r])) }
        }
        return out
    }

    private func label(_ r: [String: Any]) -> String {
        let num = r.str("num"), title = r.str("ctitle")
        if !num.isEmpty, num != "0" { return title.isEmpty ? "الفصل \(num)" : "الفصل \(num): \(title)" }
        return title
    }

    private func load() {
        rows = DB.shared.query("""
        SELECT h.novel, h.chapter, h.at, n.title, n.book, c.num, c.title AS ctitle
        FROM history h JOIN novels n ON n.id = h.novel JOIN chapters c ON c.id = h.chapter
        ORDER BY h.at DESC LIMIT 300
        """)
    }

    private func day(_ t: Double) -> String {
        let d = Date(timeIntervalSince1970: t)
        if Calendar.current.isDateInToday(d) { return "اليوم" }
        if Calendar.current.isDateInYesterday(d) { return "أمس" }
        let f = DateFormatter()
        f.locale = Lang.locale
        f.dateFormat = "d MMMM"
        return f.string(from: d)
    }

    private func time(_ t: Double) -> String {
        let f = DateFormatter()
        f.locale = Lang.locale
        f.dateFormat = "h:mm a"
        return f.string(from: Date(timeIntervalSince1970: t))
    }
}

// MARK: - التحديثات

/// New chapters from every novel, newest first, by day. Checked when the tab opens (at most once an hour) or on a pull.
struct UpdatesTab: View {
    let look: JLook
    var visit = 0
    @State private var rows: [[String: Any]] = []
    @State private var checking = false
    @State private var status = ""

    var body: some View {
        VStack(spacing: 0) {
            // the title above the list, where every other tab has it (inside the list it sat 60 points lower: QA #9)
            NovelTabHeader(title: "التحديثات", look: look).padding(.horizontal, 20).padding(.top, 8)
        List {
            Section {
                HStack(spacing: 10) {
                    if checking { ProgressView() }
                    Text(checking ? status : lastCheck).font(JFont.body(14)).foregroundStyle(Color(look.ink2))
                    Spacer()
                    Button("افحص الحين") { Task { await check() } }.disabled(checking).foregroundStyle(Color(look.primary))
                }
                .listRowBackground(Color(look.surface)).listRowSeparatorTint(Color(look.line))
                // 2.5: the new chapters already on the phone (to read without a connection)
                if !rows.isEmpty {
                    // the shared control (it was the system's segmented control)
                    JSeg(options: [(false, "الكل"), (true, "المحمّلة · \(rows.filter { $0.int("saved") != 0 }.count)")], value: $onlySaved)
                    .listRowBackground(Color(look.surface)).listRowSeparatorTint(Color(look.line))
                }
            }
            if rows.isEmpty && !checking {
                Text("لما ينزل فصل جديد في أي رواية في مكتبتك يطلع هنا. اسحب الصفحة لتحت عشان تفحص.").font(JFont.body(14)).foregroundStyle(Color(look.ink2))
                    .listRowBackground(Color(look.surface)).listRowSeparatorTint(Color(look.line))
            }
            let gs = groups
            ForEach(gs.indices, id: \.self) { g in
                Section(gs[g].0) {
                    ForEach(gs[g].1.indices, id: \.self) { i in
                        row(gs[g].1[i])
                    }
                }
            }
        }
        }
        .scrollContentBackground(.hidden)
        // room for the floating tab bar under the last row
        .safeAreaInset(edge: .bottom) { Color.clear.frame(height: 96) }
        .environment(\.defaultMinListRowHeight, 52)
        .background(Color(look.bg).ignoresSafeArea())
        // the tab's own title, as every tab has it (it was the system's large title)
        .toolbar(.hidden, for: .navigationBar)
        .statusBarBackdrop(Color(look.bg))
        .refreshable { await check() }
        .tint(Color(look.primary))
        .preferredColorScheme(look.dark ? .dark : .light)
        .onAppear(perform: arrive)
        .onChange(of: visit) { _ in arrive() }
    }

    /// shown (first time or again): the list in place, marked seen, a check if the last is over an hour old
    private func arrive() {
        load()
        NewChapters.seen()
        let last = Double(DB.shared.get("updates.checked") ?? "") ?? 0
        if Date().timeIntervalSince1970 - last > 3600 { Task { await check() } }
    }

    private func row(_ r: [String: Any]) -> some View {
        let read = r.int("read") != 0
        return Button {
            NovelBridge.openReader(novel: r.int("novel"), book: r.str("book"), index: nil, chapter: r.int("id"), paragraph: nil)
        } label: {
            HStack(spacing: 10) {
                Circle().fill(Color(look.primary)).frame(width: 7, height: 7).opacity(read ? 0 : 1)
                VStack(alignment: .leading, spacing: 3) {
                    Text(r.str("title")).font(JFont.body(15, .semibold)).foregroundStyle(Color(read ? look.ink2 : look.ink))
                    Text(label(r)).font(JFont.body(13)).foregroundStyle(Color(look.ink2)).lineLimit(1)
                }
                Spacer()
                if r.int("saved") != 0 { Image(systemName: "arrow.down.circle.fill").foregroundStyle(Color(look.ink2)) }
            }
        }
        .listRowBackground(Color(look.surface)).listRowSeparatorTint(Color(look.line))
        .swipeActions(edge: .leading) {
            Button(read ? "غير مقروء" : "مقروء") {
                DB.shared.run("UPDATE chapters SET read=? WHERE id=?", [read ? 0 : 1, r.int("id")])
                NovelBridge.sync(r.int("novel"))
                load()
            }.tint(Color(look.primary))
        }
        .swipeActions(edge: .trailing) {
            if r.int("saved") == 0 {
                Button("حمّل") { Downloads.shared.add([r.int("id")], source: r.str("source")) }.tint(Color(look.surface2))
            }
        }
    }

    private var lastCheck: String {
        guard let t = Double(DB.shared.get("updates.checked") ?? ""), t > 0 else { return "ما فحصت بعد" }
        // a check this very minute said «خلال 0 ثانية» (in 0 seconds) and, in English, «Last checked1 second ago»: QA #10, #60
        let now = Date(), at = Date(timeIntervalSince1970: min(t, now.timeIntervalSince1970))
        if now.timeIntervalSince(at) < 60 { return "آخر فحص: " + "قبل لحظات".tr }
        let f = RelativeDateTimeFormatter()
        f.locale = Lang.locale
        f.unitsStyle = .full
        return "آخر فحص: " + f.localizedString(for: at, relativeTo: now)
    }

    private func check() async {
        guard !checking else { return }
        checking = true
        status = "أفحص رواياتك"
        let k = await Novels.shared.checkAll { s in status = s }
        checking = false
        load()
        NewChapters.afterCheck()
        NewChapters.seen()
        if k > 0 { Haptics.play("soft") }
    }

    /// «المحمّلة»: only the new chapters already on the phone
    @State private var onlySaved = false

    private var groups: [(String, [[String: Any]])] {
        var out: [(String, [[String: Any]])] = []
        for r in rows where !onlySaved || r.int("saved") != 0 {
            let d = day(r.dbl("found"))
            if let i = out.firstIndex(where: { $0.0 == d }) { out[i].1.append(r) } else { out.append((d, [r])) }
        }
        return out
    }

    private func label(_ r: [String: Any]) -> String {
        let num = r.str("num"), title = r.str("ctitle")
        if !num.isEmpty, num != "0" { return title.isEmpty ? "الفصل \(num)" : "الفصل \(num): \(title)" }
        return title
    }

    private func load() {
        rows = DB.shared.query("""
        SELECT c.id, c.novel, c.num, c.title AS ctitle, c.read, c.found, n.title, n.book, n.source,
               (SELECT 1 FROM texts t WHERE t.chapter = c.id) AS saved
        FROM chapters c JOIN novels n ON n.id = c.novel
        WHERE c.found IS NOT NULL AND n.book IS NOT NULL AND n.book != '' ORDER BY c.found DESC, c.idx DESC LIMIT 300
        """)
    }

    private func day(_ t: Double) -> String {
        let d = Date(timeIntervalSince1970: t)
        if Calendar.current.isDateInToday(d) { return "اليوم" }
        if Calendar.current.isDateInYesterday(d) { return "أمس" }
        let f = DateFormatter()
        f.locale = Lang.locale
        f.dateFormat = "d MMMM"
        return f.string(from: d)
    }
}

/// A site's list nears its end: the scroll view's own geometry (iOS 18), as the end comes within half a screen of
/// view, and again whenever the list grows while it is still that near (a short page fills the screen). Positions
/// read through preferences stopped arriving while scrolling on iOS 26; before 18, the grid's last cell says it.
private struct NearEnd: ViewModifier {
    let near: () -> Void

    static var byScroll: Bool { if #available(iOS 18.0, *) { return true } else { return false } }

    func body(content: Content) -> some View {
        if #available(iOS 18.0, *) {
            content.onScrollGeometryChange(for: CGFloat.self) { g in
                let close = g.contentSize.height > 0 && g.contentOffset.y + g.containerSize.height > g.contentSize.height - g.containerSize.height * 0.5
                return close ? g.contentSize.height : -1
            } action: { _, h in
                if h > 0 { near() }
            }
        } else {
            content
        }
    }
}

extension Notification.Name {
    /// for the simulator check: a site's list, opened from تصفّح
    static let browseSite = Notification.Name("jalees.browseSite")
}

/// A novels tab's title in its list (التحديثات، التحميلات، السجل), as every tab has it: 28pt Reem Kufi and the session
/// chip, with the tab's one action beside it (design-2.5.md 3.6). They had the system's large title.
struct NovelTabHeader: View {
    let title: String
    let look: JLook
    var action: (label: String, run: () -> Void)? = nil

    var body: some View {
        HStack(spacing: 12) {
            Text(title).font(JFont.display(28, .bold)).foregroundStyle(Color(look.ink))
                .accessibilityAddTraits(.isHeader)
            HeaderSessionChip()
            Spacer(minLength: 0)
            if let a = action {
                Button(a.label, action: a.run).font(JFont.body(15, .medium)).foregroundStyle(Color(look.primary)).buttonStyle(.plain)
            }
        }
        .listRowBackground(Color.clear)
        .listRowSeparator(.hidden)
        .listRowInsets(EdgeInsets(top: 6, leading: 4, bottom: 2, trailing: 4))
    }
}
