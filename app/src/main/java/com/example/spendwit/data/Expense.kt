package com.example.spendwit.data

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey
import java.util.UUID

@Entity(
    tableName = "expenses",
    indices = [
        Index(value = ["deleted", "dateMillis"]),
        Index(value = ["dirty"]),
    ],
)
data class Expense(
    @PrimaryKey val id: String = UUID.randomUUID().toString(),
    val name: String,
    val category: String,
    val amountCents: Long,
    val note: String = "",
    val dateMillis: Long = System.currentTimeMillis(),
    val isRecurring: Boolean = false,
    val recurringStartDateMillis: Long? = null,
    val recurringEndDateMillis: Long? = null,
    val recurringDays: String = "",
    val updatedAt: Long = System.currentTimeMillis(),
    val deleted: Boolean = false,
    val dirty: Boolean = true      // true = changed on this phone and not yet backed up
)