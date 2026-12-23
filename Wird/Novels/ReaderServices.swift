import UIKit
import CoreText

private let ua = "Mozilla/5.0 (iPhone; CPU iPhone OS 18_0 like Mac OS X) AppleWebKit/605.1.15 (KHTML, like Gecko) Version/18.0 Mobile/15E148 Safari/604.1"

private func getData(_ url: URL) async throws -> (Data, Int) {
    var r = URLRequest(url: url, timeoutInterval: 25)
    r.setValue(ua, forHTTPHeaderField: "User-Agent")
    r.setValue("ar,en;q=0.8", forHTTPHeaderField: "Accept-Language")
    let (d, resp) = try await URLSession.shared.data(for: r)
    return (d, (resp as? HTTPURLResponse)?.statusCode ?? 0)
}

private func getJSON(_ url: URL) async throws -> Any {
    let (d, code) = try await getData(url)
    guard (200..<300).contains(code) else { throw NovelError.network("الرد \(code)") }
    return try JSONSerialization.jsonObject(with: d)
}

// MARK: - comments (kolnovel keeps them on its own comments server, readable without an account)

enum Comments {
    struct Result {
        let items: [[String: Any]]
        let total: Int
    }

    /// ملوك الروايات: its comments come from its own API (below), with only an id for each reader.
    static let site = "kolnovel"

    /// The sites whose comments Jalees reads: ملوك (here) and the site definitions with `comments` (README «Comments»).
    @MainActor static func supported(_ source: String) -> Bool { source == site || SourceEngine.commentSites[source] != nil }
    @MainActor static func lang(_ source: String) -> String { source == site ? "ar" : (SourceEngine.commentSites[source] ?? "ar") }
    /// Kept with downloads and fetched in the background: every site with comments but the rare ones (read only when opened).
    @MainActor static func keptWithDownloads(_ source: String) -> Bool { supported(source) && !SourceEngine.rareCommentSites.contains(source) }

    /// One page of a chapter's comments, from any site that has them; `next` says where the page after it is (nil: the last).
    /// A definition's steps are followed (its chapter page when it needs it, its own requests); a reader the site gives no
    /// name gets one of Jalees's names, in the site's language.
    @MainActor
    static func page(source: String, chapterURL: String, novel: Int, next: [String: Any]?) async throws -> (Result, [String: Any]?) {
        if source == site {
            let p = (next?["page"] as? Int) ?? 1
            let r = try await load(chapterURL: chapterURL, page: p, novel: novel)
            return (r, !r.items.isEmpty && p * 30 < r.total ? ["page": p + 1] : nil)
        }
        var out: Any? = next.map { ["fetch": $0] as [String: Any] }
        if out == nil { out = try await SourceEngine.shared.run(source, "comments", html: "", url: chapterURL) }
        for _ in 0..<6 {
            guard let d = out as? [String: Any] else { break }
            if let items = d["items"] as? [[String: Any]] {
                let lang = Comments.lang(source)
                func shown(_ c: [String: Any]) -> [String: Any] {
                    let name = ((c["name"] as? String) ?? "").trimmingCharacters(in: .whitespacesAndNewlines)
                    let who = name.isEmpty
                        ? CommenterNames.label(site: source, novel: novel, author: (c["author"] as? String) ?? "", commentID: (c["id"] as? String) ?? "", lang: lang)
                        : name
                    let created = (c["created"] as? String) ?? ""
                    return ["id": (c["id"] as? String) ?? "", "created": created, "who": who, "text": (c["text"] as? String) ?? "",
                            "spoiler": (c["spoiler"] as? Bool) ?? false, "when": created.isEmpty ? ((c["when"] as? String) ?? "") : ago(created)]
                }
                // replies of replies go under the first comment, in order; one that answers a reply says whom (2.6.3)
                func thread(_ c: [String: Any], depth: Int) -> [[String: Any]] {
                    guard depth < 8 else { return [] }
                    let parent = (shown(c)["who"] as? String) ?? ""
                    return ((c["replies"] as? [[String: Any]]) ?? []).flatMap { r -> [[String: Any]] in
                        var x = shown(r)
                        if depth > 0, !parent.isEmpty { x["to"] = parent }
                        return [x] + thread(r, depth: depth + 1)
                    }
                }
                let list: [[String: Any]] = items.map { c in
                    var o = shown(c)
                    o["replies"] = thread(c, depth: 0)
                    return o
                }
                let total = (d["total"] as? NSNumber)?.intValue ?? list.count
                return (Result(items: list, total: max(total, list.count)), d["next"] as? [String: Any])
            }
            if (d["needPage"] as? Bool) == true {
                let html = try await Fetcher.html(chapterURL)
                out = try await SourceEngine.shared.run(source, "comments", html: html, url: chapterURL, state: ["chapterPage": true])
                continue
            }
            if let f = d["fetch"] as? [String: Any], let u = f["url"] as? String {
                let html = try await Fetcher.html(u, method: (f["method"] as? String) ?? "GET", json: f["json"], form: f["form"] as? [String: String],
                                                  headers: (f["headers"] as? [String: String]) ?? [:])
                out = try await SourceEngine.shared.run(source, "comments", html: html, url: chapterURL, state: f["state"])
                continue
            }
            break
        }
        return (Result(items: [], total: 0), nil)
    }

    /// The commenter's number in this novel (the old «قارئ N» labels: kept only so CommenterNames.migrated can find the writer).
    static func number(novel: Int, author: String) -> Int {
        let db = DB.shared
        if let n = db.query("SELECT n FROM commenters WHERE novel=? AND author=?", [novel, author]).first?.int("n"), n > 0 { return n }
        let n = (db.query("SELECT MAX(n) AS m FROM commenters WHERE novel=?", [novel]).first?.int("m") ?? 0) + 1
        db.run("INSERT OR IGNORE INTO commenters(novel,author,n) VALUES(?,?,?)", [novel, author, n])
        return db.query("SELECT n FROM commenters WHERE novel=? AND author=?", [novel, author]).first?.int("n") ?? n
    }

    /// The chapter's comments kept on the phone (their times worked out again for now).
    static func saved(_ chapter: Int) -> Result? {
        guard let row = DB.shared.query("SELECT json, total FROM comments WHERE chapter=?", [chapter]).first,
              let d = row.str("json").data(using: .utf8), let list = (try? JSONSerialization.jsonObject(with: d)) as? [[String: Any]] else { return nil }
        // old saved comments say «قارئ 3»: they get the writer's name (the same one on every novel of the site)
        let novel = DB.shared.query("SELECT novel FROM chapters WHERE id=?", [chapter]).first?.int("novel") ?? 0
        var migratedAny = false
        let named = (DB.shared.query("SELECT source FROM novels WHERE id=?", [novel]).first?.str("source") ?? site) == site
        func fresh(_ c: [String: Any]) -> [String: Any] {
            var o = c
            if named, let w = c["who"] as? String, let n = CommenterNames.migrated(w, site: site, novel: novel) { o["who"] = n; migratedAny = true }
            // a writer named from a retired first name (2.5.1) reads with the new name (names Jalees gave: ملوك's readers)
            if named, let w = o["who"] as? String, CommenterNames.isRetired(w) {
                o["who"] = CommenterNames.current(w, scopes: [site, site + "/" + String(novel)])
                migratedAny = true
            }
            if let t = c["created"] as? String, !t.isEmpty { o["when"] = ago(t) }
            if let r = c["replies"] as? [[String: Any]] { o["replies"] = r.map(fresh) }
            return o
        }
        let items = list.map(fresh)
        if migratedAny { save(chapter, items, total: max(row.int("total"), list.count)) }
        return Result(items: items, total: max(row.int("total"), list.count))
    }

    // MARK: chapters saved before their comments were kept (2.5.1)

    private static var filling = false
    private static var filledAt = Date.distantPast

    /// The chapters on the phone that have no comments kept yet (downloaded before comments came with them, or from a site whose
    /// comments Jalees reads only now) get them quietly: from your server's archive first, a whole novel in one request, then
    /// from the site, twenty chapters a time at an easy pace. Nothing is downloaded again. At most once in half an hour.
    @MainActor
    static func fillSaved() async {
        guard !filling, ReaderSettings.shared.prefs.comments, Date().timeIntervalSince(filledAt) > 1800 else { return }
        filling = true
        defer { filling = false; filledAt = Date() }
        // not the rare ones (read when opened), and not a site asked through the browser: its check would pop up out of nowhere
        let sites = (Array(SourceEngine.commentSites.keys) + [site]).filter { s in
            keptWithDownloads(s) && !SourceEngine.browserCommentSites.contains(s)
        }
        guard !sites.isEmpty else { return }
        let marks = sites.map { _ in "?" }.joined(separator: ",")
        let rows = DB.shared.query("SELECT c.id, c.url, c.novel, n.url AS nurl, n.source FROM chapters c JOIN texts t ON t.chapter = c.id "
            + "JOIN novels n ON n.id = c.novel WHERE n.source IN (" + marks + ") AND NOT EXISTS (SELECT 1 FROM comments m WHERE m.chapter = c.id) "
            + "ORDER BY n.opened DESC, c.idx LIMIT 600", sites.map { $0 as Any? })
        guard !rows.isEmpty else { return }
        var fromServer = 0, fromSite = 0
        var left: [[String: Any]] = []
        // the server: one request per novel
        for (nurl, group) in Dictionary(grouping: rows, by: { $0.str("nurl") }) {
            let got = await ServerFirst.comments(novel: nurl, chapters: group.map { $0.str("url") })
            for r in group {
                if let cm = got[r.str("url")] {
                    let items = (cm["items"] as? [[String: Any]]) ?? []
                    save(r.int("id"), items, total: max((cm["total"] as? NSNumber)?.intValue ?? 0, items.count))
                    fromServer += 1
                } else { left.append(r) }
            }
        }
        // the site: a few, slowly (the newest novels first)
        for r in left.prefix(20) {
            if Task.isCancelled || UIApplication.shared.applicationState != .active { break }
            await keepAll(source: r.str("source"), chapterURL: r.str("url"), chapter: r.int("id"), novel: r.int("novel"))
            fromSite += 1
            try? await Task.sleep(nanoseconds: 1_500_000_000)
        }
        NSLog("jalees comments: filled %d chapters from the server, %d from the site (%d were waiting)", fromServer, fromSite, rows.count)
    }

    /// Comments that came with a chapter from the server (their names already given): kept with what the phone has, each once.
    static func keepFromServer(_ chapter: Int, _ payload: [String: Any]) {
        guard let items = payload["items"] as? [[String: Any]], !items.isEmpty else { return }
        let all = merge(items, saved(chapter)?.items ?? [])
        save(chapter, all, total: max((payload["total"] as? NSNumber)?.intValue ?? 0, all.count))
    }

    static func save(_ chapter: Int, _ items: [[String: Any]], total: Int) {
        guard let d = try? JSONSerialization.data(withJSONObject: items), let s = String(data: d, encoding: .utf8) else { return }
        DB.shared.run("INSERT INTO comments(chapter,json,total,at) VALUES(?,?,?,?) ON CONFLICT(chapter) DO UPDATE SET json=excluded.json, total=excluded.total, at=excluded.at",
                      [chapter, s, total, Date().timeIntervalSince1970])
    }

    /// Two lists of comments as one: each comment once, newest first.
    static func merge(_ a: [[String: Any]], _ b: [[String: Any]]) -> [[String: Any]] {
        var seen = Set<String>(), out: [[String: Any]] = []
        for c in a + b {
            let id = (c["id"] as? String) ?? UUID().uuidString
            if seen.insert(id).inserted { out.append(c) }
        }
        return out.sorted { ((($0["created"] as? String) ?? "") > (($1["created"] as? String) ?? "")) }
    }

    /// Every comment of a chapter (up to about 300), kept on the phone: for downloads, from any site that has them.
    @MainActor
    static func keepAll(source: String, chapterURL: String, chapter: Int, novel: Int) async {
        var all: [[String: Any]] = [], total = 0, next: [String: Any]? = nil, pageNo = 1
        // up to 10 pages; the database's «comments.pages» can change it
        let pages = max(1, min(30, Int(DB.shared.get("comments.pages") ?? "") ?? 10))
        while pageNo <= pages {
            guard let got = try? await page(source: source, chapterURL: chapterURL, novel: novel, next: next) else { break }
            let (r, n) = got
            all = merge(all, r.items)
            total = r.total
            if r.items.isEmpty || n == nil || all.count >= total { break }
            next = n
            pageNo += 1
        }
        if let old = saved(chapter) { all = merge(all, old.items) }
        if !all.isEmpty || total == 0 { save(chapter, all, total: max(total, all.count)) }
    }

    private static let api = "https://cmtapi.kolnovel.com/api/collections/"

    private static func url(_ collection: String, _ q: [String: String]) -> URL? {
        var c = URLComponents(string: api + collection + "/records")
        c?.queryItems = q.map { URLQueryItem(name: $0.key, value: $0.value) }
        return c?.url
    }

    /// The chapter's comments, newest first, 30 a page, each with its replies. The site gives only an id for each writer, so each id gets a name (CommenterNames).
    static func load(chapterURL: String, page: Int, novel: Int) async throws -> Result {
        guard let r = chapterURL.range(of: #"-(\d+)/?$"#, options: .regularExpression) else { return Result(items: [], total: 0) }
        let post = chapterURL[r].filter(\.isNumber)
        guard let eu = url("entities", ["filter": "wpPostId = \(post)", "perPage": "1"]),
              let ent = try await getJSON(eu) as? [String: Any],
              let e = (ent["items"] as? [[String: Any]])?.first, let eid = e["id"] as? String else { return Result(items: [], total: 0) }
        guard let cu = url("comments", ["filter": "entity = \"\(eid)\" && (parentId = \"\" || parentId = null)", "sort": "-created", "perPage": "30", "page": "\(page)"]),
              let list = try await getJSON(cu) as? [String: Any] else { return Result(items: [], total: 0) }
        let top = ((list["items"] as? [[String: Any]]) ?? []).filter { ($0["isDeleted"] as? Bool) != true }
        // replies at every level (2.6.3, his note: a reply to a reply never showed): each level asked for by its
        // parents' ids, up to five levels
        var replies: [String: [[String: Any]]] = [:]
        var frontier = top.compactMap { $0["id"] as? String }
        var depth = 0
        while !frontier.isEmpty && depth < 5 {
            var next: [String] = []
            for chunk in stride(from: 0, to: frontier.count, by: 25).map({ Array(frontier[$0..<min(frontier.count, $0 + 25)]) }) {
                let f = chunk.map { "parentId = \"\($0)\"" }.joined(separator: " || ")
                guard let ru = url("comments", ["filter": f, "sort": "created", "perPage": "200"]), let rl = try? await getJSON(ru) as? [String: Any] else { continue }
                for x in (rl["items"] as? [[String: Any]]) ?? [] where (x["isDeleted"] as? Bool) != true {
                    if let p = x["parentId"] as? String { replies[p, default: []].append(x) }
                    if let id = x["id"] as? String { next.append(id) }
                }
            }
            frontier = next
            depth += 1
        }
        // the site keeps names private; each writer id gets a stable, distinct name (CommenterNames), the same in every
        // reply, chapter and novel of the site
        func label(_ c: [String: Any]) -> String {
            CommenterNames.label(site: site, novel: novel, author: (c["author"] as? String) ?? "", commentID: (c["id"] as? String) ?? "")
        }
        // a thread under its first comment, in order: each reply then the replies to it; one that answers a reply says whom
        func thread(_ id: String, depth: Int) -> [[String: Any]] {
            guard depth < 6 else { return [] }
            return (replies[id] ?? []).flatMap { x -> [[String: Any]] in
                var r = shape(x)
                r["who"] = label(x)
                if depth > 0, let p = x["parentId"] as? String, let parent = replies.values.joined().first(where: { ($0["id"] as? String) == p }) {
                    r["to"] = label(parent)
                }
                return [r] + thread((x["id"] as? String) ?? "", depth: depth + 1)
            }
        }
        let items: [[String: Any]] = top.map { c in
            var o = shape(c)
            o["who"] = label(c)
            o["replies"] = thread((c["id"] as? String) ?? "", depth: 0)
            return o
        }
        let total = (list["totalItems"] as? Int) ?? items.count
        return Result(items: items, total: total)
    }

    private static func shape(_ c: [String: Any]) -> [String: Any] {
        ["id": (c["id"] as? String) ?? "", "created": (c["created"] as? String) ?? "",
         "who": "قارئ", "when": ago(c["created"] as? String ?? ""), "text": plainText(c["text"] ?? ""), "spoiler": (c["containsSpoiler"] as? Bool) ?? false]
    }

    /// The comments are rich text saved as JSON, in two editors' shapes (Lexical's {"root": …} and ProseMirror's
    /// {"type": "doc", "content": …}), sometimes as a string that holds that JSON. This keeps their words and line breaks.
    static func plainText(_ raw: Any) -> String {
        var obj: Any = raw
        if let s = raw as? String {
            let t = s.trimmingCharacters(in: .whitespacesAndNewlines)
            guard t.hasPrefix("{") || t.hasPrefix("["), let d = t.data(using: .utf8), let j = try? JSONSerialization.jsonObject(with: d) else { return s }
            obj = j
        }
        func kids(_ n: [String: Any]) -> [[String: Any]]? { (n["children"] as? [[String: Any]]) ?? (n["content"] as? [[String: Any]]) }
        func kind(_ n: [String: Any]) -> String { ((n["type"] as? String) ?? "").lowercased() }
        func walk(_ n: [String: Any]) -> String {
            let type = kind(n)
            if type == "linebreak" || type == "hardbreak" { return "\n" }
            if let t = n["text"] as? String, kids(n) == nil { return t }
            if let k = kids(n) { return k.map(walk).joined() }
            // mentions, emoji and the like keep whatever words they carry
            if let a = n["attrs"] as? [String: Any] {
                for key in ["label", "text", "name", "emoji"] { if let t = a[key] as? String { return type == "mention" ? "@" + t : t } }
            }
            for key in ["value", "name", "emoji", "code"] { if let t = n[key] as? String { return t } }
            return ""
        }
        // lists and quotes hold paragraphs of their own
        let holders: Set<String> = ["bulletlist", "orderedlist", "list", "listitem", "blockquote", "quote"]
        func blocks(_ n: [String: Any]) -> [String] {
            guard let k = kids(n) else { return [walk(n)] }
            return k.flatMap { c -> [String] in holders.contains(kind(c)) && kids(c) != nil ? blocks(c) : [walk(c)] }
        }
        let root: [String: Any]
        if let d = obj as? [String: Any] { root = (d["root"] as? [String: Any]) ?? d }
        else if let a = obj as? [[String: Any]] { root = ["content": a] }
        else { return (raw as? String) ?? "" }
        return blocks(root).map { $0.trimmingCharacters(in: .whitespacesAndNewlines) }.filter { !$0.isEmpty }.joined(separator: "\n")
    }

    /// A comment's time as words: PocketBase's «2026-01-02 03:04:05.678Z» (ملوك), or an ISO time (other sites, with or
    /// without its fraction, Z or an offset).
    static func date(_ s: String) -> Date? {
        let f = DateFormatter()
        f.locale = Locale(identifier: "en_US_POSIX")
        f.timeZone = TimeZone(identifier: "UTC")
        f.dateFormat = "yyyy-MM-dd HH:mm:ss.SSS'Z'"
        if let d = f.date(from: s) { return d }
        let iso = ISO8601DateFormatter()
        iso.formatOptions = [.withInternetDateTime, .withFractionalSeconds]
        if let d = iso.date(from: s) { return d }
        iso.formatOptions = [.withInternetDateTime]
        return iso.date(from: s)
    }

    private static func ago(_ s: String) -> String {
        guard let d = date(s) else { return "" }
        let r = RelativeDateTimeFormatter()
        r.locale = Lang.locale
        r.unitsStyle = .full
        return r.localizedString(for: d, relativeTo: Date())
    }
}

// MARK: - a word's meaning, fetched by itself and editable afterwards

enum WordLookup {
    struct Result {
        var meaning = ""
        var translation = ""
    }

    /// The notebook's language codes (ar, en, ja, zh, ko…).
    static func language(of w: String) -> String {
        for s in w.unicodeScalars {
            switch s.value {
            case 0x0600...0x06FF, 0x0750...0x077F: return "ar"
            case 0x3040...0x30FF: return "ja"
            case 0xAC00...0xD7AF: return "ko"
            case 0x4E00...0x9FFF: return "zh"
            case 0x0400...0x04FF: return "ru"
            default: continue
            }
        }
        return "en"
    }

    static func find(_ word: String) async -> Result {
        let w = word.trimmingCharacters(in: .whitespacesAndNewlines.union(.punctuationCharacters))
        guard !w.isEmpty else { return Result() }
        var r = Result()
        if language(of: w) == "ar" {
            r.meaning = await arabicMeaning(w)
            if r.meaning.isEmpty, w.hasPrefix("ال"), w.count > 3 { r.meaning = await arabicMeaning(String(w.dropFirst(2))) }
            r.translation = await translate(w, to: "en")
        } else {
            r.translation = await translate(w, to: "ar")
            if language(of: w) == "en" { r.meaning = await englishMeaning(w) }
        }
        return r
    }

    private static func arabicMeaning(_ w: String) async -> String {
        var c = URLComponents(string: "https://ar.wiktionary.org/w/api.php")
        c?.queryItems = ["action": "query", "prop": "extracts", "explaintext": "1", "redirects": "1", "format": "json", "titles": w].map { URLQueryItem(name: $0.key, value: $0.value) }
        guard let u = c?.url, let j = try? await getJSON(u) as? [String: Any],
              let pages = (j["query"] as? [String: Any])?["pages"] as? [String: Any],
              let page = pages.values.first as? [String: Any], let ex = page["extract"] as? String else { return "" }
        let lines = ex.split(separator: "\n").map { $0.trimmingCharacters(in: .whitespaces) }
            .filter { !$0.isEmpty && !$0.hasPrefix("=") && $0.count > 3 }
        return lines.prefix(2).joined(separator: " ").prefix(260).description
    }

    private static func englishMeaning(_ w: String) async -> String {
        guard let q = w.lowercased().addingPercentEncoding(withAllowedCharacters: .urlPathAllowed),
              let u = URL(string: "https://api.dictionaryapi.dev/api/v2/entries/en/" + q),
              let j = try? await getJSON(u) as? [[String: Any]], let first = j.first,
              let meanings = first["meanings"] as? [[String: Any]], let m = meanings.first,
              let defs = m["definitions"] as? [[String: Any]], let d = defs.first?["definition"] as? String else { return "" }
        return d
    }

    /// A short translation (Google's public translate endpoint).
    static func translate(_ text: String, to lang: String) async -> String {
        var c = URLComponents(string: "https://translate.googleapis.com/translate_a/single")
        c?.queryItems = [URLQueryItem(name: "client", value: "gtx"), URLQueryItem(name: "sl", value: "auto"), URLQueryItem(name: "tl", value: lang),
                         URLQueryItem(name: "dt", value: "t"), URLQueryItem(name: "q", value: text)]
        guard let u = c?.url, let j = try? await getJSON(u) as? [Any], let parts = j.first as? [Any] else { return "" }
        return parts.compactMap { ($0 as? [Any])?.first as? String }.joined()
    }
}

// MARK: - fonts the owner adds (a file, or a family from Google Fonts)

enum FontStore {
    static var dir: URL {
        let d = FileManager.default.urls(for: .applicationSupportDirectory, in: .userDomainMask)[0].appendingPathComponent("Wird/fonts", isDirectory: true)
        try? FileManager.default.createDirectory(at: d, withIntermediateDirectories: true)
        return d
    }

    struct Failure: LocalizedError {
        let errorDescription: String?
    }

    static func addFile(_ url: URL) throws -> UserFont {
        let scoped = url.startAccessingSecurityScopedResource()
        defer { if scoped { url.stopAccessingSecurityScopedResource() } }
        let data = try Data(contentsOf: url)
        guard let descs = CTFontManagerCreateFontDescriptorsFromData(data as CFData) as? [CTFontDescriptor], let d = descs.first,
              let family = CTFontDescriptorCopyAttribute(d, kCTFontFamilyNameAttribute) as? String else {
            throw Failure(errorDescription: "الملف ما هو خط يقدر جليس يقرأه")
        }
        let ext = url.pathExtension.lowercased().isEmpty ? "ttf" : url.pathExtension.lowercased()
        let name = UUID().uuidString.prefix(8) + "." + ext
        try data.write(to: dir.appendingPathComponent(String(name)), options: .atomic)
        let fmt = ext == "otf" ? "opentype" : (ext == "woff2" ? "woff2" : "truetype")
        // a quote, backslash or line break in the family name would end the CSS string early
        let cssFamily = family.filter { $0 != "\"" && $0 != "\\" && !$0.isNewline }
        let css = "@font-face{font-family:\"\(cssFamily)\";src:url(\"/userfonts/\(name)\") format(\"\(fmt)\");font-display:block}"
        return UserFont(family: family, css: css)
    }

    static func addGoogle(_ family: String) async throws -> UserFont {
        // spaces become "+", and everything else that means something in a query (& + # %, accents, Arabic) is escaped
        var allowed = CharacterSet.urlQueryAllowed
        allowed.remove(charactersIn: "&+#=%")
        let q = (family.trimmingCharacters(in: .whitespaces).addingPercentEncoding(withAllowedCharacters: allowed) ?? "")
            .replacingOccurrences(of: "%20", with: "+")
        guard !q.isEmpty, let u = URL(string: "https://fonts.googleapis.com/css2?family=\(q):wght@400;700&display=swap") else { throw Failure(errorDescription: "اسم غير صالح") }
        let (d, code) = try await getData(u)
        guard code == 200, var css = String(data: d, encoding: .utf8), css.contains("@font-face") else {
            throw Failure(errorDescription: "ما لقيت خط اسمه «\(family)» في Google Fonts")
        }
        let pattern = try NSRegularExpression(pattern: #"url\((https://fonts\.gstatic\.com/[^)]+)\)"#)
        let found = pattern.matches(in: css, range: NSRange(css.startIndex..., in: css)).compactMap { Range($0.range(at: 1), in: css).map { String(css[$0]) } }
        for remote in Set(found) {
            guard let ru = URL(string: remote) else { continue }
            let (fd, fc) = try await getData(ru)
            guard fc == 200 else { continue }
            let name = UUID().uuidString.prefix(8) + "." + (ru.pathExtension.isEmpty ? "woff2" : ru.pathExtension)
            try fd.write(to: dir.appendingPathComponent(String(name)), options: .atomic)
            css = css.replacingOccurrences(of: remote, with: "/userfonts/" + name)
        }
        return UserFont(family: family, css: css)
    }
}

// MARK: - search in the novel's saved chapters

struct SearchHit: Identifiable {
    let id = UUID()
    let chapter: Int
    /// its paragraph in the chapter, and which place in that paragraph (the page marks the same one: JR.find)
    let para: Int
    let nth: Int
    let before: String
    let match: String
    let after: String
}

/// The words of a novel, as they are read: an alef with or without its hamza, a word with its marks, and the names the
/// replacement rules changed are found by what the page shows. (It looked for the exact letters in the site's text:
/// «إميليا» found nothing in a novel that writes «اميليا», and a name changed by a rule was found only by its old one.)
enum TextSearch {
    /// Letters as the search compares them, one for one, each with its place in the text. reader.js `fold1` is the same.
    static func fold(_ s: String) -> (text: [UInt16], at: [Int]) {
        var out: [UInt16] = [], at: [Int] = [], i = 0
        out.reserveCapacity(s.utf16.count)
        at.reserveCapacity(s.utf16.count)
        for c in s.utf16 {
            if let f = fold1(c) { out.append(f); at.append(i) }
            i += 1
        }
        return (out, at)
    }

    @inline(__always) private static func fold1(_ c: UInt16) -> UInt16? {
        if c < 0x80 { return c >= 0x41 && c <= 0x5A ? c + 0x20 : c }
        switch c {
        case 0x064B...0x065F, 0x0670, 0x0640, 0x200C, 0x200D, 0xFE0E: return nil
        case 0x0660...0x0669: return c - 0x0660 + 0x30
        case 0x0622, 0x0623, 0x0625, 0x0671: return 0x0627
        case 0x0649, 0x0626: return 0x064A
        case 0x0629: return 0x0647
        case 0x0624: return 0x0648
        case 0x2018, 0x2019: return 0x27
        case 0x201C, 0x201D: return 0x22
        case 0x00A0: return 0x20
        default: return c
        }
    }

    /// where `q` is in `t`, from `from`; -1 when it is not
    static func index(of q: [UInt16], in t: [UInt16], from: Int = 0) -> Int {
        let n = q.count, last = t.count - n
        guard n > 0, from <= last else { return -1 }
        return t.withUnsafeBufferPointer { tb in
            q.withUnsafeBufferPointer { qb in
                let a = qb[0]
                var i = from
                while i <= last {
                    if tb[i] == a {
                        var k = 1
                        while k < n && tb[i + k] == qb[k] { k += 1 }
                        if k == n { return i }
                    }
                    i += 1
                }
                return -1
            }
        }
    }

    /// What to look for in the site's own text for what was typed: the words themselves, and where a rule writes them,
    /// the word that rule changes (through two rules, one after the other, too).
    static func needles(_ q: String, rules: [ReplaceRule]) -> [[UInt16]] {
        func clean(_ s: String) -> [UInt16] { fold(s.trimmingCharacters(in: .whitespacesAndNewlines)).text }
        let pairs = rules.filter(\.on).flatMap(\.pairs).map { (from: clean($0.0), to: clean($0.1)) }.filter { !$0.from.isEmpty && !$0.to.isEmpty }
        var out = [clean(q)], k = 0
        while k < out.count && out.count < 40 {
            let w = out[k]
            k += 1
            for p in pairs {
                var n: [UInt16]?
                let i = index(of: p.to, in: w)
                if i >= 0 { n = Array(w[..<i]) + p.from + Array(w[(i + p.to.count)...]) } else if index(of: w, in: p.to) >= 0 { n = p.from }
                if let n = n, !out.contains(n) { out.append(n) }
            }
        }
        return out.filter { !$0.isEmpty }
    }

    /// The places of `q` in one paragraph.
    static func hits(_ q: [UInt16], in p: String, chapter: Int, para: Int) -> [SearchHit] {
        let f = fold(p), ns = p as NSString
        var out: [SearchHit] = [], i = index(of: q, in: f.text)
        while i >= 0 {
            let a = f.at[i], end = i + q.count
            // to the next letter kept: the last letter's own marks go with it
            let b = end < f.at.count ? f.at[end] : ns.length
            let m = ns.rangeOfComposedCharacterSequences(for: NSRange(location: a, length: b - a))
            var s0 = max(0, m.location - 40), e0 = min(ns.length, NSMaxRange(m) + 60)
            // cut between words
            if s0 > 0 { let sp = ns.range(of: " ", options: [], range: NSRange(location: s0, length: m.location - s0)); if sp.location != NSNotFound { s0 = NSMaxRange(sp) } }
            if e0 < ns.length {
                let sp = ns.range(of: " ", options: .backwards, range: NSRange(location: NSMaxRange(m), length: e0 - NSMaxRange(m)))
                if sp.location != NSNotFound, sp.location > NSMaxRange(m) { e0 = sp.location }
            }
            // (asked about nothing, it answers with the letter there: a result at a line's start began with its first letter twice)
            let none = NSRange(location: 0, length: 0)
            let pre = m.location > s0 ? ns.rangeOfComposedCharacterSequences(for: NSRange(location: s0, length: m.location - s0)) : none
            let post = e0 > NSMaxRange(m) ? ns.rangeOfComposedCharacterSequences(for: NSRange(location: NSMaxRange(m), length: e0 - NSMaxRange(m))) : none
            out.append(SearchHit(chapter: chapter, para: para, nth: out.count,
                                 before: (s0 > 0 ? "…" : "") + (pre.length > 0 ? ns.substring(with: pre) : ""),
                                 match: ns.substring(with: m),
                                 after: (post.length > 0 ? ns.substring(with: post) : "") + (e0 < ns.length ? "…" : "")))
            i = index(of: q, in: f.text, from: end)
        }
        return out
    }

    /// Goes through the novel's saved chapters in order, giving what it finds as it finds it (a novel of 2,000 chapters is
    /// tens of megabytes); `found` answers whether to go on.
    static func run(novel: Int, query: String, found: ([SearchHit]) async -> Bool) async {
        let q = fold(query.trimmingCharacters(in: .whitespacesAndNewlines)).text
        guard !q.isEmpty else { return }
        let look = needles(query, rules: Replacer.rules(String(novel)) + Replacer.rules("all"))
        var from = -1
        // read in Jalees's translation: the words on the page are the translation's
        let tr = Translation.on(novel)
        let sql = "SELECT t.chapter AS ch, c.idx AS idx, " + (tr ? "COALESCE(j.paras, t.paras)" : "t.paras") + " AS paras FROM texts t JOIN chapters c ON c.id = t.chapter"
            + (tr ? " LEFT JOIN translations j ON j.chapter = t.chapter" : "") + " WHERE c.novel = ? AND c.idx > ? ORDER BY c.idx LIMIT 80"
        while true {
            let rows = DB.shared.query(sql, [novel, from])
            guard let last = rows.last else { return }
            from = last.int("idx")
            var out: [SearchHit] = []
            for r in rows {
                let raw = r.str("paras")
                // the JSON as it is: a quote inside it is written \" (and a slash may be \/)
                let f = fold(raw.contains("\\") ? raw.replacingOccurrences(of: "\\", with: "") : raw).text
                guard look.contains(where: { index(of: $0, in: f) >= 0 }), let d = raw.data(using: .utf8),
                      let stored = try? JSONSerialization.jsonObject(with: d) as? [String] else { continue }
                let paras = Replacer.apply(ChapterText.readable(stored), novel: novel)
                for (i, p) in paras.enumerated() where !p.hasPrefix("\u{FFFC}") { out += hits(q, in: p, chapter: r.int("ch"), para: i) }
            }
            if !(await found(out)) { return }
        }
    }
}
