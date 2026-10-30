package com.biofield.filemanager.ui.browse

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.viewModelScope
import com.biofield.filemanager.data.prefs.ViewMode
import com.biofield.filemanager.data.repo.PermissionRepository
import com.biofield.filemanager.data.repo.StorageAccess
import com.biofield.filemanager.data.repo.StorageRepository
import com.biofield.filemanager.domain.FileEntry
import com.biofield.filemanager.domain.SortComparators
import com.biofield.filemanager.domain.SortKey
import com.biofield.filemanager.domain.SortOrder
import com.biofield.filemanager.ui.common.FileActions
import com.biofield.filemanager.ui.common.FileListViewModel
import com.biofield.filemanager.ui.common.UiEvent
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import javax.inject.Inject

data class BrowseState(
    val path: String = "",
    val roots: List<Pair<String, String>> = emptyList(),
    val entries: List<FileEntry> = emptyList(),
    val loading: Boolean = true,
    val error: String? = null,
    val sort: SortOrder = SortOrder(),
    val viewMode: ViewMode = ViewMode.LIST,
    val showHidden: Boolean = false,
    val foldersFirst: Boolean = true,
    val access: StorageAccess = StorageAccess.FULL,
    val trashRetentionDays: Int = 30,
    val folderCount: Int = 0,
    val fileCount: Int = 0,
) {
    val isRoot: Boolean get() = roots.any { it.second == path }

    /** Folder to go to on Back, or null when Back should leave the screen (volume root, "/" or no path). */
    val parent: String? get() = when {
        isRoot || path.isEmpty() || path == "/" -> null
        else -> path.substringBeforeLast('/', "").ifEmpty { "/" }
    }
}

@HiltViewModel
class BrowseViewModel @Inject constructor(
    actions: FileActions,
    private val storage: StorageRepository,
    private val permissions: PermissionRepository,
    private val savedState: SavedStateHandle,
) : FileListViewModel(actions) {

    private val raw = MutableStateFlow<List<FileEntry>>(emptyList())
    private val path = MutableStateFlow(savedState.get<String>(KEY_PATH) ?: "")
    private val loading = MutableStateFlow(true)
    private val error = MutableStateFlow<String?>(null)
    private val roots = MutableStateFlow<List<Pair<String, String>>>(emptyList())
    private var listJob: Job? = null

    /** Scroll positions remembered per path for this session. */
    val scrollMemory = HashMap<String, Pair<Int, Int>>()

    val state: StateFlow<BrowseState> = combine(
        combine(raw, path, loading, error, roots) { r, p, l, e, ro -> Quint(r, p, l, e, ro) },
        actions.prefs.prefs,
        permissions.access,
    ) { (r, p, l, e, ro), prefs, access ->
        val filtered = if (prefs.showHidden) r else r.filter { !it.isHidden }
        val sorted = withContext(Dispatchers.Default) { filtered.sortedWith(SortComparators.comparator(prefs.sortOrder, prefs.foldersFirst)) }
        BrowseState(
            path = p, roots = ro, entries = sorted, loading = l, error = e,
            sort = prefs.sortOrder, viewMode = prefs.viewMode, showHidden = prefs.showHidden, foldersFirst = prefs.foldersFirst,
            access = access, trashRetentionDays = prefs.trashRetentionDays,
            folderCount = sorted.count { it.isDirectory }, fileCount = sorted.size - sorted.count { it.isDirectory },
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), BrowseState(path = path.value))

    private data class Quint<A, B, C, D, E>(val a: A, val b: B, val c: C, val d: D, val e: E)

    init {
        viewModelScope.launch {
            val vols = storage.volumes()
            val list = vols.map { it.label to it.path }.toMutableList()
            if (permissions.access.value != StorageAccess.FULL) {
                list += "App storage" to storage.appPrivateRoot
            }
            roots.value = list
            if (path.value.isEmpty()) {
                val remembered = actions.prefs.current().lastBrowsePath
                val rememberedOk = withContext(Dispatchers.IO) { remembered.isNotEmpty() && java.io.File(remembered).isDirectory }
                val start = when {
                    rememberedOk -> remembered
                    permissions.access.value == StorageAccess.FULL -> storage.primaryRoot
                    else -> storage.appPrivateRoot
                }
                navigate(start)
            } else {
                navigate(path.value)
            }
        }
    }

    override fun visibleEntries(): List<FileEntry> = state.value.entries
    override fun currentFolder(): String = path.value

    fun navigate(newPath: String) {
        listJob?.cancel()
        clearSelection()
        path.value = newPath
        savedState[KEY_PATH] = newPath
        error.value = null
        loading.value = true
        raw.value = emptyList()
        listJob = viewModelScope.launch {
            actions.fs.list(newPath, includeHidden = true)
                .catch { e ->
                    error.value = e.message
                    loading.value = false
                }
                .collect { raw.value = it }
            loading.value = false
            if (error.value == null) {
                actions.prefs.setLastBrowsePath(newPath)
                actions.bookmarks.recordOpened(newPath, newPath.substringAfterLast('/').ifEmpty { newPath }, true)
            }
        }
    }

    fun refresh() = navigate(path.value)

    /** Returns true when the back press was consumed (selection cleared or navigated up). */
    fun onBack(): Boolean {
        if (selectionMode) {
            clearSelection()
            return true
        }
        val parent = state.value.parent ?: return false
        navigate(parent)
        return true
    }

    fun navigateToRoot(rootPath: String) = navigate(rootPath)

    fun setSort(key: SortKey) {
        viewModelScope.launch {
            val cur = actions.prefs.current().sortOrder
            val next = if (cur.key == key) cur.copy(ascending = !cur.ascending) else SortOrder(key, key == SortKey.NAME || key == SortKey.TYPE)
            actions.prefs.setSortOrder(next)
        }
    }

    fun setSortDirection(ascending: Boolean) {
        viewModelScope.launch { actions.prefs.setSortOrder(actions.prefs.current().sortOrder.copy(ascending = ascending)) }
    }

    fun toggleViewMode() {
        viewModelScope.launch {
            val cur = actions.prefs.current().viewMode
            actions.prefs.setViewMode(if (cur == ViewMode.LIST) ViewMode.GRID else ViewMode.LIST)
        }
    }

    fun toggleHidden() {
        viewModelScope.launch { actions.prefs.setShowHidden(!actions.prefs.current().showHidden) }
    }

    fun toggleFoldersFirst() {
        viewModelScope.launch { actions.prefs.setFoldersFirst(!actions.prefs.current().foldersFirst) }
    }

    fun refreshPermissions() {
        val before = permissions.access.value
        val after = permissions.refresh()
        if (before != after) viewModelScope.launch {
            roots.update { storage.volumes().map { it.label to it.path } + if (after != StorageAccess.FULL) listOf("App storage" to storage.appPrivateRoot) else emptyList() }
            refresh()
        }
    }

    override fun createFolder(name: String) {
        super.createFolder(name)
        viewModelScope.launch { refreshAfterChange() }
    }

    override fun createFile(name: String) {
        super.createFile(name)
        viewModelScope.launch { refreshAfterChange() }
    }

    override fun rename(entry: FileEntry, newName: String) {
        super.rename(entry, newName)
        viewModelScope.launch { refreshAfterChange() }
    }

    private suspend fun refreshAfterChange() {
        kotlinx.coroutines.delay(150)
        refresh()
    }

    fun pasteHere() {
        paste(path.value)
    }

    fun message(text: String) = emit(UiEvent.Message(text))

    companion object {
        private const val KEY_PATH = "path"
    }
}
