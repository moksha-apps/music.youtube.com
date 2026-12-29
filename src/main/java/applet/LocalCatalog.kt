package applet

import java.text.Collator
import java.text.Normalizer

private val accents = Regex("[\\u0300-\\u036f]")
private val spaces = Regex("\\s+")

internal fun searchKey(text: String): String =
    Normalizer.normalize(text.trim().lowercase(), Normalizer.Form.NFD)
        .replace(accents, "").replace(spaces, " ")

// Rebuild only when the current, verified page changes. Nothing is written to disk.
internal class PageSuggestions(phrases: List<String>) {
    private val terms = buildMap<String, String> {
        for (phrase in phrases) {
            val key = searchKey(phrase)
            if (key.isNotEmpty()) putIfAbsent(key, phrase.trim())
        }
    }

    fun recentMatches(query: String, recent: List<String>): List<String> {
        val key = searchKey(query)
        return if (key.isEmpty()) recent else recent.filter { searchKey(it).contains(key) }
    }

    fun matching(query: String, recent: List<String>): List<String> {
        val key = searchKey(query)
        if (key.isEmpty()) return emptyList()
        val words = key.split(' ')
        val excluded = recent.mapTo(mutableSetOf(), ::searchKey)
        val ranked = List(4) { mutableListOf<String>() }
        for ((candidate, phrase) in terms) {
            if (candidate in excluded) continue
            val rank = when {
                candidate == key -> 0
                candidate.startsWith(key) -> 1
                candidate.contains(key) -> 2
                words.size > 1 && words.all { candidate.contains(it) } -> 3
                else -> continue
            }
            if (ranked[rank].size < 5) ranked[rank].add(phrase)
        }
        return ranked.flatten().take(5)
    }
}

// Move only rows inside a single shelf. Null titles mark fixed entries such
// as a detail header or a playlist suggestion. Stable ties preserve repeats.
internal data class OrderEntry(val id: String, val section: String, val title: String?)

internal fun orderPage(entries: List<OrderEntry>, order: String): List<String> {
    if (order != "A to Z" && order != "Z to A") return entries.map { it.id }
    val collator = Collator.getInstance().apply { strength = Collator.PRIMARY }
    val compare = Comparator<OrderEntry> { left, right -> collator.compare(left.title.orEmpty(), right.title.orEmpty()) }
    val ordered = entries.toMutableList()
    var start = 0
    while (start < ordered.size) {
        val first = ordered[start]
        var end = start + 1
        if (first.title != null) {
            while (end < ordered.size && ordered[end].title != null && ordered[end].section == first.section) end++
            ordered.subList(start, end).sortWith(if (order == "A to Z") compare else compare.reversed())
        }
        start = end
    }
    return ordered.map { it.id }
}
