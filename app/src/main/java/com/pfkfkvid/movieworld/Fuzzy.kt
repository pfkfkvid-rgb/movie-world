package com.pfkfkvid.movieworld

import java.util.Locale

/** Pure Kotlin typo-tolerant title matching (Damerau-Levenshtein). */
object Fuzzy {
    fun normalize(s: String): String =
        s.lowercase(Locale.ROOT)
            .replace(Regex("[^\\p{L}\\p{M}\\p{N}]+"), " ")
            .trim()

    fun distance(a: String, b: String): Int {
        val d = Array(a.length + 1) { IntArray(b.length + 1) }
        for (i in 0..a.length) d[i][0] = i
        for (j in 0..b.length) d[0][j] = j
        for (i in 1..a.length) {
            for (j in 1..b.length) {
                val cost = if (a[i - 1] == b[j - 1]) 0 else 1
                d[i][j] = minOf(d[i - 1][j] + 1, d[i][j - 1] + 1, d[i - 1][j - 1] + cost)
                if (i > 1 && j > 1 && a[i - 1] == b[j - 2] && a[i - 2] == b[j - 1]) {
                    d[i][j] = minOf(d[i][j], d[i - 2][j - 2] + 1)
                }
            }
        }
        return d[a.length][b.length]
    }

    /** Best distance between the query and the whole title or any same-length run of its words. */
    fun titleDistance(query: String, title: String): Int {
        val q = normalize(query)
        val t = normalize(title)
        if (q.isEmpty() || t.isEmpty()) return Int.MAX_VALUE
        var best = distance(q, t)
        val words = t.split(" ")
        val n = q.split(" ").size
        if (words.size > n) {
            for (i in 0..words.size - n) {
                best = minOf(best, distance(q, words.subList(i, i + n).joinToString(" ")))
            }
        }
        return best
    }

    fun allowedTypos(query: String): Int {
        val length = normalize(query).length
        return when {
            length < 3 -> 0
            length <= 4 -> 1
            else -> 2
        }
    }

    fun matches(query: String, title: String): Boolean =
        normalize(title).contains(normalize(query)) ||
            titleDistance(query, title) <= allowedTypos(query)

    /** Extra server queries that survive a typo: shorter prefixes, single words, one letter dropped. */
    fun queryVariants(query: String): List<String> {
        val q = normalize(query)
        val words = q.split(" ")
        val variants = LinkedHashSet<String>()
        if (words.size > 1) words.filter { it.length >= 3 }.forEach { variants.add(it) }
        if (q.length >= 5) {
            variants.add(q.dropLast(1))
            variants.add(q.dropLast(2))
            variants.add(q.take(q.length / 2 + 1))
        }
        if (q.length in 4..12) for (i in 1 until q.length) variants.add(q.removeRange(i, i + 1))
        variants.remove(q)
        return variants.map { it.trim() }.filter { it.length >= 3 }.distinct().take(8)
    }
}
