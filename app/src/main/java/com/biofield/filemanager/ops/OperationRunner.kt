package com.biofield.filemanager.ops

import android.content.Context
import com.biofield.filemanager.R
import com.biofield.filemanager.archive.ArchiveCreator
import com.biofield.filemanager.archive.ArchiveExtractor
import com.biofield.filemanager.archive.ExistingFilePolicy
import com.biofield.filemanager.data.db.ConflictPolicy
import com.biofield.filemanager.data.db.ItemState
import com.biofield.filemanager.data.db.OperationDao
import com.biofield.filemanager.data.db.OperationEntity
import com.biofield.filemanager.data.db.OperationItemEntity
import com.biofield.filemanager.data.db.OperationState
import com.biofield.filemanager.data.db.OperationType
import com.biofield.filemanager.data.fs.LocalFileSystem
import com.biofield.filemanager.data.repo.BookmarksRepository
import com.biofield.filemanager.data.repo.IndexRepository
import com.biofield.filemanager.data.repo.MediaStoreRepository
import com.biofield.filemanager.data.repo.StorageRepository
import com.biofield.filemanager.data.repo.TrashRepository
import com.biofield.filemanager.domain.ArchiveBombGuard
import com.biofield.filemanager.domain.PathNormalizer
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException
import java.nio.file.Files
import javax.inject.Inject
import javax.inject.Singleton

/** In-memory progress snapshot, throttled to at most 10 updates per second for the UI. */
data class LiveProgress(
    val opId: Long,
    val doneBytes: Long,
    val totalBytes: Long,
    val doneItems: Int,
    val totalItems: Int,
    val currentItem: String,
    val bytesPerSecond: Long,
)

/**
 * Drains the Room-persisted operation queue one operation at a time. Each item's result is
 * written back to the journal so an interrupted process can resume or report precisely.
 */
@Singleton
class OperationRunner @Inject constructor(
    @ApplicationContext private val context: Context,
    private val dao: OperationDao,
    private val fs: LocalFileSystem,
    private val trash: TrashRepository,
    private val storage: StorageRepository,
    private val extractor: ArchiveExtractor,
    private val creator: ArchiveCreator,
    private val index: IndexRepository,
    private val bookmarks: BookmarksRepository,
    private val media: MediaStoreRepository,
) {
    private val _live = MutableStateFlow<LiveProgress?>(null)
    val live: StateFlow<LiveProgress?> = _live

    /** Set when an ASK-policy operation hits a conflict; the UI shows a dialog and calls resolveConflict. */
    private val _conflict = MutableStateFlow<ConflictRequest?>(null)
    val conflict: StateFlow<ConflictRequest?> = _conflict

    data class ConflictRequest(val opId: Long, val name: String, val destination: String)

    /** Policies answered for a single item only (the dialog without "apply to all"). */
    private val oneShot = java.util.concurrent.ConcurrentHashMap<Long, ConflictPolicy>()

    fun answerConflictOnce(opId: Long, policy: ConflictPolicy) {
        oneShot[opId] = policy
        _conflict.value = null
    }

    class ConflictException(val name: String) : IOException("Conflict: $name")

    /** Runs one operation to completion (or cancellation). Returns the final entity. */
    suspend fun run(op: OperationEntity, onProgress: suspend (OperationEntity) -> Unit): OperationEntity = withContext(Dispatchers.IO) {
        var current = op.copy(state = OperationState.RUNNING)
        dao.update(current)
        val tracker = ProgressTracker(current)
        val touchedFolders = HashSet<String>()
        var fatalMessage = ""
        var conflictHit = false

        val items = dao.unfinishedItems(op.id)

        /** Marks every item after [after] FAILED so an aborted job never ends up reported as "Cancelled". */
        suspend fun failRemaining(after: OperationItemEntity, reason: String) {
            items.drop(items.indexOf(after) + 1).forEach {
                dao.updateItem(it.copy(state = ItemState.FAILED, failureReason = reason))
                tracker.failedItems++
            }
        }

        try {
            for (item in items) {
                currentCoroutineContext().ensureActive()
                var running = item.copy(state = ItemState.RUNNING, attempts = item.attempts + 1)
                dao.updateItem(running)
                tracker.currentItem = displayName(item.source)
                var stop = false
                try {
                    val result = when (op.type) {
                        OperationType.COPY -> copyOrMove(item, current, isMove = false, tracker, touchedFolders)
                        OperationType.MOVE -> copyOrMove(item, current, isMove = true, tracker, touchedFolders)
                        OperationType.TRASH -> trashItem(item, tracker, touchedFolders)
                        OperationType.DELETE -> deleteItem(item, tracker, touchedFolders)
                        OperationType.RESTORE -> restoreItem(item, tracker, touchedFolders)
                        OperationType.EXTRACT -> extractItem(item, current, tracker, touchedFolders)
                        OperationType.COMPRESS -> compressOp(items, current, tracker, touchedFolders)
                        OperationType.EMPTY_TRASH -> emptyTrash(tracker)
                    }
                    running = running.copy(state = result.state, target = result.target, bytesDone = item.size, failureReason = result.reason)
                    when (result.state) {
                        ItemState.DONE -> tracker.doneItems++
                        ItemState.SKIPPED -> tracker.skippedItems++
                        ItemState.FAILED -> tracker.failedItems++
                        else -> Unit
                    }
                    // A DONE item can still carry a note (e.g. unsafe archive entries skipped); surface it.
                    if (result.state == ItemState.DONE && result.reason.isNotEmpty() && fatalMessage.isEmpty()) fatalMessage = result.reason
                    dao.updateItem(running)
                    if (op.type == OperationType.COMPRESS) stop = true // whole selection handled in one go
                } catch (e: ConflictException) {
                    dao.updateItem(running.copy(state = ItemState.PENDING, attempts = item.attempts))
                    conflictHit = true
                    _conflict.value = ConflictRequest(op.id, e.name, op.destination)
                    break
                } catch (e: CancellationException) {
                    // The scope is already cancelled: a plain suspend DAO call would throw before writing.
                    withContext(NonCancellable) { dao.updateItem(running.copy(state = ItemState.PENDING)) }
                    throw e
                } catch (e: ArchiveBombGuard.BombException) {
                    tracker.failedItems++
                    fatalMessage = context.getString(R.string.err_archive_bomb)
                    dao.updateItem(running.copy(state = ItemState.FAILED, failureReason = fatalMessage))
                    failRemaining(item, fatalMessage)
                    stop = true
                } catch (e: Exception) {
                    tracker.failedItems++
                    val reason = friendlyReason(e)
                    if (fatalMessage.isEmpty()) fatalMessage = reason
                    dao.updateItem(running.copy(state = ItemState.FAILED, failureReason = reason))
                    if (op.type == OperationType.COMPRESS) {
                        // One zip for the whole selection: do not retry createZip once per selected item.
                        failRemaining(item, reason)
                        stop = true
                    }
                }
                current = tracker.apply(current)
                dao.setProgress(current.id, current.doneBytes, current.doneItems, current.failedItems, current.skippedItems, current.currentItem)
                onProgress(current)
                if (stop) break
            }
        } finally {
            _live.value = null
            // Refresh index rows for folders we changed so Search/Storage stay accurate.
            runCatching { touchedFolders.forEach { index.refreshFolder(it) } }
        }

        val unfinished = dao.unfinishedItems(op.id)
        val finalState = when {
            conflictHit -> OperationState.PENDING
            unfinished.isNotEmpty() -> OperationState.CANCELLED
            tracker.failedItems == 0 -> OperationState.DONE
            tracker.doneItems == 0 && tracker.skippedItems == 0 -> OperationState.FAILED
            else -> OperationState.PARTIAL
        }
        current = tracker.apply(current).copy(
            state = finalState,
            finishedAt = if (finalState == OperationState.PENDING) 0 else System.currentTimeMillis(),
            message = if (finalState == OperationState.PENDING) "" else fatalMessage,
        )
        dao.update(current)
        current
    }

    private data class ItemResult(val state: ItemState, val target: String = "", val reason: String = "")

    private suspend fun copyOrMove(
        item: OperationItemEntity,
        op: OperationEntity,
        isMove: Boolean,
        tracker: ProgressTracker,
        touched: MutableSet<String>,
    ): ItemResult {
        val src = File(item.source)
        if (!src.exists()) return ItemResult(ItemState.FAILED, reason = context.getString(R.string.err_source_missing))
        val destDir = File(op.destination)
        if (!destDir.isDirectory && !destDir.mkdirs()) return ItemResult(ItemState.FAILED, reason = context.getString(R.string.err_destination_missing))
        if (PathNormalizer.isSameOrDescendant(src.absolutePath, destDir.absolutePath)) {
            return ItemResult(ItemState.FAILED, reason = context.getString(R.string.err_into_itself))
        }
        var target = File(destDir, src.name)
        if (isMove && target.absolutePath == src.absolutePath) return ItemResult(ItemState.SKIPPED, target.absolutePath)
        if (target.exists()) {
            val policy = if (op.conflictPolicy == ConflictPolicy.ASK) oneShot.remove(op.id) ?: ConflictPolicy.ASK else op.conflictPolicy
            when (policy) {
                ConflictPolicy.ASK -> throw ConflictException(src.name)
                ConflictPolicy.SKIP -> return ItemResult(ItemState.SKIPPED, target.absolutePath)
                ConflictPolicy.KEEP_BOTH -> target = File(destDir, fs.uniqueName(destDir, src.name, src.isDirectory))
                ConflictPolicy.REPLACE -> if (target.isDirectory != src.isDirectory) {
                    return ItemResult(ItemState.FAILED, reason = context.getString(R.string.err_type_mismatch))
                }
            }
        }
        touched += destDir.absolutePath
        touched += src.parentFile?.absolutePath ?: ""
        if (isMove) {
            if (fs.tryAtomicMove(src, target)) {
                tracker.addBytes(item.size)
                afterMove(src.absolutePath, target)
                return ItemResult(ItemState.DONE, target.absolutePath)
            }
        }
        val freeNeeded = if (src.isDirectory) fs.treeSize(src.absolutePath).first else src.length()
        if (storage.freeBytesAt(destDir.absolutePath) < freeNeeded) {
            return ItemResult(ItemState.FAILED, reason = context.getString(R.string.err_no_space))
        }
        copyTree(src, target, op.conflictPolicy, tracker)
        if (isMove) {
            // copy -> verify -> delete source -> commit
            if (!verifyTree(src, target)) return ItemResult(ItemState.FAILED, target.absolutePath, context.getString(R.string.err_verify_failed))
            if (!fs.deleteRecursively(src.absolutePath)) {
                return ItemResult(ItemState.FAILED, target.absolutePath, context.getString(R.string.err_source_not_removed))
            }
            afterMove(src.absolutePath, target)
        } else {
            media.scanTree(target)
        }
        return ItemResult(ItemState.DONE, target.absolutePath)
    }

    private suspend fun afterMove(oldPath: String, target: File) {
        bookmarks.onPathRenamed(oldPath, target.absolutePath, target.name)
        index.removePath(oldPath)
        media.scan(listOf(oldPath))
        media.scanTree(target)
    }

    private suspend fun copyTree(src: File, dst: File, policy: ConflictPolicy, tracker: ProgressTracker) {
        if (src.isDirectory) {
            if (Files.isSymbolicLink(src.toPath())) return
            if (!dst.exists() && !dst.mkdirs()) throw IOException(context.getString(R.string.err_create_folder))
            src.listFiles()?.forEach { child ->
                currentCoroutineContext().ensureActive()
                var childDst = File(dst, child.name)
                if (childDst.exists()) {
                    when (policy) {
                        ConflictPolicy.SKIP -> return@forEach
                        ConflictPolicy.KEEP_BOTH -> childDst = File(dst, fs.uniqueName(dst, child.name, child.isDirectory))
                        else -> Unit
                    }
                }
                copyTree(child, childDst, policy, tracker)
            }
        } else {
            tracker.currentItem = src.name
            fs.copyFile(src, dst) { n -> tracker.addBytes(n) }
        }
    }

    private fun verifyTree(src: File, dst: File): Boolean {
        if (src.isFile) return dst.isFile && dst.length() == src.length()
        if (!dst.isDirectory) return false
        src.listFiles()?.forEach { child ->
            if (Files.isSymbolicLink(child.toPath())) return@forEach
            if (!verifyTree(child, File(dst, child.name))) return false
        }
        return true
    }

    private suspend fun trashItem(item: OperationItemEntity, tracker: ProgressTracker, touched: MutableSet<String>): ItemResult {
        val src = File(item.source)
        if (!src.exists()) return ItemResult(ItemState.SKIPPED, reason = context.getString(R.string.err_source_missing))
        touched += src.parentFile?.absolutePath ?: ""
        val entity = trash.moveToTrash(item.source) { s, d -> copyTree(s, d, ConflictPolicy.REPLACE, tracker) }
        tracker.addBytes(item.size)
        bookmarks.onPathRemoved(item.source)
        index.removePath(item.source)
        return ItemResult(ItemState.DONE, entity.trashPath)
    }

    private suspend fun deleteItem(item: OperationItemEntity, tracker: ProgressTracker, touched: MutableSet<String>): ItemResult {
        val src = File(item.source)
        if (!src.exists()) return ItemResult(ItemState.SKIPPED, reason = context.getString(R.string.err_source_missing))
        touched += src.parentFile?.absolutePath ?: ""
        val ok = fs.deleteRecursively(item.source) { name -> tracker.currentItem = name }
        tracker.addBytes(item.size)
        bookmarks.onPathRemoved(item.source)
        index.removePath(item.source)
        media.scan(listOf(item.source))
        return if (ok) ItemResult(ItemState.DONE) else ItemResult(ItemState.FAILED, reason = context.getString(R.string.err_delete_partial))
    }

    private suspend fun restoreItem(item: OperationItemEntity, tracker: ProgressTracker, touched: MutableSet<String>): ItemResult {
        val entity = trash.all().firstOrNull { it.trashPath == item.source }
            ?: return ItemResult(ItemState.FAILED, reason = context.getString(R.string.err_source_missing))
        val restored = trash.restore(entity) { s, d -> copyTree(s, d, ConflictPolicy.REPLACE, tracker) }
        touched += File(restored).parentFile?.absolutePath ?: ""
        tracker.addBytes(item.size)
        return ItemResult(ItemState.DONE, restored)
    }

    private suspend fun emptyTrash(tracker: ProgressTracker): ItemResult {
        var failed = 0
        trash.all().forEach {
            currentCoroutineContext().ensureActive()
            tracker.currentItem = it.name
            if (!trash.deleteForever(it)) failed++
        }
        return if (failed == 0) ItemResult(ItemState.DONE) else ItemResult(ItemState.FAILED, reason = context.getString(R.string.err_delete_partial))
    }

    private suspend fun extractItem(item: OperationItemEntity, op: OperationEntity, tracker: ProgressTracker, touched: MutableSet<String>): ItemResult {
        val archivePath = item.source.substringBefore("::")
        val entry = item.source.substringAfter("::", "")
        val archive = File(archivePath)
        if (!archive.isFile) return ItemResult(ItemState.FAILED, reason = context.getString(R.string.err_source_missing))
        val destDir = File(op.destination)
        if (!destDir.isDirectory && !destDir.mkdirs()) return ItemResult(ItemState.FAILED, reason = context.getString(R.string.err_destination_missing))
        touched += destDir.absolutePath
        val free = storage.freeBytesAt(destDir.absolutePath)
        // ASK cannot pause inside an archive, so it falls back to the non-destructive choice.
        val onExisting = when (op.conflictPolicy) {
            ConflictPolicy.REPLACE -> ExistingFilePolicy.REPLACE
            ConflictPolicy.SKIP -> ExistingFilePolicy.SKIP
            ConflictPolicy.KEEP_BOTH, ConflictPolicy.ASK -> ExistingFilePolicy.KEEP_BOTH
        }
        val result = extractor.extract(
            archive, destDir, free,
            onlyPaths = if (entry.isEmpty()) null else setOf(entry),
            onExisting = onExisting,
        ) { n, name ->
            tracker.currentItem = name
            tracker.addBytes(n)
        }
        media.scanTree(destDir)
        return if (result.skipped.isEmpty()) {
            ItemResult(ItemState.DONE, destDir.absolutePath)
        } else {
            ItemResult(ItemState.DONE, destDir.absolutePath, context.getString(R.string.err_entries_skipped, result.skipped.size))
        }
    }

    private suspend fun compressOp(items: List<OperationItemEntity>, op: OperationEntity, tracker: ProgressTracker, touched: MutableSet<String>): ItemResult {
        val target = File(op.destination)
        touched += target.parentFile?.absolutePath ?: ""
        val sources = items.map { File(it.source) }.filter { it.exists() }
        if (sources.isEmpty()) return ItemResult(ItemState.FAILED, reason = context.getString(R.string.err_source_missing))
        val totalBytes = sources.sumOf { if (it.isDirectory) fs.treeSize(it.absolutePath).first else it.length() }
        tracker.totalBytes = totalBytes
        if (storage.freeBytesAt(target.parentFile?.absolutePath ?: storage.primaryRoot) < totalBytes / 2) {
            return ItemResult(ItemState.FAILED, reason = context.getString(R.string.err_no_space))
        }
        creator.createZip(sources, target) { n, name ->
            tracker.currentItem = name
            tracker.addBytes(n)
        }
        media.scan(listOf(target.absolutePath))
        // Mark the remaining items done in the journal so the summary reads "n of n".
        items.drop(1).forEach { dao.updateItem(it.copy(state = ItemState.DONE, target = target.absolutePath)) }
        tracker.doneItems += items.size - 1
        return ItemResult(ItemState.DONE, target.absolutePath)
    }

    private fun friendlyReason(e: Exception): String = when {
        e is LocalFileSystem.FsException -> e.message ?: context.getString(R.string.err_unknown)
        e is java.io.FileNotFoundException -> context.getString(R.string.err_source_missing)
        e is SecurityException || (e.message?.contains("Permission denied", true) == true) -> context.getString(R.string.err_permission_denied)
        e.message?.contains("No space left", true) == true -> context.getString(R.string.err_no_space)
        e.message?.contains("Read-only", true) == true -> context.getString(R.string.err_read_only)
        e.message?.contains("File name too long", true) == true -> context.getString(R.string.err_name_too_long)
        else -> e.message?.takeIf { it.isNotBlank() } ?: context.getString(R.string.err_unknown)
    }

    private fun displayName(source: String): String = source.substringAfter("::", source).substringAfterLast('/')

    fun clearConflict() {
        _conflict.value = null
    }

    /** Mutable counters for the running operation; publishes throttled live snapshots. */
    private inner class ProgressTracker(op: OperationEntity) {
        val opId = op.id
        var doneBytes = op.doneBytes
        var totalBytes = op.totalBytes
        var doneItems = op.doneItems
        var failedItems = op.failedItems
        var skippedItems = op.skippedItems
        var currentItem = op.currentItem
        private val startedAt = System.currentTimeMillis()
        private val startBytes = op.doneBytes
        private var lastPublish = 0L

        fun addBytes(n: Long) {
            doneBytes += n
            if (doneBytes > totalBytes) totalBytes = doneBytes
            publish()
        }

        fun publish(force: Boolean = false) {
            val now = System.currentTimeMillis()
            if (!force && now - lastPublish < 100) return // <=10 updates per second
            lastPublish = now
            val elapsed = ((now - startedAt) / 1000.0).coerceAtLeast(0.001)
            _live.value = LiveProgress(
                opId, doneBytes, totalBytes, doneItems + failedItems + skippedItems, -1, currentItem,
                ((doneBytes - startBytes) / elapsed).toLong(),
            )
        }

        fun apply(op: OperationEntity): OperationEntity = op.copy(
            doneBytes = doneBytes, totalBytes = totalBytes, doneItems = doneItems,
            failedItems = failedItems, skippedItems = skippedItems, currentItem = currentItem,
        )
    }
}
