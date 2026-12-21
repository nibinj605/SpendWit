package com.example.spendwit

import com.example.spendwit.data.Budget
import com.example.spendwit.data.Expense
import com.example.spendwit.data.Income
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneId

class RecurringLogicTest {

    private val zone = ZoneId.of("UTC")

    private fun millis(year: Int, month: Int, day: Int): Long =
        LocalDate.of(year, month, day).atStartOfDay(zone).toInstant().toEpochMilli()

    private fun monthBounds(year: Int, month: Int): Pair<Long, Long> {
        val ym = YearMonth.of(year, month)
        val start = ym.atDay(1).atStartOfDay(zone).toInstant().toEpochMilli()
        val end = ym.plusMonths(1).atDay(1).atStartOfDay(zone).toInstant().toEpochMilli()
        return start to end
    }

    @Test
    fun daywiseRecurringExpense_countsMatchingDaysInMonth() {
        val (decStart, decEnd) = monthBounds(2026, 12)
        // Dec 1–14, 2026: Mondays (7, 14) and Wednesdays (2, 9) => 4 occurrences
        val expense = Expense(
            name = "Bus",
            category = "Transport",
            amountCents = 50_00L,
            dateMillis = millis(2026, 12, 1),
            isRecurring = true,
            recurringStartDateMillis = millis(2026, 12, 1),
            recurringEndDateMillis = millis(2026, 12, 14),
            recurringDays = "1,3"
        )

        assertEquals(4, expense.occurrencesInMonth(decStart, decEnd, zone))
        assertEquals(200_00L, expense.amountInMonth(decStart, decEnd, zone))

        val (janStart, janEnd) = monthBounds(2027, 1)
        assertEquals(0, expense.occurrencesInMonth(janStart, janEnd, zone))
    }

    @Test
    fun monthlyRecurringExpense_withoutDaySelection_countsOncePerActiveMonth() {
        val (decStart, decEnd) = monthBounds(2026, 12)
        val expense = Expense(
            name = "Rent",
            category = "Housing",
            amountCents = 15_000_00L,
            dateMillis = millis(2026, 12, 1),
            isRecurring = true,
            recurringStartDateMillis = millis(2026, 12, 1),
            recurringEndDateMillis = millis(2027, 2, 28),
            recurringDays = ""
        )

        assertEquals(1, expense.occurrencesInMonth(decStart, decEnd, zone))
        assertEquals(15_000_00L, expense.amountInMonth(decStart, decEnd, zone))
    }

    @Test
    fun recurringIncome_isActiveWithinStartAndEndDates() {
        val income = Income(
            name = "Salary",
            category = "Salary",
            amountCents = 50_000_00L,
            dateMillis = millis(2026, 12, 1),
            isRecurring = true,
            recurringStartDateMillis = millis(2026, 12, 1),
            recurringEndDateMillis = millis(2027, 1, 31)
        )

        val (novStart, novEnd) = monthBounds(2026, 11)
        val (decStart, decEnd) = monthBounds(2026, 12)
        val (janStart, janEnd) = monthBounds(2027, 1)
        val (febStart, febEnd) = monthBounds(2027, 2)

        assertFalse(income.isActiveInMonth(novStart, novEnd))
        assertTrue(income.isActiveInMonth(decStart, decEnd))
        assertTrue(income.isActiveInMonth(janStart, janEnd))
        assertFalse(income.isActiveInMonth(febStart, febEnd))
    }

    @Test
    fun recurringBudget_respectsStartAndEndDates() {
        val budget = Budget(
            category = "Food",
            limitCents = 10_000_00L,
            monthStartMillis = millis(2026, 12, 1),
            isRecurring = true,
            recurringStartDateMillis = millis(2026, 12, 1),
            recurringEndDateMillis = millis(2027, 1, 15)
        )

        val (novStart, novEnd) = monthBounds(2026, 11)
        val (decStart, decEnd) = monthBounds(2026, 12)
        val (janStart, janEnd) = monthBounds(2027, 1)
        val (febStart, febEnd) = monthBounds(2027, 2)

        assertFalse(budget.isActiveInMonth(novStart, novEnd))
        assertTrue(budget.isActiveInMonth(decStart, decEnd))
        assertTrue(budget.isActiveInMonth(janStart, janEnd))
        assertFalse(budget.isActiveInMonth(febStart, febEnd))
    }

    @Test
    fun recurringDaysFormatting_preservesWeekdayOrder() {
        val parsed = parseRecurringDays("5, 1, 3, 9")
        assertEquals(setOf(1, 3, 5), parsed)
        assertEquals("1,3,5", formatRecurringDaysCsv(parsed))
        assertEquals("Mon, Wed, Fri", formatRecurringDaysLabel("5,1,3"))
    }
}
