import UIKit
import WebKit

/// Pages of a site asked for from inside a real web view, for the sites that keep refusing the app's own requests
/// even after the owner passed their check (the clearance can be tied to the browser's own network stack, not only to
/// the cookie and the User-Agent). The owner passed the check himself in SiteGate's sheet; this only reuses his session:
/// the same cookie store (WKWebsiteDataStore.default) and the same User-Agent (Fetcher.ua). It never solves or goes
/// around a check: when a page is still the check, the answer says so and Fetcher puts the sheet up again.
///
/// A request is a fetch() made from a page of the same site (its home page, loaded once), so it carries the cookies and
/// the browser's own TLS and headers, and the raw HTML comes back as it was sent. If the page it came from is on another
/// host (the site redirected), the address is opened as a page and its HTML read from the document.
@MainActor
final class WebFetcher: NSObject, WKNavigationDelegate {
    static let shared = WebFetcher()

    // MARK: which sites

    /// Sites asked for through the browser: a definition says `needsBrowser: true`, or the app's own request was still
    /// refused right after the check was passed (remembered, so the next pages go straight here).
    private static var learned: Set<String> = Set((DB.shared.get("webfetch.hosts") ?? "").split(separator: ",").map(String.init))
    private static var declared: Set<String> = []

    static func registrable(_ host: String) -> String {
        let parts = host.lowercased().split(separator: ".").map(String.init)
        if parts.count >= 3, parts[parts.count - 1].count == 2, ["co", "com", "org", "net", "gov", "edu", "ac"].contains(parts[parts.count - 2]) { return parts.suffix(3).joined(separator: ".") }
        return parts.suffix(2).joined(separator: ".")
    }

    static func wants(_ url: URL) -> Bool {
        guard let h = url.host else { return false }
        let r = registrable(h)
        return declared.contains(r) || learned.contains(r)
    }

    /// From the site definitions (`needsBrowser: true`): their hosts.
    static func declare(hosts: [String]) { declared = Set(hosts.map(registrable)) }

    static func learn(_ url: URL) {
        guard let h = url.host else { return }
        let r = registrable(h)
        guard !learned.contains(r) else { return }
        learned.insert(r)
        DB.shared.set("webfetch.hosts", learned.sorted().joined(separator: ","))
    }

    // MARK: the web view

    private var web: WKWebView?
    private var origin = ""
    private var loaded: CheckedContinuation<Void, Never>?
    private var running = false
    private var queue: [CheckedContinuation<Void, Never>] = []

    private func acquire() async {
        if !running { running = true; return }
        await withCheckedContinuation { queue.append($0) }
    }

    private func release() {
        if queue.isEmpty { running = false } else { queue.removeFirst().resume() }
    }

    private func ensure() -> WKWebView {
        if let w = web { return w }
        let cfg = WKWebViewConfiguration()
        cfg.websiteDataStore = .default()   // the same cookies as the check's sheet
        let w = WKWebView(frame: CGRect(x: 0, y: 0, width: 390, height: 640), configuration: cfg)
        w.customUserAgent = Fetcher.ua      // the same identity as the check's sheet and the app's own requests
        w.navigationDelegate = self
        w.isHidden = true
        web = w
        attach(w)
        return w
    }

    /// Inside the main window (a web view outside any window is paused by the system).
    private func attach(_ w: WKWebView) {
        let scenes = UIApplication.shared.connectedScenes.compactMap { $0 as? UIWindowScene }
        let win = scenes.compactMap(\.keyWindow).first ?? scenes.flatMap(\.windows).first { $0.rootViewController != nil }
        if let win = win { win.insertSubview(w, at: 0); return }
        DispatchQueue.main.asyncAfter(deadline: .now() + 0.3) { [weak self] in if w.window == nil { self?.attach(w) } }
    }

    func webView(_ webView: WKWebView, didFinish navigation: WKNavigation!) { finishLoad() }
    func webView(_ webView: WKWebView, didFail navigation: WKNavigation!, withError error: Error) { finishLoad() }
    func webView(_ webView: WKWebView, didFailProvisionalNavigation navigation: WKNavigation!, withError error: Error) { finishLoad() }
    func webViewWebContentProcessDidTerminate(_ webView: WKWebView) { origin = ""; finishLoad() }

    private func finishLoad() {
        let c = loaded
        loaded = nil
        c?.resume()
    }

    /// Opens a page and waits for it (at most `seconds`).
    private func load(_ url: URL, in w: WKWebView, seconds: Double = 25) async {
        finishLoad()
        await withCheckedContinuation { (c: CheckedContinuation<Void, Never>) in
            loaded = c
            w.load(URLRequest(url: url))
            DispatchQueue.main.asyncAfter(deadline: .now() + seconds) { [weak self] in
                // not finished in time: go on with what there is (the fetch then tells what happened)
                if let self = self, self.loaded != nil { self.finishLoad() }
            }
        }
    }

    // MARK: asking

    struct Answer { let code: Int; let body: String }

    /// A page of the address's site open in the web view (its home page, once), so requests go out from it.
    private func standOn(_ url: URL) async -> WKWebView? {
        guard let host = url.host, let scheme = url.scheme else { return nil }
        let w = ensure()
        let here = "\(scheme)://\(host)"
        if origin != here || w.url == nil {
            guard let home = URL(string: here + "/") else { return nil }
            await load(home, in: w)
            // the site may have sent us to another host (ranobes.top to ranobes.net): requests are made from where we are
            origin = w.url.flatMap { u in u.host.map { (u.scheme ?? "https") + "://" + $0 } } ?? here
            NSLog("jalees ranobes: browser page %@ opened (host %@)", url.host ?? "", origin == here ? "same" : "moved")
        }
        return w
    }

    /// A picture of the site (a cover), asked for from the site's own page, for the sites whose check covers their
    /// pictures too: on the owner's network Ranobes answered every cover with its check, and the lists stood without
    /// covers. Only a picture comes back (anything else, the check's page, is nil).
    func picture(_ url: URL) async -> Data? {
        await acquire()
        defer { release() }
        guard let w = await standOn(url) else { return nil }
        let script = """
        const c = new AbortController(); const t = setTimeout(() => c.abort(), 20000);
        try {
          const r = await fetch(u, { credentials: 'include', signal: c.signal });
          const ty = r.headers.get('content-type') || '';
          if (r.status !== 200 || !ty.startsWith('image/')) return '';
          const b = new Uint8Array(await r.arrayBuffer()); let s = '';
          for (let i = 0; i < b.length; i += 0x8000) s += String.fromCharCode.apply(null, b.subarray(i, i + 0x8000));
          return btoa(s);
        } finally { clearTimeout(t); }
        """
        guard let v = try? await w.callAsyncJavaScript(script, arguments: ["u": url.absoluteString], in: nil, contentWorld: .page),
              let s = v as? String, !s.isEmpty else { return nil }
        return Data(base64Encoded: s)
    }

    /// The page's status and text, made from inside a page of the same site.
    func fetch(_ url: URL, method: String, json: Any?, form: [String: String]? = nil, headers: [String: String]) async throws -> Answer {
        await acquire()
        defer { release() }
        guard let w = await standOn(url) else { throw NovelError.network("رابط غير صالح") }
        var body: Any = NSNull()
        var hs = headers
        if method.uppercased() == "POST", let f = form {
            body = Fetcher.formBody(f)
            if hs["Content-Type"] == nil { hs["Content-Type"] = "application/x-www-form-urlencoded; charset=UTF-8" }
        } else if method.uppercased() == "POST", let j = json, let d = try? JSONSerialization.data(withJSONObject: j), let s = String(data: d, encoding: .utf8) { body = s }
        if method.uppercased() == "POST", hs["Content-Type"] == nil { hs["Content-Type"] = "application/json" }
        let script = """
        const c = new AbortController(); const t = setTimeout(() => c.abort(), 45000);
        try {
          const o = { method: m, credentials: 'include', headers: h, redirect: 'follow', signal: c.signal };
          if (b !== null) o.body = b;
          const r = await fetch(u, o);
          return { s: r.status, t: await r.text() };
        } finally { clearTimeout(t); }
        """
        do {
            let v = try await w.callAsyncJavaScript(script, arguments: ["u": url.absoluteString, "m": method.uppercased(), "h": hs, "b": body],
                                                    in: nil, contentWorld: .page)
            guard let d = v as? [String: Any], let s = d["s"] as? Int, let t = d["t"] as? String else { throw NovelError.network("رد فاضي من المتصفح الداخلي") }
            return Answer(code: s, body: t)
        } catch let e as NovelError {
            throw e
        } catch {
            // a fetch from a page of another host is refused by the browser (cross-origin): open the address as a page
            guard method.uppercased() == "GET" else { throw NovelError.network(error.localizedDescription) }
            NSLog("jalees ranobes: browser fetch failed (%@), opening the page", (error as NSError).localizedDescription)
            await load(url, in: w)
            origin = w.url.flatMap { u in u.host.map { (u.scheme ?? "https") + "://" + $0 } } ?? origin
            // a check page that clears by itself needs a moment
            for _ in 0..<8 {
                let title = (try? await w.evaluateJavaScript("document.title")) as? String ?? ""
                if !Fetcher.isCheckTitle(title) { break }
                try? await Task.sleep(nanoseconds: 1_000_000_000)
            }
            let html = (try? await w.evaluateJavaScript("document.documentElement.outerHTML")) as? String ?? ""
            return Answer(code: html.isEmpty ? 0 : 200, body: html)
        }
    }
}
