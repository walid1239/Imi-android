package com.walid.chat.data.local

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

@Database(
    entities = [
        CachedChatEntity::class,
        CachedMessageEntity::class,
        CachedProfileEntity::class,
        ReelBookmarkEntity::class,
        ReelBehaviorEntity::class
    ],
    version = 3,
    exportSchema = false
)
abstract class ImiChatDatabase : RoomDatabase() {
    abstract fun chatDao(): ChatDao

    companion object {
        private const val DB_NAME = "imi_chat_cache.db"

        val MIGRATION_1_2: Migration = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `reel_bookmarks` (
                        `reelId` TEXT NOT NULL,
                        `authorUid` TEXT NOT NULL,
                        `authorHandle` TEXT NOT NULL,
                        `caption` TEXT NOT NULL,
                        `videoUrl` TEXT NOT NULL,
                        `thumbnailUrl` TEXT,
                        `likesCount` INTEGER NOT NULL,
                        `viewsCount` INTEGER NOT NULL,
                        `savedAtMillis` INTEGER NOT NULL,
                        PRIMARY KEY(`reelId`)
                    )
                    """.trimIndent()
                )
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `reel_behavior` (
                        `reelId` TEXT NOT NULL,
                        `authorUid` TEXT NOT NULL,
                        `tagsCsv` TEXT NOT NULL,
                        `totalWatchMs` INTEGER NOT NULL,
                        `maxCompletionRatio` REAL NOT NULL,
                        `skipCount` INTEGER NOT NULL,
                        `liked` INTEGER NOT NULL,
                        `commented` INTEGER NOT NULL,
                        `shared` INTEGER NOT NULL,
                        `bookmarked` INTEGER NOT NULL,
                        `lastInteractedAtMillis` INTEGER NOT NULL,
                        PRIMARY KEY(`reelId`)
                    )
                    """.trimIndent()
                )
            }
        }

        val MIGRATION_2_3: Migration = object : Migration(2, 3) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "ALTER TABLE `cached_messages` ADD COLUMN `editedAtMillis` INTEGER NOT NULL DEFAULT 0"
                )
            }
        }

        @Volatile
        private var instance: ImiChatDatabase? = null

        fun getInstance(context: Context): ImiChatDatabase {
            return instance ?: synchronized(this) {
                instance ?: Room.databaseBuilder(
                    context.applicationContext,
                    ImiChatDatabase::class.java,
                    DB_NAME
                )
                    .addMigrations(MIGRATION_1_2, MIGRATION_2_3)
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
