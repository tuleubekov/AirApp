package com.berg.airapp.day9.db

interface ContextStorage {
    suspend fun saveMessage(message: MessageEntity)
    suspend fun loadRecentMessages(): List<MessageEntity>
    suspend fun deleteMessages(ids: List<String>)
    suspend fun loadSummary(): String
    suspend fun saveSummary(text: String)
    suspend fun clearAll()
}

class ContextStorageImpl(
    private val messageDao: MessageDao,
    private val summaryDao: SummaryDao
) : ContextStorage {

    override suspend fun saveMessage(message: MessageEntity) =
        messageDao.insert(message)

    override suspend fun loadRecentMessages(): List<MessageEntity> =
        messageDao.loadAll()

    override suspend fun deleteMessages(ids: List<String>) =
        messageDao.deleteByIds(ids)

    override suspend fun loadSummary(): String =
        summaryDao.loadText() ?: ""

    override suspend fun saveSummary(text: String) =
        summaryDao.upsert(SummaryEntity(text = text, updatedAt = System.currentTimeMillis()))

    override suspend fun clearAll() {
        messageDao.deleteAll()
        summaryDao.deleteAll()
    }
}
