import SwiftUI

// «وين وصلنا؟» (2.7): back to a novel after days away, what happened up to the chapter he is at, and nothing of what comes
// after. Written on his server from the chapters themselves (server/recap.js), as long as what he read and the time he was
// away ask for; kept on the phone once it came.

struct Recap: Codable, Equatable {
    struct Arc: Codable, Equatable { var title: String, from: String, to: String, text: String }
    struct Person: Codable, Equatable { var n: String, w: String }
    var short = ""
    var arcs: [Arc] = []
    var recent = ""
    var people: [Person] = []
    var open: [String] = []

    /// what is kept: the telling, the chapter it goes up to, when it was made
    struct Kept: Codable { var to: String, chapter: String, at: Double, recap: Recap }

    static func kept(_ novel: Int) -> Kept? {
        DB.shared.get("recap.\(novel)")?.data(using: .utf8).flatMap { try? JSONDecoder().decode(Kept.self, from: $0) }
    }
    static func keep(_ novel: Int, _ k: Kept) {
        if let d = try? JSONEncoder().encode(k) { DB.shared.set("recap.\(novel)", String(decoding: d, as: UTF8.self)) }
    }

    /// Whole days since he last read this novel; nil when he never did.
    static func daysAway(_ novel: Int, now: Double = Date().timeIntervalSince1970) -> Int? {
        guard let at = DB.shared.query("SELECT MAX(at) AS a FROM history WHERE novel=?", [novel]).first?.dbl("a"), at > 0 else { return nil }
        return max(0, Int((now - at) / 86_400))
    }
    /// long enough away, and enough read, for the page to offer it by itself
    static func offers(days: Int?, read: Int) -> Bool { (days ?? 0) >= 5 && read >= 5 }

    enum Answer { case ready(Recap), working(done: Int, total: Int, until: Double), noKey, none, failed }

    @MainActor
    static func ask(_ novel: Novel, to: ChapterRow, days: Int, again: Bool = false) async -> Answer {
        #if targetEnvironment(simulator)
        if novel.source == "sample", let r = demo { return .ready(r) }
        #endif
        let body: [String: Any] = ["url": novel.url, "to": to.url, "days": days, "again": again]
        guard ServerFirst.usable, let d = try? await ServerLink.request("/recap", method: "POST", body: try? JSONSerialization.data(withJSONObject: body), timeout: 30),
              let o = (try? JSONSerialization.jsonObject(with: d)) as? [String: Any] else { return .failed }
        switch o.str("state") {
        case "ready":
            guard let r = o["recap"], let j = try? JSONSerialization.data(withJSONObject: r), let recap = try? JSONDecoder().decode(Recap.self, from: j) else { return .failed }
            return .ready(recap)
        case "work", "rest": return .working(done: o.int("done"), total: o.int("total"), until: o.str("state") == "rest" ? o.dbl("until") / 1000 : 0)
        case "keys": return .noKey
        case "none": return .none
        default: return .failed
        }
    }
}

#if targetEnvironment(simulator)
extension Recap {
    /// for the checks: the sample novel told as a real one would be
    static var demo: Recap? {
        Recap(short: "وصل سالم إلى المكتبة الأخيرة ليلة المطر، وعرف أن الرف السابع لا يُفتح إلا لمن أعاد ما استعاره. وفي آخر ما قرأت، سلّمه العجوز المفتاح وتركه وحده أمام الباب.",
              arcs: [Arc(title: "الباب الذي لا يُفتح", from: "1", to: "2", text: "لجأ سالم إلى مكتبة مهجورة هربًا من المطر، فوجد عجوزًا ينتظره باسمه. أنكر أنه زار المكان من قبل، لكن سجل الإعارة حمل توقيعه قبل عشرين عامًا."),
                     Arc(title: "المفتاح", from: "3", to: "3", text: "سأل عن الرف السابع فضحك العجوز، ودفع إليه مفتاحًا صغيرًا عليه نقش باهت، وحذّره من أن المكتبة تتذكر كل شيء.")],
              recent: "صعد سالم الدرج الحلزوني على مهل، ولكل درجة صوت يشبه حرفًا. ولما بلغ الأعلى كانت الأصوات قد صارت جملة لم يفهمها. وقف أمام الباب والمفتاح في يده، ولم يدره بعد.",
              people: [Person(n: "سالم", w: "البطل، لا يتذكر أنه زار المكتبة من قبل."), Person(n: "العجوز", w: "حارس المكتبة، يعرف عن سالم أكثر مما يقول.")],
              open: ["ما الذي استعاره سالم قبل عشرين عامًا؟", "ماذا خلف باب الرف السابع؟"])
    }
}
#endif

struct RecapSheet: View {
    let novel: Novel
    let chapter: ChapterRow
    /// how many chapters he has gone through, for the words while it is made
    let read: Int
    var resume: (() -> Void)? = nil
    @Environment(\.look) private var L
    @Environment(\.dismiss) private var dismiss
    @State private var recap: Recap?
    @State private var upTo = ""
    @State private var state: Recap.Answer?
    @State private var run = 0
    @State private var again = false

    var body: some View {
        JSheet(title: "وين وصلنا؟", subtitle: novel.title) {
            if let r = recap { telling(r) } else { waiting }
        }
        .task(id: run) { await go() }
    }

    private func go() async {
        if !again, let k = Recap.kept(novel.id), k.to == chapter.url { recap = k.recap; upTo = k.chapter; return }
        let days = Recap.daysAway(novel.id) ?? 0
        var first = again
        again = false
        while !Task.isCancelled {
            let a = await Recap.ask(novel, to: chapter, days: days, again: first)
            first = false
            state = a
            if case .ready(let r) = a {
                Recap.keep(novel.id, .init(to: chapter.url, chapter: chapter.numbered ? chapter.num : chapter.label, at: Date().timeIntervalSince1970, recap: r))
                upTo = chapter.numbered ? chapter.num : chapter.label
                withAnimation(.easeOut(duration: 0.3)) { recap = r }
                Haptics.play("success")
                return
            }
            guard case .working = a else { return }
            try? await Task.sleep(nanoseconds: 3_000_000_000)
        }
    }

    // MARK: while it is made

    @ViewBuilder private var waiting: some View {
        VStack(alignment: .leading, spacing: 14) {
            switch state {
            case .working(let done, let total, let until):
                Text(until > Date().timeIntervalSince1970 + 90 ? "حصة Gemini خلصت مؤقتًا، ويكمل وحده بعدها." : (done >= total ? "أكتب لك الملخص…" : "أراجع الفصول اللي قرأتها…"))
                    .font(JFont.body(16, .medium)).foregroundStyle(Color(L.ink))
                JBar(value: total > 0 ? Double(done) / Double(total) : 0)
                Text("\(done) من \(total)").font(JFont.body(13)).foregroundStyle(Color(L.ink2)).monospacedDigit()
                Text("تقدر تقفل الصفحة، يكمل على سيرفرك وتلقاه جاهز لما ترجع.").font(JFont.body(13.5)).foregroundStyle(Color(L.ink2))
            case .noKey:
                Text("يحتاج مفتاح Gemini على سيرفرك. ترسله من: ترجمة جليس ← السيرفر.").font(JFont.body(15)).foregroundStyle(Color(L.ink))
            case .none?:
                Text("هذي الرواية مو محفوظة على سيرفرك، والملخص ينكتب من فصولها هناك.").font(JFont.body(15)).foregroundStyle(Color(L.ink))
            case .failed:
                Text("ما قدرت أوصل للسيرفر أو ما كمل الملخص.").font(JFont.body(15)).foregroundStyle(Color(L.ink))
                Button("حاول مرة ثانية") { state = nil; run += 1 }.buttonStyle(JButtonStyle(look: L))
            default:
                ProgressView().frame(maxWidth: .infinity).padding(.vertical, 30)
            }
        }
        .fixedSize(horizontal: false, vertical: true)
        .padding(16).frame(maxWidth: .infinity, alignment: .leading)
        .background(RoundedRectangle(cornerRadius: JRadius.card, style: .continuous).fill(Color(L.surface)))
        .overlay(RoundedRectangle(cornerRadius: JRadius.card, style: .continuous).strokeBorder(Color(L.line), lineWidth: 1))
    }

    // MARK: the telling

    private func heading(_ t: String) -> some View {
        Text(t).font(JFont.display(19, .semibold)).foregroundStyle(Color(L.ink)).padding(.top, 6).accessibilityAddTraits(.isHeader)
    }
    private func words(_ t: String, _ size: CGFloat = 16.5) -> some View {
        Text(verbatim: t).font(JFont.body(size)).foregroundStyle(Color(L.ink)).lineSpacing(7).fixedSize(horizontal: false, vertical: true)
            // (Arabic words from the right, in an English Jalees too)
            .frame(maxWidth: .infinity, alignment: .leading)
            .environment(\.layoutDirection, SearchWords.hasArabic(t) ? .rightToLeft : .leftToRight)
    }

    @ViewBuilder private func telling(_ r: Recap) -> some View {
        Text("لين الفصل {}، وما فيه شي من بعده.".with(upTo)).font(JFont.body(13.5)).foregroundStyle(Color(L.ink2))
        if !r.short.isEmpty {
            words(r.short, 17)
                .padding(16).frame(maxWidth: .infinity, alignment: .leading)
                .background(RoundedRectangle(cornerRadius: JRadius.card, style: .continuous).fill(Color(L.primary).opacity(0.13)))
                .overlay(RoundedRectangle(cornerRadius: JRadius.card, style: .continuous).strokeBorder(Color(L.primary).opacity(0.35), lineWidth: 1))
        }
        if !r.recent.isEmpty { heading("وقفت عند"); words(r.recent) }
        if !r.arcs.isEmpty {
            heading("القصة من البداية")
            VStack(alignment: .leading, spacing: 0) {
                ForEach(Array(r.arcs.enumerated()), id: \.offset) { i, a in arc(a, last: i == r.arcs.count - 1) }
            }
        }
        if !r.people.isEmpty { heading("تذكّرهم"); people(r.people) }
        if !r.open.isEmpty {
            heading("للحين معلّق")
            VStack(alignment: .leading, spacing: 12) {
                ForEach(Array(r.open.enumerated()), id: \.offset) { _, t in
                    HStack(alignment: .firstTextBaseline, spacing: 10) {
                        Circle().fill(Color(L.accent)).frame(width: 7, height: 7).offset(y: -2)
                        words(t, 15.5)
                    }
                }
            }
        }
        if let go = resume {
            Button { dismiss(); Present.whenClear(go) } label: { Text("تابع القراءة").frame(maxWidth: .infinity) }.buttonStyle(JButtonStyle(look: L, primary: true)).padding(.top, 8)
        }
        Button { withAnimation { recap = nil }; state = nil; again = true; run += 1 } label: { Text("اكتبه من جديد").frame(maxWidth: .infinity) }
            .buttonStyle(JButtonStyle(look: L))
    }

    /// one stage of the story on its line
    private func arc(_ a: Recap.Arc, last: Bool) -> some View {
        HStack(alignment: .top, spacing: 14) {
            VStack(spacing: 0) {
                Circle().strokeBorder(Color(L.primary), lineWidth: 2.5).background(Circle().fill(Color(L.bg))).frame(width: 13, height: 13).padding(.top, 7)
                if !last { Rectangle().fill(Color(L.line)).frame(width: 2).frame(maxHeight: .infinity) }
            }
            VStack(alignment: .leading, spacing: 5) {
                Text(verbatim: a.title).font(JFont.body(16.5, .semibold)).foregroundStyle(Color(L.ink)).fixedSize(horizontal: false, vertical: true)
                Text(verbatim: a.from == a.to ? "الفصل {}".with(a.from) : "الفصول {}".with(a.from + " إلى ".tr + a.to)).font(JFont.body(12.5, .medium)).foregroundStyle(Color(L.primary)).monospacedDigit()
                words(a.text, 15.5)
            }
            .padding(.bottom, last ? 0 : 20)
        }
    }

    /// the ones to remember; one he has a page for in his notebook opens it
    private func people(_ l: [Recap.Person]) -> some View {
        let book = Novels.shared.novel(novel.id)?.book ?? ""
        let chars = Library.shared.state.book(book)?.chars ?? []
        return NBList {
            ForEach(Array(l.enumerated()), id: \.offset) { i, p in
                let c = chars.first { Words.norm($0.name) == Words.norm(p.n) || (!$0.alias.isEmpty && Words.norm($0.alias) == Words.norm(p.n)) }
                HStack(alignment: .top, spacing: 12) {
                    Avatar(name: p.n, photo: c?.photo, size: 38)
                    VStack(alignment: .leading, spacing: 2) {
                        Text(verbatim: p.n).font(JFont.body(15.5, .semibold)).foregroundStyle(Color(L.ink))
                        Text(verbatim: p.w).font(JFont.body(14)).foregroundStyle(Color(L.ink2)).lineSpacing(3).fixedSize(horizontal: false, vertical: true)
                    }
                    Spacer(minLength: 0)
                }
                .padding(.horizontal, 14).padding(.vertical, 10)
                .overlay(alignment: .bottom) { if i < l.count - 1 { Rectangle().fill(Color(L.line)).frame(height: 1).padding(.leading, 64) } }
            }
        }
    }
}
