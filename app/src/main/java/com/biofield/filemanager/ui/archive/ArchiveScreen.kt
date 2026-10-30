package com.biofield.filemanager.ui.archive

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Unarchive
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.Icon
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
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.navigation.NavController
import com.biofield.filemanager.R
import com.biofield.filemanager.archive.ArchiveEntryInfo
import com.biofield.filemanager.archive.ArchiveReader
import com.biofield.filemanager.domain.FileEntry
import com.biofield.filemanager.domain.Formatters
import com.biofield.filemanager.domain.NaturalOrder
import com.biofield.filemanager.ui.common.FileActions
import com.biofield.filemanager.ui.common.HandleUiEvents
import com.biofield.filemanager.ui.common.SelectionTopBar
import com.biofield.filemanager.ui.common.UiEvent
import com.biofield.filemanager.ui.components.BackIconButton
import com.biofield.filemanager.ui.components.BreadcrumbBar
import com.biofield.filemanager.ui.components.EmptyState
import com.biofield.filemanager.ui.components.FileRow
import com.biofield.filemanager.ui.components.FolderPickerDialog
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.io.File
import javax.inject.Inject

data class ArchiveState(
    val archivePath: String = "",
    val entries: List<ArchiveEntryInfo> = emptyList(),
    val currentDir: String = "",
    val loading: Boolean = true,
    val error: String? = null,
    val selection: Set<String> = emptySet(),
)

@HiltViewModel
class ArchiveViewModel @Inject constructor(
    private val reader: ArchiveReader,
    private val actions: FileActions,
    savedState: SavedStateHandle,
) : ViewModel() {
    private val _state = MutableStateFlow(ArchiveState(archivePath = savedState.get<String>("path") ?: ""))
    val state: StateFlow<ArchiveState> = _state
    private val _events = Channel<UiEvent>(Channel.BUFFERED)
    val events = _events.receiveAsFlow()

    init {
        viewModelScope.launch {
            runCatching { reader.listEntries(File(_state.value.archivePath)) }
                .onSuccess { list -> _state.update { it.copy(entries = list, loading = false) } }
                .onFailure { e -> _state.update { it.copy(loading = false, error = e.message ?: actions.str(R.string.err_archive_unsupported)) } }
        }
    }

    fun visible(): List<ArchiveEntryInfo> {
        val dir = _state.value.currentDir
        return _state.value.entries.filter { e ->
            val parent = e.path.substringBeforeLast('/', "")
            parent == dir
        }.sortedWith(compareByDescending<ArchiveEntryInfo> { it.isDirectory }.thenComparator { a, b -> NaturalOrder.compare(a.name, b.name) })
    }

    fun open(dir: String) = _state.update { it.copy(currentDir = dir, selection = emptySet()) }

    fun up(): Boolean {
        val cur = _state.value.currentDir
        if (_state.value.selection.isNotEmpty()) {
            _state.update { it.copy(selection = emptySet()) }
            return true
        }
        if (cur.isEmpty()) return false
        open(cur.substringBeforeLast('/', ""))
        return true
    }

    fun toggle(path: String) = _state.update { it.copy(selection = if (path in it.selection) it.selection - path else it.selection + path) }
    fun clearSelection() = _state.update { it.copy(selection = emptySet()) }
    fun selectAll() = _state.update { s -> s.copy(selection = visible().map { it.path }.toSet()) }

    fun extract(destination: String, entries: List<String>) {
        viewModelScope.launch { _events.send(actions.extract(_state.value.archivePath, destination, entries)) }
        clearSelection()
    }

    fun extractHere(entries: List<String>) {
        val archive = _state.value.archivePath
        val parent = archive.substringBeforeLast('/')
        val base = archive.substringAfterLast('/').substringBeforeLast('.').ifBlank { "extracted" }
        viewModelScope.launch {
            val folder = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { actions.fs.uniqueName(File(parent), base, true) }
            _events.send(actions.extract(archive, "$parent/$folder", entries))
        }
        clearSelection()
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ArchiveScreen(navController: NavController, vm: ArchiveViewModel = hiltViewModel()) {
    val state by vm.state.collectAsStateWithLifecycle()
    val snackbar = remember { SnackbarHostState() }
    var picker by rememberSaveable { mutableStateOf(false) }
    HandleUiEvents(vm.events, navController, snackbar)
    BackHandler(enabled = state.currentDir.isNotEmpty() || state.selection.isNotEmpty()) { vm.up() }
    val visible = vm.visible()
    val name = state.archivePath.substringAfterLast('/')
    val crumbs = buildList {
        add(name to "")
        var acc = ""
        state.currentDir.split('/').filter { it.isNotEmpty() }.forEach { seg ->
            acc = if (acc.isEmpty()) seg else "$acc/$seg"
            add(seg to acc)
        }
    }
    Scaffold(
        topBar = {
            if (state.selection.isNotEmpty()) {
                SelectionTopBar(state.selection.size, vm::clearSelection, vm::selectAll, { })
            } else {
                TopAppBar(
                    title = {
                        Column {
                            Text(name, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(stringResource(R.string.archive_read_only), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    },
                    navigationIcon = { BackIconButton { if (!vm.up()) navController.popBackStack() } },
                )
            }
        },
        floatingActionButton = {
            if (!state.loading && state.error == null) {
                ExtendedFloatingActionButton(
                    onClick = { picker = true },
                    icon = { Icon(Icons.Default.Unarchive, contentDescription = null) },
                    text = { Text(stringResource(if (state.selection.isEmpty()) R.string.archive_extract_all else R.string.archive_extract_selected)) },
                )
            }
        },
        snackbarHost = { SnackbarHost(snackbar) },
    ) { padding ->
        Column(Modifier.padding(padding).fillMaxSize()) {
            BreadcrumbBar(segments = crumbs, onSegment = { vm.open(it) }, onLongPressPath = {})
            if (state.loading) LinearProgressIndicator(Modifier.fillMaxWidth())
            when {
                state.error != null -> EmptyState(stringResource(R.string.browse_error_title), state.error ?: "")
                !state.loading && state.entries.isEmpty() -> EmptyState(stringResource(R.string.archive_empty), "")
                else -> LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 96.dp)) {
                    items(visible, key = { it.path }) { e ->
                        val entry = FileEntry(e.path, e.name, e.isDirectory, e.size, e.lastModified)
                        FileRow(
                            entry = entry,
                            selected = e.path in state.selection,
                            selectionMode = state.selection.isNotEmpty(),
                            onClick = {
                                when {
                                    state.selection.isNotEmpty() -> vm.toggle(e.path)
                                    e.isDirectory -> vm.open(e.path)
                                    else -> vm.toggle(e.path)
                                }
                            },
                            onLongClick = { vm.toggle(e.path) },
                            onMore = null,
                            supporting = if (e.isDirectory) stringResource(R.string.browse_folder) else Formatters.size(e.size) + (if (e.lastModified > 0) " · " + Formatters.date(e.lastModified) else ""),
                        )
                    }
                }
            }
        }
    }
    if (picker) {
        FolderPickerDialog(
            title = stringResource(R.string.action_extract_to),
            startPath = state.archivePath.substringBeforeLast('/'),
            onPick = { picker = false; vm.extract(it, state.selection.toList()) },
            onDismiss = { picker = false },
        )
    }
}
