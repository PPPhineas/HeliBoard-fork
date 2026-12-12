// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.latin.pinyin

import java.io.InputStream

internal data class PinyinChoice(val text: String, val consumed: Int)

/** Lower costs correspond to more frequent words in the AOSP PinyinIME lexicon. */
internal class PinyinLexicon(private val open: (Char) -> InputStream) {
    private data class Entry(val spelling: String, val word: String, val cost: Int) {
        // A user-supplied apostrophe must fall on a syllable boundary.
        fun matches(input: String): Boolean {
            if ('\'' !in input) return true
            var pos = 0
            for (c in input) {
                if (c != '\'' && spelling.getOrNull(pos) == '\'') pos++
                if (spelling.getOrNull(pos++) != c) return false
            }
            return true
        }
    }

    private class Bucket {
        val words = HashMap<String, MutableList<Entry>>()
        val completions = HashMap<String, MutableList<Entry>>()
    }

    private val buckets = HashMap<Char, Bucket>()
    private fun bucket(initial: Char) = buckets.getOrPut(initial) {
        Bucket().apply {
            if (initial in "abcdefghjklmnopqrstwxyz") {
                open(initial).bufferedReader().useLines { lines ->
                    lines.forEach { line ->
                        val (spelling, word, cost) = line.split('\t')
                        val entry = Entry(spelling, word, cost.toInt())
                        words.getOrPut(spelling.replace("'", "")) { ArrayList() }.add(entry)
                        if (word.length == 1 && spelling.length > 1) {
                            for (length in 1 until spelling.length)
                                completions.getOrPut(spelling.take(length)) { ArrayList() }.add(entry)
                        }
                    }
                }
                words.values.forEach { it.sortBy(Entry::cost) }
                completions.values.forEach { it.sortBy(Entry::cost) }
            }
        }
    }

    fun glideSpellings(initial: Char): Set<String> = bucket(initial).words.keys

    fun candidates(raw: String): List<PinyinChoice> {
        val input = raw.trimEnd('\'')
        if (input.isEmpty()) return emptyList()
        val n = input.length
        val bestCost = IntArray(n + 1) { Int.MAX_VALUE }
        val bestWord = arrayOfNulls<String>(n + 1)
        val prefixes = ArrayList<PinyinChoice>()
        bestCost[n] = 0
        bestWord[n] = ""
        for (start in n - 1 downTo 0) {
            if (input[start] == '\'') continue
            val bucket = bucket(input[start])
            for (end in minOf(n, start + 48) downTo start + 1) {
                if (input[end - 1] == '\'') continue
                val part = input.substring(start, end)
                val key = part.replace("'", "")
                val entries = bucket.words[key] ?: continue
                val next = if (input.getOrNull(end) == '\'') end + 1 else end
                val match = entries.firstOrNull { it.matches(part) } ?: continue
                if (bestCost[next] != Int.MAX_VALUE && match.cost + bestCost[next] < bestCost[start]) {
                    bestCost[start] = match.cost + bestCost[next]
                    bestWord[start] = match.word + bestWord[next]
                }
                if (start == 0) entries.asSequence().filter { it.matches(part) }.take(60)
                    .mapTo(prefixes) { PinyinChoice(it.word, if (next == n) raw.length else next) }
            }
        }
        val choices = ArrayList<PinyinChoice>()
        bestWord[0]?.let { choices.add(PinyinChoice(it, raw.length)) }
        choices.addAll(prefixes)
        if ('\'' !in input) bucket(input.first()).completions[input]?.take(20)?.forEach {
            choices.add(PinyinChoice(it.word, raw.length))
        }
        return choices.distinct().take(60)
    }
}

