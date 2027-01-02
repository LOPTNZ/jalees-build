import SwiftUI
import UIKit

// The real notebook's make (his order of 2026-12-06 and 2026-12-23: «دفتر حقيقي… جميل جدا»): its cover, its paper, and a
// sheet of it turning. All of it drawn, in Jalees's own colours and ornaments (Binding.kt on Android is the same).

/// How it is made, as he chose: kept with the settings, and so in the backup.
@MainActor
enum RealBook {
    private static var raw: JSONObject { Library.shared.state.settings.raw.obj("nb") }
    static func set(_ k: String, _ v: String) { Library.shared.change { st in var o = st.settings.raw.obj("nb"); o.set(k, v); st.settings.raw["nb"] = .object(o) } }
    static func set(_ k: String, _ v: Bool) { Library.shared.change { st in var o = st.settings.raw.obj("nb"); o.set(k, v); st.settings.raw["nb"] = .object(o) } }
    /// list (as it was), cover (what it holds is on its cover), index (on its first page), tabs (dividers on its edge)
    static var style: String { raw.str("style", "list") }
    /// (2027-01-02, his word) the real notebook is asked for in the settings; till then the notebook is as it always was.
    static var on: Bool { style != "list" }
    /// Turned off, it keeps the shape and the make he gave it for the next time.
    static func turn(_ want: Bool) {
        guard want != on else { return }
        if want { set("style", raw.str("last", "cover")) } else { set("last", style); set("style", "list") }
    }
    static var cover: String { raw.str("cover", "app") }
    /// star (a lattice of eight-pointed stars), frame, plain
    static var ornament: String { raw.str("ornament", "star") }
    /// plain, lines, dots
    static var paper: String { raw.str("paper", "plain") }
    /// auto (as the app is), cream, white, night
    static var tone: String { raw.str("tone", "auto") }
    static var band: Bool { raw.bool("band", true) }
    /// calm, normal, quick
    static var pace: String { raw.str("pace", "normal") }
    static var slow: Double { ["calm": 1.4, "quick": 0.62][pace] ?? 1 }

    /// The paper's colours, with what is written on it.
    static func paperLook(_ app: JLook) -> JLook {
        let s = Library.shared.state.settings
        let dark = tone == "auto" ? app.dark : tone == "night"
        var raw = s.raw
        raw.set("theme", dark ? "dark" : "light")
        var l = Theme.look(Settings(raw), systemDark: dark)
        func c(_ x: String) -> UIColor { UIColor(hex: x) }
        if dark {
            l.bg = c("#18231f"); l.surface = c("#1f2c28"); l.surface2 = c("#293833"); l.line = c("#34463f")
        } else if tone == "white" {
            l.bg = c("#fdfdfb"); l.surface = c("#ffffff"); l.surface2 = c("#eef1ee"); l.line = c("#dadfdb")
        } else {
            l.bg = c("#fbf6ea"); l.surface = c("#fffdf6"); l.surface2 = c("#f1e9d6"); l.line = c("#e2d7be")
            l.ink = c("#23281f"); l.ink2 = c("#655f4d")
        }
        return l
    }
}

/// A cover's cloth (`a` where the light falls, `b` away from it), its gilding, and the words on it.
struct Binding1: Identifiable {
    let id: String, name: String
    let a: Color, b: Color, foil: Color, foil2: Color, ink: Color, band: Color
    var ribbon: Color { id == "cream" ? Color(hex: "#1d564c") : Color(hex: "#d98b1c") }
    var gilt: Gradient { Gradient(colors: [foil, foil2, foil, foil2]) }

    private static func make(_ id: String, _ name: String, _ c: [String]) -> Binding1 {
        Binding1(id: id, name: name, a: Color(hex: c[0]), b: Color(hex: c[1]), foil: Color(hex: c[2]), foil2: Color(hex: c[3]), ink: Color(hex: c[4]), band: Color(hex: c[5]))
    }
    static let all: [Binding1] = [
        make("emerald", "زمردي", ["#276c5f", "#0e362f", "#f6d595", "#d9a24c", "#f8f0e0", "#0a2a25"]),
        make("indigo", "نيلي", ["#3f50ad", "#19225a", "#f6d595", "#d9a24c", "#f8f0e0", "#121844"]),
        make("plum", "برقوقي", ["#8a3a6a", "#3f1434", "#f6d595", "#d9a24c", "#f8f0e0", "#2c0d24"]),
        make("amber", "كهرماني", ["#a9671c", "#532e09", "#ffe6b8", "#f0bc6a", "#f8f0e0", "#3b2006"]),
        make("night", "ليلي", ["#33434e", "#10171c", "#f6d595", "#d9a24c", "#f8f0e0", "#0a0f12"]),
        make("cream", "كريمي", ["#f3e9d3", "#d9c9a5", "#a9712a", "#7c4e18", "#3d2e19", "#1d564c"])
    ]
    @MainActor static func of(_ k: String) -> Binding1 {
        if let b = all.first(where: { $0.id == k }) { return b }
        return ["indigo": all[1], "plum": all[2], "amber": all[3]][Library.shared.state.settings.accent] ?? all[0]
    }
    /// a small star between two lines, on a page: in the page's own colours
    static func ornament(_ l: JLook) -> Binding1 { Binding1(id: "", name: "", a: .clear, b: .clear, foil: Color(l.accent), foil2: Color(l.accent), ink: Color(l.ink), band: .clear) }
}

// MARK: - drawing (all of it in the screen's own left and right; `rtl`: the spine is at the right)

enum Binder {
    /// the cloth's weave, a small square repeated
    private static let weave: Image = {
        let n = 48, f = UIGraphicsImageRendererFormat()
        f.scale = 2; f.opaque = false
        var seed: UInt64 = 7
        func r(_ m: Int) -> Int { seed = seed &* 6364136223846793005 &+ 1442695040888963407; return Int((seed >> 33) % UInt64(m)) }
        let img = UIGraphicsImageRenderer(size: CGSize(width: n, height: n), format: f).image { c in
            for y in 0..<n { for x in 0..<n {
                let square: Int = (x / 2 + y / 2) % 2 == 0 ? 11 : 0, row: Int = y % 4 == 0 ? 5 : 0
                let v: Int = square + row + r(9)
                UIColor.black.withAlphaComponent(CGFloat(v) / 255).setFill()
                c.fill(CGRect(x: x, y: y, width: 1, height: 1))
            } }
        }
        return Image(uiImage: img)
    }()

    static func star(_ c: CGPoint, _ r: CGFloat) -> Path {
        var p = Path()
        for i in 0..<16 {
            let g = CGFloat(i) * .pi / 8 - .pi / 2, d = i % 2 == 0 ? r : r * 0.7071
            let q = CGPoint(x: c.x + d * cos(g), y: c.y + d * sin(g))
            if i == 0 { p.move(to: q) } else { p.addLine(to: q) }
        }
        p.closeSubpath()
        return p
    }

    /// eight-pointed stars, joined by small crosses
    static func lattice(_ r0: CGRect, _ a: CGFloat) -> Path {
        var p = Path()
        let r = a * 0.36, m = a / 2, s = a * 0.11
        var y = r0.minY + a / 2
        while y < r0.maxY + a {
            var x = r0.minX + a / 2
            while x < r0.maxX + a {
                p.addPath(star(CGPoint(x: x, y: y), r))
                p.move(to: .init(x: x + r, y: y)); p.addLine(to: .init(x: x + a - r, y: y))
                p.move(to: .init(x: x, y: y + r)); p.addLine(to: .init(x: x, y: y + a - r))
                p.move(to: .init(x: x + m - s, y: y + m)); p.addLine(to: .init(x: x + m, y: y + m - s)); p.addLine(to: .init(x: x + m + s, y: y + m)); p.addLine(to: .init(x: x + m, y: y + m + s)); p.closeSubpath()
                for (ex, ey) in [(CGFloat(1), CGFloat(1)), (1, -1), (-1, 1), (-1, -1)] {
                    let k = r * 0.7071
                    p.move(to: .init(x: x + ex * k, y: y + ey * k)); p.addLine(to: .init(x: x + ex * (m - s * 0.5), y: y + ey * (m - s * 0.5)))
                }
                x += a
            }
            y += a
        }
        return p
    }

    private static func board(_ r: CGRect, _ rtl: Bool, _ u: CGFloat) -> Path {
        let near = 5 * u, far = 15 * u
        return corners(r, tl: rtl ? far : near, tr: rtl ? near : far, br: rtl ? near : far, bl: rtl ? far : near)
    }

    static func corners(_ r: CGRect, tl: CGFloat, tr: CGFloat, br: CGFloat, bl: CGFloat) -> Path {
        var p = Path()
        p.move(to: .init(x: r.minX + tl, y: r.minY))
        p.addLine(to: .init(x: r.maxX - tr, y: r.minY)); p.addArc(tangent1End: .init(x: r.maxX, y: r.minY), tangent2End: .init(x: r.maxX, y: r.minY + tr), radius: tr)
        p.addLine(to: .init(x: r.maxX, y: r.maxY - br)); p.addArc(tangent1End: .init(x: r.maxX, y: r.maxY), tangent2End: .init(x: r.maxX - br, y: r.maxY), radius: br)
        p.addLine(to: .init(x: r.minX + bl, y: r.maxY)); p.addArc(tangent1End: .init(x: r.minX, y: r.maxY), tangent2End: .init(x: r.minX, y: r.maxY - bl), radius: bl)
        p.addLine(to: .init(x: r.minX, y: r.minY + tl)); p.addArc(tangent1End: .init(x: r.minX, y: r.minY), tangent2End: .init(x: r.minX + tl, y: r.minY), radius: tl)
        p.closeSubpath()
        return p
    }

    /// The cover, lying shut in `r`. `u`: what a point of the full-size notebook is here (a small one is the same, smaller).
    static func cover(_ ctx: GraphicsContext, _ r: CGRect, _ b: Binding1, ornament: String, rtl: Bool, u: CGFloat) {
        let w = r.width, h = r.height, spine = 24 * u
        func x(_ v: CGFloat) -> CGFloat { rtl ? r.maxX - v : r.minX + v }
        func rect(_ l: CGFloat, _ t: CGFloat, _ e: CGFloat, _ d: CGFloat) -> CGRect { CGRect(x: min(x(l), x(e)), y: r.minY + t, width: abs(e - l), height: d - t) }
        let shape = board(r, rtl, u)
        var c = ctx
        c.clip(to: shape)
        c.fill(Path(r), with: .linearGradient(Gradient(colors: [b.a, b.b]), startPoint: .init(x: x(w * 0.85), y: r.minY), endPoint: .init(x: x(w * 0.1), y: r.maxY)))
        c.fill(Path(r), with: .tiledImage(weave, origin: r.origin, sourceRect: CGRect(x: 0, y: 0, width: 1, height: 1), scale: 0.5))
        // light from above, over the free corner
        c.fill(Path(r), with: .radialGradient(Gradient(colors: [.white.opacity(0.17), .white.opacity(0)]), center: .init(x: x(w * 0.8), y: r.minY + h * 0.04), startRadius: 0, endRadius: w * 0.95))
        let inner = rect(spine + 11 * u, 13 * u, w - 13 * u, h - 13 * u)
        if ornament == "star" {
            var d = c
            d.clip(to: Path(inner))
            let a = inner.width / max(3, (inner.width / (46 * u)).rounded())
            d.stroke(lattice(inner, a), with: .color(b.foil.opacity(b.id == "cream" ? 0.26 : 0.17)), lineWidth: 0.9 * u)
            // the middle is left calm for what is written on it
            d.fill(Path(inner), with: .linearGradient(Gradient(stops: [.init(color: mixed(b, 0), location: 0.10), .init(color: mixed(b, 0.62), location: 0.24), .init(color: mixed(b, 0.72), location: 0.9), .init(color: mixed(b, 0), location: 1)]),
                                                     startPoint: .init(x: 0, y: inner.minY), endPoint: .init(x: 0, y: inner.maxY)))
        }
        if ornament != "plain" {
            let gilt = GraphicsContext.Shading.linearGradient(b.gilt, startPoint: inner.origin, endPoint: .init(x: inner.maxX, y: inner.maxY)), g = 4.5 * u
            var f = c
            f.opacity = 0.85
            f.stroke(Path(inner), with: gilt, lineWidth: 1.3 * u)
            f.opacity = 0.45
            f.stroke(Path(inner.insetBy(dx: g, dy: g)), with: gilt, lineWidth: 0.7 * u)
            for q in [CGPoint(x: inner.minX, y: inner.minY), .init(x: inner.maxX, y: inner.minY), .init(x: inner.minX, y: inner.maxY), .init(x: inner.maxX, y: inner.maxY)] {
                c.fill(Path(ellipseIn: CGRect(x: q.x - 7.5 * u, y: q.y - 7.5 * u, width: 15 * u, height: 15 * u)), with: .color(mixed(b, 1)))
                c.fill(star(q, 6.5 * u), with: gilt)
            }
        }
        // the spine: turned in, with the groove the cover opens on
        c.fill(Path(rect(0, 0, spine, h)), with: .linearGradient(Gradient(colors: [.black.opacity(0.34), .black.opacity(0.05), .white.opacity(0.06), .black.opacity(0.13)]), startPoint: .init(x: x(0), y: 0), endPoint: .init(x: x(spine), y: 0)))
        c.fill(Path(rect(spine, 0, spine + 1.6 * u, h)), with: .color(.black.opacity(0.38)))
        c.fill(Path(rect(spine + 1.6 * u, 0, spine + 2.8 * u, h)), with: .color(.white.opacity(0.13)))
        c.stroke(shape, with: .color(.white.opacity(0.16)), lineWidth: 1.2 * u)
    }

    private static func mixed(_ b: Binding1, _ a: CGFloat) -> Color { Color(UIColor(b.a).mixed(with: UIColor(b.b), 0.52)).opacity(a) }

    /// Behind the cover: the board under it and the edges of its pages; the ribbon hangs out of it.
    static func block(_ ctx: GraphicsContext, _ r: CGRect, _ b: Binding1, paper: JLook, rtl: Bool, u: CGFloat, ribbon: Bool, fade: CGFloat = 1) {
        var c = ctx
        c.opacity = fade
        let s: CGFloat = rtl ? -1 : 1
        func sheet(_ d: CGFloat) -> Path {
            board(CGRect(x: r.minX + min(0, s * d), y: r.minY + 5 * u, width: r.width + d, height: r.height - 5 * u + d), rtl, u)
        }
        if ribbon {
            let w = 13 * u, x = rtl ? r.maxX - r.width * 0.24 : r.minX + r.width * 0.24, y = r.maxY + 30 * u
            var p = Path()
            p.move(to: .init(x: x, y: r.maxY - 10 * u)); p.addLine(to: .init(x: x + w, y: r.maxY - 10 * u)); p.addLine(to: .init(x: x + w, y: y)); p.addLine(to: .init(x: x + w / 2, y: y - 8 * u)); p.addLine(to: .init(x: x, y: y)); p.closeSubpath()
            c.fill(p, with: .linearGradient(Gradient(colors: [Color(UIColor(b.ribbon).mixed(with: .black, 0.35)), b.ribbon]), startPoint: .init(x: 0, y: r.maxY), endPoint: .init(x: 0, y: y)))
        }
        c.fill(sheet(9.5 * u), with: .color(Color(UIColor(b.b).mixed(with: .black, 0.25))))
        for i in stride(from: 7, through: 1, by: -1) { c.fill(sheet(CGFloat(i) * 1.15 * u), with: .color(Color(paper.bg.mixed(with: .black, i % 2 == 0 ? 0.22 : 0.07)))) }
    }

    /// The elastic band over the cover, near its free edge; `away`: 0 on, 1 taken off.
    static func elastic(_ ctx: GraphicsContext, _ r: CGRect, _ b: Binding1, rtl: Bool, u: CGFloat, away: CGFloat) {
        guard away < 1 else { return }
        var c = ctx
        c.opacity = 1 - away
        let w = 8 * u, at = r.width - 27 * u + away * 60 * u, x = rtl ? r.maxX - at - w : r.minX + at
        c.fill(Path(CGRect(x: x + 2 * u, y: r.minY, width: w, height: r.height)), with: .color(.black.opacity(0.26)))
        let band = UIColor(b.band)
        c.fill(Path(CGRect(x: x, y: r.minY - 3 * u, width: w, height: r.height + 6 * u)),
               with: .linearGradient(Gradient(colors: [Color(band.mixed(with: .white, 0.16)), b.band, Color(band.mixed(with: .black, 0.3))]), startPoint: .init(x: x, y: 0), endPoint: .init(x: x + w, y: 0)))
    }

    /// What is printed on the paper itself: lines or dots, and the shade towards the spine.
    static func print(_ ctx: GraphicsContext, _ size: CGSize, _ l: JLook, paper: String, rtl: Bool) {
        let c = Color(l.line).opacity(l.dark ? 0.55 : 0.75), g: CGFloat = 30
        if paper == "lines" {
            var y = g, p = Path()
            while y < size.height { p.move(to: .init(x: 0, y: y)); p.addLine(to: .init(x: size.width, y: y)); y += g }
            ctx.stroke(p, with: .color(c), lineWidth: 1)
        } else if paper == "dots" {
            var y = g, p = Path()
            while y < size.height { var x = g / 2; while x < size.width { p.addEllipse(in: CGRect(x: x - 1.15, y: y - 1.15, width: 2.3, height: 2.3)); x += g }; y += g }
            ctx.fill(p, with: .color(Color(l.line)))
        }
        gutter(ctx, CGRect(origin: .zero, size: size), rtl: rtl)
    }

    static func gutter(_ ctx: GraphicsContext, _ r: CGRect, rtl: Bool, fade: CGFloat = 1) {
        let w: CGFloat = 34, x0 = rtl ? r.maxX : r.minX, x1 = rtl ? r.maxX - w : r.minX + w
        ctx.fill(Path(CGRect(x: min(x0, x1), y: r.minY, width: w, height: r.height)),
                 with: .linearGradient(Gradient(colors: [.black.opacity(0.20 * fade), .black.opacity(0.05 * fade), .black.opacity(0)]), startPoint: .init(x: x0, y: 0), endPoint: .init(x: x1, y: 0)))
    }
}

/// A sheet held at the spine: where each strip of it is, from the spine (0) to its free edge (1), and how far it has
/// turned. `t`: 0 lying on the notebook, 1 turned over; its free edge goes first, so it bends.
struct Bend {
    static let n = 36
    let t: CGFloat
    private(set) var x = [CGFloat](repeating: 0, count: Bend.n + 1)
    private(set) var z = [CGFloat](repeating: 0, count: Bend.n + 1)
    private(set) var turn = [CGFloat](repeating: 0, count: Bend.n)

    init(_ t: CGFloat) {
        self.t = t
        for i in 0..<Bend.n {
            let s: CGFloat = (CGFloat(i) + 0.5) / CGFloat(Bend.n)
            let raw: CGFloat = 1.6 * t - 0.6 * (1 - s), v: CGFloat = min(1, max(0, raw))
            let a: CGFloat = CGFloat.pi * v * v * (3 - 2 * v)
            turn[i] = a
            x[i + 1] = x[i] + cos(a) / CGFloat(Bend.n)
            z[i + 1] = z[i] + sin(a) / CGFloat(Bend.n)
        }
    }
}

/// A page's picture, cut in the strips a sheet is bent from (the first is at the spine).
struct Strips {
    let images: [Image]
    init?(_ img: UIImage?, rtl: Bool) {
        guard let cg = img?.cgImage, let scale = img?.scale else { return nil }
        let one = CGFloat(cg.width) / CGFloat(Bend.n)
        images = (0..<Bend.n).compactMap { m in
            let wide = CGFloat(cg.width), high = CGFloat(cg.height)
            let at: CGFloat = rtl ? wide - one * CGFloat(m + 1) : one * CGFloat(m), x: CGFloat = max(0, at.rounded(.down))
            let cut = CGRect(x: x, y: 0, width: min(one.rounded(.up), wide - x), height: high)
            return cg.cropping(to: cut).map { Image(decorative: $0, scale: scale) }
        }
        guard images.count == Bend.n else { return nil }
    }
}

extension Binder {
    /// Drawn over `page` (its spine at `page`'s right when `rtl`); `front`: what is on its face, or only paper.
    static func sheet(_ ctx: GraphicsContext, _ b: Bend, page: CGRect, rtl: Bool, look l: JLook, paper: String, front: Strips?) {
        let far: CGFloat = 3.3, cx = page.midX, cy = page.midY, dir: CGFloat = rtl ? -1 : 1, spine = rtl ? page.maxX : page.minX, w = page.width, n = Bend.n
        let k: [CGFloat] = b.z.map { (z: CGFloat) -> CGFloat in far / (far - z) }
        let px: [CGFloat] = (0...n).map { (i: Int) -> CGFloat in
            let flat: CGFloat = spine + dir * b.x[i] * w
            return cx + (flat - cx) * k[i]
        }
        func py(_ y: CGFloat, _ i: Int) -> CGFloat { cy + (y - cy) * k[i] }
        // the shade it throws on what lies under it, past its free edge
        let lift = sin(.pi * b.t), edge = px[n], sw = 90 * lift + 1
        ctx.fill(Path(CGRect(x: min(edge, edge + dir * sw), y: page.minY, width: sw, height: page.height)), with: .linearGradient(Gradient(colors: [.black.opacity(0.26 * lift), .black.opacity(0)]), startPoint: .init(x: edge, y: 0), endPoint: .init(x: edge + dir * sw, y: 0)))
        // its face and its back are each one piece, so nothing shows between the strips it is bent from
        var i = 0
        while i < n {
            let seen = cos(b.turn[i]) >= 0
            var j = i
            while j < n && (cos(b.turn[j]) >= 0) == seen { j += 1 }
            let x0 = px[i], x1 = px[j]
            if abs(x1 - x0) > 0.05 {
                var q = Path()
                q.move(to: .init(x: x0, y: py(page.minY, i)))
                for m in (i + 1)...j { q.addLine(to: .init(x: px[m], y: py(page.minY, m))) }
                for m in stride(from: j, through: i, by: -1) { q.addLine(to: .init(x: px[m], y: py(page.maxY, m))) }
                q.closeSubpath()
                ctx.fill(q, with: .color(Color(l.bg)))
                if let f = front, seen {
                    var c = ctx
                    c.clip(to: q)
                    for m in i..<j {
                        let lx = min(px[m], px[m + 1]), rx = max(px[m], px[m + 1])
                        if rx - lx < 0.02 { continue }
                        let kk = (k[m] + k[m + 1]) / 2
                        c.draw(f.images[m], in: CGRect(x: lx, y: cy + (page.minY - cy) * kk, width: rx - lx + 0.6, height: page.height * kk))
                    }
                }
                // turned from the light it darkens; bent towards it, it shines a little
                let deep: CGFloat = l.dark ? 0.30 : 0.21, gleam: CGFloat = l.dark ? 0.10 : 0.05
                let stops: [Gradient.Stop] = (i..<j).map { (m: Int) -> Gradient.Stop in
                    let a: CGFloat = b.turn[m], up: CGFloat = sin(a)
                    let dark: CGFloat = seen ? deep * up : 0.05 + 0.13 * up
                    let shine: CGFloat = seen && a < 0.95 ? gleam * max(0, sin(a * 3.3)) : 0
                    let at: CGFloat = ((px[m] + px[m + 1]) / 2 - x0) / (x1 - x0)
                    let c: Color = shine > dark * 0.5 ? Color.white.opacity(Double(shine)) : Color.black.opacity(Double(dark))
                    return Gradient.Stop(color: c, location: min(1, max(0, at)))
                }
                ctx.fill(q, with: .linearGradient(Gradient(stops: stops), startPoint: .init(x: x0, y: 0), endPoint: .init(x: x1, y: 0)))
            }
            i = j
        }
        if front == nil && paper != "plain" {
            var y = page.minY + 60
            while y < page.maxY {
                var p = Path()
                for m in 0...n { let q = CGPoint(x: px[m], y: py(y, m)); if m == 0 { p.move(to: q) } else { p.addLine(to: q) } }
                ctx.stroke(p, with: .color(Color(l.line).opacity(0.6)), style: paper == "lines" ? StrokeStyle(lineWidth: 1) : StrokeStyle(lineWidth: 1.6, dash: [1.6, 28]))
                y += 30
            }
        }
    }
}

/// The cover drawn once and kept as a picture: as it turns, a picture is all that moves (its lattice has some thousand
/// strokes, drawn anew on every frame before).
@MainActor
enum CoverArt {
    private static var kept: [String: UIImage] = [:]

    static func picture(_ b: Binding1, ornament: String, rtl: Bool, size: CGSize, u: CGFloat) -> UIImage? {
        let key = "\(b.id)|\(ornament)|\(rtl)|\(Int(size.width * 2))x\(Int(size.height * 2))"
        if let i = kept[key] { return i }
        let r = ImageRenderer(content: Canvas { c, s in Binder.cover(c, CGRect(origin: .zero, size: s), b, ornament: ornament, rtl: rtl, u: u) }.frame(width: size.width, height: size.height))
        r.scale = UIScreen.main.scale
        r.isOpaque = false
        guard let i = r.uiImage else { return nil }
        if kept.count > 12 { kept.removeAll() }
        kept[key] = i
        return i
    }
}
