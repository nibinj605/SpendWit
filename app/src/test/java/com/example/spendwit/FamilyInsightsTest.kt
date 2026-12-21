package com.example.spendwit

import com.example.spendwit.data.Expense
import com.example.spendwit.data.Income
import org.junit.Assert.assertEquals
import org.junit.Test

class FamilyInsightsTest {

    @Test
    fun mergeFamilyInsightsPayloads_combinesAllMembersDeduplicatesAndFiltersDeleted() {
        val alice = MemberInsightPayload(
            uid = "uid-alice",
            name = "Alice",
            expenses = listOf(
                Expense(id = "e1", name = "Groceries", category = "Food", amountCents = 120_00L, dateMillis = 2000L),
                Expense(id = "e-del", name = "Deleted", category = "Food", amountCents = 999_00L, dateMillis = 5000L, deleted = true)
            ),
            incomes = listOf(
                Income(id = "i1", name = "Salary", category = "Salary", amountCents = 50_000_00L, dateMillis = 1500L)
            )
        )
        val bob = MemberInsightPayload(
            uid = "uid-bob",
            name = "Bob",
            expenses = listOf(
                Expense(id = "e2", name = "Bus", category = "Transport", amountCents = 80_00L, dateMillis = 3000L)
            ),
            incomes = listOf(
                Income(id = "i2", name = "Freelance", category = "Freelance", amountCents = 10_000_00L, dateMillis = 4000L),
                Income(id = "i-del", name = "Old", category = "Other", amountCents = 500_00L, dateMillis = 6000L, deleted = true)
            )
        )
        val duplicateAlice = MemberInsightPayload(
            uid = "uid-alice",
            name = "Alice",
            expenses = alice.expenses,
            incomes = alice.incomes
        )
        val self = MemberInsightPayload(
            uid = "uid-self",
            name = "Me",
            expenses = listOf(
                Expense(id = "e-self", name = "Self", category = "Food", amountCents = 50_00L, dateMillis = 9000L)
            ),
            incomes = emptyList()
        )

        val (expenses, incomes, names) = mergeFamilyInsightsPayloads(
            payloads = listOf(alice, bob, duplicateAlice, self),
            excludeUid = "uid-self"
        )

        assertEquals(listOf("Alice", "Bob"), names)
        assertEquals(listOf("e2", "e1"), expenses.map { it.id })
        assertEquals(200_00L, expenses.sumOf { it.amountCents })
        assertEquals(listOf("i2", "i1"), incomes.map { it.id })
        assertEquals(60_000_00L, incomes.sumOf { it.amountCents })
    }
}
