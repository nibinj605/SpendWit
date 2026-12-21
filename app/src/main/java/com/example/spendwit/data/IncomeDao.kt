package com.example.spendwit.data

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update
import kotlinx.coroutines.flow.Flow

@Dao
interface IncomeDao {
    @Query("SELECT * FROM incomes WHERE deleted = 0 ORDER BY dateMillis DESC")
    fun getAllIncomes(): Flow<List<Income>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(income: Income)

    @Update
    suspend fun update(income: Income)

    // ---- Sync ----
    @Query("SELECT * FROM incomes WHERE id = :id")
    suspend fun getById(id: String): Income?

    @Query("SELECT * FROM incomes WHERE id IN (:ids)")
    suspend fun getByIds(ids: List<String>): List<Income>

    @Query("SELECT * FROM incomes WHERE dirty = 1 AND id NOT LIKE 'test!_%' ESCAPE '!'")
    suspend fun getDirty(): List<Income>

    @Query("UPDATE incomes SET dirty = 0 WHERE id = :id AND updatedAt = :updatedAt")
    suspend fun markClean(id: String, updatedAt: Long)

    @Query("UPDATE incomes SET dirty = 0 WHERE id IN (:ids) AND updatedAt = :updatedAt")
    suspend fun markCleanByIds(ids: List<String>, updatedAt: Long)

    @Query("SELECT COUNT(*) FROM incomes WHERE dirty = 1 AND id NOT LIKE 'test!_%' ESCAPE '!'")
    fun dirtyCount(): Flow<Int>

    // ---- Test data (ids starting with "test_"), see TestData.kt ----
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertAll(incomes: List<Income>)

    @Query("DELETE FROM incomes WHERE id LIKE 'test!_%' ESCAPE '!'")
    suspend fun deleteTestData()
}