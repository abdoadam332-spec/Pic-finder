package com.smartgallery.finder.search

import com.smartgallery.finder.App
import com.smartgallery.finder.clip.ClipEngine
import com.smartgallery.finder.data.ImageEntity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlin.math.max

class SearchResult(
    val item: ImageEntity, val score: Float, val matched: List<String>,
    val visual: Boolean, val filterOnly: Boolean
)

class SearchOutcome(
    val results: List<SearchResult>, val confident: Boolean, val usedClip: Boolean, val note: String?
)

class SearchEngine(private val app: App) {

    suspend fun search(query: String): SearchOutcome = withContext(Dispatchers.Default) {
        val pq = QueryParser.parse(query)
        val rows = app.db.dao().all().filter { pq.accepts(it) }
        if (rows.isEmpty()) {
            return@withContext SearchOutcome(emptyList(), false, false,
                "Nothing in your index matches. Check that your folders are indexed (Settings) and loosen the date/type words.")
        }

        val qv = if (app.clip.isInstalled && pq.clipText.isNotBlank() && rows.any { it.clip != null })
            app.clip.encodeText(pq.clipText) else null
        val filterOnly = pq.terms.isEmpty()

        val results = ArrayList<SearchResult>(rows.size)
        for (e in rows) {
            val matched = ArrayList<String>()
            var kw = 0f
            if (!filterOnly) {
                val labels = parsePairs(e.labels)
                val colors = parsePairs(e.colors).toMap()
                val ocr = e.ocr.lowercase()
                val nameFolder = (e.name + " " + e.folder).lowercase()
                var sum = 0f
                for (t in pq.terms) {
                    val s = termScore(t, labels, colors, ocr, nameFolder)
                    if (s > 0.3f) matched += t.removePrefix("#").let { if (it == "phone") "phone number" else it }
                    sum += s
                }
                kw = sum / pq.terms.size
            }
            val cs = if (qv != null && e.clip != null) ClipEngine.dot(qv, ClipEngine.toFloats(e.clip)) else null
            val rel = cs?.let { ((it - 0.17f) / 0.14f).coerceIn(0f, 1f) }   // tunable: CLIP cosine ~0.17 (unrelated) .. 0.31 (strong)
            val score = when {
                filterOnly -> 1f
                rel != null -> 0.65f * rel + 0.35f * kw
                else -> kw
            }
            if (score > 0.05f) results += SearchResult(e, score, matched, rel != null, filterOnly)
        }

        val sorted = if (filterOnly) results.sortedByDescending { it.item.dateMillis }
        else results.sortedWith(compareByDescending<SearchResult> { it.score }.thenByDescending { it.item.dateMillis })
        val top = sorted.take(60)
        val best = top.firstOrNull()?.score ?: 0f
        val used = qv != null
        val confident = filterOnly || best >= (if (used) 0.6f else 0.7f)
        val note = when {
            top.isEmpty() -> "No image matched. Try other words, or turn on the smart model in Settings."
            filterOnly -> "Showing images that match your date/type filter."
            !confident -> "No confident match. These are the closest images, not exact matches."
            else -> null
        }
        SearchOutcome(top, confident, used, note)
    }

    private fun parsePairs(s: String): List<Pair<String, Float>> =
        if (s.isEmpty()) emptyList() else s.split("|").mapNotNull {
            val i = it.lastIndexOf(':')
            if (i <= 0) null else it.substring(0, i) to (it.substring(i + 1).toFloatOrNull() ?: 0f)
        }

    private fun termScore(
        t: String, labels: List<Pair<String, Float>>, colors: Map<String, Float>, ocr: String, nameFolder: String
    ): Float {
        if (t == "#phone") return if (Regex("\\+?\\d[\\d\\s\\-]{7,}\\d").containsMatchIn(ocr)) 1f else 0f
        var best = 0f
        if (t in QueryParser.COLORS) colors[t]?.let { best = max(best, minOf(1f, it * 3f)) }
        val alts = Synonyms.of(t)
        for ((name, conf) in labels) if (alts.any { name.contains(it) }) best = max(best, 0.6f + 0.4f * conf)
        if (t.length >= 3 && ocr.contains(t)) best = max(best, 1f)
        if (t.length >= 3 && nameFolder.contains(t)) best = max(best, 0.6f)
        return best
    }
}

object Synonyms {
    private val people = listOf("person", "man", "woman", "boy", "girl", "child", "people", "face", "human", "toddler", "baby")
    private val map: Map<String, List<String>> = mapOf(
        "man" to people, "men" to people, "woman" to people, "women" to people, "guy" to people, "lady" to people,
        "boy" to people, "girl" to people, "kid" to people, "child" to people, "person" to people, "people" to people,
        "baby" to listOf("baby", "toddler", "infant", "child"),
        "automobile" to listOf("car", "vehicle"), "vehicle" to listOf("vehicle", "car", "truck", "bus", "motorcycle"),
        "car" to listOf("car", "vehicle", "automotive"), "truck" to listOf("truck", "vehicle"),
        "puppy" to listOf("dog"), "kitten" to listOf("cat"),
        "suit" to listOf("suit", "formal wear", "tuxedo"), "dress" to listOf("dress", "gown"),
        "sea" to listOf("sea", "ocean", "beach", "water"), "ocean" to listOf("ocean", "sea", "water"),
        "house" to listOf("house", "building", "home"), "food" to listOf("food", "dish", "meal", "cuisine"),
        "phone" to listOf("phone", "mobile", "gadget"), "sunset" to listOf("sunset", "sky", "dusk"),
        "tree" to listOf("tree", "plant", "forest")
    )
    fun of(t: String): List<String> = map[t] ?: listOf(t)
}
