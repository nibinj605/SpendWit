package com.example.spendwit.data

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update
import kotlinx.coroutines.flow.Flow

@Dao
interface ExpenseDao {
    // Deleted entries stay in the table (for sync) but never show in the app
    @Query("SELECT * FROM expenses WHERE deleted = 0 ORDER BY dateMillis DESC")
    fun getAllExpenses(): Flow<List<Expense>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(expense: Expense)

    @Update
    suspend fun update(expense: Expense)

    // ---- Sync ----
    @Query("SELECT * FROM expenses WHERE id = :id")
    suspend fun getById(id: String): Expense?

    @Query("SELECT * FROM expenses WHERE id IN (:ids)")
    suspend fun getByIds(ids: List<String>): List<Expense>

    @Query("SELECT * FROM expenses WHERE dirty = 1 AND id NOT LIKE 'test!_%' ESCAPE '!'")
    suspend fun getDirty(): List<Expense>

    // Only clears the flag if the entry wasn't edited again while uploading
    @Query("UPDATE expenses SET dirty = 0 WHERE id = :id AND updatedAt = :updatedAt")
    suspend fun markClean(id: String, updatedAt: Long)

    @Query("UPDATE expenses SET dirty = 0 WHERE id IN (:ids) AND updatedAt = :updatedAt")
    suspend fun markCleanByIds(ids: List<String>, updatedAt: Long)

    @Query("SELECT COUNT(*) FROM expenses WHERE dirty = 1 AND id NOT LIKE 'test!_%' ESCAPE '!'")
    fun dirtyCount(): Flow<Int>

    // ---- Test data (ids starting with "test_"), see TestData.kt ----
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertAll(expenses: List<Expense>)

    @Query("DELETE FROM expenses WHERE id LIKE 'test!_%' ESCAPE '!'")
    suspend fun deleteTestData()
}