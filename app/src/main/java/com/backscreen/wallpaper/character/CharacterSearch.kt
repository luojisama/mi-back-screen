package com.backscreen.wallpaper.character

import java.text.Normalizer
import java.util.Locale
import kotlin.math.abs
import kotlin.math.min

internal class CharacterSearch(models: List<CharacterModel>, private val romanize: (String) -> String) {
    private data class Entry(val model: CharacterModel, val words: Set<String>, val phrases: Set<String>)

    private val pinyin = mutableMapOf<String, String>()
    private fun forms(text: String, includeInitials: Boolean = true): Set<String> {
        val exact = normalized(text)
        if (exact.none(::isHan)) return setOf(exact)
        val latin = pinyin.getOrPut(text) { romanize(text) }
        val initials = if (includeInitials) wordBreak.findAll(latin).map { it.value.first() }.joinToString("") else ""
        return setOf(exact, normalized(latin), normalized(initials)).filterTo(mutableSetOf()) { it.isNotEmpty() }
    }

    private val entries = models.map { model ->
        val names = (listOf(model.name, model.nameEn) + model.aliases).flatMap { forms(it) }.toSet()
        val variants = (listOf(model.variant, model.variantZh) + model.variantAliases).flatMap { forms(it) }.toSet()
        val words = names + variants + normalized(model.id)
        val phrases = buildSet {
            for (name in names) for (variant in variants) {
                add(name + variant)
                add(variant + name)
            }
        }
        Entry(model, words, phrases)
    }

    fun find(input: String): List<CharacterModel> {
        val query = normalized(input.take(80))
        if (query.isEmpty()) return entries.map { it.model }
        // Preserve Han runs, so e.g. "女仆tok" can match across both writing systems.
        val tokens = wordBreak.findAll(input.take(80)).map { forms(it.value, includeInitials = false) }.toList()
        val queries = forms(input.take(80), includeInitials = false)
        return entries.mapNotNull { entry ->
            val whole = queries.minOf { spelling ->
                min(
                    entry.words.minOfOrNull { rank(it, spelling, fuzzy = true) } ?: NO_MATCH,
                    entry.phrases.minOfOrNull { rank(it, spelling, fuzzy = false) } ?: NO_MATCH,
                )
            }
            val parts = if (tokens.size < 2) NO_MATCH else {
                val scores = tokens.map { spellings ->
                    entry.words.minOf { field -> spellings.minOf { rank(field, it, fuzzy = true) } }
                }
                if (NO_MATCH in scores) NO_MATCH else 10 + scores.sum()
            }
            val score = min(whole, parts)
            if (score == NO_MATCH) null else entry.model to score
        }.sortedBy { it.second }.map { it.first }
    }

    private fun rank(field: String, query: String, fuzzy: Boolean): Int = when {
        field == query -> 0
        field.startsWith(query) -> 10
        field.contains(query) -> 20
        !fuzzy || query.length < 3 -> NO_MATCH
        isShortSubsequence(field, query) -> 40
        query.none(::isHan) && near(field, query) -> 60
        else -> NO_MATCH
    }

    private fun isShortSubsequence(field: String, query: String): Boolean {
        if (field.length - query.length !in 1..3) return false
        var index = 0
        for (letter in field) if (letter == query[index] && ++index == query.length) return true
        return false
    }

    // Bounded edit distance with adjacent swaps, for misspellings like "yuuak".
    private fun near(field: String, query: String): Boolean {
        val limit = if (query.length >= 7) 2 else 1
        if (abs(field.length - query.length) > limit) return false
        var twoBack = IntArray(field.length + 1)
        var previous = IntArray(field.length + 1) { it }
        var current = IntArray(field.length + 1)
        for (i in 1..query.length) {
            current[0] = i
            for (j in 1..field.length) {
                current[j] = minOf(current[j - 1] + 1, previous[j] + 1,
                    previous[j - 1] + if (query[i - 1] == field[j - 1]) 0 else 1)
                if (i > 1 && j > 1 && query[i - 1] == field[j - 2] && query[i - 2] == field[j - 1]) {
                    current[j] = min(current[j], twoBack[j - 2] + 1)
                }
            }
            val reusable = twoBack
            twoBack = previous
            previous = current
            current = reusable
        }
        return previous[field.length] <= limit
    }

    private companion object {
        const val NO_MATCH = Int.MAX_VALUE
        val wordBreak = Regex("[\\p{IsHan}]+|[\\p{IsLatin}\\p{M}0-9]+")
        fun isHan(c: Char) = Character.UnicodeScript.of(c.code) == Character.UnicodeScript.HAN
        fun normalized(s: String) =
            Normalizer.normalize(s, Normalizer.Form.NFKD).lowercase(Locale.ROOT).filter(Char::isLetterOrDigit)
    }
}
