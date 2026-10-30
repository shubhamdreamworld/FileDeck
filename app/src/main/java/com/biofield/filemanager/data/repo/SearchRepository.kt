package com.biofield.filemanager.data.repo

import com.biofield.filemanager.data.db.IndexedFileDao
import com.biofield.filemanager.domain.FileCategory
import com.biofield.filemanager.domain.FileEntry
import com.biofield.filemanager.domain.MimeTypes
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import java.io.File
import java.nio.file.Files
import javax.inject.Inject
import javax.inject.Singleton

enum class SizeFilter(val minBytes: Long, val maxBytes: Long) {
    ANY(0, Long.MAX_VALUE),
    SMALL(0, 1_000_000),
    MEDIUM(1_000_000, 100_000_000),
    LARGE(100_000_000, Long.MAX_VALUE),
}

enum class DateFilter(val withinMillis: Long) {
    ANY(Long.MAX_VALUE),
    TODAY(86_400_000L),
    WEEK(7 * 86_400_000L),
    MONTH(30 * 86_400_000L),
    YEAR(365 * 86_400_000L),
}

data class SearchFilters(
    val category: FileCategory? = null,
    val size: SizeFilter = SizeFilter.ANY,
    val date: DateFilter = DateFilter.ANY,
) {
    fun matches(e: FileEntry, now: Long): Boolean {
        if (category != null && (e.isDirectory || e.category != category)) return false
        if (size != SizeFilter.ANY && (e.isDirectory || e.size < size.minBytes || e.size >= size.maxBytes)) return false
        if (date != DateFilter.ANY && now - e.lastModified > date.withinMillis) return false
        return true
    }
}

@Singleton
class SearchRepository @Inject constructor(
    private val dao: IndexedFileDao,
    private val index: IndexRepository,
    private val storage: StorageRepository,
) {
    /**
     * Streams results. Uses the FTS index when available (prefix tokens plus a LIKE pass for
     * substring matches); falls back to a live, cancellable walk when the index is empty.
     */
    fun search(query: String, filters: SearchFilters, limit: Int = 500): Flow<List<FileEntry>> = flow {
        val q = query.trim()
        if (q.length < 1) {
            emit(emptyList())
            return@flow
        }
        val now = System.currentTimeMillis()
        if (dao.count() > 0) {
            val seen = LinkedHashMap<String, FileEntry>()
            ftsQuery(q)?.let { match ->
                runCatching { dao.searchFts(match, limit) }.getOrDefault(emptyList())
                    .map(index::toEntry).filter { filters.matches(it, now) }.forEach { seen[it.path] = it }
            }
            emit(seen.values.toList())
            // Substring pass ("adh" matches "Aadhaar.pdf"), which FTS prefix tokens cannot do.
            runCatching { dao.searchLike(likePattern(q), limit) }.getOrDefault(emptyList())
                .map(index::toEntry).filter { filters.matches(it, now) }.forEach { seen.putIfAbsent(it.path, it) }
            emit(seen.values.sortedWith(rank(q)))
        } else {
            val results = ArrayList<FileEntry>()
            val lower = q.lowercase()
            var lastEmit = System.currentTimeMillis()
            for (vol in storage.volumes()) {
                val stack = ArrayDeque<File>()
                stack.addLast(File(vol.path))
                while (stack.isNotEmpty() && results.size < limit) {
                    currentCoroutineContext().ensureActive()
                    val dir = stack.removeLast()
                    val children = dir.listFiles() ?: continue
                    for (f in children) {
                        if (f.isDirectory) {
                            if (!f.name.startsWith(".") && !Files.isSymbolicLink(f.toPath())) stack.addLast(f)
                        }
                        if (f.name.lowercase().contains(lower)) {
                            val isDir = f.isDirectory
                            val e = FileEntry(f.absolutePath, f.name, isDir, if (isDir) 0 else f.length(), f.lastModified())
                            if (filters.matches(e, now)) results += e
                        }
                    }
                    val t = System.currentTimeMillis()
                    if (t - lastEmit > 150) {
                        emit(results.sortedWith(rank(q)))
                        lastEmit = t
                    }
                }
            }
            emit(results.sortedWith(rank(q)))
        }
    }.flowOn(Dispatchers.IO)

    /** Prefix matches first, then shorter names, then alphabetical. */
    private fun rank(q: String): Comparator<FileEntry> {
        val lower = q.lowercase()
        return compareBy<FileEntry>({ !it.name.lowercase().startsWith(lower) }, { it.name.length }, { it.name.lowercase() })
    }

    fun categoryOf(name: String): FileCategory = MimeTypes.category(name)

    companion object {
        // Letters, digits and combining marks. Marks (\p{M}) must stay: Devanagari matras and virama are
        // marks, and unicode61 keeps them inside the indexed token, so splitting on them produced
        // fragments like "नमस" + "त" that could never all match one file name.
        private val tokenSplit = Regex("[^\\p{L}\\p{M}\\p{N}]+")

        /**
         * FTS4 MATCH expression for [query]: only letter/mark/digit runs are kept, so quotes, `*`, `-`, `:`
         * and FTS keywords typed by the user can never be parsed as query syntax. Each token is a prefix
         * match restricted to the `name` column (the shadow table also indexes `path`; without the
         * column filter a search for "Camera" would return every file under DCIM/Camera).
         * Returns null when the query has no searchable token.
         */
        fun ftsQuery(query: String): String? {
            val tokens = query.split(tokenSplit).filter { it.isNotBlank() }
            if (tokens.isEmpty()) return null
            return tokens.joinToString(" ") { "name:$it*" }
        }

        /** LIKE pattern for a substring match with `\` as the escape character. */
        fun likePattern(query: String): String =
            "%" + query.replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_") + "%"
    }
}
