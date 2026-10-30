package com.biofield.filemanager.data.repo

import com.biofield.filemanager.data.db.IndexedFileDao
import com.biofield.filemanager.data.db.IndexedFileEntity
import com.biofield.filemanager.data.prefs.UserPrefsRepository
import com.biofield.filemanager.domain.FileEntry
import com.biofield.filemanager.domain.MimeTypes
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.withContext
import java.io.File
import java.nio.file.Files
import javax.inject.Inject
import javax.inject.Singleton

/** Builds and maintains the Room filename index used by Search and Storage. */
@Singleton
class IndexRepository @Inject constructor(
    private val dao: IndexedFileDao,
    private val storage: StorageRepository,
    private val prefs: UserPrefsRepository,
) {
    val count: Flow<Int> = dao.countFlow()

    suspend fun isEmpty(): Boolean = dao.count() == 0

    /**
     * Walks every volume root and (re)writes the index. Cancellable; stale rows from a previous
     * generation are removed at the end so a cancelled walk never wipes the index.
     */
    suspend fun rebuild(onProgress: (suspend (Int) -> Unit)? = null): Int = withContext(Dispatchers.IO) {
        val started = System.currentTimeMillis()
        var total = 0
        val batch = ArrayList<IndexedFileEntity>(500)
        val roots = storage.volumes().map { File(it.path) }
        for (root in roots) {
            val stack = ArrayDeque<File>()
            stack.addLast(root)
            while (stack.isNotEmpty()) {
                currentCoroutineContext().ensureActive()
                val dir = stack.removeLast()
                val children = dir.listFiles() ?: continue
                for (f in children) {
                    val name = f.name
                    if (name.startsWith(".") && f.isDirectory) continue // skip hidden trees (.thumbnails etc.)
                    if (f.isDirectory && Files.isSymbolicLink(f.toPath())) continue
                    if (f.isDirectory && name == "Android" && f.parentFile == root) {
                        // Android/data and Android/obb are inaccessible on 11+, walking them wastes time.
                        f.listFiles()?.filter { it.name == "media" }?.forEach { stack.addLast(it) }
                        continue
                    }
                    val isDir = f.isDirectory
                    batch += IndexedFileEntity(
                        path = f.absolutePath,
                        name = name,
                        parent = dir.absolutePath,
                        size = if (isDir) 0 else f.length(),
                        mtime = f.lastModified(),
                        mime = if (isDir) FileEntry.DIRECTORY_MIME else MimeTypes.fromName(name),
                        isDir = isDir,
                        category = if (isDir) -1 else MimeTypes.category(name).ordinal,
                        indexedAt = started,
                    )
                    if (isDir) stack.addLast(f)
                    if (batch.size >= 500) {
                        dao.upsertAll(batch)
                        total += batch.size
                        batch.clear()
                        onProgress?.invoke(total)
                    }
                }
            }
        }
        if (batch.isNotEmpty()) {
            dao.upsertAll(batch)
            total += batch.size
        }
        dao.deleteStale(started)
        prefs.setIndexBuiltAt(System.currentTimeMillis())
        total
    }

    /** Re-index just one folder (non-recursive) after a local change. */
    suspend fun refreshFolder(dirPath: String) = withContext(Dispatchers.IO) {
        val dir = File(dirPath)
        val now = System.currentTimeMillis()
        val children = dir.listFiles() ?: return@withContext
        val rows = children.map { f ->
            val isDir = f.isDirectory
            IndexedFileEntity(
                path = f.absolutePath, name = f.name, parent = dirPath,
                size = if (isDir) 0 else f.length(), mtime = f.lastModified(),
                mime = if (isDir) FileEntry.DIRECTORY_MIME else MimeTypes.fromName(f.name),
                isDir = isDir, category = if (isDir) -1 else MimeTypes.category(f.name).ordinal, indexedAt = now,
            )
        }
        if (rows.isNotEmpty()) dao.upsertAll(rows)
        dao.deleteStaleInParent(dirPath, now)
    }

    suspend fun removePath(path: String) = dao.deletePathAndChildren(path, "$path/%")

    suspend fun clear() {
        dao.clear()
        prefs.setIndexBuiltAt(0)
    }

    fun toEntry(e: IndexedFileEntity): FileEntry =
        FileEntry(e.path, e.name, e.isDir, e.size, e.mtime, mime = e.mime)

    suspend fun recent(limit: Int): List<FileEntry> = dao.recent(limit).map(::toEntry)

    suspend fun byCategory(cat: com.biofield.filemanager.domain.FileCategory, limit: Int): List<FileEntry> =
        dao.byCategory(cat.ordinal, limit).map(::toEntry)
}
