import SwiftUI
import UIKit

// Jalees's one system (docs/plan/design-2.5.md, section 2): the sizes, corners and colours every screen uses, and the
// pieces built from them (an icon tile, a card of rows, the rows themselves, the search field, the field look). A
// screen takes these instead of drawing its own button, card or row.

// MARK: - tokens

/// Spacing.
enum JSpace {
    static let xxs: CGFloat = 4
    static let xs: CGFloat = 6
    static let s: CGFloat = 8
    static let m: CGFloat = 12
    static let l: CGFloat = 16
    static let xl: CGFloat = 24
    static let xxl: CGFloat = 32
}

/// Corners.
enum JRadius {
    static let tile: CGFloat = 8
    static let small: CGFloat = 10
    static let control: CGFloat = 12
    static let button: CGFloat = 14
    static let card: CGFloat = 16
}

/// Heights and sizes.
enum JSize {
    /// a row, at least
    static let row: CGFloat = 52
    /// a touch target, at least
    static let touch: CGFloat = 44
    static let button: CGFloat = 48
    static let buttonSmall: CGFloat = 36
    /// a round icon button inside content / in a header
    static let circle: CGFloat = 36
    static let circleHeader: CGFloat = 44
    static let tile: CGFloat = 30
    static let field: CGFloat = 46
}

/// Calm colours, one for each kind of thing (a settings topic, a kind of adding): found by colour as well as by name.
/// Each has a light and a dark form that sit with every accent the owner can pick.
enum JHue: String, CaseIterable {
    case teal, violet, amber, blue, coral, rose, green, slate

    func color(dark: Bool) -> UIColor {
        let pair: (String, String)
        switch self {
        case .teal: pair = ("#1f7a6b", "#5cc2ae")
        case .violet: pair = ("#6a55c2", "#ab9cf2")
        case .amber: pair = ("#a8650f", "#f0b25a")
        case .blue: pair = ("#2f6fb8", "#82b6ee")
        case .coral: pair = ("#c2553a", "#f2967d")
        case .rose: pair = ("#b5466a", "#ee93b1")
        case .green: pair = ("#3a8a52", "#7dd197")
        case .slate: pair = ("#4f6a78", "#a2bcc9")
        }
        return UIColor(hex: String((dark ? pair.1 : pair.0).dropFirst()))
    }
}

// MARK: - icon tile

/// A topic's icon: the glyph in its colour on a soft square of the same colour (never the amber note colour: that was
/// the brown the owner saw in the settings).
struct JIconTile: View {
    let symbol: String
    var hue: JHue = .teal
    var size: CGFloat = JSize.tile
    @Environment(\.look) private var L

    var body: some View {
        let c = Color(hue.color(dark: L.dark))
        Image(systemName: symbol)
            .font(.system(size: size * 0.5, weight: .semibold))
            .foregroundStyle(c)
            .frame(width: size, height: size)
            .background(RoundedRectangle(cornerRadius: JRadius.tile, style: .continuous).fill(c.opacity(L.dark ? 0.22 : 0.15)))
            .accessibilityHidden(true)
    }
}

// MARK: - a card of rows

/// Rows in one rounded card, each with a line under it (the last line sits on the card's own edge).
struct JGroup<Content: View>: View {
    @ViewBuilder let content: () -> Content
    @Environment(\.look) private var L

    var body: some View {
        VStack(spacing: 0) { content() }
            .frame(maxWidth: .infinity)
            .background(RoundedRectangle(cornerRadius: JRadius.card, style: .continuous).fill(Color(L.surface)))
            .clipShape(RoundedRectangle(cornerRadius: JRadius.card, style: .continuous))
            .overlay(RoundedRectangle(cornerRadius: JRadius.card, style: .continuous).strokeBorder(Color(L.line), lineWidth: 1))
    }
}

/// A titled card of rows, with an optional line under it.
struct JFormSection<Content: View>: View {
    var title: String? = nil
    var note: String? = nil
    @ViewBuilder let content: () -> Content
    @Environment(\.look) private var L

    var body: some View {
        VStack(alignment: .leading, spacing: JSpace.s) {
            if let t = title, !t.isEmpty { JSectionTitle(text: t) }
            JGroup { content() }
            if let n = note, !n.isEmpty {
                Text(n).font(JFont.body(13)).foregroundStyle(Color(L.ink2)).lineSpacing(3)
                    .fixedSize(horizontal: false, vertical: true)
                    .padding(.horizontal, JSpace.xxs)
            }
        }
    }
}

/// The title over a card (one size for every card's title).
struct JSectionTitle: View {
    let text: String
    @Environment(\.look) private var L
    var body: some View {
        Text(text).font(JFont.display(17, .semibold)).foregroundStyle(Color(L.ink))
            .padding(.horizontal, JSpace.xxs)
            .accessibilityAddTraits(.isHeader)
    }
}

/// One cell of a card: the row's padding and height, and its line.
struct JCell<Content: View>: View {
    /// where the line under it starts (after the icon when there is one)
    var inset: CGFloat = 14
    @ViewBuilder let content: () -> Content
    @Environment(\.look) private var L

    var body: some View {
        content()
            .padding(.horizontal, 14).padding(.vertical, 10)
            .frame(maxWidth: .infinity, minHeight: JSize.row, alignment: .leading)
            .overlay(alignment: .bottom) { Rectangle().fill(Color(L.line)).frame(height: 1).padding(.leading, inset) }
    }
}

/// A row's words: the title and the line under it.
struct JRowTitle: View {
    let title: String
    var sub: String? = nil
    var danger = false
    @Environment(\.look) private var L

    var body: some View {
        VStack(alignment: .leading, spacing: 2) {
            Text(title).font(JFont.body(16)).foregroundStyle(Color(danger ? L.danger : L.ink))
                .fixedSize(horizontal: false, vertical: true)
            if let s = sub, !s.isEmpty {
                Text(s).font(JFont.body(13)).foregroundStyle(Color(L.ink2)).lineSpacing(2)
                    .fixedSize(horizontal: false, vertical: true)
            }
        }
    }
}

/// What a tappable row shows: its tile, words, and at the end a value, a check, or the chevron.
struct JRowContent: View {
    var icon: String? = nil
    var hue: JHue = .teal
    let title: String
    var sub: String? = nil
    var value: String? = nil
    var checked = false
    var chevron = false
    var danger = false
    var busy = false
    @Environment(\.look) private var L

    var body: some View {
        JCell(inset: icon == nil ? 14 : 56) {
            HStack(spacing: 12) {
                if let i = icon { JIconTile(symbol: i, hue: danger ? .rose : hue) }
                JRowTitle(title: title, sub: sub, danger: danger)
                Spacer(minLength: 8)
                if busy { ProgressView().controlSize(.small) }
                if let v = value, !v.isEmpty {
                    Text(v).font(JFont.body(14)).foregroundStyle(Color(L.ink2)).lineLimit(1)
                }
                if checked { Image(systemName: "checkmark").font(.system(size: 15, weight: .semibold)).foregroundStyle(Color(L.primary)) }
                if chevron { Image(systemName: "chevron.forward").font(.system(size: 13, weight: .semibold)).foregroundStyle(Color(L.ink2)) }
            }
        }
        .contentShape(Rectangle())
    }
}

/// A row that opens a page.
struct JNavRow<Destination: View>: View {
    var icon: String? = nil
    var hue: JHue = .teal
    let title: String
    var sub: String? = nil
    var value: String? = nil
    @ViewBuilder let destination: () -> Destination

    var body: some View {
        NavigationLink { destination() } label: {
            JRowContent(icon: icon, hue: hue, title: title, sub: sub, value: value, chevron: true)
        }
        .buttonStyle(JRowPress())
    }
}

/// A row that does something (or opens a sheet).
struct JButtonRow: View {
    var icon: String? = nil
    var hue: JHue = .teal
    let title: String
    var sub: String? = nil
    var value: String? = nil
    var checked = false
    var chevron = false
    var danger = false
    var busy = false
    let action: () -> Void

    var body: some View {
        Button(action: action) {
            JRowContent(icon: icon, hue: hue, title: title, sub: sub, value: value, checked: checked, chevron: chevron, danger: danger, busy: busy)
        }
        .buttonStyle(JRowPress())
        .accessibilityAddTraits(checked ? [.isSelected] : [])
    }
}

/// Jalees's switch, for every switch in the app (the reader's sheets too, in the system's green). The system's switch,
/// in an Arabic phone with Jalees's direction set on its windows, drew an off switch with its knob on the same side as
/// an on one: only the colour told them apart (QA 2.5 #30). Here the colour and the knob's side both follow the state:
/// on is the tint with the knob at the trailing end (the left in Arabic), off is grey with the knob at the leading end.
/// VoiceOver and the walks read it as the system's switch (its value 0 / 1).
struct JSwitchStyle: ToggleStyle {
    var tint: Color? = nil
    func makeBody(configuration: Configuration) -> some View { JSwitchBody(configuration: configuration, tint: tint) }
}

private struct JSwitchBody: View {
    let configuration: ToggleStyleConfiguration
    let tint: Color?
    @Environment(\.look) private var L
    @Environment(\.isEnabled) private var enabled
    @Environment(\.colorScheme) private var scheme

    var body: some View {
        let on = configuration.isOn
        HStack(spacing: 12) {
            configuration.label
            Spacer(minLength: 8)
            ZStack(alignment: on ? .trailing : .leading) {
                Capsule()
                    .fill(on ? (tint ?? Color(L.primary)) : Color(white: scheme == .dark ? 0.30 : 0.80))
                Circle()
                    .fill(Color.white)
                    .shadow(color: .black.opacity(0.22), radius: 2, y: 1)
                    .padding(2)
            }
            .frame(width: 51, height: 31)
            .opacity(enabled ? 1 : 0.45)
            .animation(.spring(response: 0.26, dampingFraction: 0.82), value: on)
        }
        .contentShape(Rectangle())
        .onTapGesture {
            guard enabled else { return }
            configuration.isOn.toggle()
            Haptics.play("sel")
        }
        .accessibilityRepresentation {
            Toggle(isOn: configuration.$isOn) { configuration.label }
        }
    }
}

/// A row with a switch.
struct JToggleRow: View {
    var icon: String? = nil
    var hue: JHue = .teal
    let title: String
    var sub: String? = nil
    @Binding var on: Bool
    @Environment(\.look) private var L

    var body: some View {
        JCell(inset: icon == nil ? 14 : 56) {
            Toggle(isOn: $on) {
                HStack(spacing: 12) {
                    if let i = icon { JIconTile(symbol: i, hue: hue) }
                    JRowTitle(title: title, sub: sub)
                }
            }
            .tint(Color(L.primary))
        }
    }
}

/// A row with a choice of a few: its title, then the choices side by side.
struct JChoiceRow<V: Hashable>: View {
    let title: String
    var sub: String? = nil
    let options: [(V, String)]
    @Binding var value: V

    var body: some View {
        JCell {
            VStack(alignment: .leading, spacing: 10) {
                JRowTitle(title: title, sub: sub)
                JSeg(options: options, value: $value)
            }
        }
    }
}

/// A row holding anything (a field, swatches, a few buttons), with the row's padding and line.
struct JContentRow<Content: View>: View {
    @ViewBuilder let content: () -> Content
    var body: some View {
        JCell { VStack(alignment: .leading, spacing: 10) { content() } }
    }
}

/// A row pressed: it dims a little, as a finger or the pointer is on it.
struct JRowPress: ButtonStyle {
    @Environment(\.look) private var L
    func makeBody(configuration: Configuration) -> some View {
        configuration.label
            .background(configuration.isPressed ? Color(L.surface2) : Color.clear)
            .hoverEffect(.highlight)
    }
}

// MARK: - a page's actions

/// What a book's or novel's page can do, all in one place and one shape (design-2.5.md 3.1–3.2): a round icon and its
/// name under it, four to a row. Used as a button's or a menu's label.
struct JActionTileLabel: View {
    let icon: String
    let title: String
    var on = false
    var danger = false
    var busy = false
    @Environment(\.look) private var L

    var body: some View {
        VStack(spacing: 6) {
            ZStack {
                Circle().fill(on ? Color(L.primary) : (danger ? Color(L.danger).opacity(0.1) : Color(L.surface)))
                Circle().strokeBorder(on ? Color(L.primary) : (danger ? Color(L.danger).opacity(0.45) : Color(L.line)), lineWidth: 1)
                if busy {
                    ProgressView().controlSize(.small)
                } else {
                    Image(systemName: icon).font(.system(size: 18, weight: .medium))
                        .foregroundStyle(Color(on ? L.onPrimary : (danger ? L.danger : L.primary)))
                }
            }
            .frame(width: 48, height: 48)
            Text(title).font(JFont.body(12, .medium)).foregroundStyle(Color(danger ? L.danger : L.ink))
                .multilineTextAlignment(.center).lineLimit(2).minimumScaleFactor(0.85)
                .fixedSize(horizontal: false, vertical: true)
        }
        .frame(maxWidth: .infinity, minHeight: 86, alignment: .top)
        .contentShape(Rectangle())
    }
}

struct JActionTile: View {
    let icon: String
    let title: String
    var on = false
    var danger = false
    var busy = false
    let action: () -> Void

    var body: some View {
        Button(action: action) { JActionTileLabel(icon: icon, title: title, on: on, danger: danger, busy: busy) }
            .buttonStyle(.plain)
            .hoverEffect(.lift)
            .accessibilityLabel(title)
    }
}

/// Four tiles to a row.
struct JActionGrid<Content: View>: View {
    @ViewBuilder let content: () -> Content
    var body: some View {
        LazyVGrid(columns: Array(repeating: GridItem(.flexible(), spacing: 6), count: 4), alignment: .center, spacing: 8) { content() }
    }
}

/// A card on a page: padding, the surface, the line around it.
struct JCardBackground: ViewModifier {
    var padding: CGFloat = JSpace.l
    @Environment(\.look) private var L
    func body(content: Content) -> some View {
        content
            .padding(padding)
            .frame(maxWidth: .infinity, alignment: .leading)
            .background(RoundedRectangle(cornerRadius: JRadius.card, style: .continuous).fill(Color(L.surface)))
            .overlay(RoundedRectangle(cornerRadius: JRadius.card, style: .continuous).strokeBorder(Color(L.line), lineWidth: 1))
    }
}

extension View {
    func jCard(padding: CGFloat = JSpace.l) -> some View { modifier(JCardBackground(padding: padding)) }
}

// MARK: - fields

/// The one look of a text field: the page's colour inside a thin line, 46 high.
struct JFieldLook: ViewModifier {
    var height: CGFloat = JSize.field
    @Environment(\.look) private var L
    func body(content: Content) -> some View {
        content
            .font(JFont.body(16)).foregroundStyle(Color(L.ink))
            .padding(.horizontal, 14).frame(minHeight: height)
            .background(RoundedRectangle(cornerRadius: JRadius.control, style: .continuous).fill(Color(L.bg)))
            .overlay(RoundedRectangle(cornerRadius: JRadius.control, style: .continuous).strokeBorder(Color(L.line), lineWidth: 1))
    }
}

extension View {
    func jField(height: CGFloat = JSize.field) -> some View { modifier(JFieldLook(height: height)) }
}

/// The one search field: a magnifier, the words, and the clear button whenever there are words.
struct JSearchField: View {
    let prompt: String
    @Binding var text: String
    var submit: () -> Void = {}
    var cleared: () -> Void = {}
    @Environment(\.look) private var L

    var body: some View {
        HStack(spacing: 8) {
            Image(systemName: "magnifyingglass").font(.system(size: 15, weight: .medium)).foregroundStyle(Color(L.ink2))
            TextField(prompt, text: $text)
                .font(JFont.body(16)).foregroundStyle(Color(L.ink))
                .autocorrectionDisabled().submitLabel(.search).onSubmit(submit)
                .clearButton($text, Color(L.ink2), cleared: cleared)
        }
        .padding(.horizontal, 12).frame(height: JSize.field)
        .background(RoundedRectangle(cornerRadius: JRadius.control, style: .continuous).fill(Color(L.surface)))
        .overlay(RoundedRectangle(cornerRadius: JRadius.control, style: .continuous).strokeBorder(Color(L.line), lineWidth: 1))
    }
}

// MARK: - the iPad

/// The iPad's own layout (a sidebar, side columns) is for a wide window; a phone, Slide Over or a narrow split keeps
/// the phone's layout.
extension UserInterfaceSizeClass {
    var wide: Bool { self == .regular }
}

/// The iPad's own layout (the sidebar and the page beside the library, Settings in two columns, the pages' wide forms,
/// the reader's side panel). Off: the owner saw it and called it a disaster (2.5, "كارثية بكل المقاييس"): phone screens
/// squeezed into columns. The iPad has the phone's layout, as in 2.4, until it is redesigned from drawings he chooses.
enum PadLayout {
    static let on = false
}
