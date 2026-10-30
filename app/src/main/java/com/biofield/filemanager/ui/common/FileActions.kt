package com.biofield.filemanager.ui.common

import android.content.Context
import com.biofield.filemanager.R
import com.biofield.filemanager.data.db.ConflictPolicy
import com.biofield.filemanager.data.fs.LocalFileSystem
import com.biofield.filemanager.data.prefs.UserPrefsRepository
import com.biofield.filemanager.data.repo.BookmarksRepository
import com.biofield.filemanager.data.repo.IndexRepository
import com.biofield.filemanager.data.repo.MediaStoreRepository
import com.biofield.filemanager.data.repo.StorageRepository
import com.biofield.filemanager.domain.FileCategory
import com.biofield.filemanager.domain.FileEntry
import com.biofield.filemanager.domain.MimeTypes
import com.biofield.filemanager.ops.OperationRepository
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.File
import javax.inject.Inject

/** One-shot UI events emitted by file-list view models. */
sealed interface UiEvent {
    data class Message(val text: String, val actionLabel: String? = null, val action: (() -> Unit)? = null) : UiEvent
    data class OpenImage(val path: String) : UiEvent
    data class OpenText(val path: String) : UiEvent
    data class OpenArchive(val path: String) : UiEvent
    data class OpenFolder(val path: String) : UiEvent
    data class OpenExternal(val path: String, val chooser: Boolean) : UiEvent
    data class Share(val paths: List<String>) : UiEvent
    data class OperationStarted(val opId: Long) : UiEvent
    data class CopyPath(val path: String) : UiEvent
}

/** Shared, injectable implementation of every file action so Browse/Category/Search view models stay thin. */
class FileActions @Inject constructor(
    @ApplicationContext private val context: Context,
    val ops: OperationRepository,
    val bookmarks: BookmarksRepository,
    val fs: LocalFileSystem,
    val prefs: UserPrefsRepository,
    val index: IndexRepository,
    val storage: StorageRepository,
    val media: MediaStoreRepository,
) {
    fun str(id: Int, vararg args: Any): String = context.getString(id, *args)

    /** Decide how to open an entry. */
    suspend fun openEvent(entry: FileEntry): UiEvent {
        if (entry.isDirectory) return UiEvent.OpenFolder(entry.path)
        bookmarks.recordOpened(entry.path, entry.name, false)
        return when {
            entry.category == FileCategory.IMAGE && entry.mime != "image/svg+xml" -> UiEvent.OpenImage(entry.path)
            MimeTypes.isBrowsableArchive(entry.name) -> UiEvent.OpenArchive(entry.path)
            MimeTypes.isText(entry.mime) && entry.size <= TEXT_PREVIEW_LIMIT -> UiEvent.OpenText(entry.path)
            else -> UiEvent.OpenExternal(entry.path, chooser = false)
        }
    }

    suspend fun trash(paths: List<String>): UiEvent {
        if (paths.isEmpty()) return UiEvent.Message(str(R.string.snack_nothing_selected))
        val id = ops.enqueueTrash(paths)
        return UiEvent.OperationStarted(id)
    }

    suspend fun deleteForever(paths: List<String>): UiEvent {
        if (paths.isEmpty()) return UiEvent.Message(str(R.string.snack_nothing_selected))
        return UiEvent.OperationStarted(ops.enqueueDelete(paths))
    }

    fun copyToClipboard(paths: List<String>, isMove: Boolean): UiEvent {
        ops.setClipboard(paths, isMove)
        return UiEvent.Message(str(R.string.snack_copied_to_clipboard, paths.size))
    }

    suspend fun paste(destination: String, policy: ConflictPolicy = ConflictPolicy.ASK): UiEvent? {
        val clip = ops.clipboard.value ?: return null
        val id = ops.enqueueTransfer(clip.paths, destination, clip.isMove, policy)
        ops.clearClipboard()
        return UiEvent.OperationStarted(id)
    }

    suspend fun transferTo(paths: List<String>, destination: String, isMove: Boolean): UiEvent =
        UiEvent.OperationStarted(ops.enqueueTransfer(paths, destination, isMove, ConflictPolicy.ASK))

    suspend fun compress(paths: List<String>, archiveName: String, destinationDir: String): UiEvent {
        val name = if (archiveName.endsWith(".zip", true)) archiveName else "$archiveName.zip"
        runCatching { LocalFileSystem.validateName(name) }.onFailure { return UiEvent.Message(it.message ?: str(R.string.err_unknown)) }
        val target = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
            File(destinationDir, fs.uniqueName(File(destinationDir), name, false))
        }
        return UiEvent.OperationStarted(ops.enqueueCompress(paths, target.absolutePath))
    }

    suspend fun extract(archive: String, destination: String, entries: List<String> = emptyList()): UiEvent =
        UiEvent.OperationStarted(ops.enqueueExtract(archive, destination, entries, ConflictPolicy.KEEP_BOTH))

    suspend fun rename(entry: FileEntry, newName: String): Result<FileEntry> = runCatching {
        val renamed = fs.rename(entry.path, newName)
        bookmarks.onPathRenamed(entry.path, renamed.path, renamed.name)
        index.removePath(entry.path)
        entry.parentPath.takeIf { it.isNotEmpty() }?.let { index.refreshFolder(it) }
        media.scan(listOf(entry.path, renamed.path))
        renamed
    }

    suspend fun createFolder(parent: String, name: String): Result<FileEntry> = runCatching {
        fs.createDirectory(parent, name).also { index.refreshFolder(parent) }
    }

    suspend fun createFile(parent: String, name: String): Result<FileEntry> = runCatching {
        fs.createFile(parent, name).also {
            index.refreshFolder(parent)
            media.scan(listOf(it.path))
        }
    }

    suspend fun toggleFavorite(entry: FileEntry, currently: Boolean): UiEvent {
        bookmarks.toggleFavorite(entry.path, entry.name, entry.isDirectory, currently)
        return UiEvent.Message(str(if (currently) R.string.snack_favorite_removed else R.string.snack_favorite_added))
    }

    fun errorMessage(t: Throwable): String = t.message?.takeIf { it.isNotBlank() } ?: str(R.string.err_unknown)

    companion object {
        const val TEXT_PREVIEW_LIMIT = 2L * 1024 * 1024
    }
}
