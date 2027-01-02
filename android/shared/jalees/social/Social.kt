package jalees.social

import androidx.compose.runtime.*
import androidx.compose.ui.graphics.ImageBitmap
import jalees.app.Nav
import jalees.app.Tab
import jalees.base.*
import jalees.data.*
import jalees.goals.*
import jalees.library.BookLayer
import jalees.novels.Db
import jalees.novels.Novels
import jalees.novels.secrets
import jalees.novels.secs
import jalees.ui.*
import kotlinx.coroutines.*
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.util.Base64

// what the server sends

class Friend(private val o: JObj) { val username = o.str("username"); val name = o.str("name").ifEmpty { username }; val av = o.int("av"); /** what this friend reads now, and when it was last heard of */ val now = o.optObj("now")?.let(::BookRef); val at = o.num("at"); override fun equals(other: Any?) = other is Friend && Json.write(other.o) == Json.write(o); override fun hashCode() = username.hashCode() }
class BookRef(o: JObj) { val key = o.str("key"); val title = o.str("title"); val author = o.str("author"); val rating = o.num("rating"); val hue = o.optNum("hue"); val status = o.str("status"); val text = o.str("text"); val spoiler = o.bool("spoiler"); val place = o.str("place"); val pct = o.num("pct"); val cover = o.str("cover") }
/** a book a friend sent him */
class Rec(o: JObj) { val id = o.str("id"); val book = BookRef(o.obj("book")); val text = o.str("text"); val user = Friend(o.obj("user")) }
/** one book read together («read»), or who reads more until a day */
class Club(o: JObj) { class Member(o: JObj) { val user = Friend(o.obj("user")); val mine = o.bool("mine"); val status = o.str("status"); val pct = o.num("pct"); val place = o.str("place"); val score = o.int("score") }
    val id = o.str("id"); val kind = o.str("kind"); val name = o.str("name"); val by = o.str("by"); val end = o.str("end"); val book = o.optObj("book")?.let(::BookRef); val goal = o.int("goal"); val notes = o.int("notes"); /** he was asked and has not answered */ val asked = o.str("state") == "invited"; val members = o.objs("members").map { Member(it) }; val invited = o.objs("invited").map(::Friend)
    /** days left, today counted; null without an end, 0 once it is over */
    val left: Int? get() { val e = Words.fromIso(end) ?: return null; val t = Words.fromIso(Words.dkey(now())) ?: return null; return maxOf(0, Math.round((e - t) / 86_400_000).toInt() + 1) }
    companion object { val units = mapOf("minutes" to Words.minutes, "chapters" to Measure.Chapter.forms, "pages" to Measure.Page.forms, "books" to Words.books) } }
/** a word one of them left at a chapter; [text] null: he has not reached it, and is not told what it says */
class ClubNote(o: JObj) { val id = o.str("id"); val at = o.num("at"); val n = o.num("n"); val label = o.str("label"); val text = o.optStr("text"); val user = Friend(o.obj("user")); val mine = o.bool("mine") }
/** [type]: started, finished, rated, reviewed, quote */
data class FeedItem(val o: JObj) { val id get() = o.str("id"); val type get() = o.str("type"); val at get() = o.num("at"); val book by lazy { BookRef(o.obj("book")) }; val rating get() = o.num("rating"); val text get() = o.str("text"); val spoiler get() = o.bool("spoiler"); val user by lazy { Friend(o.obj("user")) }; val mine get() = o.bool("mine"); val likes get() = o.int("likes"); val liked get() = o.bool("liked"); val likers get() = o.strs("likers") }
class Me(val o: JObj) { val user = Friend(o); val bio = o.str("bio"); val share = o.bool("share", true); val stats = o.bool("shareStats", true); /** what friends see, part by part; one not named is seen */ val vis = o.obj("vis"); val favs = o.objs("favs").map(::BookRef) }
class Profile(val o: JObj) { private val u = o.obj("user"); val user = Friend(u); val relation = u.str("relation", "none"); val bio = u.str("bio"); val favs = u.objs("favs").map(::BookRef); val stats = u.optObj("stats"); val hidden = u.bool("hidden"); val visible get() = relation == "self" || relation == "friend"; fun refs(k: String) = o.objs(k).map(::BookRef); val ratings = o.arr("ratings").mapNotNull { (it as? Number)?.toInt() }; val lists = o.objs("lists").map { it.str("name") to it.objs("books").map { b -> b.str("title") } }; val activity = o.objs("activity").map(::FeedItem) }

/** «الأصدقاء» (SocialClient.swift): once signed in everything happens by itself: library changes become events in an outbox, sent with growing waits, and the screens only read the state. */
@Stable object Social {
    /** (the tests put their own) -1: no connection */
    var wire: suspend (method: String, url: String, body: String?, token: String?) -> Pair<Int, ByteArray> = { m, u, b, t -> withContext(Dispatchers.IO) { try { (URL(u).openConnection() as HttpURLConnection).run { try { connectTimeout = 15_000; readTimeout = 20_000; requestMethod = m; if (t != null) setRequestProperty("Authorization", "Bearer $t"); if (b != null) { doOutput = true; setRequestProperty("Content-Type", "application/json"); outputStream.use { it.write(b.toByteArray()) } }; val c = responseCode; c to ((if (c >= 400) errorStream else inputStream)?.use { it.readBytes() } ?: ByteArray(0)) } finally { disconnect() } } } catch (_: IOException) { -1 to ByteArray(0) } } }
    private suspend fun raw(m: String, path: String, body: JObj?, token: String?, server: String): ByteArray { if (server.isEmpty()) throw SocialError("noServer"); val (c, d) = wire(m, server + path, body?.let(Json::write), token); if (c == 200) return d; if (c == -1) throw SocialError("offline"); val e = Json.obj(d.toString(Charsets.UTF_8))?.str("error") ?: ""; if (c == 401 && e == "auth") throw SocialError("auth"); throw SocialError(e.ifEmpty { "$c" }, c == 400) }
    private suspend fun api(m: String, path: String, body: JObj? = null, t: String? = token, s: String = server): JObj = Json.obj(raw(m, path, body, t, s).toString(Charsets.UTF_8)) ?: emptyMap()
    /** a call of his account; an ended session signs him out here */
    private suspend fun call(m: String, path: String, body: JObj? = null): JObj = try { api(m, path, body) } catch (e: SocialError) { if (e.code == "auth") out(); throw e }

    var on by mutableStateOf(false); private set; var me by mutableStateOf<Me?>(null); private set; var friends by mutableStateOf(emptyList<Friend>()); private set; var incoming by mutableStateOf(emptyList<Friend>()); private set; var outgoing by mutableStateOf(emptyList<Friend>()); private set; var feed by mutableStateOf(emptyList<FeedItem>()); private set; var recs by mutableStateOf(emptyList<Rec>()); private set; var clubs by mutableStateOf(emptyList<Club>()); private set; var blocked by mutableStateOf(emptyList<Friend>()); private set
    var loading by mutableStateOf(false); private set; var loaded by mutableStateOf(false); private set; var offline by mutableStateOf(false); private set; var waitingToSend by mutableIntStateOf(0); private set
    /** an invite link waiting for his yes: any app can open a wird:// link */
    var join by mutableStateOf<SocialLink?>(null)
    private val token get() = secrets.get("social.token")
    var server: String get() = SocialServer.normal(Db.get("social.url") ?: ""); set(v) { Db.set("social.url", SocialServer.normal(v)) }
    val username get() = Db.get("social.user") ?: ""
    var turn by mutableIntStateOf(0); private set
    val sharing: Boolean get() { turn; return Db.get("social.share") != "0" }; val sharingLists: Boolean get() { turn; return Db.get("social.lists") != "0" }
    /** something of the friends' waits for him (a dot on the tab) */
    val waiting get() = if (on) incoming.size + recs.size + clubs.count { it.asked } else 0

    // what is kept on this phone, apart from the library (a backup does not carry it)

    private var box = Outbox(); private var snaps: Map<String, JObj> = emptyMap(); private var disk: JObj = emptyMap()
    private fun persist() { waitingToSend = box.events.size; Db.set("social.disk", Json.write(disk + jobj("outbox" to box.json, "snaps" to snaps))) }
    private fun put(vararg p: Pair<String, Any?>) { disk = disk.with(*p).filterValues { it != null } }
    private fun wipe() { box = Outbox(); snaps = emptyMap(); disk = emptyMap(); persist() }
    private var started = false
    fun start() { if (started || !Db.open) return; started = true; val o = Json.obj(Db.get("social.disk") ?: "") ?: emptyMap(); box = Outbox(o.obj("outbox")); snaps = o.obj("snaps").let { s -> s.keys.associateWith { s.obj(it) } }; disk = o.without("outbox", "snaps"); waitingToSend = box.events.size; on = token != null && server.isNotEmpty(); if (on) { changed(); flush() } }
    fun forget() { started = false; on = false; me = null; clear(); box = Outbox(); snaps = emptyMap(); disk = emptyMap(); retry?.cancel() }
    private fun clear() { friends = emptyList(); incoming = emptyList(); outgoing = emptyList(); feed = emptyList(); recs = emptyList(); clubs = emptyList(); blocked = emptyList(); loaded = false; offline = false }
    private var seen = 0.0
    fun front() { if (!on) return; flush(); if (secs() - seen > 30) ui.launch { refresh() } }

    // the library → the outbox

    /** a web novel's cover at its own site, for friends who don't have it («» for anything else) */
    private fun cover(b: Book): String { val n = b.novel ?: return ""; if (n.isEpub) return ""; return Novels.list.firstOrNull { it.id == n.novelID }?.cover?.takeIf { it.startsWith("https://") && it.length < 280 } ?: "" }
    fun changed() { if (!on || !sharing) return; val new = SocialEvents.snaps(Library.state, ::cover); val l = SocialEvents.diff(snaps, new, !disk.bool("baselined"), now()); put("baselined" to true); snaps = new; l.forEach(box::add); persist(); if (l.isNotEmpty() || box.events.isNotEmpty()) flush() }
    /** a quote he chose to share; a private book's is never sent */
    fun quote(title: String, author: String, text: String): Boolean { if (!on || !sharing || text.isBlank()) return false; val k = SocialEvents.key(title, author); if (Library.state.books.any { it.raw.bool("socialPrivate") && SocialEvents.key(it.title, it.author) == k }) return false; box.add(jobj("cid" to uid(), "type" to "quote", "at" to now(), "book" to jobj("title" to title, "author" to author), "text" to text)); persist(); flush(); return true }

    // the outbox → the server

    private var sending = false; private var retry: Job? = null; private var wake: Double? = null
    private fun wakeAt(t: Double) { wake = minOf(wake ?: t, t) }
    fun flush() { if (!on || sending) return; sending = true; ui.launch { try { send() } finally { sending = false; again() } } }
    suspend fun send() { val t = token; if (t == null) { out(); return }; if (secs() < box.nextTry) return; wake = null
        // the switches first: no event goes while the server's idea of them is out of date
        for ((k, s) in listOf("share" to "pendingShare", "shareStats" to "pendingStats")) { if (disk[s] == null) continue; val v = disk.bool(s); try { api("PUT", "/me", jobj(k to v)) } catch (e: SocialError) { if (e.code == "auth") out() else { box.failed(secs()); persist() }; return }; if (disk[s] != null && disk.bool(s) == v) put(s to null); persist() }
        var n = 40; while (on && box.ready(secs())) { val b = box.batch(n); val ids = b.map { it.str("cid") }.toSet()
            try { api("POST", "/sync", jobj("events" to b)); box.sent(ids); n = 40 } catch (e: SocialError) { when { e.code == "auth" -> { out(); return }
                // the server will never take this as it is: a lone event goes, a bigger batch is cut in halves to find it
                e.bad && e.code.startsWith("bad_") -> if (b.size == 1) box.sent(ids) else n = maxOf(1, b.size / 2); e.code == "too_big" && b.size > 1 -> n = maxOf(1, b.size / 2); else -> box.failed(secs()) } }; persist() }
        if (on && box.events.isEmpty()) numbers() }
    private fun again() { retry?.cancel(); if (!on) return; var at: Double? = if (box.events.isNotEmpty() || disk["pendingShare"] != null || disk["pendingStats"] != null) box.nextTry else null; wake?.let { at = minOf(at ?: it, it) }; val w = at ?: return; retry = ui.launch { delay((maxOf(5.0, w - secs()).coerceAtMost(3600.0) * 1000).toLong()); flush() } }
    /** his library without the books he keeps from friends */
    private val shared: AppState get() { val st = Library.state; val h = st.books.filter { it.raw.bool("socialPrivate") }.map { it.id }.toSet(); return if (h.isEmpty()) st else st.copy(books = st.books.filter { it.id !in h }, sessions = st.sessions.filter { it.bookId !in h }) }
    /** The numbers and lists on his page when they changed (the numbers at most every two minutes; a change inside that wait goes when it ends). */
    private suspend fun numbers() { if (!sharing) return; val st = shared; suspend fun tell(path: String, b: JObj): Boolean { return try { api("PUT", path, b); true } catch (e: SocialError) { if (e.code == "auth") out() else { box.failed(secs()); wakeAt(box.nextTry) }; false } }
        val s = jobj("booksYear" to st.finishedThisYear, "booksTotal" to st.books.count { it.everDone }, "pages" to st.unitsRead("page").toInt(), "minutes" to st.totalMin.toInt(), "streak" to st.streak.cur); val sig = Json.write(s); if (sig != disk.str("statsSig")) { if (secs() - disk.num("statsAt") > 120) { if (tell("/me/stats", s)) put("statsSig" to sig, "statsAt" to secs()) else if (!on) return } else wakeAt(disk.num("statsAt") + 120) }
        days(st); val l = if (!sharingLists) emptyList() else st.books.flatMap { it.cols }.distinct().take(20).mapNotNull { c -> val b = st.books.filter { c in it.cols && it.title.isNotEmpty() }; if (b.isEmpty()) null else jobj("id" to c, "name" to listName(st, c), "books" to b.take(100).map { jobj("title" to it.title, "author" to it.author) }) }; val ls = Json.write(l); if (ls != disk.str("listsSig", "[]")) if (tell("/me/lists", jobj("lists" to l))) put("listsSig" to ls); persist() }
    private fun listName(st: AppState, c: String) = st.settings.raw.obj("colEmoji").str(c).let { if (it.isEmpty()) c else "$it $c" }
    /** each day's reading, only while there is a challenge to count it for; true when the server got something new */
    private suspend fun days(st: AppState): Boolean { if (clubs.none { it.kind != "read" && !it.asked && (it.left ?: 1) > 0 }) return false; val d = SocialEvents.days(st, now() - 45 * 86_400_000.0).toSortedMap(); val s = Json.write(d); if (s == disk.str("daysSig")) return false; return try { api("PUT", "/me/days", jobj("days" to d)); put("daysSig" to s); true } catch (_: SocialError) { false } }

    // his account

    private suspend fun began(r: JObj, u: String) { val t = r.str("token"); if (t.isEmpty()) throw SocialError("keychain"); secrets.set("social.token", t); if (secrets.get("social.token") != t) throw SocialError("keychain"); Db.set("social.user", u.lowercase()); me = Me(r.obj("me")); on = true; val code = disk.str("invite"); wipe(); if (code.isNotEmpty()) put("invite" to code)
        // off on this phone: the server must hear it before anything else
        if (!sharing) { put("pendingShare" to false); persist() }; changed(); flush(); refresh() }
    private fun checked(s: String): String { val v = SocialServer.normal(s); if (v.isEmpty()) throw SocialError("noServer"); if (!SocialServer.trusted(v)) throw SocialError("insecure"); return v }
    suspend fun signUp(s: String, u: String, name: String, password: String, invite: String, owner: String) { val v = checked(s); val r = api("POST", "/register", jobj("username" to u, "name" to name, "password" to password, "invite" to invite, "device" to host.device, "signup" to owner.ifEmpty { null }).filterValues { it != null }, null, v); Db.set("social.url", v); began(r, u) }
    suspend fun signIn(s: String, u: String, password: String, invite: String) { val v = checked(s); val r = api("POST", "/login", jobj("username" to u, "password" to password, "device" to host.device), null, v); Db.set("social.url", v); began(r, u); if (invite.isNotEmpty()) try { redeem(invite) } catch (_: SocialError) {} }
    suspend fun signOut() { try { call("POST", "/logout", emptyMap()) } catch (_: SocialError) {}; out() }
    private fun out() { secrets.set("social.token", null); on = false; me = null; clear(); wipe(); retry?.cancel() }
    suspend fun delete(password: String) { call("POST", "/delete", jobj("password" to password)); out() }
    suspend fun password(old: String, new: String) { call("POST", "/password", jobj("old" to old, "new" to new)) }

    // what is there

    private suspend fun tried(f: suspend () -> Unit) = try { f(); true } catch (_: SocialError) { false }
    suspend fun refresh() { if (!on) return; seen = secs(); loading = true; try { val (a, b, c) = coroutineScope { val x = async { refreshMe() }; val y = async { refreshFriends() }; val z = async { refreshFeed() }; val w = async { refreshClubs() }; w.await(); Triple(x.await(), y.await(), z.await()) }; if (!on) return; offline = !(a && b && c); if (a || b || c) loaded = true; val code = disk.str("invite"); if (code.isNotEmpty()) { put("invite" to null); persist(); tried { redeem(code) } } } finally { loading = false } }
    suspend fun refreshMe() = tried { me = Me(call("GET", "/me").obj("me")) }
    suspend fun refreshFriends() = tried { val r = call("GET", "/friends"); fun l(k: String): List<Friend> { return r.objs(k).map(::Friend) }; friends = l("friends"); incoming = l("incoming"); outgoing = l("outgoing") }
    suspend fun refreshFeed() = tried { feed = call("GET", "/feed?limit=40").objs("items").map(::FeedItem) }
    /** paged by time and id: several events can share one time */
    suspend fun more() { val l = feed.lastOrNull() ?: return; tried { val m = call("GET", "/feed?limit=40&before=${Json.write(l.at)}:${l.id}").objs("items").map(::FeedItem); feed = feed + m.filter { x -> feed.none { it.id == x.id } } } }
    /** the clubs, the challenges, the books friends recommended */
    suspend fun refreshClubs(): Boolean { tried { recs = call("GET", "/recs").objs("recs").map(::Rec) }; suspend fun read() { clubs = call("GET", "/clubs").objs("clubs").map(::Club) }; if (!tried { read() }) return false
        // his own days belong to a challenge he sees: sent, then read again with him in his place
        if (sharing && days(shared)) tried { read() }; return true }
    suspend fun refreshBlocks() = tried { blocked = call("GET", "/blocks").objs("blocks").map(::Friend) }
    suspend fun profile(u: String) = Profile(call("GET", "/u/$u"))
    /** a heart on something a friend did; again takes it back. It changes at once, and goes back if it did not arrive. */
    fun like(x: FeedItem) { if (x.mine) return; val was = feed.firstOrNull { it.id == x.id } ?: return; val v = !was.liked; fun set(n: FeedItem) { feed = feed.map { if (it.id == x.id) n else it } }; set(FeedItem(was.o.with("liked" to v, "likes" to maxOf(0, was.likes + if (v) 1 else -1)))); ui.launch { try { call("POST", "/like", jobj("username" to x.user.username, "id" to x.id, "on" to v)) } catch (e: SocialError) { set(was); Toasts.shared.say(e.say) } } }

    // friends

    suspend fun request(u: String) { call("POST", "/friends/request", jobj("username" to u.trim().removePrefix("@"))); refreshFriends() }
    /** accept, decline, cancel, remove, block */
    suspend fun act(what: String, u: String) { call("POST", if (what == "block") "/blocks" else "/friends/$what", jobj("username" to u)); refreshFriends(); refreshFeed(); if (what == "block") refreshBlocks() }
    suspend fun unblock(u: String) { call("POST", "/unblock", jobj("username" to u)); refreshBlocks(); refreshFriends(); refreshFeed() }
    /** a link to share: it carries the server and a code, so the friend's phone connects by itself */
    suspend fun invite() = SocialLink(server, call("POST", "/invites", jobj("max" to 5, "days" to 7)).str("code").ifEmpty { throw SocialError("server") }).url
    suspend fun redeem(code: String): Friend { val r = call("POST", "/invites/redeem", jobj("code" to code.trim())); refreshFriends(); refreshFeed(); return Friend(r.obj("friend")) }

    // reading together

    /** a book as the server names it (never a picture of his own) */
    private fun ref(b: Book) = jobj("title" to b.title, "author" to b.author, "isbn" to b.isbn, "hue" to b.hue, "cover" to cover(b))
    suspend fun makeClub(kind: String, name: String, b: Book?, end: String, with: Collection<String>) { call("POST", "/clubs", jobj("kind" to kind, "name" to name, "end" to end, "goal" to 0, "start" to Words.dkey(now()), "invite" to with.toList(), "book" to b?.let(::ref)).filterValues { it != null }); refreshClubs(); numbers() }
    suspend fun answer(c: Club, yes: Boolean) { call("POST", "/clubs/answer", jobj("id" to c.id, "yes" to yes)); refreshClubs(); if (yes) { numbers(); refreshClubs() } }
    suspend fun leave(c: Club) { call("POST", "/clubs/leave", jobj("id" to c.id)); refreshClubs() }
    suspend fun inviteTo(c: Club, u: String) { call("POST", "/clubs/invite", jobj("id" to c.id, "username" to u)); refreshClubs() }
    suspend fun notes(c: Club) = call("GET", "/clubs/notes?id=" + c.id).objs("notes").map(::ClubNote)
    suspend fun note(c: Club, text: String, n: Double, label: String) { call("POST", "/clubs/note", jobj("id" to c.id, "text" to text, "n" to n, "label" to label)) }
    suspend fun unnote(c: Club, x: ClubNote) { call("POST", "/clubs/unnote", jobj("id" to c.id, "note" to x.id)) }
    suspend fun recommend(b: Book, u: String, text: String) { call("POST", "/recs", jobj("username" to u, "text" to text, "book" to ref(b))) }
    suspend fun done(r: Rec) { recs = recs.filter { it.id != r.id }; tried { call("POST", "/recs/done", jobj("id" to r.id)) } }

    // his page

    suspend fun save(name: String, bio: String, favs: List<Pair<String, String>>) { me = Me(call("PUT", "/me", jobj("name" to name, "bio" to bio, "favs" to favs.map { jobj("title" to it.first, "author" to it.second) })).obj("me")) }
    fun share(v: Boolean) { Db.set("social.share", if (v) "1" else "0"); turn++; if (v) { put("baselined" to false); snaps = emptyMap() } else box.events = emptyList(); put("pendingShare" to v); box.nextTry = 0.0; persist(); if (v) changed(); flush(); ui.launch { refreshMe() } }
    fun shareStats(v: Boolean) { put("pendingStats" to v); box.nextTry = 0.0; persist(); me = me?.let { Me(it.o.with("shareStats" to v)) }; flush() }
    fun shareLists(v: Boolean) { Db.set("social.lists", if (v) "1" else "0"); turn++; put("listsSig" to "?"); persist(); ui.launch { numbers() } }
    fun see(part: String, v: Boolean) { me = me?.let { Me(it.o.with("vis" to it.vis.with(part to v))) }; ui.launch { try { me = Me(call("PUT", "/me", jobj("vis" to jobj(part to v))).obj("me")) } catch (e: SocialError) { Toasts.shared.say(e.say); refreshMe() } } }
    suspend fun picture(d: ByteArray) { val (w, h) = host.size(d) ?: throw SocialError("bad_image"); val s = minOf(w, h).toDouble(); val c = host.cut(d, (w - s) / 2, (h - s) / 2, s, s, 256) ?: throw SocialError("bad_image"); me = Me(call("PUT", "/me/avatar", jobj("data" to Base64.getEncoder().encodeToString(c))).obj("me")); faces.clear() }
    suspend fun noPicture() { tried { me = Me(call("DELETE", "/me/avatar").obj("me")) }; faces.clear() }
    private val faces = HashMap<String, ImageBitmap?>()
    /** a friend's picture, fetched with his session and kept while the app is open */
    suspend fun face(u: Friend): ImageBitmap? { if (u.av <= 0 || !on) return null; val k = "${u.username}|${u.av}"; if (k in faces) return faces[k]; val d = try { raw("GET", "/u/${u.username}/avatar", null, token, server) } catch (_: SocialError) { return null }; return withContext(Dispatchers.Default) { host.decode(d, 256) }.also { faces[k] = it } }

    // an invite link

    /** shows where it goes and waits for his press */
    fun receive(url: String): Boolean { if (!url.startsWith("wird://friends", true)) return false; val l = SocialLink.of(url); if (l == null) Toasts.shared.say("رابط الدعوة غير صالح") else if (on && server != l.server) Toasts.shared.say("أنت مسجّل في سيرفر آخر. اخرج منه أولًا") else { BookLayer.close(); if (Nav.tab != Tab.Progress) Nav.go(Tab.Progress); Db.set("progress.sub", "friends"); turn++; join = l }; return true }
    suspend fun accept(l: SocialLink) { join = null; if (!SocialServer.trusted(l.server)) { Toasts.shared.say(SocialError("insecure").say); return }; if (on) try { Toasts.shared.say("صرت صديق {}".put(redeem(l.code).name)) } catch (e: SocialError) { Toasts.shared.say(e.say) } else { server = l.server; put("invite" to l.code); persist(); turn++ } }
    /** the code waiting for the sign-up form */
    val invited: String get() { turn; return disk.str("invite") }
    fun uninvite(all: Boolean = false) { put("invite" to null); persist(); if (all) Db.set("social.url", null); turn++ }
}
