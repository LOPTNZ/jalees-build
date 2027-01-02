package jalees.social

import jalees.base.*
import jalees.data.*
import java.net.URI
import kotlin.math.pow

// «الأصدقاء», the pure parts with no network and no screen (SocialCore.swift): the server's address, an invite link, the events waiting to be sent, and what changed in the library since the last time. The server is server/social.js.

object SocialServer {
    private fun uri(s: String) = try { URI(s) } catch (_: java.net.URISyntaxException) { null }
    private fun ip(h: String) = h.split('.').map { it.toIntOrNull() }.takeIf { l -> l.size == 4 && l.all { it != null && it in 0..255 } }?.map { it!! }
    private fun tail(p: List<Int>) = p[0] == 100 && p[1] in 64..127
    /** the only places plain http is accepted */
    fun local(h: String): Boolean { if (h == "localhost" || h.endsWith(".local") || h.endsWith(".ts.net")) return true; val p = ip(h) ?: return false; return p[0] == 10 || p[0] == 127 || p[0] == 192 && p[1] == 168 || p[0] == 172 && p[1] in 16..31 || tail(p) }
    /** What was typed as an address: https:// when no scheme is given, http:// only for a machine of his own; no path or query. «» when unusable. */
    fun normal(s: String): String { var t = s.trim(); if (t.isEmpty() || t.length > 199) return ""; if ("://" !in t) t = "https://$t"; val u = uri(t) ?: return ""; val sc = u.scheme?.lowercase(); val h = u.host?.lowercase() ?: return ""; if (h.isEmpty() || u.userInfo != null || sc != "https" && !(sc == "http" && local(h))) return ""; return "$sc://$h" + if (u.port > 0) ":${u.port}" else "" }
    /** Sign-in sends a password: only over https, or plain http inside Tailscale (100.64.0.0/10). */
    fun trusted(s: String): Boolean { val u = uri(s) ?: return false; if (u.scheme == "https") return true; return u.scheme == "http" && ip(u.host ?: "")?.let(::tail) == true }
}
/** wird://friends/join?s=<server>&c=<code> */
data class SocialLink(val server: String, val code: String) { val url get() = "wird://friends/join?s=" + jalees.web.Net.enc(server) + "&c=" + code
    companion object { fun of(s: String): SocialLink? { val t = s.trim(); if (!t.startsWith("wird://friends", true)) return null; val path = t.substring(14).substringBefore('?'); if (path !in listOf("", "/", "/join")) return null; val q = t.substringAfter('?', "").split('&').associate { it.substringBefore('=') to java.net.URLDecoder.decode(it.substringAfter('=', ""), "UTF-8") }; val sv = SocialServer.normal(q["s"] ?: ""); val c = (q["c"] ?: "").uppercase().filter { it in 'A'..'Z' || it in '0'..'9' }; return if (sv.isEmpty() || c.length !in 6..32) null else SocialLink(sv, c) } } }

/** One thing for the server: a book's whole shared state («book»), a quote he chose to share, or a book to forget. Kept as the JSON it is sent as: {cid, type, at, book:{title, author, …}, …}. */
object SocialEvents {
    fun key(t: String, a: String) = t.lowercase() + "|" + a.lowercase()
    fun key(e: JObj) = e.obj("book").let { key(it.str("title"), it.str("author")) }
    /** a book's shared state as an event; [s]: a snapshot (below) */
    fun book(s: JObj, kinds: List<String>, at: Double, cid: String = uid()): JObj = jobj("cid" to cid, "type" to "book", "at" to at, "book" to jobj("title" to s.str("title"), "author" to s.str("author"), "isbn" to s.str("isbn").ifEmpty { null }, "hue" to s["hue"], "cover" to s["cover"]).filterValues { it != null }, "status" to s.str("status"), "rating" to s.num("rating"), "review" to s.str("review"), "spoiler" to s.bool("spoiler"), "start" to s.num("start"), "finish" to s.num("finish"), "private" to s.bool("priv"), "kinds" to kinds, "place" to s["place"], "pct" to s["pct"], "n" to s["n"]).filterValues { it != null }
    private fun forget(s: JObj, at: Double, cid: String) = jobj("cid" to cid, "type" to "forget", "at" to at, "book" to jobj("title" to s.str("title"), "author" to s.str("author")))

    /** What friends may know of every book, by its id. [cover]: a novel's at its own site (a picture of his own is never sent). */
    fun snaps(st: AppState, cover: (Book) -> String): Map<String, JObj> = st.books.filter { it.title.isNotBlank() }.associate { b -> val n = b.novel; val begun = b.status != Status.Want
        b.id to jobj("title" to b.title, "author" to b.author, "isbn" to b.isbn, "hue" to b.hue, "status" to b.status.key, "rating" to b.rating, "review" to b.review, "spoiler" to b.raw.bool("reviewSpoiler"), "start" to (b.start ?: 0.0), "finish" to (b.finish ?: 0.0), "priv" to b.raw.bool("socialPrivate"), "cover" to cover(b).ifEmpty { null },
            // where he is in it (not of a book he has not begun)
            "pct" to if (begun) b.pct?.let { Math.round(it * 1000) / 1000.0 } else null, "place" to if (!begun) null else if (n != null) (if (n.curNum.isEmpty()) null else n.curNum + " من " + n.lastNum) else if (b.pos > 0) b.posLabel else null, "n" to if (!begun) null else if (n != null) n.curNum.toDoubleOrNull() else if (b.pos > 0) Math.floor(b.pos) else null).filterValues { it != null } }

    /** The events for what changed between what was last sent and the library now. [baseline]: the first time, everything is shared as it stands and nothing is announced. */
    fun diff(old: Map<String, JObj>, new: Map<String, JObj>, baseline: Boolean, at: Double): List<JObj> { val out = ArrayList<JObj>(); val twins = HashMap<String, JObj>(); fun k(s: JObj): String { return key(s.str("title"), s.str("author")) }
        // Two books can share one title and author, and so one key there. One that goes away only forgets the key when no other shared book still has it; else that one is sent again.
        val now = new.toSortedMap(); for ((_, n) in now) if (!n.bool("priv")) twins.putIfAbsent(k(n), n); fun leave(o: JObj) { val t = twins[k(o)]; out.add(if (t != null) book(t, emptyList(), at) else forget(o, at, uid())) }
        for ((id, n) in now) { val o = old[id]; if (o != null && Json.write(o) == Json.write(n)) continue; if (o != null && k(o) != k(n) && !o.bool("priv")) leave(o)
            // a private book is never uploaded: the server is told to forget it, nothing else
            if (n.bool("priv")) { if (baseline || o != null && !o.bool("priv")) leave(n); continue }
            out.add(book(n, if (baseline) emptyList() else listOfNotNull("started".takeIf { n.str("status") == "reading" && o?.str("status") != "reading" }, "finished".takeIf { n.str("status") == "done" && o?.str("status") != "done" }, "rated".takeIf { n.num("rating") > 0 && n.num("rating") != o?.num("rating") }, "reviewed".takeIf { n.str("review").isNotEmpty() && n.str("review") != o?.str("review") }), at)) }
        for ((id, o) in old.toSortedMap()) if (id !in new) leave(o); return out }

    /** Day by day: minutes, chapters, pages, and books finished. */
    fun days(st: AppState, from: Double): Map<String, List<Double>> { val d = HashMap<String, DoubleArray>(); fun of(t: Double): DoubleArray { return d.getOrPut(Words.dkey(t)) { DoubleArray(4) } }; for (s in st.sessions) if (s.start >= from) of(s.start).let { it[0] += s.minutes; if (s.unit == "chapter") it[1] += s.units else if (s.unit == "page") it[2] += s.units }; for (b in st.books) for (f in b.history.map { it.num("finish") } + listOfNotNull(b.finish?.takeIf { b.status == Status.Done })) if (f >= from) of(f)[3] += 1.0; return d.mapValues { it.value.toList() } }
}

/** Events waiting to be sent, tried again later with growing waits; nothing waits on the screen. */
class Outbox(o: JObj = emptyMap()) { var events = o.objs("events"); var failures = o.int("failures"); /** not before this time (seconds) */ var nextTry = o.num("nextTry"); val json get() = jobj("events" to events, "failures" to failures, "nextTry" to nextTry)
    fun add(e: JObj) { val k = SocialEvents.key(e); val i = events.indexOfFirst { it.str("type") == "book" && SocialEvents.key(it) == k }
        events = when { // changed again before the last change was sent: one event, the newer state, both announcements (a private book announces nothing)
            e.str("type") == "book" && i >= 0 -> events.toMutableList().also { it[i] = e.with("kinds" to if (e.bool("private")) emptyList() else (events[i].strs("kinds") + e.strs("kinds")).distinct()) }; e.str("type") == "forget" -> events.filterIndexed { j, x -> !(x.str("type") == "book" && SocialEvents.key(x) == k) } + e; else -> events + e }.takeLast(600) }
    fun ready(now: Double) = events.isNotEmpty() && now >= nextTry
    /** at most [n], and by size too (the server refuses a body over 96 KB), always at least one */
    fun batch(n: Int, most: Int = 60_000): List<JObj> { val out = ArrayList<JObj>(); var used = 0; for (e in events.take(n)) { val s = Json.write(e).toByteArray().size + 1; if (out.isNotEmpty() && used + s > most) break; out.add(e); used += s }; return out }
    /** by their ids, not by position: it may have changed while the request was in the air */
    fun sent(ids: Set<String>) { events = events.filter { it.str("cid") !in ids }; failures = 0; nextTry = 0.0 }
    /** 30 s, 1 min, 2 min … at most an hour */
    fun failed(now: Double) { failures++; nextTry = now + minOf(3600.0, 30 * 2.0.pow(minOf(failures - 1, 8))) }
}

class SocialError(val code: String, /** the server will never take it as it is */ val bad: Boolean = false) : Exception(code) { val say get() = when (code) { "offline" -> "تعذّر الوصول إلى السيرفر. تحقق من الاتصال ومن العنوان."; "auth" -> "انتهت الجلسة. سجّل الدخول من جديد."; "noServer" -> "اكتب عنوان سيرفر الأصدقاء أولًا."; "insecure" -> "كلمة السر لا تُرسل إلا عبر https (أو شبكة Tailscale). غيّر عنوان السيرفر إلى https."
    "bad_login" -> "اسم المستخدم أو كلمة السر غير صحيحة."; "locked" -> "محاولات كثيرة خاطئة. جرّب بعد قليل."; "slow_down" -> "طلبات كثيرة. جرّب بعد قليل."; "taken" -> "اسم المستخدم محجوز."; "bad_username" -> "اسم المستخدم: من 3 إلى 20 حرفًا إنجليزيًا صغيرًا أو أرقامًا أو _"; "bad_password" -> "كلمة السر 8 أحرف على الأقل."; "closed" -> "التسجيل مغلق: تحتاج دعوة من صديق."; "full" -> "السيرفر ممتلئ."; "no_user" -> "ما وجدنا هذا المستخدم."; "already" -> "أنتما صديقان بالفعل."
    "bad_code" -> "رمز الدعوة غير صالح أو منتهٍ."; "own_code" -> "هذا رمز دعوتك أنت."; "too_big" -> "الصورة كبيرة."; "bad_image" -> "الصورة غير صالحة."; "too_many_friends" -> "وصلت الحد الأعلى للأصدقاء."; "too_many_requests" -> "عندك طلبات كثيرة معلّقة."; "too_many_invites" -> "عندك دعوات كثيرة فعّالة."; "no_club", "gone" -> "ما عاد موجود."; "not_friends" -> "لأصدقائك فقط."; "too_many_clubs" -> "وصلت الحد الأعلى."; "keychain" -> "ما قدر الجوال يحفظ الجلسة."; else -> "السيرفر ردّ بخطأ ({}).".put(code) } }
