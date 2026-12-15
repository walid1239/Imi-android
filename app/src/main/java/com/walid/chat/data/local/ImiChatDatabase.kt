package com.walid.chat.data.local

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

@Database(
    entities = [
        CachedChatEntity::class,
        CachedMessageEntity::class,
        CachedProfileEntity::class
    ],
    version = 1,
    exportSchema = false
)
abstract class ImiChatDatabase : RoomDatabase() {
    abstract fun chatDao(): ChatDao

    companion object {
        private const val DB_NAME = "imi_chat_cache.db"

        @Volatile
        private var instance: ImiChatDatabase? = null

        fun getInstance(context: Context): ImiChatDatabase {
            return instance ?: synchronized(this) {
                instance ?: Room.databaseBuilder(
                    context.applicationContext,
                    ImiChatDatabase::class.java,
                    DB_NAME
                )
                    .fallbackToDestructiveMigration(dropAllTables = true)
                    .build()
                    .also { instance = it }
            }
        }

        suspend fun clearAllTablesSafely(context: Context) {
            withContext(Dispatchers.IO) {
                runCatching {
                    getInstance(context).chatDao().clearAll()
                }
            }
        }
    }
}
