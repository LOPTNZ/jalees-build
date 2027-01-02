package jalees.web

import jalees.base.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** A word's meaning and its translation: an Arabic word from Wiktionary, an English one from a dictionary (ReaderServices.swift). */
object WordLookup {
    fun language(w: String): String { for (c in w) when (c.code) { in 0x600..0x6FF, in 0x750..0x77F -> return "ar"; in 0x3040..0x30FF -> return "ja"; in 0xAC00..0xD7AF -> return "ko"; in 0x4E00..0x9FFF -> return "zh"; in 0x400..0x4FF -> return "ru" }; return "en" }
    suspend fun find(word: String): Pair<String, String> = withContext(Dispatchers.IO) {
        val w = word.trim { !it.isLetterOrDigit() }; if (w.isEmpty()) return@withContext "" to ""
        when (language(w)) { "ar" -> (arabic(w).ifEmpty { if (w.startsWith("ال") && w.length > 3) arabic(w.drop(2)) else "" }) to translate(w, "en"); "en" -> english(w) to translate(w, "ar"); else -> "" to translate(w, "ar") }
    }
    private fun arabic(w: String): String {
        val j = Net.text("https://ar.wiktionary.org/w/api.php?action=query&prop=extracts&explaintext=1&redirects=1&format=json&titles=${Net.enc(w)}")?.let(Json::obj) ?: return ""
        @Suppress("UNCHECKED_CAST") val t = (j.obj("query").obj("pages").values.firstOrNull() as? JObj)?.str("extract") ?: return ""
        return t.split("\n").map { it.trim() }.filter { it.length > 3 && !it.startsWith("=") }.take(2).joinToString(" ").take(260)
    }
    @Suppress("UNCHECKED_CAST") private fun english(w: String): String = ((Net.text("https://api.dictionaryapi.dev/api/v2/entries/en/${Net.enc(w.lowercase())}")?.let(Json::parseOrNull) as? List<*>)?.firstOrNull() as? JObj)?.objs("meanings")?.firstOrNull()?.objs("definitions")?.firstOrNull()?.str("definition") ?: ""
    fun translate(t: String, to: String): String = ((Net.text("https://translate.googleapis.com/translate_a/single?client=gtx&sl=auto&tl=$to&dt=t&q=${Net.enc(t)}")?.let(Json::parseOrNull) as? List<*>)?.firstOrNull() as? List<*>)?.mapNotNull { (it as? List<*>)?.firstOrNull() as? String }?.joinToString("") ?: ""
}
