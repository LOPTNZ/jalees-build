import SwiftUI
import UIKit

/// Where the app is: which tab group is open, the tab open in each group, and each tab's own stack of pages,
/// so every tab keeps its place, like iPhone tabs do.
@MainActor
final class Router: ObservableObject {
    static let shared = Router()

    enum Group: String { case main, novels }
    enum Tab: String, CaseIterable {
        case library, notebook, progress, settings
        case browse, updates, downloads, history
        var group: Group { [.browse, .updates, .downloads, .history].contains(self) ? .novels : .main }
        var title: String {
            ["library": "المكتبة", "notebook": "دفتري", "progress": "المجتمع", "settings": "الإعدادات",
             "browse": "تصفّح", "updates": "التحديثات", "downloads": "التحميلات", "history": "السجل"][rawValue]!
        }
        var icon: String {
            ["library": "books.vertical", "notebook": "book.closed", "progress": "person.2", "settings": "gearshape",
             "browse": "safari", "updates": "bell", "downloads": "arrow.down.circle", "history": "clock"][rawValue]!
        }
        static let main: [Tab] = [.library, .notebook, .progress, .settings]
        static let novels: [Tab] = [.browse, .updates, .downloads, .history]
    }

    /// pages pushed inside a tab
    enum Page: Hashable {
        case book(String)
        case novel(Int, String)
        /// a book's notebook in دفتري, opened at a section or a kind of passage («char», «word», «mark»…; "" its start)
        case notebook(String, String)
    }

    @Published var group: Group = .main
    @Published var mainTab: Tab = .library
    @Published var novelsTab: Tab = .browse
    @Published var paths: [Tab: [Page]] = [:]

    var tab: Tab { group == .main ? mainTab : novelsTab }

    func select(_ t: Tab) {
        if t == tab {
            // the library's book layer closes first
            if BookLayer.shared.isOpen && BookLayer.shared.tab == t { BookLayer.shared.close(); return }
            // a second tap on the open tab goes back to its first page, as on iPhone, or else to the top of it
            if !(paths[t] ?? []).isEmpty { paths[t] = [] } else {
                // a page of its own may go back a step first (it says so); else the list goes to its top
                Self.retapTaken = false
                NotificationCenter.default.post(name: .tabRetap, object: t.rawValue)
                if !Self.retapTaken { Self.toTop() }
            }
            return
        }
        // switching tabs leaves the shelf editor without saving, as the web app did
        if ShelfEditor.shared.editing { ShelfEditor.shared.cancel() }
        group = t.group
        if t.group == .main { mainTab = t } else { novelsTab = t }
        Haptics.play("sel")
    }

    static var retapTaken = false

    /// The open tab's list goes to its top, whichever tab it is (only two of the eight did).
    private static func toTop() {
        guard let w = UIApplication.shared.connectedScenes.compactMap({ ($0 as? UIWindowScene)?.keyWindow }).first else { return }
        var v = w.hitTest(CGPoint(x: w.bounds.midX, y: w.bounds.height * 0.45), with: nil), list: UIScrollView?
        while let x = v {
            if let s = x as? UIScrollView, !s.isPagingEnabled, s.contentSize.height > s.bounds.height + 1 { list = s }
            v = x.superview
        }
        guard let s = list, s.contentOffset.y > -s.adjustedContentInset.top + 1 else { return }
        s.setContentOffset(CGPoint(x: s.contentOffset.x, y: -s.adjustedContentInset.top), animated: true)
        Haptics.play("sel")
    }

    func path(_ t: Tab) -> Binding<[Page]> {
        Binding(get: { self.paths[t] ?? [] }, set: { self.paths[t] = $0 })
    }

    func push(_ p: Page, in t: Tab? = nil) {
        let t = t ?? tab
        paths[t, default: []].append(p)
    }

    /// A novel's page, in the tab you are in.
    func openNovel(_ id: Int, book: String) {
        guard id > 0 else { return }
        // every book and novel page opens the same way, in the book layer of the tab you are in (Flight.swift)
        BookLayer.shared.openNovel(id, book: book)
    }

    /// The notebook: a book's own notebook page (at a section), or a list of every book («quotes», «marks»…).
    func openNotebook(book: String?, kind: String?) {
        group = .main
        mainTab = .notebook
        if let b = book, !b.isEmpty {
            NotebookNav.shared.show(book: nil, kind: nil)
            let page = Page.notebook(b, kind ?? "")
            // the same page already open: the path does not change, so the page is asked for the section itself
            let same = paths[.notebook]?.last == page
            if !same { paths[.notebook] = [page] }
            if same, let k = kind, !k.isEmpty {
                NotificationCenter.default.post(name: .notebookSection, object: b, userInfo: ["section": k])
            }
        } else {
            NotebookNav.shared.show(book: nil, kind: kind)
            paths[.notebook] = []
        }
    }
}

/// Short messages over everything (the web app's toast).
@MainActor
enum Toaster {
    static func show(_ text: String, achievement: Bool = false) {
        guard let w = UIApplication.shared.connectedScenes.compactMap({ ($0 as? UIWindowScene)?.keyWindow }).first,
              let root = w.rootViewController else { return }
        let top = NovelBridge.top(root)
        // over the reader (or another full screen): its own message; otherwise Jalees's toast above the tab bar
        if top !== root { Toast.show(text, in: top.view, bottom: 110) } else { ToastCenter.shared.show(text, achievement: achievement) }
    }
}

extension Notification.Name {
    /// the open tab was tapped again on its first page (Router.retapTaken: this tab went back a step of its own)
    static let tabRetap = Notification.Name("jalees.tabRetap")
}
