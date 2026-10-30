package com.biofield.filemanager.data.db

import androidx.room.Entity
import androidx.room.Fts4
import androidx.room.Index
import androidx.room.PrimaryKey

@Entity(
    tableName = "indexed_files",
    indices = [Index(value = ["path"], unique = true), Index("parent"), Index("category"), Index("size"), Index("mtime")],
)
data class IndexedFileEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val path: String,
    val name: String,
    val parent: String,
    val size: Long,
    val mtime: Long,
    val mime: String,
    val isDir: Boolean,
    /** Ordinal of [com.biofield.filemanager.domain.FileCategory]. */
    val category: Int,
    val indexedAt: Long,
)

@Fts4(contentEntity = IndexedFileEntity::class, tokenizer = androidx.room.FtsOptions.TOKENIZER_UNICODE61)
@Entity(tableName = "indexed_files_fts")
data class IndexedFileFts(val name: String, val path: String)

enum class OperationType { COPY, MOVE, DELETE, TRASH, RESTORE, EXTRACT, COMPRESS, EMPTY_TRASH }

enum class OperationState { PENDING, RUNNING, DONE, PARTIAL, FAILED, CANCELLED, TIME_LIMIT }

enum class ItemState { PENDING, RUNNING, DONE, SKIPPED, FAILED }

enum class ConflictPolicy { ASK, SKIP, REPLACE, KEEP_BOTH }

@Entity(tableName = "operations", indices = [Index("state"), Index("createdAt")])
data class OperationEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val type: OperationType,
    val state: OperationState = OperationState.PENDING,
    val createdAt: Long = System.currentTimeMillis(),
    val finishedAt: Long = 0,
    /** Destination folder for copy/move/extract; archive path for compress. */
    val destination: String = "",
    val totalBytes: Long = 0,
    val doneBytes: Long = 0,
    val totalItems: Int = 0,
    val doneItems: Int = 0,
    val failedItems: Int = 0,
    val skippedItems: Int = 0,
    val conflictPolicy: ConflictPolicy = ConflictPolicy.ASK,
    val currentItem: String = "",
    val message: String = "",
)

@Entity(
    tableName = "operation_items",
    indices = [Index("opId"), Index(value = ["opId", "state"])],
)
data class OperationItemEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val opId: Long,
    val source: String,
    val target: String = "",
    val size: Long = 0,
    val bytesDone: Long = 0,
    val state: ItemState = ItemState.PENDING,
    val failureReason: String = "",
    val attempts: Int = 0,
    val isDirectory: Boolean = false,
)

@Entity(tableName = "trash", indices = [Index("deletedAt")])
data class TrashEntity(
    @PrimaryKey val trashPath: String,
    val originalPath: String,
    val name: String,
    val deletedAt: Long,
    val size: Long,
    val isDirectory: Boolean,
)

@Entity(tableName = "favorites")
data class FavoriteEntity(
    @PrimaryKey val path: String,
    val name: String,
    val isDirectory: Boolean,
    val addedAt: Long = System.currentTimeMillis(),
)

@Entity(tableName = "recents", indices = [Index("openedAt")])
data class RecentEntity(
    @PrimaryKey val path: String,
    val name: String,
    val isDirectory: Boolean,
    val openedAt: Long = System.currentTimeMillis(),
)

/** Cache of (path, size, mtime, hash) for the duplicate finder; re-runs are incremental. */
@Entity(tableName = "hash_cache", indices = [Index("size"), Index("hash")])
data class HashCacheEntity(
    @PrimaryKey val path: String,
    val size: Long,
    val mtime: Long,
    val hash: String?,
    val scannedAt: Long,
)

@Entity(tableName = "duplicate_groups", indices = [Index("hash")])
data class DuplicateEntryEntity(
    @PrimaryKey val path: String,
    val hash: String,
    val size: Long,
)
