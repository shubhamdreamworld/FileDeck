package com.biofield.filemanager.domain

/**
 * Decompression-bomb guard. Tracks declared and observed expansion and aborts when
 * the configured ratio or absolute caps are exceeded.
 */
class ArchiveBombGuard(
    private val compressedSize: Long,
    private val maxRatio: Long = DEFAULT_MAX_RATIO,
    private val maxTotalBytes: Long = DEFAULT_MAX_TOTAL_BYTES,
    private val maxEntries: Int = DEFAULT_MAX_ENTRIES,
) {
    class BombException(message: String) : IllegalStateException(message)

    var extractedBytes: Long = 0
        private set
    var entries: Int = 0
        private set

    /** Call before extracting an entry whose declared size is known (-1 if unknown). */
    fun checkDeclared(declaredSize: Long) {
        entries++
        if (entries > maxEntries) throw BombException("Archive has more than $maxEntries entries")
        if (declaredSize > 0) {
            if (declaredSize > maxTotalBytes) throw BombException("Entry larger than cap")
            check(extractedBytes + declaredSize)
        }
    }

    /** Call as bytes are written. */
    fun addBytes(count: Long) {
        extractedBytes += count
        check(extractedBytes)
    }

    private fun check(total: Long) {
        if (total > maxTotalBytes) {
            throw BombException("Extracted size would exceed cap of $maxTotalBytes bytes")
        }
        if (compressedSize > 0 && total / compressedSize > maxRatio) {
            throw BombException("Expansion ratio exceeds $maxRatio:1")
        }
    }

    companion object {
        const val DEFAULT_MAX_RATIO = 100L
        const val DEFAULT_MAX_TOTAL_BYTES = 64L * 1024 * 1024 * 1024 // 64 GB hard cap
        const val DEFAULT_MAX_ENTRIES = 200_000

        /**
         * Cap = min(hard cap, 90% of free space). A non-positive [freeBytes] means the free space could
         * not be measured (StatFs failed); fall back to the hard cap instead of a 0-byte cap that would
         * report every archive as a bomb.
         */
        fun capForFreeSpace(freeBytes: Long): Long =
            if (freeBytes <= 0) DEFAULT_MAX_TOTAL_BYTES else minOf(DEFAULT_MAX_TOTAL_BYTES, (freeBytes / 10) * 9)
    }
}
