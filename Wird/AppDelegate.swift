import UIKit
import UserNotifications
import AVFoundation

@main
final class AppDelegate: UIResponder, UIApplicationDelegate, UNUserNotificationCenterDelegate {
    /// The process's language is settled before UIKit asks for it: Jalees's own choice, not the phone's (an Arabic
    /// Jalees just installed on an English phone is Arabic from its first launch).
    static func main() {
        // simulator pictures: -JaleesLang en shows the English interface; other checks run in Arabic
        let args = ProcessInfo.processInfo.arguments
        if let i = args.firstIndex(of: "-JaleesLang"), i + 1 < args.count { Lang.set(english: args[i + 1] == "en") }
        else if args.contains("-JaleesRoute") { Lang.set(english: false) }
        AppDirection.language()
        UIApplicationMain(CommandLine.argc, CommandLine.unsafeArgv, nil, NSStringFromClass(AppDelegate.self))
    }

    func application(_ application: UIApplication, didFinishLaunchingWithOptions launchOptions: [UIApplication.LaunchOptionsKey: Any]?) -> Bool {
        // the simulator's stall log first, so the launch's own steps are in it (2.5.1: «the first time it hung a little»)
        if let f = ProcessInfo.processInfo.environment["JALEES_STALLS"] { StallWatch.start(f) }
        StallWatch.mark("launch")
        UNUserNotificationCenter.current().delegate = self
        JFont.register()
        StallWatch.mark("fonts registered")
        NewChapters.register()
        // EPUB books added before their sections followed the table of contents are rebuilt once (Epub.swift: upgrade)
        DispatchQueue.main.async { Task { @MainActor in
            StallWatch.mark("epub upgrade")
            EpubStore.upgradeAll()
            StallWatch.mark("epub upgrade done")
        } }
        // the phone's voices, read once in the background, so reading aloud starts without a wait
        DispatchQueue.global(qos: .utility).async { _ = AVSpeechSynthesisVoice.speechVoices() }
        AppDirection.apply()
        LangState.onChange = { DispatchQueue.main.async { AppDirection.apply() } }
        if ProcessInfo.processInfo.arguments.contains("-JaleesFields") { DispatchQueue.main.asyncAfter(deadline: .now() + 5) { AppDirection.fields() } }
        // the system's search bars keep their clear button while there are words, not only while typing
        UITextField.appearance(whenContainedInInstancesOf: [UISearchBar.self]).clearButtonMode = .always
        return true
    }

    /// iOS brought a novel's file down with Jalees closed, and woke it to put the chapters in their places (PackDownload).
    func application(_ application: UIApplication, handleEventsForBackgroundURLSession identifier: String, completionHandler: @escaping () -> Void) {
        Task { @MainActor in PackDownload.shared.finished = completionHandler; PackDownload.shared.restore() }
    }

    func application(_ application: UIApplication, configurationForConnecting connectingSceneSession: UISceneSession, options: UIScene.ConnectionOptions) -> UISceneConfiguration {
        UISceneConfiguration(name: "Default", sessionRole: connectingSceneSession.role)
    }

    // While the app is open the page already shows the countdown toast; reminders still show as a banner.
    func userNotificationCenter(_ center: UNUserNotificationCenter, willPresent notification: UNNotification, withCompletionHandler completionHandler: @escaping (UNNotificationPresentationOptions) -> Void) {
        if notification.request.identifier.hasPrefix("wird.cd") {
            completionHandler([])
        } else {
            completionHandler([.banner, .list, .sound])
        }
    }

    func userNotificationCenter(_ center: UNUserNotificationCenter, didReceive response: UNNotificationResponse, withCompletionHandler completionHandler: @escaping () -> Void) {
        // a new chapters' alert: that novel's page
        let info = response.notification.request.content.userInfo
        if let id = info["novel"] as? Int {
            let book = info["book"] as? String ?? ""
            Task { @MainActor in
                Present.shared.modal = nil
                Router.shared.openNovel(id, book: book)
            }
        }
        completionHandler()
    }
}

/// The simulator's walk-through only (JALEES_STALLS): every frame the app itself was late for (over 50 ms), with
/// the time, so the recording's jumps can be told apart: the app busy, or only the build machine drawing slowly.
@MainActor
final class StallWatch: NSObject {
    private static var watch: StallWatch?
    private let file: URL
    private var last: CFTimeInterval = 0
    private var link: CADisplayLink?

    private init(_ path: String) { file = URL(fileURLWithPath: path) }

    /// A named moment in the same log (the launch's steps), to see which step a stall belongs to.
    static func mark(_ what: String) {
        guard let w = watch else { return }
        w.write(String(format: "mark %@ at %.3f\n", what, Date().timeIntervalSince1970))
    }

    private func write(_ line: String) {
        if let h = try? FileHandle(forWritingTo: file) {
            h.seekToEndOfFile()
            h.write(Data(line.utf8))
            h.closeFile()
        } else {
            try? line.write(to: file, atomically: true, encoding: .utf8)
        }
    }

    static func start(_ path: String) {
        let w = StallWatch(path)
        watch = w
        let l = CADisplayLink(target: w, selector: #selector(frame(_:)))
        l.add(to: .main, forMode: .common)
        w.link = l
    }

    @objc private func frame(_ l: CADisplayLink) {
        defer { last = l.timestamp }
        guard last > 0 else { return }
        let gap = l.timestamp - last
        guard gap > 0.05 else { return }
        // the display link's clock is the system's uptime: written as the wall clock, like the walk-through's marks
        let at = Date().timeIntervalSince1970 - (CACurrentMediaTime() - l.timestamp) - gap
        let line = String(format: "stall %.0f ms from %.3f\n", gap * 1000, at)
        if let h = try? FileHandle(forWritingTo: file) {
            h.seekToEndOfFile()
            h.write(Data(line.utf8))
            h.closeFile()
        } else {
            try? line.write(to: file, atomically: true, encoding: .utf8)
        }
    }
}

/// The system's own pieces (navigation bars, sheets, menus, text fields, the back swipe) go the app's way, not the
/// phone's: an Arabic Jalees on an English phone was laid out left to right around its right-to-left screens. One
/// override on each window, which every view under it inherits (setting it on UIView.appearance() reached every view
/// the app made, and slowed every screen).
@MainActor
enum AppDirection {
    /// every window that comes up later gets it too (the system makes windows of its own for some menus and sheets,
    /// on the iPad especially: without the override they were laid out the phone's way inside an Arabic Jalees)
    private static var watching: NSObjectProtocol?

    static func apply() {
        if watching == nil {
            watching = NotificationCenter.default.addObserver(forName: UIWindow.didBecomeVisibleNotification, object: nil, queue: .main) { n in
                MainActor.assumeIsolated { if let w = n.object as? UIWindow { apply(to: w) } }
            }
        }
        for w in UIApplication.shared.connectedScenes.compactMap({ $0 as? UIWindowScene }).flatMap(\.windows) { apply(to: w) }
        language()
    }

    /// The whole process runs in the app's language (dates, the keyboard's first choice, the system's own words),
    /// from the next launch when it is changed while Jalees is open.
    static func language() {
        let want = Lang.english ? "en" : "ar"
        if (UserDefaults.standard.stringArray(forKey: "AppleLanguages") ?? []).first?.hasPrefix(want) != true {
            UserDefaults.standard.set([want], forKey: "AppleLanguages")
        }
    }

    /// The pictures' check only (-JaleesFields): which side each text field on the screen puts its words, in the log.
    static func fields() {
        let app = UIApplication.shared
        NSLog("jalees fields: app dir %d, language %@", app.userInterfaceLayoutDirection.rawValue, Bundle.main.preferredLocalizations.first ?? "-")
        func walk(_ v: UIView) {
            if let f = v as? UITextField {
                NSLog("jalees field: align %d, dir %d, rect %@, words %@", f.textAlignment.rawValue, f.effectiveUserInterfaceLayoutDirection.rawValue,
                      NSCoder.string(for: f.bounds), NSCoder.string(for: f.placeholderRect(forBounds: f.bounds)))
            }
            v.subviews.forEach(walk)
        }
        for w in app.connectedScenes.compactMap({ $0 as? UIWindowScene }).flatMap(\.windows) { walk(w) }
    }

    static func apply(to w: UIWindow) {
        if #available(iOS 17.0, *) {
            let d: UITraitEnvironmentLayoutDirection = Lang.english ? .leftToRight : .rightToLeft
            if w.traitOverrides.contains(UITraitLayoutDirection.self), w.traitOverrides.layoutDirection == d { return }
            w.traitOverrides.layoutDirection = d
        } else {
            w.semanticContentAttribute = Lang.english ? .forceLeftToRight : .forceRightToLeft
        }
    }
}
