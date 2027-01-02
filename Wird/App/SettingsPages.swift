import SwiftUI
import UIKit

// The settings' topics and their pages (design-2.5.md section 4): seven topics in three groups, each page between four
// and ten settings in titled cards, and an index of every setting for the search on the root.

// MARK: - the topics

enum SettingsTopic: String, CaseIterable, Identifiable, Hashable {
    case look, library, reading, novels, voice, data, server

    var id: String { rawValue }

    var title: String {
        switch self {
        case .look: return "المظهر واللغة"
        case .library: return "المكتبة"
        case .reading: return "القراءة والدفتر"
        case .novels: return "الروايات"
        case .voice: return "القراءة الصوتية"
        case .data: return "الخصوصية والبيانات"
        case .server: return "السيرفر"
        }
    }

    var icon: String {
        switch self {
        case .look: return "paintbrush"
        case .library: return "books.vertical"
        case .reading: return "book"
        case .novels: return "globe"
        case .voice: return "waveform"
        case .data: return "lock.shield"
        case .server: return "server.rack"
        }
    }

    var hue: JHue {
        switch self {
        case .look: return .violet
        case .library: return .teal
        case .reading: return .amber
        case .novels: return .blue
        case .voice: return .coral
        case .data: return .green
        case .server: return .slate
        }
    }

    /// the root's groups, in order (each with its title: the first had none, QA #5)
    static let groups: [(title: String?, topics: [SettingsTopic])] = [
        ("جليس", [.look, .library]),
        ("القراءة", [.reading, .novels, .voice]),
        ("بياناتك", [.data, .server])
    ]

    /// The one line under the topic on the root: what it is set to now.
    @MainActor var summary: String {
        let s = Library.shared.state.settings.raw
        func t(_ x: String) -> String { Lang.tr(x) }
        switch self {
        case .look:
            let theme = ["light": "فاتح", "dark": "داكن"][s.str("theme", "system")] ?? "حسب الجهاز"
            let accent = Theme.accentNames.first { $0.0 == Library.shared.state.settings.accent }?.1 ?? "زمردي"
            return [t(theme), t(accent), LangState.shared.english ? "English" : "العربية"].joined(separator: " · ")
        case .library:
            let v = s.str("view", "carousel")
            let name = ["shelf": "رفوف", "grid": "شبكة"][v] ?? "دائري"
            return v == "grid" ? t(name) + " · " + t("{} أعمدة").replacingOccurrences(of: "{}", with: "\(Library.shared.state.settings.cols)") : t(name)
        case .reading:
            let r = s.obj("remind")
            return r.bool("on") ? t("التذكير") + " " + r.str("time", "21:00") : t("التذكير مطفأ")
        case .novels:
            return t(NewChapters.background ? "يفحص الجديد بالخلفية" : "يفحص الجديد لما تفتح جليس")
        case .voice:
            if GeminiVoice.entries.isEmpty { return t("صوت الجوال") }
            return GeminiVoice.engine == .gemini ? "Gemini · " + GeminiVoice.voice : t(GeminiVoice.engine.title)
        case .data:
            return t(AppLock.shared.enabled ? "القفل مفعّل" : "القفل مطفأ")
        case .server:
            let u = ServerLink.url
            return u.isEmpty ? t("غير مربوط") : (URL(string: u.hasPrefix("http") ? u : "http://" + u)?.host ?? u)
        }
    }
}

// MARK: - the index the search looks in

/// Every setting: its name, the words someone might look for it by, its topic and card. `id` is where its page
/// scrolls to (`settingsAnchor`).
struct SettingsEntry: Identifiable {
    let id: String
    let title: String
    let topic: SettingsTopic
    let section: String
    let words: String
}

@MainActor
enum SettingsIndex {
    static let all: [SettingsEntry] = [
        SettingsEntry(id: "theme", title: "الوضع", topic: .look, section: "المظهر", words: "فاتح داكن ليلي نهاري الوان dark light mode theme"),
        SettingsEntry(id: "accent", title: "اللون الأساسي", topic: .look, section: "المظهر", words: "لون زمردي نيلي برقوقي كهرماني color accent"),
        SettingsEntry(id: "fs", title: "حجم الخط", topic: .look, section: "المظهر", words: "خط كبير صغير متوسط نص font text size"),
        SettingsEntry(id: "lang", title: "لغة جليس", topic: .look, section: "اللغة · Language", words: "لغه عربي انجليزي english arabic language"),
        SettingsEntry(id: "view", title: "طريقة العرض", topic: .library, section: "العرض", words: "دائري رفوف شبكه عرض carousel shelf grid view"),
        SettingsEntry(id: "carStyle", title: "شكل الدوران", topic: .library, section: "العرض", words: "مكدس اغلفه مائله دوار carousel stack flow"),
        SettingsEntry(id: "cols", title: "أعمدة الشبكة", topic: .library, section: "العرض", words: "اعمده شبكه grid columns"),
        SettingsEntry(id: "cover", title: "على الغلاف", topic: .library, section: "على الغلاف", words: "نسبه التقدم نجوم تقييم شاره صوتي الكتروني محمل غلاف cover badge stars progress"),
        SettingsEntry(id: "shelf", title: "شكل الرف والإضاءة", topic: .library, section: "الرف", words: "رف خشب اضاءه كعب led shelf wood spine"),
        SettingsEntry(id: "dims", title: "تعديل أبعاد الكتاب", topic: .library, section: "الرف", words: "ابعاد مقابض اشرطه سنتيمتر حجم size dimensions"),
        SettingsEntry(id: "gbKey", title: "مفتاح Google Books", topic: .library, section: "إضافة الكتب", words: "جوجل مفتاح بحث google books key api"),
        SettingsEntry(id: "sound", title: "الصوت الافتراضي", topic: .reading, section: "الجلسة", words: "صوت مطر مقهى موقد امواج جلسه sound rain"),
        SettingsEntry(id: "sessCover", title: "غلاف الكتاب خلفية للجلسة", topic: .reading, section: "الجلسة", words: "خلفيه جلسه غلاف session cover"),
        SettingsEntry(id: "wake", title: "إبقاء الشاشة مضاءة أثناء الجلسة", topic: .reading, section: "الجلسة", words: "شاشه مضاءه قفل نوم screen awake"),
        SettingsEntry(id: "remind", title: "ذكّرني بالقراءة", topic: .reading, section: "التذكير اليومي", words: "تذكير اشعار تنبيه وقت يومي reminder notification"),
        SettingsEntry(id: "nb", title: "الدفتر الحقيقي", topic: .reading, section: "الدفتر", words: "شكل الدفتر غلاف ورق فهرس فواصل تقليب صفحات لون notebook cover paper"),
        SettingsEntry(id: "spoilers", title: "إخفاء الحرق", topic: .reading, section: "الدفتر", words: "حرق مراجعه اقتباس spoiler"),
        SettingsEntry(id: "review", title: "طريقة مراجعة الكلمات", topic: .reading, section: "الدفتر", words: "مراجعه كلمات تكرار متباعد words review srs"),
        SettingsEntry(id: "marks", title: "أسماء ألوان التظليل", topic: .reading, section: "الدفتر", words: "تظليل الوان اسماء معلومه مضحك highlight colors names"),
        SettingsEntry(id: "infoColors", title: "ألوان المعلومات", topic: .reading, section: "الدفتر", words: "معلومه نوع لون عالم قوه منظمه حدث تلميح info colors"),
        SettingsEntry(id: "bg", title: "أفحص الفصول الجديدة بالخلفية", topic: .novels, section: "الفصول الجديدة", words: "تحديثات فصول جديده خلفيه بطاريه updates background"),
        SettingsEntry(id: "badge", title: "عدد الفصول الجديدة على أيقونة جليس", topic: .novels, section: "الفصول الجديدة", words: "رقم ايقونه شاره badge icon"),
        SettingsEntry(id: "repo", title: "مستودع المواقع", topic: .novels, section: "المواقع", words: "مواقع تعريفات مستودع sites repository"),
        SettingsEntry(id: "pics", title: "صور الفصول", topic: .novels, section: "المساحة على الجوال", words: "صور فصول مساحه تخزين مسح pictures images storage space"),
        SettingsEntry(id: "engine", title: "القارئ", topic: .voice, section: "القارئ", words: "قراءه صوتيه صوت gemini تشكيل جوال voice read aloud tts"),
        SettingsEntry(id: "keys", title: "مفاتيح Gemini", topic: .voice, section: "مفاتيح Gemini", words: "مفتاح جيميناي حد يومي gemini key quota"),
        SettingsEntry(id: "cache", title: "الصوت المحفوظ", topic: .voice, section: "الصوت المحفوظ", words: "مساحه صوت محفوظ cache storage"),
        SettingsEntry(id: "lock", title: "قفل جليس", topic: .data, section: "القفل", words: "قفل وجه رمز خصوصيه face id lock privacy"),
        SettingsEntry(id: "backup", title: "تصدير نسخة احتياطية", topic: .data, section: "النسخ الاحتياطي", words: "نسخه احتياطيه تصدير ملفات backup export"),
        SettingsEntry(id: "restore", title: "استعادة نسخة", topic: .data, section: "النسخ الاحتياطي", words: "استعاده نسخه استيراد restore import"),
        SettingsEntry(id: "reset", title: "ابدأ من الصفر", topic: .data, section: "البداية من جديد", words: "حذف مسح كل شي تجريبيه reset delete demo"),
        SettingsEntry(id: "server", title: "سيرفرك", topic: .server, section: "الاتصال", words: "سيرفر رابط رمز توكن ارشيف متابعه تخزين server token archive"),
    ]

    /// What matches every word typed, in its name, its words or its place (Arabic forms made one, as the library's
    /// search does); in English, its English name too.
    static func search(_ q: String) -> [SettingsEntry] {
        let toks = Words.norm(q).split(separator: " ").map(String.init)
        guard !toks.isEmpty else { return [] }
        return all.filter { e in
            let hay = Words.norm([e.title, e.words, e.section, e.topic.title, Lang.tr(e.title), Lang.tr(e.section), Lang.tr(e.topic.title)].joined(separator: " "))
            return toks.allSatisfy { hay.contains($0) }
        }
    }
}

// MARK: - shared pieces

/// Settings bindings into the library's raw settings (same behaviour the single page had).
@MainActor
enum SettingsBind {
    static func str(_ k: String, _ d: String) -> Binding<String> {
        Binding(get: { Library.shared.state.settings.raw.str(k, d) }, set: { v in Library.shared.change { $0.settings.raw.set(k, v) } })
    }

    static func flag(_ k: String, _ d: Bool) -> Binding<Bool> {
        Binding(get: { Library.shared.state.settings.raw.bool(k, d) }, set: { v in
            Library.shared.change { $0.settings.raw.set(k, v) }
            if k == "wake" { SessionModel.shared.refreshAwake() }
        })
    }

    /// what a cover shows (show.prog, show.stars…), the same switches as the library's menu
    static func show(_ k: String, _ d: Bool) -> Binding<Bool> {
        Binding(get: { Library.shared.state.settings.show.bool(k, d) }, set: { LibraryFilters.set("show." + k, .bool($0)) })
    }
}

private struct SettingsFlashKey: EnvironmentKey { static let defaultValue: String? = nil }
private struct SettingsInlineKey: EnvironmentKey { static let defaultValue = false }
extension EnvironmentValues {
    /// the setting a search opened the page at: it glows for a moment
    var settingsFlash: String? {
        get { self[SettingsFlashKey.self] }
        set { self[SettingsFlashKey.self] = newValue }
    }
    /// the page sits beside the topics (the iPad's two columns): its title is in the page, not in a bar
    var settingsInline: Bool {
        get { self[SettingsInlineKey.self] }
        set { self[SettingsInlineKey.self] = newValue }
    }
}

/// A setting a search can open its page at.
private struct SettingsAnchor: ViewModifier {
    let key: String
    @Environment(\.settingsFlash) private var flash
    @Environment(\.look) private var L
    func body(content: Content) -> some View {
        content
            .background(Color(L.primary).opacity(flash == key ? 0.16 : 0))
            .id(key)
    }
}

extension View {
    func settingsAnchor(_ key: String) -> some View { modifier(SettingsAnchor(key: key)) }
}

/// A page's frame: scrolling column at a reading width, the app's background, the inline title; opened by a search,
/// it scrolls to that setting and lights it.
struct SettingsPage<C: View>: View {
    let title: String
    var focus: String? = nil
    @ViewBuilder let content: () -> C
    @Environment(\.look) private var L
    @Environment(\.settingsInline) private var inline
    @State private var flash: String?

    var body: some View {
        ScrollViewReader { proxy in
            ScrollView {
                VStack(alignment: .leading, spacing: JSpace.xl) {
                    if inline {
                        Text(title).font(JFont.display(24, .bold)).foregroundStyle(Color(L.ink)).padding(.top, JSpace.s)
                            .accessibilityAddTraits(.isHeader)
                    }
                    content()
                }
                .padding(.horizontal, JSpace.l).padding(.top, JSpace.m).padding(.bottom, 110)
                .readableColumn()
                .environment(\.settingsFlash, flash)
            }
            .scrollDismissesKeyboard(.interactively)
            .onAppear {
                guard let f = focus else { return }
                DispatchQueue.main.asyncAfter(deadline: .now() + 0.35) {
                    withAnimation(.easeOut(duration: 0.3)) { proxy.scrollTo(f, anchor: .center) }
                    withAnimation(.easeOut(duration: 0.25)) { flash = f }
                    DispatchQueue.main.asyncAfter(deadline: .now() + 1.6) { withAnimation(.easeOut(duration: 0.6)) { flash = nil } }
                }
            }
        }
        .background(Color(L.bg).ignoresSafeArea())
        .navigationTitle(Lang.tr(title))
        .navigationBarTitleDisplayMode(.inline)
    }
}

/// A free card of its own (the server's parts use it): its title over a card holding what it is given.
struct SettingsSection<C: View>: View {
    let title: String
    @ViewBuilder let content: () -> C
    @Environment(\.look) private var L

    var body: some View {
        VStack(alignment: .leading, spacing: JSpace.s) {
            JSectionTitle(text: title)
            VStack(alignment: .leading, spacing: 14) { content() }
                .padding(JSpace.l)
                .frame(maxWidth: .infinity, alignment: .leading)
                .background(RoundedRectangle(cornerRadius: JRadius.card, style: .continuous).fill(Color(L.surface)))
                .overlay(RoundedRectangle(cornerRadius: JRadius.card, style: .continuous).strokeBorder(Color(L.line), lineWidth: 1))
        }
    }
}

struct SettingsField<C: View>: View {
    let label: String
    @ViewBuilder let content: () -> C
    var body: some View {
        VStack(alignment: .leading, spacing: JSpace.xs) { JLabel(text: label); content() }
    }
}

struct SettingsNote: View {
    let text: String
    @Environment(\.look) private var L
    init(_ t: String) { text = t }
    var body: some View {
        Text(text).font(JFont.body(13)).foregroundStyle(Color(L.ink2)).lineSpacing(3).fixedSize(horizontal: false, vertical: true)
    }
}

/// A topic's page, by topic (the root pushes it; on the iPad it sits beside the topics).
struct SettingsTopicPage: View {
    let topic: SettingsTopic
    var focus: String? = nil
    @Binding var openReset: Bool

    var body: some View {
        switch topic {
        case .look: SettingsLookPage(focus: focus)
        case .library: SettingsLibraryPage(focus: focus)
        case .reading: SettingsReadingPage(focus: focus)
        case .novels: SettingsNovelsPage(focus: focus)
        case .voice: SettingsVoicePage(focus: focus)
        case .data: SettingsDataPage(openReset: $openReset, focus: focus)
        case .server: SettingsServerPage()
        }
    }
}

// MARK: - المظهر واللغة

struct SettingsLookPage: View {
    var focus: String? = nil
    @ObservedObject private var lib = Library.shared
    @Environment(\.look) private var L

    var body: some View {
        SettingsPage(title: SettingsTopic.look.title, focus: focus) {
            JFormSection(title: "المظهر") {
                JChoiceRow(title: "الوضع", options: [("system", "حسب الجهاز"), ("light", "فاتح"), ("dark", "داكن")], value: SettingsBind.str("theme", "system"))
                    .settingsAnchor("theme")
                JContentRow {
                    JRowTitle(title: "اللون الأساسي", sub: Theme.accentNames.first { $0.0 == lib.state.settings.accent }?.1)
                    swatches
                }
                .settingsAnchor("accent")
                JChoiceRow(title: "حجم الخط", options: [("s", "صغير"), ("m", "متوسط"), ("l", "كبير")], value: SettingsBind.str("fs", "m"))
                    .settingsAnchor("fs")
            }
            JFormSection(title: "اللغة · Language", note: "أسماء الكتب والروايات والمواقع وما كتبته أنت تبقى كما هي.") {
                JChoiceRow(title: "لغة جليس", options: [(false, "العربية"), (true, "English")],
                           value: Binding(get: { LangState.shared.english }, set: { v in
                               LangState.shared.set(english: v)
                               lib.objectWillChange.send()
                           }))
                    .settingsAnchor("lang")
            }
        }
    }

    private var swatches: some View {
        HStack(spacing: 12) {
            ForEach(Theme.accentNames, id: \.0) { k, name in
                let on = lib.state.settings.accent == k
                Button { lib.change { $0.settings.accent = k }; Haptics.play("sel") } label: {
                    Circle().fill(Color(hex: Theme.accents[k]!.light[0])).frame(width: 36, height: 36)
                        .overlay(Circle().strokeBorder(Color(L.surface), lineWidth: on ? 3 : 0).padding(2))
                        .overlay(Circle().strokeBorder(on ? Color(L.ink) : .clear, lineWidth: 2))
                        .frame(width: JSize.touch, height: JSize.touch)
                        .contentShape(Circle())
                }
                .buttonStyle(.plain)
                .hoverEffect(.lift)
                .accessibilityLabel(name)
                .accessibilityAddTraits(on ? [.isSelected] : [])
            }
        }
    }
}

// MARK: - المكتبة

struct SettingsLibraryPage: View {
    var focus: String? = nil
    @ObservedObject private var lib = Library.shared
    @Environment(\.look) private var L
    @State private var shelfStyle = false

    var body: some View {
        SettingsPage(title: SettingsTopic.library.title, focus: focus) {
            JFormSection(title: "العرض", note: "تقدر تغيّرها كمان من زر العرض في رأس المكتبة.") {
                JChoiceRow(title: "طريقة العرض", options: [("carousel", "دائري"), ("shelf", "رفوف"), ("grid", "شبكة")],
                           value: Binding(get: { lib.state.settings.view }, set: { v in
                               // leaving the shelf ends its editing (the draft would come back stale)
                               if v != "shelf" && ShelfEditor.shared.editing { ShelfEditor.shared.cancel() }
                               lib.change { $0.settings.view = v }
                           }))
                    .settingsAnchor("view")
                JChoiceRow(title: "شكل الدوران", sub: "في العرض الدائري", options: [("stack", "مكدّس"), ("flow", "أغلفة مائلة")], value: SettingsBind.str("carStyle", "stack"))
                    .settingsAnchor("carStyle")
                JChoiceRow(title: "أعمدة الشبكة", sub: "في عرض الشبكة", options: [(2, "2"), (3, "3"), (4, "4")],
                           value: Binding(get: { lib.state.settings.cols }, set: { v in lib.change { $0.settings.cols = v } }))
                    .settingsAnchor("cols")
            }
            JFormSection(title: "على الغلاف") {
                JToggleRow(title: "نسبة التقدم", on: SettingsBind.show("prog", false)).settingsAnchor("cover")
                JToggleRow(title: "التقييم بالنجوم", on: SettingsBind.show("stars", false))
                JToggleRow(title: "شارة الصوتي والإلكتروني", on: SettingsBind.show("badge", false))
                JToggleRow(title: "شارة الفصول المحمّلة", sub: "سهم، وعدد المحمّل اللي ما قرأته", on: SettingsBind.show("dl", true))
            }
            JFormSection(title: "الرف") {
                JButtonRow(title: "شكل الرف والإضاءة", sub: "الخشب، الإضاءة، شارات الكعب، اتجاه عنوانه", chevron: true) { shelfStyle = true }
                    .settingsAnchor("shelf")
                JChoiceRow(title: "تعديل أبعاد الكتاب", sub: "القياسات بالسنتيمتر متاحة في الحالتين.", options: [("handles", "سحب المقابض"), ("sliders", "أشرطة تمرير")],
                           value: SettingsBind.str("dimMode", "handles"))
                    .settingsAnchor("dims")
            }
            JFormSection(title: "إضافة الكتب",
                         note: "البحث يشتغل بدونه من Goodreads وأبجد وOpen Library. Google Books بدون مفتاح يرفض أغلب الطلبات لأن حدّه المجاني المشترك يخلص بسرعة. لو تبي نتائجه، سوّ مفتاحًا مجانيًا لـ «Books API» من Google Cloud والصقه هنا.") {
                JContentRow {
                    JRowTitle(title: "مفتاح Google Books (اختياري)")
                    TextField("AIza…", text: SettingsBind.str("gbKey", ""))
                        .textInputAutocapitalization(.never).autocorrectionDisabled().keyboardType(.asciiCapable)
                        .multilineTextAlignment(.leading)
                        .environment(\.layoutDirection, .leftToRight)
                        .jField()
                }
                .settingsAnchor("gbKey")
            }
        }
        .sheet(isPresented: $shelfStyle) { ShelfStyleSheet().environment(\.look, L).environment(\.layoutDirection, Lang.direction) }
    }
}

// MARK: - القراءة والدفتر

struct SettingsReadingPage: View {
    var focus: String? = nil
    @State private var nbLook = false
    @ObservedObject private var lib = Library.shared
    @Environment(\.look) private var L

    var body: some View {
        SettingsPage(title: SettingsTopic.reading.title, focus: focus) {
            JFormSection(title: "الجلسة") {
                JChoiceRow(title: "الصوت الافتراضي", options: SessionModel.sounds, value: SettingsBind.str("sound", "rain")).settingsAnchor("sound")
                JToggleRow(title: "غلاف الكتاب خلفية للجلسة", on: SettingsBind.flag("sessCover", false)).settingsAnchor("sessCover")
                JToggleRow(title: "إبقاء الشاشة مضاءة أثناء الجلسة", on: SettingsBind.flag("wake", true)).settingsAnchor("wake")
            }

            JFormSection(title: "التذكير اليومي") {
                JToggleRow(title: "ذكّرني بالقراءة", sub: "إشعار في الوقت اللي تختاره، وما يجيك إذا حققت هدفك ذاك اليوم", on: remindOn)
                    .settingsAnchor("remind")
                if remind.bool("on") {
                    JCell {
                        HStack {
                            JRowTitle(title: "الوقت")
                            Spacer()
                            DatePicker("", selection: remindTime, displayedComponents: .hourAndMinute).labelsHidden()
                                .environment(\.locale, Lang.locale)
                        }
                    }
                }
            }

            JFormSection(title: "الدفتر") {
                // (2.8) a real notebook with its cover, paper and pages that turn: off till he asks for it, and off again
                // gives back the notebook as it was
                JToggleRow(title: "الدفتر الحقيقي", sub: "دفتري يصير دفتر له غلاف، وصفحاته تتقلب. إذا طفيته يرجع دفترك مثل ما كان", on: Binding(get: { RealBook.on }, set: { OpenNotebook.shared.clear(); RealBook.turn($0) }))
                    .settingsAnchor("nb")
                if RealBook.on {
                    JButtonRow(title: "شكل الدفتر", value: NotebookLookSheet.name, chevron: true) { nbLook = true }.accessibilityIdentifier("nb-shape")
                }
                JToggleRow(title: "إخفاء الحرق", sub: "موت الشخصية، والاقتباسات والأفكار والمراجعات اللي علّمتها «فيها حرق»، تظهر مغطّاة حتى تضغط عليها", on: SettingsBind.flag("spoilers", true))
                    .settingsAnchor("spoilers")
                JChoiceRow(title: "طريقة مراجعة الكلمات",
                           sub: lib.state.settings.raw.str("review", "srs") == "srs"
                               ? "كل كلمة ترجع لك بعد مدة تطول كلما عرفتها، وتقصر كلما صعبت عليك."
                               : "تمر على كل الكلمات بترتيب عشوائي وتعلّم اللي عرفتها.",
                           options: [("simple", "عادية"), ("srs", "تكرار متباعد")], value: SettingsBind.str("review", "srs"))
                    .settingsAnchor("review")
                JNavRow(title: "أسماء ألوان التظليل", sub: markNames) { MarkNamesPage() }
                    .settingsAnchor("marks")
                // (2.6.2, his choice) each kind of «معلومة» highlighted in its own colour
                JNavRow(title: "ألوان المعلومات", sub: "كل نوع معلومة بلون في النص") { InfoColorsPage() }
                    .settingsAnchor("infoColors")
            }
        }
        .sheet(isPresented: $nbLook) { NotebookLookSheet().environment(\.look, L).environment(\.layoutDirection, Lang.direction).presentationDetents([.medium, .large]) }
    }

    /// the colours that have a name, as «معلومة · مضحك · تلميح»
    private var markNames: String {
        let l = lib.state.settings.markLabels
        let named = MarkColor.allCases.compactMap { c -> String? in
            let n = (l[c.rawValue] ?? "").trimmingCharacters(in: .whitespaces)
            return n.isEmpty ? nil : n
        }
        return named.isEmpty ? Lang.tr("سمّ كل لون بمعنى تختاره") : named.joined(separator: " · ")
    }

    private var remind: JSONObject { lib.state.settings.raw.obj("remind") }

    private var remindOn: Binding<Bool> {
        Binding(get: { remind.bool("on") }, set: { v in
            lib.change { st in
                var r = st.settings.raw.obj("remind")
                r.set("on", v)
                if r["time"] == nil { r.set("time", "21:00") }
                st.settings.raw["remind"] = .object(r)
            }
            Reminder.sync(ask: v)
        })
    }

    private var remindTime: Binding<Date> {
        Binding(get: {
            let p = remind.str("time", "21:00").split(separator: ":").compactMap { Int($0) }
            return Calendar.greg.date(bySettingHour: p.first ?? 21, minute: p.count > 1 ? p[1] : 0, second: 0, of: Date()) ?? Date()
        }, set: { d in
            let c = Calendar.greg.dateComponents([.hour, .minute], from: d)
            lib.change { st in
                var r = st.settings.raw.obj("remind")
                r.set("time", String(format: "%02d:%02d", c.hour ?? 21, c.minute ?? 0))
                st.settings.raw["remind"] = .object(r)
            }
            Reminder.sync()
        })
    }
}

/// «أسماء ألوان التظليل»: the meaning of each highlight colour (the same names the reader and the notebook show).
struct MarkNamesPage: View {
    @State private var names: [String: String] = [:]
    @State private var loaded = false
    @Environment(\.look) private var L

    var body: some View {
        SettingsPage(title: "أسماء ألوان التظليل") {
            JFormSection(note: "لكل لون معنى تختاره، مثل «معلومة» أو «مضحك»، ويظهر اسمه في القارئ وفي دفترك.") {
                ForEach(MarkColor.allCases, id: \.self) { c in
                    JCell(inset: 48) {
                        HStack(spacing: 12) {
                            Circle().fill(Color(hex: c.hex)).frame(width: 22, height: 22).accessibilityHidden(true)
                            TextField(c.plain, text: Binding(get: { names[c.rawValue] ?? "" }, set: { names[c.rawValue] = String($0.prefix(24)) }))
                                .font(JFont.body(16)).foregroundStyle(Color(L.ink))
                                .submitLabel(.done).onSubmit(save)
                        }
                    }
                }
            }
        }
        .onAppear {
            guard !loaded else { return }
            loaded = true
            names = Library.shared.state.settings.markLabels
        }
        .onDisappear(perform: save)
    }

    private func save() {
        guard loaded, names != Library.shared.state.settings.markLabels else { return }
        NovelLibrary.labelsSet(names)
    }
}

// MARK: - الروايات

struct SettingsNovelsPage: View {
    var focus: String? = nil
    @ObservedObject private var lib = Library.shared
    @Environment(\.look) private var L
    @State private var repo = false
    /// what the chapters' pictures take on the phone; nil until it is counted
    @State private var pics: Int?
    @State private var askPics = false

    var body: some View {
        SettingsPage(title: SettingsTopic.novels.title, focus: focus) {
            JFormSection(title: "الفصول الجديدة", note: "التنبيه لكل رواية من جرس صفحتها: مع كل فصل، أو لما يتجمع عدد تختاره.") {
                JToggleRow(title: "أفحص الفصول الجديدة بالخلفية",
                           sub: "iOS يحدد الوقت، مرة بالساعة بالأكثر. لو حسيت إنه ياكل بطارية طفّه، ويبقى الفحص لما تفتح جليس أو تسحب قائمة التحديثات",
                           on: Binding(get: { NewChapters.background }, set: { NewChapters.background = $0; lib.objectWillChange.send() }))
                    .settingsAnchor("bg")
                JToggleRow(title: "عدد الفصول الجديدة على أيقونة جليس",
                           on: Binding(get: { NewChapters.badge }, set: { NewChapters.badge = $0; lib.objectWillChange.send() }))
                    .settingsAnchor("badge")
            }
            JFormSection(title: "المواقع", note: "اضغط مطوّلًا على موقع لتسجيل الدخول فيه، لو كان يطلب حساب أو يتحقق إنك مو روبوت.") {
                JButtonRow(title: "مستودع المواقع", sub: "تعريفات المواقع اللي يقرأ منها جليس", chevron: true) { repo = true }
                    .settingsAnchor("repo")
            }
            JFormSection(title: "المساحة على الجوال", note: "الصور اللي يحطها المترجم داخل الفصل. لو مسحتها ترجع لحالها لما تفتح الفصل ومعك نت.") {
                JButtonRow(title: "صور الفصول", sub: (pics ?? 0) > 0 ? "اضغط عشان تمسحها" : "ما فيه صور محفوظة",
                           value: pics.map { ArchiveFormat.bytes(Double($0)) }) { if (pics ?? 0) > 0 { askPics = true } }
                    .settingsAnchor("pics")
            }
        }
        .task { pics = await Task.detached { ChapterPictures.bytes }.value }
        .confirmationDialog("تمسح صور الفصول من الجوال؟", isPresented: $askPics, titleVisibility: .visible) {
            Button("امسح", role: .destructive) { ChapterPictures.clear(); pics = 0 }
            Button("إلغاء", role: .cancel) {}
        }
        .sheet(isPresented: $repo) { SiteRepoSheet(look: L).environment(\.look, L).environment(\.layoutDirection, Lang.direction) }
    }
}

// MARK: - القراءة الصوتية

struct SettingsVoicePage: View {
    var focus: String? = nil
    var body: some View {
        SettingsPage(title: SettingsTopic.voice.title, focus: focus) {
            ReadAloudSettings()
        }
    }
}

// MARK: - السيرفر

struct SettingsServerPage: View {
    var body: some View {
        SettingsPage(title: SettingsTopic.server.title) {
            ServerSettings()
        }
    }
}

// MARK: - الخصوصية والبيانات

struct SettingsDataPage: View {
    /// set by the debug hook on the root: open the reset confirmation
    @Binding var openReset: Bool
    var focus: String? = nil
    @ObservedObject private var lib = Library.shared
    @Environment(\.look) private var L
    @State private var askReset = false
    @State private var exporting = false

    var body: some View {
        SettingsPage(title: SettingsTopic.data.title, focus: focus) {
            JFormSection(title: "القفل") {
                JToggleRow(title: "قفل جليس بـ " + AppLock.method, sub: "يتغطى أول ما تطلع منه، ويفتح بوجهك أو رمز الجوال",
                           on: Binding(get: { AppLock.shared.enabled }, set: { AppLock.shared.turnOn($0); lib.objectWillChange.send() }))
                    .settingsAnchor("lock")
                if AppLock.shared.enabled {
                    JChoiceRow(title: "يتقفل", options: [(0.0, "فورًا"), (60.0, "بعد دقيقة"), (300.0, "بعد 5 دقائق")],
                               value: Binding(get: { AppLock.shared.grace }, set: { AppLock.shared.grace = $0; lib.objectWillChange.send() }))
                }
            }

            JFormSection(title: "النسخ الاحتياطي", note: "بياناتك محفوظة في جوالك داخل التطبيق. صدّر نسخة احتياطية لتطبيق «الملفات» أول بأول، عشان لو حذفت التطبيق ترجعها. فيها مكتبتك ودفترك وصوره، ومكانك في كل رواية وسجلك، وشكل قارئك وقواعده وترجماتك. ما فيها الفصول المحمّلة، ولا مفاتيحك.") {
                JButtonRow(icon: "square.and.arrow.up", hue: .green, title: exporting ? "جاري التجهيز…" : "تصدير نسخة احتياطية", busy: exporting) { exportBackup() }
                    .disabled(exporting)
                    .settingsAnchor("backup")
                JButtonRow(icon: "arrow.clockwise.icloud", hue: .green, title: "استعادة نسخة", sub: "من ملف صدّرته من جَليس، وتحل محل بياناتك الحالية") { Flows.importBackup() }
                    .settingsAnchor("restore")
            }

            JFormSection(title: "البداية من جديد") {
                if lib.state.demo {
                    JContentRow {
                        Text("الكتب الحالية تجريبية. إذا جهزت تبدأ بكتبك، امسحها بزر «ابدأ من الصفر».")
                            .font(JFont.body(15 * 0.93)).foregroundStyle(Color(L.ink))
                            .fixedSize(horizontal: false, vertical: true)
                    }
                } else if Library.edition != "clean" {
                    JButtonRow(icon: "sparkles", hue: .amber, title: "إرجاع البيانات التجريبية") { Backup.reseed() }
                }
                JButtonRow(icon: "trash", title: "ابدأ من الصفر", sub: "تنحذف الكتب والجلسات والملاحظات، والإعدادات تبقى", danger: true) { askReset = true }
                    .settingsAnchor("reset")
            }
        }
        .sheet(isPresented: $askReset) { ResetSheet().environment(\.look, L).environment(\.layoutDirection, Lang.direction).presentationDetents([.medium]) }
        // the page may be pushed by the hook (onAppear) or already open (onChange)
        .onAppear { takeResetRequest() }
        .onChange(of: openReset) { _ in takeResetRequest() }
    }

    private func takeResetRequest() {
        guard openReset else { return }
        openReset = false
        askReset = true
    }

    private func exportBackup() {
        exporting = true
        Task {
            let r = await Backup.export()
            exporting = false
            guard let file = r else { ToastCenter.shared.show("تعذّر حفظ الملف"); return }
            Share.data(file.0, name: file.1) { done in ToastCenter.shared.show(done ? "تم حفظ النسخة" : "تم الإلغاء") }
        }
    }
}

/// «ألوان المعلومات»: the colour each kind of «معلومة» is highlighted in (yellow stays the plain highlight's and the note's).
struct InfoColorsPage: View {
    @ObservedObject private var lib = Library.shared
    @Environment(\.look) private var L

    var body: some View {
        // the frame every settings page has (its last rows sat under the tab bar)
        SettingsPage(title: "ألوان المعلومات") {
            JFormSection(note: "المعلومة اللي تحفظها من النص تنظلّل فيه بلون نوعها. الأصفر يبقى للتظليل العادي والملاحظة.") {
                ForEach(InfoType.allCases) { t in
                    JCell {
                        VStack(alignment: .leading, spacing: 10) {
                            Label(t.name, systemImage: t.symbol).font(JFont.body(15.5, .medium)).foregroundStyle(Color(L.ink))
                            HStack(spacing: 10) {
                                ForEach(MarkColor.allCases.filter { $0 != .yellow }, id: \.self) { c in
                                    let on = InfoType.color(t.rawValue) == c.rawValue
                                    Button { set(t, c) } label: {
                                        Circle().fill(Color(hex: c.hex)).frame(width: 28, height: 28)
                                            .overlay(Circle().strokeBorder(Color(L.ink), lineWidth: on ? 2.5 : 0).padding(-4))
                                            .frame(width: 36, height: 36)
                                    }
                                    .buttonStyle(.plain)
                                    .accessibilityLabel(Text(t.name + ": " + c.plain))
                                    .accessibilityAddTraits(on ? .isSelected : [])
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    private func set(_ t: InfoType, _ c: MarkColor) {
        lib.change { st in
            var o = st.settings.raw.obj("infoColors")
            o.set(t.rawValue, c.rawValue)
            st.settings.raw["infoColors"] = .object(o)
        }
        InfoType.load()
        Haptics.play("sel")
    }
}
