package com.biofield.filemanager.ui.trash

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.DeleteForever
import androidx.compose.material.icons.filled.DeleteSweep
import androidx.compose.material.icons.filled.Restore
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material3.BottomAppBar
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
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
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.navigation.NavController
import com.biofield.filemanager.R
import com.biofield.filemanager.data.db.TrashEntity
import com.biofield.filemanager.data.prefs.UserPrefsRepository
import com.biofield.filemanager.data.repo.TrashRepository
import com.biofield.filemanager.domain.FileEntry
import com.biofield.filemanager.domain.Formatters
import com.biofield.filemanager.ops.OperationRepository
import com.biofield.filemanager.ui.common.DeleteForeverDialog
import com.biofield.filemanager.ui.common.HandleUiEvents
import com.biofield.filemanager.ui.common.SelectionTopBar
import com.biofield.filemanager.ui.common.UiEvent
import com.biofield.filemanager.ui.components.BackIconButton
import com.biofield.filemanager.ui.components.ConfirmDialog
import com.biofield.filemanager.ui.components.EmptyState
import com.biofield.filemanager.ui.components.FileThumbnail
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject

data class TrashState(val items: List<TrashEntity> = emptyList(), val retentionDays: Int = 30, val totalBytes: Long = 0)

@HiltViewModel
class TrashViewModel @Inject constructor(
    private val trash: TrashRepository,
    private val ops: OperationRepository,
    prefs: UserPrefsRepository,
) : ViewModel() {
    val state: StateFlow<TrashState> = combine(trash.items, prefs.prefs, trash.totalSize) { items, p, bytes ->
        TrashState(items, p.trashRetentionDays, bytes)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), TrashState())

    private val _selection = MutableStateFlow<Set<String>>(emptySet())
    val selection: StateFlow<Set<String>> = _selection
    private val _events = Channel<UiEvent>(Channel.BUFFERED)
    val events = _events.receiveAsFlow()

    init { viewModelScope.launch { trash.reconcile() } }

    fun toggle(path: String) = _selection.update { if (path in it) it - path else it + path }
    fun clear() = _selection.update { emptySet() }
    fun selectAll() = _selection.update { state.value.items.map { it.trashPath }.toSet() }
    fun invert() = _selection.update { sel -> state.value.items.map { it.trashPath }.filter { it !in sel }.toSet() }

    fun restore(paths: List<String>) {
        if (paths.isEmpty()) return
        clear()
        viewModelScope.launch { _events.send(UiEvent.OperationStarted(ops.enqueueRestore(paths))) }
    }

    fun deleteForever(paths: List<String>) {
        if (paths.isEmpty()) return
        clear()
        viewModelScope.launch {
            val items = state.value.items.filter { it.trashPath in paths }
            items.forEach { trash.deleteForever(it) }
        }
    }

    fun emptyTrash() {
        clear()
        viewModelScope.launch { _events.send(UiEvent.OperationStarted(ops.enqueueEmptyTrash())) }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TrashScreen(navController: NavController, vm: TrashViewModel = hiltViewModel()) {
    val state by vm.state.collectAsStateWithLifecycle()
    val selection by vm.selection.collectAsStateWithLifecycle()
    val snackbar = remember { SnackbarHostState() }
    var confirmEmpty by rememberSaveable { mutableStateOf(false) }
    var confirmDelete by remember { mutableStateOf<List<String>?>(null) }
    HandleUiEvents(vm.events, navController, snackbar)
    BackHandler(enabled = selection.isNotEmpty()) { vm.clear() }
    val selected = selection.toList()

    Scaffold(
        topBar = {
            if (selection.isNotEmpty()) {
                SelectionTopBar(selection.size, vm::clear, vm::selectAll, vm::invert)
            } else {
                TopAppBar(
                    title = { Text(stringResource(R.string.trash_title)) },
                    navigationIcon = { BackIconButton { navController.popBackStack() } },
                    actions = {
                        if (state.items.isNotEmpty()) {
                            IconButton(onClick = { confirmEmpty = true }) { Icon(Icons.Default.DeleteSweep, contentDescription = stringResource(R.string.action_empty_trash)) }
                        }
                    },
                )
            }
        },
        bottomBar = {
            if (selection.isNotEmpty()) {
                BottomAppBar(containerColor = MaterialTheme.colorScheme.secondaryContainer) {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = androidx.compose.foundation.layout.Arrangement.SpaceEvenly) {
                        TextButton(onClick = { vm.restore(selected) }) {
                            Icon(Icons.Default.Restore, contentDescription = null)
                            Text(" " + stringResource(R.string.action_restore))
                        }
                        TextButton(onClick = { confirmDelete = selected }) {
                            Icon(Icons.Default.DeleteForever, contentDescription = null)
                            Text(" " + stringResource(R.string.action_delete_forever))
                        }
                    }
                }
            }
        },
        snackbarHost = { SnackbarHost(snackbar) },
    ) { padding ->
        Column(Modifier.padding(padding).fillMaxSize()) {
            if (state.items.isEmpty()) {
                EmptyState(stringResource(R.string.trash_empty_title), stringResource(R.string.trash_empty_body, state.retentionDays), icon = Icons.Outlined.Delete)
            } else {
                LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 24.dp)) {
                    items(state.items, key = { it.trashPath }) { item ->
                        val entry = FileEntry(item.trashPath, item.name, item.isDirectory, item.size, item.deletedAt)
                        val daysLeft = (state.retentionDays - (System.currentTimeMillis() - item.deletedAt) / Formatters.DAY_MS).coerceAtLeast(0)
                        ListItem(
                            headlineContent = { Text(item.name, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                            supportingContent = {
                                Column {
                                    Text(stringResource(R.string.trash_deleted_on, Formatters.dateOnly(item.deletedAt), item.originalPath.substringBeforeLast('/')), maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodySmall)
                                    Text("${Formatters.size(item.size)} · ${stringResource(R.string.trash_days_left, daysLeft.toInt())}", style = MaterialTheme.typography.bodySmall)
                                }
                            },
                            leadingContent = { FileThumbnail(entry) },
                            trailingContent = {
                                if (selection.isNotEmpty()) {
                                    Checkbox(checked = item.trashPath in selection, onCheckedChange = null)
                                } else {
                                    IconButton(onClick = { vm.restore(listOf(item.trashPath)) }) { Icon(Icons.Default.Restore, contentDescription = stringResource(R.string.action_restore)) }
                                }
                            },
                            modifier = Modifier.combinedClickable(
                                onClick = { vm.toggle(item.trashPath) },
                                onLongClick = { vm.toggle(item.trashPath) },
                            ),
                        )
                    }
                }
            }
        }
    }
    if (confirmEmpty) {
        ConfirmDialog(
            title = stringResource(R.string.dialog_empty_trash_title),
            body = stringResource(R.string.dialog_empty_trash_body, state.items.size, Formatters.size(state.totalBytes)),
            confirmLabel = stringResource(R.string.action_empty_trash),
            onConfirm = { confirmEmpty = false; vm.emptyTrash() },
            onDismiss = { confirmEmpty = false },
            destructive = true,
        )
    }
    confirmDelete?.let { paths ->
        DeleteForeverDialog(count = paths.size, onConfirm = { confirmDelete = null; vm.deleteForever(paths) }, onDismiss = { confirmDelete = null })
    }
}
