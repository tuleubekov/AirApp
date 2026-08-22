package com.berg.airapp.day10.db

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query

@Dao
interface MessageDao {
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(message: MessageEntity)

    @Query("SELECT * FROM strategy_messages WHERE strategyKey = :key ORDER BY timestamp ASC")
    suspend fun loadAll(key: String): List<MessageEntity>

    @Query("DELETE FROM strategy_messages WHERE strategyKey = :key")
    suspend fun deleteAll(key: String)
}

@Dao
interface FactsDao {
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(facts: FactsEntity)

    @Query("SELECT * FROM strategy_facts WHERE id = 1")
    suspend fun load(): FactsEntity?

    @Query("DELETE FROM strategy_facts")
    suspend fun deleteAll()
}

@Dao
interface BranchDao {
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertBranch(branch: BranchEntity)

    @Query("SELECT * FROM strategy_branches ORDER BY createdAt ASC")
    suspend fun loadAllBranches(): List<BranchEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertMessage(message: BranchMessageEntity)

    @Query("SELECT * FROM branch_messages WHERE branchId = :branchId ORDER BY timestamp ASC")
    suspend fun loadMessages(branchId: String): List<BranchMessageEntity>

    @Query("DELETE FROM branch_messages WHERE branchId = :branchId")
    suspend fun deleteMessages(branchId: String)

    @Query("DELETE FROM strategy_branches")
    suspend fun deleteAllBranches()

    @Query("DELETE FROM branch_messages")
    suspend fun deleteAllMessages()
}
