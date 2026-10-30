package com.biofield.filemanager.ui.category

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.GridView
import androidx.compose.material.icons.automirrored.filled.ViewList
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.navigation.NavController
import com.biofield.filemanager.R
import com.biofield.filemanager.data.repo.CleanRepository
import com.biofield.filemanager.data.repo.IndexRepository
import com.biofield.filemanager.data.repo.MediaStoreRepository
import com.biofield.filemanager.data.repo.PermissionRepository
import com.biofield.filemanager.data.repo.StorageAccess
import com.biofield.filemanager.domain.FileCategory
import com.biofield.filemanager.domain.FileEntry
import com.biofield.filemanager.domain.Formatters
import com.biofield.filemanager.ui.common.FileActions
import com.biofield.filemanager.ui.common.FileDialogsHost
import com.biofield.filemanager.ui.common.FileListViewModel
import com.biofield.filemanager.ui.common.HandleUiEvents
import com.biofield.filemanager.ui.common.SelectionBottomBar
import com.biofield.filemanager.ui.common.SelectionTopBar
import com.biofield.filemanager.ui.components.BackIconButton
import com.biofield.filemanager.ui.components.EmptyState
import com.biofield.filemanager.ui.components.FileGridTile
import com.biofield.filemanager.ui.components.FileRow
import com.biofield.filemanager.ui.components.SectionHeader
import com.biofield.filemanager.ui.nav.HomeCategory
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import java.io.File
import javax.inject.Inject

data class CategoryState(
    val category: HomeCategory = HomeCategory.RECENTS,
    val entries: List<FileEntry> = emptyList(),
    val loading: Boolean = true,
    val access: StorageAccess = StorageAccess.FULL,
    val trashRetentionDays: Int = 30,
    val largeThresholdMb: Int = 100,
)

@HiltViewModel
class CategoryViewModel @Inject constructor(
    actions: FileActions,
    private val media: MediaStoreRepository,
    private val index: IndexRepository,
    private val clean: CleanRepository,
    private val permissions: PermissionRepository,
    savedState: SavedStateHandle,
) : FileListViewModel(actions) {

    private val _state = MutableStateFlow(CategoryState())
    val state: StateFlow<CategoryState> = _state
    private val category: HomeCategory = runCatching { HomeCategory.valueOf(savedState.get<String>("category") ?: "") }.getOrDefault(HomeCategory.RECENTS)

    init {
        _state.value = _state.value.copy(category = category)
        load()
    }

    override fun visibleEntries(): List<FileEntry> = _state.value.entries

    fun load() {
        viewModelScope.launch {
            val prefs = actions.prefs.current()
            _state.value = _state.value.copy(loading = true, access = permissions.refresh(), trashRetentionDays = prefs.trashRetentionDays, largeThresholdMb = prefs.largeFileThresholdMb)
            val list: List<FileEntry> = runCatching {
                when (category) {
                    HomeCategory.RECENTS -> media.recents(200).ifEmpty { indexRecent() }
                    HomeCategory.DOWNLOADS -> listDownloads()
                    HomeCategory.IMAGES -> media.byCategory(FileCategory.IMAGE).ifEmpty { fromIndex(FileCategory.IMAGE) }
                    HomeCategory.VIDEOS -> media.byCategory(FileCategory.VIDEO).ifEmpty { fromIndex(FileCategory.VIDEO) }
                    HomeCategory.AUDIO -> media.byCategory(FileCategory.AUDIO).ifEmpty { fromIndex(FileCategory.AUDIO) }
                    HomeCategory.DOCUMENTS -> media.byCategory(FileCategory.DOCUMENT).ifEmpty { fromIndex(FileCategory.DOCUMENT) }
                    HomeCategory.ARCHIVES -> media.byCategory(FileCategory.ARCHIVE).ifEmpty { fromIndex(FileCategory.ARCHIVE) }
                    HomeCategory.LARGE -> clean.largeFiles(prefs.largeFileThresholdMb * 1_000_000L)
                    HomeCategory.BROWSE -> emptyList()
                }
            }.getOrDefault(emptyList())
            val existing = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { list.filter { File(it.path).exists() } }
            _state.value = _state.value.copy(entries = existing, loading = false)
        }
    }

    private suspend fun indexRecent(): List<FileEntry> = index.recent(200)

    private suspend fun fromIndex(cat: FileCategory): List<FileEntry> = index.byCategory(cat, 2000)

    fun storageRoot(): String = actions.storage.primaryRoot

    private suspend fun listDownloads(): List<FileEntry> {
        val dir = actions.storage.downloadsPath
        var result: List<FileEntry> = emptyList()
        runCatching { actions.fs.list(dir, includeHidden = false).collect { result = it } }
        return result.sortedByDescending { it.lastModified }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CategoryScreen(navController: NavController, vm: CategoryViewModel = hiltViewModel()) {
    val state by vm.state.collectAsStateWithLifecycle()
    val selection by vm.selection.collectAsStateWithLifecycle()
    val snackbar = remember { SnackbarHostState() }
    var grid by rememberSaveable { mutableStateOf(state.category == HomeCategory.IMAGES || state.category == HomeCategory.VIDEOS) }
    HandleUiEvents(vm.events, navController, snackbar)
    BackHandler(enabled = selection.isNotEmpty()) { vm.clearSelection() }
    val selectedPaths = selection.toList()
    val title = stringResource(
        when (state.category) {
            HomeCategory.RECENTS -> R.string.cat_recents
            HomeCategory.DOWNLOADS -> R.string.cat_downloads
            HomeCategory.IMAGES -> R.string.cat_images
            HomeCategory.VIDEOS -> R.string.cat_videos
            HomeCategory.AUDIO -> R.string.cat_audio
            HomeCategory.DOCUMENTS -> R.string.cat_documents
            HomeCategory.ARCHIVES -> R.string.cat_archives
            HomeCategory.LARGE -> R.string.cat_large
            HomeCategory.BROWSE -> R.string.cat_browse
        },
    )
    Scaffold(
        topBar = {
            if (selection.isNotEmpty()) {
                SelectionTopBar(selection.size, vm::clearSelection, vm::selectAll, vm::invertSelection)
            } else {
                TopAppBar(
                    title = { Text(title) },
                    navigationIcon = { BackIconButton { navController.popBackStack() } },
                    actions = {
                        IconButton(onClick = { grid = !grid }) {
                            Icon(if (grid) Icons.AutoMirrored.Filled.ViewList else Icons.Default.GridView, contentDescription = stringResource(R.string.cd_view_toggle))
                        }
                    },
                )
            }
        },
        bottomBar = {
            if (selection.isNotEmpty()) {
                SelectionBottomBar(
                    paths = selectedPaths,
                    onShare = { vm.share(selectedPaths) },
                    onCopy = { vm.copy(selectedPaths) },
                    onCut = { vm.cut(selectedPaths) },
                    onMoveTo = { vm.requestTransfer(selectedPaths, isMove = true) },
                    onDelete = { vm.requestTrash(selectedPaths) },
                    onDeleteForever = { vm.requestDeleteForever(selectedPaths) },
                    onCompress = { vm.requestCompress(selectedPaths) },
                    showCompress = false,
                )
            }
        },
        snackbarHost = { SnackbarHost(snackbar) },
    ) { padding ->
        Column(Modifier.padding(padding).fillMaxSize()) {
            if (state.loading) LinearProgressIndicator(Modifier.fillMaxWidth())
            when {
                !state.loading && state.entries.isEmpty() && state.access == StorageAccess.NONE ->
                    EmptyState(stringResource(R.string.label_empty_category), stringResource(R.string.label_no_access_category))
                !state.loading && state.entries.isEmpty() ->
                    EmptyState(
                        stringResource(R.string.label_empty_category),
                        if (state.category == HomeCategory.LARGE) stringResource(R.string.storage_no_large_files, state.largeThresholdMb) else stringResource(R.string.label_empty_category_body),
                    )
                grid -> LazyVerticalGrid(
                    columns = GridCells.Adaptive(110.dp), modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(start = 8.dp, end = 8.dp, bottom = 24.dp),
                ) {
                    items(state.entries, key = { it.path }) { e ->
                        FileGridTile(
                            entry = e, selected = e.path in selection,
                            onClick = { if (selection.isEmpty()) vm.open(e) else vm.toggleSelect(e.path) },
                            onLongClick = { if (selection.isEmpty()) vm.enterSelection(e.path) else vm.showContextMenu(e) },
                        )
                    }
                }
                else -> {
                    val grouped = if (state.category == HomeCategory.RECENTS) {
                        val now = System.currentTimeMillis()
                        state.entries.groupBy { Formatters.bucket(it.lastModified, now) }
                    } else {
                        null
                    }
                    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 24.dp)) {
                        if (grouped != null) {
                            grouped.forEach { (bucket, list) ->
                                item("h_$bucket") {
                                    SectionHeader(
                                        stringResource(
                                            when (bucket) {
                                                Formatters.DayBucket.TODAY -> R.string.label_today
                                                Formatters.DayBucket.YESTERDAY -> R.string.label_yesterday
                                                Formatters.DayBucket.THIS_WEEK -> R.string.label_this_week
                                                Formatters.DayBucket.EARLIER -> R.string.label_earlier
                                            },
                                        ),
                                    )
                                }
                                items(list, key = { it.path }) { e -> CategoryRow(e, selection, vm) }
                            }
                        } else {
                            items(state.entries, key = { it.path }) { e -> CategoryRow(e, selection, vm) }
                        }
                    }
                }
            }
        }
    }
    FileDialogsHost(vm, state.trashRetentionDays, startPathForPicker = vm.storageRoot())
}

@Composable
private fun CategoryRow(e: FileEntry, selection: Set<String>, vm: CategoryViewModel) {
    FileRow(
        entry = e,
        selected = e.path in selection,
        selectionMode = selection.isNotEmpty(),
        onClick = { if (selection.isEmpty()) vm.open(e) else vm.toggleSelect(e.path) },
        onLongClick = { if (selection.isEmpty()) vm.enterSelection(e.path) else vm.toggleSelect(e.path) },
        onMore = { vm.showContextMenu(e) },
        supporting = "${Formatters.size(e.size)} · ${e.parentPath.substringAfterLast('/')}",
    )
}
