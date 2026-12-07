package com.smartgallery.finder.clip

import org.json.JSONObject

/** Byte-level BPE tokenizer compatible with OpenAI CLIP (vocab.json + merges.txt, HuggingFace format). */
class ClipTokenizer(vocabJson: String, mergesTxt: String) {
    class Encoded(val ids: LongArray, val length: Int)

    private val vocab = HashMap<String, Int>()
    private val ranks = HashMap<Pair<String, String>, Int>()
    private val byteToChar = bytesToUnicode()
    private val cache = HashMap<String, List<String>>()
    private val pattern = Regex(
        "<\\|startoftext\\|>|<\\|endoftext\\|>|'s|'t|'re|'ve|'m|'ll|'d|[\\p{L}]+|[\\p{N}]|[^\\s\\p{L}\\p{N}]+",
        RegexOption.IGNORE_CASE
    )

    init {
        val o = JSONObject(vocabJson)
        for (k in o.keys()) vocab[k] = o.getInt(k)
        var rank = 0
        for (line in mergesTxt.lineSequence()) {
            if (line.startsWith("#version") || line.isBlank()) continue
            val p = line.split(" ")
            if (p.size == 2) ranks[p[0] to p[1]] = rank++
        }
    }

    fun encode(text: String, maxLen: Int = 77): Encoded {
        val sot = vocab["<|startoftext|>"] ?: 49406
        val eot = vocab["<|endoftext|>"] ?: 49407
        val ids = ArrayList<Int>()
        ids.add(sot)
        val clean = text.replace(Regex("\\s+"), " ").trim().lowercase()
        for (m in pattern.findAll(clean)) {
            val tok = m.value.toByteArray(Charsets.UTF_8)
                .joinToString("") { byteToChar[it.toInt() and 0xff].toString() }
            for (piece in bpe(tok)) vocab[piece]?.let { ids.add(it) }
        }
        ids.add(eot)
        val out = LongArray(maxLen)
        val n = minOf(ids.size, maxLen)
        for (i in 0 until n) out[i] = ids[i].toLong()
        if (ids.size > maxLen) out[maxLen - 1] = eot.toLong()
        return Encoded(out, n)
    }

    private fun bpe(token: String): List<String> {
        cache[token]?.let { return it }
        var word: List<String> = token.map { it.toString() }
        if (word.isEmpty()) return word
        word = word.dropLast(1) + (word.last() + "</w>")
        while (word.size > 1) {
            var best = Int.MAX_VALUE
            var bi = -1
            for (i in 0 until word.size - 1) {
                val r = ranks[word[i] to word[i + 1]]
                if (r != null && r < best) { best = r; bi = i }
            }
            if (bi < 0) break
            val a = word[bi]
            val b = word[bi + 1]
            val merged = ArrayList<String>()
            var i = 0
            while (i < word.size) {
                if (i < word.size - 1 && word[i] == a && word[i + 1] == b) { merged.add(a + b); i += 2 }
                else { merged.add(word[i]); i++ }
            }
            word = merged
        }
        cache[token] = word
        return word
    }

    private fun bytesToUnicode(): Map<Int, Char> {
        val bs = ArrayList<Int>()
        bs.addAll((33..126).toList()); bs.addAll((161..172).toList()); bs.addAll((174..255).toList())
        val cs = ArrayList<Int>(bs)
        var n = 0
        for (b in 0 until 256) if (b !in bs) { bs.add(b); cs.add(256 + n); n++ }
        return bs.indices.associate { bs[it] to cs[it].toChar() }
    }
}
