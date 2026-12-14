package com.example.data.local

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase

@Database(
    entities = [
        ChatMessageEntity::class,
        MemoryEntity::class,
        DocumentEntity::class,
        RuleEntity::class,
        CodeProjectEntity::class,
        MarketWatchEntity::class,
        GeneratedImageEntity::class,
        NoticeEntity::class,
        MarketingItemEntity::class,
    ],
    version = 1,
    exportSchema = false,
)
abstract class MayaDatabase : RoomDatabase() {
    abstract fun mayaDao(): MayaDao

    companion object {
        @Volatile
        private var INSTANCE: MayaDatabase? = null

        fun getInstance(context: Context): MayaDatabase {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: Room.databaseBuilder(
                    context.applicationContext,
                    MayaDatabase::class.java,
                    "maya_local.db"
                ).build().also { INSTANCE = it }
            }
        }
    }
}
