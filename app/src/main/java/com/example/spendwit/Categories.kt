package com.example.spendwit

object Categories {
    const val OTHER = "Other"
    const val MAX_CUSTOM_CATEGORY_LENGTH = 40

    // Catch-all categories always go to the bottom
    private val pinnedLast = setOf("Others", "Other")
    private val pinnedLastLower = pinnedLast.map { it.lowercase() }.toSet()

    private fun alphabetical(items: List<String>): List<String> {
        val (pinned, normal) = items.partition { it.lowercase() in pinnedLastLower }
        return normal.sortedBy { it.lowercase() } + pinned
    }

    val expense = alphabetical(
        listOf(
            "Housing", "Food", "Transport", "Health", "Shopping",
            "Lifestyle", "Education", "Travel", "Bills & Fees",
            "Savings & Investments", "Investments", OTHER
        )
    )

    // Edit this list freely
    val income = alphabetical(
        listOf(
            "Salary", "Business", "Freelance", "Investments",
            "Rental", "Gifts", "Refunds", OTHER
        )
    )

    val savingsCategories = setOf("Savings & Investments", "Investments", "Savings")

    fun isOther(category: String): Boolean =
        category.trim().lowercase() in pinnedLastLower

    fun normalizeCustomName(raw: String): String =
        raw.trim().replace(Regex("\\s+"), " ").take(MAX_CUSTOM_CATEGORY_LENGTH).trim()

    fun mergeWithCustom(defaults: List<String>, custom: List<String>): List<String> {
        val seen = LinkedHashMap<String, String>()
        defaults.forEach { cat ->
            val key = cat.trim().lowercase()
            if (key.isNotEmpty() && key !in seen) seen[key] = cat.trim()
        }
        custom.forEach { cat ->
            val normalized = normalizeCustomName(cat)
            val key = normalized.lowercase()
            if (key.isNotEmpty() && key !in pinnedLastLower && key !in seen) {
                seen[key] = normalized
            }
        }
        return alphabetical(seen.values.toList())
    }

    fun resolveCategory(
        selected: String,
        customInput: String,
        existingOptions: List<String>
    ): String {
        if (!isOther(selected)) return selected
        val normalized = normalizeCustomName(customInput)
        if (normalized.isBlank() || isOther(normalized)) return OTHER
        return existingOptions.firstOrNull { it.equals(normalized, ignoreCase = true) } ?: normalized
    }
}