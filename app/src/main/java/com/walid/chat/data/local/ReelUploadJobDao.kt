package com.walid.chat.data.local

import androidx.room.Dao
import androidx.room.Entity
import androidx.room.Index
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

/**
 * Strictly local Room persistence for resilient/resumable Reel upload jobs.
 * Every query is scoped by [ownerUid] so another account on the same device
 * cannot observe, resume, or cancel another user's pending uploads.
 */
@Entity(
    tableName = "reel_upload_jobs",
    indices = [
        Index(value = ["ownerUid", "updatedAt"]),
        Index(value = ["reelId"], unique = true)
    ]
)
data class ReelUploadJobEntity(
    @PrimaryKey val uploadId: String,
    val reelId: String,
    val ownerUid: String,
    val caption: String,
    val sourceUri: String,
    val preparedFilePath: String? = null,
    val contentType: String = "video/mp4",
    val storagePath: String = "",
    val totalBytes: Long = 0L,
    val confirmedUploadedBytes: Long = 0L,
    val uploadState: String,
    val retryCount: Int = 0,
    val lastError: String? = null,
    val providerAssetId: String? = null,
    val providerUploadSession: String? = null,
    val uploadedVideoUrl: String? = null,
    val uploadUrl: String? = null,
    val uploadParamsJson: String? = null,
    val signatureExpiresAtSec: Long = 0L,
    val createdAt: Long = System.currentTimeMillis(),
    val updatedAt: Long = System.currentTimeMillis()
)

@Dao
interface ReelUploadJobDao {
    @Query("SELECT * FROM reel_upload_jobs WHERE ownerUid = :ownerUid ORDER BY updatedAt DESC")
    fun observeJobsForUser(ownerUid: String): Flow<List<ReelUploadJobEntity>>

    @Query(
        """
        SELECT * FROM reel_upload_jobs
        WHERE ownerUid = :ownerUid
          AND uploadState NOT IN ('PUBLISHED', 'CANCELLED')
        ORDER BY updatedAt DESC
        """
    )
    fun observeActiveJobsForUser(ownerUid: String): Flow<List<ReelUploadJobEntity>>

    @Query("SELECT * FROM reel_upload_jobs WHERE ownerUid = :ownerUid AND uploadId = :uploadId LIMIT 1")
    suspend fun getJobForUser(ownerUid: String, uploadId: String): ReelUploadJobEntity?

    @Query("SELECT * FROM reel_upload_jobs WHERE ownerUid = :ownerUid AND reelId = :reelId LIMIT 1")
    suspend fun getJobByReelId(ownerUid: String, reelId: String): ReelUploadJobEntity?

    @Query(
        """
        SELECT * FROM reel_upload_jobs
        WHERE ownerUid = :ownerUid
          AND uploadState IN ('QUEUED', 'WAITING_FOR_NETWORK', 'RETRYABLE_FAILURE', 'PREPARING', 'UPLOADING', 'VERIFYING', 'PUBLISHING')
        ORDER BY createdAt ASC
        """
    )
    suspend fun getRecoverableJobsForUser(ownerUid: String): List<ReelUploadJobEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertJob(job: ReelUploadJobEntity)

    @Query(
        """
        UPDATE reel_upload_jobs
        SET uploadState = :state,
            confirmedUploadedBytes = :confirmedBytes,
            lastError = :lastError,
            updatedAt = :updatedAt
        WHERE ownerUid = :ownerUid AND uploadId = :uploadId
        """
    )
    suspend fun updateProgress(
        ownerUid: String,
        uploadId: String,
        state: String,
        confirmedBytes: Long,
        lastError: String?,
        updatedAt: Long = System.currentTimeMillis()
    )

    @Query("DELETE FROM reel_upload_jobs WHERE ownerUid = :ownerUid AND uploadId = :uploadId")
    suspend fun deleteJobForUser(ownerUid: String, uploadId: String)

    @Query("DELETE FROM reel_upload_jobs WHERE ownerUid = :ownerUid AND uploadState IN ('PUBLISHED', 'CANCELLED')")
    suspend fun pruneFinishedJobsForUser(ownerUid: String)

    @Query("DELETE FROM reel_upload_jobs")
    suspend fun clearAllJobs()
}
