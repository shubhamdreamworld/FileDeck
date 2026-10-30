package com.biofield.filemanager.domain

data class HashedFile(val path: String, val size: Long, val hash: String?)

data class DuplicateGroup(val hash: String, val size: Long, val paths: List<String>) {
    /** Bytes that could be reclaimed by keeping one copy. */
    val reclaimable: Long get() = size * (paths.size - 1)
}

object DuplicateGrouper {
    /** Size pre-filter: only sizes shared by at least two files need hashing. */
    fun candidateSizes(sizes: Iterable<Long>, minSize: Long = 1): Set<Long> {
        val counts = HashMap<Long, Int>()
        for (s in sizes) if (s >= minSize) counts[s] = (counts[s] ?: 0) + 1
        return counts.filterValues { it >= 2 }.keys
    }

    fun group(files: List<HashedFile>): List<DuplicateGroup> =
        files.asSequence()
            .filter { !it.hash.isNullOrEmpty() }
            .groupBy { it.hash!! to it.size }
            .filterValues { it.size >= 2 }
            .map { (key, v) -> DuplicateGroup(key.first, key.second, v.map { it.path }.sorted()) }
            .sortedByDescending { it.reclaimable }
}
