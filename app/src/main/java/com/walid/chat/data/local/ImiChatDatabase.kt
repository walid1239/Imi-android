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
        ReelBehaviorEntity::class,
        ReelUploadJobEntity::class,
        OutboxOperationEntity::class,
        SyncStateEntity::class,
        MessageTombstoneEntity::class
    ],
    version = 7,
    exportSchema = false
)
abstract class ImiChatDatabase : RoomDatabase() {
    abstract fun chatDao(): ChatDao
    abstract fun reelUploadJobDao(): ReelUploadJobDao

    companion object {
        const val DB_NAME = "imi_chat_cache.db"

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

        val MIGRATION_3_4: Migration = object : Migration(3, 4) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `reel_upload_jobs` (
                        `uploadId` TEXT NOT NULL,
                        `reelId` TEXT NOT NULL,
                        `ownerUid` TEXT NOT NULL,
                        `caption` TEXT NOT NULL,
                        `sourceUri` TEXT NOT NULL,
                        `preparedFilePath` TEXT,
                        `contentType` TEXT NOT NULL,
                        `storagePath` TEXT NOT NULL,
                        `totalBytes` INTEGER NOT NULL,
                        `confirmedUploadedBytes` INTEGER NOT NULL,
                        `uploadState` TEXT NOT NULL,
                        `retryCount` INTEGER NOT NULL,
                        `lastError` TEXT,
                        `providerAssetId` TEXT,
                        `providerUploadSession` TEXT,
                        `uploadedVideoUrl` TEXT,
                        `uploadUrl` TEXT,
                        `uploadParamsJson` TEXT,
                        `signatureExpiresAtSec` INTEGER NOT NULL,
                        `createdAt` INTEGER NOT NULL,
                        `updatedAt` INTEGER NOT NULL,
                        PRIMARY KEY(`uploadId`)
                    )
                    """.trimIndent()
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_reel_upload_jobs_ownerUid_updatedAt` ON `reel_upload_jobs` (`ownerUid`, `updatedAt`)"
                )
                db.execSQL(
                    "CREATE UNIQUE INDEX IF NOT EXISTS `index_reel_upload_jobs_reelId` ON `reel_upload_jobs` (`reelId`)"
                )
            }
        }

        val MIGRATION_4_5: Migration = object : Migration(4, 5) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "ALTER TABLE `cached_messages` ADD COLUMN `clientCreatedAtMillis` INTEGER NOT NULL DEFAULT 0"
                )
                db.execSQL(
                    "ALTER TABLE `cached_messages` ADD COLUMN `lifecycleState` TEXT NOT NULL DEFAULT 'SENT'"
                )
            }
        }

        val MIGRATION_5_6: Migration = object : Migration(5, 6) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "ALTER TABLE `cached_chats` ADD COLUMN `ownerUid` TEXT NOT NULL DEFAULT ''"
                )
                db.execSQL(
                    "ALTER TABLE `cached_chats` ADD COLUMN `lastSyncedAtMillis` INTEGER NOT NULL DEFAULT 0"
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_cached_chats_ownerUid_lastMessageAtMillis` ON `cached_chats` (`ownerUid`, `lastMessageAtMillis`)"
                )

                db.execSQL(
                    "ALTER TABLE `cached_messages` ADD COLUMN `ownerUid` TEXT NOT NULL DEFAULT ''"
                )
                db.execSQL(
                    "ALTER TABLE `cached_messages` ADD COLUMN `hasPendingWrites` INTEGER NOT NULL DEFAULT 0"
                )
                db.execSQL(
                    "ALTER TABLE `cached_messages` ADD COLUMN `isDeleted` INTEGER NOT NULL DEFAULT 0"
                )
                db.execSQL(
                    "ALTER TABLE `cached_messages` ADD COLUMN `deletedAtMillis` INTEGER NOT NULL DEFAULT 0"
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_cached_messages_ownerUid_chatId_createdAtMillis` ON `cached_messages` (`ownerUid`, `chatId`, `createdAtMillis`)"
                )

                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `outbox_operations` (
                        `clientMessageId` TEXT NOT NULL,
                        `ownerUid` TEXT NOT NULL,
                        `conversationId` TEXT NOT NULL,
                        `operationType` TEXT NOT NULL,
                        `sealedPayload` TEXT NOT NULL,
                        `sealedReplyText` TEXT,
                        `replyToId` TEXT,
                        `replyToSender` TEXT,
                        `localMediaPath` TEXT,
                        `durationSeconds` INTEGER NOT NULL,
                        `state` TEXT NOT NULL,
                        `retryCount` INTEGER NOT NULL,
                        `nextRetryAtMillis` INTEGER NOT NULL,
                        `lastErrorCode` TEXT,
                        `lastErrorMessage` TEXT,
                        `createdAtMillis` INTEGER NOT NULL,
                        `updatedAtMillis` INTEGER NOT NULL,
                        PRIMARY KEY(`clientMessageId`)
                    )
                    """.trimIndent()
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_outbox_operations_ownerUid_state_nextRetryAtMillis` ON `outbox_operations` (`ownerUid`, `state`, `nextRetryAtMillis`)"
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_outbox_operations_ownerUid_conversationId_createdAtMillis` ON `outbox_operations` (`ownerUid`, `conversationId`, `createdAtMillis`)"
                )

                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `sync_state` (
                        `ownerUid` TEXT NOT NULL,
                        `conversationId` TEXT NOT NULL,
                        `lastSyncedServerAtMillis` INTEGER NOT NULL,
                        `lastSyncedMessageId` TEXT,
                        `oldestLoadedAtMillis` INTEGER NOT NULL,
                        `gapDetected` INTEGER NOT NULL,
                        `consecutiveErrors` INTEGER NOT NULL,
                        `updatedAtMillis` INTEGER NOT NULL,
                        PRIMARY KEY(`ownerUid`, `conversationId`)
                    )
                    """.trimIndent()
                )

                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `message_tombstones` (
                        `ownerUid` TEXT NOT NULL,
                        `conversationId` TEXT NOT NULL,
                        `messageId` TEXT NOT NULL,
                        `scope` TEXT NOT NULL,
                        `deletedAtMillis` INTEGER NOT NULL,
                        `expiresAtMillis` INTEGER NOT NULL,
                        PRIMARY KEY(`ownerUid`, `conversationId`, `messageId`)
                    )
                    """.trimIndent()
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_message_tombstones_expiresAtMillis` ON `message_tombstones` (`expiresAtMillis`)"
                )
            }
        }

        val MIGRATION_6_7: Migration = object : Migration(6, 7) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "ALTER TABLE `cached_chats` ADD COLUMN `keyEpoch` INTEGER NOT NULL DEFAULT 1"
                )
            }
        }

        val ALL_MIGRATIONS: Array<Migration> = arrayOf(
            MIGRATION_1_2,
            MIGRATION_2_3,
            MIGRATION_3_4,
            MIGRATION_4_5,
            MIGRATION_5_6,
            MIGRATION_6_7
        )

        @Volatile
        private var instance: ImiChatDatabase? = null

        fun getInstance(context: Context): ImiChatDatabase {
            return instance ?: synchronized(this) {
                instance ?: Room.databaseBuilder(
                    context.applicationContext,
                    ImiChatDatabase::class.java,
                    DB_NAME
                )
                    .addMigrations(*ALL_MIGRATIONS)
                    .build()
                    .also { instance = it }
            }
        }

        suspend fun clearOwnerDataSafely(context: Context, ownerUid: String) {
            if (ownerUid.isBlank()) return
            withContext(Dispatchers.IO) {
                runCatching {
                    val db = getInstance(context)
                    db.chatDao().clearOwnerData(ownerUid)
                }
            }
        }

        suspend fun clearAllTablesSafely(context: Context) {
            withContext(Dispatchers.IO) {
                runCatching {
                    val db = getInstance(context)
                    db.chatDao().clearAll()
                    db.reelUploadJobDao().clearAllJobs()
                }
            }
        }
    }
}
