import SwiftUI
import UIKit

// A book's page (inventory-1, section 2.5): the hero, status and progress, volumes, the target date, the review,
// the notes, the sessions, the reads, the details, lending, and the actions.

extension Words {
    static let langs: [(String, String)] = [("ar", "العربية"), ("en", "الإنجليزية"), ("fr", "الفرنسية"), ("ja", "اليابانية"), ("zh", "الصينية"), ("ko", "الكورية"),
                                            ("es", "الإسبانية"), ("de", "الألمانية"), ("ru", "الروسية"), ("tr", "التركية"), ("fa", "الفارسية"), ("other", "لغة أخرى")]
    static func lang(_ code: String) -> String { langs.first { $0.0 == code }?.1 ?? "" }
    static let paces: [String: String] = ["slow": "بطيء", "mid": "متوسط", "fast": "سريع"]
}

struct BookPage: View {
    let bookID: String
    @ObservedObject private var lib = Library.shared
    @Environment(\.look) private var L
    @Environment(\.dismiss) private var dismiss
    @Environment(\.inBookLayer) private var inLayer
    @State private var sheet: Sheet?
    @State private var openReads: Set<Int> = []
    @State private var askDelete = false
    /// the page has been scrolled: the strip under the clock is on (HeroAtTop)
    @State private var scrolled = true
    /// the sections below the first screen come once the page has opened: building them all in the first frame of
    /// the opening made it catch
    @State private var full = false

    enum Sheet: Identifiable {
        case progress, target, note, list(String), session(String)
        var id: String {
            switch self {
            case .progress: return "p"
            case .target: return "t"
            case .note: return "n"
            case .list(let k): return "l" + k
            case .session(let s): return "s" + s
            }
        }
    }

    var body: some View {
        Group {
            if let b = lib.state.book(bookID) { page(b) } else { Color(L.bg).ignoresSafeArea() }
        }
        .toolbar(.hidden, for: .navigationBar)
        .sheet(item: $sheet) { s in
            Group {
                switch s {
                case .progress: QuickProgress(bookID: bookID)
                case .target: TargetSheet(bookID: bookID).presentationDetents([.medium])
                case .note: AddNoteMenu(bookID: bookID).presentationDetents([.medium, .large])
                case .list(let k): ItemListSheet(bookID: bookID, kind: k)
                case .session(let sid): SessionEditSheet(sessionID: sid).presentationDetents([.medium])
                }
            }
            .environment(\.look, L)
            .environment(\.layoutDirection, Lang.direction)
        }
        .confirmationDialog("حذف الكتاب؟", isPresented: $askDelete, titleVisibility: .visible) {
            Button("حذف", role: .destructive) { deleteBook() }
            Button("إلغاء", role: .cancel) {}
        } message: { Text("ينحذف مع جلساته وكل ما في دفتره. تقدر تتراجع خلال ثواني.") }
    }

    /// the page's three parts below its top (design-2.5.md 3.2), in the order its kind wants and opened on the first:
    /// a paper or e-book on its notebook, an audiobook on its sessions (the owner, 2.5: "حسب النوعيه")
    @State private var picked: String?
    private func parts(_ b: Book) -> [(String, String)] {
        b.isAudio ? [("sessions", "الجلسات"), ("notes", "دفتري"), ("details", "التفاصيل")]
                  : [("notes", "دفتري"), ("sessions", "الجلسات"), ("details", "التفاصيل")]
    }
    private func partNow(_ b: Book) -> String { picked ?? parts(b)[0].0 }

    private func page(_ b: Book) -> some View {
        // the same skeleton as a novel's page: the top, «حالتك», everything it can do in one grid, then its parts;
        // a wide page (the iPad's page opened wide) puts the parts beside the rest
        GeometryReader { g in
            if Self.twoParts(g.size.width) {
                // the iPad (2.5.1, his pick «صفحة بجزئين»): the book itself on one side (its cover, your state, what it
                // can do), its notebook, sessions and details on the wider side, each scrolling on its own
                HStack(alignment: .top, spacing: 0) {
                    ScrollView {
                        VStack(alignment: .leading, spacing: 24) {
                            hero(b)
                            VStack(alignment: .leading, spacing: 24) { upper(b); deleteRow(b) }.padding(.horizontal, 18)
                        }
                        .background(PullToClose(bookID: b.id))
                        .padding(.bottom, 110)
                    }
                    .scrollIndicators(.hidden)
                    .frame(width: Self.sideWidth(g.size.width))
                    Rectangle().fill(Color(L.line)).frame(width: 1).ignoresSafeArea()
                    ScrollView {
                        VStack(alignment: .leading, spacing: 24) { lower(b) }
                            .frame(maxWidth: 760)
                            .padding(.horizontal, 28).padding(.top, 22).padding(.bottom, 110)
                            .frame(maxWidth: .infinity)
                    }
                    .frame(maxWidth: .infinity)
                }
            } else {
                ScrollView {
                    VStack(alignment: .leading, spacing: 24) {
                        hero(b)
                        // a plain stack (2.6): lazy, at the very bottom its last part (a placeholder until the page has
                        // landed, then the notebook) changed height as it was built and the page kept laying itself out:
                        // the walk's app never went idle for a minute after scrolling to the end. The lower part still
                        // waits for the landing (`full`).
                        VStack(alignment: .leading, spacing: 24) {
                            upper(b)
                            deleteRow(b)
                            lower(b)
                        }
                        .padding(.horizontal, 16)
                        .readableColumn()
                    }
                    .background(PullToClose(bookID: b.id))
                    .padding(.bottom, 110)
                }
                .modifier(HeroAtTop(scrolled: $scrolled))
            }
        }
        // in the book layer: once the page has landed (BookLayer.covering); anywhere else: straight away
        .onAppear { if !inLayer { full = true } }
        // a moment after it lands, not in the landing frame: building the lower part as the flight ended was a hitch
        // in its last frames (QA 2.5 #38, his note 12)
        .onReceive(BookLayer.shared.$covering) { c in
            guard c, !full else { return }
            DispatchQueue.main.asyncAfter(deadline: .now() + 0.3) { if !full { full = true } }
        }
        // (in the light look the clock is black: it keeps its light strip over the dark cover colour)
        .statusBarBackdrop(Color(L.bg), on: scrolled || !L.dark)
        .background(Color(L.bg).ignoresSafeArea())
    }

    /// An iPad window wide enough for the page in two parts (a narrow one, Split View or Slide Over, keeps the phone's).
    static func twoParts(_ w: CGFloat) -> Bool { (UIDevice.current.userInterfaceIdiom == .pad && w >= 760) || (PadLayout.on && w >= 860) }
    /// the book's own side: about two fifths of the window
    static func sideWidth(_ w: CGFloat) -> CGFloat { min(460, max(330, w * 0.4)) }

    /// «حالتك», what it can do, its lists and review
    @ViewBuilder private func upper(_ b: Book) -> some View {
        statusSection(b).jCard()
        actions(b)
        ListsRow(bookID: b.id)
        SocialBookRow(bookID: b.id)   // الأصدقاء: keep this book from friends (Wird/Social)
        if b.status == .done || !b.review.isEmpty || !b.moods.isEmpty { reviewSection(b) }
    }

    /// its notebook, its sessions and reads, its details: one at a time
    @ViewBuilder private func lower(_ b: Book) -> some View {
        JSeg(options: parts(b), value: Binding(get: { partNow(b) }, set: { picked = $0 }))
            .accessibilityIdentifier("book-parts")
        if full {
            switch partNow(b) {
            case "sessions":
                sessionsSection(b)
                if !b.history.isEmpty { readsSection(b) }
            case "details":
                detailsSection(b)
            default:
                notebookLink(b)
                notes(b, .quote, "الاقتباسات", 2, "ما فيه اقتباسات بعد.")
                notes(b, .thought, "الأفكار", 2, "سجّل الأفكار اللي يلهمك فيها النص.")
                notes(b, .info, "المعلومات", 2, "معلومة تبي ترجع لها: عن عالمه، نظامه، تاريخه.")
                notes(b, .char, "الشخصيات", 4, "أضف الشخصيات عشان تتذكر الكتاب أكثر.")
                notes(b, .word, "الكلمات", 2, "أضف الكلمات الجديدة اللي تمر عليك.")
            }
        } else {
            Color.clear.frame(height: 600)
        }
    }

    /// Everything the book can do, in one grid of the same tiles (the four buttons were at the very bottom of the page).
    private func actions(_ b: Book) -> some View {
        JActionGrid {
            JActionTile(icon: "pencil", title: "تعديل الكتاب") { Flows.editBook(b.id) }
            JActionTile(icon: "square.and.pencil", title: "أضف للدفتر") { sheet = .note }
            JActionTile(icon: "doc.richtext", title: "ملخص الكتاب") { Flows.summary(b.id) }
            RecommendTile(bookID: b.id)
        }
    }

    /// Taking the book out, apart from the everyday actions: under them, before the page's parts (a red tile among them,
    /// and a 4 + 2 grid with two holes: QA 2.5 #22)
    private func deleteRow(_ b: Book) -> some View {
        Button { askDelete = true } label: { Label("حذف الكتاب", systemImage: "trash").frame(maxWidth: .infinity) }
            .buttonStyle(JButtonStyle(look: L, danger: true))
            .padding(.top, 8)
    }

    // MARK: hero

    private func hero(_ b: Book) -> some View {
        BookHero(book: b) { if inLayer { BookLayer.shared.close() } else { dismiss() } }
    }

    // MARK: status and progress

    private func statusSection(_ b: Book) -> some View {
        let st = lib.state
        return VStack(alignment: .leading, spacing: 14) {
            JSeg(options: [("want", "أريد"), ("reading", b.isAudio ? "أستمع له" : "أقرأه"), ("paused", "وقفت"), ("done", "أنهيته"), ("dnf", "تركته")],
                 value: Binding(get: { b.status.rawValue }, set: { setStatus($0) }))
            if b.status == .done || b.status == .dnf { RatingRow(book: b) }
            VStack(alignment: .leading, spacing: 6) {
                HStack {
                    Text(b.posLabel).font(JFont.body(14, .medium)).foregroundStyle(Color(L.ink2))
                    Spacer()
                    if let p = b.pct { Text(verbatim: Words.pct(p)).font(JFont.body(14, .medium)).foregroundStyle(Color(L.ink2)).monospacedDigit() }
                }
                if let p = b.pct { bar(p) }
                // at his own pace, from his sessions (a novel's page says it from its chapters)
                if b.status == .reading, !b.isNovel, let m = st.estRemain(b), m >= 5, st.speed(st.sessions(of: b.id), b.unit) != nil {
                    Text("باقي {} بسرعتك".with(ReadingPace.say(m))).font(JFont.body(13)).foregroundStyle(Color(L.ink2))
                }
            }
            if b.series { volumes(b) }
            HStack(spacing: 10) {
                Button { Actions.read(b) } label: {
                    HStack { if b.status == .done { Image(systemName: "repeat") }; Text(st.readLabel(b)) }.frame(maxWidth: .infinity)
                }
                .buttonStyle(JButtonStyle(look: L, primary: true))
                if b.status != .done && !b.isNovel {
                    Button("تحديث التقدم") { sheet = .progress }.buttonStyle(JButtonStyle(look: L))
                }
            }
            if b.status == .reading { goal(b) }
        }
    }

    private func bar(_ p: Double) -> some View {
        GeometryReader { g in
            ZStack(alignment: .leading) {
                Capsule().fill(Color(L.surface2))
                Capsule().fill(Color(L.primary)).frame(width: g.size.width * p)
            }
            .environment(\.layoutDirection, Lang.direction)
        }
        .frame(height: 6)
    }

    private func setStatus(_ v: String) { Flows.setStatus(bookID, v) }

    private func volumes(_ b: Book) -> some View {
        VStack(spacing: 8) {
            ForEach(Array(b.volumes.enumerated()), id: \.element.id) { i, v in
                let finished = i < b.vi || b.status == .done
                let current = i == b.vi && b.status != .done
                let review = b.volReviews[v.id]?.object
                Button { Flows.review(b.id, volume: v.id) } label: {
                    VStack(alignment: .leading, spacing: 6) {
                        HStack {
                            Text("المجلد \(i + 1)" + (v.title.isEmpty ? "" : " · " + v.title)).font(JFont.body(14.5, current ? .semibold : .regular))
                                .foregroundStyle(Color(current ? L.primary : L.ink))
                            Spacer()
                            Text(volumeSide(b, i, v, finished: finished, current: current, review: review)).font(JFont.body(13)).foregroundStyle(Color(L.ink2))
                        }
                        if current, let t = v.total, t > 0 { bar(min(1, b.pos / t)) }
                        if let r = review?.str("review"), !r.isEmpty {
                            Text(r).font(JFont.quote(15)).foregroundStyle(Color(L.ink2)).lineLimit(2)
                        } else if finished {
                            Text("اضغط لتكتب مراجعة المجلد").font(JFont.body(12.5)).foregroundStyle(Color(L.ink2))
                        }
                    }
                    .padding(12)
                    .background(RoundedRectangle(cornerRadius: 12, style: .continuous).fill(Color(L.surface)))
                    .overlay(RoundedRectangle(cornerRadius: 12, style: .continuous).strokeBorder(Color(current ? L.primary : L.line), lineWidth: 1))
                }
                .buttonStyle(.plain)
                .disabled(!finished)
            }
        }
    }

    private func volumeSide(_ b: Book, _ i: Int, _ v: Volume, finished: Bool, current: Bool, review: JSONObject?) -> String {
        if finished { return (review?.num("rating") ?? 0) > 0 ? Words.stars(review?.num("rating") ?? 0) : "أنهيته" }
        if current { return b.uv(b.pos) + " / " + (v.total.map { b.uv($0) } ?? "؟") }
        guard let t = v.total else { return "؟" }
        return b.unit.time ? Words.fmtMin(t) : Words.cnt(t, b.unit.forms)
    }

    private func goal(_ b: Book) -> some View {
        let st = lib.state
        return VStack(alignment: .leading, spacing: 8) {
            if let est = st.estFinishDate(b) {
                pill(icon: "flag", text: "بهذا المعدل تنهيه تقريبًا", value: Words.date(est))
            }
            if let t = Words.fromIso(b.target) {
                let days = ((t - Millis.now) / DAY).rounded(.up)
                HStack {
                    pill(icon: "flag.checkered", text: "هدفك تنهيه قبل " + Words.date(t), value: need(b, days: days))
                    Button { sheet = .target } label: { Image(systemName: "pencil").foregroundStyle(Color(L.ink2)) }
                        .buttonStyle(.plain).accessibilityLabel("تعديل الموعد")
                }
            }
            // no date yet: set one here (it was a tile under this card)
            if Words.fromIso(b.target) == nil {
                Button { sheet = .target } label: { Label("حدد موعد تبي تنهيه قبله", systemImage: "flag").font(JFont.body(14.5)) }
                    .buttonStyle(.plain).foregroundStyle(Color(L.ink))
            }
        }
    }

    private func need(_ b: Book, days: Double) -> String {
        if days <= 0 { return "انتهى الموعد" }
        let remain = lib.state.remainUnits(b)
        if b.unit.time, let r = remain { return "تحتاج " + Words.fmtMin(r / days / (b.speed > 0 ? b.speed : 1)) + " استماع يوميًا" }
        if let r = remain { return "تحتاج " + Words.cnt((r / days).rounded(.up), b.unit.forms) + " يوميًا" }
        return Words.cnt(days, Words.days) + " باقية"
    }

    private func pill(icon: String, text: String, value: String) -> some View {
        HStack(spacing: 8) {
            Image(systemName: icon).foregroundStyle(Color(L.primary))
            Text(text).font(JFont.body(13.5)).foregroundStyle(Color(L.ink))
            Spacer(minLength: 4)
            Text(value).font(JFont.body(13.5, .semibold)).foregroundStyle(Color(L.ink))
        }
        .padding(.horizontal, 12).frame(minHeight: 44)
        .background(RoundedRectangle(cornerRadius: 12, style: .continuous).fill(Color(L.surface)))
        .overlay(RoundedRectangle(cornerRadius: 12, style: .continuous).strokeBorder(Color(L.line), lineWidth: 1))
    }

    // MARK: review

    private func reviewSection(_ b: Book) -> some View { ReviewPanel(book: b) }

    // MARK: notes

    private func notes(_ b: Book, _ k: NoteKind, _ title: String, _ shown: Int, _ empty: String) -> some View {
        let items = b.items(k).sorted { $0.at > $1.at }
        return VStack(alignment: .leading, spacing: 10) {
            sectionHead(title, count: items.count) { Flows.note(b.id, kind: k.rawValue) }
            if items.isEmpty {
                Text(empty).font(JFont.body(14)).foregroundStyle(Color(L.ink2))
            } else if k == .char {
                LazyVGrid(columns: [GridItem(.adaptive(minimum: 150), spacing: 10)], spacing: 10) {
                    ForEach(items.prefix(shown)) { NoteRow(book: b, item: $0, kind: k, compact: true) }
                }
            } else {
                VStack(spacing: 0) { ForEach(items.prefix(shown)) { NoteRow(book: b, item: $0, kind: k, compact: false) } }
            }
            if items.count > shown {
                Button("عرض الكل") { sheet = .list(k.rawValue) }.font(JFont.body(14.5, .medium)).foregroundStyle(Color(L.primary))
            }
            if k == .word && !items.isEmpty {
                Button { Flows.note(b.id, kind: "review") } label: { Label("اختبار كلمات هذا الكتاب", systemImage: "rectangle.on.rectangle") }
                    .buttonStyle(JButtonStyle(look: L, small: true))
            }
        }
    }

    /// The book's whole notebook in دفتري (2.4): its passages by chapter, its characters' map, its words.
    private func notebookLink(_ b: Book) -> some View {
        Button {
            // opened over دفتري itself (a notebook's «صفحة الكتاب»): the page goes, its notebook is under it
            if inLayer && BookLayer.shared.tab == .notebook { BookLayer.shared.close() }
            Router.shared.openNotebook(book: b.id, kind: nil)
        } label: {
            HStack(spacing: 12) {
                Image(systemName: "book.closed").font(.system(size: 18, weight: .medium)).foregroundStyle(Color(L.primary)).frame(width: 28)
                VStack(alignment: .leading, spacing: 2) {
                    Text(b.isNovel && b.novel?.isEpub != true ? "دفتر الرواية" : "دفتر الكتاب").font(JFont.body(15.5, .semibold)).foregroundStyle(Color(L.ink))
                    Text("مقاطعه حسب الفصول، شخصياته وخريطة علاقاتها، كلماته ومراجعتها").font(JFont.body(12.5)).foregroundStyle(Color(L.ink2))
                }
                Spacer(minLength: 0)
                Image(systemName: "chevron.forward").font(.system(size: 13, weight: .semibold)).foregroundStyle(Color(L.ink2))
            }
            .padding(14)
            .background(RoundedRectangle(cornerRadius: 14, style: .continuous).fill(Color(L.surface)))
            .overlay(RoundedRectangle(cornerRadius: 14, style: .continuous).strokeBorder(Color(L.line), lineWidth: 1))
            .contentShape(Rectangle())
        }
        .buttonStyle(.plain)
    }

    private func sectionHead(_ title: String, count: Int, add: (() -> Void)? = nil) -> some View {
        HStack(spacing: 8) {
            Text(title).font(JFont.display(20, .semibold)).foregroundStyle(Color(L.ink))
            if count > 0 { Text("\(count)").font(JFont.body(14)).foregroundStyle(Color(L.ink2)).monospacedDigit() }
            Spacer()
            if let a = add { JCircle(look: L, symbol: "plus", size: 34, label: "أضف", action: a) }
        }
    }

    // MARK: sessions

    private func sessionsSection(_ b: Book) -> some View {
        let ss = lib.state.sessions(of: b.id).sorted { $0.start > $1.start }
        return VStack(alignment: .leading, spacing: 10) {
            sectionHead("الجلسات", count: ss.count)
            if ss.isEmpty {
                Text("ما فيه جلسات بعد.").font(JFont.body(14)).foregroundStyle(Color(L.ink2))
            } else {
                VStack(spacing: 0) { ForEach(ss.prefix(3)) { SessionRow(book: b, session: $0) { sheet = .session($0) } } }
                if ss.count > 3 { Button("عرض الكل") { sheet = .list("sess") }.font(JFont.body(14.5, .medium)).foregroundStyle(Color(L.primary)) }
            }
        }
    }

    // MARK: reads

    private func readsSection(_ b: Book) -> some View {
        let times = b.history.count + (b.status == .done ? 1 : 0)
        return VStack(alignment: .leading, spacing: 10) {
            HStack {
                Text("سجل القراءات").font(JFont.display(20, .semibold)).foregroundStyle(Color(L.ink))
                Spacer()
                Text("قرأته " + Words.cnt(Double(times), Words.times)).font(JFont.body(13.5)).foregroundStyle(Color(L.ink2))
            }
            ForEach(Array(b.history.enumerated()), id: \.offset) { _, h in
                let n = h.int("n")
                Button { if openReads.contains(n) { openReads.remove(n) } else { openReads.insert(n) } } label: {
                    VStack(alignment: .leading, spacing: 6) {
                        HStack {
                            Text("القراءة \(n)").font(JFont.body(15, .semibold)).foregroundStyle(Color(L.ink))
                            Spacer()
                            if h.num("rating") > 0 { Text(Words.stars(h.num("rating"))).foregroundStyle(Color(L.star)) }
                        }
                        Text(readDates(h.optNum("start"), h.optNum("finish"))).font(JFont.body(13)).foregroundStyle(Color(L.ink2))
                        if !h.strs("moods").isEmpty { Flow(spacing: 6) { ForEach(h.strs("moods"), id: \.self) { JMeta(look: L, text: $0) } } }
                        if !h.str("review").isEmpty {
                            Text(h.str("review")).font(JFont.quote(16)).foregroundStyle(Color(L.ink)).lineLimit(openReads.contains(n) ? nil : 2)
                        }
                    }
                    .padding(12).frame(maxWidth: .infinity, alignment: .leading)
                    .background(RoundedRectangle(cornerRadius: 12, style: .continuous).fill(Color(L.surface)))
                }
                .buttonStyle(.plain)
                if openReads.contains(n) {
                    Button { Present.shared.open(.readDel(b.id, n)) } label: { Label("حذف هذه القراءة", systemImage: "trash").font(JFont.body(13.5)) }
                        .buttonStyle(.plain).foregroundStyle(Color(L.danger))
                }
            }
            VStack(alignment: .leading, spacing: 4) {
                Text("القراءة \(b.readNo)" + (b.status == .done ? "" : " (الحالية)")).font(JFont.body(15, .semibold)).foregroundStyle(Color(L.ink))
                Text(readDates(b.start, b.finish)).font(JFont.body(13)).foregroundStyle(Color(L.ink2))
                Button { Present.shared.open(.readDel(b.id, b.readNo)) } label: {
                    Label(b.status == .done ? "حذف هذه القراءة" : "إلغاء هذه القراءة والرجوع للقراءة \(Words.ord(max(1, b.readNo - 1)))".tr, systemImage: "trash").font(JFont.body(13.5))
                }
                .buttonStyle(.plain).foregroundStyle(Color(L.danger))
            }
        }
    }

    private func readDates(_ s: Double?, _ f: Double?) -> String {
        var t = s.map { "بدأتها " + Words.date($0) } ?? ""
        if let f = f {
            t += (t.isEmpty ? "" : " ← ") + Words.date(f)
            if let s = s { t += " · " + Words.cnt(max(1, ((f - s) / DAY).rounded()), Words.days) }
        }
        return t
    }

    // MARK: details

    private func detailsSection(_ b: Book) -> some View {
        let st = lib.state
        let ss = st.sessions(of: b.id, read: b.readNo)
        let minutes = ss.reduce(0) { $0 + $1.minutes }
        let sp = st.speed(for: b)
        return VStack(alignment: .leading, spacing: 16) {
            Text("التفاصيل").font(JFont.display(20, .semibold)).foregroundStyle(Color(L.ink))
            LazyVGrid(columns: Array(repeating: GridItem(.flexible(), spacing: 0), count: 4), spacing: 0) {
                fact(minutes > 0 ? Words.fmtMin(minutes) : "—", b.verbs.time)
                fact("\(ss.count)", ss.count >= 1 && ss.count <= 10 && ss.count != 1 ? "جلسات" : "جلسة")
                if b.unit.time { fact("×" + (b.speed == b.speed.rounded() ? String(Int(b.speed)) : String(b.speed)), "السرعة") }
                else { fact(sp.map { Words.n0($0) } ?? "—", b.unit.pl + " في الساعة") }
                fact(b.status == .done ? "—" : (st.estRemain(b).map { Words.fmtMin($0) } ?? "—"), b.unit.time ? "المتبقي من المدة" : "المتبقي بسرعتك")
            }
            VStack(spacing: 0) {
                if b.unit.time {
                    kv("مدة الكتاب", Words.fmtMin(b.sumTotal) + (b.speed != 1 && b.speed > 0 ? " (تسمعه في " + Words.fmtMin(b.sumTotal / b.speed) + ")" : ""))
                }
                if let s = b.start { kv("بدأت", Words.date(s, year: true)) }
                if let f = b.finish { kv("أنهيت", Words.date(f, year: true)) }
                if let s = b.start, let f = b.finish { kv("المدة", Words.cnt(max(1, ((f - s) / DAY).rounded()), Words.days)) }
                kv("اللغة", Words.lang(b.lang) + (b.translated ? " (مترجم من " + Words.lang(b.origLang) + ")" : " (لغته الأصلية)"))
                if b.format == .physical {
                    let p = b.purchase
                    if p.bool("gift") { kv("هدية", p.str("giftFrom").isEmpty ? "نعم" : "من " + p.str("giftFrom")) }
                    else {
                        if !p.str("where").isEmpty { kv("اشتريته من", p.str("where")) }
                        if !p.str("price").isEmpty { kv("السعر", p.str("price") + " ر.س") }
                        if !p.str("date").isEmpty { kv("تاريخ الشراء", Words.fromIso(p.str("date")).map { Words.date($0, year: true) } ?? p.str("date")) }
                    }
                } else if !b.platform.isEmpty {
                    kv("المنصة", b.platform)
                }
                if !b.isbn.isEmpty { kv("ISBN", b.isbn) }
                kv("أضفته", Words.date(b.added, year: true))
                // (moved from the top's chips: how it is counted, and its genres)
                kv("يُحسب بـ", (b.structure == "chapters" ? "فصول" : (b.structure == "sections" ? "أقسام" : "مجلد")) + " · " + b.unit.plu)
            }
            if !b.genres.isEmpty {
                Flow(spacing: 6) { ForEach(b.genres, id: \.self) { JMeta(look: L, text: $0) } }
            }
            if b.format == .physical { loan(b) }
            // (editing, the card, the PDF summary and deleting are in the grid at the top of the page now)
        }
    }

    private func fact(_ v: String, _ label: String) -> some View {
        VStack(spacing: 4) {
            Text(v).font(JFont.display(19, .semibold)).foregroundStyle(Color(L.ink)).lineLimit(1).minimumScaleFactor(0.6)
            Text(label).font(JFont.body(11.5)).foregroundStyle(Color(L.ink2)).multilineTextAlignment(.center).lineLimit(2)
        }
        .frame(maxWidth: .infinity).padding(.vertical, 10)
        .overlay(alignment: .leading) { Rectangle().fill(Color(L.line)).frame(width: 1) }
    }

    private func kv(_ k: String, _ v: String) -> some View {
        HStack(alignment: .firstTextBaseline) {
            Text(k).font(JFont.body(14)).foregroundStyle(Color(L.ink2))
            Spacer()
            Text(v).font(JFont.body(14.5)).foregroundStyle(Color(L.ink)).multilineTextAlignment(.trailing)
        }
        .padding(.vertical, 10)
        .overlay(alignment: .bottom) { Rectangle().fill(Color(L.line)).frame(height: 1) }
    }

    private func loan(_ b: Book) -> some View {
        JPanel {
            Label("الإعارة", systemImage: "hand.raised").font(JFont.display(17, .semibold)).foregroundStyle(Color(L.ink))
            JSwitchRow(title: "أعرته لأحد", on: loanBind(b, "lent"))
            if b.loan.bool("lent") {
                loanField(b, "lentTo", "لمن")
                JDayRow(title: "متى أعرته", day: loanText(b, "lentDate"))
            }
            JSwitchRow(title: "استعرته من أحد", on: loanBind(b, "borrowed"))
            if b.loan.bool("borrowed") {
                loanField(b, "borrowedFrom", "من")
                JDayRow(title: "متى استعرته", day: loanText(b, "borrowedDate"))
            }
        }
    }

    private func loanBind(_ b: Book, _ k: String) -> Binding<Bool> {
        Binding(get: { b.loan.bool(k) }, set: { v in lib.changeBook(b.id) { x in var l = x.loan; l.set(k, v); x.loan = l } })
    }

    private func loanText(_ b: Book, _ k: String) -> Binding<String> {
        Binding(get: { b.loan.str(k) }, set: { v in lib.changeBook(b.id) { x in var l = x.loan; l.set(k, v); x.loan = l } })
    }

    private func loanField(_ b: Book, _ k: String, _ label: String) -> some View {
        TextField(label, text: loanText(b, k))
            .font(JFont.body(15)).padding(.horizontal, 12).frame(height: 44)
            .background(RoundedRectangle(cornerRadius: 12, style: .continuous).fill(Color(L.bg)))
            .overlay(RoundedRectangle(cornerRadius: 12, style: .continuous).strokeBorder(Color(L.line), lineWidth: 1))
    }

    // MARK: deleting (with undo)

    private func deleteBook() {
        guard lib.state.book(bookID) != nil else { return }
        let id = bookID
        if inLayer { BookLayer.shared.dismissNow() } else { dismiss() }
        // one way out of the library for every book, web novels and EPUB books too (NovelShelf.remove: undo, shelf place)
        NovelShelf.remove(id)
    }
}

/// One quote, thought, word or character, as the book page and the lists show it.
struct NoteRow: View {
    let book: Book
    let item: NoteItem
    let kind: NoteKind
    var compact = false
    /// set when the row sits in a sheet: that sheet closes first, since a sheet cannot open over another
    var closeFirst: (() -> Void)? = nil
    @Environment(\.look) private var L

    var body: some View {
        let r = item.raw
        Button {
            let k = "edit:" + kind.rawValue + ":" + item.id
            // in a sheet: it closes, and the form opens once it has gone (Present.whenClear)
            closeFirst?()
            Flows.note(book.id, kind: k)
        } label: {
            Group {
                switch kind {
                case .char:
                    HStack(spacing: 10) {
                        Text(String(r.str("name").prefix(1))).font(JFont.display(18, .bold)).foregroundStyle(.white)
                            .frame(width: 44, height: 44).background(Circle().fill(Color(hue: Double(r.str("name").unicodeScalars.reduce(0) { ($0 &* 31 &+ Int($1.value)) % 360 }) / 360, saturation: 0.35, brightness: 0.45)))
                        VStack(alignment: .leading, spacing: 2) {
                            Text(r.str("name")).font(JFont.body(15, .semibold)).foregroundStyle(Color(L.ink)).lineLimit(1)
                            Text(r.str("alias").isEmpty ? r.str("desc") : r.str("alias")).font(JFont.body(12.5)).foregroundStyle(Color(L.ink2)).lineLimit(1)
                        }
                        Spacer(minLength: 0)
                    }
                    .padding(10)
                    .background(RoundedRectangle(cornerRadius: 12, style: .continuous).fill(Color(L.surface)))
                    .overlay(RoundedRectangle(cornerRadius: 12, style: .continuous).strokeBorder(Color(L.line), lineWidth: 1))
                case .word:
                    VStack(alignment: .leading, spacing: 4) {
                        Text(r.str("word")).font(JFont.display(19, .semibold)).foregroundStyle(Color(L.ink))
                        if !r.str("tr").isEmpty { Text(r.str("tr")).font(JFont.body(14.5, .medium)).foregroundStyle(Color(L.primary)) }
                        if !r.str("meaning").isEmpty { Text(r.str("meaning")).font(JFont.body(14)).foregroundStyle(Color(L.ink)) }
                        meta
                    }
                    .padding(.vertical, 14).frame(maxWidth: .infinity, alignment: .leading)
                    .overlay(alignment: .bottom) { Rectangle().fill(Color(L.line)).frame(height: 1) }
                default:
                    VStack(alignment: .leading, spacing: 6) {
                        if let img = item.img, let i = Library.shared.image(img) {
                            Image(uiImage: i).resizable().scaledToFit().frame(maxHeight: 320).clipShape(RoundedRectangle(cornerRadius: 12, style: .continuous))
                        }
                        if !r.str("text").isEmpty { Text(r.str("text")).font(JFont.quote(19)).foregroundStyle(Color(L.ink)).lineSpacing(5).spoiler(r.bool("spoiler")) }
                        if !r.str("passage").isEmpty {
                            Text(r.str("passage")).font(JFont.quote(16)).foregroundStyle(Color(L.ink2))
                                .padding(.leading, 10).overlay(alignment: .leading) { Rectangle().fill(Color(L.line)).frame(width: 3) }
                        }
                        meta
                    }
                    .padding(.vertical, 14).frame(maxWidth: .infinity, alignment: .leading)
                    .overlay(alignment: .bottom) { Rectangle().fill(Color(L.line)).frame(height: 1) }
                }
            }
        }
        .buttonStyle(.plain)
    }

    private var meta: some View {
        let r = item.raw
        var parts: [String] = []
        if let loc = r.optNum("loc"), loc > 0 {
            if book.unit.time { parts.append(Words.hm(loc)) } else { parts.append(book.unit.abbr + " " + Words.n0(loc)) }
        }
        if let nv = item.nv, !nv.str("label").isEmpty { parts.append(nv.str("label")) }
        if item.at > 0 { parts.append(Words.date(item.at)) }
        return Text(parts.joined(separator: " · ")).font(JFont.body(12.5)).foregroundStyle(Color(L.ink2))
    }
}

/// A session in a list: its date, its length and how much was read.
struct SessionRow: View {
    let book: Book
    let session: Session
    let edit: (String) -> Void
    @Environment(\.look) private var L

    var body: some View {
        Button { edit(session.id) } label: {
            HStack {
                Text(Words.date(session.start) + (book.history.isEmpty ? "" : " · القراءة \(session.read)")).font(JFont.body(14.5)).foregroundStyle(Color(L.ink))
                Spacer()
                Text(Words.fmtMin(session.minutes) + " · " + unitCount).font(JFont.body(14)).foregroundStyle(Color(L.ink2))
            }
            .padding(.vertical, 12)
            .overlay(alignment: .bottom) { Rectangle().fill(Color(L.line)).frame(height: 1) }
        }
        .buttonStyle(.plain)
    }

    private var unitCount: String {
        let u = Unit(rawValue: session.unit) ?? .page
        // (an audiobook: «45 د · 56 د» did not say which was which)
        return u.time ? "سمعت {}".with(Words.fmtMin(session.units)) : Words.cnt(session.units, u.forms)
    }
}

/// «موعد الانتهاء»
struct TargetSheet: View {
    let bookID: String
    @ObservedObject private var lib = Library.shared
    @Environment(\.dismiss) private var dismiss
    @Environment(\.look) private var L
    @State private var date = Date().addingTimeInterval(14 * 86_400)
    @State private var err = ""

    var body: some View {
        if let b = lib.state.book(bookID) {
            JSheet(title: "موعد الانتهاء", subtitle: b.title) {
                DatePicker("أبي أنهيه قبل", selection: $date, in: Date()..., displayedComponents: .date).font(JFont.body(15.5)).tint(Color(L.primary))
                    .environment(\.locale, Lang.locale)
                Text("يحسب لك كم " + b.unit.pl + " تحتاج يوميًا عشان توصل.").font(JFont.body(13.5)).foregroundStyle(Color(L.ink2))
                Button { afterEditing(save) } label: { Text("حفظ").frame(maxWidth: .infinity) }.buttonStyle(JButtonStyle(look: L, primary: true))
                if !b.target.isEmpty {
                    Button { lib.changeBook(bookID) { $0.target = "" }; dismiss() } label: { Text("إلغاء الموعد").frame(maxWidth: .infinity).foregroundStyle(Color(L.danger)) }
                        .buttonStyle(JButtonStyle(look: L))
                }
            }
            .onAppear { if let t = Words.fromIso(b.target) { date = Millis.date(t) } }
        }
    }

    private func save() {
        let iso = Words.dkey(Millis.ms(date))
        lib.changeBook(bookID) { $0.target = iso }
        dismiss()
    }
}

/// «جلسة …»: its length, or delete it (with undo).
struct SessionEditSheet: View {
    let sessionID: String
    @ObservedObject private var lib = Library.shared
    @Environment(\.dismiss) private var dismiss
    @Environment(\.look) private var L
    @State private var minutes: Double = 0
    @State private var err = ""

    var body: some View {
        if let i = lib.state.sessions.firstIndex(where: { $0.id == sessionID }) {
            let s = lib.state.sessions[i]
            let b = lib.state.book(s.bookId)
            JSheet(title: "جلسة " + Words.date(s.start), subtitle: b?.title) {
                JLabel(text: "المدة بالدقائق")
                TextField("المدة", value: $minutes, format: .number.grouping(.never).locale(Locale(identifier: "en_US_POSIX"))).keyboardType(.asciiCapableNumberPad).font(JFont.body(18))
                    .multilineTextAlignment(.center).frame(height: 48)
                    .background(RoundedRectangle(cornerRadius: 12, style: .continuous).fill(Color(L.bg)))
                    .overlay(RoundedRectangle(cornerRadius: 12, style: .continuous).strokeBorder(Color(L.line), lineWidth: 1))
                if !err.isEmpty { Text(err).font(JFont.body(14)).foregroundStyle(Color(L.danger)) }
                // after the typed number is committed (a number field only commits when it loses focus)
                Button { afterEditing { if let j = lib.state.sessions.firstIndex(where: { $0.id == sessionID }) { save(j) } } } label: { Text("حفظ").frame(maxWidth: .infinity) }.buttonStyle(JButtonStyle(look: L, primary: true))
                Button { delete(i) } label: { Label("حذف الجلسة", systemImage: "trash").frame(maxWidth: .infinity).foregroundStyle(Color(L.danger)) }
                    .buttonStyle(JButtonStyle(look: L))
            }
            .onAppear { minutes = s.minutes.rounded() }
        }
    }

    private func save(_ i: Int) {
        guard minutes > 0, minutes <= 1440 else { err = "اكتب مدة بين دقيقة و24 ساعة."; return }
        lib.change { $0.sessions[i].minutes = minutes.rounded() }
        dismiss()
        ToastCenter.shared.show("تم تعديل الجلسة")
    }

    private func delete(_ i: Int) {
        let s = lib.state.sessions[i]
        lib.change { $0.sessions.remove(at: i) }
        dismiss()
        ToastCenter.shared.show("تم حذف الجلسة") {
            Library.shared.change { $0.sessions.insert(s, at: min(i, $0.sessions.count)) }
        }
    }
}

/// «عرض الكل»: every quote, thought, character or word of a book, or every session.
struct ItemListSheet: View {
    let bookID: String
    let kind: String
    @ObservedObject private var lib = Library.shared
    @Environment(\.look) private var L
    @Environment(\.dismiss) private var dismiss
    @State private var editSession: String?
    @State private var review = false

    var body: some View {
        if let b = lib.state.book(bookID) {
            let titles = ["quote": "الاقتباسات", "thought": "الأفكار", "info": "المعلومات", "char": "الشخصيات", "word": "الكلمات", "sess": "الجلسات"]
            JSheet(title: (titles[kind] ?? "") + " · " + b.title) {
                if kind == "sess" {
                    VStack(spacing: 0) {
                        ForEach(lib.state.sessions(of: b.id).sorted { $0.start > $1.start }) { s in SessionRow(book: b, session: s) { editSession = $0 } }
                    }
                } else if let k = NoteKind(rawValue: kind) {
                    HStack(spacing: 8) {
                        Button { dismiss(); Flows.note(b.id, kind: kind) } label: { Label("أضف", systemImage: "plus") }.buttonStyle(JButtonStyle(look: L, small: true))
                        if k == .word && !b.items(.word).isEmpty {
                            Button { review = true } label: { Label("اختبار", systemImage: "rectangle.on.rectangle") }.buttonStyle(JButtonStyle(look: L, small: true))
                        }
                    }
                    VStack(spacing: 0) { ForEach(b.items(k).sorted { $0.at > $1.at }) { NoteRow(book: b, item: $0, kind: k, compact: false, closeFirst: { dismiss() }) } }
                }
            }
            .sheet(item: Binding(get: { editSession.map { IDBox(id: $0) } }, set: { editSession = $0?.id })) { x in
                SessionEditSheet(sessionID: x.id).presentationDetents([.medium]).environment(\.look, L).environment(\.layoutDirection, Lang.direction)
            }
            .sheet(isPresented: $review) { WordReview(bookID: b.id).environment(\.look, L).environment(\.layoutDirection, Lang.direction) }
        }
    }
}

struct IDBox: Identifiable { let id: String }

/// «تقييمك»: the stars of a finished (or left) book, on its page and a novel's page.
struct RatingRow: View {
    let book: Book
    @Environment(\.look) private var L

    var body: some View {
        let b = book
        HStack {
            Text("تقييمك" + (b.readNo > 1 ? " للقراءة \(b.readNo)" : "")).font(JFont.body(15)).foregroundStyle(Color(L.ink))
            Spacer()
            JStars(value: Binding(get: { b.rating }, set: { v in
                Library.shared.changeBook(b.id) { $0.rating = v }
                Haptics.play("sel")
            }))
        }
    }
}

/// «مراجعتك»: the rating, moods, pace and words of a book, on its page and a novel's page.
struct ReviewPanel: View {
    let book: Book
    @Environment(\.look) private var L

    var body: some View {
        let b = book
        JPanel {
            HStack {
                Text("مراجعتك" + (b.readNo > 1 ? " · القراءة \(b.readNo)" : "")).font(JFont.display(18, .semibold)).foregroundStyle(Color(L.ink))
                Spacer()
                Button { Flows.review(b.id, volume: nil) } label: { Label(b.review.isEmpty ? "اكتبها" : "تعديل", systemImage: "pencil").font(JFont.body(14)) }
                    .buttonStyle(.plain).foregroundStyle(Color(L.primary))
            }
            if b.rating > 0 { Text(Words.stars(b.rating)).foregroundStyle(Color(L.star)) }
            if !b.moods.isEmpty || !b.pace.isEmpty {
                Flow(spacing: 6) {
                    ForEach(b.moods, id: \.self) { JMeta(look: L, text: $0) }
                    if let p = Words.paces[b.pace] { JMeta(look: L, text: "الإيقاع: " + p) }
                }
            }
            if b.review.isEmpty {
                Text("ما كتبت مراجعة لهذا الكتاب بعد.").font(JFont.body(14)).foregroundStyle(Color(L.ink2))
            } else {
                Text(b.review).font(JFont.quote(18)).foregroundStyle(Color(L.ink)).lineSpacing(6).spoiler(b.raw.bool("reviewSpoiler"))
            }
        }
    }
}

/// The top of a book's page and a novel's page alike: the cover's colours behind, the title, who wrote and
/// translated it, its chips, its cover (tap to edit), back to the tab it opened over.
struct BookHero: View {
    let book: Book
    /// more chips (a novel's state and site)
    var extra: [String] = []
    let close: () -> Void
    @ObservedObject private var lib = Library.shared
    @Environment(\.look) private var L

    var body: some View {
        let b = book
        let tint = UIColor.hslParts(b.hslString) ?? L.primary
        return VStack(alignment: .leading, spacing: 14) {
            HStack {
                Button(action: close) {
                    HStack(spacing: 4) {
                        Image(systemName: "chevron.backward").font(.system(size: 15, weight: .semibold))
                        Text(backLabel).font(JFont.body(15, .medium))
                    }
                    .foregroundStyle(.white)
                }
                .buttonStyle(.plain)
                Spacer(minLength: 0)
                HeaderSessionChip()
            }
            HStack(alignment: .top, spacing: 16) {
                VStack(alignment: .leading, spacing: 8) {
                    Text(b.title).font(JFont.display(26, .bold)).foregroundStyle(.white).fixedSize(horizontal: false, vertical: true)
                    let by = [b.author.isEmpty ? nil : "بقلم " + b.author, b.translated && !b.translator.isEmpty ? "ترجمة " + b.translator : nil,
                              b.isAudio && !b.narrator.isEmpty ? "بصوت " + b.narrator : nil].compactMap { $0 }.joined(separator: " · ")
                    if !by.isEmpty { Text(by).font(JFont.body(14.5)).foregroundStyle(.white.opacity(0.85)) }
                    Flow(spacing: 6) {
                        chips(b)
                        ForEach(extra, id: \.self) { heroChip($0) }
                    }
                }
                Spacer(minLength: 0)
                Button { Flows.editBook(b.id) } label: {
                    BookCover(book: b, radius: 6, marks: false).frame(width: 116)
                        .heroSpot(b.id)
                        .shadow(color: .black.opacity(0.6), radius: 11, y: 12)
                }
                .buttonStyle(.plain)
                .accessibilityLabel("تعديل الكتاب")
            }
        }
        .readableColumn()
        .padding(.horizontal, 16).padding(.top, 6).padding(.bottom, 22)
        .background {
            // the picture fills the hero and no more (an overlay takes the hero's size, so nothing spills below it)
            Color(tint)
                .overlay { if let img = lib.softBackdrop(b.cover) { Image(uiImage: img).resizable().interpolation(.medium).scaledToFill().opacity(0.75) } }
                .overlay { LinearGradient(colors: [Color.black.opacity(0.25), Color.black.opacity(0.5)], startPoint: .top, endPoint: .bottom) }
                .clipped()
                // up under the clock (inside a scroll view the safe area is not there to ignore)
                .padding(.top, -Screen.topInset)
        }
    }

    /// the tab the page opened over (the book layer shows in the tab it was opened in)
    private var backLabel: String { Router.shared.tab.title }

    @ViewBuilder private func chips(_ b: Book) -> some View {
        // a few chips that say what it is (design-2.5.md 3.1): how it is counted and its genres are in «التفاصيل»; its
        // lists are under «حالتك» (they were brown chips here too, the amber note colour)
        heroChip(b.format.label, icon: ["physical": "book", "ebook": "ipad", "audio": "headphones", "web": "globe"][b.format.rawValue])
        if b.series { heroChip(Words.cnt(Double(b.volumes.count), Words.vols)) }
        heroChip(Words.lang(b.lang) + (b.translated ? " · مترجم من " + Words.lang(b.origLang) : ""))
        if let g = b.genres.first, extra.isEmpty { heroChip(g) }
    }

    private func heroChip(_ t: String, icon: String? = nil) -> some View {
        HStack(spacing: 4) {
            if let i = icon { Image(systemName: i).font(.system(size: 10)) }
            Text(t).font(JFont.body(12.5))
        }
        .foregroundStyle(.white).padding(.horizontal, 10).padding(.vertical, 3)
        .background(Capsule().fill(Color.white.opacity(0.16)))
    }
}
