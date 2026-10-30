package com.biofield.filemanager.ui.components

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.CreateNewFolder
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.biofield.filemanager.R
import com.biofield.filemanager.data.fs.LocalFileSystem
import com.biofield.filemanager.data.repo.StorageRepository
import com.biofield.filemanager.domain.FileEntry
import com.biofield.filemanager.domain.NaturalOrder
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.launch
import javax.inject.Inject

data class FolderPickerState(
    val path: String = "",
    val roots: List<Pair<String, String>> = emptyList(),
    val folders: List<FileEntry> = emptyList(),
    val loading: Boolean = false,
    val error: String? = null,
)

@HiltViewModel
class FolderPickerViewModel @Inject constructor(
    private val fs: LocalFileSystem,
    private val storage: StorageRepository,
) : ViewModel() {
    private val _state = MutableStateFlow(FolderPickerState())
    val state: StateFlow<FolderPickerState> = _state
    private var job: Job? = null

    fun open(path: String) {
        job?.cancel()
        _state.value = _state.value.copy(path = path, loading = true, error = null, folders = emptyList())
        job = viewModelScope.launch {
            if (_state.value.roots.isEmpty()) {
                _state.value = _state.value.copy(roots = storage.volumes().map { it.label to it.path })
            }
            fs.list(path, includeHidden = false)
                .catch { e -> _state.value = _state.value.copy(loading = false, error = e.message) }
                .collect { entries ->
                    _state.value = _state.value.copy(
                        folders = entries.filter { it.isDirectory }.sortedWith { a, b -> NaturalOrder.compare(a.name, b.name) },
                    )
                }
            _state.value = _state.value.copy(loading = false)
        }
    }

    fun createFolder(name: String) {
        viewModelScope.launch {
            runCatching { fs.createDirectory(_state.value.path, name) }
                .onSuccess { open(it.path) }
                .onFailure { e -> _state.value = _state.value.copy(error = e.message) }
        }
    }
}

/** Full-screen destination picker. Navigates folders; "Choose this folder" returns the current path. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun FolderPickerDialog(
    title: String,
    startPath: String,
    confirmLabel: String = stringResource(R.string.action_choose),
    onPick: (String) -> Unit,
    onDismiss: () -> Unit,
    vm: FolderPickerViewModel = hiltViewModel(key = "folder_picker"),
) {
    val state by vm.state.collectAsStateWithLifecycle()
    var showNewFolder by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(startPath) { vm.open(startPath) }

    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) {
        Scaffold(
            modifier = Modifier.fillMaxSize(),
            topBar = {
                TopAppBar(
                    title = { Text(title) },
                    navigationIcon = {
                        IconButton(onClick = onDismiss) { Icon(Icons.Default.Close, contentDescription = stringResource(R.string.cd_close)) }
                    },
                    actions = {
                        IconButton(onClick = { showNewFolder = true }) {
                            Icon(Icons.Default.CreateNewFolder, contentDescription = stringResource(R.string.action_new_folder))
                        }
                    },
                )
            },
            bottomBar = {
                Button(
                    onClick = { onPick(state.path) },
                    enabled = state.path.isNotEmpty() && state.error == null,
                    modifier = Modifier.fillMaxWidth().padding(16.dp),
                ) { Text(confirmLabel) }
            },
        ) { padding ->
            Column(Modifier.padding(padding).fillMaxHeight()) {
                BreadcrumbBar(
                    segments = breadcrumbs(state.path, state.roots),
                    onSegment = { vm.open(it) },
                    onLongPressPath = {},
                )
                if (state.loading) LinearProgressIndicator(Modifier.fillMaxWidth())
                if (state.error != null) {
                    EmptyState(stringResource(R.string.browse_error_title), state.error ?: "")
                } else {
                    LazyColumn(Modifier.fillMaxSize()) {
                        if (state.roots.size > 1 && state.roots.none { it.second == state.path }) {
                            // nothing special; roots are reachable via breadcrumb
                        }
                        items(state.folders, key = { it.path }) { folder ->
                            FileRow(
                                entry = folder,
                                selected = false,
                                selectionMode = false,
                                onClick = { vm.open(folder.path) },
                                onLongClick = { vm.open(folder.path) },
                                onMore = null,
                            )
                        }
                    }
                }
            }
        }
    }
    if (showNewFolder) {
        NameDialog(
            title = stringResource(R.string.dialog_new_folder_title),
            initial = "",
            confirmLabel = stringResource(R.string.action_create),
            onConfirm = { vm.createFolder(it); showNewFolder = false },
            onDismiss = { showNewFolder = false },
        )
    }
}

/** Builds breadcrumb segments for [path], labelling the matching volume root. */
fun breadcrumbs(path: String, roots: List<Pair<String, String>>): List<Pair<String, String>> {
    if (path.isEmpty()) return emptyList()
    val root = roots.firstOrNull { path == it.second || path.startsWith(it.second + "/") }
    val out = ArrayList<Pair<String, String>>()
    if (root != null) {
        out += root.first to root.second
        val rest = path.removePrefix(root.second).trim('/')
        var acc = root.second
        if (rest.isNotEmpty()) {
            for (seg in rest.split('/')) {
                acc = "$acc/$seg"
                out += seg to acc
            }
        }
    } else {
        var acc = ""
        for (seg in path.trim('/').split('/')) {
            acc = "$acc/$seg"
            out += seg to acc
        }
        if (out.isNotEmpty()) out[0] = "/" + out[0].first to out[0].second
    }
    return out
}
