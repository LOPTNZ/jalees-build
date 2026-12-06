import SwiftUI
import UIKit
import Vision
import WebKit

// A character's face (2.6.2, his notes): the circle that sat oddly high and was awkward to move, and a picture from
// the web without leaving Jalees.

// MARK: - «حدد مكان الوجه»

/// The circle stays in the middle of the screen and the picture moves under it, as in Contacts: drag it, pinch to
/// zoom; let go and it settles so the circle is always full. A face the phone can find is already in the circle when
/// the page opens.
struct FaceCropView: View {
    let image: UIImage
    let done: (UIImage?) -> Void
    @Environment(\.look) private var L
    /// 1: the picture's shorter side just fills the circle
    @State private var zoom: CGFloat = 1
    /// the picture's centre from the circle's, in points
    @State private var shift: CGSize = .zero
    /// zoom and shift when the fingers came down
    @State private var start: (shift: CGSize, zoom: CGFloat)?
    @State private var area: CGSize = .zero
    @State private var placed = false

    private var px: CGSize { image.size }
    private func diameter(_ a: CGSize) -> CGFloat { max(80, min(a.width - 48, a.height - 40, 420)) }
    /// points per point of the picture at zoom 1
    private func base(_ d: CGFloat) -> CGFloat { d / max(1, min(px.width, px.height)) }

    var body: some View {
        VStack(spacing: 0) {
            HStack {
                Button { done(nil) } label: { Image(systemName: "xmark").font(.system(size: 16, weight: .semibold)).frame(width: 44, height: 44) }
                    .foregroundStyle(.white).accessibilityLabel("إلغاء")
                Spacer()
                Text("حدد مكان الوجه").font(JFont.display(19, .semibold)).foregroundStyle(.white)
                Spacer()
                Color.clear.frame(width: 44, height: 44)
            }
            .padding(.horizontal, 8)
            GeometryReader { g in
                let d = diameter(g.size)
                let s = base(d) * zoom
                let hole = CGRect(x: (g.size.width - d) / 2, y: (g.size.height - d) / 2, width: d, height: d)
                ZStack {
                    Image(uiImage: image).resizable().interpolation(.high)
                        .frame(width: px.width * s, height: px.height * s)
                        .offset(shift)
                }
                .frame(width: g.size.width, height: g.size.height)
                .clipped()
                // the dark around the circle and the circle, over the area itself (inside the picture's layer, wider than
                // the screen, the dark was drawn from its edge: the hole sat beside the circle, build 112)
                .overlay {
                    Path { p in p.addRect(CGRect(origin: .zero, size: g.size)); p.addEllipse(in: hole) }
                        .fill(Color.black.opacity(0.62), style: FillStyle(eoFill: true))
                        .frame(width: g.size.width, height: g.size.height)
                        .allowsHitTesting(false)
                }
                .overlay {
                    Circle().strokeBorder(Color.white.opacity(0.9), lineWidth: 1.5)
                        .frame(width: d, height: d)
                        .allowsHitTesting(false)
                        .accessibilityHidden(true)
                }
                .contentShape(Rectangle())
                .gesture(moving(d))
                .onAppear {
                    area = g.size
                    if !placed { placed = true; findFace(d) }
                }
                .onChange(of: g.size) { a in
                    area = a
                    settle(diameter(a), animated: false)
                }
                .accessibilityElement()
                .accessibilityLabel("الصورة داخل الدائرة")
                // «full» while the picture fills the circle; the circle's size and where its centre is in this area
                .accessibilityValue(String(format: "%@ d%.0f c%.0f,%.0f", isFull(d) ? "full" : "gap", d, hole.midX, hole.midY))
                .accessibilityIdentifier("face-crop")
                .accessibilityAdjustableAction { dir in
                    zoom = dir == .increment ? min(8, zoom * 1.25) : max(1, zoom / 1.25)
                    settle(d, animated: true)
                }
            }
            // the picture moves by its real sides, whatever the language
            .environment(\.layoutDirection, .leftToRight)
            Text("حرّك الصورة بإصبعك وكبّرها بإصبعين، حتى يصير الوجه داخل الدائرة")
                .font(JFont.body(13)).foregroundStyle(.white.opacity(0.7))
                .multilineTextAlignment(.center)
                .padding(.horizontal, 24).padding(.top, 12)
            Button { finish() } label: { Label("تم", systemImage: "checkmark").frame(maxWidth: .infinity) }
                .buttonStyle(JButtonStyle(look: L, primary: true))
                .padding(.horizontal, 16).padding(.top, 12).padding(.bottom, 10)
        }
        .background(Color.black.ignoresSafeArea())
    }

    /// one finger moves the picture, two zoom it around the circle's centre; both at once do both
    private func moving(_ d: CGFloat) -> some Gesture {
        DragGesture(minimumDistance: 0).simultaneously(with: MagnificationGesture())
            .onChanged { v in
                if start == nil { start = (shift, zoom) }
                guard let s0 = start else { return }
                let t = v.first?.translation ?? .zero
                // a little under the circle while pinching; it comes back on letting go
                let z = min(8, max(0.75, s0.zoom * (v.second ?? 1)))
                let k = z / s0.zoom
                zoom = z
                shift = CGSize(width: s0.shift.width * k + t.width, height: s0.shift.height * k + t.height)
            }
            .onEnded { _ in
                start = nil
                settle(d, animated: true)
            }
    }

    private func isFull(_ d: CGFloat) -> Bool {
        let s = base(d) * zoom
        return zoom >= 0.999 && abs(shift.width) <= (px.width * s - d) / 2 + 0.5 && abs(shift.height) <= (px.height * s - d) / 2 + 0.5
    }

    /// back inside: the circle always full of the picture
    private func settle(_ d: CGFloat, animated: Bool) {
        let z = min(8, max(1, zoom))
        let k = z / zoom
        let s = base(d) * z
        let mx = max(0, (px.width * s - d) / 2), my = max(0, (px.height * s - d) / 2)
        let sh = CGSize(width: min(mx, max(-mx, shift.width * k)), height: min(my, max(-my, shift.height * k)))
        if animated {
            withAnimation(.spring(response: 0.32, dampingFraction: 0.86)) { zoom = z; shift = sh }
        } else {
            zoom = z
            shift = sh
        }
    }

    /// The largest face the phone finds, with its hair and a little room, in the circle (a drawn face may not be found:
    /// the picture then opens centred).
    private func findFace(_ d: CGFloat) {
        guard let cg = image.cgImage else { return }
        let size = px
        Task.detached(priority: .userInitiated) {
            let req = VNDetectFaceRectanglesRequest()
            try? VNImageRequestHandler(cgImage: cg, orientation: .up).perform([req])
            guard let f = req.results?.max(by: { $0.boundingBox.width * $0.boundingBox.height < $1.boundingBox.width * $1.boundingBox.height })?.boundingBox else { return }
            await MainActor.run {
                // Vision counts from the bottom
                let fw = f.width * size.width, fh = f.height * size.height
                let fx = f.midX * size.width, fy = (1 - f.midY) * size.height
                let z = max(1, min(8, d / (max(fw, fh) * 2.2) / base(d)))
                let s = base(d) * z
                withAnimation(.spring(response: 0.45, dampingFraction: 0.9)) {
                    zoom = z
                    shift = CGSize(width: (size.width / 2 - fx) * s, height: (size.height / 2 - fy) * s)
                }
                settle(d, animated: true)
            }
        }
    }

    /// the circle's square of the picture, at most 520 on a side
    private func finish() {
        let d = diameter(area)
        let s = base(d) * zoom
        let cx = px.width / 2 - shift.width / s, cy = px.height / 2 - shift.height / s
        let side = d / s
        let r = CGRect(x: cx - side / 2, y: cy - side / 2, width: side, height: side).intersection(CGRect(origin: .zero, size: px))
        let k = image.scale
        guard r.width > 4, r.height > 4,
              let cg = image.cgImage?.cropping(to: CGRect(x: r.minX * k, y: r.minY * k, width: r.width * k, height: r.height * k)) else {
            done(image)
            return
        }
        done(UIImage(cgImage: cg).resized(maxSide: 520))
    }
}

// MARK: - «من النت»

/// A small browser on an image search with the character's name already typed (his note: searching, saving to the
/// phone and coming back was tiring). A long press on a picture takes it to the face circle. The search keeps no
/// cookies after it closes.
struct WebImagePicker: View {
    let done: (UIImage?) -> Void
    /// the walk's own page instead of the search (no internet on the build machine's walk)
    var testPage: String?
    @Environment(\.look) private var L
    @StateObject private var page = WebPickPage()
    @State private var text: String
    @State private var fetching = false
    @State private var note: String?

    init(query: String, testPage: String? = nil, done: @escaping (UIImage?) -> Void) {
        self.done = done
        self.testPage = testPage
        _text = State(initialValue: query)
    }

    var body: some View {
        NavigationStack {
            VStack(spacing: 0) {
                HStack(spacing: 8) {
                    Image(systemName: "magnifyingglass").foregroundStyle(Color(L.ink2))
                    TextField("اسم الشخصية", text: $text)
                        .submitLabel(.search)
                        .onSubmit { page.search(text) }
                        .accessibilityIdentifier("web-pic-query")
                    if !text.isEmpty {
                        Button { text = "" } label: { Image(systemName: "xmark.circle.fill").foregroundStyle(Color(L.ink2)) }
                            .accessibilityLabel("امسح")
                    }
                }
                .padding(.horizontal, 12).frame(height: 42)
                .background(RoundedRectangle(cornerRadius: 12, style: .continuous).fill(Color(L.surface)))
                .padding(.horizontal, 14).padding(.vertical, 8)
                ZStack {
                    WebPickView(page: page).ignoresSafeArea(edges: .bottom).accessibilityIdentifier("web-pic-page")
                    if page.loading && !fetching {
                        ProgressView().controlSize(.large).allowsHitTesting(false)
                    }
                    if fetching {
                        VStack(spacing: 10) {
                            ProgressView().controlSize(.large).tint(.white)
                            Text("أجيب الصورة…").font(JFont.body(14)).foregroundStyle(.white)
                        }
                        .padding(22)
                        .background(RoundedRectangle(cornerRadius: 18, style: .continuous).fill(Color.black.opacity(0.7)))
                    }
                }
                Text(note ?? "اضغط مطوّلاً على الصورة اللي تبيها، وبعدها تحدد مكان الوجه.")
                    .font(JFont.body(13)).foregroundStyle(Color(note == nil ? L.ink2 : L.danger))
                    .multilineTextAlignment(.center)
                    .frame(maxWidth: .infinity).padding(.horizontal, 16).padding(.vertical, 10)
                    .background(Color(L.bg))
            }
            .background(Color(L.bg).ignoresSafeArea())
            .navigationTitle("صورة من النت")
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .cancellationAction) { Button("إلغاء") { done(nil) } }
            }
        }
        .onAppear {
            page.onPick = { u, referer, small in fetch(u, referer: referer, small: small) }
            if let t = testPage { page.web.loadHTMLString(t, baseURL: nil) } else if page.web.url == nil { page.search(text) }
        }
    }

    private func fetch(_ u: URL, referer: URL?, small: Bool) {
        guard !fetching else { return }
        // a small preview: its own page has the picture whole
        if small {
            note = "هذي صورة مصغّرة: اضغط عليها تنفتح كبيرة، وبعدها اضغط مطوّلاً."
            Haptics.play("warn")
            return
        }
        fetching = true
        note = nil
        Haptics.play("sel")
        Task {
            var req = URLRequest(url: u, timeoutInterval: 25)
            if let r = referer, u.scheme?.hasPrefix("http") == true { req.setValue(r.absoluteString, forHTTPHeaderField: "Referer") }
            let data: Data?
            if u.scheme == "data" {
                // a picture written into the page itself (image searches' previews): its bytes are after the comma
                let s = u.absoluteString
                if let comma = s.firstIndex(of: ","), s[..<comma].hasSuffix(";base64") {
                    data = Data(base64Encoded: String(s[s.index(after: comma)...]).removingPercentEncoding ?? "")
                } else {
                    data = nil
                }
            } else {
                data = try? await URLSession.shared.data(for: req).0
            }
            // (a picture larger than 25 MB is not a face)
            let img = data.flatMap { $0.count < 25_000_000 ? UIImage(data: $0) : nil }?.fixedOrientation().resized(maxSide: 2200)
            await MainActor.run {
                fetching = false
                if let i = img, min(i.size.width, i.size.height) >= 120 {
                    done(i)
                } else {
                    note = img == nil ? "ما قدرت أجيب هالصورة، جرّب ثانية أو افتحها أول." : "الصورة صغيرة مرّة: افتحها كبيرة أول."
                    Haptics.play("warn")
                }
            }
        }
    }
}

/// The search page and what a long press on a picture sends.
final class WebPickPage: NSObject, ObservableObject, WKScriptMessageHandler, WKNavigationDelegate {
    let web: WKWebView
    @Published var loading = false
    /// the picture's address, the page it is on, and whether it is only a small preview
    var onPick: ((URL, URL?, Bool) -> Void)?

    /// A long press on a picture (the topmost one under the finger, whatever covers it) sends its address; the
    /// system's own menu on pictures and links is off.
    private static let script = """
    (function () {
      if (window.__jaleesPick) return; window.__jaleesPick = 1;
      var st = document.createElement('style');
      st.textContent = '*{-webkit-touch-callout:none!important}img{-webkit-user-select:none!important}';
      (document.head || document.documentElement).appendChild(st);
      var timer = 0, sx = 0, sy = 0, img = null;
      function imgAt(x, y) {
        var all = document.elementsFromPoint ? document.elementsFromPoint(x, y) : [];
        for (var i = 0; i < all.length; i++) if (all[i].tagName === 'IMG') return all[i];
        return null;
      }
      function stop() { clearTimeout(timer); img = null; }
      document.addEventListener('touchstart', function (e) {
        if (e.touches.length !== 1) { stop(); return; }
        sx = e.touches[0].clientX; sy = e.touches[0].clientY;
        img = imgAt(sx, sy);
        if (!img) return;
        clearTimeout(timer);
        timer = setTimeout(function () {
          if (!img) return;
          var src = img.currentSrc || img.src, r = img.getBoundingClientRect();
          if (src) window.webkit.messageHandlers.pick.postMessage({ src: src, w: img.naturalWidth || 0, h: img.naturalHeight || 0, sw: r.width, sh: r.height });
          img = null;
        }, 520);
      }, { passive: true, capture: true });
      document.addEventListener('touchmove', function (e) {
        if (!img) return;
        var dx = e.touches[0].clientX - sx, dy = e.touches[0].clientY - sy;
        if (dx * dx + dy * dy > 100) stop();
      }, { passive: true, capture: true });
      document.addEventListener('touchend', stop, { capture: true });
      document.addEventListener('touchcancel', stop, { capture: true });
    })();
    """

    override init() {
        let c = WKWebViewConfiguration()
        c.websiteDataStore = .nonPersistent()
        c.applicationNameForUserAgent = "Version/18.0 Mobile/15E148 Safari/604.1"
        web = WKWebView(frame: .zero, configuration: c)
        super.init()
        c.userContentController.addUserScript(WKUserScript(source: Self.script, injectionTime: .atDocumentEnd, forMainFrameOnly: true))
        c.userContentController.add(WeakPickHandler(self), name: "pick")
        web.allowsLinkPreview = false
        web.allowsBackForwardNavigationGestures = true
        web.navigationDelegate = self
    }

    func search(_ q: String) {
        let t = q.trimmingCharacters(in: .whitespacesAndNewlines)
        guard !t.isEmpty, var c = URLComponents(string: "https://www.google.com/search") else { return }
        c.queryItems = [URLQueryItem(name: "tbm", value: "isch"), URLQueryItem(name: "q", value: t)]
        if let u = c.url { web.load(URLRequest(url: u)) }
    }

    func userContentController(_ u: WKUserContentController, didReceive m: WKScriptMessage) {
        guard let d = m.body as? [String: Any], let s = d["src"] as? String, let url = URL(string: s) else { return }
        let w = (d["w"] as? Double) ?? 0, h = (d["h"] as? Double) ?? 0
        // a picture under 200 pixels on its short side is a result's preview, not the picture
        let small = w > 0 && h > 0 && min(w, h) < 200
        onPick?(url, web.url, small)
    }

    func webView(_ w: WKWebView, didStartProvisionalNavigation n: WKNavigation!) { loading = true }
    func webView(_ w: WKWebView, didFinish n: WKNavigation!) { loading = false }
    func webView(_ w: WKWebView, didFail n: WKNavigation!, withError e: Error) { loading = false }
    func webView(_ w: WKWebView, didFailProvisionalNavigation n: WKNavigation!, withError e: Error) { loading = false }
}

private final class WeakPickHandler: NSObject, WKScriptMessageHandler {
    weak var target: WKScriptMessageHandler?
    init(_ target: WKScriptMessageHandler) { self.target = target }
    func userContentController(_ u: WKUserContentController, didReceive m: WKScriptMessage) {
        target?.userContentController(u, didReceive: m)
    }
}

private struct WebPickView: UIViewRepresentable {
    let page: WebPickPage
    func makeUIView(context: Context) -> WKWebView { page.web }
    func updateUIView(_ v: WKWebView, context: Context) {}
}
