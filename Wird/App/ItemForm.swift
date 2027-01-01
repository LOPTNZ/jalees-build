import SwiftUI
import UIKit

// The notebook's form (inventory-2, 3.1): a quote (with its photo and text read from it), a thought, a word, or a
// character (with relations and fields of your own); add, edit, delete with undo.

@MainActor
final class ItemFormModel: ObservableObject {
    let kind: NoteKind
    let editing: Bool
    @Published var bookID: String
    @Published var x: JSONObject
    @Published var showPassage: Bool
    @Published var err = ""
    @Published var ocrBusy = false
    var newImgs: [String] = []
    private let oldImg: String?
    var saved = false
    private let original: Data?

    init(ref: ItemRef) {
        let k = NoteKind(rawValue: ref.kind) ?? .quote
        kind = k
        bookID = ref.book
        let b = Library.shared.state.book(ref.book)
        let item: JSONObject
        if let id = ref.item, let b = b, let found = b.raw.objs(k.listKey).first(where: { $0.str("id") == id }) {
            editing = true
            item = found
        } else {
            editing = false
            var blank = b.map { ItemFormModel.blank(k, $0, ref.fromNotebook) } ?? [:]
            for (key, v) in ref.prefill ?? [:] { blank[key] = JSONValue(any: v) }
            item = blank
        }
        var it = item
        if k == .char, editing, let b = b {
            // (2.6.2) the relations as the character's page shows them: from both sides, each of a kind
            it.set("rel", objects: Relations.of(BookCharacter(item), among: b.chars).map(\.raw))
        }
        x = it
        presetFirst = editing ? nil : item.optNum("first")
        showPassage = !item.str("passage").isEmpty
        oldImg = k == .char ? item.optStr("photo") : item.optStr("img")
        original = JSONValue.object(it).data()
    }

    /// A new entry for a book. From the notebook's own + it is not placed at the page or chapter you are on.
    static func blank(_ k: NoteKind, _ b: Book, _ fromNotebook: Bool) -> JSONObject {
        var o = NovelLibrary.blankItem(k, b)
        if fromNotebook {
            o["loc"] = .null
            if k == .char { o["first"] = .null }
        }
        return o
    }

    var book: Book? { Library.shared.state.book(bookID) }
    /// a new character's first appearance as the form began with it (the chapter it was added from, or nothing): left
    /// as it was, the search puts the chapter that first names it; typed by him, it stays his
    private(set) var presetFirst: Double?
    /// a tag still in its field
    @Published var tagTyped = ""
    var dirty: Bool { !saved && (JSONValue.object(x).data() != original || !newImgs.isEmpty || !tagTyped.isEmpty) }

    func str(_ k: String) -> Binding<String> { Binding(get: { self.x.str(k) }, set: { self.x.set(k, $0) }) }
    func bool(_ k: String) -> Binding<Bool> { Binding(get: { self.x.bool(k) }, set: { self.x.set(k, $0) }) }
    func num(_ k: String) -> Binding<Double?> { Binding(get: { self.x.optNum(k) }, set: { self.x.set(k, optional: $0) }) }
    /// the entry's tags (دفتري 2.4): the owner's own collections
    var tags: Binding<[String]> { Binding(get: { self.x.strs("tags") }, set: { self.x.set("tags", $0) }) }

    func discard() {
        guard !saved else { return }
        for id in newImgs { Library.shared.deleteImage(id) }
        newImgs = []
    }

    // MARK: pictures

    func setPicture(_ img: UIImage) {
        guard let id = Library.shared.putImage(img, prefix: kind == .quote ? "q" : "i") else { return }
        newImgs.append(id)
        if kind == .char { x.set("photo", id) } else { x.set("img", id) }
    }

    func clearPicture() { if kind == .char { x["photo"] = .null } else { x["img"] = .null } }

    /// The words in a photographed page, added to the quote.
    func read(_ img: UIImage) {
        guard let d = img.jpegData(compressionQuality: 0.9) else { return }
        ocrBusy = true
        OCR.run(["url": "data:image/jpeg;base64," + d.base64EncodedString()]) { [weak self] r in
            guard let self = self else { return }
            self.ocrBusy = false
            let t = ((r["text"] as? String) ?? "").trimmingCharacters(in: .whitespacesAndNewlines)
            guard !t.isEmpty else { self.err = "ما لقيت نص في الصورة."; return }
            if (r["arabic"] as? Bool) == false && t.range(of: #"[؀-ۿ]"#, options: .regularExpression) == nil {
                ToastCenter.shared.show("قرأت النص غير العربي فقط، جهازك يحتاج تحديث iOS للعربي")
            }
            let cur = self.x.str("text")
            self.x.set("text", cur.isEmpty ? t : cur + "\n" + t)
        }
    }

    // MARK: saving (itemSave)

    func save() -> Bool {
        guard let b = book else { err = "اختر الكتاب."; return false }
        switch kind {
        case .quote, .thought, .info:
            x.set("text", x.str("text").trimmingCharacters(in: .whitespacesAndNewlines))
            if x.str("text").isEmpty && !(kind == .quote && x.optStr("img") != nil) {
                err = kind == .quote ? "اكتب الاقتباس أو صوّره." : (kind == .info ? "اكتب المعلومة." : "اكتب الفكرة.")
                return false
            }
            if kind == .quote {
                if x.optStr("img")?.isEmpty ?? true { x["img"] = nil }
                if x.str("speakerId") != "__o" { x.set("speakerName", "") }
            }
            if kind == .thought && !showPassage { x.set("passage", "") }
        case .word:
            x.set("word", x.str("word").trimmingCharacters(in: .whitespacesAndNewlines))
            if x.str("word").isEmpty { err = "اكتب الكلمة."; return false }
            if x.str("lang") == "ar" { x.set("tr", "") }
        case .char:
            x.set("name", x.str("name").trimmingCharacters(in: .whitespacesAndNewlines))
            if x.str("name").isEmpty { err = "اكتب اسم الشخصية."; return false }
            x.set("rel", objects: x.objs("rel").filter { !$0.str("to").isEmpty && (RelKind(rawValue: $0.str("type")) != nil || !$0.str("label").trimmingCharacters(in: .whitespaces).isEmpty) })
            x.set("custom", objects: x.objs("custom").filter { !$0.str("k").trimmingCharacters(in: .whitespaces).isEmpty || !$0.str("v").trimmingCharacters(in: .whitespaces).isEmpty })
        }
        if !tagTyped.isEmpty { x.set("tags", TagField.with(tagTyped, x.strs("tags"))); tagTyped = "" }
        if x["tags"] != nil {
            var clean: [String] = []
            for t in x.strs("tags") {
                let s = t.trimmingCharacters(in: .whitespacesAndNewlines)
                if !s.isEmpty && !clean.contains(s) { clean.append(s) }
            }
            x.set("tags", clean)
        }
        let newPic = kind == .char ? x.optStr("photo") : x.optStr("img")
        if let o = oldImg, o != newPic { Library.shared.deleteImage(o) }
        // pictures added in this form and then cleared or replaced before saving (only the saved one stays)
        for id in newImgs where id != newPic { Library.shared.deleteImage(id) }
        newImgs = newImgs.filter { $0 == newPic }
        let item = x, k = kind
        let firstWas = x.optNum("first")
        defer {
            NotificationCenter.default.post(name: .noteSaved, object: nil,
                                            userInfo: ["book": b.id, "kind": k.rawValue, "id": item.str("id"), "name": item.str("name"), "alias": item.str("alias"), "type": item.str("type"),
                                                       "first": firstWas ?? -1, "new": !editing])
        }
        Library.shared.changeBook(b.id) { bb in
            var list = bb.raw.objs(k.listKey)
            if let i = list.firstIndex(where: { $0.str("id") == item.str("id") }) { list[i] = item } else { list.append(item) }
            if k == .char {
                // a relation goes both ways, each side in its own words: «أمه» here is «ابنها» there (2.6.2)
                Relations.mirror(&list, a: item)
            }
            bb.raw.set(k.listKey, objects: list)
        }
        saved = true
        Achievements.check()
        ToastCenter.shared.show("تم الحفظ")
        // a new character in a novel or e-book: its first appearance is the chapter that first names it. Saved with the
        // chapter it was added from, then found and put right a moment later; the message says so where he is (2.6, his
        // note: from the reader the message went behind it, so the change happened unseen). One search: the reader no
        // longer runs its own. A first appearance he typed himself stays.
        if k == .char && !editing && b.isNovel && firstWas == presetFirst {
            let was = firstWas
            let names = [item.str("name"), item.str("alias")]
            Task { @MainActor in
                guard let n = b.novel else { return }
                guard let f = await Novels.shared.firstMention(n.novelID, names: names) else {
                    // not named anywhere Jalees can read: say why, rather than leave the chapter it was added in unexplained
                    if let w = was { Novels.shared.noMentionNote(n.novelID, name: item.str("name"), at: Int(w), book: b.id) }
                    return
                }
                guard was.map({ Double(f.num) != $0 }) ?? true else { return }
                if NovelLibrary.charFirst(b.id, item.str("id"), f.num, was: was.map { Int($0) }) {
                    Novels.announce("أول ذكر لـ«\(item.str("name"))»: الفصل \(f.num)" + Novels.mentionSource(f), book: b.id)
                }
            }
        }
        return true
    }

    /// itemDel: a character also leaves the others' relations, and its quotes keep its name as «another person».
    /// A new word from the reader: its meaning and translation looked up, as the reader's own sheet did.
    func lookupMeaning() async {
        guard kind == .word, !editing, x.str("meaning").isEmpty else { return }
        let w = x.str("word").trimmingCharacters(in: .whitespacesAndNewlines)
        guard !w.isEmpty else { return }
        let r = await WordLookup.find(w)
        if x.str("meaning").isEmpty { x.set("meaning", r.meaning) }
        if x.str("tr").isEmpty { x.set("tr", r.translation) }
    }

    func delete() {
        guard let b = book else { return }
        NoteItems.delete(b.id, kind, x.str("id"))
        saved = true
    }
}

struct ItemForm: View {
    let ref: ItemRef
    @StateObject private var m: ItemFormModel
    @Environment(\.dismiss) private var dismiss
    @Environment(\.look) private var L
    @State private var askLeave = false
    @State private var askDelete = false
    @State private var photo: PhotoTarget?
    /// the crop to open once the picture's sheet has closed
    @State private var nextCrop: CropRequest?
    @State private var crop: CropRequest?
    @State private var ocrSource: PhotoTarget?
    /// (the fields he turned on or off redraw the form)
    @ObservedObject private var lib = Library.shared

    init(ref: ItemRef) {
        self.ref = ref
        _m = StateObject(wrappedValue: ItemFormModel(ref: ref))
    }

    var body: some View {
        NavigationStack {
            ScrollViewReader { proxy in ScrollView {
                VStack(alignment: .leading, spacing: 16) {
                    bookRow
                    switch m.kind {
                    case .quote: quote
                    case .thought: thought
                    case .info: info
                    case .word: word
                    case .char: character
                    }
                    // tags: the owner's own collections in دفتري (حبكة، فلسفة، للمراجعة…)
                    if has("tags") {
                        JLabel(text: "الوسوم (اختياري)")
                        TagField(tags: m.tags, typed: $m.tagTyped, suggestions: NotebookStore.shared.ix.tags)
                    }
                    MoreFields(kind: m.kind, filled: filled)
                    if !m.err.isEmpty { Text(m.err).font(JFont.body(14)).foregroundStyle(Color(L.danger)) }
                    Button { afterEditing { if m.save() { dismiss() } else { refused += 1; Haptics.play("warn") } } } label: { Text("حفظ").frame(maxWidth: .infinity) }.buttonStyle(JButtonStyle(look: L, primary: true))
                    if m.editing {
                        if !ref.inReader, let nv = m.x["nv"]?.object, let b = m.book, let n = b.novel {
                            Button { dismiss(); NovelBridge.openReader(novel: n.novelID, book: b.id, index: nil, chapter: nv.int("ch"), paragraph: nv.int("p")) } label: {
                                Label("افتح مكانه في القارئ", systemImage: "book").frame(maxWidth: .infinity)
                            }
                            .buttonStyle(JButtonStyle(look: L))
                        }
                        Button { askDelete = true } label: {
                            Label("حذف " + m.kind.this, systemImage: "trash")
                                .frame(maxWidth: .infinity).foregroundStyle(Color(L.danger))
                        }
                        .buttonStyle(JButtonStyle(look: L))
                    }
                }
                .padding(18)
                .id("top")
            }
            // (every kind's own words are its first field)
            .onChange(of: refused) { _ in
                ToastCenter.shared.show(m.err)
                withAnimation { proxy.scrollTo("top", anchor: .top) }
            } }
            .scrollDismissesKeyboard(.interactively)
            .background(Color(L.surface).ignoresSafeArea())
            .navigationTitle((m.editing ? "تعديل " : "إضافة ") + m.kind.name)
            .navigationBarTitleDisplayMode(.inline)
            // a solid bar: the system's glass let the form's words show through it as they scrolled under it (QA #17, #43)
            .toolbarBackground(Color(L.surface), for: .navigationBar)
            .toolbarBackground(.visible, for: .navigationBar)
            .toolbar {
                ToolbarItem(placement: .cancellationAction) { Button { close() } label: { Image(systemName: "xmark") }.accessibilityLabel("إغلاق") }
                ToolbarItem(placement: .confirmationAction) { Button { afterEditing { if m.save() { dismiss() } else { refused += 1; Haptics.play("warn") } } } label: { Image(systemName: "checkmark") }.accessibilityLabel("حفظ") }
            }
        }
        .tint(Color(L.primary))
        .interactiveDismissDisabled(m.dirty)
        .confirmationDialog(m.editing ? "تترك التعديلات؟" : "تترك الإضافة؟", isPresented: $askLeave, titleVisibility: .visible) {
            Button("اطلع بدون حفظ", role: .destructive) { m.discard(); dismiss() }
            Button("أكمل", role: .cancel) {}
        }
        .confirmationDialog("حذف؟", isPresented: $askDelete) {
            Button("حذف", role: .destructive) { m.delete(); dismiss() }
            Button("إلغاء", role: .cancel) {}
        }
        // the crop opens once the sheet has gone (a timer could ask for it while the sheets were still closing, and it
        // was lost: a picture from the web closes two sheets)
        .sheet(item: $photo, onDismiss: { if let c = nextCrop { nextCrop = nil; crop = c } }) { t in
            ImageSource(target: t) { img in
                if let i = img { nextCrop = CropRequest(image: i, kind: t.kind) }
                photo = nil
            }
        }
        .fullScreenCover(item: $crop) { r in
            CropView(request: r) { img in
                crop = nil
                guard let i = img else { return }
                // a photographed page: keep it as a picture, or read its words
                if r.kind == "ocr" { pendingOCR = i } else { m.setPicture(i) }
            }
        }
        .sheet(item: $ocrSource, onDismiss: { if let c = nextCrop { nextCrop = nil; crop = c } }) { t in
            ImageSource(target: t) { img in
                if let i = img { nextCrop = CropRequest(image: i, kind: "ocr") }
                ocrSource = nil
            }
        }
        .confirmationDialog("الصورة", isPresented: Binding(get: { pendingOCR != nil && crop == nil }, set: { if !$0 { pendingOCR = nil } })) {
            Button("استخراج النص") { if let i = pendingOCR { m.read(i) }; pendingOCR = nil }
            Button("حفظ كصورة") { if let i = pendingOCR { m.setPicture(i) }; pendingOCR = nil }
            Button("إلغاء", role: .cancel) { pendingOCR = nil }
        }
        .onDisappear { if !m.saved { m.discard() } }
        .onAppear { if ref.photo && !m.editing { DispatchQueue.main.asyncAfter(deadline: .now() + 0.5) { ocrSource = PhotoTarget(kind: "ocr") } } }
        .task { await m.lookupMeaning() }
    }

    @State private var pendingOCR: UIImage?
    /// a save that was refused: how many times
    @State private var refused = 0

    private func close() { if m.dirty { askLeave = true; Haptics.play("warn") } else { m.discard(); dismiss() } }

    // MARK: the book and the place

    @ViewBuilder private var bookRow: some View {
        if ref.pick {
            Menu {
                ForEach(Library.shared.state.books) { b in Button(b.title) { m.bookID = b.id; m.x = ItemFormModel.blank(m.kind, b, ref.fromNotebook).merging(m.x.filter { ["text", "word", "name", "passage"].contains($0.key) }) { $1 } } }
            } label: {
                HStack { Text(m.book?.title ?? "اختر كتابًا").font(JFont.body(15.5, .medium)); Spacer(); Image(systemName: "chevron.down") }
                    .foregroundStyle(Color(L.ink)).padding(.horizontal, 12).frame(height: 46)
                    .background(RoundedRectangle(cornerRadius: 12, style: .continuous).fill(Color(L.bg)))
            }
            .accessibilityIdentifier("pickBook")
        } else if let b = m.book {
            Text(verbatim: b.title).font(JFont.body(14.5, .medium)).foregroundStyle(Color(L.ink2))
        }
    }

    /// whether a field stands in the form: he turned it on, or something is written in it
    private func has(_ id: String) -> Bool { FormFields.on(m.kind, id, lib.state.settings) || filled(id) }

    private func filled(_ id: String) -> Bool {
        switch id {
        case "tags": return !m.x.strs("tags").isEmpty || !m.tagTyped.isEmpty
        case "custom", "rel": return !m.x.objs(id).isEmpty
        case "loc", "first": return m.editing && m.x.optNum(id) != nil
        case "fav", "spoiler": return m.x.bool(id)
        case "speaker": return !m.x.str("speakerId").isEmpty
        case "lang": return m.editing && m.x.str("lang") != "ar"
        case "type": return m.editing && !m.x.str("type").isEmpty
        default: return !m.x.str(id).trimmingCharacters(in: .whitespacesAndNewlines).isEmpty
        }
    }

    @ViewBuilder private func location(_ label: String, key: String = "loc", volKey: String = "vol") -> some View {
        if let b = m.book {
            if b.series {
                Picker("المجلد", selection: Binding(get: { m.x.int(volKey) }, set: { m.x.set(volKey, $0) })) {
                    ForEach(b.volumes.indices, id: \.self) { i in Text("المجلد \(i + 1)" + (b.volumes[i].title.isEmpty ? "" : " · " + b.volumes[i].title)).tag(i) }
                }
                .pickerStyle(.menu)
            }
            // (in English the unit's own word is written small: «page»)
            JLabel(text: Lang.english ? label.tr.prefix(1).uppercased() + label.tr.dropFirst() : label)
            if b.unit.time {
                DurationField(minutes: Binding(get: { m.x.num(key) }, set: { m.x.set(key, $0) }))
            } else {
                NumberBox(value: m.num(key), id: key)
            }
        }
    }

    // MARK: kinds

    @ViewBuilder private var quote: some View {
        if let img = m.x.optStr("img"), let i = Library.shared.image(img) {
            Image(uiImage: i).resizable().scaledToFit().frame(maxHeight: 440).clipShape(RoundedRectangle(cornerRadius: 12, style: .continuous))
            HStack(spacing: 8) {
                Button("صورة ثانية") { ocrSource = PhotoTarget(kind: "ocr") }.buttonStyle(JButtonStyle(look: L, small: true))
                if !m.ocrBusy { Button("استخرج نصها") { m.read(i) }.buttonStyle(JButtonStyle(look: L, small: true)) }
                Button("إزالة الصورة") { m.clearPicture() }.buttonStyle(JButtonStyle(look: L, small: true)).foregroundStyle(Color(L.danger))
            }
        }
        JLabel(text: m.x.optStr("img") != nil ? "نص الاقتباس (اختياري)" : "الاقتباس *")
        editor(m.str("text"), quoteFont: true, placeholder: m.x.optStr("img") != nil ? "اكتب نصه أو تعليقًا عليه" : "")
        if m.x.optStr("img") == nil {
            Button { ocrSource = PhotoTarget(kind: "ocr") } label: { Label(m.ocrBusy ? "أقرأ الصورة…" : "صوّر الاقتباس", systemImage: "camera") }
                .buttonStyle(JButtonStyle(look: L, small: true)).disabled(m.ocrBusy)
            Text("صوّر الصفحة وحدد الجزء اللي يعجبك، وبعدها اختر: تحفظه صورة أو أستخرج نصه.").font(JFont.body(12.5)).foregroundStyle(Color(L.ink2))
        }
        // your words on it: the same note a highlight has in the reader (one taken from a highlight brings its note)
        if has("note") {
            JLabel(text: "ملاحظتك (اختياري)")
            editor(m.str("note"), quoteFont: false, placeholder: "", height: 60)
        }
        if has("loc") { location(m.book?.unit.name ?? "الصفحة") }
        if let b = m.book, has("speaker") {
            Picker("القائل", selection: m.str("speakerId")) {
                Text("بدون قائل").tag("")
                ForEach(b.chars) { c in Text(c.name).tag(c.id) }
                Text("شخص آخر").tag("__o")
            }
            .pickerStyle(.menu)
            if m.x.str("speakerId") == "__o" { JLabel(text: "اسم القائل"); box(m.str("speakerName")) }
        }
        if has("fav") { JSwitchRow(title: "من المفضّلة", on: m.bool("fav")) }
        if has("spoiler") { JSwitchRow(title: "فيه حرق", sub: "يتغطى في دفتري وصفحة الكتاب لين تضغط عليه", on: m.bool("spoiler")) }
        if m.editing {
            Button {
                let b = m.bookID, q = m.x.str("id")
                dismiss()
                // after this form has gone (it may be the notebook's own sheet): Present waits for it
                Flows.quoteCard(b, quote: q)
            } label: { Label("بطاقة الاقتباس", systemImage: "photo") }
            .buttonStyle(JButtonStyle(look: L, small: true))
        }
    }

    @ViewBuilder private var thought: some View {
        JLabel(text: "الفكرة *")
        editor(m.str("text"), quoteFont: false, placeholder: "")
        if has("loc") { location(m.book?.unit == .page ? "الصفحة التي ألهمتك" : "الفصل الذي ألهمك") }
        if has("spoiler") { JSwitchRow(title: "فيها حرق", sub: "تتغطى في دفتري وصفحة الكتاب لين تضغط عليها", on: m.bool("spoiler")) }
        if has("passage") {
            JSwitchRow(title: "أضف النص اللي ألهمك (اختياري)", on: $m.showPassage)
            if m.showPassage { JLabel(text: "النص"); editor(m.str("passage"), quoteFont: true, placeholder: "") }
        }
    }

    /// «معلومة» (2.6.2): what kind it is, the information in his words, the text it came from
    @ViewBuilder private var info: some View {
        if has("type") {
            JLabel(text: "نوعها")
            Flow(spacing: 8) {
                ForEach(InfoType.allCases) { t in
                    let on = (InfoType(rawValue: m.x.str("type")) ?? .general) == t
                    Button { m.x.set("type", t.rawValue); Haptics.play("sel") } label: {
                        HStack(spacing: 6) {
                            Circle().fill(Color(hex: MarkColor(rawValue: InfoType.color(t.rawValue))?.hex ?? "#a7a7a7")).frame(width: 9, height: 9)
                            Text(t.name).font(JFont.body(14, on ? .semibold : .regular))
                        }
                        .foregroundStyle(Color(on ? L.onPrimary : L.ink))
                        .padding(.horizontal, 12).frame(height: 36)
                        .background(Capsule().fill(Color(on ? L.primary : L.surface)))
                        .overlay(Capsule().strokeBorder(Color(on ? L.primary : L.line), lineWidth: 1))
                    }
                    .buttonStyle(.plain)
                    .accessibilityAddTraits(on ? .isSelected : [])
            }
        }
        }
        JLabel(text: "المعلومة *")
        editor(m.str("text"), quoteFont: false, placeholder: "", height: 90)
        if has("passage") {
            JLabel(text: "النص من الكتاب (اختياري)")
            editor(m.str("passage"), quoteFont: true, placeholder: "", height: 70)
        }
        if has("loc") { location(m.book?.unit.name ?? "الصفحة") }
    }

    @ViewBuilder private var word: some View {
        JLabel(text: "الكلمة *")
        box(m.str("word"))
        if has("lang") {
            HStack {
                Text("لغة الكلمة").font(JFont.body(15))
                Spacer()
                Picker("لغة الكلمة", selection: m.str("lang")) { ForEach(Words.langs, id: \.0) { Text($0.1).tag($0.0) } }.pickerStyle(.menu)
            }
        }
        if m.x.str("lang") != "ar" { JLabel(text: "الترجمة"); box(m.str("tr")) }
        if has("meaning") { JLabel(text: "المعنى"); editor(m.str("meaning"), quoteFont: false, placeholder: "", height: 70) }
        if has("ex") { JLabel(text: "جملة من الكتاب (اختياري)"); editor(m.str("ex"), quoteFont: true, placeholder: "", height: 70) }
        if has("loc") { location(m.book?.unit.name ?? "الصفحة") }
    }

    @ViewBuilder private var character: some View {
        // who it is: the face, the name and title beside it
        HStack(alignment: .top, spacing: 14) {
            Button { photo = PhotoTarget(kind: "photo", query: [m.x.str("name"), m.book?.title ?? ""].filter { !$0.isEmpty }.joined(separator: " ")) } label: {
                Avatar(name: m.x.str("name"), photo: m.x.optStr("photo"), size: 76)
                    .overlay(alignment: .bottomTrailing) {
                        Image(systemName: "camera.fill").font(.system(size: 11, weight: .semibold)).foregroundStyle(Color(L.onPrimary))
                            .frame(width: 26, height: 26).background(Circle().fill(Color(L.primary)))
                            .overlay(Circle().strokeBorder(Color(L.bg), lineWidth: 2))
                    }
            }
            .buttonStyle(.plain)
            .accessibilityLabel(m.x.optStr("photo") == nil ? "أضف صورة" : "غيّر الصورة")
            VStack(alignment: .leading, spacing: 6) {
                JLabel(text: "الاسم *"); box(m.str("name"))
                if has("alias") { JLabel(text: "اللقب"); box(m.str("alias"), placeholder: "اسمه الثاني أو لقبه") }
            }
        }
        if let p = m.x.optStr("photo"), let i = Library.shared.image(p) {
            HStack(spacing: 8) {
                Button("تعديل مكان الوجه") { crop = CropRequest(image: i, kind: "photo") }.buttonStyle(JButtonStyle(look: L, small: true))
                Button("إزالة الصورة") { m.clearPicture() }.buttonStyle(JButtonStyle(look: L, small: true)).foregroundStyle(Color(L.danger))
            }
        }
        if has("role") { JSeg(options: [("main", "رئيسية"), ("secondary", "ثانوية"), ("", "غير محدد")], value: m.str("role")) }
        if has("importance") { JLabel(text: "الأهمية"); box(m.str("importance"), placeholder: "البطل، الخصم، شخصية جانبية…") }
        if has("gender") { JSeg(options: [("m", "ذكر"), ("f", "أنثى"), ("", "غير محدد")], value: m.str("gender")) }
        if has("age") { JLabel(text: "العمر"); box(m.str("age")) }
        if has("first") {
            location("أول ظهور (" + (m.book?.unit.name ?? "الفصل") + ")", key: "first", volKey: "firstVol")
            if let b = m.book, b.isNovel, let n = b.novel {
                FirstMentionFinder(novel: n.novelID, names: [m.x.str("name"), m.x.str("alias")]) { m.x.set("first", optional: Double($0)) }
            }
        }
        // where it belongs (his note, 2.6.2: «الانتماء أو المنظمة، ودور الشخصية أو رتبتها في المكان اللي ينتمي له»)
        if has("org") { JLabel(text: "الانتماء أو المنظمة"); box(m.str("org"), placeholder: "طائفة، عشيرة، مدرسة، دولة…") }
        if has("orgRole") { JLabel(text: "دوره أو رتبته فيها"); box(m.str("orgRole"), placeholder: "شيخ، تلميذ، قائد…") }
        if has("desc") { JLabel(text: "الوصف"); editor(m.str("desc"), quoteFont: false, placeholder: "", height: 70) }
        if has("appearance") { JLabel(text: "الشكل"); editor(m.str("appearance"), quoteFont: false, placeholder: "", height: 60) }
        if has("traits") { JLabel(text: "الصفات"); editor(m.str("traits"), quoteFont: false, placeholder: "", height: 60) }
        if has("flaws") { JLabel(text: "العيوب"); editor(m.str("flaws"), quoteFont: false, placeholder: "", height: 60) }
        if has("death") {
            JLabel(text: "الموت"); box(m.str("death"), placeholder: "متى وكيف، إن وُجد")
            if Library.shared.state.settings.raw.bool("spoilers", true) {
                Text("الموت يظهر مغطّى حتى تضغط عليه، عشان ما تنحرق عليك الأحداث.").font(JFont.body(12)).foregroundStyle(Color(L.ink2))
            }
        }
        if has("custom") { custom }
        if has("rel") { relations }
        Text("كل الحقول اختيارية ما عدا الاسم، والفاضي ما يطلع في صفحتها.").font(JFont.body(12.5)).foregroundStyle(Color(L.ink2))
    }

    // MARK: relations, each of a kind (2.6.2)

    @ViewBuilder private var relations: some View {
        Text("العلاقات").font(JFont.display(17, .semibold))
        let others = (m.book?.chars ?? []).filter { $0.id != m.x.str("id") }
        if others.isEmpty {
            Text("أضف شخصيات ثانية لهذا الكتاب عشان تربطها ببعض.").font(JFont.body(13)).foregroundStyle(Color(L.ink2))
        } else {
            Text("اختر الشخصية ووش تكون له، وتنضاف عند الطرف الثاني لحالها: لو هي أمه، يطلع ابنها عندها.")
                .font(JFont.body(12.5)).foregroundStyle(Color(L.ink2)).fixedSize(horizontal: false, vertical: true)
            ForEach(m.x.objs("rel").indices, id: \.self) { i in relationRow(i, others) }
            Button { var r = m.x.objs("rel"); r.append(["to": .string(""), "type": .string("")]); m.x.set("rel", objects: r) } label: { Label("علاقة", systemImage: "plus") }
                .buttonStyle(JButtonStyle(look: L, small: true))
                .accessibilityIdentifier("char-add-rel")
        }
    }

    private func relationRow(_ i: Int, _ others: [BookCharacter]) -> some View {
        let r = m.x.objs("rel")[safe: i] ?? [:]
        let who = others.first { $0.id == r.str("to") }
        let kind = RelKind(rawValue: r.str("type"))
        let kindsByGroup = Dictionary(grouping: RelKind.allCases, by: { $0.group.0 }).sorted { $0.key < $1.key }
        return VStack(alignment: .leading, spacing: 8) {
            HStack(spacing: 8) {
                Menu {
                    ForEach(others) { c in Button(c.name) { setRel(i, "to", c.id) } }
                } label: {
                    HStack(spacing: 8) {
                        if let w = who { Avatar(name: w.name, photo: w.photo, size: 28) }
                        Text(who?.name ?? "اختر الشخصية").font(JFont.body(15, who == nil ? .regular : .semibold))
                            .foregroundStyle(Color(who == nil ? L.ink2 : L.ink)).lineLimit(1)
                    }
                }
                Spacer(minLength: 6)
                Menu {
                    ForEach(kindsByGroup, id: \.key) { g in
                        Section(g.value.first?.group.1 ?? "") {
                            ForEach(g.value) { k in Button(k.choice) { setRel(i, "type", k.rawValue) } }
                        }
                    }
                } label: {
                    HStack(spacing: 4) {
                        Text(kind.map { $0 == .other ? "علاقة أخرى" : $0.word(female: Relations.female(who, hint: nil)) } ?? "وش تكون له؟")
                            .font(JFont.body(15, .medium)).foregroundStyle(Color(kind == nil ? L.ink2 : L.primary))
                        Image(systemName: "chevron.up.chevron.down").font(.system(size: 11, weight: .semibold)).foregroundStyle(Color(L.ink2))
                    }
                }
                .accessibilityIdentifier("char-rel-kind-\(i)")
                Button { var rl = m.x.objs("rel"); if rl.indices.contains(i) { rl.remove(at: i) }; m.x.set("rel", objects: rl) } label: {
                    Image(systemName: "xmark").font(.system(size: 12, weight: .semibold)).foregroundStyle(Color(L.ink2)).frame(width: 30, height: 30)
                }
                .buttonStyle(.plain)
                .accessibilityLabel("احذف العلاقة")
            }
            if kind == .other {
                TextField("وش تكون له؟ مثل: خطيبته، رفيق السلاح", text: Binding(get: { m.x.objs("rel")[safe: i]?.str("label") ?? "" }, set: { v in setRel(i, "label", v) }))
                    .font(JFont.body(15)).padding(.horizontal, 10).frame(height: 40).background(RoundedRectangle(cornerRadius: 10).fill(Color(L.surface)))
            }
        }
        .padding(10)
        .background(RoundedRectangle(cornerRadius: 12, style: .continuous).fill(Color(L.bg)))
        .overlay(RoundedRectangle(cornerRadius: 12, style: .continuous).strokeBorder(Color(L.line), lineWidth: 1))
    }

    private func setRel(_ i: Int, _ k: String, _ v: String) {
        var r = m.x.objs("rel")
        guard r.indices.contains(i) else { return }
        r[i].set(k, v)
        m.x.set("rel", objects: r)
    }

    // MARK: his own fields, under his own headings (2.6.2: he wrote «التحصيلات: ———» to make a heading)

    @ViewBuilder private var custom: some View {
        Text("حقولك").font(JFont.display(17, .semibold))
        Text("حقول تضيفها بنفسك (مثل المسار والرتبة)، وتقدر تجمعها تحت عناوين.").font(JFont.body(12.5)).foregroundStyle(Color(L.ink2))
        let list = m.x.objs("custom")
        ForEach(list.indices, id: \.self) { i in customRow(i, count: list.count) }
        HStack(spacing: 8) {
            Button { var c = m.x.objs("custom"); c.append(["k": .string(""), "v": .string("")]); m.x.set("custom", objects: c) } label: { Label("حقل", systemImage: "plus") }
                .buttonStyle(JButtonStyle(look: L, small: true))
            Button { var c = m.x.objs("custom"); c.append(["k": .string(""), "v": .string(""), "h": .bool(true)]); m.x.set("custom", objects: c) } label: { Label("عنوان", systemImage: "text.justify.leading") }
                .buttonStyle(JButtonStyle(look: L, small: true))
        }
    }

    private func isHeading(_ o: JSONObject) -> Bool {
        let v = o.str("v").trimmingCharacters(in: .whitespacesAndNewlines)
        return o.bool("h") || (!o.str("k").isEmpty && !v.isEmpty && v.allSatisfy { "—–-_ـ.·=~ ".contains($0) })
    }

    private func customRow(_ i: Int, count: Int) -> some View {
        let o = m.x.objs("custom")[safe: i] ?? [:]
        let head = isHeading(o)
        return HStack(spacing: 8) {
            if head {
                Image(systemName: "text.justify.leading").font(.system(size: 13, weight: .semibold)).foregroundStyle(Color(L.primary))
                TextField("عنوان القسم، مثل التحصيلات", text: Binding(get: { m.x.objs("custom")[safe: i]?.str("k") ?? "" }, set: { v in setCustom(i, "k", v) }))
                    .font(JFont.body(15, .semibold)).padding(.horizontal, 10).frame(height: 42).background(RoundedRectangle(cornerRadius: 10).fill(Color(L.bg)))
            } else {
                TextField("الحقل، مثل المسار", text: Binding(get: { m.x.objs("custom")[safe: i]?.str("k") ?? "" }, set: { v in setCustom(i, "k", v) }))
                    .font(JFont.body(15)).padding(.horizontal, 10).frame(height: 42).background(RoundedRectangle(cornerRadius: 10).fill(Color(L.bg)))
                TextField("القيمة", text: Binding(get: { m.x.objs("custom")[safe: i]?.str("v") ?? "" }, set: { v in setCustom(i, "v", v) }))
                    .font(JFont.body(15)).padding(.horizontal, 10).frame(height: 42).background(RoundedRectangle(cornerRadius: 10).fill(Color(L.bg)))
            }
            Menu {
                if i > 0 { Button { moveCustom(i, -1) } label: { Label("انقله فوق", systemImage: "arrow.up") } }
                if i < count - 1 { Button { moveCustom(i, 1) } label: { Label("انقله تحت", systemImage: "arrow.down") } }
                Button(role: .destructive) { var c = m.x.objs("custom"); if c.indices.contains(i) { c.remove(at: i) }; m.x.set("custom", objects: c) } label: { Label("احذف", systemImage: "trash") }
            } label: {
                Image(systemName: "ellipsis").font(.system(size: 14, weight: .semibold)).foregroundStyle(Color(L.ink2)).frame(width: 32, height: 42)
            }
            .accessibilityLabel("خيارات الحقل")
        }
        .padding(.top, head && i > 0 ? 8 : 0)
    }

    private func moveCustom(_ i: Int, _ d: Int) {
        var c = m.x.objs("custom")
        let j = i + d
        guard c.indices.contains(i), c.indices.contains(j) else { return }
        c.swapAt(i, j)
        withAnimation(.easeOut(duration: 0.15)) { m.x.set("custom", objects: c) }
    }

    private func setCustom(_ i: Int, _ k: String, _ v: String) {
        var c = m.x.objs("custom")
        guard c.indices.contains(i) else { return }
        c[i].set(k, v)
        m.x.set("custom", objects: c)
    }

    // MARK: fields

    private func box(_ text: Binding<String>, placeholder: String = "") -> some View {
        TextField(placeholder, text: text).font(JFont.body(16)).foregroundStyle(Color(L.ink)).padding(.horizontal, 12).frame(height: 46)
            .background(RoundedRectangle(cornerRadius: 12, style: .continuous).fill(Color(L.bg)))
            .overlay(RoundedRectangle(cornerRadius: 12, style: .continuous).strokeBorder(Color(L.line), lineWidth: 1))
    }

    private func box(_ v: Binding<Double?>, numeric: Bool) -> some View {
        NumberBox(value: v)
    }

    private func editor(_ text: Binding<String>, quoteFont: Bool, placeholder: String, height: CGFloat = 120) -> some View {
        TextEditor(text: text).font(quoteFont ? JFont.quote(18) : JFont.body(16)).foregroundStyle(Color(L.ink)).frame(minHeight: height).scrollContentBackground(.hidden).padding(8)
            .background(RoundedRectangle(cornerRadius: 12, style: .continuous).fill(Color(L.bg)))
            .overlay(alignment: .topLeading) {
                if text.wrappedValue.isEmpty && !placeholder.isEmpty { Text(placeholder).font(JFont.body(15)).foregroundStyle(Color(L.ink2).opacity(0.7)).padding(14).allowsHitTesting(false) }
            }
    }
}

extension Array {
    subscript(safe i: Int) -> Element? { indices.contains(i) ? self[i] : nil }
}

/// A number typed in a form (a page, a chapter): each digit shows as it is typed (a number-formatted field showed
/// nothing until it lost focus, then all the digits typed meanwhile), Arabic digits count as numbers.
struct NumberBox: View {
    @Binding var value: Double?
    /// for the walk-through tests: «num-first», «num-loc»
    var id = ""
    @Environment(\.look) private var L
    @State private var text = ""

    var body: some View {
        TextField("", text: $text)
            .keyboardType(.asciiCapableNumberPad)
            .accessibilityIdentifier(id.isEmpty ? "number" : "num-" + id)
            .font(JFont.body(16)).foregroundStyle(Color(L.ink))
            .padding(.horizontal, 12).frame(height: 46)
            .background(RoundedRectangle(cornerRadius: 12, style: .continuous).fill(Color(L.bg)))
            .overlay(RoundedRectangle(cornerRadius: 12, style: .continuous).strokeBorder(Color(L.line), lineWidth: 1))
            .onAppear { text = Self.show(value) }
            .onChange(of: value) { v in if Double(text) != v { text = Self.show(v) } }
            .onChange(of: text) { t in
                let clean = String(t.map { ch -> Character in
                    if let d = "٠١٢٣٤٥٦٧٨٩".firstIndex(of: ch) { return Character(String("٠١٢٣٤٥٦٧٨٩".distance(from: "٠١٢٣٤٥٦٧٨٩".startIndex, to: d))) }
                    return ch
                }.filter { $0.isASCII && ($0.isNumber || $0 == ".") })
                if clean != t { text = clean; return }
                value = clean.isEmpty ? nil : Double(clean).map { min($0, 1e9) } // saved numbers stay within what the app can show
            }
    }

    private static func show(_ v: Double?) -> String {
        guard let v = v else { return "" }
        return v == v.rounded() ? String(safeInt(v)) : String(v)
    }
}

/// «دوّر على أول ظهور في الفصول»: the novel's chapters (on the phone, then the owner's server) read for the character's
/// first mention, put in the field (2.6, his note: a character he added later kept the chapter he added her in; a new
/// character is looked up by itself when saved, this is for the ones already there).
private struct FirstMentionFinder: View {
    let novel: Int
    let names: [String]
    let found: (Int) -> Void
    @Environment(\.look) private var L
    @State private var busy = false
    @State private var note = ""

    var body: some View {
        VStack(alignment: .leading, spacing: 4) {
            Button {
                busy = true
                note = ""
                Task { @MainActor in
                    let f = await Novels.shared.firstMention(novel, names: names)
                    busy = false
                    if let f = f {
                        found(f.num)
                        note = "الفصل \(f.num)" + Novels.mentionSource(f)
                    } else {
                        note = "ما لقيته في الفصول اللي يقدر جليس يقراها"
                    }
                }
            } label: {
                Label(busy ? "يدوّر…" : "دوّر على أول ظهور في الفصول", systemImage: "text.magnifyingglass")
            }
            .buttonStyle(JButtonStyle(look: L, small: true))
            .disabled(busy || names.allSatisfy { $0.trimmingCharacters(in: .whitespaces).count < 2 })
            if !note.isEmpty { Text(note).font(JFont.body(12.5)).foregroundStyle(Color(L.ink2)) }
        }
    }
}
