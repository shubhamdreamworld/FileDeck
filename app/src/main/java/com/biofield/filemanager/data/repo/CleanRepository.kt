package com.biofield.filemanager.data.repo

import com.biofield.filemanager.data.db.DuplicateEntryEntity
import com.biofield.filemanager.data.db.HashCacheDao
import com.biofield.filemanager.data.db.HashCacheEntity
import com.biofield.filemanager.data.db.IndexedFileDao
import com.biofield.filemanager.data.fs.LocalFileSystem
import com.biofield.filemanager.domain.DuplicateGroup
import com.biofield.filemanager.domain.DuplicateGrouper
import com.biofield.filemanager.domain.FileCategory
import com.biofield.filemanager.domain.FileEntry
import com.biofield.filemanager.domain.HashedFile
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext
import java.io.File
import java.nio.file.Files
import javax.inject.Inject
import javax.inject.Singleton

data class CategoryUsage(val category: FileCategory, val count: Int, val bytes: Long)

/** Large files, duplicates and empty-folder suggestions. Never deletes anything itself. */
@Singleton
class CleanRepository @Inject constructor(
    private val indexDao: IndexedFileDao,
    private val hashDao: HashCacheDao,
    private val index: IndexRepository,
    private val media: MediaStoreRepository,
    private val storage: StorageRepository,
    private val fs: LocalFileSystem,
) {
    val duplicates: Flow<List<DuplicateGroup>> = hashDao.observeDuplicates().map { rows ->
        DuplicateGrouper.group(rows.map { HashedFile(it.path, it.size, it.hash) })
    }

    suspend fun largeFiles(minBytes: Long, limit: Int = 300): List<FileEntry> = withContext(Dispatchers.IO) {
        val fromIndex = indexDao.largeFiles(minBytes, limit).map(index::toEntry)
        val list = if (fromIndex.isNotEmpty()) fromIndex else media.largeFiles(minBytes, limit)
        list.filter { File(it.path).exists() }.sortedByDescending { it.size }
    }

    /** Category totals from the index, or MediaStore when the index is empty. Always "estimated". */
    suspend fun categoryUsage(): List<CategoryUsage> = withContext(Dispatchers.IO) {
        val totals = indexDao.categoryTotals()
        if (totals.isNotEmpty()) {
            totals.filter { it.category >= 0 }.map {
                CategoryUsage(FileCategory.entries[it.category.coerceIn(0, FileCategory.entries.size - 1)], it.count, it.bytes)
            }
        } else {
            media.categoryTotals().map { (cat, v) -> CategoryUsage(cat, v.first, v.second) }
        }.sortedByDescending { it.bytes }
    }

    /** Folders with no files anywhere beneath them (excluding system/hidden roots). */
    suspend fun emptyFolders(limit: Int = 200): List<FileEntry> = withContext(Dispatchers.IO) {
        val out = ArrayList<FileEntry>()
        for (vol in storage.volumes()) {
            val root = File(vol.path)
            val protectedNames = setOf("Android", "DCIM", "Download", "Pictures", "Movies", "Music", "Documents", "Alarms",
                "Notifications", "Podcasts", "Ringtones", "Recordings", "Audiobooks")
            fun visit(dir: File): Boolean { // returns true when dir is empty (recursively)
                val children = dir.listFiles() ?: return false
                var empty = true
                for (c in children) {
                    if (c.isDirectory && !Files.isSymbolicLink(c.toPath())) {
                        if (!visit(c)) empty = false
                    } else {
                        empty = false
                    }
                }
                if (empty && dir != root && dir.parentFile != null && dir.name !in protectedNames) {
                    if (out.size < limit) out += FileEntry(dir.absolutePath, dir.name, true, 0, dir.lastModified())
                }
                return empty
            }
            root.listFiles()?.forEach { c ->
                currentCoroutineContext().ensureActive()
                if (c.isDirectory && !c.name.startsWith(".") && c.name != "Android" && !Files.isSymbolicLink(c.toPath())) visit(c)
            }
        }
        // Keep only top-most empty folders so the list is actionable.
        val paths = out.map { it.path }.toSet()
        out.filter { e -> e.parentPath !in paths }
    }

    /**
     * Duplicate scan: size pre-filter from the index -> 64 KB head/tail hash -> full SHA-256.
     * Uses the hash cache keyed by (path, size, mtime). Cancellable.
     */
    suspend fun scanDuplicates(minSize: Long, onProgress: suspend (done: Int, total: Int) -> Unit): Int = withContext(Dispatchers.IO) {
        if (indexDao.count() == 0) index.rebuild()
        // Empty files are all "identical" but reclaim nothing; never report them as duplicates.
        val min = minSize.coerceAtLeast(1)
        val sizes = DuplicateGrouper.candidateSizes(indexDao.allSizes(min), min)
        if (sizes.isEmpty()) {
            hashDao.replaceDuplicates(emptyList())
            return@withContext 0
        }
        val candidates = sizes.chunked(500).flatMap { indexDao.filesWithSizes(it) }
            .filter { File(it.path).isFile }
        val total = candidates.size
        var done = 0
        val now = System.currentTimeMillis()
        val cached = candidates.chunked(500).flatMap { hashDao.get(it.map { c -> c.path }) }
            .associateBy { it.path }
        // Stage 1: head/tail hash grouping.
        val quick = HashMap<String, MutableList<com.biofield.filemanager.data.db.IndexedFileEntity>>()
        for (c in candidates) {
            currentCoroutineContext().ensureActive()
            val key = "${c.size}:" + runCatching { fs.headTailHash(c.path) }.getOrNull()
            if (!key.endsWith("null")) quick.getOrPut(key) { ArrayList() } += c
            done++
            if (done % 20 == 0) onProgress(done, total * 2)
        }
        // Stage 2: full hash for groups with 2+ members.
        val hashed = ArrayList<HashedFile>()
        val toCache = ArrayList<HashCacheEntity>()
        for ((_, group) in quick) {
            if (group.size < 2) {
                done += group.size
                continue
            }
            for (c in group) {
                currentCoroutineContext().ensureActive()
                val existing = cached[c.path]
                val hash = if (existing != null && existing.size == c.size && existing.mtime == c.mtime && existing.hash != null) {
                    existing.hash
                } else {
                    runCatching { fs.sha256(c.path) }.getOrNull()?.also {
                        toCache += HashCacheEntity(c.path, c.size, c.mtime, it, now)
                    }
                }
                hashed += HashedFile(c.path, c.size, hash)
                done++
                if (done % 10 == 0) onProgress(done, total * 2)
                if (toCache.size >= 200) {
                    hashDao.upsertAll(toCache)
                    toCache.clear()
                }
            }
        }
        if (toCache.isNotEmpty()) hashDao.upsertAll(toCache)
        val groups = DuplicateGrouper.group(hashed)
        hashDao.replaceDuplicates(groups.flatMap { g -> g.paths.map { DuplicateEntryEntity(it, g.hash, g.size) } })
        hashDao.prune(now - 90L * 86_400_000L)
        onProgress(total * 2, total * 2)
        groups.size
    }

    suspend fun forgetDuplicate(path: String) = hashDao.removeDuplicate(path)

    suspend fun clearDuplicateResults() = hashDao.replaceDuplicates(emptyList())
}
