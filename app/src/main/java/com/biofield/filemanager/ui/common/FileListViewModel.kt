package com.biofield.filemanager.ui.common

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.biofield.filemanager.R
import com.biofield.filemanager.domain.FileEntry
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** Dialogs a file list can show; shared between Browse and Category. */
sealed interface FileDialog {
    data object NewFolder : FileDialog
    data object NewFile : FileDialog
    data class Rename(val entry: FileEntry) : FileDialog
    data class ConfirmTrash(val paths: List<String>) : FileDialog
    data class ConfirmDeleteForever(val paths: List<String>) : FileDialog
    data class Compress(val paths: List<String>) : FileDialog
    data class PickDestination(val paths: List<String>, val isMove: Boolean) : FileDialog
    data class PickExtractDestination(val archive: String) : FileDialog
    data class Info(val entry: FileEntry) : FileDialog
    data class ContextMenu(val entry: FileEntry) : FileDialog
}

/**
 * Base for every screen that shows a selectable list of [FileEntry] and offers file actions.
 * Subclasses provide [entries] (current visible items) and a [currentFolder] for new-folder/paste.
 */
abstract class FileListViewModel(protected val actions: FileActions) : ViewModel() {

    protected val _selection = MutableStateFlow<Set<String>>(emptySet())
    val selection: StateFlow<Set<String>> = _selection

    protected val _dialog = MutableStateFlow<FileDialog?>(null)
    val dialog: StateFlow<FileDialog?> = _dialog

    private val _events = Channel<UiEvent>(Channel.BUFFERED)
    val events: Flow<UiEvent> = _events.receiveAsFlow()

    val clipboard = actions.ops.clipboard

    abstract fun visibleEntries(): List<FileEntry>
    open fun currentFolder(): String? = null

    protected fun emit(event: UiEvent) {
        viewModelScope.launch { _events.send(event) }
    }

    // ---- Selection -------------------------------------------------------------------------

    val selectionMode: Boolean get() = _selection.value.isNotEmpty()

    fun toggleSelect(path: String) = _selection.update { if (path in it) it - path else it + path }

    fun selectAll() = _selection.update { visibleEntries().map { e -> e.path }.toSet() }

    fun invertSelection() = _selection.update { sel -> visibleEntries().map { it.path }.filter { it !in sel }.toSet() }

    fun clearSelection() = _selection.update { emptySet() }

    fun enterSelection(path: String) = _selection.update { it + path }

    fun selectedEntries(): List<FileEntry> {
        val sel = _selection.value
        return visibleEntries().filter { it.path in sel }
    }

    // ---- Dialogs ---------------------------------------------------------------------------

    fun showDialog(d: FileDialog) = _dialog.update { d }
    fun dismissDialog() = _dialog.update { null }

    fun showContextMenu(entry: FileEntry) = showDialog(FileDialog.ContextMenu(entry))
    fun showInfo(entry: FileEntry) = showDialog(FileDialog.Info(entry))

    // ---- Actions ---------------------------------------------------------------------------

    fun open(entry: FileEntry) {
        viewModelScope.launch { emit(actions.openEvent(entry)) }
    }

    fun openWith(entry: FileEntry) = emit(UiEvent.OpenExternal(entry.path, chooser = true))

    fun share(paths: List<String>) {
        if (paths.isEmpty()) return
        emit(UiEvent.Share(paths))
        clearSelection()
    }

    fun requestTrash(paths: List<String>) {
        if (paths.isEmpty()) return
        showDialog(FileDialog.ConfirmTrash(paths))
    }

    fun confirmTrash(paths: List<String>) {
        dismissDialog()
        clearSelection()
        viewModelScope.launch { emit(actions.trash(paths)) }
    }

    fun requestDeleteForever(paths: List<String>) {
        if (paths.isEmpty()) return
        showDialog(FileDialog.ConfirmDeleteForever(paths))
    }

    fun confirmDeleteForever(paths: List<String>) {
        dismissDialog()
        clearSelection()
        viewModelScope.launch { emit(actions.deleteForever(paths)) }
    }

    fun copy(paths: List<String>) {
        if (paths.isEmpty()) return
        emit(actions.copyToClipboard(paths, isMove = false))
        clearSelection()
    }

    fun cut(paths: List<String>) {
        if (paths.isEmpty()) return
        emit(actions.copyToClipboard(paths, isMove = true))
        clearSelection()
    }

    fun clearClipboard() = actions.ops.clearClipboard()

    fun paste(destination: String? = currentFolder()) {
        val dest = destination ?: return
        viewModelScope.launch { actions.paste(dest)?.let { emit(it) } }
    }

    fun requestTransfer(paths: List<String>, isMove: Boolean) {
        if (paths.isEmpty()) return
        showDialog(FileDialog.PickDestination(paths, isMove))
    }

    fun transfer(paths: List<String>, destination: String, isMove: Boolean) {
        dismissDialog()
        clearSelection()
        viewModelScope.launch { emit(actions.transferTo(paths, destination, isMove)) }
    }

    fun requestCompress(paths: List<String>) {
        if (paths.isEmpty()) return
        showDialog(FileDialog.Compress(paths))
    }

    fun compress(paths: List<String>, name: String) {
        dismissDialog()
        clearSelection()
        val dest = currentFolder() ?: paths.first().substringBeforeLast('/')
        viewModelScope.launch { emit(actions.compress(paths, name, dest)) }
    }

    fun extractHere(archive: String) {
        dismissDialog()
        val parent = archive.substringBeforeLast('/')
        val base = archive.substringAfterLast('/').substringBeforeLast('.').ifBlank { "extracted" }
        viewModelScope.launch {
            val folder = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { actions.fs.uniqueName(java.io.File(parent), base, true) }
            emit(actions.extract(archive, "$parent/$folder"))
        }
    }

    fun requestExtractTo(archive: String) = showDialog(FileDialog.PickExtractDestination(archive))

    fun extractTo(archive: String, destination: String) {
        dismissDialog()
        viewModelScope.launch { emit(actions.extract(archive, destination)) }
    }

    fun requestRename(entry: FileEntry) = showDialog(FileDialog.Rename(entry))

    open fun rename(entry: FileEntry, newName: String) {
        dismissDialog()
        viewModelScope.launch {
            actions.rename(entry, newName)
                .onSuccess { emit(UiEvent.Message(actions.str(R.string.snack_renamed))) }
                .onFailure { emit(UiEvent.Message(actions.errorMessage(it))) }
        }
    }

    open fun createFolder(name: String) {
        dismissDialog()
        val parent = currentFolder() ?: return
        viewModelScope.launch {
            actions.createFolder(parent, name)
                .onSuccess { emit(UiEvent.Message(actions.str(R.string.snack_folder_created))) }
                .onFailure { emit(UiEvent.Message(actions.errorMessage(it))) }
        }
    }

    open fun createFile(name: String) {
        dismissDialog()
        val parent = currentFolder() ?: return
        viewModelScope.launch {
            actions.createFile(parent, name).onFailure { emit(UiEvent.Message(actions.errorMessage(it))) }
        }
    }

    fun toggleFavorite(entry: FileEntry, currently: Boolean) {
        viewModelScope.launch { emit(actions.toggleFavorite(entry, currently)) }
    }

    fun copyPath(path: String) = emit(UiEvent.CopyPath(path))

    fun isFavorite(path: String) = actions.bookmarks.isFavorite(path)

    suspend fun computeHash(path: String): String = runCatching { actions.fs.sha256(path) }.getOrElse { actions.errorMessage(it) }

    suspend fun folderStats(path: String): Pair<Long, Int> = runCatching { actions.fs.treeSize(path) }.getOrDefault(0L to 0)
}
