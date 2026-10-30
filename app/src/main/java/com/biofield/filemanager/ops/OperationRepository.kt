package com.biofield.filemanager.ops

import android.content.Context
import android.content.Intent
import androidx.core.content.ContextCompat
import com.biofield.filemanager.data.db.ConflictPolicy
import com.biofield.filemanager.data.db.OperationDao
import com.biofield.filemanager.data.db.OperationEntity
import com.biofield.filemanager.data.db.OperationItemEntity
import com.biofield.filemanager.data.db.OperationState
import com.biofield.filemanager.data.db.OperationType
import com.biofield.filemanager.data.fs.LocalFileSystem
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.withContext
import java.io.File
import javax.inject.Inject
import javax.inject.Singleton

/** Pending copy/move selection, kept in memory like a system clipboard. */
data class PendingTransfer(val paths: List<String>, val isMove: Boolean)

/**
 * Public entry point for enqueueing operations. Writes the journal to Room first, then starts
 * the foreground service that drains it. Also owns the in-memory "clipboard".
 */
@Singleton
class OperationRepository @Inject constructor(
    @ApplicationContext private val context: Context,
    private val dao: OperationDao,
    private val fs: LocalFileSystem,
) {
    private val _clipboard = MutableStateFlow<PendingTransfer?>(null)
    val clipboard: StateFlow<PendingTransfer?> = _clipboard

    fun setClipboard(paths: List<String>, isMove: Boolean) {
        _clipboard.value = if (paths.isEmpty()) null else PendingTransfer(paths, isMove)
    }

    fun clearClipboard() {
        _clipboard.value = null
    }

    val all: Flow<List<OperationEntity>> = dao.observeAll()
    val active: Flow<List<OperationEntity>> = dao.observeActive()
    fun observe(id: Long): Flow<OperationEntity?> = dao.observe(id)
    fun observeItems(id: Long): Flow<List<OperationItemEntity>> = dao.observeItems(id)

    suspend fun enqueueTransfer(sources: List<String>, destination: String, isMove: Boolean, policy: ConflictPolicy): Long =
        enqueue(if (isMove) OperationType.MOVE else OperationType.COPY, sources, destination, policy)

    suspend fun enqueueTrash(sources: List<String>): Long = enqueue(OperationType.TRASH, sources, "", ConflictPolicy.KEEP_BOTH)

    suspend fun enqueueDelete(sources: List<String>): Long = enqueue(OperationType.DELETE, sources, "", ConflictPolicy.REPLACE)

    suspend fun enqueueRestore(trashPaths: List<String>): Long = enqueue(OperationType.RESTORE, trashPaths, "", ConflictPolicy.KEEP_BOTH)

    suspend fun enqueueEmptyTrash(): Long = enqueue(OperationType.EMPTY_TRASH, listOf("trash"), "", ConflictPolicy.REPLACE)

    /** [entryPaths] empty = whole archive. Entry selections are encoded as "archive::entry". */
    suspend fun enqueueExtract(archive: String, destination: String, entryPaths: List<String>, policy: ConflictPolicy): Long {
        val sources = if (entryPaths.isEmpty()) listOf(archive) else entryPaths.map { "$archive::$it" }
        return enqueue(OperationType.EXTRACT, sources, destination, policy)
    }

    suspend fun enqueueCompress(sources: List<String>, archivePath: String): Long =
        enqueue(OperationType.COMPRESS, sources, archivePath, ConflictPolicy.ASK)

    private suspend fun enqueue(type: OperationType, sources: List<String>, destination: String, policy: ConflictPolicy): Long =
        withContext(Dispatchers.IO) {
            val items = sources.map { src ->
                val f = File(src.substringBefore("::"))
                OperationItemEntity(
                    opId = 0,
                    source = src,
                    target = "",
                    size = if (f.isFile) f.length() else 0,
                    isDirectory = f.isDirectory,
                )
            }
            val opId = dao.insert(
                OperationEntity(
                    type = type,
                    destination = destination,
                    totalItems = items.size,
                    totalBytes = items.sumOf { it.size },
                    conflictPolicy = policy,
                ),
            )
            dao.insertItems(items.map { it.copy(opId = opId) })
            startService()
            opId
        }

    suspend fun retryFailed(opId: Long) = withContext(Dispatchers.IO) {
        dao.resetFailedItems(opId)
        val op = dao.get(opId) ?: return@withContext
        dao.update(op.copy(state = OperationState.PENDING, failedItems = 0, finishedAt = 0, message = ""))
        startService()
    }

    /** Applies [policy] to the rest of the operation and resumes it. No-op if it was cancelled meanwhile. */
    suspend fun resolveConflict(opId: Long, policy: ConflictPolicy) = withContext(Dispatchers.IO) {
        val op = dao.get(opId) ?: return@withContext
        if (op.state != OperationState.PENDING) return@withContext
        dao.update(op.copy(conflictPolicy = policy))
        startService()
    }

    /** Resumes a paused operation without changing its policy (one-shot answer already recorded). */
    suspend fun resume(opId: Long) = withContext(Dispatchers.IO) {
        val op = dao.get(opId) ?: return@withContext
        if (op.state != OperationState.PENDING) return@withContext
        startService()
    }

    fun cancel(opId: Long) {
        val intent = Intent(context, FileOperationService::class.java).apply {
            action = FileOperationService.ACTION_CANCEL
            putExtra(FileOperationService.EXTRA_OP_ID, opId)
        }
        ContextCompat.startForegroundService(context, intent)
    }

    suspend fun dismiss(opId: Long) = withContext(Dispatchers.IO) { dao.deleteOperation(opId) }

    suspend fun pruneHistory() = withContext(Dispatchers.IO) {
        dao.pruneFinished(System.currentTimeMillis() - 7L * 86_400_000L)
        dao.pruneOrphanItems()
    }

    fun startService() {
        try {
            ContextCompat.startForegroundService(context, Intent(context, FileOperationService::class.java))
        } catch (e: Exception) {
            // Background start restrictions: the journal stays PENDING and resumes on next launch.
        }
    }
}
