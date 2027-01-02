package jalees.data

import jalees.base.*

// What one character is to another (Characters.swift): a relation reads from both sides, each side in its own words.

enum class RelKind(val key: String, private val m: String, private val f: String, val group: Int) {
    Parent("parent", "أب", "أم", 0), Child("child", "ابن", "ابنة", 0), Sibling("sibling", "أخ", "أخت", 0), Spouse("spouse", "زوج", "زوجة", 0), Grandparent("grandparent", "جد", "جدة", 0), Grandchild("grandchild", "حفيد", "حفيدة", 0),
    Uncle("uncle", "عم أو خال", "عمة أو خالة", 0), Nephew("nephew", "ابن أخ أو أخت", "ابنة أخ أو أخت", 0), Cousin("cousin", "ابن عم", "ابنة عم", 0),
    Master("master", "معلّم", "معلّمة", 1), Disciple("disciple", "تلميذ", "تلميذة", 1), Leader("leader", "سيد", "سيدة", 2), Follower("follower", "تابع", "تابعة", 2),
    Friend("friend", "صديق", "صديقة", 3), Lover("lover", "حبيب", "حبيبة", 3), Ally("ally", "حليف", "حليفة", 3), Colleague("colleague", "زميل", "زميلة", 4),
    Rival("rival", "منافس", "منافسة", 5), Enemy("enemy", "عدو", "عدوة", 5), Other("other", "علاقة", "علاقة", 6);

    /** the same relation seen from the other side */
    val inverse: RelKind get() = when (this) { Parent -> Child; Child -> Parent; Grandparent -> Grandchild; Grandchild -> Grandparent; Uncle -> Nephew; Nephew -> Uncle; Master -> Disciple; Disciple -> Master; Leader -> Follower; Follower -> Leader; else -> this }
    /** drawn as a family tree (the rest are listed by kind) */
    val tree get() = this in Parent..Grandchild
    val family get() = group == 0
    /** what the other person is, in his or her gender */
    fun word(female: Boolean) = if (female) f else m
    /** in the picker: both forms */
    val choice get() = when (this) { Other -> "علاقة أخرى تكتبها"; Uncle -> "عم أو خال (عمة أو خالة)"; Nephew -> "ابن أو ابنة الأخ أو الأخت"; Cousin -> "ابن أو ابنة العم"; else -> "$m أو $f" }

    companion object {
        val groups = listOf("العائلة", "المعلّمون والتلاميذ", "السادة والأتباع", "المقرّبون", "الزملاء", "الخصوم", "علاقات أخرى")
        fun of(k: String) = entries.firstOrNull { it.key == k }

        // a relation written by hand before 2.6.2 («أم», «زميلة»…)
        fun norm(s: String): String { var t = s.trim().replace(Regex("[\u064B-\u0652\u0640]"), ""); for ((a, b) in listOf("أ" to "ا", "إ" to "ا", "آ" to "ا", "ة" to "ه", "ى" to "ي")) t = t.replace(a, b); t = t.trim(':', '：', '.', '،', ',', ' '); return if (t.startsWith("ال") && t.length > 3) t.drop(2) else t }
        private val read: Map<String, Pair<RelKind, Boolean>> = HashMap<String, Pair<RelKind, Boolean>>().apply {
            fun put(k: RelKind, men: String, women: String) { for (w in men.split("،")) put(w, k to false); for (w in women.split("،")) put(w, k to true) }
            put(Parent, "اب،والد،ابو", "ام،والده"); put(Child, "ابن،ولد", "ابنه،بنت"); put(Sibling, "اخ،شقيق", "اخت،شقيقه"); put(Spouse, "زوج", "زوجه"); put(Grandparent, "جد", "جده"); put(Grandchild, "حفيد", "حفيده")
            put(Uncle, "عم،خال", "عمه،خاله"); put(Cousin, "ابن عم،ابن خال", "ابنه عم،بنت عم،ابنه خال،بنت خال"); put(Master, "معلم،استاذ،مرشد", "معلمه،استاذه"); put(Disciple, "تلميذ،طالب", "تلميذه،طالبه")
            put(Leader, "سيد،قائد،زعيم", "سيده،قائده"); put(Follower, "تابع،خادم", "تابعه،خادمه"); put(Friend, "صديق،رفيق", "صديقه،رفيقه"); put(Lover, "حبيب،عشيق", "حبيبه،عشيقه"); put(Ally, "حليف", "حليفه"); put(Colleague, "زميل", "زميله")
            put(Rival, "منافس،غريم", "منافسه،غريمه"); put(Enemy, "عدو", "عدوه")
        }
        /** «أخوه», «أمها», «زوجته»: only the ones that can mean nothing else («ابنه» may be a daughter without her dots) */
        private val theirs: Map<String, Pair<RelKind, Boolean>> = HashMap<String, Pair<RelKind, Boolean>>().apply {
            for ((w, k, f) in listOf(Triple("اخو", Sibling, false), Triple("ابو", Parent, false), Triple("ام", Parent, true), Triple("اخت", Sibling, true), Triple("زوجت", Spouse, true), Triple("جدت", Grandparent, true), Triple("ابنت", Child, true), Triple("بنت", Child, true),
                Triple("حفيدت", Grandchild, true), Triple("معلمت", Master, true), Triple("تلميذت", Disciple, true), Triple("صديقت", Friend, true), Triple("حبيبت", Lover, true), Triple("عمت", Uncle, true), Triple("خالت", Uncle, true))) { put(w + "ه", k to f); put(w + "ها", k to f) }
            for ((w, k) in listOf("زوج" to Spouse, "ابن" to Child, "جد" to Grandparent, "حفيد" to Grandchild, "عم" to Uncle, "خال" to Uncle, "معلم" to Master, "استاذ" to Master, "تلميذ" to Disciple, "صديق" to Friend, "حبيب" to Lover, "عدو" to Enemy, "منافس" to Rival, "سيد" to Leader)) put(w + "ها", k to false)
        }
        /** the kind of a relation written as a word, and whether the word was a woman's */
        fun read(s: String): Pair<RelKind, Boolean>? = norm(s).let { read[it] ?: theirs[it] }
    }
}

/** One relation of a character: [to] is its [kind] («to is my mother»). [female]: as the old word said, when the other's own page does not say. */
data class CharRel(val to: String, val kind: RelKind, val label: String = "", val female: Boolean? = null) {
    val raw: JObj get() { var o = jobj("to" to to, "type" to kind.key); if (kind == RelKind.Other) o = o.with("label" to label); female?.let { o = o.with("g" to if (it) "f" else "m") }; return o }
}

object Relations {
    fun parse(r: JObj): CharRel? {
        val to = r.str("to"); if (to.isEmpty()) return null
        val hint = when (r.str("g")) { "f" -> true; "m" -> false; else -> null }
        RelKind.of(r.str("type"))?.let { return CharRel(to, it, r.str("label"), hint) }
        // an empty one was only the other side's copy (before 2.6.2): read from that side instead
        val label = r.str("label").trim(); if (label.isEmpty()) return null
        return RelKind.read(label)?.let { CharRel(to, it.first, "", it.second) } ?: CharRel(to, RelKind.Other, label)
    }
    fun own(c: Person) = c.rel.mapNotNull(::parse)

    /** What every other character is to [c]: c's own relations first, then any another one holds towards c and c does not, turned round. Family first. */
    fun of(c: Person, among: List<Person>): List<CharRel> {
        val ids = among.map { it.id }.toSet(); val out = own(c).filter { it.to in ids && it.to != c.id }.toMutableList(); val have = out.map { it.to }.toMutableSet()
        for (o in among) if (o.id != c.id && o.id !in have) { val back = own(o).filter { it.to == c.id }; for (r in back) out.add(CharRel(o.id, r.kind.inverse, r.label)); if (back.isNotEmpty()) have.add(o.id) }
        return out.sortedWith(compareBy({ it.kind.ordinal }, { it.to }))
    }
    /** her page's own word, else what a relation's word said of her */
    fun female(c: Person?, hint: Boolean?) = when (c?.gender) { "f" -> true; "m" -> false; else -> hint ?: false }

    /** After [a] is saved: every other character's relations to it become its own turned round; one it no longer has goes from the other side too. */
    fun mirror(list: List<JObj>, a: JObj): List<JObj> {
        val id = a.str("id"); val mine = a.objs("rel").mapNotNull(::parse); val g = when (a.str("gender")) { "f" -> true; "m" -> false; else -> null }
        return list.map { x -> if (x.str("id") == id) return@map x
            val before = x.objs("rel"); val to = mine.filter { it.to == x.str("id") }; val rl = before.filter { it.str("to") != id } + to.map { CharRel(id, it.kind.inverse, it.label, g).raw }
            if (rl.size != before.size || to.isNotEmpty()) x.with("rel" to rl) else x }
    }

    /** His own fields: a heading is marked as one, or written as one before 2.6.2 (a name with no value, or a value of only dashes). */
    data class Field(val key: String, val value: String, val heading: Boolean)
    private const val DASHES = "—–-_ـ.·=~ "
    fun isHeading(o: JObj): Boolean { val v = o.str("v").trim(); return o.bool("h") || o.str("k").isNotEmpty() && v.isNotEmpty() && v.all { it in DASHES } }
    fun fields(c: Person) = c.custom.mapNotNull { o -> val k = o.str("k").trim(); val v = o.str("v").trim(); if (k.isEmpty() && v.isEmpty()) return@mapNotNull null
        val dashes = v.isNotEmpty() && v.all { it in DASHES }; Field(k.trim(':', '：').trim(), if (dashes) "" else v, o.bool("h") || k.isNotEmpty() && (v.isEmpty() || dashes)) }
}
