import SwiftUI
import UIKit

// Jalees's own pieces (web/style.css, inventory-3 section 7.8), shared by every screen.

// MARK: - covers

/// A book's cover: its picture, or one drawn in the book's colour with its title and author (the web's genCover).
struct BookCover: View {
    let book: Book
    var radius: CGFloat = 8
    /// the small marks on the cover the owner turned on (progress, stars, format badge, novels' unread count)
    var marks = true
    /// read, not watched: the views that show covers already redraw on library changes, so a save no longer
    /// redraws every cover on screen
    private var lib: Library { Library.shared }

    var body: some View {
        let s = lib.state.settings.show
        ZStack {
            // the drawn cover (title and author) only when there is no picture: under a picture its words showed
            // through whenever the cover faded (the carousel's dissolve between two books)
            if let img = lib.image(book.cover) {
                Color(UIColor.hslParts(book.hslString) ?? UIColor(hex: "#2f5c53"))
                Image(uiImage: img).resizable().scaledToFill()
            } else {
                Generated(book: book)
            }
            if marks { overlays(s) }
        }
        .aspectRatio(book.coverAspect, contentMode: .fit)
        .clipShape(RoundedRectangle(cornerRadius: radius, style: .continuous))
        .accessibilityHidden(true)
    }

    @ViewBuilder private func overlays(_ s: JSONObject) -> some View {
        VStack(spacing: 0) {
            HStack(alignment: .top) {
                if let n = book.novel, !n.isEpub, n.unread > 0 {
                    Text("\(n.unread)").font(JFont.body(11, .semibold)).monospacedDigit()
                        .foregroundStyle(Color(Appearance.shared.look.onPrimary))
                        .padding(.horizontal, 7).padding(.vertical, 2)
                        .background(Capsule().fill(Color(Appearance.shared.look.primary)))
                        .padding(5)
                }
                // 2.5: chapters on the phone (the arrow), and how many of them are not read yet
                if s.bool("dl", true), book.hasDownloads, let n = book.novel {
                    HStack(spacing: 3) {
                        Image(systemName: "arrow.down.circle.fill").font(.system(size: 10, weight: .semibold))
                        if n.savedUnread > 0 { Text("\(n.savedUnread)").font(JFont.body(10.5, .semibold)).monospacedDigit() }
                    }
                    // the same «⬇ 8» on every cover (the carousel draws its covers left to right, the grid right to
                    // left, and the arrow changed sides: QA #44)
                    .environment(\.layoutDirection, .leftToRight)
                    .foregroundStyle(.white)
                    .padding(.horizontal, 6).padding(.vertical, 2)
                    .background(Capsule().fill(Color.black.opacity(0.55)))
                    .padding(.vertical, 5)
                }
                Spacer()
                if s.bool("badge"), book.format == .audio || book.format == .ebook {
                    Image(systemName: book.format == .audio ? "headphones" : "ipad")
                        .font(.system(size: 11, weight: .semibold)).foregroundStyle(.white)
                        .frame(width: 24, height: 24).background(Circle().fill(Color.black.opacity(0.55))).padding(5)
                }
            }
            Spacer()
            if s.bool("stars"), book.rating > 0 {
                Text(Words.stars(book.rating)).font(.system(size: 10)).foregroundStyle(Color(hex: "#ffd36b"))
                    .padding(.horizontal, 6).padding(.vertical, 2).background(Capsule().fill(Color.black.opacity(0.5))).padding(.bottom, 6)
            }
            if s.bool("prog"), book.status == .reading, let p = book.pct {
                GeometryReader { g in
                    ZStack(alignment: .trailing) {
                        Rectangle().fill(Color.black.opacity(0.35))
                        Rectangle().fill(Color(Appearance.shared.look.primary)).frame(width: g.size.width * p)
                    }
                }
                .frame(height: 4)
            }
        }
    }

    /// The drawn cover: a gradient of the book's colour, a thin inner frame, its title and author.
    struct Generated: View {
        let book: Book
        var body: some View {
            let c = UIColor.hslParts(book.hslString) ?? UIColor(hex: "#2f5c53")
            ZStack {
                // solid underneath, so nothing behind ever shows through
                Color(c)
                LinearGradient(colors: [Color.white.opacity(0.1), Color.black.opacity(0.14)], startPoint: .top, endPoint: .bottom)
                RoundedRectangle(cornerRadius: 3).strokeBorder(Color.white.opacity(0.22), lineWidth: 1).padding(7)
                GeometryReader { g in
                    VStack(spacing: 6) {
                        Spacer(minLength: 0)
                        Text(verbatim: book.title).font(JFont.display(max(11, g.size.width * 0.13), .semibold)).foregroundStyle(.white)
                            .multilineTextAlignment(.center).lineLimit(4).minimumScaleFactor(0.6)
                        Spacer(minLength: 0)
                        if !book.author.isEmpty {
                            Text(verbatim: book.author).font(JFont.body(max(8, g.size.width * 0.075))).foregroundStyle(.white.opacity(0.85)).lineLimit(1)
                        }
                    }
                    .padding(.horizontal, g.size.width * 0.1)
                    .padding(.vertical, g.size.width * 0.12)
                    .frame(width: g.size.width, height: g.size.height)
                }
            }
        }
    }
}

/// The clear button of a search field: there whenever the field has words (not only while typing), so what was
/// searched goes in one tap. `cleared` runs after (a search's results go with its words).
struct ClearButton: ViewModifier {
    @Binding var text: String
    var color: Color
    var cleared: () -> Void = {}
    func body(content: Content) -> some View {
        HStack(spacing: 6) {
            content
            if !text.isEmpty {
                Button { text = ""; cleared() } label: {
                    Image(systemName: "xmark.circle.fill").font(.system(size: 17)).foregroundStyle(color)
                        .frame(width: 28, height: 28).contentShape(Rectangle())
                }
                .buttonStyle(.plain).accessibilityLabel("مسح")
            }
        }
    }
}

extension View {
    func clearButton(_ text: Binding<String>, _ color: Color, cleared: @escaping () -> Void = {}) -> some View {
        modifier(ClearButton(text: text, color: color, cleared: cleared))
    }
}

extension Color {
    init(hex: String) { self.init(uiColor: UIColor(hex: hex.hasPrefix("#") ? String(hex.dropFirst()) : hex)) }
}

// MARK: - sheets

/// A sheet in Jalees's style: a header with the close button, the title, and an optional action on the other side.
struct JSheet<Content: View>: View {
    let title: String
    var subtitle: String? = nil
    var action: (label: String, run: () -> Void)? = nil
    /// asks first instead of closing (unsaved text)
    var onClose: (() -> Void)? = nil
    /// the sheet as tall as what it holds (a short sheet stood half empty under its buttons: QA 2.5 #20, #24); only
    /// where the caller sets no height of its own
    var fit = false
    @ViewBuilder let content: () -> Content
    @Environment(\.dismiss) private var dismiss
    @Environment(\.look) private var L
    @State private var contentH: CGFloat = 0

    var body: some View {
        VStack(spacing: 0) {
            HStack(spacing: 10) {
                Button { if let c = onClose { c() } else { dismiss() } } label: {
                    Image(systemName: "xmark").font(.system(size: 14, weight: .semibold)).foregroundStyle(Color(L.ink))
                        .frame(width: 36, height: 36).background(Circle().fill(Color(L.surface2)))
                }
                .buttonStyle(.plain).accessibilityLabel("إغلاق")
                Spacer(minLength: 0)
                VStack(spacing: 1) {
                    Text(title).font(JFont.display(19, .semibold)).foregroundStyle(Color(L.ink)).lineLimit(1)
                    if let s = subtitle, !s.isEmpty { Text(s).font(JFont.body(13)).foregroundStyle(Color(L.ink2)).lineLimit(1) }
                }
                Spacer(minLength: 0)
                if let a = action {
                    Button(a.label, action: a.run).font(JFont.body(15, .semibold)).foregroundStyle(Color(L.onPrimary))
                        .padding(.horizontal, 14).frame(height: 36).background(Capsule().fill(Color(L.primary))).buttonStyle(.plain)
                } else {
                    Color.clear.frame(width: 36, height: 36)
                }
            }
            .padding(.horizontal, 16).padding(.top, 14).padding(.bottom, 10)
            ScrollView {
                VStack(alignment: .leading, spacing: 16) { content() }
                    .padding(.horizontal, 18).padding(.bottom, 26)
                    .background(GeometryReader { g in Color.clear.preference(key: JSheetHeight.self, value: g.size.height) })
            }
        }
        .background(Color(L.surface).ignoresSafeArea())
        .presentationDragIndicator(.visible)
        .onPreferenceChange(JSheetHeight.self) { h in if fit, h > 0, abs(h - contentH) > 1 { contentH = h } }
        .modifier(FitDetent(on: fit, height: contentH))
    }
}

private struct JSheetHeight: PreferenceKey {
    static var defaultValue: CGFloat = 0
    static func reduce(value: inout CGFloat, nextValue: () -> CGFloat) { value = max(value, nextValue()) }
}

/// The sheet's height: its header (60) and what it holds, the home bar under it, at most nine tenths of the screen.
private struct FitDetent: ViewModifier {
    let on: Bool
    let height: CGFloat
    func body(content: Content) -> some View {
        if on {
            // measured, or a compact height until it is (and a pull up for more)
            let h = height > 0 ? height + 60 + 40 : 380
            content.presentationDetents([.height(min(h, UIScreen.main.bounds.height * 0.9)), .large])
        } else {
            content
        }
    }
}

/// A row in a menu sheet: an icon, a title, a line under it, and a check when chosen.
struct JMenuRow: View {
    let icon: String
    let title: String
    var sub: String? = nil
    var count: Int? = nil
    var checked = false
    var danger = false
    let action: () -> Void
    @Environment(\.look) private var L

    var body: some View {
        Button(action: action) {
            HStack(spacing: 12) {
                Image(systemName: icon).font(.system(size: 18)).foregroundStyle(Color(danger ? L.danger : L.primary)).frame(width: 28)
                VStack(alignment: .leading, spacing: 2) {
                    Text(title).font(JFont.body(16, .medium)).foregroundStyle(Color(danger ? L.danger : L.ink))
                    if let s = sub, !s.isEmpty { Text(s).font(JFont.body(13)).foregroundStyle(Color(L.ink2)) }
                }
                Spacer()
                if let c = count { Text("\(c)").font(JFont.body(14)).foregroundStyle(Color(L.ink2)).monospacedDigit() }
                if checked { Image(systemName: "checkmark").font(.system(size: 15, weight: .semibold)).foregroundStyle(Color(L.primary)) }
            }
            .frame(minHeight: 52)
            .contentShape(Rectangle())
        }
        .buttonStyle(.plain)
        .overlay(alignment: .bottom) { Rectangle().fill(Color(L.line)).frame(height: 1) }
    }
}

/// .seg: equal parts in a rounded box, the chosen one filled.
struct JSeg<V: Hashable>: View {
    let options: [(V, String)]
    @Binding var value: V
    @Environment(\.look) private var L

    var body: some View {
        HStack(spacing: 0) {
            ForEach(options.indices, id: \.self) { i in
                let o = options[i]
                Button { value = o.0; Haptics.play("sel") } label: {
                    Text(o.1).font(JFont.body(14.5, value == o.0 ? .medium : .regular)).lineLimit(1).minimumScaleFactor(0.75)
                        .foregroundStyle(Color(value == o.0 ? L.onPrimary : L.ink))
                        .frame(maxWidth: .infinity, minHeight: 42)
                        .background(value == o.0 ? Color(L.primary) : Color.clear)
                        .contentShape(Rectangle())
                }
                .buttonStyle(.plain)
                .accessibilityAddTraits(value == o.0 ? [.isSelected] : [])
                if i < options.count - 1 { Rectangle().fill(Color(L.line)).frame(width: 1) }
            }
        }
        .clipShape(RoundedRectangle(cornerRadius: 12, style: .continuous))
        .overlay(RoundedRectangle(cornerRadius: 12, style: .continuous).strokeBorder(Color(L.line), lineWidth: 1))
    }
}

/// .sw: a row with a label (and a line under it) and a switch.
struct JSwitchRow: View {
    let title: String
    var sub: String? = nil
    @Binding var on: Bool
    @Environment(\.look) private var L

    var body: some View {
        Toggle(isOn: $on) {
            VStack(alignment: .leading, spacing: 2) {
                Text(title).font(JFont.body(15.5)).foregroundStyle(Color(L.ink))
                if let s = sub { Text(s).font(JFont.body(12.5)).foregroundStyle(Color(L.ink2)) }
            }
        }
        .tint(Color(L.primary))
        .frame(minHeight: 48)
    }
}

/// A group title inside a sheet.
struct JLabel: View {
    let text: String
    @Environment(\.look) private var L
    var body: some View { Text(text).font(JFont.body(13.5, .medium)).foregroundStyle(Color(L.ink2)) }
}

/// .panel
struct JPanel<Content: View>: View {
    @ViewBuilder let content: () -> Content
    @Environment(\.look) private var L
    var body: some View {
        VStack(alignment: .leading, spacing: 12) { content() }
            .padding(16)
            .frame(maxWidth: .infinity, alignment: .leading)
            .background(RoundedRectangle(cornerRadius: 16, style: .continuous).fill(Color(L.surface)))
            .overlay(RoundedRectangle(cornerRadius: 16, style: .continuous).strokeBorder(Color(L.line), lineWidth: 1))
    }
}

/// Five stars to tap: a star, its half, or none.
struct JStars: View {
    @Binding var value: Double
    var size: CGFloat = 26
    @Environment(\.look) private var L
    var body: some View {
        HStack(spacing: 4) {
            ForEach(1...5, id: \.self) { i in
                // a tap: that many stars; the same star again: half of it; once more: none (half stars, س64)
                Button {
                    let d = Double(i)
                    value = value == d ? d - 0.5 : (value == d - 0.5 ? 0 : d)
                    Haptics.play("sel")
                } label: {
                    Image(systemName: Double(i) <= value ? "star.fill" : (Double(i) - 0.5 <= value ? "star.leadinghalf.filled" : "star")).font(.system(size: size * 0.8))
                        .foregroundStyle(Color(Double(i) - 0.5 <= value ? L.star : L.line)).frame(width: size, height: size)
                }
                .buttonStyle(.plain)
                .accessibilityLabel("\(i) نجوم")
            }
        }
    }
}

/// The small progress ring beside a book's status.
struct ProgressRing: View {
    let value: Double?
    var size: CGFloat = 26
    @Environment(\.look) private var L
    var body: some View {
        ZStack {
            Circle().stroke(Color(L.surface2), lineWidth: 3)
            Circle().trim(from: 0, to: value ?? 0).stroke(Color(L.primary), style: StrokeStyle(lineWidth: 3, lineCap: .round)).rotationEffect(.degrees(-90))
        }
        .frame(width: size, height: size)
    }
}

// MARK: - toasts (with undo)

/// The web app's toast: a dark pill above the tab bar; with an undo button and a shrinking bar when something can be undone.
@MainActor
final class ToastCenter: ObservableObject {
    static let shared = ToastCenter()
    struct Item: Identifiable, Equatable {
        let id = UUID()
        let text: String
        let undo: Bool
        let achievement: Bool
        let seconds: Double
        static func == (a: Item, b: Item) -> Bool { a.id == b.id }
    }
    @Published private(set) var current: Item?
    private var queue: [Item] = []
    /// the undo of the message that offers it (2.6.1: it was one for whichever came last, cleared the moment its time ran
    /// out while its button was still on screen fading, and «تم التراجع» was said even when nothing was undone)
    private var undoRun: (id: UUID, run: () -> Void)?
    private var timer: DispatchWorkItem?
    /// what can only be done once the undo is no longer offered (a removed novel's chapters going for good)
    private var finals: [UUID: () -> Void] = [:]
    /// how long an undo is offered (5.2 s was easy to miss). JALEES_SLOW: a check's machine that takes that many times as long
    /// to find a button.
    static let undoSeconds = 8.0 * (Double(ProcessInfo.processInfo.environment["JALEES_SLOW"] ?? "") ?? 1)

    /// A message with an undo, and what is done for good when that has passed unused: never before, and never after an undo.
    /// (Its own name: two closures in `show` would leave it to the compiler which one a trailing closure is.)
    func offerUndo(_ text: String, undo: @escaping () -> Void, final: @escaping () -> Void) {
        show(text, undo: undo)
        if let u = undoRun { finals[u.id] = final }
    }

    func show(_ text: String, achievement: Bool = false, undo: (() -> Void)? = nil) {
        let it = Item(text: text, undo: undo != nil, achievement: achievement, seconds: undo != nil ? Self.undoSeconds : (achievement ? 3.4 : 2.4))
        if let undo = undo {
            // (another undo takes the place of the one on screen: that one can no longer be tapped)
            if let old = undoRun { settle(old.id) }
            undoRun = (it.id, undo)
            // an undo goes first; a plain message showing now is cut short, an achievement waits its turn
            if let c = current, c.achievement { queue.insert(c, at: 0) }
            queue.insert(it, at: 0)
            next()
            return
        }
        queue.append(it)
        if current == nil { next() }
    }

    /// The undo of this message, while it is offered (also as it fades out: its button is still there). Done once; an undo
    /// no longer offered does nothing and says nothing. Whether it undid.
    @discardableResult
    func doUndo(_ id: UUID) -> Bool {
        guard let u = undoRun, u.id == id else { return false }
        undoRun = nil
        finals[id] = nil
        u.run()
        // said at once, in its place (show() then next() hid it again when the message had already gone)
        queue.insert(Item(text: "تم التراجع", undo: false, achievement: false, seconds: 2.4), at: 0)
        next()
        return true
    }

    /// Its time is up: the message goes, and its undo a moment later (once the button has faded out).
    func expire(_ id: UUID) {
        if current?.id == id { next() }
        DispatchQueue.main.asyncAfter(deadline: .now() + 0.4) { [weak self] in
            if self?.undoRun?.id == id { self?.undoRun = nil; self?.settle(id) }
        }
    }
    private func settle(_ id: UUID) { finals.removeValue(forKey: id)?() }

    private func next() {
        timer?.cancel()
        guard !queue.isEmpty else { withAnimation(.easeOut(duration: 0.2)) { current = nil }; return }
        let it = queue.removeFirst()
        withAnimation(.spring(response: 0.3, dampingFraction: 0.85)) { current = it }
        let w = DispatchWorkItem { [weak self] in self?.expire(it.id) }
        timer = w
        DispatchQueue.main.asyncAfter(deadline: .now() + it.seconds, execute: w)
    }
}

struct ToastView: View {
    @ObservedObject private var center = ToastCenter.shared
    @Environment(\.look) private var L
    @State private var progress: CGFloat = 1

    /// the accent as it is on the other look: the pill is the page's ink (dark on a light page, light on a dark one), and the
    /// page's own accent could hardly be read on it
    private var onPill: UIColor {
        let a = Theme.accents[Library.shared.state.settings.accent] ?? Theme.accents["teal"]!
        return UIColor(hex: (L.dark ? a.light : a.dark)[0])
    }

    var body: some View {
        if let t = center.current {
            HStack(spacing: 12) {
                if t.achievement { Image(systemName: "trophy.fill").foregroundStyle(Color(hex: "#ffe6b0")) }
                Text(t.text).font(JFont.body(14.5, .medium)).foregroundStyle(t.achievement ? Color(hex: "#ffe6b0") : Color(L.bg)).lineLimit(2)
                if t.undo {
                    Spacer(minLength: 0)
                    Button("تراجع") { center.doUndo(t.id) }.font(JFont.body(14.5, .bold)).foregroundStyle(Color(onPill)).buttonStyle(.plain)
                }
            }
            .padding(.horizontal, 18).frame(minHeight: 46)
            .background {
                Capsule().fill(t.achievement ? AnyShapeStyle(LinearGradient(colors: [Color(hex: "#3a2a0c"), Color(hex: "#5a3f10")], startPoint: .leading, endPoint: .trailing))
                               : AnyShapeStyle(Color(L.ink)))
            }
            .overlay(alignment: .bottom) {
                if t.undo {
                    GeometryReader { g in Capsule().fill(Color(L.accent)).frame(width: g.size.width * progress, height: 3) }
                        .frame(height: 3).padding(.horizontal, 22)
                }
            }
            .padding(.horizontal, 16)
            .transition(.move(edge: .top).combined(with: .opacity))
            .id(t.id)
            .onAppear {
                progress = 1
                if t.undo { withAnimation(.linear(duration: t.seconds)) { progress = 0 } }
            }
        }
    }
}

extension View {
    /// Pages without a navigation bar: the status bar area takes the page colour, so lines scrolling under the clock
    /// don't show through it.
    ///
    /// The strip is pinned to the screen's top whatever the page's own position: a zero-height strip stretched into the
    /// safe area (as before) only reached the clock when the page started exactly under it, so a page whose top already
    /// runs under the clock (a book's page and its header) or a scroll view drawing under it got nothing, and its lines
    /// ran over the clock and the battery. A page that starts lower (a sheet) never reaches the clock and gets none.
    /// `on`: off while there is nothing under the clock but the page's own top (HeroAtTop).
    func statusBarBackdrop(_ c: Color, on: Bool = true) -> some View {
        let top = Screen.topInset
        return overlay(alignment: .top) {
            GeometryReader { g in
                let y = g.frame(in: .global).minY
                if y < top + 2 {
                    c.opacity(on ? 0.96 : 0)
                        .animation(.easeOut(duration: 0.18), value: on)
                        .frame(width: g.size.width, height: top)
                        .offset(y: -y)
                }
            }
            .allowsHitTesting(false)
            .accessibilityHidden(true)
        }
    }
}

/// The web app's splash (07-app.js, style.css .splash): the name, the verse and its poet, for 1.7 s (0.45 s with
/// reduced motion), then a fade; a tap skips it.
struct SplashView: View {
    let done: () -> Void
    @Environment(\.look) private var L
    @Environment(\.accessibilityReduceMotion) private var reduce
    @State private var shown = false
    @State private var leaving = false

    var body: some View {
        ZStack {
            Color(L.bg).ignoresSafeArea()
            VStack(spacing: 8) {
                Text("جَليس").font(JFont.display(58, .bold)).foregroundStyle(Color(L.primary))
                    .scaleEffect(shown || reduce ? 1 : 0.9).opacity(shown || reduce ? 1 : 0)
                    .animation(reduce ? nil : .timingCurve(0.2, 0.9, 0.25, 1.1, duration: 0.7), value: shown)
                Text("وخيرُ جليسٍ في الزمانِ كتابُ").font(JFont.quote(21)).multilineTextAlignment(.center).foregroundStyle(Color(L.ink).opacity(0.85))
                    .offset(y: shown || reduce ? 0 : 10).opacity(shown || reduce ? 1 : 0)
                    .animation(reduce ? nil : .timingCurve(0.2, 0.8, 0.2, 1, duration: 0.6).delay(0.35), value: shown)
                Text("المتنبي").font(JFont.body(12)).foregroundStyle(Color(L.ink2))
                    .offset(y: shown || reduce ? 0 : 10).opacity(shown || reduce ? 1 : 0)
                    .animation(reduce ? nil : .timingCurve(0.2, 0.8, 0.2, 1, duration: 0.6).delay(0.5), value: shown)
            }
            .padding(24)
            .scaleEffect(leaving ? 1.04 : 1)
        }
        .opacity(leaving ? 0 : 1)
        .contentShape(Rectangle())
        .onTapGesture { leave() }
        .onAppear {
            shown = true
            DispatchQueue.main.asyncAfter(deadline: .now() + (reduce ? 0.45 : 1.7)) { leave() }
        }
        .accessibilityHidden(true)
    }

    private func leave() {
        guard !leaving else { return }
        withAnimation(.easeOut(duration: 0.5)) { leaving = true }
        DispatchQueue.main.asyncAfter(deadline: .now() + 0.65) { done() }
    }
}

/// Ends typing first (a number field hands over its value only when editing ends), then runs the action: so tapping
/// «حفظ» right after typing a page count saves that count.
/// Two boxes for a length of time, hours and minutes. Each keeps what is typed in it: 90 minutes is an hour and a half
/// (it became 59 without a word), and the two are set right once he has left both. A box touched is taken whole, so what
/// he types replaces its number (90 beside a «0» could come out as 900).
struct HoursMinutes<Boxes: View>: View {
    @Binding var minutes: Double
    @ViewBuilder let boxes: (Binding<Double>, Binding<Double>) -> Boxes
    @State private var h = 0.0
    @State private var m = 0.0
    /// the field being typed in, here or anywhere on the page
    @State private var typing: ObjectIdentifier?

    var body: some View {
        boxes(Binding(get: { h }, set: { h = $0; write($0, m) }), Binding(get: { m }, set: { m = $0; write(h, $0) }))
            .onAppear(perform: split)
            .onChange(of: minutes) { v in if Self.total(h, m) != Self.whole(v) { split() } }
            .onReceive(NotificationCenter.default.publisher(for: UITextField.textDidBeginEditingNotification)) { n in
                guard let f = n.object as? UITextField else { return }
                typing = ObjectIdentifier(f)
                guard f.keyboardType == .asciiCapableNumberPad else { return }
                DispatchQueue.main.async { if f.isFirstResponder { f.selectedTextRange = f.textRange(from: f.beginningOfDocument, to: f.endOfDocument) } }
            }
            .onReceive(NotificationCenter.default.publisher(for: UITextField.textDidEndEditingNotification)) { n in
                if let f = n.object as? UITextField, typing == ObjectIdentifier(f) { typing = nil }
                // (after the box has given its last number; from one box to the other nothing moves under his finger)
                DispatchQueue.main.asyncAfter(deadline: .now() + 0.05) { if typing == nil { split() } }
            }
    }

    private func write(_ h: Double, _ m: Double) {
        let t = Self.total(h, m)
        if t != Self.whole(minutes) { minutes = t }
    }

    private func split() { (h, m) = Self.parts(minutes) }

    /// (a very long number typed can't crash Int(), nor a negative one)
    static func whole(_ v: Double) -> Double { Double(max(0, safeInt(v))) }
    static func total(_ h: Double, _ m: Double) -> Double { whole(min(max(0, h), 1e6) * 60 + min(max(0, m), 1e6)) }
    static func parts(_ minutes: Double) -> (Double, Double) { let t = Int(whole(minutes)); return (Double(t / 60), Double(t % 60)) }
}

@MainActor func afterEditing(_ f: @escaping () -> Void) {
    UIApplication.shared.sendAction(#selector(UIResponder.resignFirstResponder), to: nil, from: nil, for: nil)
    DispatchQueue.main.asyncAfter(deadline: .now() + 0.05) { f() }
}

/// Spoilers in your own notes and reviews (answers-round2 س64): blurred, with a line saying so, until tapped; only when
/// «إخفاء الحرق» is on in the settings.
private struct SpoilerCover: ViewModifier {
    let on: Bool
    @State private var shown = false
    @Environment(\.look) private var L
    func body(content: Content) -> some View {
        if on && !shown && Library.shared.state.settings.raw.bool("spoilers", true) {
            content
                .blur(radius: 8)
                .overlay {
                    Label("فيه حرق، اضغط لتشوفه", systemImage: "eye.slash").font(JFont.body(13.5, .medium)).foregroundStyle(Color(L.ink))
                        .padding(.horizontal, 12).padding(.vertical, 6)
                        .background(Capsule().fill(Color(L.surface2)))
                }
                .contentShape(Rectangle())
                .onTapGesture { withAnimation(.easeOut(duration: 0.2)) { shown = true } }
                .accessibilityAddTraits(.isButton)
        } else {
            content
        }
    }
}

extension View {
    func spoiler(_ on: Bool) -> some View { modifier(SpoilerCover(on: on)) }
}

extension View {
    /// On a wide screen (iPad), a page's column stays at a reading width, in the middle; on a phone nothing changes.
    func readableColumn(_ width: CGFloat = 720) -> some View {
        frame(maxWidth: width).frame(maxWidth: .infinity)
    }
}

/// A wide screen (iPad, or a phone on its side): more columns where a grid would otherwise stretch.
@MainActor
enum Screen {
    static var wide: Bool { UIScreen.main.bounds.width > 700 }
    /// the status bar's height (the key window's top safe area)
    static var topInset: CGFloat {
        UIApplication.shared.connectedScenes.compactMap { $0 as? UIWindowScene }
            .flatMap(\.windows).first { $0.isKeyWindow }?.safeAreaInsets.top ?? 47
    }
}

/// A day that may not be known: none until it is picked (today to begin with), and a way back to none. Kept as the
/// library keeps days, yyyy-mm-dd (three forms asked for it typed that way, letter by letter).
struct JDayRow: View {
    let title: String
    @Binding var day: String
    @Environment(\.look) private var L

    var body: some View {
        HStack(spacing: 8) {
            if let ms = Words.fromIso(day) {
                DatePicker(title, selection: Binding(get: { Millis.date(ms) }, set: { day = Words.dkey(Millis.ms($0)) }), displayedComponents: .date)
                    .environment(\.locale, Lang.locale).environment(\.calendar, Calendar.greg)
                Button { day = "" } label: { Image(systemName: "xmark.circle.fill").foregroundStyle(Color(L.ink2)).frame(width: 32, height: 44) }
                    .buttonStyle(.plain).accessibilityLabel("بدون تاريخ")
            } else {
                Text(title)
                Spacer(minLength: 0)
                Button("اختر اليوم") { day = Words.dkey(Millis.now) }.font(JFont.body(15, .medium)).foregroundStyle(Color(L.primary)).buttonStyle(.plain)
                    .frame(minHeight: 44)
            }
        }
        .font(JFont.body(15)).foregroundStyle(Color(L.ink))
    }
}

/// A book's page keeps its cover's colour up to the edge of the screen until it is scrolled (a dark strip cut it under the
/// clock). Told by the scroll view itself (iOS 18); before that the strip stays.
struct HeroAtTop: ViewModifier {
    @Binding var scrolled: Bool
    /// a cover's colour is really up there (a novel only looked at has none)
    var hero = true
    /// where the page was left: it comes back there from a page over it
    @State private var down = false
    @State private var id = UUID()
    @Environment(\.flightTab) private var tab
    @Environment(\.inBookLayer) private var layered

    func body(content: Content) -> some View {
        if #available(iOS 18.0, *) {
            content
                .onAppear { scrolled = down; tell(down, hero) }
                .onScrollGeometryChange(for: Bool.self) { $0.contentOffset.y + $0.contentInsets.top > 6 } action: { _, s in down = s; scrolled = s; tell(s, hero) }
                .onChange(of: hero) { h in tell(down, h) }
                .onDisappear { ClockInk.shared.drop(id) }
        } else {
            content
        }
    }

    private func tell(_ s: Bool, _ h: Bool) {
        guard let t = layered ? BookLayer.shared.tab : tab else { return }
        ClockInk.shared.put(id, t, light: h && !s)
    }
}

/// The clock's colour (2.7): white over a cover's colour, in the light look too, where it stayed black on the library's dark
/// top until the system noticed; as the system has it everywhere else.
@MainActor
final class ClockInk {
    static let shared = ClockInk()
    private var pages: [(id: UUID, tab: Router.Tab, light: Bool)] = []
    /// the library's covers are up, with their colour behind the clock
    var library = false { didSet { tell() } }
    /// the launch's own page is over everything
    var splash = true { didSet { tell() } }
    private var said = UIStatusBarStyle.default

    var style: UIStatusBarStyle {
        guard !splash else { return .default }
        let t = Router.shared.tab
        if let p = pages.last(where: { $0.tab == t }) { return p.light ? .lightContent : .default }
        // a book's page is over the library and says nothing of a colour behind the clock (the iPad's, in two parts, has its strip)
        if BookLayer.shared.covering && BookLayer.shared.tab == t { return .default }
        return t == .library && library ? .lightContent : .default
    }

    func put(_ id: UUID, _ tab: Router.Tab, light: Bool) {
        if let i = pages.firstIndex(where: { $0.id == id }) { pages[i].light = light } else { pages.append((id, tab, light)) }
        tell()
    }
    func drop(_ id: UUID) { pages.removeAll { $0.id == id }; tell() }

    func tell() {
        let s = style
        guard s != said else { return }
        said = s
        NovelBridge.host?.setNeedsStatusBarAppearanceUpdate()
    }
}
