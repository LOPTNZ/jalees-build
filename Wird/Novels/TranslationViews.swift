import SwiftUI

// The translation's screens (Translation.swift), in Jalees's own look: a novel's translation page (from its page, and from
// the reader's menu at the chapter being read), its glossary, a term's form, and a selected passage translated.

/// «ترجمة جليس» of a novel; «تدقيق جليس» when it is Arabic already.
struct TranslationSheet: View {
    let novel: Novel
    /// the chapter open in the reader
    var chapter: ChapterRow? = nil
    /// what is shown changed (the original or the translation, a term, a new translation): the reader draws its page again
    var changed: () -> Void = {}
    @ObservedObject private var translator = Translator.shared
    @Environment(\.dismiss) private var dismiss
    @Environment(\.look) private var L
    @State private var arabic = false
    @State private var on = false
    @State private var follows = false
    @State private var have = false
    @State private var count = 0
    @State private var terms = 0
    @State private var server: ServerTranslate.Status?
    @State private var busy = false
    @State private var err = ""
    @State private var style = Translation.style
    @State private var marks = Translation.marks

    private var web: Bool { RemovalPlan.followable(novel.source) }
    private var job: ServerTranslate.Job? { server?.jobs.first { $0.url == novel.url } }
    private var what: String { arabic ? "التدقيق" : "الترجمة" }

    var body: some View {
        NavigationStack {
            JSheet(title: arabic ? "تدقيق جليس" : "ترجمة جليس", subtitle: novel.title) {
                if !GeminiVoice.hasKey { noKey }
                JFormSection(note: on && count == 0 && !have ? "ما فيه فصول جاهزة للحين، فتشوف الأصل لين تجهز." : nil) {
                    JToggleRow(title: arabic ? "اقرأ النص المدقّق" : "اقرأ بترجمة جليس", sub: count > 0 ? "جاهز على جوالك: {}".with(Words.cnt(count, Unit.chapter.forms)) : nil,
                               on: Binding(get: { on }, set: { on = $0; Translation.setOn(novel.id, $0); changed() }))
                        .accessibilityIdentifier("tr-on")
                    if chapter != nil || on {
                        JToggleRow(title: arabic ? "دقّق وأنا أقرأ" : "ترجم وأنا أقرأ", sub: "الفصل اللي تفتحه واللي بعده، من جوالك",
                                   on: Binding(get: { follows }, set: { v in
                                       follows = v
                                       Translation.setFollows(novel.id, v)
                                       if v && !on { on = true; Translation.setOn(novel.id, true) }
                                       changed()
                                   }))
                    }
                }
                if let ch = chapter { here(ch) }
                if web { whole }
                JFormSection(title: "الأسلوب", note: "يمشي على اللي يجي من الحين. اللي قبله يتغير لو أعدته.") {
                    JChoiceRow(title: "اللغة", options: Translation.styles, value: Binding(get: { style }, set: { style = $0; Translation.style = $0 }))
                    JChoiceRow(title: "علامات الحوار", options: Translation.markStyles, value: Binding(get: { marks }, set: { marks = $0; Translation.marks = $0 }))
                }
                JFormSection {
                    JNavRow(icon: "character.book.closed", hue: .amber, title: "القاموس", sub: "الأسماء والمصطلحات، تعدّلها مرة وتتغير في كل الفصول",
                            value: terms > 0 ? "\(terms)" : nil) { GlossaryPage(novel: novel, changed: changed) }
                }
                if !err.isEmpty { Text(err).font(JFont.body(14)).foregroundStyle(Color(L.danger)) }
            }
            .toolbar(.hidden, for: .navigationBar)
        }
        .onAppear { arabic = Translation.isArabic(novel: novel); load() }
        .task {
            // by the open chapter's own words when there is one (a site can hold a novel in two languages)
            if let ch = chapter, let t = try? await Novels.shared.text(ch, source: novel.source) { arabic = Translation.isArabic(t.paras) }
        }
        .task {
            // the server's progress while the page is open; what it finished comes to the phone
            guard web, ServerLink.isOn else { return }
            while !Task.isCancelled {
                server = try? await ServerTranslate.status()
                if await ServerTranslate.pull(novel) > 0 { load(); changed() }
                try? await Task.sleep(nanoseconds: 8_000_000_000)
            }
        }
    }

    private func load() {
        on = Translation.on(novel.id)
        follows = Translation.follows(novel.id)
        count = Translation.count(novel.id)
        terms = Translation.terms(novel.id).count
        have = chapter.map { Translation.has($0.id) } ?? false
    }

    private var noKey: some View {
        JFormSection(note: "مفتاح مجاني من Google AI Studio، نفس مفتاح القراءة الصوتية. يبقى في جوالك.") {
            JButtonRow(icon: "key", hue: .coral, title: "أضف مفتاح Gemini", sub: "الترجمة تحتاجه", chevron: true) {
                dismiss()
                NovelBridge.clearScreen { SettingsNav.open(.voice) }
            }
        }
    }

    /// the chapter being read: done on the phone, in a minute
    private func here(_ ch: ChapterRow) -> some View {
        let p = translator.working[ch.id]
        return JFormSection(title: ch.label) {
            if let p = p {
                JCell {
                    HStack(spacing: 12) {
                        ProgressView()
                        Text(arabic ? "يدقّق الفصل" : "يترجم الفصل").font(JFont.body(15.5)).foregroundStyle(Color(L.ink))
                        Spacer()
                        Text(verbatim: Words.pct(p)).font(JFont.body(14)).foregroundStyle(Color(L.ink2)).monospacedDigit()
                        Button("وقّف") { translator.stop(ch.id) }.font(JFont.body(14.5, .medium)).foregroundStyle(Color(L.primary)).buttonStyle(.plain)
                    }
                }
            } else {
                JButtonRow(icon: "bolt", hue: .teal, title: have ? (arabic ? "أعد تدقيقه" : "أعد ترجمته") : (arabic ? "دقّقه الحين" : "ترجمه الحين"), sub: "خطوة وحدة، أقل من دقيقة غالبًا") { run(ch, slow: false) }
                if !arabic {
                    JButtonRow(icon: "checkmark.seal", hue: .violet, title: "ترجمه على مهل", sub: "ترجمة، ثم مقارنة بالأصل، ثم تدقيق لغوي") { run(ch, slow: true) }
                }
            }
        }
        .disabled(!GeminiVoice.hasKey)
        .opacity(GeminiVoice.hasKey ? 1 : 0.5)
    }

    private func run(_ ch: ChapterRow, slow: Bool) {
        err = ""
        Task {
            do {
                try await translator.chapter(ch, novel: novel, again: true, slow: slow)
                on = true
                Translation.setOn(novel.id, true)
                load()
                Haptics.play("success")
                changed()
            } catch is CancellationError {} catch { err = error.localizedDescription }
        }
    }

    /// the whole novel, on his server
    @ViewBuilder private var whole: some View {
        if !ServerLink.isOn {
            JFormSection(title: "الرواية كاملة", note: "ترجمة رواية كاملة تأخذ أيام، فتحتاج سيرفرك يشتغل عليها وأنت بعيد.") {
                JButtonRow(icon: "server.rack", hue: .slate, title: "اربط سيرفرك", chevron: true) { dismiss(); NovelBridge.clearScreen { SettingsNav.open(.server) } }
            }
        } else if let s = server {
            JFormSection(title: "الرواية كاملة", note: "ثلاث خطوات لكل فصل: ترجمة، ومقارنة بالأصل، وتدقيق لغوي. يشتغل على سيرفرك فصل ورا فصل، ولو خلص حد اليوم يكمل بكرة لحاله.") {
                if s.keys.isEmpty || s.keys.allSatisfy({ $0.state == "refused" }) {
                    JButtonRow(icon: "key", hue: .coral, title: "أرسل مفاتيحي لسيرفري", sub: "يترجم بها وجوالك مقفل. ما تطلع من سيرفرك إلا إلى Google", busy: busy) { ask { try await ServerTranslate.sendKeys() } }
                        .disabled(!GeminiVoice.hasKey || busy)
                } else if let j = job {
                    progress(j)
                    JButtonRow(icon: j.on ? "pause" : "play", hue: .teal, title: j.on ? "وقّف مؤقتًا" : "كمّل", busy: busy) { ask { try await ServerTranslate.set(novel, on: !j.on) } }
                    if let ch = chapter { start(ch, "ابدأ من {} بدلها") }
                } else if let ch = chapter {
                    start(ch, "من {} إلى آخر الرواية")
                    start(nil, "من أول الرواية")
                } else {
                    start(current, current == nil ? "من أول الرواية" : "من {} إلى آخر الرواية")
                    if current != nil { start(nil, "من أول الرواية") }
                }
            }
        } else {
            HStack(spacing: 10) { ProgressView(); Text("أسأل سيرفرك…").font(JFont.body(14)).foregroundStyle(Color(L.ink2)) }.padding(.horizontal, 4)
        }
    }

    private var current: ChapterRow? { novel.curChapter != 0 ? Novels.shared.chapter(novel.curChapter) : nil }

    private func start(_ ch: ChapterRow?, _ title: String) -> some View {
        JButtonRow(icon: "text.badge.checkmark", hue: .blue, title: title.with(ch?.label ?? ""), busy: busy) {
            ask { try await ServerTranslate.begin(novel, from: ch, count: 0, arabic: arabic) }
        }
        .disabled(busy)
    }

    private func progress(_ j: ServerTranslate.Job) -> some View {
        JCell {
            VStack(alignment: .leading, spacing: 8) {
                HStack {
                    Text(state(j)).font(JFont.body(15, .medium)).foregroundStyle(Color(L.ink))
                    Spacer()
                    Text("\(j.done) من \(j.total)").font(JFont.body(13.5)).foregroundStyle(Color(L.ink2)).monospacedDigit()
                }
                JBar(value: j.total > 0 ? Double(j.done) / Double(j.total) : 0)
            }
        }
    }

    private func state(_ j: ServerTranslate.Job) -> String {
        if !j.on { return "متوقف" }
        if j.total > 0 && j.done >= j.total { return "خلصت، وأي فصل جديد يلحقها" }
        switch j.state {
        case "keys": return "المفاتيح ما اشتغلت"
        case "rest" where j.until - Date().timeIntervalSince1970 > 600: return "خلص حد اليوم، يكمل " + Date(timeIntervalSince1970: j.until).formatted(Date.FormatStyle(locale: Lang.locale).hour().minute())
        case "rest": return "يرتاح ثواني ويكمل"
        case "work": return "الفصل {} الحين".with(j.chapter) + (j.part > 0 ? " · " + Words.pctOf(j.part) : "")
        default: return "في الدور"
        }
    }

    private func ask(_ f: @escaping () async throws -> ServerTranslate.Status) {
        busy = true
        err = ""
        Task {
            do { server = try await f(); Haptics.play("success") } catch { err = error.localizedDescription }
            busy = false
        }
    }
}

/// A novel's glossary: every name and term, by kind; a tap changes one, here and in every chapter translated so far.
struct GlossaryPage: View {
    let novel: Novel
    var changed: () -> Void = {}
    @Environment(\.look) private var L
    @Environment(\.dismiss) private var dismiss
    @State private var list: [Term] = []
    @State private var query = ""
    @State private var open: Term?

    var body: some View {
        let q = Words.norm(query)
        let shown = q.isEmpty ? list : list.filter { Words.norm($0.s + " " + $0.t).contains(q) }
        ScrollView {
            VStack(alignment: .leading, spacing: 16) {
                HStack(spacing: 10) {
                    Button { dismiss() } label: {
                        Image(systemName: "chevron.backward").font(.system(size: 14, weight: .semibold)).foregroundStyle(Color(L.ink)).frame(width: 36, height: 36)
                            .background(Circle().fill(Color(L.surface2)))
                    }
                    .buttonStyle(.plain).accessibilityLabel("رجوع")
                    Text("القاموس").font(JFont.display(22, .bold)).foregroundStyle(Color(L.ink))
                    Spacer()
                    JCircle(look: L, symbol: "plus", size: 36, label: "أضف مصطلح") { open = Term(s: "", t: "", novel: novel.id) }
                }
                if list.count > 6 { JSearchField(prompt: "ابحث في القاموس", text: $query) }
                if list.isEmpty {
                    Text("الأسماء والمصطلحات تنضاف هنا لحالها مع كل فصل يترجم، وتقدر تضيف اسم من عندك قبل ما يبدأ عشان يكتبه مثل ما تبي.")
                        .font(JFont.body(14.5)).foregroundStyle(Color(L.ink2)).fixedSize(horizontal: false, vertical: true)
                }
                ForEach(Term.kinds, id: \.0) { k, name in
                    let of = shown.filter { t in t.k == k || (k == "other" && !Term.kinds.contains(where: { $0.0 == t.k })) }
                    if !of.isEmpty {
                        JFormSection(title: name) { ForEach(of) { t in row(t) } }
                    }
                }
            }
            .padding(.horizontal, 18).padding(.top, 14).padding(.bottom, 30)
        }
        .background(Color(L.surface).ignoresSafeArea())
        .toolbar(.hidden, for: .navigationBar)
        .onAppear { list = Translation.terms(novel.id) }
        .sheet(item: $open, onDismiss: { list = Translation.terms(novel.id) }) { t in
            TermForm(novel: novel, term: t, changed: changed).environment(\.look, L).environment(\.layoutDirection, Lang.direction).presentationDetents([.medium, .large])
        }
    }

    private func row(_ t: Term) -> some View {
        Button { open = t } label: {
            JCell {
                HStack(spacing: 10) {
                    Text(verbatim: t.t).font(JFont.body(16, .medium)).foregroundStyle(Color(L.ink)).lineLimit(1)
                    if t.mine { Image(systemName: "pencil").font(.system(size: 11, weight: .semibold)).foregroundStyle(Color(L.primary)).accessibilityLabel("من عندك") }
                    Spacer(minLength: 8)
                    Text(verbatim: t.s).font(JFont.body(14)).foregroundStyle(Color(L.ink2)).lineLimit(1)
                }
                .contentShape(Rectangle())
            }
        }
        .buttonStyle(JRowPress())
    }
}

/// One term: where it comes from, its Arabic, its kind; changing its words changes them everywhere.
struct TermForm: View {
    let novel: Novel
    let term: Term
    var changed: () -> Void = {}
    @State private var s = ""
    @State private var t = ""
    @State private var k = "other"
    @State private var g = ""
    @State private var all = false
    @State private var busy = false
    @State private var person: ItemRef?
    @Environment(\.dismiss) private var dismiss
    @Environment(\.look) private var L

    private var new: Bool { term.s.isEmpty }
    private var ready: Bool { !s.trimmingCharacters(in: .whitespaces).isEmpty && !t.trimmingCharacters(in: .whitespaces).isEmpty }
    private var book: Book? { Library.shared.state.books.first { $0.novel?.novelID == novel.id } }

    var body: some View {
        JSheet(title: new ? "مصطلح جديد" : term.kindName, action: ("حفظ", save)) {
            JLabel(text: "الأصل")
            if new { field($s, "مثل Fang Yuan") } else {
                Text(verbatim: s).font(JFont.body(18, .medium)).foregroundStyle(Color(L.ink)).textSelection(.enabled)
            }
            JLabel(text: "بالعربي")
            field($t, "كيف تبيه ينكتب")
            if !new && t != term.t && ready {
                Text("يتغير من «{}» في كل الفصول المترجمة.".with(term.t)).font(JFont.body(13.5)).foregroundStyle(Color(L.ink2))
            }
            JLabel(text: "نوعه")
            Flow(spacing: 8) {
                ForEach(Term.kinds, id: \.0) { id, name in JChip(look: L, text: name, on: k == id) { k = id; Haptics.play("sel") } }
            }
            if k == "person" { JSeg(options: [("m", "ذكر"), ("f", "أنثى"), ("", "غير محدد")], value: $g) }
            JSwitchRow(title: "لكل الروايات", sub: "مو بس لهذي", on: $all)
            if !new && k == "person", let b = book, !b.chars.contains(where: { [$0.name, $0.alias].contains(term.t) }) {
                Button { person = ItemRef(book: b.id, kind: NoteKind.char.rawValue, item: nil, prefill: ["name": t, "gender": g], inReader: true) } label: { Label("أضفه لشخصيات الرواية", systemImage: "person.badge.plus").frame(maxWidth: .infinity) }
                    .buttonStyle(JButtonStyle(look: L))
            }
            if !new {
                Button { remove() } label: { Label("احذفه من القاموس", systemImage: "trash").frame(maxWidth: .infinity) }.buttonStyle(JButtonStyle(look: L, danger: true))
            }
        }
        .disabled(busy)
        .sheet(item: $person) { r in ItemForm(ref: r).environment(\.look, L).environment(\.layoutDirection, Lang.direction) }
        .onAppear { s = term.s; t = term.t; k = term.k.isEmpty ? "other" : term.k; g = term.g; all = !new && term.novel == 0 }
    }

    private func field(_ v: Binding<String>, _ prompt: String) -> some View {
        TextField(prompt, text: v).font(JFont.body(17)).autocorrectionDisabled().textInputAutocapitalization(.never).jField()
    }

    private func save() {
        guard ready else { return }
        busy = true
        let x = Term(s: s.trimmingCharacters(in: .whitespaces), t: t.trimmingCharacters(in: .whitespaces), k: k, g: k == "person" ? g : "", mine: true, novel: all ? 0 : novel.id)
        // moved between «this novel» and «every novel»: not in both
        if !new && x.novel != term.novel { Translation.remove(term) }
        let n = Translation.set(x, was: new ? nil : term.t)
        Task { try? await ServerTranslate.send(novel, set: [x]) }
        Toaster.show(n > 0 ? "تغيّر في {}".with(Words.cnt(n, Unit.chapter.forms)) : "تم الحفظ")
        changed()
        dismiss()
    }

    private func remove() {
        Translation.remove(term)
        Task { try? await ServerTranslate.send(novel, remove: [term.s]) }
        changed()
        dismiss()
    }
}

/// A sentence or a few paragraphs he selected: the original, and it in Arabic with the novel's own names.
struct PassageSheet: View {
    let text: String
    let novel: Novel
    /// the system's own translation instead
    var system: () -> Void
    @State private var out = ""
    @State private var err = ""
    @Environment(\.look) private var L
    @Environment(\.dismiss) private var dismiss

    var body: some View {
        JSheet(title: "ترجمة") {
            Text(verbatim: text).font(JFont.quote(16)).foregroundStyle(Color(L.ink2)).lineSpacing(4).lineLimit(6)
            Rectangle().fill(Color(L.line)).frame(height: 1)
            if !out.isEmpty {
                Text(verbatim: out).font(JFont.quote(20)).foregroundStyle(Color(L.ink)).lineSpacing(8).textSelection(.enabled).fixedSize(horizontal: false, vertical: true)
                HStack(spacing: 10) {
                    Button { UIPasteboard.general.string = out; Haptics.play("soft"); Toaster.show("تم النسخ") } label: { Label("نسخ", systemImage: "doc.on.doc").frame(maxWidth: .infinity) }
                    Button { dismiss(); system() } label: { Label("ترجمة أبل", systemImage: "translate").frame(maxWidth: .infinity) }
                }
                .buttonStyle(JButtonStyle(look: L))
            } else if !err.isEmpty {
                Text(err).font(JFont.body(15)).foregroundStyle(Color(L.danger))
                Button { dismiss(); system() } label: { Label("جرّب ترجمة أبل", systemImage: "translate").frame(maxWidth: .infinity) }.buttonStyle(JButtonStyle(look: L))
            } else {
                HStack(spacing: 10) { ProgressView(); Text("يترجم…").font(JFont.body(15)).foregroundStyle(Color(L.ink2)) }.frame(minHeight: 60)
            }
        }
        .task { do { out = try await Translator.shared.passage(text, novel: novel.id) } catch { err = error.localizedDescription } }
    }
}
