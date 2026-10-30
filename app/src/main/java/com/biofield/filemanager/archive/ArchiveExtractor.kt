package com.biofield.filemanager.archive

import com.biofield.filemanager.domain.ArchiveBombGuard
import com.biofield.filemanager.domain.ConflictNameGenerator
import com.biofield.filemanager.domain.PathNormalizer
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import org.apache.commons.compress.archivers.ArchiveEntry
import org.apache.commons.compress.archivers.sevenz.SevenZFile
import org.apache.commons.compress.archivers.zip.ZipFile
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.io.InputStream
import javax.inject.Inject
import javax.inject.Singleton

/** What to do when an archive entry resolves to a file that already exists in the destination. */
enum class ExistingFilePolicy { REPLACE, SKIP, KEEP_BOTH }

/**
 * Extracts archives safely: every entry goes through [PathNormalizer.resolveInside] and all bytes
 * through an [ArchiveBombGuard]. Nested archives are never auto-extracted; nothing is executed.
 */
@Singleton
class ArchiveExtractor @Inject constructor(private val reader: ArchiveReader) {

    /**
     * @property skipped entries dropped because their path was unsafe or unreadable.
     * @property existingSkipped entries left untouched because a file was already there and the policy was SKIP.
     */
    class ExtractResult(val files: Int, val bytes: Long, val skipped: List<String>, val existingSkipped: Int = 0)

    /**
     * @param onlyPaths when non-null, extract only these entry paths (and their descendants).
     * @param onExisting how to treat entries whose target file already exists (default never overwrites).
     * @param onProgress called with bytes written since last call and the current entry name.
     */
    suspend fun extract(
        archive: File,
        targetDir: File,
        freeBytes: Long,
        onlyPaths: Set<String>? = null,
        onExisting: ExistingFilePolicy = ExistingFilePolicy.KEEP_BOTH,
        onProgress: suspend (Long, String) -> Unit,
    ): ExtractResult = withContext(Dispatchers.IO) {
        if (!targetDir.exists() && !targetDir.mkdirs()) throw IOException("Could not create destination folder")
        val guard = ArchiveBombGuard(
            compressedSize = archive.length(),
            maxTotalBytes = ArchiveBombGuard.capForFreeSpace(freeBytes),
        )
        val skipped = ArrayList<String>()
        var existingSkipped = 0
        var files = 0
        var bytes = 0L

        fun wanted(path: String): Boolean {
            if (onlyPaths == null) return true
            return onlyPaths.any { it == path || path.startsWith("$it/") }
        }

        suspend fun writeEntry(name: String, isDir: Boolean, declared: Long, open: () -> InputStream) {
            val clean = PathNormalizer.normalizeEntryName(name)
            if (clean == null) {
                skipped += name
                return
            }
            if (!wanted(clean)) return
            var target = try {
                PathNormalizer.resolveInside(targetDir, clean)
            } catch (e: PathNormalizer.UnsafePathException) {
                skipped += name
                return
            }
            if (isDir) {
                target.mkdirs()
                return
            }
            if (target.exists()) {
                when (onExisting) {
                    ExistingFilePolicy.SKIP -> {
                        existingSkipped++
                        return
                    }
                    ExistingFilePolicy.KEEP_BOTH -> {
                        val dir = target.parentFile ?: targetDir
                        target = File(dir, ConflictNameGenerator.nextName(target.name, false) { File(dir, it).exists() })
                    }
                    ExistingFilePolicy.REPLACE -> Unit
                }
            }
            guard.checkDeclared(declared)
            target.parentFile?.mkdirs()
            val tmp = File(target.parentFile, ".${target.name}.filedeck-part")
            try {
                open().use { input ->
                    FileOutputStream(tmp).use { out ->
                        val buf = ByteArray(1 shl 16)
                        while (true) {
                            currentCoroutineContext().ensureActive()
                            val r = input.read(buf)
                            if (r < 0) break
                            out.write(buf, 0, r)
                            guard.addBytes(r.toLong())
                            bytes += r
                            onProgress(r.toLong(), clean)
                        }
                    }
                }
                if (target.exists()) target.delete()
                if (!tmp.renameTo(target)) throw IOException("Could not finalise $clean")
                files++
            } catch (t: Throwable) {
                tmp.delete()
                throw t
            }
        }

        when (reader.kindOf(archive.name)) {
            ArchiveKind.ZIP -> ZipFile.builder().setFile(archive).get().use { zf ->
                val en = zf.entries
                while (en.hasMoreElements()) {
                    val e = en.nextElement()
                    if (!zf.canReadEntryData(e)) {
                        skipped += e.name
                        continue
                    }
                    writeEntry(e.name, e.isDirectory, e.size) { zf.getInputStream(e) }
                }
            }
            ArchiveKind.SEVEN_Z -> SevenZFile.builder().setFile(archive).get().use { sz ->
                var e = sz.nextEntry
                while (e != null) {
                    val entry = e
                    writeEntry(entry.name, entry.isDirectory, entry.size) {
                        object : InputStream() {
                            override fun read(): Int = sz.read()
                            override fun read(b: ByteArray, off: Int, len: Int): Int = sz.read(b, off, len)
                            override fun close() = Unit
                        }
                    }
                    e = sz.nextEntry
                }
            }
            ArchiveKind.TAR, ArchiveKind.TAR_GZ, ArchiveKind.TAR_BZ2 -> reader.openTar(archive).use { tin ->
                var e: ArchiveEntry? = tin.nextEntry
                while (e != null) {
                    val entry = e
                    if (!tin.canReadEntryData(entry)) {
                        skipped += entry.name
                    } else {
                        writeEntry(entry.name, entry.isDirectory, entry.size) {
                            object : InputStream() {
                                override fun read(): Int = tin.read()
                                override fun read(b: ByteArray, off: Int, len: Int): Int = tin.read(b, off, len)
                                override fun close() = Unit
                            }
                        }
                    }
                    e = tin.nextEntry
                }
            }
            ArchiveKind.UNSUPPORTED -> throw IOException("Unsupported archive type")
        }
        ExtractResult(files, bytes, skipped, existingSkipped)
    }

    /** Opens a single entry for preview (text/image) with a size cap. */
    suspend fun readEntry(archive: File, entryPath: String, maxBytes: Long): ByteArray = withContext(Dispatchers.IO) {
        val out = java.io.ByteArrayOutputStream()
        var found = false
        fun pump(input: InputStream) {
            val buf = ByteArray(1 shl 16)
            while (true) {
                val r = input.read(buf)
                if (r < 0) break
                if (out.size() + r > maxBytes) throw IOException("Entry is too large to preview")
                out.write(buf, 0, r)
            }
        }
        when (reader.kindOf(archive.name)) {
            ArchiveKind.ZIP -> ZipFile.builder().setFile(archive).get().use { zf ->
                val en = zf.entries
                while (en.hasMoreElements()) {
                    val e = en.nextElement()
                    if (PathNormalizer.normalizeEntryName(e.name) == entryPath) {
                        zf.getInputStream(e).use { pump(it) }
                        found = true
                        break
                    }
                }
            }
            ArchiveKind.SEVEN_Z -> SevenZFile.builder().setFile(archive).get().use { sz ->
                var e = sz.nextEntry
                while (e != null) {
                    if (PathNormalizer.normalizeEntryName(e.name) == entryPath) {
                        val buf = ByteArray(1 shl 16)
                        while (true) {
                            val r = sz.read(buf)
                            if (r < 0) break
                            if (out.size() + r > maxBytes) throw IOException("Entry is too large to preview")
                            out.write(buf, 0, r)
                        }
                        found = true
                        break
                    }
                    e = sz.nextEntry
                }
            }
            ArchiveKind.TAR, ArchiveKind.TAR_GZ, ArchiveKind.TAR_BZ2 -> reader.openTar(archive).use { tin ->
                var e: ArchiveEntry? = tin.nextEntry
                while (e != null) {
                    if (PathNormalizer.normalizeEntryName(e.name) == entryPath) {
                        pump(tin)
                        found = true
                        break
                    }
                    e = tin.nextEntry
                }
            }
            ArchiveKind.UNSUPPORTED -> throw IOException("Unsupported archive type")
        }
        if (!found) throw IOException("Entry not found")
        out.toByteArray()
    }
}
