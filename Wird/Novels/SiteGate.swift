import UIKit
import WebKit

/// Sites behind Cloudflare, and sites that want you signed in (answers-round2 س16، س25): the page opens inside Jalees,
/// you pass the check (or sign in) once, and its cookies go to the app's own downloads, so chapters come normally
/// after. Pages are always asked for with the same iPhone Safari identity, which is what the check is tied to.
@MainActor
enum SiteGate {
    private static var open: GateController?
    /// A check that was cancelled, per site: for a few minutes the site is not asked again, so a long download
    /// does not throw the sheet up again for every chapter.
    private static var cancelled: [String: Date] = [:]

    /// True while a cancelled check on this site is still remembered (downloads stop on it).
    static func isBlocked(_ url: URL) -> Bool {
        guard let host = url.host?.lowercased(), let t = cancelled[host] else { return false }
        if t > Date() { return true }
        cancelled[host] = nil
        return false
    }

    /// A refused page while the app is on screen: the check, then true when it passed.
    static func pass(_ url: URL) async -> Bool {
        guard UIApplication.shared.applicationState == .active, open == nil, !isBlocked(url), let h = NovelBridge.host else { return false }
        return await withCheckedContinuation { cont in
            let g = GateController(url: url, mode: .check) { ok in
                // closed while the page was still the check: the site rests for two minutes (a long download does not
                // throw the sheet up for every chapter). Closed after the check was answered counts as passed.
                if !ok, let host = url.host?.lowercased() { cancelled[host] = Date().addingTimeInterval(120) }
                cont.resume(returning: ok)
            }
            open = g
            let nav = UINavigationController(rootViewController: g)
            nav.presentationController?.delegate = g
            NovelBridge.top(h).present(nav, animated: true)
        }
    }

    /// «دخول للموقع» from the browse list: the site's page; «تم» keeps whatever you signed in with.
    static func signIn(_ home: String) {
        guard let u = URL(string: home), let h = NovelBridge.host, open == nil else { return }
        // signing in on purpose: the site is asked again from now on
        if let host = u.host?.lowercased() { cancelled[host] = nil }
        let g = GateController(url: u, mode: .signIn) { _ in }
        open = g
        let nav = UINavigationController(rootViewController: g)
        nav.presentationController?.delegate = g
        NovelBridge.top(h).present(nav, animated: true)
    }

    fileprivate static func closed() { open = nil }

    /// The web view's cookies (where the check or the sign-in happened) copied to the app's downloads.
    /// Every cookie (HttpOnly ones and the ones with a leading dot too; the site's registrable domain and the hosts it
    /// moved to all come along). `for` is the page the check was for: the number kept for it is logged, never the values.
    static func syncCookies(for url: URL? = nil) async {
        let all: [HTTPCookie] = await withCheckedContinuation { c in WKWebsiteDataStore.default().httpCookieStore.getAllCookies { c.resume(returning: $0) } }
        for k in all { HTTPCookieStorage.shared.setCookie(k) }
        if let u = url {
            let mine = all.filter { k in
                let d = k.domain.hasPrefix(".") ? String(k.domain.dropFirst()) : k.domain
                return (u.host ?? "") == d || (u.host ?? "").hasSuffix("." + d)
            }
            NSLog("jalees ranobes: cookies synced for %@: %d in the browser, %d for this host, clearance %@", u.host ?? "", all.count, mine.count,
                  mine.contains { $0.name == "cf_clearance" } ? "yes" : "no")
        }
    }
}

private final class GateController: UIViewController, WKNavigationDelegate, UIAdaptivePresentationControllerDelegate {
    enum Mode { case check, signIn }
    let url: URL
    let mode: Mode
    let done: (Bool) -> Void
    private var web: WKWebView!
    private var finished = false
    private var poll: Timer?
    /// polls in a row that found a real page (not the check): one is not enough, a check can flash its own empty page first
    private var clear = 0

    init(url: URL, mode: Mode, done: @escaping (Bool) -> Void) {
        self.url = url
        self.mode = mode
        self.done = done
        super.init(nibName: nil, bundle: nil)
    }

    required init?(coder: NSCoder) { fatalError("no storyboard") }

    override func viewDidLoad() {
        super.viewDidLoad()
        view.backgroundColor = .systemBackground
        let cfg = WKWebViewConfiguration()
        cfg.websiteDataStore = .default()
        web = WKWebView(frame: view.bounds, configuration: cfg)
        web.customUserAgent = Fetcher.ua
        web.navigationDelegate = self
        web.autoresizingMask = [.flexibleWidth, .flexibleHeight]
        view.addSubview(web)
        title = mode == .check ? "تحقق الموقع" : (url.host ?? "الموقع")
        navigationItem.leftBarButtonItem = UIBarButtonItem(title: mode == .check ? "إلغاء" : "تم", style: mode == .check ? .plain : .done, target: self, action: #selector(close))
        if mode == .check {
            let l = UILabel()
            l.text = "الموقع يتحقق إنك مو روبوت. إذا طلع لك تحقق حلّه، وأكمل لحالي.".tr
            l.numberOfLines = 0
            l.font = .systemFont(ofSize: 13)
            l.textColor = .secondaryLabel
            l.textAlignment = .center
            l.frame = CGRect(x: 0, y: 0, width: view.bounds.width, height: 44)
            navigationItem.prompt = nil
            web.scrollView.contentInset.top = 0
            view.addSubview(l)
            l.translatesAutoresizingMaskIntoConstraints = false
            NSLayoutConstraint.activate([
                l.leftAnchor.constraint(equalTo: view.leftAnchor, constant: 16), l.rightAnchor.constraint(equalTo: view.rightAnchor, constant: -16),
                l.bottomAnchor.constraint(equalTo: view.safeAreaLayoutGuide.bottomAnchor, constant: -8)
            ])
            // the check passes on its own most of the time: look every second
            poll = Timer.scheduledTimer(withTimeInterval: 1, repeats: true) { [weak self] _ in Task { @MainActor in self?.look() } }
        }
        web.load(URLRequest(url: url))
    }

    /// Is the page in the sheet the site itself (not its check)? Read as it is drawn: its document parsed (a site full of
    /// ads may never reach "complete": Ranobes stayed "interactive" after its check was answered, and the sheet waited
    /// for good), titled, not the check's title or markup, and with a body.
    private func pageIsClear(_ done: @escaping (Bool) -> Void) {
        web.evaluateJavaScript("JSON.stringify([document.readyState, document.title, (document.querySelector('#challenge-form, #cf-challenge-running, .cf-turnstile, #challenge-stage, iframe[src*=\"challenges.cloudflare.com\"], #cf-chl-widget') ? 'challenge' : 'ok'), (document.body ? document.body.innerText.length : 0)])") { v, _ in
            guard let s = v as? String, let d = s.data(using: .utf8), let p = try? JSONSerialization.jsonObject(with: d) as? [Any], p.count == 4,
                  let state = p[0] as? String, let title = p[1] as? String, let mark = p[2] as? String else { done(false); return }
            let isCheck = Fetcher.isCheckTitle(title) || mark == "challenge"
            done(state != "loading" && !title.isEmpty && !isCheck && ((p[3] as? NSNumber)?.intValue ?? 0) > 80)
        }
    }

    private func look() {
        // two looks in a row (the first look can land on the empty page before the check draws itself, which closed
        // the sheet before it was answered)
        pageIsClear { [weak self] ok in
            guard let self = self else { return }
            if ok {
                self.clear += 1
                if self.clear >= 2 { self.finish(true) }
            } else {
                self.clear = 0
            }
        }
    }

    /// «إلغاء» after the check was answered (the site's own page is showing) counts as passed: the owner answered it and
    /// closed the sheet himself, which once ended in «the check is not complete» and a blocked site.
    @objc private func close() {
        guard mode == .check else { finish(true); return }
        pageIsClear { [weak self] ok in self?.finish(ok) }
    }

    /// Swiping the sheet down closes it too, the same as the button.
    func presentationControllerDidDismiss(_ presentationController: UIPresentationController) {
        guard mode == .check else { finish(true, dismissed: true); return }
        pageIsClear { [weak self] ok in self?.finish(ok, dismissed: true) }
    }

    deinit { poll?.invalidate() }

    // runs once: the button, the swipe and the poll can all arrive
    private func finish(_ ok: Bool, dismissed: Bool = false) {
        guard !finished else { return }
        finished = true
        poll?.invalidate()
        poll = nil
        Task { @MainActor in
            await SiteGate.syncCookies(for: self.url)
            NSLog("jalees ranobes: check sheet closed for %@ (passed %@, mode %@)", self.url.host ?? "", ok ? "yes" : "no", self.mode == .check ? "check" : "sign-in")
            if !dismissed { self.dismiss(animated: true) }
            SiteGate.closed()
            self.done(ok)
        }
    }
}
