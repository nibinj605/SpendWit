package com.example.spendwit.data

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey
import java.util.UUID

@Entity(
    tableName = "budgets",
    indices = [
        Index(value = ["deleted", "monthStartMillis"]),
        Index(value = ["dirty"]),
    ],
)
data class Budget(
    @PrimaryKey val id: String = UUID.randomUUID().toString(),
    val category: String,
    val limitCents: Long,
    val monthStartMillis: Long,
    val isRecurring: Boolean = false,
    val recurringStartDateMillis: Long? = null,
    val recurringEndDateMillis: Long? = null,
    val lastNotifiedThreshold: Int = 0,
    val updatedAt: Long = System.currentTimeMillis(),
    val deleted: Boolean = false,
    val dirty: Boolean = true
)
