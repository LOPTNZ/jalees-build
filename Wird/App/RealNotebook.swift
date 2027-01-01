import SwiftUI
import UIKit

// «دفتر حقيقي» (his words, 2026-12-06): a notebook before him; what it holds on its cover, on its index, or on dividers at
// its edge; what he chooses opens it, its pages turning to that page. RealNotebook.kt on Android is the same.

/// A page of it.
enum Leaf: String, CaseIterable, Identifiable {
    case index, today, quote, mark, thought, info, word, char, books, search
    var id: String { rawValue }

    var title: String {
        switch self {
        case .index: return "الفهرس"
        case .today: return "صفحة اليوم"
        case .quote: return "اقتباسات"
        case .mark: return "تظليلات"
        case .thought: return "أفكار"
        case .info: return "معلومات"
        case .word: return "كلمات"
        case .char: return "شخصيات"
        case .books: return "دفاتر كتبك"
        case .search: return "بحث"
        }
    }

    var symbol: String {
        switch self {
        case .index: return "list.bullet"
        case .today: return "sparkles"
        case .quote: return "quote.opening"
        case .mark: return "highlighter"
        case .thought: return "lightbulb"
        case .info: return "info.circle"
        case .word: return "character.book.closed"
        case .char: return "person.2"
        case .books: return "books.vertical"
        case .search: return "magnifyingglass"
        }
    }

    var hue: JHue {
        switch self {
        case .today: return .amber
        case .mark: return .coral
        case .thought: return .violet
        case .info: return .blue
        case .word: return .green
        case .char: return .rose
        case .books: return .slate
        default: return .teal
        }
    }

    /// the kind of entry it lists
    var kind: NBEntry.Kind? { [.quote, .mark, .thought, .info, .word, .char].contains(self) ? NBEntry.Kind(rawValue: rawValue) : nil }

    @MainActor func count(_ ix: NBIndex) -> Int? { kind.map(ix.n) ?? (self == .books ? ix.books.count : nil) }
}

/// Sheets in the air: each one's turn, the one with something on its face, and what lies still under them.
struct Flight {
    var sheets: [CGFloat]
    var face: Strips?
    var faced = -1
    /// coming back: the page he leaves, still under them
    var under: UIImage?
}

/// How far it is open, and what is in the air: changed on every frame, so only what moves watches it.
@MainActor
final class BookMotion: ObservableObject {
    @Published var p: CGFloat = 0
    @Published var flight: Flight?
}

/// What lies open, kept while the app is open; it turns to where he asks.
@MainActor
final class OpenNotebook: ObservableObject {
    static let shared = OpenNotebook()
    @Published private(set) var at: Leaf?
    /// the book chosen in the open list, for what the + adds
    var filter = ""
    /// several are being picked on the page: the + steps aside
    @Published var picking = false
    let motion = BookMotion()
    /// the open page's picture, given by what shows it
    var picture: (() -> UIImage?)?
    private(set) var busy = false

    private var link: CADisplayLink?
    private var step: ((Double) -> Void)?
    private var stopped = false
    private var began: CFTimeInterval = 0

    static var rtl: Bool { !Lang.english }

    /// A wide screen shows its index beside every page; a low one (a phone on its side) has no room for a shut notebook:
    /// it lies open.
    @Published private(set) var wide = false
    @Published private(set) var low = false
    static var shape: String { RealBook.style == "cover" && shared.low ? "index" : RealBook.style }
    /// «شكل الدفتر» is open: shown by the tab itself, for a new shape takes away the page it was asked from, and a sheet
    /// shown by that page went with it
    @Published var looking = false
    /// the real notebook is what is on the screen (the bar under it lets its page go on behind it)
    @Published var showing = false
    func fits(_ size: CGSize) {
        // (not laid out yet: taken for a phone on its side, the shut notebook was found open on the day's page)
        guard min(size.width, size.height) > 200 else { return }
        let w = size.width >= 900, l = size.height < 540
        if w != wide { wide = w }
        if l != low { low = l }
        settle()
    }
    /// what lies open is a page this screen has, and lies flat (never in the middle of a turn: it is asked again after it)
    private func settle() {
        guard !busy, let x = at else { return }
        if x != .search, !Self.order.contains(x) {
            // its index, which only a phone on its side shows: upright again, it is shut
            at = Self.first
            if at == nil { motion.flight = nil; motion.p = 0; return }
        }
        if motion.p < 1 { motion.p = 1 }
    }

    /// the pages in their order
    static var order: [Leaf] { (shape == "index" && !shared.wide ? [.index] : []) + [.today, .quote, .mark, .thought, .info, .word, .char, .books] }
    /// where it lies when it is first seen: shut, on its index, or on the day's page
    static var first: Leaf? { ["index": shared.wide ? Leaf.today : .index, "tabs": .today][shape] }

    func clear() {
        link?.invalidate(); link = nil; step = nil
        busy = false
        held = nil
        at = nil
        motion.flight = nil
        motion.p = 0
    }

    func set(_ l: Leaf?) { at = l }

    // MARK: time

    /// `each` is told the milliseconds gone since now, on every frame, until `ms` have.
    private func run(_ ms: Double, _ each: @escaping (Double) -> Void, done: @escaping () -> Void) {
        link?.invalidate()
        if stopped { return }
        if UIAccessibility.isReduceMotionEnabled { each(ms); step = nil; done(); return }
        began = CACurrentMediaTime()
        step = { [weak self] t in
            if t >= ms { self?.link?.invalidate(); self?.link = nil; self?.step = nil; each(ms); done() } else { each(t) }
        }
        let l = CADisplayLink(target: self, selector: #selector(tick))
        l.add(to: .main, forMode: .common)
        link = l
    }

    @objc private func tick(_ l: CADisplayLink) { step?((l.targetTimestamp - began) * 1000) }

    /// a page just put in is drawn first
    private func afterDrawn(_ f: @escaping () -> Void) { DispatchQueue.main.async { DispatchQueue.main.async { DispatchQueue.main.asyncAfter(deadline: .now() + 0.02, execute: f) } } }

    private static func smooth(_ v: Double) -> CGFloat { let x = min(1, max(0, v)); return CGFloat(x * x * (3 - 2 * x)) }
    /// quick to start, slow to settle
    private static func ease(_ v: Double) -> CGFloat {
        let x = min(1, max(0, v))
        if x < 0.35 { return CGFloat(2.2 * x * x) }
        let left = 1 - x, rest = 0.7305 / 0.274625     // (what is left at 0.35, over what its cube is there)
        return CGFloat(1 - left * left * left * rest)
    }

    // MARK: going

    func go(_ to: Leaf?) {
        guard !busy else { return }
        let from = at, slow = RealBook.slow
        if to == from && (to == nil) == (motion.p < 0.5) { return }
        busy = true
        let end = { [self] in motion.flight = nil; busy = false; settle(); Haptics.play("sel") }
        guard let to = to else {
            let whole = 760 * slow
            run(whole, { [self] t in motion.p = 1 - Self.ease(t / whole) }, done: { [self] in at = nil; end() })
            return
        }
        if from == nil {
            at = to
            let n = 2 + min(8, max(0, Self.order.firstIndex(of: to) ?? 0)) / 2
            motion.flight = Flight(sheets: Array(repeating: 0, count: n))
            let one = 520.0, gap = 85.0, late = 330.0, whole = max(980, late + one + gap * Double(n - 1))
            afterDrawn { [self] in
                run(whole * slow, { [self] ms in
                    let t = ms / slow
                    motion.p = Self.ease(t / 980)
                    let sheets: [CGFloat] = (0..<n).map { (j: Int) -> CGFloat in Self.smooth((t - late - Double(j) * gap) / one) }
                    motion.flight = Flight(sheets: sheets)
                }, done: end)
            }
            return
        }
        let o = [Leaf.search] + Self.order, d = (o.firstIndex(of: to) ?? 0) - (o.firstIndex(of: from!) ?? 0)
        turn(to, forward: d > 0, n: min(5, max(1, abs(d))), slow: slow, end: end)
    }

    /// `n` sheets go over, the first with the page he leaves on it; or come back, the last with the page he comes to.
    private func turn(_ to: Leaf, forward: Bool, n: Int, slow: Double, end: @escaping () -> Void) {
        let leaving = picture?(), one = 560.0, gap = 78.0, whole = one + gap * Double(n - 1)
        let sheets: (Double) -> [CGFloat] = { ms in
            (0..<n).map { (j: Int) -> CGFloat in
                let v: CGFloat = Self.smooth((ms - Double(j) * gap) / one)
                return forward ? v : 1 - v
            }
        }
        let gone = forward ? Strips(leaving, rtl: Self.rtl) : nil
        motion.flight = Flight(sheets: forward ? sheets(0) : Array(repeating: 1, count: n), face: gone, faced: forward ? 0 : n - 1, under: forward ? nil : leaving)
        at = to
        afterDrawn { [self] in
            let face = forward ? gone : Strips(picture?(), rtl: Self.rtl)
            run(whole * slow, { [self] ms in motion.flight = Flight(sheets: sheets(ms / slow), face: face, faced: forward ? 0 : n - 1, under: forward ? nil : leaving) }, done: end)
        }
    }

    /// (pictures) opening or turning to a page, stopped at a moment of it
    func still(_ to: Leaf, _ t: CGFloat, turning: Bool) {
        link?.invalidate(); link = nil; step = nil
        stopped = true
        let leaving = turning ? Strips(picture?(), rtl: Self.rtl) : nil
        busy = true
        at = to
        if turning {
            motion.flight = Flight(sheets: [t, t * 0.62, t * 0.3], face: leaving, faced: 0)
        } else {
            motion.p = t
            motion.flight = Flight(sheets: [max(0, t * 1.5 - 0.5), max(0, t * 1.2 - 0.5), 0])
        }
    }

    // MARK: a page held by his finger

    private var held: (to: Leaf, from: Leaf, forward: Bool, face: Strips?, under: UIImage?)?
    private var heldT: CGFloat = 0

    /// It follows the finger; true when there is a page that way.
    func hold(forward: Bool) -> Bool {
        let o = Self.order
        guard !busy, let from = at, let i = o.firstIndex(of: from), o.indices.contains(i + (forward ? 1 : -1)) else { return false }
        busy = true
        let to = o[i + (forward ? 1 : -1)], leaving = picture?()
        held = (to, from, forward, forward ? Strips(leaving, rtl: Self.rtl) : nil, forward ? nil : leaving)
        move(0)
        at = to
        if !forward { afterDrawn { [self] in held?.face = Strips(picture?(), rtl: Self.rtl); if held != nil { show() } } }
        return true
    }

    /// `part`: how much of the page's width the finger has gone, the way it turns
    func move(_ part: CGFloat) {
        guard let h = held else { return }
        let t = min(1, max(0, part / 1.15))
        heldT = h.forward ? t : 1 - t
        show()
    }

    private func show() { if let h = held { motion.flight = Flight(sheets: [heldT], face: h.face, faced: 0, under: h.under) } }

    /// Let go: it goes over, or falls back.
    func letGo(part: CGFloat, speed: CGFloat) {
        guard let h = held else { return }
        let over = abs(speed) > 500 ? speed > 0 : part > 0.38, goal: CGFloat = over == h.forward ? 1 : 0, from = heldT
        let ms = 90 + 420 * Double(abs(goal - from))
        run(ms, { [self] t in let left: Double = 1 - min(1, t / ms); heldT = from + (goal - from) * CGFloat(1 - pow(left, 2.2)); show() }, done: { [self] in
            if !over { at = h.from }
            held = nil
            let finish = { [self] in motion.flight = nil; busy = false; settle(); Haptics.play("sel") }
            // fallen back: the page he had is there again before what covers it goes
            if over { finish() } else { afterDrawn(finish) }
        })
    }
}

// MARK: - the notebook on the screen

/// Where it lies: shut in the middle; open with its spine at the edge of the screen, or in the middle of a wide one,
/// where both its pages show.
private struct Stage {
    let size: CGSize, top: CGFloat, rtl: Bool, style: String
    let shut: CGRect, page: CGRect, spread: Bool

    init(_ size: CGSize, top: CGFloat, rtl: Bool, style: String) {
        self.size = size; self.top = top; self.rtl = rtl; self.style = style
        let w = size.width, h = size.height
        spread = w >= 900 && style != "tabs"
        let edge: CGFloat = style == "tabs" ? 38 : 10, head = top + 56, room = max(120, h - head - 150)
        let tall: CGFloat = min(room, 620), sw: CGFloat = min(w - 72, tall / 1.46, 400), sh: CGFloat = min(tall, sw * 1.56)
        shut = CGRect(x: (w - sw) / 2, y: head + (room - sh) / 2, width: sw, height: sh)
        let pw: CGFloat = spread ? min(w / 2 - 24, 720) : min(w - edge, 760)
        let spine: CGFloat
        if spread { spine = w / 2 } else if w > 800 { spine = rtl ? (w + pw) / 2 : (w - pw) / 2 } else { spine = rtl ? w : 0 }
        page = CGRect(x: rtl ? spine - pw : spine, y: top + 6, width: pw, height: h - top + 30)
    }

    func now(_ p: CGFloat) -> CGRect {
        func m(_ a: CGFloat, _ b: CGFloat) -> CGFloat { a + (b - a) * p }
        return CGRect(x: m(shut.minX, page.minX), y: m(shut.minY, page.minY), width: m(shut.width, page.width), height: m(shut.height, page.height))
    }
    /// the page across the spine, on a wide screen
    func beside(_ r: CGRect) -> CGRect { CGRect(x: rtl ? r.maxX : r.minX - r.width, y: r.minY, width: r.width, height: r.height) }
}

/// The notebook: `page` writes what is on a page; the rest (search, its look) is asked outside.
struct RealNotebook<Page: View>: View {
    let ix: NBIndex
    let style: String
    let review: () -> Void
    let openLook: () -> Void
    @ViewBuilder let page: (Leaf) -> Page
    @ObservedObject private var book = OpenNotebook.shared
    @Environment(\.look) private var L

    var body: some View {
        let rtl = OpenNotebook.rtl, binding = Binding1.of(RealBook.cover), paper = RealBook.paperLook(L), sheet = RealBook.paper
        GeometryReader { g in
            let st = Stage(g.size, top: Screen.topInset, rtl: rtl, style: style)
            ZStack(alignment: .topLeading) {
                Color(L.bg)
                RadialGradient(colors: [Color(L.primary.mixed(with: L.bg, 0.80)), Color(L.bg)], center: UnitPoint(x: 0.5, y: 0.42), startRadius: 0, endRadius: max(g.size.width, g.size.height) * 0.62)
                Boards(motion: book.motion, st: st, binding: binding, paper: paper, app: L)
                if st.spread { Beside(motion: book.motion, st: st) { IndexPage(ix: ix, now: book.at, top: 40, review: review).environment(\.look, paper).environment(\.layoutDirection, Lang.direction) } }
                if let at = book.at {
                    OpenPage(motion: book.motion, st: st) {
                        PageHost(content: AnyView(
                            ZStack {
                                Color(paper.bg)
                                Canvas { c, s in Binder.print(c, s, paper, paper: sheet, rtl: rtl) }
                                page(at).environment(\.look, paper).id(at)
                            }
                            .environment(\.look, paper).environment(\.layoutDirection, Lang.direction).environment(\.colorScheme, paper.dark ? .dark : .light).ignoresSafeArea()), rtl: rtl)
                    }
                }
                Turning(motion: book.motion, st: st, paper: paper, sheet: sheet)
                if style == "tabs" { Dividers(motion: book.motion, st: st, at: book.at, paper: paper) }
                Cover(motion: book.motion, st: st, ix: ix, binding: binding, paper: paper)
                TopButtons(motion: book.motion, top: st.top, search: !ix.all.isEmpty, openLook: openLook)
            }
            // everything here is placed by the screen's own left and right
            .environment(\.layoutDirection, .leftToRight)
            .frame(width: g.size.width, height: g.size.height)
            .clipped()
            .onAppear { book.fits(g.size) }
            .onChange(of: g.size) { s in book.fits(s) }
        }
        .ignoresSafeArea()
        // the index and the dividers: it opens by itself, the first time it is seen
        .onAppear { book.showing = true; begin() }
        .onDisappear { book.showing = false }
        .onChange(of: style) { _ in begin() }
        .onChange(of: book.low) { _ in begin() }
    }

    private func begin() {
        if book.at == nil, let f = OpenNotebook.first {
            DispatchQueue.main.asyncAfter(deadline: .now() + 0.26) { if book.at == nil, OpenNotebook.first == f { book.go(f) } }
        }
    }
}

/// Under everything: its shadow, the board and the edges of its pages.
private struct Boards: View {
    @ObservedObject var motion: BookMotion
    let st: Stage, binding: Binding1, paper: JLook, app: JLook

    var body: some View {
        let p = motion.p, r = st.now(p)
        ZStack(alignment: .topLeading) {
            if p < 1 {
                RoundedRectangle(cornerRadius: 10, style: .continuous).fill(binding.b)
                    .frame(width: r.width, height: r.height)
                    .shadow(color: .black.opacity((app.dark ? 0.6 : 0.34) * (1 - p)), radius: 24, x: 0, y: 20)
                    .offset(x: r.minX, y: r.minY)
            }
            Canvas { c, _ in
                Binder.block(c, r, binding, paper: paper, rtl: st.rtl, u: 1, ribbon: true)
                if st.spread && p > 0.55 {
                    let o = st.beside(r), f = min(1, (p - 0.55) / 0.45)
                    Binder.block(c, o, binding, paper: paper, rtl: !st.rtl, u: 1, ribbon: false, fade: f)
                    var d = c
                    d.opacity = f
                    d.fill(Path(roundedRect: o, cornerRadius: 3), with: .color(Color(paper.bg)))
                    Binder.gutter(d, o, rtl: !st.rtl)
                }
            }
        }
        .allowsHitTesting(false)
    }
}

/// On a wide screen its first page stays beside the one he reads.
private struct Beside<C: View>: View {
    @ObservedObject var motion: BookMotion
    let st: Stage
    @ViewBuilder let content: () -> C
    var body: some View {
        let r = st.beside(st.page)
        if motion.p > 0.55 {
            content().frame(width: r.width, height: r.height).offset(x: r.minX, y: r.minY).opacity(min(1, max(0, (motion.p - 0.6) / 0.4)))
        }
    }
}

/// The open page, as big as the notebook is at this moment.
private struct OpenPage<C: View>: View {
    @ObservedObject var motion: BookMotion
    let st: Stage
    @ViewBuilder let content: () -> C
    var body: some View {
        let r = st.now(motion.p), k = r.width / st.page.width, anchor = UnitPoint(x: st.rtl ? 1 : 0, y: 0)
        content()
            .frame(width: st.page.width, height: st.page.height)
            .clipShape(PageShape(rtl: st.rtl, tall: r.height / k))
            .scaleEffect(k, anchor: anchor)
            .offset(x: st.page.minX + (st.rtl ? r.maxX - st.page.maxX : r.minX - st.page.minX), y: r.minY)
    }
}
private struct PageShape: Shape {
    let rtl: Bool, tall: CGFloat
    func path(in r: CGRect) -> Path { Binder.corners(CGRect(x: 0, y: 0, width: r.width, height: tall), tl: rtl ? 16 : 3, tr: rtl ? 3 : 16, br: 0, bl: 0) }
}

/// The sheets in the air.
private struct Turning: View {
    @ObservedObject var motion: BookMotion
    let st: Stage, paper: JLook, sheet: String
    var body: some View {
        if let f = motion.flight {
            let r = st.now(motion.p), whole = motion.p < 1 || st.spread
            Canvas { c, _ in
                if let u = f.under { var d = c; d.clip(to: Path(r)); d.draw(Image(uiImage: u), in: r) }
                // the top one is drawn last: the first to go, or the last to come
                let order = f.under == nil ? Array(f.sheets.indices.reversed()) : Array(f.sheets.indices)
                for i in order where f.sheets[i] < 1 || whole {
                    Binder.sheet(c, Bend(f.sheets[i]), page: r, rtl: st.rtl, look: paper, paper: sheet, front: i == f.faced ? f.face : nil)
                }
            }
            .allowsHitTesting(true)
        }
    }
}

/// The cover, turning on its spine.
private struct Cover: View {
    @ObservedObject var motion: BookMotion
    let st: Stage, ix: NBIndex, binding: Binding1, paper: JLook

    var body: some View {
        let p = motion.p
        if p < 0.999 {
            let r = st.now(p), s = st.shut, angle = min(1, p / 0.82) * 178, side: CGFloat = st.rtl ? 1 : 0, rtl = st.rtl, ornament = RealBook.ornament
            ZStack {
                if angle < 90 {
                    if let art = CoverArt.picture(binding, ornament: ornament, rtl: rtl, size: s.size, u: 1) { Image(uiImage: art).resizable() }
                    Group { if st.style == "cover" { OnCover(ix: ix, b: binding) } else { CoverName(b: binding, k: min(1, s.width / 330)) } }
                        .environment(\.layoutDirection, Lang.direction)
                        .allowsHitTesting(p < 0.02)
                    if RealBook.band { Canvas { c, size in Binder.elastic(c, CGRect(origin: .zero, size: size), binding, rtl: rtl, u: 1, away: min(1, p * 6)) }.allowsHitTesting(false) }
                } else {
                    RoundedRectangle(cornerRadius: 8, style: .continuous).fill(Color(paper.bg.mixed(with: UIColor(binding.a), 0.10)))
                }
            }
            .frame(width: s.width, height: s.height)
            .rotation3DEffect(.degrees(Double(angle) * (rtl ? 1 : -1)), axis: (x: 0, y: 1, z: 0), anchor: UnitPoint(x: side, y: 0.5), perspective: 0.42)
            .scaleEffect(x: r.width / s.width, y: r.height / s.height, anchor: UnitPoint(x: side, y: 0.5))
            .offset(x: s.minX + (rtl ? r.maxX - s.maxX : r.minX - s.minX), y: s.minY + r.midY - s.midY)
            .opacity(st.spread ? Double(1 - min(1, max(0, (p - 0.8) / 0.2))) : 1)
        }
    }
}

/// Over the shut notebook: what is running, search, and how it looks.
private struct TopButtons: View {
    @ObservedObject var motion: BookMotion
    let top: CGFloat, search: Bool, openLook: () -> Void
    @Environment(\.look) private var L
    var body: some View {
        if motion.p < 0.5 {
            HStack(spacing: 10) {
                HeaderSessionChip()
                Spacer()
                if search { JCircle(look: L, symbol: "magnifyingglass", label: "ابحث في دفترك") { OpenNotebook.shared.go(.search) }.accessibilityIdentifier("nb-search") }
                JCircle(look: L, symbol: "paintbrush", label: "شكل الدفتر", action: openLook).accessibilityIdentifier("nb-look")
            }
            .padding(.horizontal, 16).padding(.top, top + 8)
            .opacity(1 - Double(motion.p) * 2)
            .environment(\.layoutDirection, Lang.direction)
        }
    }
}

// MARK: - what is on the cover

private struct Gilt: View {
    let b: Binding1, size: CGFloat
    var body: some View {
        Text("دفتري").font(JFont.display(size / JFont.scale, .bold)).lineLimit(1).minimumScaleFactor(0.6)
            .foregroundStyle(LinearGradient(gradient: b.gilt, startPoint: .topLeading, endPoint: .bottomTrailing))
            .shadow(color: .black.opacity(b.id == "cream" ? 0 : 0.45), radius: 1.5, y: 1)
    }
}
/// a small star between two lines
struct GiltMark: View {
    let b: Binding1
    var body: some View {
        HStack(spacing: 8) {
            Rectangle().fill(b.foil2.opacity(0.8)).frame(width: 38, height: 1)
            Canvas { c, s in c.fill(Binder.star(CGPoint(x: s.width / 2, y: s.height / 2), s.width / 2), with: .color(b.foil)) }.frame(width: 9, height: 9)
            Rectangle().fill(b.foil2.opacity(0.8)).frame(width: 38, height: 1)
        }
        .accessibilityHidden(true)
    }
}
private struct CoverName: View {
    let b: Binding1, k: CGFloat
    var body: some View { VStack(spacing: 10 * k) { Gilt(b: b, size: 46 * k); if k > 0.6 { GiltMark(b: b) } }.padding(.leading, 24).padding(.bottom, 50 * k) }
}

/// What it holds, stamped on its cover: each opens it there.
private struct OnCover: View {
    let ix: NBIndex, b: Binding1
    var body: some View {
        let rows = OpenNotebook.order.filter { $0 != .index }
        VStack(spacing: 0) {
            Gilt(b: b, size: 38)
            GiltMark(b: b).padding(.top, 4).padding(.bottom, 10)
            ForEach(Array(rows.enumerated()), id: \.element) { i, x in
                let n = x.count(ix)
                Button { Haptics.play("sel"); OpenNotebook.shared.go(x) } label: {
                    HStack(spacing: 11) {
                        Image(systemName: x.symbol).font(.system(size: 15, weight: .medium)).foregroundStyle(b.foil).frame(width: 22)
                        Text(x.title).font(JFont.body(15.5 / JFont.scale, .medium)).foregroundStyle(b.ink).lineLimit(1)
                        Spacer(minLength: 4)
                        if let n = n { Text(verbatim: "\(n)").font(JFont.body(13.5 / JFont.scale, .medium)).foregroundStyle(b.ink.opacity(n > 0 ? 0.75 : 0.4)).monospacedDigit() }
                    }
                    .frame(maxWidth: .infinity, maxHeight: .infinity)
                    .contentShape(Rectangle())
                    .overlay(alignment: .bottom) { if i < rows.count - 1 { Rectangle().fill(b.foil.opacity(0.26)).frame(height: 0.7) } }
                }
                .buttonStyle(NBPress())
                .accessibilityElement(children: .ignore)
                .accessibilityLabel(Text(x.title))
                .accessibilityValue(Text(verbatim: n.map { "\($0)" } ?? ""))
                .accessibilityAddTraits(.isButton)
                .accessibilityIdentifier("nb-cover-" + x.rawValue)
            }
        }
        .padding(.leading, 46).padding(.trailing, RealBook.band ? 44 : 30).padding(.top, 30).padding(.bottom, 26)
    }
}

// MARK: - its index, and its dividers

/// «الفهرس»: what it holds, line by line, dots to the number.
struct IndexPage: View {
    let ix: NBIndex
    /// the page open beside it, on a wide screen
    var now: Leaf? = nil
    var top: CGFloat = 14
    /// its own search and look buttons (alone on the screen)
    var openLook: (() -> Void)? = nil
    let review: () -> Void
    @Environment(\.look) private var L

    var body: some View {
        ScrollView {
            VStack(alignment: .leading, spacing: 0) {
                ZStack(alignment: .top) {
                    VStack(spacing: 8) { Text("الفهرس").font(JFont.display(27, .bold)).foregroundStyle(Color(L.ink)).accessibilityAddTraits(.isHeader); GiltMark(b: .ornament(L)) }.frame(maxWidth: .infinity).padding(.top, 6)
                    if let look = openLook {
                        HStack {
                            head("magnifyingglass", "ابحث في دفترك", "nb-search") { OpenNotebook.shared.go(.search) }
                            Spacer()
                            head("paintbrush", "شكل الدفتر", "nb-look", look)
                        }
                        .padding(.horizontal, -12)
                    }
                }
                .padding(.bottom, 14)
                if openLook != nil { HeaderSessionChip().frame(maxWidth: .infinity).padding(.bottom, 8) }
                ForEach([Leaf.today, .quote, .mark, .thought, .info, .word, .char]) { x in row(x.symbol, Text(x.title), x.count(ix).map { "\($0)" } ?? "", now == x, "nb-index-" + x.rawValue) { OpenNotebook.shared.go(x) } }
                let w = ix.words()
                if w.total > 0 { row("rectangle.on.rectangle", Text("مراجعة الكلمات"), "\(Library.shared.state.settings.raw.str("review", "srs") == "srs" ? w.due : w.total)", false, "nb-index-review", review) }
                if !ix.books.isEmpty {
                    Text("دفاتر كتبك").font(JFont.display(19)).foregroundStyle(Color(L.ink)).padding(.top, 22).padding(.bottom, 4).accessibilityAddTraits(.isHeader)
                    ForEach(ix.books) { b in row(nil, Text(verbatim: b.title), "\(b.total)", false, "nb-index-book-" + b.id) { Router.shared.push(.notebook(b.id, ""), in: .notebook) } }
                }
            }
            .padding(.horizontal, 30).padding(.top, top).padding(.bottom, 190)
        }
    }

    private func head(_ s: String, _ t: String, _ id: String, _ run: @escaping () -> Void) -> some View {
        Button(action: run) { Image(systemName: s).font(.system(size: 18, weight: .semibold)).foregroundStyle(Color(L.primary)).frame(width: 44, height: 44).contentShape(Rectangle()) }
            .buttonStyle(.plain).accessibilityLabel(Text(t)).accessibilityIdentifier(id)
    }

    private func row(_ symbol: String?, _ title: Text, _ n: String, _ on: Bool, _ id: String, _ run: @escaping () -> Void) -> some View {
        Button { Haptics.play("sel"); run() } label: {
            HStack(alignment: .firstTextBaseline, spacing: 9) {
                if let s = symbol { Image(systemName: s).font(.system(size: 15, weight: .medium)).foregroundStyle(Color(on ? L.primary : L.ink2)).frame(width: 22) }
                title.font(JFont.body(16.5, on ? .semibold : .medium)).foregroundStyle(Color(on ? L.primary : L.ink)).lineLimit(1).layoutPriority(1)
                if n.isEmpty { Spacer(minLength: 0) } else {
                    Line().stroke(Color(L.ink2).opacity(0.45), style: StrokeStyle(lineWidth: 1.8, lineCap: .round, dash: [0.1, 5.5])).frame(height: 2).frame(minWidth: 20)
                    Text(verbatim: n).font(JFont.body(15, .medium)).foregroundStyle(Color(on ? L.primary : L.ink2)).monospacedDigit().layoutPriority(2)
                }
            }
            .frame(minHeight: 46)
            .contentShape(Rectangle())
        }
        .buttonStyle(NBPress())
        .accessibilityElement(children: .ignore)
        .accessibilityLabel(title)
        .accessibilityValue(Text(verbatim: n))
        .accessibilityAddTraits(on ? [.isButton, .isSelected] : .isButton)
        .accessibilityIdentifier(id)
    }

    private struct Line: Shape { func path(in r: CGRect) -> Path { var p = Path(); p.move(to: .init(x: 0, y: r.midY)); p.addLine(to: .init(x: r.maxX, y: r.midY)); return p } }
}

/// The dividers at its edge, each kind its own colour; the open one comes out of the page.
private struct Dividers: View {
    @ObservedObject var motion: BookMotion
    let st: Stage, at: Leaf?, paper: JLook

    var body: some View {
        let l = OpenNotebook.order, low = st.size.height < 540, h = min(66, (st.page.height - (low ? 150 : 230)) / CGFloat(l.count)), from: CGFloat = low ? 34 : 62, rtl = st.rtl
        if motion.p > 0.3 {
            ZStack(alignment: .topLeading) {
                ForEach(Array(l.enumerated()), id: \.element) { i, x in
                    let on = x == at, out: CGFloat = on ? 36 : 30, c = x.hue.color(dark: true), deep = c.mixed(with: UIColor(hex: "#0e1614"), 0.42), f = on ? paper.bg : c, e = on ? paper.bg : deep
                    Button { Haptics.play("sel"); OpenNotebook.shared.go(x) } label: {
                        Image(systemName: x.symbol).font(.system(size: on ? 17 : 15, weight: .semibold)).foregroundStyle(Color(on ? (paper.dark ? c : deep) : UIColor(hex: "#0b1512")))
                            .frame(width: out + 6, height: h - 5)
                            .background(LinearGradient(colors: rtl ? [Color(f), Color(e)] : [Color(e), Color(f)], startPoint: .leading, endPoint: .trailing))
                            .clipShape(DividerShape(rtl: rtl))
                            .contentShape(Rectangle())
                    }
                    .buttonStyle(.plain)
                    .accessibilityLabel(Text(x.title))
                    .accessibilityAddTraits(on ? .isSelected : [])
                    .accessibilityIdentifier("nb-tab-" + x.rawValue)
                    .offset(x: rtl ? st.page.minX - out : st.page.maxX - 6, y: st.page.minY + from + h * CGFloat(i))
                    .animation(.spring(response: 0.3, dampingFraction: 0.72), value: on)
                }
            }
            .opacity(Double(min(1, (motion.p - 0.3) / 0.7)))
        }
    }
    private struct DividerShape: Shape { let rtl: Bool; func path(in r: CGRect) -> Path { Binder.corners(r, tl: rtl ? 11 : 0, tr: rtl ? 0 : 11, br: rtl ? 0 : 11, bl: rtl ? 11 : 0) } }
}

// MARK: - the page's own view: it can be pictured, and turned with a finger

private struct PageHost: UIViewControllerRepresentable {
    let content: AnyView
    let rtl: Bool

    func makeUIViewController(context: Context) -> Holder { Holder(content) }
    func updateUIViewController(_ h: Holder, context: Context) { h.host.rootView = content; h.rtl = rtl }

    final class Holder: UIViewController, UIGestureRecognizerDelegate {
        let host: UIHostingController<AnyView>
        var rtl = true
        private var forward = true

        init(_ c: AnyView) {
            host = UIHostingController(rootView: c)
            super.init(nibName: nil, bundle: nil)
        }
        required init?(coder: NSCoder) { nil }

        override func viewDidLoad() {
            super.viewDidLoad()
            view.backgroundColor = .clear
            addChild(host)
            host.view.backgroundColor = .clear
            host.view.frame = view.bounds
            host.view.autoresizingMask = [.flexibleWidth, .flexibleHeight]
            view.addSubview(host.view)
            host.didMove(toParent: self)
            let pan = UIPanGestureRecognizer(target: self, action: #selector(panned))
            pan.delegate = self
            pan.maximumNumberOfTouches = 1
            view.addGestureRecognizer(pan)
            OpenNotebook.shared.picture = { [weak self] in self?.picture() }
        }

        private func picture() -> UIImage? {
            guard view.bounds.width > 1 else { return nil }
            let f = UIGraphicsImageRendererFormat()
            f.scale = min(2, UIScreen.main.scale)
            f.opaque = true
            return UIGraphicsImageRenderer(bounds: view.bounds, format: f).image { _ in view.drawHierarchy(in: view.bounds, afterScreenUpdates: true) }
        }

        /// sideways only, and never over something that itself moves sideways (the day's passages, a row of chips)
        func gestureRecognizerShouldBegin(_ g: UIGestureRecognizer) -> Bool {
            guard let p = g as? UIPanGestureRecognizer else { return true }
            let v = p.velocity(in: view)
            guard abs(v.x) > abs(v.y) * 1.3 else { return false }
            var u = view.hitTest(p.location(in: view), with: nil)
            while let x = u, x !== view { if let s = x as? UIScrollView, s.isScrollEnabled, s.contentSize.width > s.bounds.width + 2 { return false }; u = x.superview }
            forward = (v.x > 0) == rtl
            return OpenNotebook.shared.hold(forward: forward)
        }

        @objc private func panned(_ p: UIPanGestureRecognizer) {
            let w = max(1, view.bounds.width), way: CGFloat = (forward == rtl) ? 1 : -1, part = max(0, p.translation(in: view).x * way / w)
            switch p.state {
            case .began, .changed: OpenNotebook.shared.move(part)
            case .ended: OpenNotebook.shared.letGo(part: part, speed: p.velocity(in: view).x * way)
            case .cancelled, .failed: OpenNotebook.shared.letGo(part: 0, speed: 0)
            default: break
            }
        }
    }
}
