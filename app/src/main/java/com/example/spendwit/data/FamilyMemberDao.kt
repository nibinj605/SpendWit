package com.example.spendwit.data

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update
import kotlinx.coroutines.flow.Flow

@Dao
interface FamilyMemberDao {
    @Query("SELECT * FROM family_members WHERE deleted = 0 ORDER BY name COLLATE NOCASE ASC")
    fun getAllFamilyMembers(): Flow<List<FamilyMember>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(member: FamilyMember)

    @Update
    suspend fun update(member: FamilyMember)

    @Query("SELECT * FROM family_members WHERE id = :id")
    suspend fun getById(id: String): FamilyMember?

    @Query("SELECT * FROM family_members WHERE email = :email LIMIT 1")
    suspend fun getByEmail(email: String): FamilyMember?

    @Query("SELECT * FROM family_members WHERE linkId = :linkId LIMIT 1")
    suspend fun getByLinkId(linkId: String): FamilyMember?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertAll(members: List<FamilyMember>)

    @Query("SELECT * FROM family_members WHERE id IN (:ids)")
    suspend fun getByIds(ids: List<String>): List<FamilyMember>

    @Query("SELECT * FROM family_members WHERE dirty = 1 AND id NOT LIKE 'test!_%' ESCAPE '!'")
    suspend fun getDirty(): List<FamilyMember>

    @Query("UPDATE family_members SET dirty = 0 WHERE id = :id AND updatedAt = :updatedAt")
    suspend fun markClean(id: String, updatedAt: Long)

    @Query("UPDATE family_members SET dirty = 0 WHERE id IN (:ids) AND updatedAt = :updatedAt")
    suspend fun markCleanByIds(ids: List<String>, updatedAt: Long)

    @Query("UPDATE family_members SET linkedUid = :linkedUid WHERE id = :id")
    suspend fun updateLinkedUid(id: String, linkedUid: String)

    @Query("SELECT COUNT(*) FROM family_members WHERE dirty = 1 AND id NOT LIKE 'test!_%' ESCAPE '!'")
    fun dirtyCount(): Flow<Int>
}
