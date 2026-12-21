package com.example.spendwit.data

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update
import kotlinx.coroutines.flow.Flow

@Dao
interface CustomCategoryDao {
    @Query("SELECT * FROM custom_categories WHERE deleted = 0 ORDER BY name COLLATE NOCASE ASC")
    fun getAllCustomCategories(): Flow<List<CustomCategory>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(category: CustomCategory)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertAll(categories: List<CustomCategory>)

    @Update
    suspend fun update(category: CustomCategory)

    @Query("SELECT * FROM custom_categories WHERE id = :id")
    suspend fun getById(id: String): CustomCategory?

    @Query("SELECT * FROM custom_categories WHERE id IN (:ids)")
    suspend fun getByIds(ids: List<String>): List<CustomCategory>

    @Query("SELECT * FROM custom_categories WHERE dirty = 1 AND id NOT LIKE 'test!_%' ESCAPE '!'")
    suspend fun getDirty(): List<CustomCategory>

    @Query("UPDATE custom_categories SET dirty = 0 WHERE id IN (:ids) AND updatedAt = :updatedAt")
    suspend fun markCleanByIds(ids: List<String>, updatedAt: Long)

    @Query("SELECT COUNT(*) FROM custom_categories WHERE dirty = 1 AND id NOT LIKE 'test!_%' ESCAPE '!'")
    fun dirtyCount(): Flow<Int>
}
