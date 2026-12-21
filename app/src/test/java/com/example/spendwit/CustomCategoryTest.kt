package com.example.spendwit

import com.example.spendwit.data.CustomCategory
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class CustomCategoryTest {

    @Test
    fun isOther_matchesOtherAndOthersCaseInsensitively() {
        assertTrue(Categories.isOther("Other"))
        assertTrue(Categories.isOther("Others"))
        assertTrue(Categories.isOther(" other "))
        assertFalse(Categories.isOther("Food"))
        assertFalse(Categories.isOther(""))
    }

    @Test
    fun mergeWithCustom_deduplicatesSortsAndPinsOtherLast() {
        val merged = Categories.mergeWithCustom(
            defaults = listOf("Bills & Fees", "Food", "Other"),
            custom = listOf("food", "Pet Care", "Art", "Others", "  ")
        )
        assertEquals(
            listOf("Art", "Bills & Fees", "Food", "Pet Care", "Other"),
            merged
        )
    }

    @Test
    fun resolveCategory_handlesNormalBlankNormalizedAndExisting() {
        val existing = listOf("Bills & Fees", "Food", "Pet Care", "Other")

        assertEquals("Food", Categories.resolveCategory("Food", "Ignored", existing))
        assertEquals("Other", Categories.resolveCategory("Other", "", existing))
        assertEquals("Other", Categories.resolveCategory("Other", "   ", existing))
        assertEquals("Other", Categories.resolveCategory("Other", "others", existing))
        assertEquals("Food", Categories.resolveCategory("Other", "  food ", existing))
        assertEquals("Pet Care", Categories.resolveCategory("Other", "pet  care", existing))
        assertEquals("Subscriptions", Categories.resolveCategory("Others", "  Subscriptions  ", existing))
    }

    @Test
    fun resolveCategory_capsCustomCategoryLength() {
        val longName = "A".repeat(60)
        val resolved = Categories.resolveCategory("Other", longName, Categories.expense)
        assertEquals(Categories.MAX_CUSTOM_CATEGORY_LENGTH, resolved.length)
    }

    @Test
    fun makeId_isDeterministicTypeScopedAndFirestoreSafe() {
        val expId1 = CustomCategory.makeId(CustomCategory.TYPE_EXPENSE, "Pet Care")
        val expId2 = CustomCategory.makeId(CustomCategory.TYPE_EXPENSE, "  pet care ")
        val incId = CustomCategory.makeId(CustomCategory.TYPE_INCOME, "Pet Care")

        assertEquals(expId1, expId2)
        assertNotEquals(expId1, incId)
        assertFalse(expId1.contains("/"))
        assertTrue(expId1.matches(Regex("^[a-z]+_[0-9a-f]+$")))
    }
}
