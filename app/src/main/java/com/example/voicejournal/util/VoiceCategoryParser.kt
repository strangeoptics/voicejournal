package com.example.voicejournal.util

import com.example.voicejournal.data.Category
import com.example.voicejournal.data.JournalConstants
import java.util.Locale

/**
 * Shared smart category parser for voice-dictated text.
 * Matches the first spoken word against real category names and comma-separated aliases
 * (case-insensitive, excluding the virtual recycle-bin category "Gelöscht") and strips
 * the trigger word from the resulting entry text.
 */
object VoiceCategoryParser {

    fun parseRecognizedTextForCategory(
        text: String,
        categories: List<Category>,
        currentCategoryId: Int? = null
    ): Pair<Category, String> {
        val trimmedText = text.trim()
        val realCategories = categories.filterNot { JournalConstants.isVirtualDeletedCategory(it) }
        val defaultCat = if (currentCategoryId != null && currentCategoryId > 0) {
            realCategories.find { it.id == currentCategoryId }
                ?: realCategories.firstOrNull()
                ?: Category(category = "journal", aliases = "")
        } else {
            realCategories.firstOrNull() ?: Category(category = "journal", aliases = "")
        }

        if (trimmedText.isEmpty()) {
            return Pair(defaultCat, "")
        }

        // a) Extrahiere das erste Wort (ignoriere Satzzeichen und beachte Case-Insensitivity)
        val wordRegex = Regex("^([^\\s\\p{Punct}]+)")
        val matchResult = wordRegex.find(trimmedText)

        if (matchResult != null) {
            val firstWord = matchResult.groupValues[1].lowercase(Locale.ROOT)

            // b) Prüfe ob dieses Wort einer echten Kategorie oder deren Aliases entspricht (niemals 'Gelöscht')
            val matchedCategory = realCategories.find { category ->
                val catName = category.category.lowercase(Locale.ROOT)
                val aliases = category.aliases.split(',')
                    .map { it.trim().lowercase(Locale.ROOT) }
                    .filter { it.isNotEmpty() }

                firstWord == catName || aliases.contains(firstWord)
            }

            if (matchedCategory != null) {
                // c) Entferne das Trigger-Wort aus dem Text
                val removePrefixRegex = Regex("^[^\\s\\p{Punct}]+[\\s\\p{Punct}]*")
                var remainingText = trimmedText.replaceFirst(removePrefixRegex, "").trim()

                // Capitalize the first letter of the remaining text
                if (remainingText.isNotEmpty()) {
                    remainingText = remainingText.replaceFirstChar {
                        if (it.isLowerCase()) it.titlecase(Locale.getDefault()) else it.toString()
                    }
                }

                return Pair(matchedCategory, remainingText)
            }
        }

        return Pair(defaultCat, trimmedText)
    }

    fun parseRecognizedTextForCategory(
        text: String,
        categories: List<Category>,
        currentCategoryName: String
    ): Pair<Category, String> {
        val realCategories = categories.filterNot { JournalConstants.isVirtualDeletedCategory(it) }
        val matchedId = if (
            currentCategoryName.isNotBlank() &&
            !JournalConstants.isVirtualDeletedName(currentCategoryName)
        ) {
            realCategories.find { it.category == currentCategoryName }?.id
        } else {
            null
        }
        val effectiveCategories = if (
            matchedId == null &&
            currentCategoryName.isNotBlank() &&
            !JournalConstants.isVirtualDeletedName(currentCategoryName)
        ) {
            val synthetic = Category(id = Int.MAX_VALUE, category = currentCategoryName, aliases = "")
            listOf(synthetic) + realCategories
        } else {
            categories
        }
        val effectiveId = matchedId ?: effectiveCategories.firstOrNull { it.id == Int.MAX_VALUE }?.id
        val (chosen, remaining) = parseRecognizedTextForCategory(
            text = text,
            categories = effectiveCategories,
            currentCategoryId = effectiveId
        )
        return if (chosen.id == Int.MAX_VALUE) {
            Pair(chosen.copy(id = 0), remaining)
        } else {
            Pair(chosen, remaining)
        }
    }
}
