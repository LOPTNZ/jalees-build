import SwiftUI
import UIKit

// The trees as they are seen (2.7): KinLayout says where everyone stands, here they are drawn. A tree wider than its card
// opens at the one it is about, scrolls sideways, and opens whole on a page of its own, pinched like a picture.

/// A character in a tree: the face, the name, and what it is to the one the tree is about.
struct CharNode: View {
    let name: String
    let photo: String?
    var word = ""
    var size: CGFloat = 46
    /// the one the tree is about (or a main character, on the novel's map)
    var ringed = false
    var ghost = false
    var onLines = false
    @Environment(\.look) private var L

    static let width: CGFloat = 84

    init(c: BookCharacter, word: String = "", size: CGFloat = 46, ringed: Bool = false, onLines: Bool = false) {
        name = c.name; photo = c.photo; self.word = word; self.size = size; self.ringed = ringed; self.onLines = onLines
    }
    /// a parent nobody wrote
    init(ghost size: CGFloat) { name = ""; photo = nil; self.size = size; ghost = true }

    var body: some View {
        VStack(spacing: 4) {
            if ghost {
                Text("؟").font(JFont.display(size * 0.42, .bold)).foregroundStyle(Color(L.ink2)).frame(width: size, height: size)
                    .background(Circle().fill(Color(L.surface)))
                    .overlay(Circle().strokeBorder(Color(L.ink2).opacity(0.6), style: StrokeStyle(lineWidth: 1.5, dash: [4, 4])))
                Text("غير مذكور").font(JFont.body(11)).foregroundStyle(Color(L.ink2))
            } else {
                Avatar(name: name, photo: photo, size: size)
                    .overlay(Circle().strokeBorder(Color(L.surface), lineWidth: 2))
                    .overlay(Circle().strokeBorder(ringed ? Color(L.primary) : .clear, lineWidth: 2.5).padding(-4))
                VStack(spacing: 3) {
                    Text(verbatim: name).font(JFont.body(12.5, .semibold)).foregroundStyle(Color(L.ink))
                        .lineLimit(2).multilineTextAlignment(.center).minimumScaleFactor(0.85)
                    if !word.isEmpty {
                        Text(word).font(JFont.body(11, .medium)).foregroundStyle(Color(L.primary)).lineLimit(1).minimumScaleFactor(0.75)
                    }
                }
                .padding(.top, ringed ? 5 : 2).padding(.bottom, 4)
                // the line to the children runs under the words and comes out below them
                .background(Color(L.surface).opacity(onLines ? 1 : 0))
            }
        }
        .frame(width: Self.width)
        .accessibilityElement(children: .combine)
    }
}

/// The lines and the faces, at their real size.
struct KinCanvas: View {
    let graph: KinGraph
    let layout: KinLayout
    let chars: [BookCharacter]
    var focus = ""
    var words: [String: String] = [:]
    let open: (String) -> Void
    @Environment(\.look) private var L

    var body: some View {
        let byID = Dictionary(chars.map { ($0.id, $0) }, uniquingKeysWith: { a, _ in a })
        ZStack(alignment: .topLeading) {
            Canvas { ctx, _ in
                // one stroke for each colour, so lines that share a stretch are not darker there
                var blood: [Int: Path] = [:], married = Path(), loose = Path()
                for l in layout.lines {
                    let p = Self.rounded(l.points)
                    switch l.tie {
                    case .blood: blood[l.tint, default: Path()].addPath(p)
                    case .couple: married.addPath(p)
                    case .looseCouple: loose.addPath(p)
                    }
                }
                for (t, p) in blood.sorted(by: { $0.key < $1.key }) { ctx.stroke(p, with: .color(tint(t)), style: StrokeStyle(lineWidth: 1.6, lineCap: .round, lineJoin: .round)) }
                ctx.stroke(married, with: .color(Color(L.accent)), style: StrokeStyle(lineWidth: 2.2, lineCap: .round))
                ctx.stroke(loose, with: .color(Color(L.accent)), style: StrokeStyle(lineWidth: 1.8, lineCap: .round, dash: [3, 5]))
            }
            .frame(width: layout.size.width, height: layout.size.height)
            ForEach(graph.people, id: \.self) { id in
                if let p = layout.at[id] {
                    Group {
                        if let c = byID[id] {
                            Button { if id != focus { open(id) } } label: {
                                CharNode(c: c, word: words[id] ?? "", ringed: focus.isEmpty ? c.role == "main" : id == focus, onLines: true)
                                    .frame(width: CharNode.width, height: 98, alignment: .top).contentShape(Rectangle())
                            }
                            .buttonStyle(.plain)
                        } else {
                            CharNode(ghost: 46).frame(width: CharNode.width, height: 98, alignment: .top)
                        }
                    }
                    .position(x: p.x, y: p.y + 49)
                }
            }
        }
        .frame(width: layout.size.width, height: layout.size.height)
        .environment(\.layoutDirection, .leftToRight)
    }

    private func tint(_ i: Int) -> Color {
        guard i > 0 else { return Color(L.ink2).opacity(0.65) }
        let hues: [JHue] = [.teal, .violet, .blue, .rose, .green, .coral, .amber]
        return Color(hues[(i - 1) % hues.count].color(dark: L.dark)).opacity(0.85)
    }

    /// Corners turned with a small radius.
    private static func rounded(_ pts: [CGPoint]) -> Path {
        var p = Path()
        guard let a = pts.first else { return p }
        p.move(to: a)
        for i in 1..<max(1, pts.count) {
            if i + 1 < pts.count {
                let r = min(9, hypot(pts[i].x - pts[i - 1].x, pts[i].y - pts[i - 1].y) / 2, hypot(pts[i + 1].x - pts[i].x, pts[i + 1].y - pts[i].y) / 2)
                if r > 0.5 { p.addArc(tangent1End: pts[i], tangent2End: pts[i + 1], radius: r) } else { p.addLine(to: pts[i]) }
            } else { p.addLine(to: pts[i]) }
        }
        return p
    }
}

/// A tree in its card.
struct KinTree: View {
    let graph: KinGraph
    let chars: [BookCharacter]
    var focus = ""
    var words: [String: String] = [:]
    var title = ""
    let open: (String) -> Void
    @Environment(\.look) private var L
    @State private var whole = false

    var body: some View {
        let layout = KinLayout.of(graph)
        GeometryReader { g in
            let fit = min(1, g.size.width / max(1, layout.size.width)), wide = fit < 0.86
            let scale = wide ? 1 : fit
            Group {
                if wide {
                    ScrollViewReader { r in
                        ScrollView(.horizontal, showsIndicators: false) {
                            KinCanvas(graph: graph, layout: layout, chars: chars, focus: focus, words: words, open: open)
                                .background(alignment: .topLeading) {
                                    // where the one it is about stands, to open there
                                    HStack(spacing: 0) {
                                        Color.clear.frame(width: max(0, middle(layout).x - 1))
                                        Color.clear.frame(width: 2).id("here")
                                        Spacer(minLength: 0)
                                    }
                                    .frame(width: layout.size.width, height: 1)
                                    .environment(\.layoutDirection, .leftToRight)
                                }
                        }
                        .environment(\.layoutDirection, .leftToRight)
                        .onAppear { r.scrollTo("here", anchor: .center) }
                    }
                } else {
                    KinCanvas(graph: graph, layout: layout, chars: chars, focus: focus, words: words, open: open)
                        .scaleEffect(scale, anchor: .top)
                        .frame(width: g.size.width, height: layout.size.height * scale, alignment: .top)
                }
            }
        }
        .frame(height: layout.size.height)
        .overlay(alignment: .topLeading) {
            if layout.size.width > UIScreen.main.bounds.width {
                Button { whole = true } label: {
                    Image(systemName: "arrow.up.left.and.arrow.down.right").font(.system(size: 13, weight: .semibold)).foregroundStyle(Color(L.ink))
                        .frame(width: 34, height: 34).background(Circle().fill(Color(L.surface2))).padding(8).contentShape(Rectangle())
                }
                .buttonStyle(.plain)
                .accessibilityLabel("الشجرة كاملة")
                .accessibilityIdentifier("kin-whole")
                .padding(-4)
            }
        }
        .fullScreenCover(isPresented: $whole) {
            KinWhole(graph: graph, layout: layout, chars: chars, focus: focus, words: words, title: title) { id in
                whole = false
                DispatchQueue.main.asyncAfter(deadline: .now() + 0.35) { open(id) }
            }
            .environment(\.look, L)
        }
    }

    private func middle(_ l: KinLayout) -> CGPoint {
        if let p = l.at[focus] { return p }
        if let m = graph.people.first(where: { id in chars.first { $0.id == id }?.role == "main" }), let p = l.at[m] { return p }
        return CGPoint(x: l.size.width / 2, y: 0)
    }
}

/// The whole tree on a page: pinched, moved, tapped twice to fill.
private struct KinWhole: View {
    let graph: KinGraph
    let layout: KinLayout
    let chars: [BookCharacter]
    let focus: String
    let words: [String: String]
    let title: String
    let open: (String) -> Void
    @Environment(\.look) private var L
    @Environment(\.dismiss) private var dismiss

    var body: some View {
        ZStack(alignment: .top) {
            Color(L.surface).ignoresSafeArea()
            ZoomPane(size: CGSize(width: layout.size.width + 40, height: layout.size.height + 40)) {
                KinCanvas(graph: graph, layout: layout, chars: chars, focus: focus, words: words, open: open).padding(20).environment(\.look, L)
            }
            .ignoresSafeArea()
            HStack {
                JCircle(look: L, symbol: "xmark", label: "إغلاق") { dismiss() }
                Spacer()
                Text(title).font(JFont.display(18, .semibold)).foregroundStyle(Color(L.ink)).lineLimit(1)
                Spacer()
                Color.clear.frame(width: 36, height: 36)
            }
            .padding(.horizontal, 16).padding(.vertical, 8)
            .background(Color(L.surface).opacity(0.92).ignoresSafeArea(edges: .top))
            .environment(\.layoutDirection, Lang.direction)
        }
    }
}

/// SwiftUI content in a zooming scroll view, whole at first and in the middle.
private struct ZoomPane<C: View>: UIViewRepresentable {
    let size: CGSize
    @ViewBuilder let content: () -> C

    final class Pane: UIScrollView, UIScrollViewDelegate {
        var host: UIHostingController<C>!
        var size: CGSize = .zero
        private var fitted: CGSize = .zero
        func viewForZooming(in scrollView: UIScrollView) -> UIView? { host.view }
        override func layoutSubviews() {
            super.layoutSubviews()
            if fitted != bounds.size, bounds.width > 0 {
                fitted = bounds.size
                let fit = min((bounds.width) / size.width, (bounds.height - 160) / size.height)
                minimumZoomScale = min(1, fit)
                maximumZoomScale = 2.5
                zoomScale = min(1.2, max(minimumZoomScale, fit))
            }
            middle()
        }
        func scrollViewDidZoom(_ s: UIScrollView) { middle() }
        private func middle() {
            let x = max(0, (bounds.width - contentSize.width) / 2), y = max(70, (bounds.height - contentSize.height) / 2)
            if contentInset.left != x || contentInset.top != y { contentInset = UIEdgeInsets(top: y, left: x, bottom: y, right: x) }
        }
        @objc func twice(_ g: UITapGestureRecognizer) {
            if zoomScale > minimumZoomScale * 1.3 { setZoomScale(minimumZoomScale, animated: true); return }
            let p = g.location(in: host.view), s = max(1, minimumZoomScale * 2)
            zoom(to: CGRect(x: p.x - bounds.width / s / 2, y: p.y - bounds.height / s / 2, width: bounds.width / s, height: bounds.height / s), animated: true)
        }
    }

    func makeUIView(context: Context) -> Pane {
        let p = Pane()
        p.size = size
        p.host = UIHostingController(rootView: content())
        p.host.view.backgroundColor = .clear
        p.host.view.frame = CGRect(origin: .zero, size: size)
        p.addSubview(p.host.view)
        p.contentSize = size
        p.delegate = p
        p.showsHorizontalScrollIndicator = false
        p.showsVerticalScrollIndicator = false
        p.contentInsetAdjustmentBehavior = .never
        p.semanticContentAttribute = .forceLeftToRight
        let t = UITapGestureRecognizer(target: p, action: #selector(Pane.twice(_:)))
        t.numberOfTapsRequired = 2
        p.addGestureRecognizer(t)
        return p
    }
    func updateUIView(_ v: Pane, context: Context) { v.host.rootView = content() }
}

/// The card a tree or a group stands in.
struct KinCard<C: View>: View {
    @ViewBuilder let content: () -> C
    @Environment(\.look) private var L
    var body: some View {
        content()
            .frame(maxWidth: .infinity)
            .background(RoundedRectangle(cornerRadius: JRadius.card, style: .continuous).fill(Color(L.surface)))
            .clipShape(RoundedRectangle(cornerRadius: JRadius.card, style: .continuous))
            .overlay(RoundedRectangle(cornerRadius: JRadius.card, style: .continuous).strokeBorder(Color(L.line), lineWidth: 1))
    }
}

/// One of them and the others around: the one all of these relations are about once, then everyone else with what they are to him.
struct KinHub: View {
    let c: BookCharacter
    let others: [(c: BookCharacter, word: String)]
    let open: (String) -> Void
    @Environment(\.look) private var L

    var body: some View {
        KinCard {
            VStack(alignment: .leading, spacing: 12) {
                Button { open(c.id) } label: {
                    HStack(spacing: 10) {
                        Avatar(name: c.name, photo: c.photo, size: 38)
                        Text(verbatim: c.name).font(JFont.body(15.5, .semibold)).foregroundStyle(Color(L.ink)).lineLimit(1)
                        Spacer(minLength: 0)
                    }
                    .contentShape(Rectangle())
                }
                .buttonStyle(.plain)
                Rectangle().fill(Color(L.line)).frame(height: 1)
                LazyVGrid(columns: [GridItem(.adaptive(minimum: CharNode.width, maximum: 110), spacing: 6, alignment: .top)], alignment: .leading, spacing: 12) {
                    ForEach(others, id: \.c.id) { o in
                        Button { open(o.c.id) } label: { CharNode(c: o.c, word: o.word, size: 42) }.buttonStyle(.plain)
                    }
                }
            }
            .padding(14)
        }
    }
}
