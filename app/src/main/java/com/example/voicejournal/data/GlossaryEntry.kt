package com.example.voicejournal.data

import androidx.compose.runtime.Immutable
import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey
import kotlinx.serialization.Serializable
import java.util.Locale
import java.util.UUID

@Immutable
@Serializable
@Entity(
    tableName = "glossary_entries",
    indices = [
        Index(value = ["normalizedTerm"], unique = true)
    ]
)
data class GlossaryEntry(
    @PrimaryKey
    @Serializable(with = UuidSerializer::class)
    val id: UUID = UUID.randomUUID(),
    val term: String,
    val normalizedTerm: String,
    val aliases: String = "",
    val description: String,
    val createdAt: Long = System.currentTimeMillis(),
    val updatedAt: Long = System.currentTimeMillis()
)

object GlossaryUtils {

    private val WHITESPACE_REGEX = Regex("\\s+")
    private val ALIAS_SPLIT_REGEX = Regex("[,;\\n]+")

    /**
     * Normalizes a term, alias, or raw `?Wort_Wort` key for case-insensitive lookup.
     * Underscores are treated as spaces so `?Morbus_Crohn` matches `"Morbus Crohn"`.
     */
    fun normalizeKey(raw: String): String {
        val cleaned = raw
            .removePrefix("?")
            .replace('_', ' ')
            .trim()
            .replace(WHITESPACE_REGEX, " ")
        return cleaned.lowercase(Locale.GERMAN).replace("ẞ", "ß")
    }

    /**
     * Formats a raw `?Wort_Wort` token or user term for display (underscores -> spaces).
     */
    fun displayTerm(raw: String): String {
        return raw
            .removePrefix("?")
            .replace('_', ' ')
            .trim()
            .replace(WHITESPACE_REGEX, " ")
    }

    /**
     * Converts a term or selected phrase into `?Wort_Wort` inline markup.
     * Returns empty string if [raw] contains no letters or digits.
     */
    fun formatAsMarkup(raw: String): String {
        val display = displayTerm(raw)
        if (display.isEmpty()) return ""
        val token = display.replace(' ', '_')
        return "?$token"
    }

    /**
     * Parses comma/semicolon/newline-separated aliases into trimmed, deduplicated display strings.
     */
    fun parseAliases(rawAliases: String, excludeNormalizedTerm: String? = null): List<String> {
        if (rawAliases.isBlank()) return emptyList()
        val seen = LinkedHashSet<String>()
        if (!excludeNormalizedTerm.isNullOrBlank()) {
            seen.add(excludeNormalizedTerm)
        }
        val result = ArrayList<String>()
        for (part in ALIAS_SPLIT_REGEX.split(rawAliases)) {
            val display = displayTerm(part)
            val norm = normalizeKey(display)
            if (norm.isNotEmpty() && seen.add(norm)) {
                result.add(display)
            }
        }
        return result
    }

    fun formatAliases(aliases: Collection<String>, excludeNormalizedTerm: String? = null): String {
        val seen = LinkedHashSet<String>()
        if (!excludeNormalizedTerm.isNullOrBlank()) {
            seen.add(excludeNormalizedTerm)
        }
        val cleaned = ArrayList<String>()
        for (raw in aliases) {
            val display = displayTerm(raw)
            val norm = normalizeKey(display)
            if (norm.isNotEmpty() && seen.add(norm)) {
                cleaned.add(display)
            }
        }
        return cleaned.joinToString(", ")
    }

    fun mergeAliases(
        existingAliases: String,
        additionalAliases: String,
        excludeNormalizedTerm: String? = null
    ): String {
        val combined = parseAliases(existingAliases, excludeNormalizedTerm) +
            parseAliases(additionalAliases, excludeNormalizedTerm)
        return formatAliases(combined, excludeNormalizedTerm)
    }
}

@Immutable
class GlossaryIndex private constructor(
    private val lookupMap: Map<String, GlossaryEntry>,
    val entries: List<GlossaryEntry>
) {
    fun resolve(rawKeyOrDisplay: String): GlossaryEntry? {
        val key = GlossaryUtils.normalizeKey(rawKeyOrDisplay)
        if (key.isEmpty()) return null
        return lookupMap[key]
    }

    fun contains(rawKeyOrDisplay: String): Boolean = resolve(rawKeyOrDisplay) != null

    val isEmpty: Boolean get() = entries.isEmpty()

    companion object {
        val EMPTY = GlossaryIndex(emptyMap(), emptyList())

        fun fromEntries(entries: List<GlossaryEntry>): GlossaryIndex {
            if (entries.isEmpty()) return EMPTY
            val map = HashMap<String, GlossaryEntry>(entries.size * 2)
            // Primary terms take precedence over aliases
            for (entry in entries) {
                val primaryKey = GlossaryUtils.normalizeKey(entry.term)
                    .ifEmpty { entry.normalizedTerm }
                if (primaryKey.isNotEmpty()) {
                    map[primaryKey] = entry
                }
            }
            for (entry in entries) {
                val aliases = GlossaryUtils.parseAliases(entry.aliases, entry.normalizedTerm)
                for (alias in aliases) {
                    val aliasKey = GlossaryUtils.normalizeKey(alias)
                    if (aliasKey.isNotEmpty() && aliasKey !in map) {
                        map[aliasKey] = entry
                    }
                }
            }
            return GlossaryIndex(map, entries)
        }
    }
}
