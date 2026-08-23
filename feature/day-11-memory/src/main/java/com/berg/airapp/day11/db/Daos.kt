package com.berg.airapp.day11.db

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query

@Dao
interface ProfileFactDao {
    @Query("SELECT * FROM profile_facts ORDER BY updatedAt ASC")
    suspend fun loadAll(): List<ProfileFactEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(fact: ProfileFactEntity)

    @Query("DELETE FROM profile_facts")
    suspend fun deleteAll()
}

@Dao
interface WorkingFactDao {
    @Query("SELECT * FROM working_facts ORDER BY updatedAt ASC")
    suspend fun loadAll(): List<WorkingFactEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(fact: WorkingFactEntity)

    @Query("DELETE FROM working_facts")
    suspend fun deleteAll()
}
