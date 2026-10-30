package com.biofield.filemanager.data.db

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import androidx.room.Update
import androidx.room.Upsert
import kotlinx.coroutines.flow.Flow

@Dao
interface IndexedFileDao {
    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertAll(items: List<IndexedFileEntity>)

    @Query("DELETE FROM indexed_files WHERE path IN (:paths)")
    suspend fun deleteByPaths(paths: List<String>)

    /**
     * Replace-by-path. Deliberately delete + insert instead of INSERT OR REPLACE: SQLite does not run
     * DELETE triggers for rows evicted by REPLACE conflict resolution (unless recursive_triggers is on),
     * so Room's external-content FTS sync triggers would leave a stale docid in `indexed_files_fts`
     * for every re-indexed file and the FTS index would grow on each rebuild.
     */
    @Transaction
    suspend fun upsertAll(items: List<IndexedFileEntity>) {
        if (items.isEmpty()) return
        items.chunked(400).forEach { chunk ->
            deleteByPaths(chunk.map { it.path })
            insertAll(chunk)
        }
    }

    @Query("DELETE FROM indexed_files WHERE parent = :parent AND indexedAt < :olderThan")
    suspend fun deleteStaleInParent(parent: String, olderThan: Long)

    @Query("DELETE FROM indexed_files WHERE indexedAt < :olderThan")
    suspend fun deleteStale(olderThan: Long)

    @Query("DELETE FROM indexed_files WHERE path = :path OR path LIKE :prefix")
    suspend fun deletePathAndChildren(path: String, prefix: String)

    @Query("DELETE FROM indexed_files")
    suspend fun clear()

    @Query("SELECT COUNT(*) FROM indexed_files")
    suspend fun count(): Int

    @Query("SELECT COUNT(*) FROM indexed_files")
    fun countFlow(): Flow<Int>

    @Query(
        "SELECT f.* FROM indexed_files f JOIN indexed_files_fts fts ON f.id = fts.rowid " +
            "WHERE indexed_files_fts MATCH :match LIMIT :limit",
    )
    suspend fun searchFts(match: String, limit: Int): List<IndexedFileEntity>

    @Query("SELECT * FROM indexed_files WHERE name LIKE :like ESCAPE '\\' LIMIT :limit")
    suspend fun searchLike(like: String, limit: Int): List<IndexedFileEntity>

    @Query("SELECT * FROM indexed_files WHERE isDir = 0 AND category = :category ORDER BY mtime DESC LIMIT :limit")
    suspend fun byCategory(category: Int, limit: Int): List<IndexedFileEntity>

    @Query("SELECT * FROM indexed_files WHERE isDir = 0 AND size >= :minSize ORDER BY size DESC LIMIT :limit")
    suspend fun largeFiles(minSize: Long, limit: Int): List<IndexedFileEntity>

    @Query("SELECT * FROM indexed_files WHERE isDir = 0 ORDER BY mtime DESC LIMIT :limit")
    suspend fun recent(limit: Int): List<IndexedFileEntity>

    @Query("SELECT category, COUNT(*) AS count, SUM(size) AS bytes FROM indexed_files WHERE isDir = 0 GROUP BY category")
    suspend fun categoryTotals(): List<CategoryTotal>

    @Query("SELECT category, COUNT(*) AS count, SUM(size) AS bytes FROM indexed_files WHERE isDir = 0 GROUP BY category")
    fun categoryTotalsFlow(): Flow<List<CategoryTotal>>

    @Query("SELECT size FROM indexed_files WHERE isDir = 0 AND size >= :minSize")
    suspend fun allSizes(minSize: Long): List<Long>

    @Query("SELECT * FROM indexed_files WHERE isDir = 0 AND size IN (:sizes)")
    suspend fun filesWithSizes(sizes: List<Long>): List<IndexedFileEntity>

    @Query("SELECT MAX(indexedAt) FROM indexed_files")
    suspend fun lastIndexedAt(): Long?
}

data class CategoryTotal(val category: Int, val count: Int, val bytes: Long)

@Dao
interface OperationDao {
    @Insert suspend fun insert(op: OperationEntity): Long

    @Insert suspend fun insertItems(items: List<OperationItemEntity>)

    @Update suspend fun update(op: OperationEntity)

    @Update suspend fun updateItem(item: OperationItemEntity)

    @Query("SELECT * FROM operations WHERE id = :id")
    suspend fun get(id: Long): OperationEntity?

    @Query("SELECT * FROM operations WHERE id = :id")
    fun observe(id: Long): Flow<OperationEntity?>

    @Query("SELECT * FROM operations ORDER BY createdAt DESC LIMIT 50")
    fun observeAll(): Flow<List<OperationEntity>>

    @Query("SELECT * FROM operations WHERE state IN ('PENDING','RUNNING') ORDER BY createdAt ASC")
    suspend fun pendingOrRunning(): List<OperationEntity>

    @Query("SELECT * FROM operations WHERE state IN ('PENDING','RUNNING') ORDER BY createdAt ASC")
    fun observeActive(): Flow<List<OperationEntity>>

    @Query("SELECT * FROM operation_items WHERE opId = :opId ORDER BY id ASC")
    suspend fun items(opId: Long): List<OperationItemEntity>

    @Query("SELECT * FROM operation_items WHERE opId = :opId ORDER BY id ASC")
    fun observeItems(opId: Long): Flow<List<OperationItemEntity>>

    @Query("SELECT * FROM operation_items WHERE opId = :opId AND state IN ('PENDING','RUNNING') ORDER BY id ASC")
    suspend fun unfinishedItems(opId: Long): List<OperationItemEntity>

    @Query("UPDATE operation_items SET state = 'PENDING', failureReason = '', bytesDone = 0 WHERE opId = :opId AND state = 'FAILED'")
    suspend fun resetFailedItems(opId: Long)

    @Query("UPDATE operations SET state = :state, finishedAt = :finishedAt, message = :message WHERE id = :id")
    suspend fun setState(id: Long, state: OperationState, finishedAt: Long, message: String = "")

    @Query(
        "UPDATE operations SET doneBytes = :doneBytes, doneItems = :doneItems, failedItems = :failedItems, " +
            "skippedItems = :skippedItems, currentItem = :currentItem WHERE id = :id",
    )
    suspend fun setProgress(id: Long, doneBytes: Long, doneItems: Int, failedItems: Int, skippedItems: Int, currentItem: String)

    @Query("UPDATE operations SET state = 'CANCELLED', finishedAt = :now WHERE state IN ('PENDING','RUNNING')")
    suspend fun cancelAllActive(now: Long)

    /** Re-queues operations paused by the Android 15 dataSync time limit; returns how many. */
    @Query("UPDATE operations SET state = 'PENDING', finishedAt = 0 WHERE state = 'TIME_LIMIT'")
    suspend fun resumeTimedOut(): Int

    @Query("DELETE FROM operations WHERE state NOT IN ('PENDING','RUNNING') AND createdAt < :olderThan")
    suspend fun pruneFinished(olderThan: Long)

    @Query("DELETE FROM operation_items WHERE opId NOT IN (SELECT id FROM operations)")
    suspend fun pruneOrphanItems()

    @Query("DELETE FROM operations WHERE id = :id")
    suspend fun delete(id: Long)

    @Query("DELETE FROM operation_items WHERE opId = :id")
    suspend fun deleteItems(id: Long)

    @Transaction
    suspend fun deleteOperation(id: Long) {
        deleteItems(id)
        delete(id)
    }
}

@Dao
interface TrashDao {
    @Upsert suspend fun upsert(item: TrashEntity)

    @Query("DELETE FROM trash WHERE trashPath = :trashPath")
    suspend fun delete(trashPath: String)

    @Query("SELECT * FROM trash ORDER BY deletedAt DESC")
    fun observeAll(): Flow<List<TrashEntity>>

    @Query("SELECT * FROM trash")
    suspend fun all(): List<TrashEntity>

    @Query("SELECT * FROM trash WHERE trashPath = :trashPath")
    suspend fun get(trashPath: String): TrashEntity?

    @Query("SELECT * FROM trash WHERE deletedAt < :olderThan")
    suspend fun olderThan(olderThan: Long): List<TrashEntity>

    @Query("SELECT COUNT(*) FROM trash")
    fun countFlow(): Flow<Int>

    @Query("SELECT COALESCE(SUM(size), 0) FROM trash")
    fun totalSizeFlow(): Flow<Long>
}

@Dao
interface FavoriteDao {
    @Upsert suspend fun upsert(item: FavoriteEntity)

    @Query("DELETE FROM favorites WHERE path = :path")
    suspend fun delete(path: String)

    @Query("SELECT * FROM favorites ORDER BY addedAt DESC")
    fun observeAll(): Flow<List<FavoriteEntity>>

    @Query("SELECT EXISTS(SELECT 1 FROM favorites WHERE path = :path)")
    fun isFavorite(path: String): Flow<Boolean>

    @Query("UPDATE favorites SET path = :newPath, name = :newName WHERE path = :oldPath")
    suspend fun rename(oldPath: String, newPath: String, newName: String)
}

@Dao
interface RecentDao {
    @Upsert suspend fun upsert(item: RecentEntity)

    @Query("SELECT * FROM recents WHERE isDirectory = 1 ORDER BY openedAt DESC LIMIT :limit")
    fun observeFolders(limit: Int): Flow<List<RecentEntity>>

    @Query("SELECT * FROM recents WHERE isDirectory = 0 ORDER BY openedAt DESC LIMIT :limit")
    fun observeFiles(limit: Int): Flow<List<RecentEntity>>

    @Query("DELETE FROM recents WHERE path = :path OR path LIKE :prefix")
    suspend fun deletePathAndChildren(path: String, prefix: String)

    @Query("DELETE FROM recents WHERE path NOT IN (SELECT path FROM recents ORDER BY openedAt DESC LIMIT 100)")
    suspend fun prune()

    @Query("DELETE FROM recents")
    suspend fun clear()
}

@Dao
interface HashCacheDao {
    @Upsert suspend fun upsertAll(items: List<HashCacheEntity>)

    @Query("SELECT * FROM hash_cache WHERE path IN (:paths)")
    suspend fun get(paths: List<String>): List<HashCacheEntity>

    @Query("DELETE FROM hash_cache WHERE scannedAt < :olderThan")
    suspend fun prune(olderThan: Long)

    @Query("DELETE FROM hash_cache")
    suspend fun clear()

    @Query("DELETE FROM duplicate_groups")
    suspend fun clearDuplicates()

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertDuplicates(items: List<DuplicateEntryEntity>)

    @Query("SELECT * FROM duplicate_groups ORDER BY size DESC, hash, path")
    fun observeDuplicates(): Flow<List<DuplicateEntryEntity>>

    @Query("DELETE FROM duplicate_groups WHERE path = :path")
    suspend fun removeDuplicate(path: String)

    @Transaction
    suspend fun replaceDuplicates(items: List<DuplicateEntryEntity>) {
        clearDuplicates()
        if (items.isNotEmpty()) insertDuplicates(items)
    }
}
