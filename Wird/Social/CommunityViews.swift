import SwiftUI

// المجتمع (2.7): what joined the friends' page. Who reads what now and where they are, a book recommended to a friend, one
// book read together (each one's place, and words left at a chapter that open only for whoever has reached it), and
// challenges (who reads more until a day). The service is server/social.js.

/// The parts of his reading friends see, each with its own switch («اجعلها قابلة للتخصيص»).
enum SocialParts {
    static let all: [(String, String, String?)] = [
        ("now", "وش أقرأ الحين", nil), ("progress", "وين وصلت", "رقم الفصل أو الصفحة"), ("finished", "اللي أنهيته", nil),
        ("rating", "تقييمي ومراجعاتي", nil), ("quotes", "اقتباسات أشاركها بنفسي", nil)
    ]
}

private struct CardTitle: View {
    let text: String
    @Environment(\.look) private var L
    var body: some View { Text(text).font(JFont.display(18, .semibold)).foregroundStyle(Color(L.ink)) }
}

/// Someone's share of a book: a bar, from the right in Arabic.
private struct ShareBar: View {
    let value: Double
    var mine = false
    @Environment(\.look) private var L
    var body: some View {
        GeometryReader { g in
            ZStack(alignment: .leading) {
                Capsule().fill(Color(L.surface2))
                Capsule().fill(Color(mine ? L.primary : L.accent)).frame(width: value > 0 ? max(6, g.size.width * min(1, value)) : 0)
            }
        }
        .frame(height: 6)
        .accessibilityHidden(true)
    }
}

// MARK: - يقرون الحين

struct FriendsNow: View {
    let open: (String) -> Void
    @ObservedObject private var S = SocialStore.shared
    @Environment(\.look) private var L

    var body: some View {
        let list = S.friends.filter { $0.now != nil }.sorted { $0.at > $1.at }
        if !list.isEmpty {
            VStack(alignment: .leading, spacing: 12) {
                CardTitle(text: "يقرون الحين")
                JGroup {
                    ForEach(list.prefix(6)) { u in
                        if let b = u.now {
                            Button { open(u.username) } label: {
                                JCell(inset: 68) {
                                    HStack(spacing: 12) {
                                        SocialAvatar(user: u, size: 42)
                                        VStack(alignment: .leading, spacing: 5) {
                                            HStack(alignment: .firstTextBaseline) {
                                                Text(verbatim: u.name).font(JFont.body(15, .semibold)).foregroundStyle(Color(L.ink)).lineLimit(1)
                                                Spacer(minLength: 6)
                                                Text(verbatim: Words.ago(u.at)).font(JFont.body(12)).foregroundStyle(Color(L.ink2))
                                            }
                                            Text(verbatim: "«" + b.title + "»" + (b.place.isEmpty ? "" : " · " + b.place.tr)).font(JFont.body(13.5)).foregroundStyle(Color(L.ink2)).lineLimit(1)
                                            if b.pct > 0 { ShareBar(value: b.pct) }
                                        }
                                    }
                                    .contentShape(Rectangle())
                                }
                            }
                            .buttonStyle(JRowPress())
                        }
                    }
                }
            }
        }
    }
}

// MARK: - رشّحوا لك

struct RecsRow: View {
    @ObservedObject private var S = SocialStore.shared
    @ObservedObject private var lib = Library.shared
    @Environment(\.look) private var L

    var body: some View {
        if !S.recs.isEmpty {
            VStack(alignment: .leading, spacing: 12) {
                CardTitle(text: "ترشيحات لك")
                ScrollView(.horizontal, showsIndicators: false) {
                    HStack(alignment: .top, spacing: 12) { ForEach(S.recs) { card($0) } }.padding(.horizontal, 16)
                }
                .padding(.horizontal, -16)
            }
        }
    }

    private func card(_ r: SocialRec) -> some View {
        let have = lib.state.books.contains { Words.norm($0.title) == Words.norm(r.book.title) }
        return VStack(alignment: .leading, spacing: 10) {
            HStack(alignment: .top, spacing: 12) {
                SocialCover(book: r.book, width: 62)
                VStack(alignment: .leading, spacing: 4) {
                    Text(verbatim: r.book.title).font(JFont.body(15.5, .semibold)).foregroundStyle(Color(L.ink)).lineLimit(2)
                    if !r.book.author.isEmpty { Text(verbatim: r.book.author).font(JFont.body(12.5)).foregroundStyle(Color(L.ink2)).lineLimit(1) }
                    HStack(spacing: 6) {
                        SocialAvatar(user: r.user, size: 20)
                        Text(verbatim: r.user.name).font(JFont.body(12.5, .medium)).foregroundStyle(Color(L.ink2)).lineLimit(1)
                    }
                }
                Spacer(minLength: 0)
            }
            if !r.text.isEmpty { Text(verbatim: r.text).font(JFont.body(14)).foregroundStyle(Color(L.ink)).lineLimit(3) }
            Spacer(minLength: 0)
            HStack(spacing: 8) {
                if have {
                    Label("في مكتبتك", systemImage: "checkmark").font(JFont.body(13.5, .medium)).foregroundStyle(Color(L.primary))
                } else {
                    Button { want(r) } label: { Text("أضفه لقائمتي").frame(maxWidth: .infinity) }.buttonStyle(JButtonStyle(look: L, primary: true, small: true))
                }
                Button { Task { await S.done(r) } } label: { Text(have ? "تمام" : "شكرًا") }.buttonStyle(JButtonStyle(look: L, small: true))
            }
        }
        .padding(14)
        .frame(width: 270, height: 200, alignment: .topLeading)
        .background(RoundedRectangle(cornerRadius: 18, style: .continuous).fill(Color(L.surface)))
        .overlay(RoundedRectangle(cornerRadius: 18, style: .continuous).strokeBorder(Color(L.line), lineWidth: 1))
    }

    /// Among «أريد قراءته», because he pressed the button.
    private func want(_ r: SocialRec) {
        Library.shared.change { st in
            var b = Library.blankBook()
            b.set("id", uid())
            b.set("title", r.book.title)
            b.set("author", r.book.author)
            b.set("status", BookStatus.want.rawValue)
            st.books.insert(Book(b), at: 0)
        }
        Haptics.play("success")
        ToastCenter.shared.show("انضاف لمكتبتك")
        Task { await S.done(r) }
    }
}

/// «رشّحه لصديق» on a book's page, once he has friends (a book he keeps from them is not offered).
struct RecommendTile: View {
    let bookID: String
    @ObservedObject private var S = SocialStore.shared
    @Environment(\.look) private var L
    @State private var open = false

    var body: some View {
        if S.signedIn, !S.friends.isEmpty, let b = Library.shared.state.book(bookID), !b.raw.bool("socialPrivate") {
            JActionTile(icon: "paperplane", title: "رشّحه لصديق") { open = true }
                .sheet(isPresented: $open) { RecommendSheet(book: b).environment(\.look, L).environment(\.layoutDirection, Lang.direction).presentationDetents([.medium, .large]) }
        }
    }
}

private struct RecommendSheet: View {
    let book: Book
    @ObservedObject private var S = SocialStore.shared
    @Environment(\.look) private var L
    @Environment(\.dismiss) private var dismiss
    @State private var to: Set<String> = []
    @State private var text = ""
    @State private var busy = false

    var body: some View {
        JSheet(title: "رشّحه لصديق", subtitle: book.title, action: to.isEmpty || busy ? nil : ("أرسل", { Task { await send() } })) {
            FriendPicks(picked: $to)
            JLabel(text: "كلمة معه (اختياري)")
            TextField("ليش يستاهل؟", text: $text, axis: .vertical).lineLimit(2...5).font(JFont.body(16)).foregroundStyle(Color(L.ink))
                .padding(12).background(RoundedRectangle(cornerRadius: 12, style: .continuous).fill(Color(L.surface2)))
        }
    }

    private func send() async {
        busy = true
        defer { busy = false }
        for u in to { if !(await socialTry { try await S.recommend(book, to: u, text: text) }) { return } }
        Haptics.play("success")
        ToastCenter.shared.show("وصلهم ترشيحك")
        dismiss()
    }
}

/// Friends to choose from, each with a tick.
private struct FriendPicks: View {
    @Binding var picked: Set<String>
    var without: Set<String> = []
    @ObservedObject private var S = SocialStore.shared
    @Environment(\.look) private var L

    var body: some View {
        let list = S.friends.filter { !without.contains($0.username) }
        if list.isEmpty {
            Text("ما عندك أصدقاء تختارهم. أرسل دعوة من قسم الأصدقاء.").font(JFont.body(14.5)).foregroundStyle(Color(L.ink2))
        } else {
            JGroup {
                ForEach(list) { u in
                    let on = picked.contains(u.username)
                    Button { if on { picked.remove(u.username) } else { picked.insert(u.username) }; Haptics.play("sel") } label: {
                        JCell(inset: 60) {
                            HStack(spacing: 12) {
                                SocialAvatar(user: u, size: 34)
                                Text(verbatim: u.name).font(JFont.body(15.5)).foregroundStyle(Color(L.ink)).lineLimit(1)
                                Spacer(minLength: 8)
                                Image(systemName: on ? "checkmark.circle.fill" : "circle").font(.system(size: 21)).foregroundStyle(Color(on ? L.primary : L.ink2))
                            }
                            .contentShape(Rectangle())
                        }
                    }
                    .buttonStyle(JRowPress())
                    .accessibilityAddTraits(on ? [.isSelected] : [])
                }
            }
        }
    }
}

// MARK: - التحديات: reading together, and who reads more

struct ClubsHome: View {
    /// to the friends' page, to sign in or invite
    let friends: () -> Void
    @ObservedObject private var S = SocialStore.shared
    @Environment(\.look) private var L
    @State private var make: String?
    @State private var open: String?

    var body: some View {
        VStack(alignment: .leading, spacing: 18) {
            if !S.signedIn {
                empty
                Button(action: friends) { Text("ادخل حسابك أول").frame(maxWidth: .infinity) }.buttonStyle(JButtonStyle(look: L, primary: true))
            } else {
                HStack(spacing: 10) {
                    Button { make = "read" } label: { Label("نادي قراءة", systemImage: "book").frame(maxWidth: .infinity) }.buttonStyle(JButtonStyle(look: L, primary: true))
                    Button { make = "chapters" } label: { Label("تحدي جديد", systemImage: "flag.checkered").frame(maxWidth: .infinity) }.buttonStyle(JButtonStyle(look: L))
                }
                if S.clubs.isEmpty { empty }
                ForEach(S.clubs) { c in
                    if c.asked { invitation(c) } else { Button { open = c.id } label: { ClubCard(club: c) }.buttonStyle(NBPress()) }
                }
            }
        }
        .task { await S.refreshClubs() }
        .sheet(item: Binding(get: { make.map { IDBox(id: $0) } }, set: { make = $0?.id })) { k in
            NewClubSheet(kind: k.id).environment(\.look, L).environment(\.layoutDirection, Lang.direction)
        }
        .sheet(item: Binding(get: { open.map { IDBox(id: $0) } }, set: { open = $0?.id })) { x in
            ClubSheet(id: x.id).environment(\.look, L).environment(\.layoutDirection, Lang.direction)
        }
    }

    private var empty: some View {
        VStack(alignment: .leading, spacing: 14) {
            line("book", "نادي قراءة", "كتاب واحد تقرونه سوا. تشوف وين وصل كل واحد، وتترك لهم كلام عند فصل ما ينفتح إلا لمن وصله.")
            line("flag.checkered", "تحدي", "من يقرأ أكثر حتى يوم تختارونه: دقائق أو فصول أو صفحات أو كتب.")
        }
        .padding(18)
        .frame(maxWidth: .infinity, alignment: .leading)
        .background(RoundedRectangle(cornerRadius: 18, style: .continuous).fill(Color(L.surface)))
        .overlay(RoundedRectangle(cornerRadius: 18, style: .continuous).strokeBorder(Color(L.line), lineWidth: 1))
    }

    private func line(_ icon: String, _ title: String, _ text: String) -> some View {
        HStack(alignment: .top, spacing: 12) {
            Image(systemName: icon).font(.system(size: 16, weight: .semibold)).foregroundStyle(Color(L.primary)).frame(width: 26).padding(.top, 2)
            VStack(alignment: .leading, spacing: 3) {
                Text(title).font(JFont.body(15.5, .semibold)).foregroundStyle(Color(L.ink))
                Text(text).font(JFont.body(14)).foregroundStyle(Color(L.ink2)).fixedSize(horizontal: false, vertical: true)
            }
        }
    }

    private func invitation(_ c: SocialClub) -> some View {
        JPanel {
            Text("دعوة من {}".with(c.members.first { $0.user.username == c.by }?.user.name ?? c.by)).font(JFont.body(14)).foregroundStyle(Color(L.ink2))
            Text(verbatim: c.name).font(JFont.display(19, .semibold)).foregroundStyle(Color(L.ink))
            Text(ClubCard.what(c)).font(JFont.body(14)).foregroundStyle(Color(L.ink2))
            HStack(spacing: 10) {
                Button { Task { _ = await socialTry { try await S.answer(c, yes: true) } } } label: { Text("معكم").frame(maxWidth: .infinity) }.buttonStyle(JButtonStyle(look: L, primary: true))
                Button { Task { _ = await socialTry { try await S.answer(c, yes: false) } } } label: { Text("ليس الآن").frame(maxWidth: .infinity) }.buttonStyle(JButtonStyle(look: L))
            }
        }
    }
}

/// A club as a card: what it is, how long is left, and where each one is.
private struct ClubCard: View {
    let club: SocialClub
    var all = false
    @Environment(\.look) private var L

    static func what(_ c: SocialClub) -> String {
        if c.kind == "read" { return "تقرون «{}» سوا".with(c.book?.title ?? "") }
        return ["minutes": "من يقرأ دقائق أكثر", "chapters": "من يقرأ فصول أكثر", "pages": "من يقرأ صفحات أكثر", "books": "من ينهي كتب أكثر"][c.kind] ?? ""
    }

    var body: some View {
        let top = Double(max(club.goal, club.members.map(\.score).max() ?? 0, 1))
        VStack(alignment: .leading, spacing: 14) {
            HStack(alignment: .top, spacing: 12) {
                if let b = club.book { SocialCover(book: b, width: 46) } else {
                    Image(systemName: "flag.checkered").font(.system(size: 18, weight: .semibold)).foregroundStyle(Color(L.accentInk))
                        .frame(width: 46, height: 46).background(RoundedRectangle(cornerRadius: 12, style: .continuous).fill(Color(L.accentSoft)))
                }
                VStack(alignment: .leading, spacing: 3) {
                    Text(verbatim: club.name).font(JFont.display(19, .semibold)).foregroundStyle(Color(L.ink)).lineLimit(1)
                    Text(sub).font(JFont.body(13)).foregroundStyle(Color(L.ink2)).lineLimit(2)
                }
                Spacer(minLength: 0)
                if club.notes > 0 && !all {
                    Label("\(club.notes)", systemImage: "text.bubble").font(JFont.body(13, .medium)).foregroundStyle(Color(L.primary)).monospacedDigit()
                }
            }
            VStack(spacing: 12) {
                ForEach(Array(club.members.prefix(all ? 12 : 4).enumerated()), id: \.element.id) { i, m in
                    HStack(spacing: 10) {
                        SocialAvatar(user: m.user, size: 30)
                        VStack(alignment: .leading, spacing: 5) {
                            HStack {
                                Text(verbatim: m.mine ? "أنت".tr : m.user.name).font(JFont.body(14, m.mine ? .semibold : .medium)).foregroundStyle(Color(L.ink)).lineLimit(1)
                                if club.kind != "read" && i == 0 && m.score > 0 { Image(systemName: "crown.fill").font(.system(size: 11)).foregroundStyle(Color(L.star)).accessibilityLabel("الأول") }
                                Spacer(minLength: 6)
                                Text(verbatim: place(m)).font(JFont.body(13)).foregroundStyle(Color(L.ink2)).monospacedDigit().lineLimit(1)
                            }
                            ShareBar(value: club.kind == "read" ? m.pct : Double(m.score) / top, mine: m.mine)
                        }
                    }
                }
            }
        }
        .padding(16)
        .frame(maxWidth: .infinity, alignment: .leading)
        .background(RoundedRectangle(cornerRadius: 18, style: .continuous).fill(Color(L.surface)))
        .overlay(RoundedRectangle(cornerRadius: 18, style: .continuous).strokeBorder(Color(L.line), lineWidth: 1))
        .contentShape(Rectangle())
    }

    private var sub: String {
        var parts = [club.kind == "read" && club.name == club.book?.title ? "نادي قراءة".tr : Self.what(club)]
        if let d = club.left { parts.append(d == 0 ? "انتهى".tr : (d == 1 ? "آخر يوم".tr : "باقي {}".with(Words.cnt(d, Words.days)))) }
        return parts.joined(separator: " · ")
    }

    private func place(_ m: SocialClub.Member) -> String {
        if club.kind != "read" { return Words.cnt(m.score, SocialClub.units[club.kind] ?? Words.minutes) }
        if m.status == "done" { return "مكتمل".tr }
        return m.place.isEmpty ? (m.pct > 0 ? Words.pct(m.pct) : "قبل البداية".tr) : m.place.tr
    }
}

/// One club, open: everyone's place, and the words left along the book.
private struct ClubSheet: View {
    let id: String
    @ObservedObject private var S = SocialStore.shared
    @ObservedObject private var lib = Library.shared
    @Environment(\.look) private var L
    @Environment(\.dismiss) private var dismiss
    @State private var notes: [SocialNote]?
    @State private var text = ""
    @State private var busy = false
    @State private var askLeave = false
    @State private var inviting = false
    @State private var more: Set<String> = []
    @FocusState private var writing: Bool

    private var club: SocialClub? { S.clubs.first { $0.id == id } }
    private var book: Book? { club?.book.flatMap { b in lib.state.books.first { SocialEvent.key($0.title, $0.author) == SocialEvent.key(b.title, b.author) } ?? lib.state.books.first { Words.norm($0.title) == Words.norm(b.title) } } }

    var body: some View {
        JSheet(title: club?.name ?? "") {
            if let c = club {
                ClubCard(club: c, all: true)
                if c.kind == "read" { opening(c); write(c); words }
                if !c.invited.isEmpty {
                    Text("تنتظر رد: {}".with(c.invited.map(\.name).joined(separator: "، "))).font(JFont.body(13.5)).foregroundStyle(Color(L.ink2))
                }
                if inviting {
                    FriendPicks(picked: $more, without: Set(c.members.map(\.user.username) + c.invited.map(\.username)))
                    Button { Task { for u in more { _ = await socialTry { try await S.invite(u, to: c) } }; more = []; inviting = false } } label: { Text("أرسل الدعوة").frame(maxWidth: .infinity) }
                        .buttonStyle(JButtonStyle(look: L, primary: true)).disabled(more.isEmpty)
                } else {
                    Button { inviting = true } label: { Label("دعوة صديق", systemImage: "person.badge.plus").frame(maxWidth: .infinity) }.buttonStyle(JButtonStyle(look: L))
                }
                Button { askLeave = true } label: { Text(c.members.count > 1 ? (c.kind == "read" ? "الخروج من النادي" : "الخروج من التحدي") : "حذف").frame(maxWidth: .infinity) }.buttonStyle(JButtonStyle(look: L, danger: true))
            } else {
                Text("ما عاد موجود.").font(JFont.body(15)).foregroundStyle(Color(L.ink2))
            }
        }
        .task { await S.refreshClubs(); await load() }
        .presentationDetents(club?.kind == "read" ? [.large] : [.medium, .large])
        .confirmationDialog("الخروج من «{}»؟".with(club?.name ?? ""), isPresented: $askLeave, titleVisibility: .visible) {
            Button("خروج", role: .destructive) { Task { if let c = club, await socialTry({ try await S.leave(c) }) { dismiss() } } }
            Button("إلغاء", role: .cancel) {}
        }
    }

    private func load() async { if let c = club, c.kind == "read" { notes = (try? await S.notes(c)) ?? notes ?? [] } }

    /// the book itself: read on, or it is not in his library yet
    @ViewBuilder private func opening(_ c: SocialClub) -> some View {
        if let b = book {
            Button { dismiss(); Present.whenClear { Actions.read(b) } } label: { Text(lib.state.readLabel(b)).frame(maxWidth: .infinity) }.buttonStyle(JButtonStyle(look: L, primary: true))
        } else {
            Text("«{}» مو في مكتبتك. أضفه عشان يبان وين وصلت.".with(c.book?.title ?? "")).font(JFont.body(14)).foregroundStyle(Color(L.ink2))
        }
    }

    @ViewBuilder private func write(_ c: SocialClub) -> some View {
        let at = here
        VStack(alignment: .leading, spacing: 8) {
            JLabel(text: at.label.isEmpty ? "اكتب لهم" : "اكتب لهم عن {}".with(at.label))
            TextField("تنفتح لمن وصل مكانك بس", text: $text, axis: .vertical).focused($writing).lineLimit(2...6).font(JFont.body(16)).foregroundStyle(Color(L.ink))
                .padding(12).background(RoundedRectangle(cornerRadius: 12, style: .continuous).fill(Color(L.surface2)))
            if !text.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty {
                Button {
                    Task {
                        busy = true
                        if await socialTry({ try await S.note(c, text: text, n: at.n, label: at.label) }) { text = ""; writing = false; Haptics.play("success"); await load() }
                        busy = false
                    }
                } label: { Text("أرسل").frame(maxWidth: .infinity) }
                .buttonStyle(JButtonStyle(look: L, primary: true, small: true)).disabled(busy)
            }
        }
    }

    private var here: (n: Double, label: String) {
        guard let b = book else { return (0, "") }
        if let n = b.novel { return (Double(n.curNum) ?? 0, n.curNum.isEmpty ? "" : "الفصل " + n.curNum) }
        return (b.pos.rounded(.down), b.pos > 0 ? (b.unit == .page ? "ص " : "الفصل ") + String(Int(b.pos)) : "")
    }

    @ViewBuilder private var words: some View {
        if let l = notes, !l.isEmpty {
            VStack(alignment: .leading, spacing: 12) {
                CardTitle(text: "كلامكم على الطريق")
                ForEach(l.sorted { ($0.n, $0.at) < ($1.n, $1.at) }) { x in note(x) }
            }
        }
    }

    private func note(_ x: SocialNote) -> some View {
        HStack(alignment: .top, spacing: 10) {
            SocialAvatar(user: x.user, size: 32)
            VStack(alignment: .leading, spacing: 5) {
                HStack {
                    Text(verbatim: x.mine ? "أنت".tr : x.user.name).font(JFont.body(13.5, .semibold)).foregroundStyle(Color(L.ink))
                    if !x.label.isEmpty { Text(verbatim: x.label.tr).font(JFont.body(12.5, .medium)).foregroundStyle(Color(L.primary)) }
                    Spacer(minLength: 4)
                    Text(verbatim: Words.ago(x.at)).font(JFont.body(11.5)).foregroundStyle(Color(L.ink2))
                }
                if let t = x.text {
                    Text(verbatim: t).font(JFont.body(15)).foregroundStyle(Color(L.ink)).lineSpacing(4).fixedSize(horizontal: false, vertical: true)
                } else {
                    Label("تنفتح لما توصل {}".with(x.label), systemImage: "lock.fill").font(JFont.body(13.5)).foregroundStyle(Color(L.ink2))
                }
            }
        }
        .padding(12)
        .background(RoundedRectangle(cornerRadius: 14, style: .continuous).fill(Color(L.surface2).opacity(x.text == nil ? 0.5 : 1)))
        .contextMenu {
            if x.mine, let c = club { Button(role: .destructive) { Task { _ = await socialTry { try await S.unnote(c, x) }; await load() } } label: { Label("حذف", systemImage: "trash") } }
        }
    }
}

/// A new club: the book, or what is counted; until when; with whom.
private struct NewClubSheet: View {
    @State var kind: String
    @ObservedObject private var S = SocialStore.shared
    @ObservedObject private var lib = Library.shared
    @Environment(\.look) private var L
    @Environment(\.dismiss) private var dismiss
    @State private var bookID = ""
    @State private var name = ""
    @State private var with: Set<String> = []
    @State private var end = ""
    @State private var days = 7
    @State private var busy = false

    private var read: Bool { kind == "read" }
    private var ready: Bool { !busy && (read ? !bookID.isEmpty : true) }

    init(kind: String) { _kind = State(initialValue: kind) }

    var body: some View {
        JSheet(title: read ? "نادي قراءة" : "تحدي جديد", action: ready ? ("ابدأ", { Task { await make() } }) : nil) {
            if read {
                JLabel(text: "الكتاب")
                Menu {
                    ForEach(lib.state.books.filter { !$0.title.isEmpty && !$0.raw.bool("socialPrivate") }.prefix(120)) { b in Button(b.title) { bookID = b.id } }
                } label: {
                    HStack {
                        Text(verbatim: lib.state.book(bookID)?.title ?? "اختر من مكتبتك".tr).font(JFont.body(16)).lineLimit(1)
                        Spacer(minLength: 6)
                        Image(systemName: "chevron.down").font(.system(size: 12, weight: .bold))
                    }
                    .foregroundStyle(Color(L.ink)).jField()
                }
                JDayRow(title: "تخلصونه قبل", day: $end)
            } else {
                JLabel(text: "وش نعد")
                JSeg(options: [("chapters", "فصول"), ("minutes", "دقائق"), ("pages", "صفحات"), ("books", "كتب")], value: $kind)
                JLabel(text: "كم يوم")
                JSeg(options: [(3, "3"), (7, "7"), (14, "14"), (30, "30")], value: $days)
            }
            JLabel(text: "اسمه (اختياري)")
            TextField(read ? "نادي الخميس" : "سباق نهاية الأسبوع", text: $name).font(JFont.body(16)).jField()
            JLabel(text: "مع مين")
            FriendPicks(picked: $with)
        }
        .presentationDetents([.large])
    }

    private func make() async {
        busy = true
        defer { busy = false }
        let last = read ? end : Words.dkey(Millis.now + Double(days - 1) * DAY)
        let title = name.trimmingCharacters(in: .whitespaces)
        let ok = await socialTry {
            try await S.makeClub(kind: kind, name: title.isEmpty && !read ? "تحدي {}".with(Words.cnt(days, Words.days)) : title, book: read ? lib.state.book(bookID) : nil, end: last, goal: 0, with: Array(with))
        }
        if ok { Haptics.play("success"); dismiss() }
    }
}
