package com.example.spendwit.data

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update
import kotlinx.coroutines.flow.Flow

@Dao
interface BudgetDao {
    @Query("SELECT * FROM budgets WHERE deleted = 0 ORDER BY monthStartMillis DESC")
    fun getAllBudgets(): Flow<List<Budget>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(budget: Budget)

    @Update
    suspend fun update(budget: Budget)

    @Query("SELECT * FROM budgets WHERE id = :id")
    suspend fun getById(id: String): Budget?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertAll(budgets: List<Budget>)

    @Query("SELECT * FROM budgets WHERE id IN (:ids)")
    suspend fun getByIds(ids: List<String>): List<Budget>

    @Query("SELECT * FROM budgets WHERE dirty = 1 AND id NOT LIKE 'test!_%' ESCAPE '!'")
    suspend fun getDirty(): List<Budget>

    @Query("UPDATE budgets SET dirty = 0 WHERE id = :id AND updatedAt = :updatedAt")
    suspend fun markClean(id: String, updatedAt: Long)

    @Query("UPDATE budgets SET dirty = 0 WHERE id IN (:ids) AND updatedAt = :updatedAt")
    suspend fun markCleanByIds(ids: List<String>, updatedAt: Long)

    @Query("SELECT COUNT(*) FROM budgets WHERE dirty = 1 AND id NOT LIKE 'test!_%' ESCAPE '!'")
    fun dirtyCount(): Flow<Int>
}
