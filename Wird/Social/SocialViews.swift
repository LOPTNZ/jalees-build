import SwiftUI
import PhotosUI
import UIKit

// «الأصدقاء»: the screens. They live as the third part of «المجتمع» (ProgressTab: الأهداف · الإحصائيات · الأصدقاء),
// so a profile and a friends' feed sit with the reader's own numbers. Sheets open from there; a book's page has one
// switch (SocialBookRow) to keep a book from friends. Everything else happens by itself (SocialStore).

enum SocialShare {
    /// the iPhone share sheet for the invite link
    @MainActor static func link(_ url: URL) {
        guard let h = NovelBridge.host else { return }
        let vc = UIActivityViewController(activityItems: ["تعال نقرأ مع بعض في جليس", url], applicationActivities: nil)
        vc.popoverPresentationController?.sourceView = h.view
        vc.popoverPresentationController?.sourceRect = CGRect(x: h.view.bounds.midX, y: h.view.bounds.maxY - 80, width: 1, height: 1)
        NovelBridge.top(h).present(vc, animated: true)
    }
}

private enum SocialSheet: Identifiable {
    case edit, settings, add, quote
    case profile(String)
    var id: String {
        switch self {
        case .edit: return "edit"
        case .settings: return "settings"
        case .add: return "add"
        case .quote: return "quote"
        case .profile(let u): return "p:" + u
        }
    }
}

/// Runs a call from a button: its error message goes to the toast. True when it worked.
@MainActor func socialTry(_ f: () async throws -> Void) async -> Bool {
    do { try await f(); return true }
    catch let e as SocialError { ToastCenter.shared.show(e.message) }
    catch { ToastCenter.shared.show("تعذّر الطلب.") }
    return false
}

private func hueOf(_ s: String) -> Double {
    var h = 7
    for u in s.unicodeScalars { h = (h &* 31 &+ Int(u.value)) % 360 }
    return Double(h) / 360
}

// MARK: - small pieces

/// A person's picture: their photo when they have one (fetched with the token), else a coloured letter.
struct SocialAvatar: View {
    let user: SocialUser
    var size: CGFloat = 44
    @State private var img: UIImage?

    var body: some View {
        ZStack {
            if let i = img {
                Image(uiImage: i).resizable().scaledToFill()
            } else {
                Color(hue: hueOf(user.username), saturation: 0.35, brightness: 0.62)
                Text(String(user.name.first ?? user.username.first ?? "؟")).font(JFont.display(size * 0.45, .bold)).foregroundStyle(.white)
            }
        }
        .frame(width: size, height: size)
        .clipShape(Circle())
        .accessibilityHidden(true)
        .task(id: "\(user.username)|\(user.av)") { img = await SocialStore.shared.avatar(user) }
    }
}

/// A book drawn from its title when a friend's cover isn't known (covers are never uploaded).
struct SocialCover: View {
    let book: SocialBookRef
    var width: CGFloat = 56
    var body: some View {
        Group {
            // the viewer's own copy lends its cover; then a novel's, from its site; then the drawn one
            if let mine = Library.shared.state.books.first(where: { $0.cover != nil && Words.norm($0.title) == Words.norm(book.title) }), let img = Library.shared.image(mine.cover) {
                Image(uiImage: img).resizable().scaledToFill()
            } else if !book.cover.isEmpty {
                RemoteImage(url: book.cover) { drawn }
            } else { drawn }
        }
        .frame(width: width, height: width * 1.5)
        .clipShape(RoundedRectangle(cornerRadius: 6, style: .continuous))
        .accessibilityHidden(true)
    }

    private var drawn: some View {
        let h = book.hue.map { $0 / 360 } ?? hueOf(book.title)
        return ZStack {
            LinearGradient(colors: [Color(hue: h, saturation: 0.45, brightness: 0.6), Color(hue: h, saturation: 0.5, brightness: 0.4)], startPoint: .top, endPoint: .bottom)
            Text(verbatim: book.title).font(JFont.display(width * 0.2, .semibold)).foregroundStyle(.white).multilineTextAlignment(.center)
                .lineLimit(4).minimumScaleFactor(0.6).padding(5)
        }
    }
}

struct SocialField: View {
    let label: String
    @Binding var text: String
    var secure = false
    var placeholder = ""
    var latin = false
    /// what Return does: nil is "done"
    var next: (() -> Void)? = nil
    var focus: FocusState<Int?>.Binding? = nil
    var id = 0
    @Environment(\.look) private var L

    var body: some View {
        VStack(alignment: .leading, spacing: 6) {
            JLabel(text: label)
            Group {
                if secure { SecureField(placeholder, text: $text) }
                else { TextField(placeholder, text: $text) }
            }
            .textInputAutocapitalization(latin ? .never : .sentences)
            .autocorrectionDisabled(latin)
            .keyboardType(latin ? .asciiCapable : .default)
            .modifier(FocusedField(focus: focus, id: id))
            .submitLabel(next == nil ? .done : .next)
            .onSubmit { next?() }
            .font(JFont.body(16)).foregroundStyle(Color(L.ink))
            .padding(.horizontal, 12).frame(minHeight: 46)
            .background(RoundedRectangle(cornerRadius: 12, style: .continuous).fill(Color(L.surface2)))
        }
    }
}

private struct FocusedField: ViewModifier {
    let focus: FocusState<Int?>.Binding?
    let id: Int
    func body(content: Content) -> some View {
        if let f = focus { content.focused(f, equals: id) } else { content }
    }
}

private struct StarsText: View {
    let r: Double
    @Environment(\.look) private var L
    var body: some View { Text(Words.stars(r)).font(JFont.body(14)).foregroundStyle(Color(L.star)) }
}

// MARK: - the page inside «المجتمع»

struct FriendsHome: View {
    @ObservedObject private var S = SocialStore.shared
    @ObservedObject private var lib = Library.shared
    @Environment(\.look) private var L
    @State private var part = "feed"
    @State private var sheet: SocialSheet?
    @State private var busy = false

    var body: some View {
        VStack(alignment: .leading, spacing: 18) {
            if S.signedIn { signedIn } else { SocialSignIn() }
        }
        .sheet(item: $sheet) { s in
            sheetView(s).environment(\.look, L).environment(\.layoutDirection, Lang.direction)
        }
        .alert("ربط جليس بسيرفر الأصدقاء؟", isPresented: Binding(get: { S.pendingJoin != nil }, set: { if !$0 { S.pendingJoin = nil } })) {
            Button("اتصل") { if let l = S.pendingJoin { Task { await S.acceptJoin(l) } } }
            Button("إلغاء", role: .cancel) {}
        } message: {
            Text("وصلتك دعوة صداقة من هذا العنوان الكامل:\n\(S.pendingJoin?.server ?? "")\nلا توافق إلا إذا كنت تعرف من أرسلها: ستسجّل عنده بكلمة سرك.")
        }
        .task { await S.refreshAll() }
        // coming back to the app with this page open
        .onReceive(NotificationCenter.default.publisher(for: UIApplication.didBecomeActiveNotification)) { _ in Task { await S.refreshAll() } }
    }

    @ViewBuilder private func sheetView(_ s: SocialSheet) -> some View {
        switch s {
        case .edit: ProfileEditSheet()
        case .settings: SocialSettingsSheet()
        case .add: AddFriendSheet()
        case .quote: ShareQuoteSheet()
        case .profile(let u): FriendProfileSheet(username: u)
        }
    }

    // MARK: signed in

    private var signedIn: some View {
        VStack(alignment: .leading, spacing: 18) {
            header
            HStack(spacing: 10) {
                Button { Task { await invite() } } label: { Label("دعوة صديق", systemImage: "square.and.arrow.up").frame(maxWidth: .infinity) }
                    .buttonStyle(JButtonStyle(look: L, primary: true)).disabled(busy)
                Button { sheet = .add } label: { Label("أضف صديقًا", systemImage: "person.badge.plus").frame(maxWidth: .infinity) }
                    .buttonStyle(JButtonStyle(look: L))
            }
            if S.pending > 0 {
                Text("في الانتظار للإرسال: \(S.pending). يُرسل وحده عند توفر الاتصال.").font(JFont.body(13)).foregroundStyle(Color(L.ink2))
            }
            if !S.incoming.isEmpty { requests }
            RecsRow()
            FriendsNow { sheet = .profile($0) }
            JSeg(options: [("feed", "النشاط"), ("friends", "الأصدقاء")], value: $part)
            if part == "feed" { feed } else { friendsList }
        }
    }

    private var header: some View {
        let u = S.me?.user ?? SocialUser(["username": S.username, "name": S.username])
        return JPanel {
            HStack(spacing: 14) {
                SocialAvatar(user: u, size: 64)
                VStack(alignment: .leading, spacing: 3) {
                    Text(verbatim: u.name).font(JFont.display(21, .bold)).foregroundStyle(Color(L.ink)).lineLimit(1)
                    Text("@" + u.username).font(JFont.body(14)).foregroundStyle(Color(L.ink2))
                }
                Spacer(minLength: 0)
                JCircle(look: L, symbol: "gearshape", label: "إعدادات الأصدقاء") { sheet = .settings }
            }
            if let b = S.me?.bio, !b.isEmpty { Text(b).font(JFont.body(15)).foregroundStyle(Color(L.ink)).lineSpacing(4) }
            let st = lib.state
            HStack(spacing: 8) {
                JMeta(look: L, text: "\(st.finishedThisYear) هذه السنة", symbol: "books.vertical")
                if st.streak.cur > 0 { JMeta(look: L, text: Words.cnt(st.streak.cur, Words.days) + (st.streak.cur > 1 ? " متتالية" : ""), symbol: "flame") }
            }
            HStack(spacing: 10) {
                Button { sheet = .edit } label: { Label("تعديل ملفي", systemImage: "pencil").frame(maxWidth: .infinity) }.buttonStyle(JButtonStyle(look: L, small: true))
                Button { sheet = .quote } label: { Label("شارك اقتباسًا", systemImage: "quote.opening").frame(maxWidth: .infinity) }.buttonStyle(JButtonStyle(look: L, small: true))
            }
            Button { sheet = .profile(u.username) } label: { Label("صفحتي كما يراها أصدقائي", systemImage: "eye").frame(maxWidth: .infinity) }.buttonStyle(JButtonStyle(look: L, small: true))
        }
    }

    private func invite() async {
        busy = true
        defer { busy = false }
        do { SocialShare.link(try await S.inviteLink()) }
        catch let e as SocialError { ToastCenter.shared.show(e.message) } catch {}
    }

    private var requests: some View {
        JPanel {
            Text("طلبات الصداقة").font(JFont.display(17, .semibold)).foregroundStyle(Color(L.ink))
            ForEach(S.incoming) { u in
                HStack(spacing: 10) {
                    SocialAvatar(user: u, size: 38)
                    Button { sheet = .profile(u.username) } label: {
                        VStack(alignment: .leading, spacing: 0) {
                            Text(verbatim: u.name).font(JFont.body(15, .medium)).foregroundStyle(Color(L.ink))
                            Text("@" + u.username).font(JFont.body(12.5)).foregroundStyle(Color(L.ink2))
                        }
                    }.buttonStyle(.plain)
                    Spacer(minLength: 0)
                    Button("قبول") { Task { _ = await socialTry { try await S.act("accept", u.username) } } }.buttonStyle(JButtonStyle(look: L, primary: true, small: true))
                    Button("رفض") { Task { _ = await socialTry { try await S.act("decline", u.username) } } }.buttonStyle(JButtonStyle(look: L, small: true))
                }
            }
        }
    }

    // MARK: the feed

    @ViewBuilder private var feed: some View {
        if S.feed.isEmpty && !S.loaded {
            // the first read is on its way (or has failed): neither "no friends" nor "no activity" is true yet
            if S.offline && !S.loading {
                VStack(alignment: .leading, spacing: 10) {
                    Text(SocialError.offline.message).font(JFont.body(15)).foregroundStyle(Color(L.ink2))
                    Button("أعد المحاولة") { Task { await S.refreshAll() } }.buttonStyle(JButtonStyle(look: L, small: true))
                }.padding(.vertical, 20)
            } else {
                ProgressView().frame(maxWidth: .infinity).padding(.vertical, 30)
            }
        } else if S.feed.isEmpty {
            if S.offline {
                VStack(alignment: .leading, spacing: 10) {
                    Text(SocialError.offline.message).font(JFont.body(15)).foregroundStyle(Color(L.ink2))
                    Button("أعد المحاولة") { Task { await S.refreshAll() } }.buttonStyle(JButtonStyle(look: L, small: true))
                }.padding(.vertical, 20)
            } else {
            Text(S.friends.isEmpty ? "ما عندك أصدقاء بعد. أرسل دعوة لتشوفوا ما تقرؤون." : "ما فيه نشاط بعد. يظهر هنا ما يبدؤونه ويُنهونه ويقيّمونه.")
                .font(JFont.body(15)).foregroundStyle(Color(L.ink2)).padding(.vertical, 20)
            }
        } else {
            LazyVStack(alignment: .leading, spacing: 0) {
                ForEach(S.feed) { it in
                    FeedRow(item: it, like: { S.like(it) }) { sheet = .profile(it.user.username) }
                        .onAppear { if it.id == S.feed.last?.id { Task { await S.loadMoreFeed() } } }
                }
            }
        }
    }

    private var friendsList: some View {
        VStack(alignment: .leading, spacing: 0) {
            if S.friends.isEmpty { Text("لا أصدقاء بعد.").font(JFont.body(15)).foregroundStyle(Color(L.ink2)).padding(.vertical, 20) }
            ForEach(S.friends) { u in
                Button { sheet = .profile(u.username) } label: {
                    HStack(spacing: 12) {
                        SocialAvatar(user: u, size: 44)
                        VStack(alignment: .leading, spacing: 1) {
                            Text(verbatim: u.name).font(JFont.body(16, .medium)).foregroundStyle(Color(L.ink))
                            Text("@" + u.username).font(JFont.body(13)).foregroundStyle(Color(L.ink2))
                        }
                        Spacer(minLength: 0)
                        Image(systemName: "chevron.forward").font(.system(size: 13, weight: .semibold)).foregroundStyle(Color(L.ink2))
                    }
                    .frame(minHeight: 60).contentShape(Rectangle())
                }
                .buttonStyle(.plain)
                .overlay(alignment: .bottom) { Rectangle().fill(Color(L.line)).frame(height: 1) }
            }
            if !S.outgoing.isEmpty {
                JLabel(text: "طلبات أرسلتها").padding(.top, 16)
                ForEach(S.outgoing) { u in
                    HStack {
                        SocialAvatar(user: u, size: 36)
                        Text("@" + u.username).font(JFont.body(15)).foregroundStyle(Color(L.ink))
                        Spacer()
                        Button("إلغاء") { Task { _ = await socialTry { try await S.act("cancel", u.username) } } }.buttonStyle(JButtonStyle(look: L, small: true))
                    }
                    .padding(.vertical, 4)
                }
            }
        }
    }
}

// MARK: - a line of the feed

private struct FeedRow: View {
    let item: SocialFeedItem
    var like: (() -> Void)? = nil
    let open: () -> Void
    @Environment(\.look) private var L

    /// what happened, without a verb: a name does not say «بدأ» or «بدأت»
    private var what: String {
        switch item.type {
        case "started": return "بداية"
        case "finished": return "ختام"
        case "rated": return "تقييم"
        case "reviewed": return "مراجعة"
        default: return "اقتباس من"
        }
    }

    var body: some View {
        HStack(alignment: .top, spacing: 12) {
            Button(action: open) { SocialAvatar(user: item.user, size: 42) }.buttonStyle(.plain)
            VStack(alignment: .leading, spacing: 5) {
                HStack(alignment: .firstTextBaseline, spacing: 6) {
                    Text(item.mine ? "أنت".tr : item.user.name).font(JFont.body(15, .semibold)).foregroundStyle(Color(L.ink)).lineLimit(1)
                    Text(Words.ago(item.at)).font(JFont.body(12)).foregroundStyle(Color(L.ink2))
                }
                (Text(what.tr + " ").font(JFont.body(14.5)) + Text(verbatim: "«" + item.book.title + "»").font(JFont.body(14.5, .medium)))
                    .foregroundStyle(Color(L.ink)).fixedSize(horizontal: false, vertical: true)
                if item.rating > 0 && item.type != "quote" { StarsText(r: item.rating) }
                if !item.text.isEmpty {
                    Text(verbatim: item.text).font(item.type == "quote" ? JFont.quote(16) : JFont.body(15)).foregroundStyle(Color(L.ink)).lineSpacing(4)
                        .spoiler(item.spoiler)
                }
                heart
            }
            Spacer(minLength: 0)
            SocialCover(book: item.book, width: 40)
        }
        .padding(.vertical, 12)
        .overlay(alignment: .bottom) { Rectangle().fill(Color(L.line)).frame(height: 1) }
    }

    /// friends' lines take a heart; his own say who gave one
    @ViewBuilder private var heart: some View {
        if item.mine {
            if item.likes > 0 {
                Label { Text(verbatim: item.likers.joined(separator: "، ")).lineLimit(1) } icon: { Image(systemName: "heart.fill") }
                    .font(JFont.body(12.5)).foregroundStyle(Color(L.ink2)).padding(.top, 2)
            }
        } else if like != nil {
            Button { like?(); Haptics.play("sel") } label: {
                HStack(spacing: 5) {
                    Image(systemName: item.liked ? "heart.fill" : "heart").font(.system(size: 15, weight: .medium)).scaleEffect(item.liked ? 1.1 : 1)
                    if item.likes > 0 { Text(verbatim: "\(item.likes)").font(JFont.body(12.5, .medium)).monospacedDigit() }
                }
                .foregroundStyle(Color(item.liked ? L.danger : L.ink2))
                .frame(minWidth: 36, minHeight: 32, alignment: .leading)
                .contentShape(Rectangle())
                .animation(.spring(response: 0.3, dampingFraction: 0.5), value: item.liked)
            }
            .buttonStyle(.plain)
            .accessibilityLabel(item.liked ? "شيل إعجابك" : "أعجبني")
        }
    }
}

// MARK: - sign up and in

private struct SocialSignIn: View {
    @ObservedObject private var S = SocialStore.shared
    @Environment(\.look) private var L
    @State private var mode = "in"
    @State private var server = ""
    @State private var username = ""
    @State private var name = ""
    @State private var password = ""
    @State private var invite = ""
    @State private var ownerCode = ""
    @State private var busy = false
    @State private var error = ""
    @FocusState private var at: Int?

    var body: some View {
        VStack(alignment: .leading, spacing: 16) {
            Text("الأصدقاء").font(JFont.display(22, .bold)).foregroundStyle(Color(L.ink))
            SettingsNote("شوف ما يقرأه أصدقاؤك وتقييماتهم، واعرض لهم ما تقرؤه أنت. لا يُرفع أي ملف: فقط عنوان الكتاب والمؤلف وحالته وتقييمك ومراجعتك وما تختار مشاركته، وكل كتاب تقدر تخفيه.")
            if !S.waitingInvite.isEmpty {
                VStack(alignment: .leading, spacing: 8) {
                    JLabel(text: "سيرفر الدعوة")
                    Text(S.server).font(JFont.body(15, .semibold)).foregroundStyle(Color(L.ink)).textSelection(.enabled)
                        .environment(\.layoutDirection, .leftToRight)
                    Button("ليس هذا السيرفر؟ امسح الدعوة والعنوان") { server = ""; invite = ""; S.clearJoin() }
                        .font(JFont.body(14, .medium)).foregroundStyle(Color(L.danger))
                }
                .padding(12).frame(maxWidth: .infinity, alignment: .leading)
                .background(RoundedRectangle(cornerRadius: 12, style: .continuous).fill(Color(L.surface2)))
            }
            if !invite.isEmpty {
                Label("معك دعوة صديق: أنشئ حسابك وتصيرون أصدقاء مباشرة.", systemImage: "person.2").font(JFont.body(14.5, .medium)).foregroundStyle(Color(L.accentInk))
            }
            JSeg(options: [("in", "دخول"), ("up", "حساب جديد")], value: $mode)
            // while an invite waits, the server is the invite's (shown above, with its clear button), not editable
            if S.waitingInvite.isEmpty && (SocialServer.defaultURL.isEmpty || server.isEmpty) {
                SocialField(label: "عنوان سيرفر الأصدقاء", text: $server, placeholder: "https://jalees.example.com", latin: true, next: { at = 2 }, focus: $at, id: 1)
            }
            SocialField(label: "اسم المستخدم", text: $username, placeholder: "abdullah", latin: true, next: { at = mode == "up" ? 3 : 4 }, focus: $at, id: 2)
            if mode == "up" { SocialField(label: "الاسم الظاهر", text: $name, placeholder: "عبدالله", next: { at = 4 }, focus: $at, id: 3) }
            SocialField(label: "كلمة السر", text: $password, secure: true, latin: true, next: { at = nil; if !username.isEmpty && !password.isEmpty && !busy { Task { await go() } } }, focus: $at, id: 4)
            if mode == "up" && invite.isEmpty { SocialField(label: "رمز الدعوة (إن كان عندك)", text: $invite, latin: true) }
            if mode == "up" && invite.isEmpty { SocialField(label: "رمز المالك (لأول حساب على السيرفر فقط)", text: $ownerCode, secure: true, latin: true) }
            if !error.isEmpty { Text(error).font(JFont.body(14)).foregroundStyle(Color(L.danger)) }
            Button { Task { await go() } } label: { Text(busy ? "لحظة…" : (mode == "up" ? "إنشاء الحساب" : "دخول")).frame(maxWidth: .infinity) }
                .buttonStyle(JButtonStyle(look: L, primary: true)).disabled(busy || username.isEmpty || password.isEmpty)
        }
        .task(id: S.waitingInvite) {
            server = S.server
            if !S.waitingInvite.isEmpty { invite = S.waitingInvite; mode = "up" }
        }
        .onAppear { if server.isEmpty { server = S.server } }
    }

    private func go() async {
        busy = true; error = ""
        defer { busy = false }
        let server = S.waitingInvite.isEmpty ? self.server : S.server
        do {
            if mode == "up" { try await S.signUp(server: server, username: username, name: name, password: password, invite: invite, ownerCode: ownerCode) }
            else { try await S.signIn(server: server, username: username, password: password, invite: invite) }
            S.clearWaitingInvite()
            password = ""
        } catch let e as SocialError { self.error = e.message } catch { self.error = "تعذّر الطلب." }
    }
}

// MARK: - someone's page (a friend's, or mine as friends see it)

private struct FriendProfileSheet: View {
    let username: String
    @ObservedObject private var S = SocialStore.shared
    @Environment(\.look) private var L
    @Environment(\.dismiss) private var dismiss
    @State private var p: SocialProfile?
    @State private var failed = ""
    @State private var askBlock = false

    var body: some View {
        JSheet(title: p?.user.name ?? "@" + username) {
            if let p = p { content(p) }
            else if !failed.isEmpty { Text(failed).font(JFont.body(15)).foregroundStyle(Color(L.ink2)) }
            else { ProgressView().frame(maxWidth: .infinity).padding(.top, 40) }
        }
        .task { await load() }
        .confirmationDialog("حظر @\(username)؟", isPresented: $askBlock, titleVisibility: .visible) {
            Button("حظر", role: .destructive) { Task { if await socialTry({ try await S.act("block", username) }) { dismiss() } } }
            Button("إلغاء", role: .cancel) {}
        } message: { Text("لا يرى كلٌّ منكما الآخر، وتنتهي الصداقة.") }
    }

    private func load() async {
        do { p = try await S.profile(username) }
        catch let e as SocialError { failed = e.message } catch { failed = "تعذّر التحميل." }
    }

    private func act(_ what: String) { Task { _ = await socialTry { try await S.act(what, username) }; await load() } }

    @ViewBuilder private func content(_ p: SocialProfile) -> some View {
        HStack(spacing: 14) {
            SocialAvatar(user: p.user, size: 72)
            VStack(alignment: .leading, spacing: 3) {
                Text(verbatim: p.user.name).font(JFont.display(22, .bold)).foregroundStyle(Color(L.ink))
                Text("@" + p.user.username).font(JFont.body(14)).foregroundStyle(Color(L.ink2))
            }
            Spacer(minLength: 0)
        }
        if !p.bio.isEmpty { Text(p.bio).font(JFont.body(15)).foregroundStyle(Color(L.ink)).lineSpacing(4) }
        relation(p)
        if !p.visible {
            Text("صفحة القراءة تظهر لأصدقاء هذا الحساب فقط.").font(JFont.body(15)).foregroundStyle(Color(L.ink2))
        } else if p.hidden {
            Text("القراءة مخفية عن الأصدقاء.").font(JFont.body(15)).foregroundStyle(Color(L.ink2))
        } else {
            reading(p)
        }
    }

    @ViewBuilder private func relation(_ p: SocialProfile) -> some View {
        switch p.relation {
        case "none": Button { act("request") } label: { Label("أضف صديقًا", systemImage: "person.badge.plus").frame(maxWidth: .infinity) }.buttonStyle(JButtonStyle(look: L, primary: true))
        case "outgoing": Button { act("cancel") } label: { Text("إلغاء الطلب").frame(maxWidth: .infinity) }.buttonStyle(JButtonStyle(look: L))
        case "incoming":
            HStack {
                Button { act("accept") } label: { Text("قبول").frame(maxWidth: .infinity) }.buttonStyle(JButtonStyle(look: L, primary: true))
                Button { act("decline") } label: { Text("رفض").frame(maxWidth: .infinity) }.buttonStyle(JButtonStyle(look: L))
            }
        case "friend":
            HStack {
                Button { act("remove") } label: { Text("إزالة من الأصدقاء").frame(maxWidth: .infinity) }.buttonStyle(JButtonStyle(look: L, small: true))
                Button { askBlock = true } label: { Text("حظر").frame(maxWidth: .infinity) }.buttonStyle(JButtonStyle(look: L, small: true))
            }
        default: EmptyView()
        }
    }

    @ViewBuilder private func reading(_ p: SocialProfile) -> some View {
        if let s = p.stats {
            JPanel {
                HStack {
                    stat(s["booksYear"] ?? 0, "هذه السنة")
                    stat(s["streak"] ?? 0, "يوم متتالي")
                    stat((s["minutes"] ?? 0) / 60, "ساعة قراءة")
                    stat(s["pages"] ?? 0, "صفحة")
                }
            }
        }
        if !p.favs.isEmpty { shelf("المفضّلة", p.favs) }
        if !p.reading.isEmpty { shelf("القراءة الحالية", p.reading) }
        if !p.finished.isEmpty { shelf("كتب منتهية", p.finished) }
        if p.ratings.contains(where: { $0 > 0 }) { histogram(p.ratings) }
        if !p.reviews.isEmpty {
            Text("المراجعات").font(JFont.display(18, .semibold)).foregroundStyle(Color(L.ink))
            ForEach(p.reviews) { r in
                VStack(alignment: .leading, spacing: 4) {
                    HStack { Text("«" + r.title + "»").font(JFont.body(15, .semibold)).foregroundStyle(Color(L.ink)); Spacer(); if r.rating > 0 { StarsText(r: r.rating) } }
                    Text(verbatim: r.text).font(JFont.body(15)).foregroundStyle(Color(L.ink)).lineSpacing(4).spoiler(r.spoiler)
                }
                .padding(.vertical, 6)
            }
        }
        ForEach(p.lists.indices, id: \.self) { i in
            VStack(alignment: .leading, spacing: 4) {
                Text(p.lists[i].name).font(JFont.display(16, .semibold)).foregroundStyle(Color(L.ink))
                Text(p.lists[i].books.map(\.title).joined(separator: " · ")).font(JFont.body(14)).foregroundStyle(Color(L.ink2)).lineSpacing(3)
            }
        }
        if !p.activity.isEmpty {
            Text("آخر النشاط").font(JFont.display(18, .semibold)).foregroundStyle(Color(L.ink))
            ForEach(p.activity) { a in FeedRow(item: a) {} }
        }
    }

    private func stat(_ n: Int, _ label: String) -> some View {
        VStack(spacing: 2) {
            Text("\(n)").font(JFont.display(20, .bold)).foregroundStyle(Color(L.ink)).monospacedDigit()
            Text(label).font(JFont.body(11.5)).foregroundStyle(Color(L.ink2)).multilineTextAlignment(.center)
        }.frame(maxWidth: .infinity)
    }

    private func shelf(_ title: String, _ books: [SocialBookRef]) -> some View {
        VStack(alignment: .leading, spacing: 8) {
            Text(title).font(JFont.display(18, .semibold)).foregroundStyle(Color(L.ink))
            ScrollView(.horizontal, showsIndicators: false) {
                HStack(alignment: .top, spacing: 10) {
                    ForEach(books) { b in
                        VStack(alignment: .leading, spacing: 4) {
                            SocialCover(book: b, width: 76)
                            if b.rating > 0 { StarsText(r: b.rating) }
                        }
                    }
                }
            }
        }
    }

    private func histogram(_ r: [Int]) -> some View {
        let top = Double(max(1, r.max() ?? 1))
        return VStack(alignment: .leading, spacing: 8) {
            Text("توزيع التقييمات").font(JFont.display(18, .semibold)).foregroundStyle(Color(L.ink))
            HStack(alignment: .bottom, spacing: 5) {
                ForEach(r.indices, id: \.self) { i in
                    RoundedRectangle(cornerRadius: 3).fill(Color(L.primary)).frame(height: max(3, 56 * Double(r[i]) / top)).frame(maxWidth: .infinity)
                }
            }
            .frame(height: 58, alignment: .bottom)
            HStack { Text("½★").font(JFont.body(12)); Spacer(); Text("5★").font(JFont.body(12)) }.foregroundStyle(Color(L.ink2))
        }
    }
}

// MARK: - add a friend

private struct AddFriendSheet: View {
    @ObservedObject private var S = SocialStore.shared
    @Environment(\.look) private var L
    @State private var username = ""
    @State private var code = ""
    @State private var note = ""

    var body: some View {
        JSheet(title: "أضف صديقًا") {
            SocialField(label: "اسم المستخدم", text: $username, placeholder: "friend_name", latin: true)
            Button("أرسل الطلب") {
                Task {
                    do { try await S.request(username); note = "أُرسل الطلب إلى @\(username)"; username = "" }
                    catch let e as SocialError { note = e.message } catch {}
                }
            }.buttonStyle(JButtonStyle(look: L, primary: true)).disabled(username.isEmpty)
            Divider()
            SocialField(label: "أو رمز دعوة وصلك", text: $code, latin: true)
            Button("استخدم الرمز") {
                Task {
                    do { let f = try await S.redeem(code); note = "صرت صديق \(f.name)"; code = "" }
                    catch let e as SocialError { note = e.message } catch {}
                }
            }.buttonStyle(JButtonStyle(look: L)).disabled(code.isEmpty)
            if !note.isEmpty { Text(note).font(JFont.body(14.5)).foregroundStyle(Color(L.ink2)) }
        }
    }
}

// MARK: - my profile

private struct ProfileEditSheet: View {
    @ObservedObject private var S = SocialStore.shared
    @ObservedObject private var lib = Library.shared
    @Environment(\.look) private var L
    @Environment(\.dismiss) private var dismiss
    @State private var name = ""
    @State private var bio = ""
    @State private var favs: [(String, String)] = []
    @State private var picked: PhotosPickerItem?
    @State private var error = ""
    @State private var loaded = false

    var body: some View {
        JSheet(title: "ملفي", action: (label: "حفظ", run: { Task { await save() } })) {
            if let u = S.me?.user {
                HStack(spacing: 14) {
                    SocialAvatar(user: u, size: 72)
                    VStack(alignment: .leading, spacing: 8) {
                        PhotosPicker(selection: $picked, matching: .images) { Label("صورة", systemImage: "photo") }.buttonStyle(JButtonStyle(look: L, small: true))
                        if u.av > 0 { Button("إزالة الصورة") { Task { await S.removeAvatar() } }.font(JFont.body(13.5)).foregroundStyle(Color(L.danger)) }
                    }
                }
            }
            SocialField(label: "الاسم الظاهر", text: $name)
            VStack(alignment: .leading, spacing: 6) {
                JLabel(text: "نبذة")
                TextField("", text: $bio, axis: .vertical).lineLimit(2...5).font(JFont.body(16)).foregroundStyle(Color(L.ink))
                    .padding(12).background(RoundedRectangle(cornerRadius: 12, style: .continuous).fill(Color(L.surface2)))
            }
            VStack(alignment: .leading, spacing: 8) {
                JLabel(text: "كتبي المفضلة (حتى 4)")
                ForEach(favs.indices, id: \.self) { i in
                    HStack {
                        Text(favs[i].0).font(JFont.body(15)).foregroundStyle(Color(L.ink)).lineLimit(1)
                        Spacer()
                        Button { favs.remove(at: i) } label: { Image(systemName: "xmark.circle.fill").foregroundStyle(Color(L.ink2)) }.buttonStyle(.plain)
                    }
                }
                if favs.count < 4 {
                    Menu {
                        ForEach(lib.state.books.filter { b in !b.title.isEmpty && !favs.contains { $0.0 == b.title } }.prefix(80)) { b in
                            Button(b.title) { favs.append((b.title, b.author)) }
                        }
                    } label: { Label("أضف من مكتبتي", systemImage: "plus") }.buttonStyle(JButtonStyle(look: L, small: true))
                }
            }
            if !error.isEmpty { Text(error).font(JFont.body(14)).foregroundStyle(Color(L.danger)) }
        }
        .onAppear {
            guard !loaded, let m = S.me else { return }
            loaded = true
            name = m.user.name; bio = m.bio; favs = m.favs.map { ($0.title, $0.author) }
        }
        .onChange(of: picked) { it in
            guard let it = it else { return }
            Task {
                if let d = try? await it.loadTransferable(type: Data.self), let img = UIImage(data: d) {
                    do { try await S.uploadAvatar(img) } catch let e as SocialError { error = e.message } catch {}
                }
            }
        }
    }

    private func save() async {
        do { try await S.saveProfile(name: name, bio: bio, favs: favs); dismiss() }
        catch let e as SocialError { error = e.message } catch {}
    }
}

// MARK: - settings

private struct SocialSettingsSheet: View {
    @ObservedObject private var S = SocialStore.shared
    @Environment(\.look) private var L
    @Environment(\.dismiss) private var dismiss
    @State private var old = ""
    @State private var new = ""
    @State private var note = ""
    @State private var askDelete = false
    @State private var delPass = ""

    var body: some View {
        JSheet(title: "إعدادات الأصدقاء") {
            SettingsNote("السيرفر: " + S.server)
            JSwitchRow(title: "شارك قراءتي", sub: "إن أوقفتها لا يُرسل شيء، ولا يرى أصدقاؤك قراءتك.",
                       on: Binding(get: { S.shareReading }, set: { S.setShare($0) }))
            if S.shareReading {
                JLabel(text: "وش يشوفون")
                ForEach(SocialParts.all, id: \.0) { k, title, sub in
                    JSwitchRow(title: title, sub: sub, on: Binding(get: { S.me?.vis[k] ?? true }, set: { S.setVis(k, $0) }))
                }
            }
            JSwitchRow(title: "أرقامي (كتب السنة والسلسلة والدقائق)", on: Binding(get: { S.me?.shareStats ?? true }, set: { S.setShareStats($0) }))
            JSwitchRow(title: "قوائمي", sub: "قوائم المكتبة بدون الكتب الخاصة.", on: Binding(get: { S.shareLists }, set: { S.setShareLists($0) }))
            SettingsNote("كتاب واحد تخفيه من صفحته: «إخفاء عن الأصدقاء». لا يُرسل منه شيء إلى السيرفر.")
            if !S.blocked.isEmpty {
                Divider()
                JLabel(text: "المحظورون")
                ForEach(S.blocked) { u in
                    HStack(spacing: 10) {
                        SocialAvatar(user: u, size: 34)
                        VStack(alignment: .leading, spacing: 0) {
                            Text(verbatim: u.name).font(JFont.body(15, .medium)).foregroundStyle(Color(L.ink)).lineLimit(1)
                            Text("@" + u.username).font(JFont.body(12.5)).foregroundStyle(Color(L.ink2))
                        }
                        Spacer(minLength: 0)
                        Button("إلغاء الحظر") { Task { _ = await socialTry { try await S.unblock(u.username) } } }.buttonStyle(JButtonStyle(look: L, small: true))
                    }
                }
            }
            Divider()
            JLabel(text: "تغيير كلمة السر")
            SocialField(label: "الحالية", text: $old, secure: true, latin: true)
            SocialField(label: "الجديدة", text: $new, secure: true, latin: true)
            Button("غيّر") {
                Task {
                    do { try await S.changePassword(old: old, new: new); note = "تغيّرت كلمة السر"; old = ""; new = "" }
                    catch let e as SocialError { note = e.message } catch {}
                }
            }.buttonStyle(JButtonStyle(look: L, small: true)).disabled(old.isEmpty || new.isEmpty)
            if !note.isEmpty { Text(note).font(JFont.body(14)).foregroundStyle(Color(L.ink2)) }
            Divider()
            Button { Task { await S.signOut(); dismiss() } } label: { Text("تسجيل الخروج").frame(maxWidth: .infinity) }.buttonStyle(JButtonStyle(look: L))
            Button { askDelete = true } label: { Text("حذف حسابي وكل ما فيه من السيرفر").frame(maxWidth: .infinity).foregroundStyle(Color(L.danger)) }.buttonStyle(JButtonStyle(look: L))
        }
        .alert("حذف الحساب؟", isPresented: $askDelete) {
            SecureField("كلمة السر", text: $delPass)
            Button("حذف نهائي", role: .destructive) {
                Task {
                    do { try await S.deleteAccount(password: delPass); dismiss() }
                    catch let e as SocialError { note = e.message } catch {}
                    delPass = ""
                }
            }
            Button("إلغاء", role: .cancel) { delPass = "" }
        } message: { Text("يُحذف حسابك وكل ما أرسلته ولا يمكن التراجع. كتبك في جليس تبقى.") }
        .task { await S.refreshBlocks() }
    }
}

// MARK: - a quote chosen to share

private struct ShareQuoteSheet: View {
    @ObservedObject private var lib = Library.shared
    @Environment(\.look) private var L
    @Environment(\.dismiss) private var dismiss
    @State private var bookID: String?

    var body: some View {
        let books = lib.state.books.filter { !$0.quotes.isEmpty && !$0.raw.bool("socialPrivate") }
        JSheet(title: "شارك اقتباسًا", subtitle: bookID.flatMap { lib.state.book($0)?.title }) {
            if let id = bookID, let b = lib.state.book(id) {
                Button { bookID = nil } label: { Label("كل الكتب", systemImage: "chevron.backward") }.font(JFont.body(14)).foregroundStyle(Color(L.primary))
                ForEach(b.quotes) { q in
                    Button {
                        SocialStore.shared.shareQuote(title: b.title, author: b.author, text: q.text)
                        ToastCenter.shared.show("شاركته مع أصدقائك")
                        dismiss()
                    } label: {
                        Text(verbatim: q.text).font(JFont.quote(16)).foregroundStyle(Color(L.ink)).lineSpacing(4).multilineTextAlignment(.leading).frame(maxWidth: .infinity, alignment: .leading)
                            .padding(12).background(RoundedRectangle(cornerRadius: 12, style: .continuous).fill(Color(L.surface2)))
                    }.buttonStyle(.plain)
                }
            } else if books.isEmpty {
                Text("ما عندك اقتباسات في كتب غير خاصة.").font(JFont.body(15)).foregroundStyle(Color(L.ink2))
            } else {
                ForEach(books) { b in JMenuRow(icon: "book", title: b.title, sub: b.author, count: b.quotes.count) { bookID = b.id } }
            }
        }
    }
}

// MARK: - on a book's page: keep this book from friends

struct SocialBookRow: View {
    let bookID: String
    @ObservedObject private var S = SocialStore.shared
    @ObservedObject private var lib = Library.shared

    var body: some View {
        if S.signedIn && S.shareReading {
            JSwitchRow(title: "إخفاء هذا الكتاب عن الأصدقاء", sub: "لا يُرسل منه شيء إلى السيرفر: لا في ملفك ولا نشاطك ولا قوائمك ولا أرقامك.",
                       on: Binding(get: { lib.state.book(bookID)?.raw.bool("socialPrivate") ?? false },
                                   set: { v in Library.shared.changeBook(bookID) { $0.raw.set("socialPrivate", v) } }))
        }
    }
}
