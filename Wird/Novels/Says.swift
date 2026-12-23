import AVFoundation
import SwiftUI

/// How a novel's names are said (2.7; he heard every voice stumble on them): each name once with its vowels, «لِينْ شَاوْ», the
/// same in every chapter and for every voice. Gemini writes them as it puts the diacritics in; he corrects one here and it
/// stays his.
struct Say: Identifiable, Equatable {
    var name: String
    var say: String
    var mine = false
    var id: String { name }
}

enum Says {
    static func list(_ novel: Int) -> [Say] {
        DB.shared.query("SELECT name, say, mine FROM says WHERE novel=? ORDER BY name", [novel]).map { Say(name: $0.str("name"), say: $0.str("say"), mine: $0.int("mine") != 0) }
    }
    /// the ones these words name (a long novel has hundreds)
    static func within(_ l: [Say], _ text: String) -> [Say] { l.filter { text.contains($0.name) } }

    /// what Gemini said of names not known yet; his own words and what is known are never replaced
    static func learn(_ novel: Int, _ l: [Say]) {
        let ok = l.filter { good($0) }
        guard novel != 0, !ok.isEmpty else { return }
        DB.shared.transaction { for s in ok { DB.shared.run("INSERT OR IGNORE INTO says(novel, name, say, mine) VALUES(?,?,?,0)", [novel, s.name, s.say]) } }
    }
    static func set(_ novel: Int, _ s: Say) {
        DB.shared.run("INSERT INTO says(novel, name, say, mine) VALUES(?,?,?,1) ON CONFLICT(novel, name) DO UPDATE SET say=excluded.say, mine=1", [novel, s.name, s.say])
    }
    static func remove(_ novel: Int, _ name: String) { DB.shared.run("DELETE FROM says WHERE novel=? AND name=?", [novel, name]) }

    /// a name of two letters or more, said with its own letters
    static func good(_ s: Say) -> Bool { plain(s.name).count >= 2 && plain(s.name) == plain(s.say) && s.say != s.name && s.name.count < 40 }

    static func plain(_ s: String) -> String { String(String.UnicodeScalarView(s.unicodeScalars.filter { !vowel($0) })).trimmingCharacters(in: .whitespaces) }
    private static func vowel(_ u: Unicode.Scalar) -> Bool { (0x064B...0x065F).contains(u.value) || u.value == 0x0670 || u.value == 0x0640 }

    /// The line with each of these names said its way, a joined و ف ب ك ل kept as it is, whole words only.
    static func apply(_ line: String, _ l: [Say]) -> String {
        var s = line
        for x in l.sorted(by: { $0.name.count > $1.name.count }) {
            let v = "[\\x{064B}-\\x{065F}\\x{0670}\\x{0640}]*"
            let letters = plain(x.name).map { $0 == " " ? "\\s+" : NSRegularExpression.escapedPattern(for: String($0)) + v }.joined()
            guard let re = try? NSRegularExpression(pattern: "(?<![\\p{L}\\p{M}])((?:[وف]\(v))?(?:[بكل]\(v))?)\(letters)(?![\\p{L}\\p{M}])") else { continue }
            s = re.stringByReplacingMatches(in: s, range: NSRange(s.startIndex..., in: s), withTemplate: "$1" + NSRegularExpression.escapedTemplate(for: x.say))
        }
        return s
    }
}

/// «نطق الأسماء»: the novel's names as they are said, each heard and corrected.
struct SaysPage: View {
    let novel: Int
    let title: String
    @Environment(\.look) private var L
    @State private var list: [Say] = []
    @State private var query = ""
    @State private var editing: Say?
    @State private var adding = false

    var body: some View {
        let q = Words.norm(query)
        let shown = list.filter { q.isEmpty || Words.norm($0.name).contains(q) }
        JSheet(title: "نطق الأسماء", subtitle: title, action: ("إضافة", { adding = true })) {
            if list.isEmpty {
                Text("كل اسم يطلع في الرواية ينكتب هنا بحركاته أول ما ينقرأ، وينطقه القارئ نفس الشي في كل الفصول. وتقدر تضيف الأسماء بنفسك.")
                    .font(JFont.body(15)).foregroundStyle(Color(L.ink2)).lineSpacing(4).fixedSize(horizontal: false, vertical: true)
            } else {
                Text("اضغط الاسم تعدّل نطقه. تعديلك يمشي على كل الفصول.").font(JFont.body(13.5)).foregroundStyle(Color(L.ink2))
                if list.count > 8 { JSearchField(prompt: "ابحث عن اسم", text: $query) }
                JGroup {
                    ForEach(shown) { s in
                        Button { editing = s } label: {
                            JCell {
                                HStack(spacing: 10) {
                                    VStack(alignment: .leading, spacing: 2) {
                                        Text(verbatim: s.say).font(JFont.body(17, .medium)).foregroundStyle(Color(L.ink))
                                        if s.mine { Text("من تعديلك").font(JFont.body(12)).foregroundStyle(Color(L.primary)) }
                                    }
                                    Spacer(minLength: 8)
                                    Image(systemName: "chevron.forward").font(.system(size: 12, weight: .semibold)).foregroundStyle(Color(L.ink2))
                                }
                                .contentShape(Rectangle())
                            }
                        }
                        .buttonStyle(JRowPress())
                    }
                }
            }
        }
        .onAppear { list = Says.list(novel) }
        .sheet(item: $editing, onDismiss: { list = Says.list(novel) }) { s in form(s) }
        .sheet(isPresented: $adding, onDismiss: { list = Says.list(novel) }) { form(Say(name: "", say: "")) }
    }

    private func form(_ s: Say) -> some View {
        SayForm(novel: novel, start: s).environment(\.look, L).environment(\.layoutDirection, Lang.direction).presentationDetents([.medium, .large])
    }
}

private struct SayForm: View {
    let novel: Int
    let start: Say
    @Environment(\.look) private var L
    @Environment(\.dismiss) private var dismiss
    @State private var say = ""
    @State private var err = ""
    @State private var trying = false
    @FocusState private var typing: Bool

    /// the vowels, put after the letter the cursor follows (the keyboard hides them under a long press)
    private static let marks: [(String, String)] = [("\u{064E}", "فتحة"), ("\u{064F}", "ضمة"), ("\u{0650}", "كسرة"), ("\u{0652}", "سكون"), ("\u{0651}", "شدة")]

    var body: some View {
        JSheet(title: start.name.isEmpty ? "اسم جديد" : start.name, action: ("حفظ", save)) {
            JLabel(text: start.name.isEmpty ? "الاسم بحركاته" : "كيف ينقال")
            TextField("مثل: لِينْ شَاوْ", text: $say).font(JFont.body(22)).focused($typing).jField().accessibilityIdentifier("say-field")
            HStack(spacing: 8) {
                ForEach(Self.marks, id: \.0) { m, name in
                    Button { say += m; Haptics.play("sel") } label: {
                        Text(verbatim: "ـ" + m).font(.system(size: 24)).foregroundStyle(Color(L.ink)).frame(maxWidth: .infinity, minHeight: 46)
                            .background(RoundedRectangle(cornerRadius: 12, style: .continuous).fill(Color(L.surface2)))
                    }
                    .buttonStyle(.plain).accessibilityLabel(name)
                }
            }
            Text("اكتب الحرف ثم حركته. السكون آخر الاسم يخليه ينقال مثل لغته.").font(JFont.body(13)).foregroundStyle(Color(L.ink2))
            if !err.isEmpty { Text(err).font(JFont.body(14)).foregroundStyle(Color(L.danger)) }
            if GeminiVoice.hasKey {
                Button { Task { await hear() } } label: { Label(trying ? "لحظة…" : "اسمعه", systemImage: "play.circle").frame(maxWidth: .infinity) }
                    .buttonStyle(JButtonStyle(look: L)).disabled(trying || say.trimmingCharacters(in: .whitespaces).isEmpty)
            }
            if !start.name.isEmpty {
                Button { Says.remove(novel, start.name); dismiss() } label: { Text("احذفه").frame(maxWidth: .infinity) }.buttonStyle(JButtonStyle(look: L, danger: true))
            }
        }
        .onAppear { say = start.say; if start.name.isEmpty { typing = true } }
    }

    private func save() {
        let v = say.trimmingCharacters(in: .whitespacesAndNewlines), name = start.name.isEmpty ? Says.plain(v) : start.name
        guard Says.plain(name).count >= 2 else { err = "اكتب الاسم."; return }
        guard Says.plain(v) == Says.plain(name) else { err = "الحروف لازم تبقى نفس حروف الاسم: \(name)"; return }
        Says.set(novel, Say(name: name, say: v, mine: true))
        Haptics.play("success")
        dismiss()
    }

    private func hear() async {
        trying = true
        defer { trying = false }
        do { SamplePlayer.player = try AVAudioPlayer(contentsOf: try await GeminiVoice.audio(say.trimmingCharacters(in: .whitespacesAndNewlines))); SamplePlayer.player?.play() }
        catch { err = error.localizedDescription }
    }
}
