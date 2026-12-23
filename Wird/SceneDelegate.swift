import UIKit

@MainActor
final class SceneDelegate: UIResponder, UIWindowSceneDelegate {
    var window: UIWindow?

    func scene(_ scene: UIScene, willConnectTo session: UISceneSession, options connectionOptions: UIScene.ConnectionOptions) {
        guard let windowScene = scene as? UIWindowScene else { return }
        let window = TouchWindow(windowScene: windowScene)
        let vc = RootController()
        window.rootViewController = vc
        window.backgroundColor = UIColor(named: "LaunchBG")
        AppDirection.apply(to: window)
        window.makeKeyAndVisible()
        self.window = window
        // the walks read what the app holds after each step (Audit.swift; only under a walk)
        Audit.attach(to: windowScene)
        // simulator pictures: an iPad turned sideways (the reader's two pages)
        if ProcessInfo.processInfo.arguments.contains("-JaleesLandscape"), #available(iOS 16.0, *) {
            windowScene.requestGeometryUpdate(.iOS(interfaceOrientations: .landscapeRight)) { e in NSLog("jalees landscape: %@", e.localizedDescription) }
        }
        AppLock.shared.launched(windowScene)
        Task { @MainActor in
            NovelBridge.host = vc
            _ = Library.shared
            SocialStore.shared.start()   // الأصدقاء: syncs by itself once signed in (Wird/Social)
            NovelShelf.boot()            // 2.5: novels' books take their reader's place and their downloads
            ReadingDoor.open = { DeepLink.handle($0) }   // «كمّل قراءتي» from Siri and the Action button
            if let url = connectionOptions.urlContexts.first?.url { open(url) }
            DebugRoute.run()
        }
    }

    // widget taps: wird://open?book=<id>; EPUB files opened in Jalees from the Files app
    func scene(_ scene: UIScene, openURLContexts URLContexts: Set<UIOpenURLContext>) {
        guard let url = URLContexts.first?.url else { return }
        Task { @MainActor in open(url) }
    }

    @MainActor private func open(_ url: URL) {
        DeepLink.handle(url)
    }

    func sceneWillEnterForeground(_ scene: UIScene) {
        if let s = scene as? UIWindowScene { AppLock.shared.cameBack(s) }
    }

    func sceneWillResignActive(_ scene: UIScene) {
        if let s = scene as? UIWindowScene { AppLock.shared.resigning(s) }
    }

    func sceneDidBecomeActive(_ scene: UIScene) {
        if let s = scene as? UIWindowScene { AppLock.shared.becameActive(s) }
        Task { @MainActor in SocialStore.shared.becameActive() }
    }

    func sceneDidEnterBackground(_ scene: UIScene) {
        if let s = scene as? UIWindowScene { AppLock.shared.wentAway(s) }
        Task { @MainActor in Library.shared.saveNow(); NewChapters.schedule() }
    }
}

/// Links into the app (the widgets, as the web's wirdOpen): wird://session (the running session),
/// wird://open?book=<id> (the library with that book in the middle), wird://open?quote=<book>:<quote> (that quote
/// in the notebook), wird://open?tab=<tab>.
@MainActor
enum DeepLink {
    /// Any link or file handed to the app. While the app is locked it waits for the unlock (AppLock opens it then).
    static func handle(_ url: URL) {
        if AppLock.shared.hold(url) { return }
        if url.isFileURL { NovelBridge.importEpub(url) } else { open(url) }
    }

    static func open(_ url: URL) {
        var q: [String: String] = [:]
        URLComponents(url: url, resolvingAgainstBaseURL: false)?.queryItems?.forEach { q[$0.name] = $0.value ?? "" }
        if url.host == "add" {
            // a link shared from Safari (it closes the reader and sheets once the novel is in)
            SharedAdd.process(q["url"])
            return
        }
        if url.host == "friends" {
            // wird://friends/join?s=<server>&c=<code>: connects to the friends server (asks first), Wird/Social
            SocialStore.shared.receiveJoin(url)
            return
        }
        if url.host == "continue" {
            carryOn()
            return
        }
        if url.host == "session" || q["session"] != nil {
            // the running session; in the reader you are already in it
            if SessionModel.shared.timer != nil {
                Present.shared.modal = nil
                SessionModel.shared.open()
            }
            return
        }
        // the rest show a place in the app: the reader, a sheet and a book's page close first
        NovelBridge.clearScreen {
            BookLayer.shared.dismissNow()
            route(q)
        }
    }

    /// «كمّل قراءتي» (Siri, the Action button, the Control Centre): the last thing he was reading, at his place. With a
    /// reader open he is there already.
    private static func carryOn() {
        if NovelBridge.readerOpen { return }
        let st = Library.shared.state
        guard let b = st.books.filter({ $0.status == .reading }).max(by: { st.lastTs($0) < st.lastTs($1) }) else {
            NovelBridge.clearScreen { Router.shared.select(.library); ToastCenter.shared.show("ما فيه كتاب تقرأه الحين. اختر واحد وابدأ.") }
            return
        }
        NovelBridge.clearScreen {
            BookLayer.shared.dismissNow()
            Actions.read(b)
        }
    }

    private static func route(_ q: [String: String]) {
        let r = Router.shared
        if let b = q["book"], Library.shared.state.book(b) != nil {
            r.paths[.library] = []
            if r.tab != .library { r.select(.library) }
            CarouselState.shared.focus(b)
            return
        }
        if q["quote"] != nil || q["tab"] == "notebook" {
            let p = (q["quote"] ?? "").split(separator: ":").map(String.init)
            r.paths[.notebook] = []
            if r.tab != .notebook { r.select(.notebook) }
            NotebookNav.shared.show(book: nil, kind: "quotes")
            if p.count == 2, let b = Library.shared.state.book(p[0]), b.items(.quote).contains(where: { $0.id == p[1] }) {
                DispatchQueue.main.asyncAfter(deadline: .now() + 0.4) { Flows.note(b.id, kind: "edit:quote:" + p[1]) }
            }
            return
        }
        if let t = q["tab"].flatMap(Router.Tab.init(rawValue:)), r.tab != t { r.select(t) }
    }
}

/// The app's window, which notes the moment of the last touch: work that can wait (building a tab quietly before its first
/// visit) waits until the screen has been left alone, so it never lands in the middle of a swipe (2.5.1: «the first time it
/// hung a little»: the notebook tab was built 5 s after launch, while the carousel was being swiped).
final class TouchWindow: UIWindow {
    static var lastTouch: CFTimeInterval = 0
    override func sendEvent(_ event: UIEvent) {
        if event.type == .touches { TouchWindow.lastTouch = CACurrentMediaTime() }
        super.sendEvent(event)
    }
    /// how long the screen has been left alone
    static var quietFor: CFTimeInterval { CACurrentMediaTime() - lastTouch }
}

