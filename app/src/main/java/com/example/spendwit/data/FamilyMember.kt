package com.example.spendwit.data

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey
import java.util.UUID

@Entity(
    tableName = "family_members",
    indices = [
        Index(value = ["deleted", "name"]),
        Index(value = ["dirty"]),
        Index(value = ["email"]),
        Index(value = ["linkId"]),
    ],
)
data class FamilyMember(
    @PrimaryKey val id: String = UUID.randomUUID().toString(),
    val name: String,
    val relationship: String,
    val email: String = "",
    val note: String = "",
    val linkedUid: String = "",
    val status: String = STATUS_PENDING,
    val linkId: String = "",
    val updatedAt: Long = System.currentTimeMillis(),
    val deleted: Boolean = false,
    val dirty: Boolean = true
) {
    companion object {
        const val STATUS_PENDING = "PENDING"
        const val STATUS_APPROVED = "APPROVED"
    }
}
