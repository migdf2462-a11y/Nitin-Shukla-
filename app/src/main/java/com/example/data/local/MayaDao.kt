package com.example.data.local

import androidx.room.Dao
import androidx.room.Delete
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update
import kotlinx.coroutines.flow.Flow

@Dao
interface MayaDao {
    // Chat
    @Query("SELECT * FROM chat_messages ORDER BY timestamp ASC, id ASC")
    fun observeMessages(): Flow<List<ChatMessageEntity>>

    @Query("SELECT * FROM chat_messages ORDER BY timestamp ASC, id ASC")
    suspend fun getAllMessages(): List<ChatMessageEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertMessage(message: ChatMessageEntity): Long

    @Query("DELETE FROM chat_messages")
    suspend fun clearChat()

    // Memories
    @Query("SELECT * FROM memories ORDER BY pinned DESC, createdAt DESC")
    fun observeMemories(): Flow<List<MemoryEntity>>

    @Query("SELECT * FROM memories ORDER BY pinned DESC, createdAt DESC")
    suspend fun getAllMemories(): List<MemoryEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertMemory(memory: MemoryEntity): Long

    @Update
    suspend fun updateMemory(memory: MemoryEntity)

    @Delete
    suspend fun deleteMemory(memory: MemoryEntity)

    @Query("DELETE FROM memories")
    suspend fun clearMemories()

    // Documents
    @Query("SELECT * FROM documents ORDER BY updatedAt DESC")
    fun observeDocuments(): Flow<List<DocumentEntity>>

    @Query("SELECT * FROM documents ORDER BY updatedAt DESC")
    suspend fun getAllDocuments(): List<DocumentEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertDocument(document: DocumentEntity): Long

    @Delete
    suspend fun deleteDocument(document: DocumentEntity)

    // Rules
    @Query("SELECT * FROM maya_rules ORDER BY id DESC")
    fun observeRules(): Flow<List<RuleEntity>>

    @Query("SELECT * FROM maya_rules ORDER BY id DESC")
    suspend fun getAllRules(): List<RuleEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertRule(rule: RuleEntity): Long

    @Delete
    suspend fun deleteRule(rule: RuleEntity)

    // Code Projects
    @Query("SELECT * FROM code_projects ORDER BY updatedAt DESC")
    fun observeCodeProjects(): Flow<List<CodeProjectEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertCodeProject(project: CodeProjectEntity): Long

    @Delete
    suspend fun deleteCodeProject(project: CodeProjectEntity)

    // Market Watchlist
    @Query("SELECT * FROM market_watchlist ORDER BY addedAt DESC")
    fun observeWatchlist(): Flow<List<MarketWatchEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertWatchItem(item: MarketWatchEntity): Long

    @Delete
    suspend fun deleteWatchItem(item: MarketWatchEntity)

    // Generated Images
    @Query("SELECT * FROM generated_images ORDER BY createdAt DESC")
    fun observeGeneratedImages(): Flow<List<GeneratedImageEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertGeneratedImage(image: GeneratedImageEntity): Long

    @Delete
    suspend fun deleteGeneratedImage(image: GeneratedImageEntity)

    // Notices
    @Query("SELECT * FROM notices ORDER BY createdAt DESC")
    fun observeNotices(): Flow<List<NoticeEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertNotice(notice: NoticeEntity): Long

    @Query("UPDATE notices SET isRead = 1")
    suspend fun markAllNoticesRead()

    @Query("DELETE FROM notices")
    suspend fun clearNotices()

    // Marketing Items
    @Query("SELECT * FROM marketing_items ORDER BY createdAt DESC")
    fun observeMarketingItems(): Flow<List<MarketingItemEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertMarketingItem(item: MarketingItemEntity): Long

    @Delete
    suspend fun deleteMarketingItem(item: MarketingItemEntity)
}
