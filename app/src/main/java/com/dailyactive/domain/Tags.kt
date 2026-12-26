package com.dailyactive.domain

/*
 * Tags are stored in Session.tags (and Template.tags) as one comma-separated, lowercase string.
 * These helpers are the only place that knows that format.
 */

/** Lowercases, trims and drops empty or duplicate tags, keeping first-seen order. */
fun normalizeTags(tags: Iterable<String>): List<String> =
    tags.map { normalizeTag(it) }.filter { it.isNotEmpty() }.distinct()

/** One tag: lowercase, trimmed, inner whitespace collapsed, commas removed (they separate tags). */
fun normalizeTag(tag: String): String = tag.replace(',', ' ').trim().lowercase().replace(Regex("\\s+"), " ")

fun parseTags(stored: String): List<String> = normalizeTags(stored.split(','))

fun formatTags(tags: Iterable<String>): String = normalizeTags(tags).joinToString(",")

/** Every tag in [stored], most used first, ties alphabetical. */
fun tagsByUse(stored: Iterable<String>): List<String> =
    stored.flatMap { parseTags(it) }
        .groupingBy { it }.eachCount()
        .entries.sortedWith(compareByDescending<Map.Entry<String, Int>> { it.value }.thenBy { it.key })
        .map { it.key }

/**
 * Autocomplete: known tags that start with (then contain) what's typed, minus ones already chosen.
 * With nothing typed it returns the most used tags.
 */
fun suggestTags(known: List<String>, typed: String, chosen: Collection<String>, limit: Int = 8): List<String> {
    val q = normalizeTag(typed)
    val pool = known.filter { it !in chosen && it != q }
    if (q.isEmpty()) return pool.take(limit)
    val prefix = pool.filter { it.startsWith(q) }
    val inner = pool.filter { !it.startsWith(q) && q in it }
    return (prefix + inner).take(limit)
}
