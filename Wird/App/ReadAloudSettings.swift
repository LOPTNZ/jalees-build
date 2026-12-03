import SwiftUI
import AVFoundation

/// «القراءة الصوتية» in the settings: the Gemini key (the user's own, free from Google AI Studio, kept only on the
/// phone), which reading to use, Gemini's voice with a sample to hear, and the audio kept on the phone.
struct ReadAloudSettings: View {
    @Environment(\.look) private var L
    @State private var entries = GeminiVoice.entries
    @State private var key = ""
    @State private var newLabel = ""
    @State private var engine = GeminiVoice.engine
    @State private var voice = GeminiVoice.voice
    @State private var showKey = false
    @State private var trying = false
    @State private var cache = 0

    var body: some View {
        // three cards (design-2.5.md 4.1): who reads and with which voice, the keys, the audio kept on the phone
        VStack(alignment: .leading, spacing: JSpace.xl) {
            JFormSection(title: "القارئ",
                         note: "Gemini يقرأ الروايات بالفصحى وبإعراب صحيح وبأصوات طبيعية، أدق بكثير من أصوات الجوال. مجاني بحدّ يومي، ولما يخلص الحد يكمّل صوت الجوال بعد ما يشكّل Gemini النص.") {
                if entries.isEmpty {
                    JContentRow { JRowTitle(title: "صوت الجوال", sub: "أضف مفتاح Gemini من البطاقة اللي تحت عشان يقرأ بصوت Gemini.") }
                } else {
                    JChoiceRow(title: "القارئ", options: [(GeminiVoice.Engine.gemini, "Gemini"), (.tashkeel, "تشكيل + الجوال"), (.phone, "صوت الجوال")],
                               value: Binding(get: { engine }, set: { engine = $0; GeminiVoice.engine = $0 }))
                    if engine == .gemini { voiceRow }
                    if engine == .gemini && !GeminiVoice.speechLeft {
                        JContentRow { note("خلص حد Gemini الصوتي لليوم، ويرجع الساعة \(resetTime). لين ذاك الوقت يقرأ صوت الجوال مع تشكيل Gemini.") }
                    }
                }
            }
            .settingsAnchor("engine")

            JFormSection(title: "مفاتيح Gemini", note: "تنبيه: شروط Google تمنع التحايل على حدود الاستخدام، فاستخدم مفاتيح حساباتك ومشاريعك أنت.") {
                ForEach(Array(entries.enumerated()), id: \.element.id) { i, e in keyRow(i, e) }
                JContentRow { addKeyFields }
                if entries.isEmpty {
                    JButtonRow(icon: "key", hue: .coral, title: "افتح صفحة المفاتيح",
                               sub: "تسويه مجانًا: افتح صفحة المفاتيح بحساب Google، اضغط Create API key، انسخه والصقه هنا. يبقى في جوالك بس، وما يدخل في النسخة الاحتياطية.",
                               chevron: true) {
                        if let u = URL(string: "https://aistudio.google.com/apikey") { openURL(u) }
                    }
                }
                JContentRow {
                    DisclosureGroup(isExpanded: $aboutLimit) {
                        VStack(alignment: .leading, spacing: 10) {
                            if !entries.isEmpty {
                                note("يقرأ بالمفتاح الأول، ولما يخلص حده اليومي ينتقل للي بعده، وبعد ما يتجدد الحد (منتصف الليل بتوقيت كاليفورنيا) يرجع للأول. كل مفتاح يظهر هنا يشتغل أو خالص لليوم.")
                            }
                            note("الحد اليومي يحدده Google ويغيّره، وما ينشره بأرقام ثابتة. المبلّغ عنه للنماذج الصوتية المجانية بين 10 و100 طلب في اليوم لكل نموذج، والفصل الواحد يحتاج نحو 8 إلى 10 طلبات، يعني من فصل إلى عشرة فصول في اليوم لكل مفتاح تقريبًا. وإذا كانت المفاتيح من نفس مشروع Google تشترك في حدّ واحد.")
                        }
                        .padding(.top, 8)
                    } label: {
                        Text("كيف يشتغل الحد اليومي؟").font(JFont.body(15, .medium)).foregroundStyle(Color(L.ink))
                    }
                    .tint(Color(L.ink2))
                }
            }
            .settingsAnchor("keys")

            if cache > 0 {
                JFormSection(title: "الصوت المحفوظ") {
                    JCell {
                        HStack {
                            JRowTitle(title: "في جوالك: \(megabytes(cache))")
                            Spacer()
                            Button("امسحه") { GeminiVoice.clearCache(); cache = 0 }.buttonStyle(JButtonStyle(look: L, small: true))
                        }
                    }
                }
                .settingsAnchor("cache")
            }
        }
        .onAppear { cache = GeminiVoice.cacheSize(); entries = GeminiVoice.entries; engine = GeminiVoice.engine; voice = GeminiVoice.voice }
    }

    @Environment(\.openURL) private var openURL
    @State private var aboutLimit = false

    /// Gemini's voice: the list by men's and women's voices, and a sample to hear
    private var voiceRow: some View {
        JCell {
            HStack(spacing: 10) {
                JRowTitle(title: "صوت Gemini")
                Spacer(minLength: 6)
                Menu {
                    Picker("صوت Gemini", selection: Binding(get: { voice }, set: { voice = $0; GeminiVoice.voice = $0 })) {
                        Section("رجالية") {
                            ForEach(GeminiVoice.voices.filter { $0.male }, id: \.id) { v in Text(v.id + " · " + v.tone).tag(v.id) }
                        }
                        Section("نسائية") {
                            ForEach(GeminiVoice.voices.filter { !$0.male }, id: \.id) { v in Text(v.id + " · " + v.tone).tag(v.id) }
                        }
                    }
                } label: {
                    HStack(spacing: 6) {
                        Text(voice).font(JFont.body(15, .semibold))
                        Text(GeminiVoice.voices.first { $0.id == voice }?.tone ?? "").font(JFont.body(13)).foregroundStyle(Color(L.ink2))
                        Image(systemName: "chevron.up.chevron.down").font(.system(size: 11, weight: .semibold))
                    }
                    .foregroundStyle(Color(L.ink))
                    .padding(.horizontal, 14).frame(height: JSize.buttonSmall)
                    .background(Capsule().fill(Color(L.surface2)))
                }
                Button { trySample() } label: {
                    HStack(spacing: 6) {
                        if trying { ProgressView().controlSize(.small) } else { Image(systemName: "play.fill") }
                        Text("جرّب")
                    }
                }
                .buttonStyle(JButtonStyle(look: L, small: true)).disabled(trying)
            }
        }
    }

    /// a new key, its name, and the button that adds it
    private var addKeyFields: some View {
        VStack(alignment: .leading, spacing: 8) {
            JRowTitle(title: entries.isEmpty ? "مفتاح Gemini" : "مفتاح إضافي")
            HStack(spacing: 8) {
                Group {
                    if showKey { TextField("AIza…", text: $key) } else { SecureField("AIza…", text: $key) }
                }
                .textInputAutocapitalization(.never).autocorrectionDisabled().keyboardType(.asciiCapable)
                .multilineTextAlignment(.leading)
                .font(JFont.body(16)).foregroundStyle(Color(L.ink))
                .accessibilityLabel(entries.isEmpty ? "مفتاح Gemini" : "مفتاح إضافي")
                Button { showKey.toggle() } label: { Image(systemName: showKey ? "eye.slash" : "eye") }
                    .buttonStyle(.plain).foregroundStyle(Color(L.ink2))
                    .accessibilityLabel(showKey ? "أخفِ المفتاح" : "أظهر المفتاح")
            }
            .environment(\.layoutDirection, .leftToRight)
            .jField()
            HStack(spacing: 8) {
                TextField("اسم للمفتاح (اختياري)", text: $newLabel).jField(height: 40)
                Button { addKey() } label: { Label("أضف المفتاح", systemImage: "plus") }
                    .buttonStyle(JButtonStyle(look: L, small: true))
                    .disabled(key.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty)
            }
        }
    }
    private func reload() {
        entries = GeminiVoice.entries
        engine = GeminiVoice.engine
    }

    private func addKey() {
        if GeminiVoice.addKey(key, label: newLabel) { key = ""; newLabel = "" }
        else { ToastCenter.shared.show("هذا المفتاح مضاف من قبل") }
        reload()
    }

    /// one key: its place, name (or number), the ends of it, whether it works, and the buttons to move or remove it
    private func keyRow(_ i: Int, _ e: GeminiVoice.KeyEntry) -> some View {
        // a row of the keys' card (each key had a box of its own inside the page)
        JCell {
            HStack(alignment: .center, spacing: 10) {
                VStack(alignment: .leading, spacing: 3) {
                    Text(e.label.isEmpty ? "مفتاح \(i + 1)" : e.label).font(JFont.body(16)).foregroundStyle(Color(L.ink))
                    Text(GeminiKeyRotation.mask(e.key)).font(JFont.body(13)).foregroundStyle(Color(L.ink2))
                        .environment(\.layoutDirection, .leftToRight)
                    Text(stateText(GeminiVoice.state(of: e.id))).font(JFont.body(13)).foregroundStyle(Color(L.ink2))
                }
                Spacer(minLength: 4)
                Button { GeminiVoice.moveKey(e.id, by: -1); reload() } label: { Image(systemName: "chevron.up").frame(width: 32, height: 36) }
                    .buttonStyle(.plain).foregroundStyle(Color(L.ink2)).disabled(i == 0).opacity(i == 0 ? 0.3 : 1)
                    .accessibilityLabel("قدّمه")
                Button { GeminiVoice.moveKey(e.id, by: 1); reload() } label: { Image(systemName: "chevron.down").frame(width: 32, height: 36) }
                    .buttonStyle(.plain).foregroundStyle(Color(L.ink2)).disabled(i == entries.count - 1).opacity(i == entries.count - 1 ? 0.3 : 1)
                    .accessibilityLabel("أخّره")
                Button { GeminiVoice.removeKey(e.id); reload() } label: { Image(systemName: "trash").frame(width: 32, height: 36) }
                    .buttonStyle(.plain).foregroundStyle(Color(L.danger))
                    .accessibilityLabel("احذف المفتاح")
            }
        }
    }

    private func stateText(_ s: GeminiVoice.KeyState) -> String {
        switch s {
        case .working: return "يشتغل"
        case .rejected: return "Google رفضه، تأكد منه"
        case .out(let since, let until): return "خالص لليوم من الساعة \(clock(since))، يرجع الساعة \(clock(until))"
        }
    }

    private func clock(_ t: Double) -> String {
        let f = DateFormatter()
        f.locale = Lang.locale
        f.dateFormat = "h:mm a"
        return f.string(from: Date(timeIntervalSince1970: t))
    }

    private var resetTime: String {
        let f = DateFormatter()
        f.locale = Lang.locale
        f.dateFormat = "h:mm a"
        return f.string(from: Date(timeIntervalSince1970: GeminiVoice.nextReset()))
    }

    private func megabytes(_ n: Int) -> String {
        let mb = Double(n) / 1_000_000
        return mb < 1 ? "أقل من 1 م.ب" : "\(Int(mb.rounded())) م.ب"
    }

    private func note(_ t: String) -> some View {
        Text(t).font(JFont.body(15 * 0.86)).foregroundStyle(Color(L.ink2)).lineSpacing(4).fixedSize(horizontal: false, vertical: true)
    }

    private func trySample() {
        trying = true
        Task { @MainActor in
            do {
                let url = try await GeminiVoice.sample()
                try? AVAudioSession.sharedInstance().setCategory(.playback, mode: .spokenAudio, options: [])
                try? AVAudioSession.sharedInstance().setActive(true)
                SamplePlayer.player = try AVAudioPlayer(contentsOf: url)
                SamplePlayer.player?.play()
                cache = GeminiVoice.cacheSize()
            } catch {
                ToastCenter.shared.show(error.localizedDescription)
            }
            trying = false
        }
    }
}

/// Keeps the sample playing after the button's work is done.
@MainActor
private enum SamplePlayer {
    static var player: AVAudioPlayer?
}
