package com.biofield.filemanager.data.fs

import com.biofield.filemanager.domain.ConflictNameGenerator
import com.biofield.filemanager.domain.FileEntry
import com.biofield.filemanager.domain.MimeTypes
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.IOException
import java.nio.channels.FileChannel
import java.nio.file.DirectoryStream
import java.nio.file.Files
import java.nio.file.LinkOption
import java.nio.file.Path
import java.nio.file.Paths
import java.nio.file.StandardCopyOption
import java.nio.file.attribute.BasicFileAttributes
import java.security.MessageDigest
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Thin, suspend-friendly wrapper over java.nio.file for the primary/secondary volumes.
 * Every function switches to [Dispatchers.IO]; nothing here touches the main thread.
 */
@Singleton
class LocalFileSystem @Inject constructor() {

    class FsException(message: String, cause: Throwable? = null) : IOException(message, cause)

    /**
     * Streams a directory's entries in batches of [batchSize]. Each emission is the cumulative
     * list so far, so collectors can render progressively and the final emission is complete.
     */
    fun list(dirPath: String, includeHidden: Boolean, batchSize: Int = 100): Flow<List<FileEntry>> = flow {
        val dir = Paths.get(dirPath)
        if (!Files.isDirectory(dir)) throw FsException("Not a directory: $dirPath")
        val acc = ArrayList<FileEntry>()
        var sinceEmit = 0
        try {
            Files.newDirectoryStream(dir).use { stream: DirectoryStream<Path> ->
                for (p in stream) {
                    currentCoroutineContext().ensureActive()
                    val entry = stat(p) ?: continue
                    if (!includeHidden && entry.isHidden) continue
                    acc += entry
                    if (++sinceEmit >= batchSize) {
                        emit(ArrayList(acc))
                        sinceEmit = 0
                    }
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            if (acc.isEmpty()) throw FsException(e.message ?: "Cannot read folder", e)
        }
        emit(acc)
    }.flowOn(Dispatchers.IO)

    fun stat(p: Path): FileEntry? {
        return try {
            val attrs = Files.readAttributes(p, BasicFileAttributes::class.java, LinkOption.NOFOLLOW_LINKS)
            val name = p.fileName?.toString() ?: return null
            val isDir = attrs.isDirectory || (attrs.isSymbolicLink && Files.isDirectory(p))
            FileEntry(
                path = p.toString(),
                name = name,
                isDirectory = isDir,
                size = if (isDir) 0 else attrs.size(),
                lastModified = attrs.lastModifiedTime().toMillis(),
            )
        } catch (e: IOException) {
            null
        } catch (e: SecurityException) {
            null
        }
    }

    suspend fun stat(path: String): FileEntry? = withContext(Dispatchers.IO) { stat(Paths.get(path)) }

    suspend fun exists(path: String): Boolean = withContext(Dispatchers.IO) { File(path).exists() }

    suspend fun childCount(path: String): Int = withContext(Dispatchers.IO) {
        File(path).list()?.size ?: 0
    }

    suspend fun createDirectory(parent: String, name: String): FileEntry = withContext(Dispatchers.IO) {
        validateName(name)
        val target = File(parent, name)
        if (target.exists()) throw FsException("A file or folder named \"$name\" already exists")
        if (!target.mkdirs()) throw FsException("Could not create folder")
        stat(target.toPath()) ?: throw FsException("Could not create folder")
    }

    suspend fun createFile(parent: String, name: String): FileEntry = withContext(Dispatchers.IO) {
        validateName(name)
        val target = File(parent, name)
        if (target.exists()) throw FsException("A file named \"$name\" already exists")
        if (!target.createNewFile()) throw FsException("Could not create file")
        stat(target.toPath()) ?: throw FsException("Could not create file")
    }

    suspend fun rename(path: String, newName: String): FileEntry = withContext(Dispatchers.IO) {
        validateName(newName)
        val src = File(path)
        val dst = File(src.parentFile, newName)
        if (dst.exists() && !dst.absolutePath.equals(src.absolutePath, ignoreCase = true)) {
            throw FsException("\"$newName\" already exists")
        }
        try {
            Files.move(src.toPath(), dst.toPath(), StandardCopyOption.ATOMIC_MOVE)
        } catch (e: IOException) {
            if (!src.renameTo(dst)) throw FsException("Could not rename: ${e.message ?: "unknown error"}", e)
        }
        stat(dst.toPath()) ?: throw FsException("Rename failed")
    }

    /** Deletes a file or folder tree. Returns false on partial failure (some children remained). */
    suspend fun deleteRecursively(path: String, onProgress: ((String) -> Unit)? = null): Boolean =
        withContext(Dispatchers.IO) { deleteTree(File(path), onProgress) }

    private fun deleteTree(f: File, onProgress: ((String) -> Unit)?): Boolean {
        var ok = true
        if (f.isDirectory && !Files.isSymbolicLink(f.toPath())) {
            f.listFiles()?.forEach { child -> if (!deleteTree(child, onProgress)) ok = false }
        }
        onProgress?.invoke(f.name)
        if (!f.delete() && f.exists()) ok = false
        return ok
    }

    /** Sum of file sizes under [path] (files only). Cancellable. */
    suspend fun treeSize(path: String): Pair<Long, Int> = withContext(Dispatchers.IO) {
        var bytes = 0L
        var count = 0
        walk(File(path)) { f ->
            currentCoroutineContext().ensureActive()
            if (f.isFile) {
                bytes += f.length()
                count++
            }
        }
        bytes to count
    }

    /** Iterative depth-first walk that never follows symlinked directories. */
    suspend inline fun walk(root: File, crossinline visit: suspend (File) -> Unit) {
        val stack = ArrayDeque<File>()
        stack.addLast(root)
        while (stack.isNotEmpty()) {
            val f = stack.removeLast()
            visit(f)
            if (f.isDirectory && !Files.isSymbolicLink(f.toPath())) {
                f.listFiles()?.let { children -> for (c in children) stack.addLast(c) }
            }
        }
    }

    /**
     * Copies a single regular file with progress. Uses FileChannel.transferTo in a loop; falls back
     * to buffered streams. Writes to a temp sibling and renames so a cancelled copy never leaves a
     * half-written target in place.
     */
    suspend fun copyFile(src: File, dst: File, onBytes: suspend (Long) -> Unit) = withContext(Dispatchers.IO) {
        dst.parentFile?.let { if (!it.exists()) it.mkdirs() }
        val tmp = File(dst.parentFile, ".${dst.name}.filedeck-part")
        try {
            FileInputStream(src).channel.use { inCh ->
                FileOutputStream(tmp).channel.use { outCh ->
                    transfer(inCh, outCh, onBytes)
                }
            }
            if (src.length() != tmp.length()) throw FsException("Size mismatch after copy")
            if (dst.exists() && !dst.delete()) throw FsException("Could not replace existing file")
            if (!tmp.renameTo(dst)) {
                Files.move(tmp.toPath(), dst.toPath(), StandardCopyOption.REPLACE_EXISTING)
            }
            runCatching { dst.setLastModified(src.lastModified()) }
        } catch (t: Throwable) {
            tmp.delete()
            throw t
        }
    }

    private suspend fun transfer(inCh: FileChannel, outCh: FileChannel, onBytes: suspend (Long) -> Unit) {
        val size = inCh.size()
        var pos = 0L
        val chunk = 8L * 1024 * 1024
        while (pos < size) {
            currentCoroutineContext().ensureActive()
            val n = inCh.transferTo(pos, minOf(chunk, size - pos), outCh)
            if (n <= 0) break
            pos += n
            onBytes(n)
        }
        if (pos < size) {
            // Fallback for channels that refuse transferTo on this filesystem.
            val buf = java.nio.ByteBuffer.allocateDirect(1 shl 20)
            inCh.position(pos)
            while (true) {
                currentCoroutineContext().ensureActive()
                buf.clear()
                val r = inCh.read(buf)
                if (r <= 0) break
                buf.flip()
                while (buf.hasRemaining()) outCh.write(buf)
                onBytes(r.toLong())
            }
        }
    }

    /** Fast rename-based move when source and destination share a filesystem; returns false otherwise. */
    suspend fun tryAtomicMove(src: File, dst: File): Boolean = withContext(Dispatchers.IO) {
        try {
            dst.parentFile?.mkdirs()
            Files.move(src.toPath(), dst.toPath(), StandardCopyOption.ATOMIC_MOVE)
            true
        } catch (e: IOException) {
            false
        }
    }

    suspend fun sha256(path: String, onBytes: (suspend (Long) -> Unit)? = null): String = withContext(Dispatchers.IO) {
        val md = MessageDigest.getInstance("SHA-256")
        FileInputStream(File(path)).use { input ->
            val buf = ByteArray(1 shl 20)
            while (true) {
                currentCoroutineContext().ensureActive()
                val r = input.read(buf)
                if (r < 0) break
                md.update(buf, 0, r)
                onBytes?.invoke(r.toLong())
            }
        }
        md.digest().joinToString("") { "%02x".format(it) }
    }

    /** Hashes the first and last [bytes] of a file; cheap pre-filter before a full hash. */
    suspend fun headTailHash(path: String, bytes: Int = 64 * 1024): String = withContext(Dispatchers.IO) {
        val f = File(path)
        val md = MessageDigest.getInstance("SHA-256")
        java.io.RandomAccessFile(f, "r").use { raf ->
            val len = raf.length()
            val buf = ByteArray(minOf(bytes.toLong(), len).toInt())
            raf.readFully(buf)
            md.update(buf)
            if (len > bytes) {
                raf.seek(len - bytes)
                raf.readFully(buf)
                md.update(buf)
            }
        }
        md.digest().joinToString("") { "%02x".format(it) }
    }

    suspend fun readText(path: String, maxBytes: Long): String = withContext(Dispatchers.IO) {
        val f = File(path)
        if (f.length() > maxBytes) throw FsException("File is too large to preview")
        f.readText()
    }

    fun uniqueName(parent: File, name: String, isDirectory: Boolean): String =
        ConflictNameGenerator.nextName(name, isDirectory) { File(parent, it).exists() }

    fun mimeOf(name: String): String = MimeTypes.fromName(name)

    companion object {
        private val illegal = charArrayOf('/', '\u0000')

        fun validateName(name: String) {
            if (name.isBlank()) throw FsException("Name cannot be empty")
            if (name == "." || name == "..") throw FsException("Invalid name")
            if (name.any { it in illegal }) throw FsException("Name cannot contain '/'")
            if (name.length > 255) throw FsException("Name is too long")
        }
    }
}
