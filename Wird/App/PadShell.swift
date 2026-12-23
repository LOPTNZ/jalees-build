import SwiftUI
import UIKit
import UniformTypeIdentifiers

// The iPad in a wide window (design-2.5.md section 5): a sidebar in place of the tab bar, the open tab's page, and a
// book's or novel's page in a column beside it (master–detail) instead of covering the library. Narrow windows (Slide
// Over, a narrow split) and every phone keep the phone's layout: RootView chooses by the horizontal size class.

/// What the iPad's own pieces open over the window.
enum PadSheet: String, Identifiable {
    case search, add
    var id: String { rawValue }
}

/// The book picked up in the window (a cover dragged): dropped on a list in the sidebar, it joins that list. Outside
/// Jalees the drag carries the book's title as text.
@MainActor
enum PadDrag {
    static var book: String?

    static func provider(_ b: Book) -> NSItemProvider {
        book = b.id
        return NSItemProvider(object: (b.author.isEmpty ? b.title : b.title + " — " + b.author) as NSString)
    }
}

struct PadShell<Tabs: View>: View {
    @ViewBuilder let tabs: () -> Tabs
    @ObservedObject private var router = Router.shared
    @ObservedObject private var layer = BookLayer.shared
    @Environment(\.look) private var L
    /// the owner hid the sidebar (⌃⌘S, or its button): a rail of icons stays
    @AppStorage("pad.sidebar") private var sidebarOn = true
    /// the sidebar over the page for a moment (portrait with a book open, where it steps aside)
    @State private var peek = false
    @State private var sheet: PadSheet?
    /// the book's page opened wide over the library (the novel's chapters beside its details, design-2.5.md 5.4)
    @State private var expanded = false

    var body: some View {
        GeometryReader { g in
            let w = g.size.width
            let detail = layer.item != nil && router.tab == layer.tab
            // a portrait iPad (or a smaller window) with a book open: the sidebar steps aside for the page
            let roomy = w >= 1050
            let full = sidebarOn && (!detail || roomy)
            let side: CGFloat = w >= 1150 ? 300 : 272
            let rest = w - (full ? side + 1 : PadRail.width + 1)
            let detailW = min(560, max(380, rest * 0.47))
            // a small window (Split View, Stage Manager): beside the page the library would be a sliver, so the page
            // opens wide over it, as «وسّع الصفحة» does
            let tight = rest - detailW < 360
            let wide = expanded || tight
            HStack(spacing: 0) {
                if full {
                    PadSidebar(sheet: $sheet) { withAnimation(.spring(response: 0.38, dampingFraction: 0.9)) { sidebarOn = false } }
                        .frame(width: side)
                } else {
                    PadRail {
                        if detail && !roomy { withAnimation(.easeOut(duration: 0.22)) { peek = true } }
                        else { withAnimation(.spring(response: 0.38, dampingFraction: 0.9)) { sidebarOn = true } }
                    }
                }
                Rectangle().fill(Color(L.line)).frame(width: 1).ignoresSafeArea()
                ZStack { tabs() }
                    .frame(maxWidth: .infinity, maxHeight: .infinity)
                if detail && !wide {
                    Rectangle().fill(Color(L.line)).frame(width: 1).ignoresSafeArea()
                    PadDetail(expanded: $expanded).frame(width: detailW)
                }
            }
            // opened wide: the page takes the library's room too (the library stays as it is underneath)
            .overlay(alignment: .trailing) {
                if detail && wide {
                    PadDetail(expanded: $expanded, fixed: tight).frame(width: max(detailW, rest))
                        .transition(.opacity)
                }
            }
            .overlay(alignment: .leading) {
                if peek && !full {
                    ZStack(alignment: .leading) {
                        Color.black.opacity(0.28).ignoresSafeArea()
                            .onTapGesture { withAnimation(.easeOut(duration: 0.2)) { peek = false } }
                        PadSidebar(sheet: $sheet) { withAnimation(.easeOut(duration: 0.2)) { peek = false } }
                            .frame(width: side)
                            .shadow(color: .black.opacity(0.3), radius: 18)
                            .transition(.move(edge: .leading))
                    }
                    .transition(.opacity)
                }
            }
        }
        .background(PadKeys(sheet: $sheet, sidebarOn: $sidebarOn))
        // a row picked in the sidebar over the page: it goes
        .onChange(of: router.tab) { _ in if peek { withAnimation(.easeOut(duration: 0.2)) { peek = false } } }
        // a page closed: the next one opens beside the library again
        .onChange(of: layer.item == nil) { gone in if gone { expanded = false } }
        .sheet(item: $sheet) { s in
            Group {
                switch s {
                case .search: GlobalSearchSheet().presentationDetents([.large])
                case .add: AddMenu().presentationDetents([.medium, .large])
                }
            }
            .environment(\.look, L)
            .environment(\.layoutDirection, Lang.direction)
            .environment(\.locale, Lang.locale).environment(\.calendar, Calendar.greg)
        }
        .onAppear { layer.docked = true }
        .onDisappear { layer.docked = false }
    }
}

// MARK: - the side column: a book's or novel's page beside the library

private struct PadDetail: View {
    @Binding var expanded: Bool
    /// wide because the window is small: no button to put it beside the library
    var fixed = false
    @ObservedObject private var layer = BookLayer.shared
    @ObservedObject private var progress = LayerProgress.shared
    @ObservedObject private var router = Router.shared
    @Environment(\.look) private var L

    var body: some View {
        ZStack(alignment: .top) {
            Color(L.bg).ignoresSafeArea()
            if let it = layer.item {
                // the phone's grammar for a page without a travelling cover: it fades and rises in place, on the
                // layer's own clock (so a pull down at its top closes it, as on the phone)
                PadDetailPage(item: it)
                    .equatable()
                    .id(it)
                    .onAppear { BookLayer.shared.stageAppeared() }
                    .opacity(Double(min(1, progress.p * 1.2)))
                    .offset(y: (1 - progress.p) * 28)
                    .allowsHitTesting(progress.p > 0.9)
            }
        }
        .clipped()
        // wide or beside the library: one round button in the top corner, across from «المكتبة» (at the bottom it sat on
        // the page's own «+» buttons as it scrolled)
        .overlay(alignment: .topTrailing) {
            if layer.item != nil && !fixed {
                Button { withAnimation(.easeInOut(duration: 0.25)) { expanded.toggle() } } label: {
                    Image(systemName: expanded ? "arrow.down.right.and.arrow.up.left" : "arrow.up.left.and.arrow.down.right")
                        .font(.system(size: 16, weight: .semibold)).foregroundStyle(Color(L.ink))
                        .frame(width: JSize.circleHeader, height: JSize.circleHeader)
                        .background(Circle().fill(Color(L.surface)))
                        .overlay(Circle().strokeBorder(Color(L.line), lineWidth: 1))
                        .shadow(color: .black.opacity(0.25), radius: 8, y: 3)
                }
                .buttonStyle(.plain)
                .hoverEffect(.lift)
                .padding(.horizontal, 16).padding(.top, 10)
                .keyboardShortcut(.return, modifiers: [.command])
                .accessibilityLabel(expanded ? "صغّر الصفحة" : "وسّع الصفحة")
            }
        }
        // back on the page closes the column (BookPage and the novel's page ask the layer)
        .environment(\.inBookLayer, true)
        // a page pushed in the tab underneath: the column goes, as the layer does on the phone
        .onChange(of: router.paths[layer.tab]?.count ?? 0) { n in if n > 0 { layer.dismissNow() } }
    }
}

/// The page itself, the same view for the same item: the column is redrawn on every frame of its fade, the page only
/// when its own book changes.
private struct PadDetailPage: View, Equatable {
    let item: BookLayer.Item
    static func == (a: Self, b: Self) -> Bool { a.item == b.item }

    var body: some View {
        switch item {
        case .novel(let n, let b): NovelPageScreen(novelID: n, bookID: b)
        case .book(let b): BookPage(bookID: b)
        }
    }
}

// MARK: - the sidebar

private struct PadSidebar: View {
    @Binding var sheet: PadSheet?
    let hide: () -> Void
    @ObservedObject private var router = Router.shared
    @ObservedObject private var social = SocialStore.shared
    @ObservedObject private var lib = Library.shared
    @ObservedObject private var downloads = Downloads.shared
    @Environment(\.look) private var L
    @State private var unseen = 0
    /// the list a dragged book is over
    @State private var dropOn: String?

    var body: some View {
        ScrollView {
            VStack(alignment: .leading, spacing: JSpace.l) {
                HStack(spacing: 8) {
                    Text("جَليس").font(JFont.display(28, .bold)).foregroundStyle(Color(L.primary))
                    Spacer(minLength: 0)
                    Button(action: hide) {
                        Image(systemName: "sidebar.leading").font(.system(size: 17, weight: .medium)).foregroundStyle(Color(L.ink2))
                            .frame(width: JSize.touch, height: JSize.touch).contentShape(Rectangle())
                    }
                    .buttonStyle(.plain).hoverEffect(.highlight)
                    .accessibilityLabel("أخفِ الشريط الجانبي")
                }

                HStack(spacing: 8) {
                    Button { sheet = .search } label: {
                        HStack(spacing: 8) {
                            Image(systemName: "magnifyingglass").font(.system(size: 15, weight: .medium))
                            Text("ابحث في جليس").font(JFont.body(15))
                            Spacer(minLength: 0)
                            Text("⌘F").font(.system(size: 12, weight: .medium)).foregroundStyle(Color(L.ink2).opacity(0.8))
                                .environment(\.layoutDirection, .leftToRight)
                        }
                        .foregroundStyle(Color(L.ink2))
                        .padding(.horizontal, 12).frame(height: 40)
                        .background(RoundedRectangle(cornerRadius: JRadius.control, style: .continuous).fill(Color(L.bg)))
                        .overlay(RoundedRectangle(cornerRadius: JRadius.control, style: .continuous).strokeBorder(Color(L.line), lineWidth: 1))
                        .contentShape(Rectangle())
                    }
                    .buttonStyle(.plain).hoverEffect(.highlight)
                    .accessibilityLabel("بحث")
                    Button { sheet = .add } label: {
                        Image(systemName: "plus").font(.system(size: 17, weight: .semibold)).foregroundStyle(Color(L.onPrimary))
                            .frame(width: 40, height: 40).background(Circle().fill(Color(L.primary)))
                    }
                    .buttonStyle(.plain).hoverEffect(.lift)
                    .accessibilityLabel("إضافة")
                }

                continueCard

                group("جليس") {
                    tabRow(.library, selected: router.tab == .library && !filtered)
                    tabRow(.notebook)
                    tabRow(.progress, badge: social.waiting > 0 ? "\(social.waiting)" : nil)
                }
                group("الروايات") {
                    tabRow(.browse)
                    tabRow(.updates, badge: unseen > 0 ? "\(unseen)" : nil)
                    tabRow(.downloads, busy: downloads.active)
                    tabRow(.history)
                }
                group("الحالات") {
                    statusRow("reading", "أقرأه الآن", "book")
                    statusRow("want", "أريد قراءته", "bookmark")
                    statusRow("done", "أنهيته", "checkmark.circle")
                }
                let cols = lib.state.allCols
                if !cols.isEmpty {
                    group("قوائمي") {
                        ForEach(cols.keys.sorted(), id: \.self) { c in listRow(c, count: cols[c] ?? 0) }
                    }
                }
            }
            .padding(.horizontal, 14).padding(.top, 8).padding(.bottom, 20)
        }
        .scrollIndicators(.hidden)
        .safeAreaInset(edge: .bottom, spacing: 0) {
            VStack(spacing: 0) {
                Rectangle().fill(Color(L.line)).frame(height: 1)
                tabRow(.settings).padding(.horizontal, 14).padding(.vertical, 8)
            }
            .background(Color(L.surface))
        }
        .background(Color(L.surface).ignoresSafeArea())
        .onAppear(perform: countNew)
        .onChange(of: router.tab) { _ in countNew() }
        .onReceive(NotificationCenter.default.publisher(for: UIApplication.didBecomeActiveNotification)) { _ in countNew() }
    }

    /// the new chapters not yet seen in التحديثات (the number on the app's icon)
    private func countNew() { unseen = router.tab == .updates ? 0 : NewChapters.unseen }

    /// a status or a list is chosen in the library: the library row itself is not the selected one
    private var filtered: Bool {
        let f = lib.state.settings.filter
        return !f.str("col").isEmpty || !["", "all"].contains(f.str("status", "all"))
    }

    // MARK: pieces

    private func group<C: View>(_ title: String, @ViewBuilder _ rows: () -> C) -> some View {
        VStack(alignment: .leading, spacing: 2) {
            Text(title).font(JFont.body(13, .medium)).foregroundStyle(Color(L.ink2))
                .padding(.horizontal, 12).padding(.bottom, 2)
                .accessibilityAddTraits(.isHeader)
            rows()
        }
    }

    private func tabRow(_ t: Router.Tab, selected: Bool? = nil, badge: String? = nil, busy: Bool = false) -> some View {
        let on = selected ?? (router.tab == t)
        return row(icon: t.icon, title: t.title, on: on, badge: badge, busy: busy) {
            if t == .library && filtered && router.tab == .library {
                // back to every book
                LibraryFilters.set("f.status", .string("all")); LibraryFilters.set("f.col", .string(""))
            } else {
                router.select(t)
            }
        }
    }

    private func statusRow(_ k: String, _ title: String, _ icon: String) -> some View {
        let f = lib.state.settings.filter
        let on = router.tab == .library && f.str("col").isEmpty && f.str("status", "all") == k
        let n = lib.state.books.filter { $0.status.rawValue == k }.count
        return row(icon: icon, title: title, on: on, count: n) {
            LibraryFilters.set("f.status", .string(on ? "all" : k)); LibraryFilters.set("f.col", .string(""))
            if router.tab != .library { router.select(.library) }
        }
    }

    private func listRow(_ c: String, count: Int) -> some View {
        let f = lib.state.settings.filter
        let on = router.tab == .library && f.str("col") == c
        let emoji = lib.state.colEmoji(c)
        return row(icon: emoji.isEmpty ? "folder" : nil, emoji: emoji, title: c, on: on || dropOn == c, count: count) {
            LibraryFilters.set("f.col", .string(on ? "" : c)); LibraryFilters.set("f.status", .string("all"))
            if router.tab != .library { router.select(.library) }
        }
        // a book dropped here joins the list
        .onDrop(of: [UTType.plainText, UTType.text], isTargeted: Binding(get: { dropOn == c }, set: { dropOn = $0 ? c : (dropOn == c ? nil : dropOn) })) { _ in
            guard let id = PadDrag.book, let b = lib.state.book(id) else { return false }
            PadDrag.book = nil
            if !b.cols.contains(c) { Lists.toggle(id, c) }
            ToastCenter.shared.show(Lang.tr("انضاف إلى «{}»").replacingOccurrences(of: "{}", with: lib.state.colLabel(c)))
            return true
        }
    }

    private func row(icon: String?, emoji: String = "", title: String, on: Bool, count: Int? = nil, badge: String? = nil, busy: Bool = false,
                     action: @escaping () -> Void) -> some View {
        Button(action: action) {
            HStack(spacing: 12) {
                Group {
                    if let i = icon { Image(systemName: i).font(.system(size: 17, weight: .medium)) } else { Text(emoji).font(.system(size: 16)) }
                }
                .frame(width: 26)
                Text(title).font(JFont.body(16, on ? .semibold : .regular)).lineLimit(1)
                Spacer(minLength: 4)
                if busy { ProgressView().controlSize(.small) }
                if let b = badge {
                    Text(b).font(JFont.body(12, .semibold)).monospacedDigit().foregroundStyle(Color(L.onPrimary))
                        .padding(.horizontal, 7).padding(.vertical, 1).background(Capsule().fill(Color(L.primary)))
                } else if let n = count, n > 0 {
                    Text("\(n)").font(JFont.body(13)).monospacedDigit().foregroundStyle(Color(L.ink2))
                }
            }
            .foregroundStyle(Color(on ? L.primary : L.ink))
            .padding(.horizontal, 12).frame(height: JSize.touch)
            .background(RoundedRectangle(cornerRadius: JRadius.control, style: .continuous).fill(on ? Color(L.primary).opacity(0.16) : Color.clear))
            .contentShape(RoundedRectangle(cornerRadius: JRadius.control, style: .continuous))
        }
        .buttonStyle(.plain)
        .hoverEffect(.highlight)
        .accessibilityLabel(title)
        .accessibilityAddTraits(on ? [.isSelected] : [])
    }

    /// the book read last: its cover, how far, and one tap back into it
    @ViewBuilder private var continueCard: some View {
        if let id = lib.state.lastBookId(), let b = lib.state.book(id), b.status != .done {
            Button { Actions.read(b) } label: {
                HStack(spacing: 12) {
                    BookCover(book: b, radius: 5, marks: false).frame(width: 44)
                        .shadow(color: .black.opacity(0.25), radius: 4, y: 2)
                    VStack(alignment: .leading, spacing: 4) {
                        Text("تابع القراءة").font(JFont.body(12.5, .medium)).foregroundStyle(Color(L.primary))
                        Text(verbatim: b.title).font(JFont.body(15, .semibold)).foregroundStyle(Color(L.ink)).lineLimit(2)
                        if let p = b.pct {
                            HStack(spacing: 6) {
                                JBar(value: p, height: 4)
                                Text(verbatim: Words.pct(p)).font(JFont.body(11.5)).monospacedDigit().foregroundStyle(Color(L.ink2))
                            }
                        }
                    }
                    Spacer(minLength: 0)
                }
                .padding(10)
                .background(RoundedRectangle(cornerRadius: JRadius.card, style: .continuous).fill(Color(L.bg)))
                .overlay(RoundedRectangle(cornerRadius: JRadius.card, style: .continuous).strokeBorder(Color(L.line), lineWidth: 1))
                .contentShape(RoundedRectangle(cornerRadius: JRadius.card, style: .continuous))
            }
            .buttonStyle(.plain)
            .hoverEffect(.lift)
            .accessibilityLabel(Lang.tr("تابع القراءة") + ": " + b.title)
            .contextMenu {
                Button { Actions.read(b) } label: { Label("تابع القراءة", systemImage: "book") }
                Button { BookLayer.shared.open(b.id) } label: { Label("صفحة الكتاب", systemImage: "info.circle") }
            }
            .onDrag { PadDrag.provider(b) }
        }
    }
}

// MARK: - the rail (the sidebar hidden)

private struct PadRail: View {
    static let width: CGFloat = 64
    let expand: () -> Void
    @ObservedObject private var router = Router.shared
    @Environment(\.look) private var L

    var body: some View {
        VStack(spacing: 6) {
            icon("sidebar.leading", "أظهر الشريط الجانبي", on: false, run: expand)
            Rectangle().fill(Color(L.line)).frame(width: 28, height: 1).padding(.vertical, 6)
            ForEach([Router.Tab.library, .notebook, .progress], id: \.self) { t in icon(t.icon, t.title, on: router.tab == t) { router.select(t) } }
            Rectangle().fill(Color(L.line)).frame(width: 28, height: 1).padding(.vertical, 6)
            ForEach(Router.Tab.novels, id: \.self) { t in icon(t.icon, t.title, on: router.tab == t) { router.select(t) } }
            Spacer(minLength: 0)
            icon(Router.Tab.settings.icon, Router.Tab.settings.title, on: router.tab == .settings) { router.select(.settings) }
        }
        .padding(.vertical, 12)
        .frame(width: Self.width)
        .frame(maxHeight: .infinity)
        .background(Color(L.surface).ignoresSafeArea())
    }

    private func icon(_ symbol: String, _ label: String, on: Bool, run: @escaping () -> Void) -> some View {
        Button(action: run) {
            Image(systemName: symbol).font(.system(size: 18, weight: .medium))
                .foregroundStyle(Color(on ? L.primary : L.ink2))
                .frame(width: 46, height: 42)
                .background(RoundedRectangle(cornerRadius: JRadius.control, style: .continuous).fill(on ? Color(L.primary).opacity(0.16) : Color.clear))
                .contentShape(Rectangle())
        }
        .buttonStyle(.plain)
        .hoverEffect(.highlight)
        .accessibilityLabel(label)
        .accessibilityAddTraits(on ? [.isSelected] : [])
    }
}

// MARK: - the keyboard (holding ⌘ lists them)

private struct PadKeys: View {
    @Binding var sheet: PadSheet?
    @Binding var sidebarOn: Bool

    var body: some View {
        ZStack {
            ForEach(Array(Router.Tab.allCases.enumerated()), id: \.element) { i, t in
                key(t.title, KeyEquivalent(Character(String(i + 1)))) { Router.shared.select(t) }
            }
            key("ابحث في جليس", "f") { sheet = .search }
            key("إضافة", "n") { sheet = .add }
            key("الإعدادات", ",") { if Router.shared.tab != .settings { Router.shared.select(.settings) } }
            key("أظهر أو أخفِ الشريط الجانبي", "s", [.command, .control]) {
                withAnimation(.spring(response: 0.38, dampingFraction: 0.9)) { sidebarOn.toggle() }
            }
            key("أغلق صفحة الكتاب", .escape, []) { if BookLayer.shared.isOpen { BookLayer.shared.close() } }
        }
        .frame(width: 0, height: 0)
        .opacity(0)
        .accessibilityHidden(true)
    }

    private func key(_ title: String, _ k: KeyEquivalent, _ m: EventModifiers = .command, _ run: @escaping () -> Void) -> some View {
        Button(title, action: run).keyboardShortcut(k, modifiers: m)
    }
}
