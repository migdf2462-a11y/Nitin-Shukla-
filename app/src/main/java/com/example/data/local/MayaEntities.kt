package com.example.data.local

import androidx.room.Entity
import androidx.room.PrimaryKey

@Entity(tableName = "chat_messages")
data class ChatMessageEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val role: String, // "user" or "model"
    val text: String,
    val imagePath: String? = null,
    val persona: String = "maya",
    val timestamp: Long = System.currentTimeMillis(),
)

@Entity(tableName = "memories")
data class MemoryEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val content: String,
    val category: String = "General",
    val pinned: Boolean = false,
    val createdAt: Long = System.currentTimeMillis(),
)

@Entity(tableName = "documents")
data class DocumentEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val title: String,
    val body: String,
    val folder: String = "Notes",
    val updatedAt: Long = System.currentTimeMillis(),
)

@Entity(tableName = "maya_rules")
data class RuleEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val title: String,
    val triggerText: String,
    val actionText: String,
    val enabled: Boolean = true,
    val lastRunAt: Long? = null,
)

@Entity(tableName = "code_projects")
data class CodeProjectEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    val language: String,
    val code: String,
    val updatedAt: Long = System.currentTimeMillis(),
)

@Entity(tableName = "market_watchlist")
data class MarketWatchEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val symbol: String,
    val name: String,
    val assetType: String = "Stock",
    val targetNote: String = "",
    val addedAt: Long = System.currentTimeMillis(),
)

@Entity(tableName = "generated_images")
data class GeneratedImageEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val prompt: String,
    val filePath: String,
    val createdAt: Long = System.currentTimeMillis(),
)

@Entity(tableName = "notices")
data class NoticeEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val title: String,
    val body: String,
    val category: String = "System",
    val isRead: Boolean = false,
    val createdAt: Long = System.currentTimeMillis(),
)

@Entity(tableName = "marketing_items")
data class MarketingItemEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val kind: String, // "Lead", "Campaign", "Calendar"
    val title: String,
    val detail: String,
    val status: String = "Active",
    val createdAt: Long = System.currentTimeMillis(),
)
