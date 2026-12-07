package com.smartgallery.finder.search

import com.smartgallery.finder.data.ImageEntity
import java.util.Calendar
import java.util.Locale

data class ParsedQuery(
    val terms: List<String>,       // keywords (colours included); "#phone" = phone-number-in-text
    val clipText: String,          // text sent to the CLIP text encoder ("" = don't use CLIP)
    val source: String?,           // screenshot | whatsapp | download
    val from: Long?, val to: Long?
) {
    fun accepts(e: ImageEntity): Boolean {
        if (from != null && e.dateMillis < from) return false
        if (to != null && e.dateMillis >= to) return false
        val f = e.folder.lowercase(Locale.ROOT)
        val n = e.name.lowercase(Locale.ROOT)
        return when (source) {
            "screenshot" -> f.contains("screenshot") || n.contains("screenshot")
            "whatsapp" -> f.contains("whatsapp")
            "download" -> f.contains("download")
            else -> true
        }
    }
}

object QueryParser {
    val COLORS = setOf("black", "white", "gray", "red", "orange", "yellow", "green", "cyan", "blue", "purple", "pink", "brown")
    private val ALIAS = mapOf("grey" to "gray", "navy" to "blue", "golden" to "yellow", "silver" to "gray", "violet" to "purple", "turquoise" to "cyan")
    private val STOP = setOf(
        "a", "an", "the", "of", "in", "on", "at", "with", "and", "or", "to", "from", "for", "my", "me", "i", "find", "show",
        "showing", "picture", "pictures", "photo", "photos", "image", "images", "pic", "pics", "that", "this", "is", "are",
        "was", "it", "its", "next", "near", "by", "looking", "look", "looks", "like", "containing", "contains", "contain",
        "has", "have", "having", "wearing", "wears", "where", "there", "some", "one", "which", "who", "taken", "screen"
    )

    fun parse(raw: String, now: Long = System.currentTimeMillis()): ParsedQuery {
        var q = " " + raw.lowercase(Locale.ROOT) + " "
        val (dFrom, dTo, afterDate) = DateParser.extract(q, now)
        q = afterDate

        var source: String? = null
        for ((rx, name) in listOf(
            Regex("\\bscreenshots?\\b") to "screenshot",
            Regex("\\bwhats ?app\\b") to "whatsapp",
            Regex("\\bdownloaded\\b|\\bdownloads?\\b") to "download"
        )) {
            if (rx.containsMatchIn(q)) { source = name; q = q.replace(rx, " "); break }
        }

        val remainder = q.replace(Regex("\\s+"), " ").trim()
        val terms = ArrayList<String>()
        val phone = Regex("\\bphone numbers?\\b")
        if (phone.containsMatchIn(q)) { terms += "#phone"; q = q.replace(phone, " ") }

        for (m in Regex("[\\p{L}\\p{N}]+").findAll(q)) {
            val w = ALIAS[m.value] ?: m.value
            if (w in STOP || w.length < 2) continue
            val s = if (w.length > 3 && w.endsWith("s") && !w.endsWith("ss")) w.dropLast(1) else w
            if (s !in terms) terms += s
        }
        return ParsedQuery(terms, if (terms.isEmpty()) "" else remainder, source, dFrom, dTo)
    }
}

object DateParser {
    private val MONTHS = listOf(
        "january", "february", "march", "april", "may", "june", "july", "august", "september", "october", "november", "december"
    )

    fun extract(q0: String, now: Long): Triple<Long?, Long?, String> {
        var q = q0
        val day = 86_400_000L
        val cal = Calendar.getInstance().apply { timeInMillis = now }
        fun at(y: Int, m: Int, d: Int) = Calendar.getInstance().apply { clear(); set(y, m, d, 0, 0, 0) }.timeInMillis
        val today = at(cal.get(Calendar.YEAR), cal.get(Calendar.MONTH), cal.get(Calendar.DAY_OF_MONTH))
        val y = cal.get(Calendar.YEAR)
        val mo = cal.get(Calendar.MONTH)
        fun has(r: Regex): Boolean { val f = r.containsMatchIn(q); if (f) q = q.replace(r, " "); return f }

        if (has(Regex("\\btoday\\b"))) return Triple(today, now + 1, q)
        if (has(Regex("\\byesterday\\b"))) return Triple(today - day, today, q)
        if (has(Regex("\\blast week\\b"))) return Triple(now - 14 * day, now - 7 * day, q)
        if (has(Regex("\\b(this|past) week\\b"))) return Triple(now - 7 * day, now + 1, q)
        if (has(Regex("\\bthis month\\b"))) return Triple(at(y, mo, 1), now + 1, q)
        if (has(Regex("\\blast month\\b"))) {
            val py = if (mo == 0) y - 1 else y
            return Triple(at(py, (mo + 11) % 12, 1), at(y, mo, 1), q)
        }
        if (has(Regex("\\bthis year\\b"))) return Triple(at(y, 0, 1), now + 1, q)
        if (has(Regex("\\blast year\\b"))) return Triple(at(y - 1, 0, 1), at(y, 0, 1), q)

        val yearRx = Regex("\\b(19|20)\\d{2}\\b")
        val year = yearRx.find(q)?.value?.toInt()
        val mi = MONTHS.indexOfFirst { Regex("\\b$it\\b").containsMatchIn(q) }
        if (mi >= 0) {
            q = q.replace(Regex("\\b${MONTHS[mi]}\\b"), " ")
            if (year != null) q = q.replace(yearRx, " ")
            val yy = year ?: if (mi <= mo) y else y - 1
            return Triple(at(yy, mi, 1), if (mi == 11) at(yy + 1, 0, 1) else at(yy, mi + 1, 1), q)
        }
        if (year != null) {
            q = q.replace(yearRx, " ")
            return Triple(at(year, 0, 1), at(year + 1, 0, 1), q)
        }
        return Triple(null, null, q)
    }
}
