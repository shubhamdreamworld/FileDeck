package com.biofield.filemanager.archive

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import org.apache.commons.compress.archivers.zip.ZipArchiveEntry
import org.apache.commons.compress.archivers.zip.ZipArchiveOutputStream
import java.io.BufferedOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.IOException
import java.nio.file.Files
import javax.inject.Inject
import javax.inject.Singleton

/** Creates a zip archive from a set of files/folders. Writes to a temp file then renames. */
@Singleton
class ArchiveCreator @Inject constructor() {

    suspend fun createZip(
        sources: List<File>,
        target: File,
        onProgress: suspend (Long, String) -> Unit,
    ): Int = withContext(Dispatchers.IO) {
        if (target.exists()) throw IOException("\"${target.name}\" already exists")
        val tmp = File(target.parentFile, ".${target.name}.filedeck-part")
        var count = 0
        try {
            ZipArchiveOutputStream(BufferedOutputStream(FileOutputStream(tmp), 1 shl 16)).use { zos ->
                zos.setUseZip64(org.apache.commons.compress.archivers.zip.Zip64Mode.AsNeeded)
                for (src in sources) {
                    val base = src.parentFile ?: src
                    val stack = ArrayDeque<File>()
                    stack.addLast(src)
                    while (stack.isNotEmpty()) {
                        currentCoroutineContext().ensureActive()
                        val f = stack.removeLast()
                        // Never include the archive we are writing, and never follow symlinks.
                        if (f.absolutePath == tmp.absolutePath || f.absolutePath == target.absolutePath) continue
                        if (Files.isSymbolicLink(f.toPath())) continue
                        val rel = f.relativeTo(base).path.replace(File.separatorChar, '/')
                        if (f.isDirectory) {
                            val entry = ZipArchiveEntry("$rel/")
                            entry.time = f.lastModified()
                            zos.putArchiveEntry(entry)
                            zos.closeArchiveEntry()
                            f.listFiles()?.let { children -> for (c in children) stack.addLast(c) }
                        } else {
                            val entry = ZipArchiveEntry(f, rel)
                            zos.putArchiveEntry(entry)
                            FileInputStream(f).use { input ->
                                val buf = ByteArray(1 shl 16)
                                while (true) {
                                    currentCoroutineContext().ensureActive()
                                    val r = input.read(buf)
                                    if (r < 0) break
                                    zos.write(buf, 0, r)
                                    onProgress(r.toLong(), f.name)
                                }
                            }
                            zos.closeArchiveEntry()
                            count++
                        }
                    }
                }
                zos.finish()
            }
            if (!tmp.renameTo(target)) throw IOException("Could not finalise archive")
            count
        } catch (t: Throwable) {
            tmp.delete()
            throw t
        }
    }
}
