package com.biofield.filemanager.data.repo

import com.biofield.filemanager.data.db.TrashDao
import com.biofield.filemanager.data.db.TrashEntity
import com.biofield.filemanager.data.fs.LocalFileSystem
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.withContext
import java.io.File
import java.util.UUID
import javax.inject.Inject
import javax.inject.Singleton

/**
 * App-managed Trash. Items are moved (rename, instant) into a hidden `.FileDeckTrash` folder on
 * the same volume when that volume is writable; otherwise they are copied into app-private storage.
 * Every record lives in Room so restore/purge work regardless of where the bytes went.
 */
@Singleton
class TrashRepository @Inject constructor(
    private val trashDao: TrashDao,
    private val fs: LocalFileSystem,
    private val storage: StorageRepository,
    private val media: MediaStoreRepository,
) {
    val items: Flow<List<TrashEntity>> = trashDao.observeAll()
    val count: Flow<Int> = trashDao.countFlow()
    val totalSize: Flow<Long> = trashDao.totalSizeFlow()

    /** Candidate trash roots for [path]: same-volume hidden folder first, app-private fallback last. */
    private suspend fun trashRootsFor(path: String): List<File> {
        val roots = ArrayList<File>()
        storage.volumes().firstOrNull { path == it.path || path.startsWith(it.path + "/") }?.let { vol ->
            roots += File(vol.path, VOLUME_TRASH_DIR)
        }
        roots += storage.trashRoot
        return roots
    }

    /**
     * True when the storage that holds [path] is currently available: app-private storage always is;
     * a volume path only while that volume is mounted. Records for unmounted volumes (ejected SD card)
     * must be left alone, otherwise their buckets become orphans and get purged when the card returns.
     */
    private fun isVolumeMounted(path: String, mounted: List<StorageVolumeInfo>): Boolean =
        path.startsWith(storage.appPrivateRoot) || mounted.any { path == it.path || path.startsWith(it.path + "/") }

    private fun prepare(root: File): Boolean {
        if (!root.exists() && !root.mkdirs()) return false
        if (!root.isDirectory || !root.canWrite()) return false
        val noMedia = File(root, ".nomedia")
        if (!noMedia.exists()) runCatching { noMedia.createNewFile() }
        return true
    }

    /**
     * Moves [path] into Trash. Fast rename when the same-volume trash folder is usable, otherwise
     * copy-verify-delete through [copyFallback]. Returns the trash record.
     */
    suspend fun moveToTrash(path: String, copyFallback: suspend (File, File) -> Unit): TrashEntity = withContext(Dispatchers.IO) {
        val src = File(path)
        if (!src.exists()) throw LocalFileSystem.FsException("File no longer exists")
        val isDir = src.isDirectory
        val size = if (isDir) fs.treeSize(path).first else src.length()
        var dst: File? = null
        // 1) Same-volume rename.
        for (root in trashRootsFor(path)) {
            if (!prepare(root)) continue
            val b = File(root, UUID.randomUUID().toString())
            if (!b.mkdirs()) continue
            val candidate = File(b, src.name)
            if (fs.tryAtomicMove(src, candidate)) {
                dst = candidate
                break
            }
            b.delete()
        }
        // 2) Copy into app-private trash.
        if (dst == null) {
            val b = File(storage.trashRoot, UUID.randomUUID().toString()).apply { mkdirs() }
            val candidate = File(b, src.name)
            copyFallback(src, candidate)
            if (!fs.deleteRecursively(path)) {
                fs.deleteRecursively(b.absolutePath)
                throw LocalFileSystem.FsException("Could not remove original after copying to Trash")
            }
            dst = candidate
        }
        val entity = TrashEntity(
            trashPath = dst.absolutePath,
            originalPath = path,
            name = src.name,
            deletedAt = System.currentTimeMillis(),
            size = size,
            isDirectory = isDir,
        )
        trashDao.upsert(entity)
        media.scan(listOf(path))
        entity
    }

    /** Restores to the original location, or to a uniquely named sibling if that path is taken. */
    suspend fun restore(item: TrashEntity, copyFallback: suspend (File, File) -> Unit): String = withContext(Dispatchers.IO) {
        val src = File(item.trashPath)
        if (!src.exists()) {
            if (!isVolumeMounted(item.trashPath, storage.volumes())) {
                throw LocalFileSystem.FsException("The storage holding this item is not available")
            }
            trashDao.delete(item.trashPath)
            throw LocalFileSystem.FsException("Trashed item is missing")
        }
        val original = File(item.originalPath)
        val parent = original.parentFile ?: File(storage.primaryRoot)
        if (!parent.exists() && !parent.mkdirs()) throw LocalFileSystem.FsException("Original folder no longer exists")
        val target = File(parent, fs.uniqueName(parent, original.name, item.isDirectory))
        if (!fs.tryAtomicMove(src, target)) {
            copyFallback(src, target)
            fs.deleteRecursively(item.trashPath)
        }
        src.parentFile?.delete()
        trashDao.delete(item.trashPath)
        media.scan(listOf(target.absolutePath))
        target.absolutePath
    }

    suspend fun deleteForever(item: TrashEntity): Boolean = withContext(Dispatchers.IO) {
        val ok = fs.deleteRecursively(item.trashPath)
        File(item.trashPath).parentFile?.delete()
        if (ok || !File(item.trashPath).exists()) trashDao.delete(item.trashPath)
        ok
    }

    suspend fun all(): List<TrashEntity> = trashDao.all()

    suspend fun olderThan(millis: Long): List<TrashEntity> = trashDao.olderThan(millis)

    /**
     * Removes orphan records whose files vanished and orphan buckets with no record. Records that live
     * on a volume that is not mounted right now are kept: their files may still exist on the card.
     */
    suspend fun reconcile() = withContext(Dispatchers.IO) {
        val records = trashDao.all()
        val mounted = storage.volumes()
        records.forEach {
            if (isVolumeMounted(it.trashPath, mounted) && !File(it.trashPath).exists()) trashDao.delete(it.trashPath)
        }
        val knownBuckets = records.mapNotNull { File(it.trashPath).parentFile?.absolutePath }.toSet()
        val roots = mounted.map { File(it.path, VOLUME_TRASH_DIR) } + storage.trashRoot
        roots.filter { it.isDirectory }.forEach { root ->
            root.listFiles()?.forEach { bucket ->
                if (bucket.isDirectory && bucket.absolutePath !in knownBuckets) fs.deleteRecursively(bucket.absolutePath)
            }
        }
    }

    companion object {
        const val VOLUME_TRASH_DIR = ".FileDeckTrash"
    }
}
