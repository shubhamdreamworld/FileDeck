package com.biofield.filemanager.archive

import com.biofield.filemanager.domain.PathNormalizer
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import org.apache.commons.compress.archivers.ArchiveEntry
import org.apache.commons.compress.archivers.ArchiveInputStream
import org.apache.commons.compress.archivers.sevenz.SevenZFile
import org.apache.commons.compress.archivers.tar.TarArchiveInputStream
import org.apache.commons.compress.archivers.zip.ZipFile
import org.apache.commons.compress.compressors.bzip2.BZip2CompressorInputStream
import org.apache.commons.compress.compressors.gzip.GzipCompressorInputStream
import java.io.BufferedInputStream
import java.io.File
import java.io.FileInputStream
import java.io.IOException
import java.io.InputStream
import java.util.Locale
import javax.inject.Inject
import javax.inject.Singleton

/** One entry inside an archive. [path] is the normalised, forward-slash relative path. */
data class ArchiveEntryInfo(
    val path: String,
    val name: String,
    val isDirectory: Boolean,
    val size: Long,
    val compressedSize: Long,
    val lastModified: Long,
)

enum class ArchiveKind { ZIP, SEVEN_Z, TAR, TAR_GZ, TAR_BZ2, UNSUPPORTED }

@Singleton
class ArchiveReader @Inject constructor() {

    fun kindOf(name: String): ArchiveKind {
        val lower = name.lowercase(Locale.ROOT)
        return when {
            lower.endsWith(".zip") || lower.endsWith(".jar") || lower.endsWith(".apk") -> ArchiveKind.ZIP
            lower.endsWith(".7z") -> ArchiveKind.SEVEN_Z
            lower.endsWith(".tar.gz") || lower.endsWith(".tgz") -> ArchiveKind.TAR_GZ
            lower.endsWith(".tar.bz2") || lower.endsWith(".tbz2") -> ArchiveKind.TAR_BZ2
            lower.endsWith(".tar") -> ArchiveKind.TAR
            else -> ArchiveKind.UNSUPPORTED
        }
    }

    /**
     * Lists all entries (lazily streamed for tar, central directory for zip/7z). Entries with
     * unsafe names are dropped. Implied parent directories are synthesised so browsing works even
     * when the archive has no explicit directory entries.
     */
    suspend fun listEntries(archive: File, maxEntries: Int = 200_000): List<ArchiveEntryInfo> = withContext(Dispatchers.IO) {
        val raw = ArrayList<ArchiveEntryInfo>()
        when (kindOf(archive.name)) {
            ArchiveKind.ZIP -> ZipFile.builder().setFile(archive).get().use { zf ->
                val en = zf.entries
                while (en.hasMoreElements()) {
                    currentCoroutineContext().ensureActive()
                    val e = en.nextElement()
                    toInfo(e.name, e.isDirectory, e.size, e.compressedSize, e.time)?.let { raw += it }
                    if (raw.size >= maxEntries) break
                }
            }
            ArchiveKind.SEVEN_Z -> SevenZFile.builder().setFile(archive).get().use { sz ->
                for (e in sz.entries) {
                    currentCoroutineContext().ensureActive()
                    val mtime = runCatching { if (e.hasLastModifiedDate) e.lastModifiedDate.time else 0L }.getOrDefault(0L)
                    toInfo(e.name, e.isDirectory, e.size, -1, mtime)?.let { raw += it }
                    if (raw.size >= maxEntries) break
                }
            }
            ArchiveKind.TAR, ArchiveKind.TAR_GZ, ArchiveKind.TAR_BZ2 -> openTar(archive).use { tin ->
                var e: ArchiveEntry? = tin.nextEntry
                while (e != null) {
                    currentCoroutineContext().ensureActive()
                    toInfo(e.name, e.isDirectory, e.size, -1, e.lastModifiedDate?.time ?: 0L)?.let { raw += it }
                    if (raw.size >= maxEntries) break
                    e = tin.nextEntry
                }
            }
            ArchiveKind.UNSUPPORTED -> throw IOException("Unsupported archive type")
        }
        withSyntheticDirs(raw)
    }

    private fun toInfo(rawName: String, isDir: Boolean, size: Long, compressed: Long, mtime: Long): ArchiveEntryInfo? {
        val clean = PathNormalizer.normalizeEntryName(rawName) ?: return null
        return ArchiveEntryInfo(
            path = clean,
            name = clean.substringAfterLast('/'),
            isDirectory = isDir || rawName.endsWith("/"),
            size = if (isDir) 0 else size.coerceAtLeast(0),
            compressedSize = compressed,
            lastModified = mtime,
        )
    }

    private fun withSyntheticDirs(entries: List<ArchiveEntryInfo>): List<ArchiveEntryInfo> {
        val byPath = LinkedHashMap<String, ArchiveEntryInfo>()
        for (e in entries) {
            var parent = e.path.substringBeforeLast('/', "")
            while (parent.isNotEmpty() && parent !in byPath) {
                byPath[parent] = ArchiveEntryInfo(parent, parent.substringAfterLast('/'), true, 0, -1, 0)
                parent = parent.substringBeforeLast('/', "")
            }
            byPath[e.path] = e
        }
        return byPath.values.toList()
    }

    fun openTar(archive: File): ArchiveInputStream<*> {
        val base: InputStream = BufferedInputStream(FileInputStream(archive), 1 shl 16)
        val decompressed: InputStream = when (kindOf(archive.name)) {
            ArchiveKind.TAR_GZ -> GzipCompressorInputStream(base, true)
            ArchiveKind.TAR_BZ2 -> BZip2CompressorInputStream(base, true)
            else -> base
        }
        return TarArchiveInputStream(decompressed)
    }
}
