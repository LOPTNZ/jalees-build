import SwiftUI

/// The fields of a form he turns on and off himself (2.7). His words: «أبغاها تكون مطوية كلها، وبعدين إذا فكيت الطوي أختار
/// وش الأشياء اللي أضيفها… بعدين أرجع الطوية بحيث الشيء اللي أبيه يكون موجود مع بقية الخيارات، والأشياء اللي ما بيها تكون
/// باقي مطوية». A field that is on stands in its place in the form, in every entry of that kind; one that is off is only a
/// name inside «خيارات أكثر». A field with something written in it always shows, so nothing written is ever hidden.
enum FormFields {
    struct Field: Identifiable { let id: String, name: String; var on = true }

    static func all(_ k: NoteKind) -> [Field] {
        switch k {
        case .char: return [
            Field(id: "alias", name: "اللقب"), Field(id: "role", name: "رئيسية أو ثانوية"), Field(id: "gender", name: "ذكر أو أنثى"), Field(id: "first", name: "أول ظهور"),
            Field(id: "org", name: "الانتماء أو المنظمة"), Field(id: "orgRole", name: "دوره أو رتبته"), Field(id: "desc", name: "الوصف"),
            Field(id: "custom", name: "حقولك"), Field(id: "rel", name: "العلاقات"), Field(id: "tags", name: "الوسوم"),
            Field(id: "importance", name: "الأهمية", on: false), Field(id: "age", name: "العمر", on: false), Field(id: "appearance", name: "الشكل", on: false),
            Field(id: "traits", name: "الصفات", on: false), Field(id: "flaws", name: "العيوب", on: false), Field(id: "death", name: "الموت", on: false)]
        case .quote: return [Field(id: "note", name: "ملاحظتك"), Field(id: "loc", name: "المكان"), Field(id: "speaker", name: "القائل"),
                             Field(id: "fav", name: "من المفضّلة"), Field(id: "spoiler", name: "فيه حرق"), Field(id: "tags", name: "الوسوم")]
        case .thought: return [Field(id: "loc", name: "المكان"), Field(id: "spoiler", name: "فيها حرق"), Field(id: "passage", name: "النص اللي ألهمك"), Field(id: "tags", name: "الوسوم")]
        case .info: return [Field(id: "type", name: "نوعها"), Field(id: "passage", name: "النص من الكتاب"), Field(id: "loc", name: "المكان"), Field(id: "tags", name: "الوسوم")]
        case .word: return [Field(id: "lang", name: "لغة الكلمة"), Field(id: "meaning", name: "المعنى"), Field(id: "ex", name: "جملة من الكتاب"), Field(id: "loc", name: "المكان"), Field(id: "tags", name: "الوسوم")]
        }
    }

    /// what he turned the other way round from how it comes, kept with the settings (and so in the backup)
    static func on(_ k: NoteKind, _ id: String, _ s: Settings) -> Bool {
        let f = all(k).first { $0.id == id }
        return s.raw.obj("fields").obj(k.rawValue).bool(id, f?.on ?? true)
    }

    @MainActor
    static func set(_ k: NoteKind, _ id: String, _ v: Bool) {
        Library.shared.change { st in
            var all = st.settings.raw.obj("fields"), mine = all.obj(k.rawValue)
            mine.set(id, v)
            all[k.rawValue] = .object(mine)
            st.settings.raw["fields"] = .object(all)
        }
    }
}

/// «خيارات أكثر» at the end of a form: closed it is one line; open it is every field's name, the ones on filled.
struct MoreFields: View {
    let kind: NoteKind
    /// fields that show because something is written in them
    let filled: (String) -> Bool
    @ObservedObject private var lib = Library.shared
    @Environment(\.look) private var L
    @State private var open = false

    var body: some View {
        VStack(alignment: .leading, spacing: 12) {
            Button { withAnimation(.easeOut(duration: 0.22)) { open.toggle() } } label: {
                HStack(spacing: 10) {
                    Image(systemName: "slider.horizontal.3").font(.system(size: 14, weight: .semibold)).foregroundStyle(Color(L.primary))
                    Text("خيارات أكثر").font(JFont.body(15.5, .medium)).foregroundStyle(Color(L.ink))
                    Spacer(minLength: 4)
                    Image(systemName: "chevron.down").font(.system(size: 12, weight: .semibold)).foregroundStyle(Color(L.ink2)).rotationEffect(.degrees(open ? 180 : 0))
                }
                .contentShape(Rectangle())
            }
            .buttonStyle(.plain)
            .accessibilityIdentifier("char-more")
            .accessibilityValue(open ? "مفتوح" : "مطوي")
            if open {
                Text("المختار يطلع لك في النموذج كل مرة، والباقي يبقى هنا.").font(JFont.body(13)).foregroundStyle(Color(L.ink2))
                Flow(spacing: 8) {
                    ForEach(FormFields.all(kind)) { f in
                        let on = FormFields.on(kind, f.id, lib.state.settings)
                        Button { withAnimation(.easeOut(duration: 0.22)) { FormFields.set(kind, f.id, !on) }; Haptics.play("sel") } label: {
                            HStack(spacing: 6) {
                                Image(systemName: on ? "checkmark" : "plus").font(.system(size: 11, weight: .bold))
                                Text(f.name).font(JFont.body(14, on ? .medium : .regular))
                            }
                            .foregroundStyle(Color(on ? L.onPrimary : L.ink))
                            .padding(.horizontal, 12).frame(height: 36)
                            .background(Capsule().fill(Color(on ? L.primary : L.bg)))
                            .overlay(Capsule().strokeBorder(Color(on ? L.primary : L.line), lineWidth: 1))
                        }
                        .buttonStyle(.plain)
                        .accessibilityAddTraits(on ? [.isSelected] : [])
                        .accessibilityIdentifier("field-" + f.id)
                    }
                }
                if FormFields.all(kind).contains(where: { !FormFields.on(kind, $0.id, lib.state.settings) && filled($0.id) }) {
                    Text("المكتوب فيه شي يبقى ظاهر حتى لو ما اخترته.").font(JFont.body(12.5)).foregroundStyle(Color(L.ink2))
                }
            }
        }
        .padding(14)
        .background(RoundedRectangle(cornerRadius: 14, style: .continuous).fill(Color(L.bg)))
        .overlay(RoundedRectangle(cornerRadius: 14, style: .continuous).strokeBorder(Color(L.line), lineWidth: 1))
    }
}
