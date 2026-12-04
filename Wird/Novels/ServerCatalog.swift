import SwiftUI

/// «من أرشيف السيرفر»: the novels the server keeps, to browse and take into the library: the novel's page and chapter list come
/// from the server, and «أضف وحمّلها على جوالك» also saves its chapters on the phone from the server (ServerFirst), without the site.
struct ServerCatalogSheet: View {
    @Environment(\.look) private var L
    @ObservedObject private var novels = Novels.shared
    @ObservedObject private var downloads = Downloads.shared
    @State private var query = ""
    @State private var site = ""
    @State private var cards: [ServerFirst.Card] = []
    @State private var sites: [String: Int] = [:]
    @State private var total = 0
    @State private var loading = false
    @State private var error: String?
    @State private var busy = Set<String>()
    @State private var note: String?

    private var inLibrary: Set<String> { Set(novels.list.filter { !$0.book.isEmpty }.map(\.url)) }

    var body: some View {
        JSheet(title: "من أرشيف السيرفر", subtitle: total > 0 ? "\(total)" : nil) {
            TextField("ابحث بالعنوان أو المؤلف", text: $query)
                .submitLabel(.search).onSubmit { reload() }
                .font(JFont.body(15)).padding(.horizontal, 12).frame(height: 42)
                .background(RoundedRectangle(cornerRadius: 10, style: .continuous).fill(Color(L.bg)))
                .overlay(RoundedRectangle(cornerRadius: 10, style: .continuous).strokeBorder(Color(L.line), lineWidth: 1))
            if sites.count > 1 {
                ScrollView(.horizontal, showsIndicators: false) {
                    HStack(spacing: 8) {
                        Button("الكل") { site = ""; reload() }.buttonStyle(JButtonStyle(look: L, primary: site.isEmpty, small: true))
                        ForEach(sites.keys.sorted(), id: \.self) { id in
                            Button((Novel.siteNames[id] ?? id) + " (\(sites[id] ?? 0))") { site = id; reload() }
                                .buttonStyle(JButtonStyle(look: L, primary: site == id, small: true))
                        }
                    }
                }
            }
            // 2.5.1: what the two buttons do (his question: «أضف ونزّل» read as downloading what the server already has)
            Text("«أضف للمكتبة»: تصير في مكتبتك، وكل فصل تفتحه يجيك من سيرفرك. «حمّلها على جوالك»: فصولها تنحفظ على جوالك من السيرفر وتقرأها بدون نت.")
                .font(JFont.body(12.5)).foregroundStyle(Color(L.ink2)).fixedSize(horizontal: false, vertical: true)
            if let n = note { Text(n).font(JFont.body(13)).foregroundStyle(Color(L.ink2)).fixedSize(horizontal: false, vertical: true) }
            ForEach(cards) { c in row(c) }
            if loading { ProgressView() }
            if let e = error { Text(e).font(JFont.body(13)).foregroundStyle(Color(L.danger)) }
            if !loading && error == nil && cards.isEmpty { SettingsNote("ما لقيت روايات في أرشيف السيرفر.") }
            if cards.count < total && !loading { Button("حمّل المزيد") { load() }.buttonStyle(JButtonStyle(look: L, small: true)) }
        }
        .task { if cards.isEmpty { reload() } }
    }

    private func row(_ c: ServerFirst.Card) -> some View {
        let have = inLibrary.contains(c.url), working = busy.contains(c.url)
        return VStack(alignment: .leading, spacing: 8) {
            Text(c.title).font(JFont.body(15.5, .semibold)).foregroundStyle(Color(L.ink)).lineLimit(2).multilineTextAlignment(.leading)
            Text([c.author, Novel.siteNames[c.site] ?? c.site, "فصول: \(c.saved) محفوظ من \(c.chapters)" + (c.complete ? " · مكتملة" : "")]
                    .filter { !$0.isEmpty }.joined(separator: " · "))
                .font(JFont.body(12.5)).foregroundStyle(Color(L.ink2)).lineLimit(2).monospacedDigit()
            HStack(spacing: 8) {
                if have {
                    Label("في مكتبتك", systemImage: "checkmark.circle.fill").font(JFont.body(13.5, .medium)).foregroundStyle(Color(L.ink2))
                } else {
                    Button("أضف للمكتبة") { add(c, download: false) }
                }
                Button(have ? "حمّلها على جوالك" : "أضف وحمّلها على جوالك") { add(c, download: true) }
            }
            .buttonStyle(JButtonStyle(look: L, small: true))
            .disabled(working)
        }
        .padding(12).frame(maxWidth: .infinity, alignment: .leading)
        .background(RoundedRectangle(cornerRadius: 14, style: .continuous).fill(Color(L.surface)))
        .overlay(RoundedRectangle(cornerRadius: 14, style: .continuous).strokeBorder(Color(L.line), lineWidth: 1))
    }

    private func reload() {
        cards = []
        total = 0
        load()
    }

    private func load() {
        guard !loading else { return }
        loading = true
        error = nil
        let (q, s, offset) = (query, site, cards.count)
        Task { @MainActor in
            do {
                let r = try await ServerFirst.library(query: q, site: s, offset: offset)
                guard q == query, s == site else { loading = false; load(); return }   // the filter changed meanwhile: its own list now
                let have = Set(cards.map(\.id))
                cards += r.cards.filter { !have.contains($0.id) }
                total = r.total
                if s.isEmpty && q.isEmpty { sites = r.sites }
            } catch { self.error = error.localizedDescription }
            loading = false
        }
    }

    /// The novel into the library from the server's copy of its page (Novels.add asks the server first), and, when asked, its
    /// chapters into the download queue (which takes them from the server in batches).
    private func add(_ c: ServerFirst.Card, download: Bool) {
        busy.insert(c.url)
        note = nil
        Task { @MainActor in
            let r = await NovelBridge.add(c.url) { s in note = s }
            busy.remove(c.url)
            if let e = r["error"] as? String { note = e; return }
            let id = NovelBridge.num(r["id"])
            if download {
                let ids = Novels.shared.chapters(id).filter { !$0.saved && !$0.locked }.map(\.id)
                Downloads.shared.add(ids, source: (r["site"] as? String) ?? c.site)
                note = "«{}» انضافت،".tr.replacingOccurrences(of: "{}", with: c.title) + " " + "وفصولها ({}) في قائمة التحميل من سيرفرك".tr.replacingOccurrences(of: "{}", with: "\(ids.count)")
            } else {
                note = "«{}» انضافت لمكتبتك".tr.replacingOccurrences(of: "{}", with: c.title)
            }
            NovelBridge.sync(id)
        }
    }
}
