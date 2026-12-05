import UIKit

/// The walks' eyes inside the app (only when a walk launches it: JALEES_STALLS is set). After each step a real person
/// would take, the walk reads whether what the app holds agrees with itself and with what is on screen: things a
/// picture or the code alone never showed (2.6, his note: a web novel deleted from its page left an empty place in the
/// carousel, and no test saw it). A problem stays in the list only while it lasts; the walk waits a moment for changes
/// still settling before it calls one a fault.
@MainActor
enum Audit {
    static var on: Bool { ProcessInfo.processInfo.environment["JALEES_STALLS"] != nil }

    /// what is wrong now, in words the walk's failure shows as they are
    static func problems() -> [String] {
        var out: [String] = []
        let st = Library.shared.state
        let ids = st.books.map(\.id)
        let have = Set(ids)
        // an undo on screen: the book is out of the library for now, its sessions and novel kept aside until it passes
        let undoing = ToastCenter.shared.current?.undo == true

        if have.count != ids.count { out.append("a book is in the library twice") }
        if !undoing, st.sessions.contains(where: { !have.contains($0.bookId) }) { out.append("a reading session of a book that is gone") }
        if let t = st.timer?.str("bookId"), !t.isEmpty, !have.contains(t) { out.append("the running session's book is gone") }
        for b in st.books {
            if b.allKnown, b.doneUnits > b.sumTotal + 0.001 { out.append("«\(b.title)» is past its end (\(b.doneUnits) of \(b.sumTotal))") }
            if let n = b.novel, Novels.shared.novel(n.novelID) == nil { out.append("«\(b.title)» points at a novel that is gone") }
        }
        if !undoing {
            for n in Novels.shared.list where !n.book.isEmpty && !have.contains(n.book) {
                out.append("the novel «\(n.title)» points at a book that is gone")
            }
        }

        // what is on screen: the library's carousel draws the library's own list, its middle book is a book
        let router = Router.shared
        let libraryShown = router.group == .main && router.tab == .library && BookLayer.shared.item == nil
        if libraryShown && st.settings.view == "carousel" && !st.books.isEmpty {
            let listed = st.libList(query: "").map(\.id)
            let car = CarouselState.shared
            if !listed.isEmpty {
                if car.ids != listed { out.append("the carousel shows \(car.ids.count) places for the library's \(listed.count) books") }
                if let c = car.centerID, !have.contains(c) { out.append("the carousel's middle is a book that is gone") }
                if CarouselCenter.shared.id != car.centerID { out.append("the words under the carousel are another book's") }
            }
        }
        if libraryShown && st.settings.view == "shelf" {
            let placed = ShelfStore.rows().flatMap { $0 }.map(\.id)
            if Set(placed).count != placed.count { out.append("a book stands on the shelf twice") }
            if placed.contains(where: { !have.contains($0) }) { out.append("the shelf holds a book that is gone") }
        }

        // a clock left running with nothing moving: the screen redrawn every frame, the battery spent (build 104: once the
        // app never went idle for a minute after a book's page was scrolled)
        let quiet = TouchWindow.quietFor > 8
        for (name, on) in [("the carousel's", CarouselState.shared.ticking), ("the book page's", BookLayer.shared.ticking)] {
            if on && quiet {
                let since = clockSince[name] ?? CACurrentMediaTime()
                clockSince[name] = since
                if CACurrentMediaTime() - since > 8 { out.append(name + " clock has run for \(Int(CACurrentMediaTime() - since)) s with nothing moving") }
            } else {
                clockSince[name] = nil
            }
        }
        // a sheet asked for and never shown (build 91's iPad edit form): over 3 s with nothing presented
        if Present.shared.modal != nil && NovelBridge.host?.presentedViewController == nil {
            if sheetWaiting == nil { sheetWaiting = CACurrentMediaTime() }
            if let t = sheetWaiting, CACurrentMediaTime() - t > 3 { out.append("a sheet was asked for and never came") }
        } else {
            sheetWaiting = nil
        }
        // a book's page open for a book that is gone
        if let it = BookLayer.shared.item, !it.bookID.isEmpty, !have.contains(it.bookID), !undoing {
            out.append("a page is open for a book that is gone")
        }
        return out
    }

    private static var sheetWaiting: CFTimeInterval?
    private static var clockSince: [String: CFTimeInterval] = [:]

    // MARK: where the walk reads it

    private static var window: UIWindow?
    private static var timer: Timer?

    /// A tiny window of its own above everything (a sheet over the app hides the app's own views from the walk), read
    /// by its identifier «jalees-audit»: «ok», or the problems joined by « | ».
    static func attach(to scene: UIWindowScene) {
        guard on, window == nil else { return }
        let w = UIWindow(windowScene: scene)
        w.frame = CGRect(x: 0, y: 0, width: 2, height: 2)
        w.windowLevel = .alert + 1
        w.isUserInteractionEnabled = false
        w.backgroundColor = .clear
        let probe = UILabel(frame: w.bounds)
        probe.textColor = .clear
        probe.isAccessibilityElement = true
        probe.accessibilityIdentifier = "jalees-audit"
        probe.accessibilityLabel = "audit"
        probe.accessibilityValue = "starting"
        let host = UIViewController()
        host.view.backgroundColor = .clear
        host.view.addSubview(probe)
        w.rootViewController = host
        w.isHidden = false
        window = w
        timer = Timer.scheduledTimer(withTimeInterval: 0.5, repeats: true) { _ in
            MainActor.assumeIsolated {
                let p = problems()
                probe.accessibilityValue = p.isEmpty ? "ok" : p.joined(separator: " | ")
            }
        }
    }
}
