import UIKit
import SwiftUI
import Translation

// MARK: - the bar over selected words (2.6.2)

/// Jalees's own bar over a selection, in place of the system's menu (his note: iOS folded «نسخ» away behind «›» and
/// unfolded the rest into a list). Every action shows at full size, five to a page, and the pages are swiped between, or
/// reached with the arrow at the edge; dots under them say how many there are. The first page holds what is used most
/// (تظليل، نسخ، ملاحظة، للدفتر، استبدال), the next looking up and sending (المعجم، ترجمة، الويب، مشاركة), the last the
/// picture card, his named colours and «اقرأ من هنا» (read aloud behind, as he asked). «للدفتر» opens its kinds in
/// place, with a way back. Outside the chapter's text (a comment) only copying, looking up and sending show.
final class SelectionBar: UIVisualEffectView, UIScrollViewDelegate {
    struct Item {
        let id: String
        let symbol: String
        let title: String
        var tint: UIColor? = nil
    }

    let inBook: Bool
    private let pages: [[Item]]
    private let kinds: [Item]
    private let act: (String) -> Void
    private let rtl: Bool
    private let scroll = PagesScroll()
    /// where the selected words are, for the walks (build 112: the finger held one place, the word chosen was lower)
    private let anchor = UIView()
    private var pageViews: [UIView] = []
    private let dotsRow = UIStackView()
    private var dots: [UIView] = []
    private let leftArrow = UIButton(type: .system)
    private let rightArrow = UIButton(type: .system)
    /// «للدفتر»'s kinds, over the pages while open
    private var kindsView: UIView?
    private(set) var page = 0

    private static let rowHeight: CGFloat = 54
    private static let perPage = 5
    private var height: CGFloat { pages.count > 1 ? 8 + Self.rowHeight + 18 : 8 + Self.rowHeight + 8 }

    init(pages: [[Item]], kinds: [Item], inBook: Bool, rtl: Bool, act: @escaping (String) -> Void) {
        self.pages = pages.filter { !$0.isEmpty }
        self.kinds = kinds
        self.inBook = inBook
        self.rtl = rtl
        self.act = act
        super.init(effect: Glass.effect(interactive: false))
        overrideUserInterfaceStyle = .dark
        clipsToBounds = true
        layer.cornerRadius = 22
        accessibilityIdentifier = "jalees-selbar"
        anchor.isAccessibilityElement = true
        anchor.accessibilityIdentifier = "sel-anchor"
        anchor.accessibilityLabel = "selection"
        anchor.alpha = 0.02
        anchor.frame = CGRect(x: 0, y: 0, width: 1, height: 1)
        build()
        contentView.addSubview(anchor)
    }

    required init?(coder: NSCoder) { fatalError("no storyboard") }

    // MARK: building

    private func button(_ it: Item) -> UIButton {
        var cfg = UIButton.Configuration.plain()
        var img = UIImage(systemName: it.symbol, withConfiguration: UIImage.SymbolConfiguration(pointSize: 17, weight: .medium))
        if let t = it.tint { img = img?.withTintColor(t, renderingMode: .alwaysOriginal) }
        cfg.image = img
        cfg.title = it.title.tr
        cfg.imagePlacement = .top
        cfg.imagePadding = 4
        cfg.baseForegroundColor = .white
        cfg.titleLineBreakMode = .byTruncatingTail
        cfg.contentInsets = NSDirectionalEdgeInsets(top: 4, leading: 2, bottom: 4, trailing: 2)
        cfg.titleTextAttributesTransformer = UIConfigurationTextAttributesTransformer { a in
            var b = a
            b.font = UIFont.systemFont(ofSize: 11, weight: .medium)
            return b
        }
        let b = UIButton(configuration: cfg, primaryAction: UIAction { [weak self] _ in self?.tapped(it.id) })
        b.accessibilityLabel = it.title.tr
        b.accessibilityIdentifier = "sel-" + it.id
        b.titleLabel?.numberOfLines = 1
        return b
    }

    private func pageView(_ items: [Item]) -> UIView {
        let v = UIView()
        for it in items { v.addSubview(button(it)) }
        return v
    }

    private func build() {
        // pages by the swipe's direction (a quick short swipe snapped back on a paging scroll: builds 115–122)
        scroll.isPagingEnabled = false
        scroll.decelerationRate = .fast
        scroll.showsHorizontalScrollIndicator = false
        scroll.showsVerticalScrollIndicator = false
        scroll.alwaysBounceVertical = false
        scroll.delegate = self
        scroll.delaysContentTouches = false
        contentView.addSubview(scroll)
        for p in pages {
            let v = pageView(p)
            pageViews.append(v)
            scroll.addSubview(v)
        }
        // the arrows at the edges: toward the next page is the left in Arabic
        for (b, symbol) in [(leftArrow, "chevron.left"), (rightArrow, "chevron.right")] {
            b.setImage(UIImage(systemName: symbol, withConfiguration: UIImage.SymbolConfiguration(pointSize: 13, weight: .semibold)), for: .normal)
            b.tintColor = UIColor.white.withAlphaComponent(0.8)
            contentView.addSubview(b)
        }
        leftArrow.addAction(UIAction { [weak self] _ in self?.step(towardLeft: true) }, for: .touchUpInside)
        rightArrow.addAction(UIAction { [weak self] _ in self?.step(towardLeft: false) }, for: .touchUpInside)
        dotsRow.axis = .horizontal
        dotsRow.spacing = 6
        dotsRow.alignment = .center
        dotsRow.semanticContentAttribute = rtl ? .forceRightToLeft : .forceLeftToRight
        dotsRow.isUserInteractionEnabled = false
        for _ in pages {
            let d = UIView()
            d.backgroundColor = .white
            d.layer.cornerRadius = 3
            d.translatesAutoresizingMaskIntoConstraints = false
            NSLayoutConstraint.activate([d.widthAnchor.constraint(equalToConstant: 6), d.heightAnchor.constraint(equalToConstant: 6)])
            dots.append(d)
            dotsRow.addArrangedSubview(d)
        }
        dotsRow.isHidden = pages.count < 2
        contentView.addSubview(dotsRow)
        refresh()
    }

    // MARK: layout

    /// where page i sits in the scroll: the first page at the right in Arabic
    private func slot(_ i: Int) -> Int { rtl ? pages.count - 1 - i : i }

    private func layOut(_ v: UIView, width w: CGFloat) {
        let n = v.subviews.count
        guard n > 0 else { return }
        let slotW = w / CGFloat(max(Self.perPage, n))
        let x0 = (w - slotW * CGFloat(n)) / 2
        for (j, b) in v.subviews.enumerated() {
            let col = rtl ? n - 1 - j : j
            b.frame = CGRect(x: x0 + CGFloat(col) * slotW, y: 0, width: slotW, height: Self.rowHeight)
        }
    }

    override func layoutSubviews() {
        super.layoutSubviews()
        let b = contentView.bounds
        let many = pages.count > 1
        let side: CGFloat = many ? 24 : 6
        let top: CGFloat = 8
        let w = b.width - side * 2
        scroll.frame = CGRect(x: side, y: top, width: w, height: Self.rowHeight)
        for (i, v) in pageViews.enumerated() {
            v.frame = CGRect(x: CGFloat(slot(i)) * w, y: 0, width: w, height: Self.rowHeight)
            layOut(v, width: w)
        }
        scroll.contentSize = CGSize(width: w * CGFloat(pages.count), height: Self.rowHeight)
        if !scroll.isDragging && !scroll.isDecelerating { scroll.contentOffset = CGPoint(x: CGFloat(slot(page)) * w, y: 0) }
        // 34 points wide, the whole row high: easy to hit at the bar's edge
        leftArrow.frame = CGRect(x: 0, y: top, width: side + 10, height: Self.rowHeight)
        rightArrow.frame = CGRect(x: b.width - side - 10, y: top, width: side + 10, height: Self.rowHeight)
        let dw = CGFloat(dots.count) * 6 + CGFloat(max(0, dots.count - 1)) * 6
        dotsRow.frame = CGRect(x: (b.width - dw) / 2, y: top + Self.rowHeight + 4, width: dw, height: 8)
        if let k = kindsView {
            k.frame = CGRect(x: 6, y: top, width: b.width - 12, height: Self.rowHeight)
            layOut(k, width: k.bounds.width)
        }
    }

    // MARK: pages

    private func refresh() {
        for (i, d) in dots.enumerated() { d.alpha = i == page ? 1 : 0.35 }
        let many = pages.count > 1 && kindsView == nil
        // toward the left: the next page in Arabic, the previous one in English
        let leftGoes = rtl ? page < pages.count - 1 : page > 0
        let rightGoes = rtl ? page > 0 : page < pages.count - 1
        leftArrow.alpha = many && leftGoes ? 1 : 0
        rightArrow.alpha = many && rightGoes ? 1 : 0
        leftArrow.isEnabled = many && leftGoes
        rightArrow.isEnabled = many && rightGoes
        let next = rtl ? leftArrow : rightArrow, prev = rtl ? rightArrow : leftArrow
        next.accessibilityLabel = "الصفحة التالية".tr
        prev.accessibilityLabel = "الصفحة السابقة".tr
        next.accessibilityIdentifier = "sel-next"
        prev.accessibilityIdentifier = "sel-prev"
        // a page out of sight is not read out (VoiceOver) nor found by a finger
        for (i, v) in pageViews.enumerated() { v.accessibilityElementsHidden = i != page || kindsView != nil }
    }

    private func go(to p: Int) {
        guard (0..<pages.count).contains(p) else { return }
        let w = scroll.bounds.width
        scroll.setContentOffset(CGPoint(x: CGFloat(slot(p)) * w, y: 0), animated: true)
        if UIAccessibility.isVoiceOverRunning || w == 0 { page = p; refresh() }
    }

    /// a page, or «للدفتر»'s kinds (-1), shown straight away (the build's pictures)
    func show(page p: Int) {
        if p < 0 { openKinds(); return }
        page = max(0, min(pages.count - 1, p))
        refresh()
        setNeedsLayout()
    }

    private func step(towardLeft: Bool) {
        // the page to the left is the next one in Arabic
        go(to: page + (towardLeft == rtl ? 1 : -1))
    }

    /// the slot a drag began on
    private var slotAtDrag: Int?

    func scrollViewWillBeginDragging(_ s: UIScrollView) {
        let w = s.bounds.width
        slotAtDrag = w > 0 ? Int((s.contentOffset.x / w).rounded()) : nil
    }

    /// Where a drag ends: one page on in the direction it went (any quick swipe), else the nearest page.
    func scrollViewWillEndDragging(_ s: UIScrollView, withVelocity v: CGPoint, targetContentOffset t: UnsafeMutablePointer<CGPoint>) {
        let w = s.bounds.width
        guard w > 0 else { return }
        let start = slotAtDrag ?? Int((s.contentOffset.x / w).rounded())
        var slot = Int((s.contentOffset.x / w).rounded())
        if v.x > 0.1 { slot = start + 1 } else if v.x < -0.1 { slot = start - 1 }
        slot = max(0, min(pages.count - 1, slot))
        t.pointee.x = CGFloat(slot) * w
        slotAtDrag = nil
    }

    func scrollViewDidScroll(_ s: UIScrollView) {
        let w = s.bounds.width
        guard w > 0 else { return }
        let sl = Int((s.contentOffset.x / w).rounded())
        let p = rtl ? pages.count - 1 - sl : sl
        if p != page, (0..<pages.count).contains(p) {
            page = p
            refresh()
            Haptics.play("sel")
        }
    }

    // MARK: actions

    private func tapped(_ id: String) {
        switch id {
        case "notebook": openKinds()
        case "kinds-back": closeKinds()
        default: act(id)
        }
    }

    /// «للدفتر»: its kinds in place of the pages, the first item the way back
    private func openKinds() {
        guard kindsView == nil else { return }
        let back = Item(id: "kinds-back", symbol: rtl ? "chevron.right" : "chevron.left", title: "رجوع")
        let v = pageView([back] + kinds)
        v.alpha = 0
        kindsView = v
        contentView.addSubview(v)
        setNeedsLayout()
        layoutIfNeeded()
        v.transform = CGAffineTransform(translationX: rtl ? -24 : 24, y: 0)
        refresh()
        UIView.animate(withDuration: 0.2) {
            v.alpha = 1
            v.transform = .identity
            self.scroll.alpha = 0
            self.dotsRow.alpha = 0
        }
        UIAccessibility.post(notification: .layoutChanged, argument: v.subviews.first)
    }

    private func closeKinds() {
        guard let v = kindsView else { return }
        kindsView = nil
        refresh()
        UIView.animate(withDuration: 0.18, animations: {
            v.alpha = 0
            v.transform = CGAffineTransform(translationX: self.rtl ? -24 : 24, y: 0)
            self.scroll.alpha = 1
            self.dotsRow.alpha = 1
        }, completion: { _ in v.removeFromSuperview() })
    }

    // MARK: on the page

    /// Over the selection when there is room (under it otherwise, clear of its lower handle), centred on it.
    func place(near r: CGRect, in host: UIView) {
        let w = min(host.bounds.width - 24, 380)
        let h = height
        let safe = host.safeAreaInsets
        var y = r.minY - h - 12
        if y < safe.top + 6 {
            y = r.maxY + 30
            if y + h > host.bounds.height - safe.bottom - 6 { y = host.bounds.height - safe.bottom - h - 6 }
        }
        let x = min(max(12, r.midX - w / 2), host.bounds.width - w - 12)
        let f = CGRect(x: x, y: y, width: w, height: h)
        anchor.accessibilityValue = "\(Int(r.minY)),\(Int(r.maxY))"
        isUserInteractionEnabled = true
        if superview == nil {
            frame = f
            alpha = 0
            transform = CGAffineTransform(scaleX: 0.94, y: 0.94)
            host.addSubview(self)
            UIView.animate(withDuration: 0.22, delay: 0, usingSpringWithDamping: 0.85, initialSpringVelocity: 0) {
                self.alpha = 1
                self.transform = .identity
            }
        } else if alpha < 0.5 {
            transform = .identity
            frame = f
            UIView.animate(withDuration: 0.16) { self.alpha = 1 }
        } else {
            UIView.animate(withDuration: 0.2) { self.frame = f }
        }
    }

    /// The handles are being dragged (or the page scrolls): out of the way until they rest.
    func stepAside() {
        isUserInteractionEnabled = false
        UIView.animate(withDuration: 0.12) { self.alpha = 0 }
    }

    func dismiss() {
        UIView.animate(withDuration: 0.14, animations: { self.alpha = 0 }, completion: { _ in self.removeFromSuperview() })
    }
}

/// The bar's pages: a swipe that starts on one of its buttons turns the page (a scroll view leaves a touch on a button
/// to the button, so a swipe from «نسخ» went nowhere: build 112's walk).
final class PagesScroll: UIScrollView {
    override func touchesShouldCancel(in view: UIView) -> Bool { true }
}

// MARK: - «ترجمة»: the system's translation, over the selection

/// The system's own translation card for the selected words (iOS 17.4 and later), anchored where they are.
@available(iOS 17.4, *)
struct TranslateAnchor: View {
    let text: String
    let done: () -> Void
    @State private var shown = false

    var body: some View {
        Color.clear
            .translationPresentation(isPresented: $shown, text: text)
            .onAppear { DispatchQueue.main.async { shown = true } }
            .onChange(of: shown) { _, on in if !on { done() } }
    }
}
