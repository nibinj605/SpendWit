package com.example.spendwit.data

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey
import java.security.MessageDigest
import java.util.Locale

@Entity(
    tableName = "custom_categories",
    indices = [
        Index(value = ["deleted", "type"]),
        Index(value = ["dirty"]),
    ],
)
data class CustomCategory(
    @PrimaryKey val id: String,
    val name: String,
    val type: String,
    val updatedAt: Long = System.currentTimeMillis(),
    val deleted: Boolean = false,
    val dirty: Boolean = true      // true = changed on this phone and not yet backed up
) {
    companion object {
        const val TYPE_EXPENSE = "EXPENSE"
        const val TYPE_INCOME = "INCOME"

        // Deterministic Firestore-safe ID so adding the same category on two devices merges cleanly
        fun makeId(type: String, name: String): String {
            val key = "${type.uppercase(Locale.ROOT)}:${name.trim().lowercase(Locale.ROOT)}"
            val digest = MessageDigest.getInstance("SHA-256").digest(key.toByteArray(Charsets.UTF_8))
            val hex = digest.take(12).joinToString("") { "%02x".format(it) }
            return "${type.lowercase(Locale.ROOT)}_$hex"
        }
    }
}
