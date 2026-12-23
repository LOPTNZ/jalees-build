import UIKit
import CryptoKit

/// The pictures a translator put in a chapter (2.7: «أظهرها»). sources.js brings them as the chapter's last paragraph,
/// «￼pics:[[i, address], …]»: before which paragraph each stands. They come down with the chapter and are kept, so they show
/// with no network too; the page asks for them through the app (wirdapp://app/pic/…), with the chapter as the one asking, as
/// the site expects.
enum ChapterPictures {
    static let prefix = "\u{FFFC}pics:"

    static func list(_ paras: [String]) -> [(at: Int, url: String)] {
        guard let last = paras.last, last.hasPrefix(prefix),
              let l = (try? JSONSerialization.jsonObject(with: Data(last.dropFirst(prefix.count).utf8))) as? [[Any]] else { return [] }
        return l.compactMap { p in
            guard p.count == 2, let i = (p[0] as? NSNumber)?.intValue, let u = p[1] as? String, u.hasPrefix("http") else { return nil }
            return (i, u)
        }
    }

    /// what the page is given: the same places, the addresses through the app
    static func forPage(_ paras: [String], chapter: String) -> [[Any]] {
        list(paras).map { [$0.at, address($0.url, chapter)] }
    }

    private static func b64(_ s: String) -> String {
        Data(s.utf8).base64EncodedString().replacingOccurrences(of: "+", with: "-").replacingOccurrences(of: "/", with: "_").replacingOccurrences(of: "=", with: "")
    }
    private static func plain(_ s: String) -> String? {
        var t = s.replacingOccurrences(of: "-", with: "+").replacingOccurrences(of: "_", with: "/")
        while t.count % 4 != 0 { t += "=" }
        return Data(base64Encoded: t).map { String(decoding: $0, as: UTF8.self) }
    }
    static func address(_ url: String, _ chapter: String) -> String { "wirdapp://app/pic/" + b64(url) + "/" + b64(chapter) }
    /// the picture and the chapter an address of the page's stands for
    static func read(_ path: String) -> (url: String, chapter: String)? {
        guard path.hasPrefix("/pic/") else { return nil }
        let p = path.dropFirst(5).split(separator: "/", omittingEmptySubsequences: false).map(String.init)
        guard p.count == 2, let u = plain(p[0]), u.hasPrefix("http"), let c = plain(p[1]) else { return nil }
        return (u, c)
    }

    // MARK: kept

    private static let dir: URL = {
        let d = FileManager.default.urls(for: .applicationSupportDirectory, in: .userDomainMask)[0].appendingPathComponent("Wird/pics", isDirectory: true)
        try? FileManager.default.createDirectory(at: d, withIntermediateDirectories: true)
        // they can come from the site again: not part of the phone's backup
        var u = d, v = URLResourceValues()
        v.isExcludedFromBackup = true
        try? u.setResourceValues(v)
        return d
    }()
    private static func file(_ url: String) -> URL {
        dir.appendingPathComponent(Insecure.SHA1.hash(data: Data(url.utf8)).map { String(format: "%02x", $0) }.joined())
    }
    static func kept(_ url: String) -> Data? { try? Data(contentsOf: file(url)) }

    /// The picture, from the phone or its site (at most 12 MB, and only a picture).
    static func data(_ url: String, chapter: String) async -> Data? {
        if let d = kept(url) { return d }
        guard let u = URL(string: url) else { return nil }
        var r = URLRequest(url: u, timeoutInterval: 30)
        r.setValue(chapter, forHTTPHeaderField: "Referer")
        r.setValue("image/avif,image/webp,image/*;q=0.8", forHTTPHeaderField: "Accept")
        guard let (d, resp) = try? await URLSession.shared.data(for: r), (resp as? HTTPURLResponse)?.statusCode == 200,
              d.count < 12_000_000, UIImage(data: d) != nil else { return nil }
        try? d.write(to: file(url), options: .atomic)
        return d
    }

    /// A chapter saved to be read with no network: its pictures too.
    static func save(_ paras: [String], chapter: String) {
        let l = list(paras).map(\.url)
        guard !l.isEmpty else { return }
        Task.detached(priority: .utility) { for u in l { _ = await data(u, chapter: chapter) } }
    }

    /// What they take, for «التخزين»; and all of them gone (they come again when a chapter is opened).
    static var bytes: Int {
        ((try? FileManager.default.contentsOfDirectory(at: dir, includingPropertiesForKeys: [.fileSizeKey])) ?? []).reduce(0) { $0 + ((try? $1.resourceValues(forKeys: [.fileSizeKey]).fileSize) ?? 0) }
    }
    static func clear() { for f in (try? FileManager.default.contentsOfDirectory(at: dir, includingPropertiesForKeys: nil)) ?? [] { try? FileManager.default.removeItem(at: f) } }
}
