import UIKit
import UniformTypeIdentifiers

/// EPUB books read from where they are (Files, iCloud on the phone, the «جليس» folder): the app keeps only a
/// bookmark to the file, never a second copy. Each book becomes a "novel" with source «epub», so the same reader,
/// highlights, notebook and sessions work for it; its sections are the chapters.
enum EpubStore {
    struct Failure: LocalizedError {
        let errorDescription: String?
    }

    /// Open archives, kept while the app runs (reading a section or a picture needs no reopening).
    private struct Opened {
        let zip: ZipFile
        let url: URL
        let date: Date?
        let size: Int
    }
    private static var open: [String: Opened] = [:]
    private static let lock = NSLock()

    /// A path inside the book, from a folder and a link (handles "../" and percent escapes).
    static func normPath(_ base: String, _ href: String) -> String {
        let h = (href.components(separatedBy: "#").first ?? href).removingPercentEncoding ?? href
        let joined = base.isEmpty ? h : (base as NSString).appendingPathComponent(h)
        return (joined as NSString).standardizingPath.trimmingCharacters(in: CharacterSet(charactersIn: "/"))
    }

    // MARK: the file, kept where it is

    private static func key(_ id: String) -> String { "epub." + id }

    static func fileURL(_ id: String) throws -> URL {
        guard let s = DB.shared.get(key(id)), let d = Data(base64Encoded: s) else { throw Failure(errorDescription: "ما لقيت مكان الملف") }
        var stale = false
        let u = try URL(resolvingBookmarkData: d, options: [], relativeTo: nil, bookmarkDataIsStale: &stale)
        if stale, let fresh = try? u.bookmarkData() { DB.shared.set(key(id), fresh.base64EncodedString()) }
        return u
    }

    static func zip(_ id: String) throws -> ZipFile {
        lock.lock(); defer { lock.unlock() }
        // the book's file lives outside the app (Files, iCloud), so it can be replaced or evicted while the app
        // runs: the kept archive is dropped when the file's date or size is no longer what it was
        if let o = open[id] {
            let scoped = o.url.startAccessingSecurityScopedResource()
            let now = ZipFile.signature(o.url)
            if scoped { o.url.stopAccessingSecurityScopedResource() }
            if now.date == o.date, now.size == o.size { return o.zip }
            open[id] = nil
        }
        let u = try fileURL(id)
        let scoped = u.startAccessingSecurityScopedResource()
        defer { if scoped { u.stopAccessingSecurityScopedResource() } }
        let sig = ZipFile.signature(u)
        let z = try ZipFile(url: u)
        open[id] = Opened(zip: z, url: u, date: sig.date, size: sig.size)
        return z
    }

    static func id(of novel: Novel) -> String {
        novel.url.hasPrefix("epub:") ? String(novel.url.dropFirst(5)) : novel.url
    }

    // MARK: adding a book

    struct Added {
        let novel: Novel
        let cover: Data?
    }

    /// What is read from a book's file before it is added.
    private struct Prepared {
        let mark: String
        let title: String, author: String, summary: String
        let planned: [Planned]
        let cover: Data?
    }

    /// The reading of the file, away from the screen: a book of a thousand chapters is opened a thousand times over to plan
    /// them, and one still in iCloud comes down first.
    private static func prepare(_ url: URL) throws -> Prepared {
        let mark = try url.bookmarkData()
        let z = try ZipFile(url: url)
        let opfPath = try rootFile(z)
        let opf = try OPF(data: z.read(opfPath))
        let base = (opfPath as NSString).deletingLastPathComponent
        // no readable sections: a book that opens to nothing is not made
        guard !opf.spine.isEmpty else { throw Failure(errorDescription: "ما لقيت فصول تنقرأ في هذا الملف") }
        return Prepared(mark: mark.base64EncodedString(), title: opf.title.isEmpty ? url.deletingPathExtension().lastPathComponent : opf.title, author: opf.author,
                        summary: opf.summary, planned: plan(z, opf, base: base), cover: opf.coverHref.flatMap { try? z.read(normPath(base, $0)) })
    }

    /// Reads the book's table of contents and makes it a novel whose chapters are the book's sections.
    @MainActor
    static func add(_ url: URL) async throws -> Added {
        let scoped = url.startAccessingSecurityScopedResource()
        defer { if scoped { url.stopAccessingSecurityScopedResource() } }
        // the same file (name and size) added before: that book opens, no second copy of it
        let sig = ZipFile.signature(url)
        let sameKey = "epubsame." + url.lastPathComponent + "|" + String(sig.size)
        if let s = DB.shared.get(sameKey), let old = Int(s), let novel = Novels.shared.novel(old) {
            // (its file had moved: this is where it is now)
            if (try? zip(id(of: novel))) == nil, let m = try? url.bookmarkData() { DB.shared.set(key(id(of: novel)), m.base64EncodedString()) }
            upgrade(old)   // a book added by an older version gets the sections of its table of contents now
            return Added(novel: Novels.shared.novel(old) ?? novel, cover: nil)
        }
        let p = try await Task.detached(priority: .userInitiated) { try prepare(url) }.value
        let planned = p.planned
        // a book here whose file was lost (moved, or this library came from another phone): it is found again
        for n in Novels.shared.list where n.source == "epub" && n.title == p.title && n.total == planned.count {
            let lost = id(of: n)
            if await Task.detached(operation: { (try? zip(lost)) == nil }).value {
                DB.shared.set(key(lost), p.mark)
                DB.shared.set(sameKey, String(n.id))
                return Added(novel: n, cover: nil)
            }
        }
        let id = UUID().uuidString
        DB.shared.set(key(id), p.mark)
        let db = DB.shared
        var novelID = 0
        var n = 0
        db.transaction {
            novelID = Int(db.run("INSERT INTO novels(source,url,title,author,summary,status,total,added,updated) VALUES('epub',?,?,?,?,?,?,?,?)",
                                 ["epub:" + id, p.title, p.author,
                                  p.summary, "مكتملة", planned.count, Date().timeIntervalSince1970, Date().timeIntervalSince1970]))
            for c in planned {
                db.run("INSERT OR IGNORE INTO chapters(novel,idx,num,title,url) VALUES(?,?,?,?,?)", [novelID, n, "", c.title.isEmpty ? "القسم \(n + 1)" : c.title, "epub:" + id + "/" + c.spec.encoded])
                n += 1
            }
            db.run("INSERT OR REPLACE INTO kv(k,v) VALUES(?,?)", [structKey(novelID), structVersion])
        }
        Novels.shared.reload()
        guard let novel = Novels.shared.novel(novelID) else { throw Failure(errorDescription: "ما انحفظ الكتاب") }
        DB.shared.set(sameKey, String(novelID))
        return Added(novel: novel, cover: p.cover)
    }

    private static func rootFile(_ z: ZipFile) throws -> String {
        let d = try z.read("META-INF/container.xml")
        let s = String(decoding: d, as: UTF8.self)
        guard let r = s.range(of: #"full-path\s*=\s*"([^"]+)""#, options: .regularExpression) else { throw Failure(errorDescription: "الملف ما هو EPUB") }
        return String(s[r]).components(separatedBy: "\"")[1]
    }

    // MARK: reading

    /// A section's words without its markup, for looking up a name.
    static func rawText(url: String) throws -> String {
        let rest = url.dropFirst(5)
        guard let slash = rest.firstIndex(of: "/") else { return "" }
        let id = String(rest[..<slash]), spec = EpubSpec(String(rest[rest.index(after: slash)...]))
        var out = ""
        for path in spec.files {
            let html = String(decoding: try zip(id).read(path), as: UTF8.self)
            out += html.replacingOccurrences(of: "<[^>]+>", with: " ", options: .regularExpression) + " "
        }
        return out
    }

    /// A chapter as paragraphs (pictures become their own paragraphs, drawn by the reader). A chapter can be several
    /// files of the book, or a part of one (from a fragment, up to the next chapter's); their paragraphs follow each
    /// other and the notes of each file are renumbered so the k-th mark of the chapter is still notes["k"].
    @MainActor
    static func text(_ ch: ChapterRow) async throws -> ChapterText {
        let rest = ch.url.dropFirst(5)
        guard let slash = rest.firstIndex(of: "/") else { throw Failure(errorDescription: "عنوان قسم غير صالح") }
        let id = String(rest[..<slash])
        let spec = EpubSpec(String(rest[rest.index(after: slash)...]))
        let z = try zip(id)
        var all: [String] = []
        var breaks: [Int] = []
        var notes: [String: String] = [:]
        var title = ""
        // the book's look of each paragraph (2.5.1): {"p": {"index": {z, a, b, i}}, "t": the title's look or null}
        var lookP: [String: Any] = [:]
        var lookT: Any = NSNull()
        // 2.7: the book's own font for its text, and the font files inside it
        var lookF = "", fonts: [[String: Any]] = []
        var looked = false
        for (i, path) in spec.files.enumerated() {
            guard let data = try? z.read(path) else {
                if i == 0 { throw Failure(errorDescription: "ما انفتح القسم من الكتاب") }
                continue
            }
            let html = String(decoding: data, as: UTF8.self)
            var url = "wirdapp://app/epub/" + id + "/" + (path.addingPercentEncoding(withAllowedCharacters: .urlPathAllowed) ?? path)
            var frag: [String] = []
            let enc = CharacterSet.alphanumerics.union(CharacterSet(charactersIn: "-_."))
            if i == 0, let f = spec.from { frag.append("jfrom=" + (f.addingPercentEncoding(withAllowedCharacters: enc) ?? f)) }
            if i == spec.files.count - 1, let t = spec.to { frag.append("jto=" + (t.addingPercentEncoding(withAllowedCharacters: enc) ?? t)) }
            if !frag.isEmpty { url += "#" + frag.joined(separator: "&") }
            let (t, paras, look, lines) = try await paragraphsWithLook(html: html, url: url) { file in
                // file: wirdapp://app/epub/<id>/<path inside the book>
                guard let u = URL(string: file) else { return nil }
                let parts = u.path.split(separator: "/", omittingEmptySubsequences: true).map(String.init)
                guard parts.count >= 3 else { return nil }
                guard let data = try? z.read(parts[2...].joined(separator: "/")) else { return nil }
                return String(decoding: data, as: UTF8.self)
            }
            if i == 0 { title = t }
            if let lk = look {
                looked = true
                if i == 0, let tt = lk["t"], !(tt is NSNull) { lookT = tt }
                if lookF.isEmpty { lookF = (lk["f"] as? String) ?? "" }
                for f in (lk["fonts"] as? [[String: Any]]) ?? [] where !fonts.contains(where: { ($0["u"] as? String) == (f["u"] as? String) && ($0["w"] as? String) == (f["w"] as? String) }) { fonts.append(f) }
                for (k, v) in (lk["p"] as? [String: Any]) ?? [:] { if let n = Int(k) { lookP[String(n + all.count)] = v } }
            }
            var ps = paras
            if let last = ps.last, last.hasPrefix(notesPrefix) {
                ps.removeLast()
                if let d = String(last.dropFirst(notesPrefix.count)).data(using: .utf8),
                   let o = try? JSONSerialization.jsonObject(with: d) as? [String: String] {
                    let before = all.reduce(0) { $0 + $1.components(separatedBy: noteMark).count - 1 }
                    for (k, v) in o { if let n = Int(k) { notes[String(n + before)] = v } }
                }
            }
            breaks += lines.map { $0 + all.count }
            all += ps
        }
        // the look rides with the notes (a reserved key): the reader page takes it off before the notes are used
        if looked, let d = try? JSONSerialization.data(withJSONObject: ["p": lookP, "t": lookT, "f": lookF, "fonts": fonts, "v": lookVersion]), let s = String(data: d, encoding: .utf8) {
            notes[lookKey] = s
        }
        if !notes.isEmpty, let data = try? JSONSerialization.data(withJSONObject: notes), let json = String(data: data, encoding: .utf8) {
            all.append(notesPrefix + json)
        }
        return ChapterText(title: title, paras: all.isEmpty ? [" "] : all, removed: 0, breaks: breaks)
    }

    // MARK: footnotes

    /// A footnote's reference stays in a paragraph as this one character; the k-th one of the section is notes["k"].
    static let noteMark = "\u{E000}"
    /// The section's notes follow its paragraphs as one last paragraph: this prefix, then a JSON object {"1": "text"}
    /// (the reader page takes it off and shows the notes in a small window).
    static let notesPrefix = "\u{FFFC}notes:"
    /// The notes' reserved key for the section's look (2.5.1)
    static let lookKey = "_look"

    /// A kept section that already has the book's look (one kept before 2.5.1 is read again from its book).
    static func hasLook(_ t: ChapterText) -> Bool {
        guard let last = t.paras.last, last.hasPrefix(notesPrefix) else { return false }
        guard let d = last.dropFirst(notesPrefix.count).data(using: .utf8), let o = (try? JSONSerialization.jsonObject(with: d)) as? [String: Any],
              let l = (o[lookKey] as? String)?.data(using: .utf8), let k = (try? JSONSerialization.jsonObject(with: l)) as? [String: Any] else { return false }
        return ((k["v"] as? NSNumber)?.intValue ?? 1) >= lookVersion
    }
    /// 2: with the book's own fonts and colours (2.7); a section kept with less is read again from its book, once
    static let lookVersion = 2

    /// A section's title and paragraphs (reference marks in the text, notes as the last paragraph). `file` gives the
    /// XHTML of another file of the book (an absolute wirdapp://app/epub/<id>/<path> address) for notes kept there.
    @MainActor
    static func paragraphs(html: String, url: String, file: (String) -> String?) async throws -> (String, [String]) {
        let (t, p, _, _) = try await paragraphsWithLook(html: html, url: url, file: file)
        return (t, p)
    }

    /// The same, with the book's look of each paragraph when the page could be drawn with the book's stylesheets.
    @MainActor
    static func paragraphsWithLook(html: String, url: String, file: (String) -> String?) async throws -> (String, [String], [String: Any]?, [Int]) {
        let drawn = try? await SourceEngine.shared.runRendered("epub", "chapter", html: html, url: url) as? [String: Any]
        let parsed: [String: Any]?
        if let dd = drawn, dd["paras"] != nil { parsed = dd } else { parsed = try await SourceEngine.shared.run("epub", "chapter", html: html, url: url) as? [String: Any] }
        guard let d = parsed else { throw NovelError.parse("epub") }
        var paras = (d["paras"] as? [String]) ?? []
        var notes: [String: String] = [:]
        if let n = d["notes"] as? [String: Any] {
            for (k, v) in n { if let s = v as? String, !s.isEmpty { notes[k] = s } }
        }
        // notes kept in other files: each file is opened once and asked for all its ids
        if let refs = d["refs"] as? [[String: Any]], !refs.isEmpty, let base = URL(string: url) {
            let allowed = CharacterSet(charactersIn: "%#").union(.urlPathAllowed)
            var byFile: [String: [(k: String, id: String)]] = [:]
            var order: [String] = []
            for r in refs {
                guard let kn = r["k"] as? NSNumber, let href = r["href"] as? String,
                      let enc = href.addingPercentEncoding(withAllowedCharacters: allowed),
                      let u = URL(string: enc, relativeTo: base)?.absoluteURL,
                      var c = URLComponents(url: u, resolvingAgainstBaseURL: true) else { continue }
                let id = c.fragment ?? ""
                c.fragment = nil
                guard !id.isEmpty, let key = c.url?.absoluteString else { continue }
                if byFile[key] == nil { order.append(key) }
                byFile[key, default: []].append((kn.stringValue, id))
            }
            for key in order {
                guard let items = byFile[key], let other = file(key) else { continue }
                let ids = Array(Set(items.map { $0.id }))
                let list = ids.joined(separator: ",").addingPercentEncoding(withAllowedCharacters: CharacterSet.alphanumerics.union(CharacterSet(charactersIn: "-_.,"))) ?? ""
                guard let r = try? await SourceEngine.shared.run("epub", "notes", html: other, url: key + "#" + list) as? [String: Any],
                      let found = r["notes"] as? [String: Any] else { continue }
                for it in items { if let s = found[it.id] as? String, !s.isEmpty { notes[it.k] = s } }
            }
        }
        if !notes.isEmpty, let data = try? JSONSerialization.data(withJSONObject: notes), let json = String(data: data, encoding: .utf8) {
            paras.append(notesPrefix + json)
        }
        return ((d["title"] as? String) ?? "", paras, d["look"] as? [String: Any], (d["breaks"] as? [Int]) ?? [])
    }

    /// A picture or other file from inside a book, for the reader page (wirdapp://app/epub/<id>/<path>).
    static func resource(_ id: String, _ path: String) -> Data? {
        guard let z = try? zip(id) else { return nil }
        return try? z.read(path)
    }

    // MARK: choosing a file

    private static var picker: PickerDelegate?

    @MainActor
    static func pick(from vc: UIViewController, done: @escaping (URL?) -> Void) {
        let p = UIDocumentPickerViewController(forOpeningContentTypes: [UTType(filenameExtension: "epub") ?? .data], asCopy: false)
        let d = PickerDelegate(done: done)
        picker = d
        p.delegate = d
        p.allowsMultipleSelection = false
        vc.present(p, animated: true)
    }

    private final class PickerDelegate: NSObject, UIDocumentPickerDelegate {
        let done: (URL?) -> Void
        init(done: @escaping (URL?) -> Void) { self.done = done }
        func documentPicker(_ controller: UIDocumentPickerViewController, didPickDocumentsAt urls: [URL]) { done(urls.first) }
        func documentPickerWasCancelled(_ controller: UIDocumentPickerViewController) { done(nil) }
    }
}

/// The package file: title, author, cover, reading order, and where the table of contents is.
private final class OPF: NSObject, XMLParserDelegate {
    var title = ""
    var author = ""
    var summary = ""
    var spine: [String] = []
    var navHref: String?
    var ncxHref: String?
    var coverHref: String?
    private var manifest: [String: (href: String, type: String, props: String)] = [:]
    private var spineIDs: [String] = []
    private var coverID: String?
    private var tocID: String?
    private var current = ""
    private var buffer = ""

    init(data: Data) throws {
        super.init()
        let p = XMLParser(data: data)
        p.delegate = self
        p.shouldProcessNamespaces = false
        guard p.parse() || !manifest.isEmpty else { throw EpubStore.Failure(errorDescription: "ما قدرت أقرأ فهرس الكتاب") }
        spine = spineIDs.compactMap { manifest[$0]?.href }
        if let t = tocID { ncxHref = manifest[t]?.href }
        if ncxHref == nil { ncxHref = manifest.values.first { $0.type == "application/x-dtbncx+xml" }?.href }
        navHref = manifest.values.first { $0.props.contains("nav") }?.href
        coverHref = manifest.values.first { $0.props.contains("cover-image") }?.href ?? coverID.flatMap { manifest[$0]?.href }
    }

    private func local(_ n: String) -> String { n.components(separatedBy: ":").last ?? n }

    func parser(_ parser: XMLParser, didStartElement name: String, namespaceURI: String?, qualifiedName: String?, attributes a: [String: String]) {
        let n = local(name)
        current = n
        buffer = ""
        switch n {
        case "item":
            if let id = a["id"], let href = a["href"] { manifest[id] = (href.removingPercentEncoding ?? href, a["media-type"] ?? "", a["properties"] ?? "") }
        case "itemref":
            if let id = a["idref"], a["linear"] != "no" { spineIDs.append(id) }
        case "spine":
            tocID = a["toc"]
        case "meta":
            if a["name"] == "cover" { coverID = a["content"] }
        default:
            break
        }
    }

    func parser(_ parser: XMLParser, foundCharacters string: String) { buffer += string }

    func parser(_ parser: XMLParser, didEndElement name: String, namespaceURI: String?, qualifiedName: String?) {
        let t = buffer.trimmingCharacters(in: .whitespacesAndNewlines)
        switch local(name) {
        case "title": if title.isEmpty { title = t }
        case "creator": if author.isEmpty { author = t }
        case "description": if summary.isEmpty { summary = t.replacingOccurrences(of: #"<[^>]+>"#, with: "", options: .regularExpression) }
        default: break
        }
        buffer = ""
    }
}


// MARK: - chapters from the table of contents

/// Where a chapter lives in the book: one or more files of the reading order, from a fragment (an element id) in the
/// first file and up to, not including, a fragment in the last file. A bare path is the old one-file-one-section form,
/// so books added by older versions keep working.
struct EpubSpec: Equatable {
    var files: [String]
    var from: String?
    var to: String?

    private static let fileSep: Character = "\u{1F}", fromSep: Character = "\u{1D}", toSep: Character = "\u{1E}"

    init(files: [String], from: String? = nil, to: String? = nil) { self.files = files; self.from = from; self.to = to }

    init(_ s: String) {
        let a = s.split(separator: Self.toSep, maxSplits: 1, omittingEmptySubsequences: false)
        let b = (a.first ?? "").split(separator: Self.fromSep, maxSplits: 1, omittingEmptySubsequences: false)
        files = (b.first ?? "").split(separator: Self.fileSep).map(String.init)
        from = b.count > 1 && !b[1].isEmpty ? String(b[1]) : nil
        to = a.count > 1 && !a[1].isEmpty ? String(a[1]) : nil
    }

    var encoded: String {
        files.joined(separator: String(Self.fileSep)) + (from.map { String(Self.fromSep) + $0 } ?? "") + (to.map { String(Self.toSep) + $0 } ?? "")
    }
}

/// One line of the book's table of contents: a file of the reading order, maybe an element in it, and its title.
struct EpubTocEntry: Equatable {
    let path: String
    let frag: String?
    let title: String
}

enum EpubTOC {
    private static func clean(_ s: String) -> String {
        var t = s.replacingOccurrences(of: #"<[^>]+>"#, with: "", options: .regularExpression)
        for (a, b) in [("&amp;", "&"), ("&lt;", "<"), ("&gt;", ">"), ("&quot;", "\""), ("&apos;", "'"), ("&#39;", "'"), ("&nbsp;", " ")] { t = t.replacingOccurrences(of: a, with: b) }
        return t.replacingOccurrences(of: #"\s+"#, with: " ", options: .regularExpression).trimmingCharacters(in: .whitespacesAndNewlines)
    }

    private static func split(_ href: String, base: String) -> (String, String?)? {
        let path = EpubStore.normPath(base, href)
        guard !path.isEmpty, !href.hasPrefix("#") else { return nil }
        var frag: String?
        if let h = href.firstIndex(of: "#") {
            let f = String(href[href.index(after: h)...])
            if !f.isEmpty { frag = f.removingPercentEncoding ?? f }
        }
        return (path, frag)
    }

    /// EPUB 3: the links of the `<nav epub:type="toc">`, in order (the page list and landmarks are not chapters).
    static func fromNav(_ d: Data, base: String) -> [EpubTocEntry] {
        let s = String(decoding: d, as: UTF8.self)
        let opts: NSRegularExpression.Options = [.dotMatchesLineSeparators, .caseInsensitive]
        guard let navRe = try? NSRegularExpression(pattern: #"<nav\b([^>]*)>(.*?)</nav>"#, options: opts),
              let aRe = try? NSRegularExpression(pattern: #"<a\b[^>]*?href\s*=\s*["']([^"']*)["'][^>]*>(.*?)</a>"#, options: opts) else { return [] }
        let ns = s as NSString
        let navs = navRe.matches(in: s, range: NSRange(location: 0, length: ns.length))
        let pick = navs.first { ns.substring(with: $0.range(at: 1)).range(of: #"toc"#, options: .caseInsensitive) != nil }
            ?? navs.first { ns.substring(with: $0.range(at: 1)).range(of: "landmarks|page-list", options: [.regularExpression, .caseInsensitive]) == nil }
        guard let nav = pick else { return [] }
        let body = ns.substring(with: nav.range(at: 2)) as NSString
        var out: [EpubTocEntry] = []
        for m in aRe.matches(in: body as String, range: NSRange(location: 0, length: body.length)) {
            guard let (p, f) = split(body.substring(with: m.range(at: 1)), base: base) else { continue }
            out.append(EpubTocEntry(path: p, frag: f, title: clean(body.substring(with: m.range(at: 2)))))
        }
        return out
    }

    /// EPUB 2: the NCX's points, in reading order (a point's own link comes before its children's).
    static func fromNCX(_ d: Data, base: String) -> [EpubTocEntry] {
        let s = String(decoding: d, as: UTF8.self)
        guard let re = try? NSRegularExpression(pattern: #"<navLabel>\s*<text>(.*?)</text>\s*</navLabel>\s*<content[^>]*src\s*=\s*["']([^"']*)["']"#, options: [.dotMatchesLineSeparators, .caseInsensitive]) else { return [] }
        let ns = s as NSString
        var out: [EpubTocEntry] = []
        for m in re.matches(in: s, range: NSRange(location: 0, length: ns.length)) {
            guard let (p, f) = split(ns.substring(with: m.range(at: 2)), base: base) else { continue }
            out.append(EpubTocEntry(path: p, frag: f, title: clean(ns.substring(with: m.range(at: 1)))))
        }
        return out
    }
}

extension EpubStore {
    /// A chapter and its name; an empty name is given «القسم n» by the caller.
    struct Planned: Equatable {
        var spec: EpubSpec
        var title: String
    }

    /// Chapters from the table of contents. Each entry starts a chapter; the files between two entries belong to the
    /// first (many books cut one chapter into several files); an entry pointing into the middle of a file (#id) splits
    /// it there; files before the first entry (cover, title page) are one chapter «البداية». A chapter with no words
    /// and no pictures joins the next one. Without a usable table of contents the files are grouped until each
    /// chapter has some 2,500 letters, instead of one tiny section per file.
    /// `size(path)` is how much a file holds (letters, plus a share for each picture).
    static func plan(spine: [String], toc: [EpubTocEntry], size: (String) -> Int) -> [Planned] {
        guard !spine.isEmpty else { return [] }
        var index: [String: Int] = [:]
        for (i, p) in spine.enumerated() where index[p] == nil { index[p] = i }
        var entries: [(si: Int, frag: String?, title: String)] = []
        for e in toc {
            guard let si = index[e.path] else { continue }
            if let l = entries.last {
                if si < l.si { continue }
                if si == l.si && (e.frag == nil || e.frag == l.frag) { continue }
            }
            entries.append((si, e.frag, e.title))
        }
        guard !entries.isEmpty else {
            var out: [Planned] = []
            var files: [String] = [], have = 0
            for p in spine {
                files.append(p); have += size(p)
                if have >= 2_500 { out.append(Planned(spec: EpubSpec(files: files), title: "")); files = []; have = 0 }
            }
            if !files.isEmpty {
                if have < 600, !out.isEmpty { out[out.count - 1].spec.files += files } else { out.append(Planned(spec: EpubSpec(files: files), title: "")) }
            }
            return out
        }
        var out: [Planned] = []
        let f0 = entries[0]
        if f0.si > 0 || f0.frag != nil {
            let files = Array(spine[0..<(f0.frag != nil ? f0.si + 1 : f0.si)])
            out.append(Planned(spec: EpubSpec(files: files, from: nil, to: f0.frag), title: "البداية"))
        }
        for (k, a) in entries.enumerated() {
            var files: [String]
            var to: String?
            if k + 1 < entries.count {
                let b = entries[k + 1]
                if b.si == a.si { files = [spine[a.si]]; to = b.frag }
                else if b.frag == nil { files = Array(spine[a.si..<b.si]) }
                else { files = Array(spine[a.si...b.si]); to = b.frag }
            } else { files = Array(spine[a.si...]) }
            out.append(Planned(spec: EpubSpec(files: files, from: a.frag, to: to), title: a.title))
        }
        // a chapter with nothing in it (a part's title page) joins the next one, which keeps its own name
        var k = out.count - 2
        while k >= 0 {
            let c = out[k]
            if c.spec.from == nil, c.spec.to == nil, out[k + 1].spec.from == nil, c.spec.files.reduce(0, { $0 + size($1) }) == 0 {
                out[k + 1].spec.files = c.spec.files + out[k + 1].spec.files
                out.remove(at: k)
            }
            k -= 1
        }
        return out
    }

    /// How much of a file is words and pictures, for `plan`.
    fileprivate static func weight(_ z: ZipFile, _ path: String) -> Int {
        guard let d = try? z.read(path) else { return 0 }
        return letters([UInt8](d))
    }

    /// The letters of a page after its `<body`, spaces as one, plus a share for pictures; read byte by byte (four regular
    /// expressions over every file made a long book's adding a matter of seconds).
    static func letters(_ b: [UInt8]) -> Int {
        let n = b.count
        /// whether the bytes at i spell this word (lowercase given)
        func at(_ i: Int, _ w: StaticString) -> Bool {
            let c = w.utf8CodeUnitCount
            guard i + c <= n else { return false }
            let p = w.utf8Start
            for k in 0..<c where (b[i + k] | 0x20) != (p[k] | 0x20) { return false }
            return true
        }
        /// a tag's name ends here (space, slash, > )
        func ends(_ i: Int) -> Bool { i >= n || b[i] <= 0x20 || b[i] == 0x2F || b[i] == 0x3E }
        var i = 0
        while i < n { if b[i] == 0x3C, at(i, "<body"), ends(i + 5) { break }; i += 1 }
        if i >= n { i = 0 }
        var count = 0, space = true, pics = false
        while i < n {
            let c = b[i]
            if c == 0x3C {
                if (at(i, "<img") && ends(i + 4)) || (at(i, "<image") && ends(i + 6)) || at(i, "<svg:image") { pics = true }
                let script = at(i, "<script") && ends(i + 7), style = at(i, "<style") && ends(i + 6)
                if script || style {
                    i += 1
                    while i < n, !(b[i] == 0x3C && (script ? at(i, "</script") : at(i, "</style"))) { i += 1 }
                }
                while i < n, b[i] != 0x3E { i += 1 }
                i += 1
                if !space { count += 1; space = true }
                continue
            }
            if c <= 0x20 { if !space { count += 1; space = true } }
            else if c & 0xC0 != 0x80 { count += 1; space = false }   // (one letter, however many bytes)
            i += 1
        }
        if space, count > 0 { count -= 1 }
        return count + (pics ? 200 : 0)
    }

    fileprivate static func plan(_ z: ZipFile, _ opf: OPF, base: String) -> [Planned] {
        func full(_ href: String) -> String { normPath(base, href) }
        let spine = opf.spine.map(full)
        var toc: [EpubTocEntry] = []
        if let nav = opf.navHref, let d = try? z.read(full(nav)) { toc = EpubTOC.fromNav(d, base: (full(nav) as NSString).deletingLastPathComponent) }
        if toc.isEmpty, let ncx = opf.ncxHref, let d = try? z.read(full(ncx)) { toc = EpubTOC.fromNCX(d, base: (full(ncx) as NSString).deletingLastPathComponent) }
        var sizes: [String: Int] = [:]
        return plan(spine: spine, toc: toc, size: { p in
            if let v = sizes[p] { return v }
            let v = weight(z, p); sizes[p] = v; return v
        })
    }

    // MARK: books added before the sections followed the table of contents

    static let structVersion = "2"
    static func structKey(_ novel: Int) -> String { "epubstruct." + String(novel) }

    /// Rebuilds the chapters of a book added by an older version (one section per file) from its table of contents.
    /// What is kept: a chapter whose address did not change, or that starts at the same file as an old one, keeps its
    /// row (so its place, read mark and anything tied to it stay); its saved text is dropped so it is read again. An old
    /// section that was merged into an earlier chapter is removed; if the reading position was in it, the position moves to
    /// the start of the chapter that now holds it (paragraph positions inside merged files cannot be mapped).
    /// Highlights made in a section that was merged into another are not carried over. Done once per book.
    @MainActor
    static func upgrade(_ novelID: Int) {
        let db = DB.shared
        guard db.get(structKey(novelID)) != structVersion, let novel = Novels.shared.novel(novelID), novel.source == "epub" else { return }
        let id = Self.id(of: novel)
        guard let z = try? zip(id), let opfPath = try? rootFile(z), let opf = try? OPF(data: z.read(opfPath)), !opf.spine.isEmpty else { return }
        let planned = plan(z, opf, base: (opfPath as NSString).deletingLastPathComponent)
        guard !planned.isEmpty else { return }
        let rows = db.query("SELECT id, url FROM chapters WHERE novel=? ORDER BY idx", [novelID])
        let urls = planned.map { "epub:" + id + "/" + $0.spec.encoded }
        if rows.map({ $0.str("url") }) == urls { db.set(structKey(novelID), structVersion); return }
        // each new chapter takes an old row: the same address first, else one that starts at the same file
        var taken = Set<Int>()
        var rowFor: [Int?] = Array(repeating: nil, count: planned.count)
        for (j, u) in urls.enumerated() { if let r = rows.first(where: { $0.str("url") == u && !taken.contains($0.int("id")) }) { rowFor[j] = r.int("id"); taken.insert(r.int("id")) } }
        for (j, c) in planned.enumerated() where rowFor[j] == nil {
            let first = c.spec.files.first ?? ""
            if let r = rows.first(where: { !taken.contains($0.int("id")) && EpubSpec($0.str("url").split(separator: "/", maxSplits: 1).dropFirst().first.map(String.init) ?? "").files.first == first }) {
                rowFor[j] = r.int("id"); taken.insert(r.int("id"))
            }
        }
        // where an old row's first file ended up, for the reading position
        var home: [Int: Int] = [:]   // old row id -> new chapter number
        for r in rows {
            let u = r.str("url")
            guard let slash = u.dropFirst(5).firstIndex(of: "/") else { continue }
            let path = EpubSpec(String(u[u.index(after: slash)...])).files.first ?? ""
            if let j = planned.lastIndex(where: { $0.spec.files.contains(path) }) { home[r.int("id")] = j }
        }
        db.transaction {
            // addresses are unique per novel: the rows that change go through a temporary one
            for j in planned.indices { if let rid = rowFor[j] { db.run("UPDATE chapters SET url=? WHERE id=?", ["tmp:" + String(rid), rid]) } }
            for r in rows where !taken.contains(r.int("id")) { db.run("DELETE FROM chapters WHERE id=?", [r.int("id")]) }
            var newIDs: [Int] = []
            for (j, c) in planned.enumerated() {
                let title = c.title.isEmpty ? "القسم \(j + 1)" : c.title
                if let rid = rowFor[j] {
                    let same = rows.first { $0.int("id") == rid }?.str("url") == urls[j]
                    db.run("UPDATE chapters SET idx=?, title=?, url=? WHERE id=?", [j, title, urls[j], rid])
                    if !same { db.run("DELETE FROM texts WHERE chapter=?", [rid]) }
                    newIDs.append(rid)
                } else {
                    let rid = Int(db.run("INSERT INTO chapters(novel,idx,num,title,url) VALUES(?,?,?,?,?)", [novelID, j, "", title, urls[j]]))
                    newIDs.append(rid)
                }
            }
            if !taken.contains(novel.curChapter), let j = home[novel.curChapter], newIDs.indices.contains(j) {
                db.run("UPDATE novels SET cur_chapter=?, cur_p=0, cur_o=0 WHERE id=?", [newIDs[j], novelID])
            }
            db.run("UPDATE novels SET total=? WHERE id=?", [planned.count, novelID])
            db.run("INSERT OR REPLACE INTO kv(k,v) VALUES(?,?)", [structKey(novelID), structVersion])
        }
        Novels.shared.reload()
    }

    /// Every book added before: called once when the library opens.
    @MainActor
    static func upgradeAll() {
        for n in Novels.shared.list where n.source == "epub" { upgrade(n.id) }
    }
}

/// An EPUB's parts: chapters when its contents call them so («الفصل 3 - …», «Chapter 3»), sections otherwise («كلمة المؤلف»,
/// «افتتاح الستارة», or untitled parts). 2.5.1: he reads EPUBs of both kinds; the book's edit page can change it.
enum EpubUnits {
    static func guess(_ titles: [String]) -> String {
        let named = titles.filter { !$0.isEmpty }
        guard !named.isEmpty else { return "sections" }
        let chapterLike = named.filter { t in
            t.range(of: #"^\s*(الفصل|فصل|chapter|ch\.?)\s*[0-9٠-٩]+"#, options: [.regularExpression, .caseInsensitive]) != nil
        }.count
        return chapterLike * 2 >= named.count ? "chapters" : "sections"
    }

    /// Books added before 2.5.1 were all «chapters»: each EPUB gets its guess once (a choice made on its page stays).
    @MainActor
    static func settleOnce() {
        guard DB.shared.get("epub.units.v1") == nil else { return }
        let lib = Library.shared
        for b in lib.state.books {
            guard let n = b.novel, n.isEpub else { continue }
            let units = guess(Novels.shared.chapters(n.novelID).map(\.title))
            if units != b.structure { lib.changeBook(b.id) { x in x.structure = units } }
        }
        DB.shared.set("epub.units.v1", "1")
    }
}

