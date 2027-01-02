import SwiftUI

/// «شكل الدفتر»: each choice drawn as it will be, and made at once behind the sheet.
struct NotebookLookSheet: View {
    @ObservedObject private var lib = Library.shared
    @Environment(\.look) private var L
    @Environment(\.dismiss) private var dismiss

    static let styles = [("list", "قوائم"), ("cover", "على الغلاف"), ("index", "فهرس"), ("tabs", "فواصل")]
    static var name: String { styles.first { $0.0 == RealBook.style }?.1 ?? "قوائم" }

    var body: some View {
        JSheet(title: "شكل الدفتر", action: ("تم", { dismiss() })) {
            HStack(spacing: 10) { ForEach(Self.styles, id: \.0) { k, n in option(k, n) } }
            if !RealBook.on {
                Text("الدفتر الحقيقي: دفتر قدامك، تختار منه شي فينفتح وتتقلب صفحاته لين توصل له.").font(JFont.body(13.5)).foregroundStyle(Color(L.ink2)).lineSpacing(3)
            } else {
                JLabel(text: "الغلاف")
                ScrollView(.horizontal, showsIndicators: false) {
                    HStack(spacing: 6) { cloth("app", "لون جليس", Binding1.of("app")); ForEach(Binding1.all) { b in cloth(b.id, b.name, b) } }
                }
                JLabel(text: "النقش")
                JSeg(options: [("star", "نجوم"), ("frame", "إطار"), ("plain", "سادة")], value: bind("ornament", RealBook.ornament))
                JFormSection { JToggleRow(title: "شريط مطاطي", on: Binding(get: { RealBook.band }, set: { RealBook.set("band", $0) })) }
                JLabel(text: "الورق")
                JSeg(options: [("plain", "سادة"), ("lines", "مسطّر"), ("dots", "منقّط")], value: bind("paper", RealBook.paper))
                JLabel(text: "لون الورق")
                JSeg(options: [("auto", "حسب الوضع"), ("cream", "كريمي"), ("white", "أبيض"), ("night", "ليلي")], value: bind("tone", RealBook.tone))
                JLabel(text: "سرعة التقليب")
                JSeg(options: [("calm", "هادئة"), ("normal", "عادية"), ("quick", "سريعة")], value: bind("pace", RealBook.pace))
            }
        }
    }

    private func bind(_ k: String, _ v: String) -> Binding<String> { Binding(get: { v }, set: { RealBook.set(k, $0) }) }

    private func cloth(_ k: String, _ name: String, _ b: Binding1) -> some View {
        let on = RealBook.cover == k
        return Button { RealBook.set("cover", k); Haptics.play("sel") } label: {
            VStack(spacing: 5) {
                Circle().fill(LinearGradient(colors: [b.a, b.b], startPoint: .topLeading, endPoint: .bottomTrailing)).frame(width: 36, height: 36)
                    .frame(width: 44, height: 44).overlay(Circle().strokeBorder(on ? Color(L.ink) : .clear, lineWidth: 2))
                Text(name).font(JFont.body(12, on ? .semibold : .regular)).foregroundStyle(Color(on ? L.ink : L.ink2)).lineLimit(1).minimumScaleFactor(0.8)
            }
            .frame(width: 62)
        }
        .buttonStyle(.plain)
        .accessibilityLabel(Text(name))
        .accessibilityAddTraits(on ? .isSelected : [])
        .accessibilityIdentifier("nb-cloth-" + k)
    }

    private func option(_ k: String, _ name: String) -> some View {
        let on = RealBook.style == k, b = Binding1.of(RealBook.cover), p = RealBook.paperLook(L), rtl = OpenNotebook.rtl, l = L, art = k == "cover" ? CoverArt.picture(b, ornament: RealBook.ornament, rtl: rtl, size: CGSize(width: 52, height: 78), u: 0.26) : nil
        return Button {
            guard !on else { return }
            OpenNotebook.shared.clear()
            if k == "list" { RealBook.turn(false) } else { RealBook.set("style", k) }
            Haptics.play("sel")
        } label: {
            VStack(spacing: 7) {
                Canvas { c, s in Self.small(c, s, k, b, p, l, rtl, art) }
                    .frame(height: 118)
                    .background(Color(L.surface))
                    .clipShape(RoundedRectangle(cornerRadius: 14, style: .continuous))
                    .overlay(RoundedRectangle(cornerRadius: 14, style: .continuous).strokeBorder(Color(on ? L.primary : L.line), lineWidth: on ? 2 : 1))
                    .environment(\.layoutDirection, .leftToRight)
                Text(name).font(JFont.body(13, on ? .semibold : .regular)).foregroundStyle(Color(on ? L.primary : L.ink)).lineLimit(1).minimumScaleFactor(0.7)
            }
        }
        .buttonStyle(.plain)
        .frame(maxWidth: .infinity)
        .accessibilityLabel(Text(name))
        .accessibilityAddTraits(on ? .isSelected : [])
        .accessibilityIdentifier("nb-style-" + k)
    }

    private static func small(_ c: GraphicsContext, _ size: CGSize, _ k: String, _ b: Binding1, _ p: JLook, _ l: JLook, _ rtl: Bool, _ art: UIImage?) {
        let w: CGFloat = 52, h: CGFloat = 78, x = (size.width - w) / 2, y = (size.height - h) / 2 - 2, u: CGFloat = 0.26, r = CGRect(x: x, y: y, width: w, height: h)
        func bar(_ at: CGFloat, _ top: CGFloat, _ wide: CGFloat, _ col: Color, _ high: CGFloat = 2.4) {
            c.fill(Path(roundedRect: CGRect(x: rtl ? x + w - at - wide : x + at, y: y + top, width: wide, height: high), cornerRadius: high / 2), with: .color(col))
        }
        if k == "list" {
            for i in 0..<5 {
                c.fill(Path(roundedRect: CGRect(x: x - 4, y: y + CGFloat(i) * 16, width: w + 8, height: 13), cornerRadius: 3.5), with: .color(Color(l.surface2)))
                bar(1, CGFloat(i) * 16 + 5.2, 26 - CGFloat(i % 2) * 6, Color(l.ink2).opacity(0.7))
            }
            return
        }
        Binder.block(c, r, b, paper: p, rtl: rtl, u: u, ribbon: true)
        if k == "cover" {
            if let art = art { c.draw(Image(uiImage: art), in: r) }
            bar(17, 13, 20, b.foil, 3.4)
            for i in 0..<6 { bar(11, 24 + CGFloat(i) * 8, 24, b.ink.opacity(0.72), 1.8) }
            return
        }
        c.fill(Path(roundedRect: r, cornerRadius: 2.5), with: .color(Color(p.bg)))
        if k == "index" {
            bar(17, 9, 18, Color(p.ink), 3)
            for i in 0..<6 { bar(7, 20 + CGFloat(i) * 9, 17 - CGFloat(i % 3) * 3, Color(p.ink2), 2); bar(41, 20 + CGFloat(i) * 9, 4, Color(p.primary), 2) }
        } else {
            bar(7, 9, 20, Color(p.ink), 3)
            for i in 0..<5 { bar(7, 20 + CGFloat(i) * 10, 34 - CGFloat(i % 2) * 8, Color(p.ink2).opacity(0.7), 2) }
            for (i, hue) in [JHue.amber, .teal, .coral, .violet, .blue, .green].enumerated() {
                let tw: CGFloat = i == 1 ? 9 : 7
                c.fill(Path(roundedRect: CGRect(x: rtl ? x - tw + 1 : x + w - 1, y: y + 6 + CGFloat(i) * 11, width: tw, height: 9), cornerRadius: 2.5), with: .color(Color(hue.color(dark: true))))
            }
        }
    }
}
