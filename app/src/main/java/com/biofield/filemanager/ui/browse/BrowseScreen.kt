package com.biofield.filemanager.ui.browse

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.ContentPaste
import androidx.compose.material.icons.filled.GridView
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.automirrored.filled.Sort
import androidx.compose.material.icons.automirrored.filled.ViewList
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavController
import com.biofield.filemanager.R
import com.biofield.filemanager.data.prefs.ViewMode
import com.biofield.filemanager.data.repo.StorageAccess
import com.biofield.filemanager.domain.FileEntry
import com.biofield.filemanager.domain.Formatters
import com.biofield.filemanager.domain.SortKey
import com.biofield.filemanager.ui.common.FileDialog
import com.biofield.filemanager.ui.common.FileDialogsHost
import com.biofield.filemanager.ui.common.HandleUiEvents
import com.biofield.filemanager.ui.common.SelectionBottomBar
import com.biofield.filemanager.ui.common.SelectionTopBar
import com.biofield.filemanager.ui.components.BreadcrumbBar
import com.biofield.filemanager.ui.components.EmptyState
import com.biofield.filemanager.ui.components.FileGridTile
import com.biofield.filemanager.ui.components.FileRow
import com.biofield.filemanager.ui.components.FileThumbnail
import com.biofield.filemanager.ui.components.breadcrumbs
import com.biofield.filemanager.ui.components.label
import com.biofield.filemanager.ui.util.IntentHelpers

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun BrowseScreen(
    navController: NavController,
    initialPath: String?,
    onOpenSettings: () -> Unit,
    vm: BrowseViewModel = hiltViewModel(),
) {
    val state by vm.state.collectAsStateWithLifecycle()
    val selection by vm.selection.collectAsStateWithLifecycle()
    val clipboard by vm.clipboard.collectAsStateWithLifecycle()
    val snackbar = remember { SnackbarHostState() }
    val context = LocalContext.current
    var detailEntry by remember { mutableStateOf<FileEntry?>(null) }

    LaunchedEffect(initialPath) { if (!initialPath.isNullOrEmpty() && initialPath != state.path) vm.navigate(initialPath) }
    LifecycleResumeEffect(Unit) {
        vm.refreshPermissions()
        onPauseOrDispose { }
    }
    HandleUiEvents(vm.events, navController, snackbar, onOpenFolder = { vm.navigate(it) })
    BackHandler(enabled = selection.isNotEmpty() || (state.roots.isNotEmpty() && !state.isRoot)) { vm.onBack() }

    val selectionMode = selection.isNotEmpty()
    val selectedPaths = selection.toList()

    Scaffold(
        topBar = {
            if (selectionMode) {
                SelectionTopBar(selection.size, vm::clearSelection, vm::selectAll, vm::invertSelection)
            } else {
                BrowseTopBar(state, vm, onOpenSettings)
            }
        },
        bottomBar = {
            if (selectionMode) {
                SelectionBottomBar(
                    paths = selectedPaths,
                    onShare = { vm.share(selectedPaths) },
                    onCopy = { vm.copy(selectedPaths) },
                    onCut = { vm.cut(selectedPaths) },
                    onMoveTo = { vm.requestTransfer(selectedPaths, isMove = true) },
                    onDelete = { vm.requestTrash(selectedPaths) },
                    onDeleteForever = { vm.requestDeleteForever(selectedPaths) },
                    onCompress = { vm.requestCompress(selectedPaths) },
                )
            }
        },
        floatingActionButton = {
            if (!selectionMode && state.error == null) {
                val clip = clipboard
                if (clip != null) {
                    ExtendedFloatingActionButton(
                        onClick = vm::pasteHere,
                        icon = { Icon(Icons.Default.ContentPaste, contentDescription = null) },
                        text = { Text(stringResource(R.string.action_paste_here, clip.paths.size)) },
                    )
                } else {
                    var fabMenu by remember { mutableStateOf(false) }
                    Box {
                        ExtendedFloatingActionButton(
                            onClick = { fabMenu = true },
                            icon = { Icon(Icons.Default.Add, contentDescription = null) },
                            text = { Text(stringResource(R.string.action_create)) },
                        )
                        DropdownMenu(expanded = fabMenu, onDismissRequest = { fabMenu = false }) {
                            DropdownMenuItem(text = { Text(stringResource(R.string.action_new_folder)) }, onClick = { fabMenu = false; vm.showDialog(FileDialog.NewFolder) })
                            DropdownMenuItem(text = { Text(stringResource(R.string.action_new_file)) }, onClick = { fabMenu = false; vm.showDialog(FileDialog.NewFile) })
                        }
                    }
                }
            }
        },
        snackbarHost = { SnackbarHost(snackbar) },
    ) { padding ->
        Column(Modifier.padding(padding).fillMaxSize()) {
            BreadcrumbBar(
                segments = breadcrumbs(state.path, state.roots),
                onSegment = vm::navigate,
                onLongPressPath = { vm.copyPath(it) },
            )
            if (state.roots.size > 1 && state.isRoot) {
                RootChips(state.roots, state.path, vm::navigateToRoot)
            }
            if (clipboard != null) {
                ClipboardBanner(clipboard!!.paths.size, clipboard!!.isMove, onClear = vm::clearClipboard)
            }
            if (state.loading) LinearProgressIndicator(Modifier.fillMaxWidth())
            BoxWithConstraints(Modifier.fillMaxSize()) {
                val twoPane = maxWidth >= 600.dp
                Row(Modifier.fillMaxSize()) {
                    Box(Modifier.weight(if (twoPane) 0.58f else 1f).fillMaxHeight()) {
                        BrowseContent(state, selection, vm, onEntryClick = { entry ->
                            if (selectionMode) {
                                vm.toggleSelect(entry.path)
                            } else if (twoPane && !entry.isDirectory) {
                                detailEntry = entry
                            } else {
                                vm.open(entry)
                            }
                        })
                    }
                    if (twoPane) {
                        androidx.compose.material3.VerticalDivider()
                        Box(Modifier.weight(0.42f).fillMaxHeight()) {
                            DetailPane(detailEntry?.takeIf { d -> state.entries.any { it.path == d.path } }, vm)
                        }
                    }
                }
            }
        }
    }
    FileDialogsHost(vm, state.trashRetentionDays, startPathForPicker = state.path)
    LaunchedEffect(state.path) { detailEntry = null }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun BrowseTopBar(state: BrowseState, vm: BrowseViewModel, onOpenSettings: () -> Unit) {
    var sortMenu by remember { mutableStateOf(false) }
    var moreMenu by remember { mutableStateOf(false) }
    TopAppBar(
        title = {
            Column {
                Text(
                    state.path.substringAfterLast('/').ifEmpty { state.roots.firstOrNull { it.second == state.path }?.first ?: state.path },
                    maxLines = 1, overflow = TextOverflow.Ellipsis,
                )
                if (!state.loading && state.error == null) {
                    Text(
                        "${stringResource(R.string.label_folder_count, state.folderCount)} · ${stringResource(R.string.label_file_count, state.fileCount)}",
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        },
        actions = {
            IconButton(onClick = vm::toggleViewMode) {
                Icon(
                    if (state.viewMode == ViewMode.LIST) Icons.Default.GridView else Icons.AutoMirrored.Filled.ViewList,
                    contentDescription = stringResource(if (state.viewMode == ViewMode.LIST) R.string.view_grid else R.string.view_list),
                )
            }
            IconButton(onClick = { sortMenu = true }) { Icon(Icons.AutoMirrored.Filled.Sort, contentDescription = stringResource(R.string.cd_sort)) }
            DropdownMenu(expanded = sortMenu, onDismissRequest = { sortMenu = false }) {
                SortMenuItems(state, vm) { sortMenu = false }
            }
            IconButton(onClick = { moreMenu = true }) { Icon(Icons.Default.MoreVert, contentDescription = stringResource(R.string.cd_overflow)) }
            DropdownMenu(expanded = moreMenu, onDismissRequest = { moreMenu = false }) {
                DropdownMenuItem(
                    text = { Text(stringResource(R.string.show_hidden)) },
                    trailingIcon = { if (state.showHidden) Icon(Icons.Default.Check, contentDescription = stringResource(R.string.cd_check)) },
                    onClick = { moreMenu = false; vm.toggleHidden() },
                )
                DropdownMenuItem(
                    text = { Text(stringResource(R.string.sort_folders_first)) },
                    trailingIcon = { if (state.foldersFirst) Icon(Icons.Default.Check, contentDescription = stringResource(R.string.cd_check)) },
                    onClick = { moreMenu = false; vm.toggleFoldersFirst() },
                )
                DropdownMenuItem(text = { Text(stringResource(R.string.browse_select_mode)) }, onClick = { moreMenu = false; vm.selectAll() })
                DropdownMenuItem(text = { Text(stringResource(R.string.action_refresh)) }, onClick = { moreMenu = false; vm.refresh() })
                HorizontalDivider()
                DropdownMenuItem(text = { Text(stringResource(R.string.nav_settings)) }, onClick = { moreMenu = false; onOpenSettings() })
            }
        },
    )
}

@Composable
fun SortMenuItems(state: BrowseState, vm: BrowseViewModel, onDone: () -> Unit) {
    val keys = listOf(SortKey.NAME to R.string.sort_name, SortKey.DATE to R.string.sort_date, SortKey.SIZE to R.string.sort_size, SortKey.TYPE to R.string.sort_type)
    keys.forEach { (key, label) ->
        DropdownMenuItem(
            text = { Text(stringResource(label)) },
            trailingIcon = { if (state.sort.key == key) Icon(Icons.Default.Check, contentDescription = stringResource(R.string.cd_check)) },
            onClick = { vm.setSort(key); onDone() },
        )
    }
    HorizontalDivider()
    DropdownMenuItem(
        text = { Text(stringResource(R.string.sort_ascending)) },
        trailingIcon = { if (state.sort.ascending) Icon(Icons.Default.Check, contentDescription = stringResource(R.string.cd_check)) },
        onClick = { vm.setSortDirection(true); onDone() },
    )
    DropdownMenuItem(
        text = { Text(stringResource(R.string.sort_descending)) },
        trailingIcon = { if (!state.sort.ascending) Icon(Icons.Default.Check, contentDescription = stringResource(R.string.cd_check)) },
        onClick = { vm.setSortDirection(false); onDone() },
    )
}

@Composable
private fun RootChips(roots: List<Pair<String, String>>, current: String, onPick: (String) -> Unit) {
    Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        roots.forEach { (label, path) ->
            androidx.compose.material3.FilterChip(selected = path == current, onClick = { onPick(path) }, label = { Text(label) })
        }
    }
}

@Composable
private fun ClipboardBanner(count: Int, isMove: Boolean, onClear: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Text(
            stringResource(if (isMove) R.string.label_clipboard_move else R.string.label_clipboard_copy, count),
            style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.primary,
        )
        TextButton(onClick = onClear) { Text(stringResource(R.string.action_clear_clipboard)) }
    }
}

@Composable
private fun BrowseContent(state: BrowseState, selection: Set<String>, vm: BrowseViewModel, onEntryClick: (FileEntry) -> Unit) {
    val limitedBody = stringResource(R.string.banner_limited_body)
    when {
        state.error != null -> {
            val restricted = state.path.contains("/Android/data") || state.path.contains("/Android/obb")
            EmptyState(
                title = stringResource(if (restricted) R.string.browse_cannot_access_title else R.string.browse_error_title),
                body = if (restricted) stringResource(R.string.browse_cannot_access_body) else stringResource(R.string.browse_error_body, state.error),
                icon = Icons.Outlined.Lock,
                action = if (state.access != StorageAccess.FULL) {
                    { Button(onClick = { vm.message(limitedBody) }) { Text(stringResource(R.string.banner_limited_action)) } }
                } else {
                    null
                },
            )
        }
        !state.loading && state.entries.isEmpty() -> EmptyState(stringResource(R.string.browse_empty_title), stringResource(R.string.browse_empty_body))
        else -> {
            val listState = rememberRestoredListState(state.path, vm)
            if (state.viewMode == ViewMode.GRID) {
                LazyVerticalGrid(
                    columns = GridCells.Adaptive(minSize = 110.dp),
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = androidx.compose.foundation.layout.PaddingValues(start = 8.dp, end = 8.dp, top = 4.dp, bottom = 96.dp),
                ) {
                    items(state.entries, key = { it.path }, contentType = { if (it.isDirectory) "dir" else "file" }) { entry ->
                        FileGridTile(
                            entry = entry,
                            selected = entry.path in selection,
                            onClick = { onEntryClick(entry) },
                            onLongClick = { if (selection.isEmpty()) vm.enterSelection(entry.path) else vm.showContextMenu(entry) },
                        )
                    }
                }
            } else {
                LazyColumn(
                    state = listState,
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = androidx.compose.foundation.layout.PaddingValues(bottom = 96.dp),
                ) {
                    items(state.entries, key = { it.path }, contentType = { if (it.isDirectory) "dir" else "file" }) { entry ->
                        FileRow(
                            entry = entry,
                            selected = entry.path in selection,
                            selectionMode = selection.isNotEmpty(),
                            onClick = { onEntryClick(entry) },
                            onLongClick = { if (selection.isEmpty()) vm.enterSelection(entry.path) else vm.toggleSelect(entry.path) },
                            onMore = { vm.showContextMenu(entry) },
                        )
                    }
                }
            }
        }
    }
}

/** Per-path scroll memory: restores the saved offset for this path and saves it on leave. */
@Composable
private fun rememberRestoredListState(path: String, vm: BrowseViewModel): LazyListState {
    val saved = vm.scrollMemory[path]
    val state = rememberSaveable(path, saver = LazyListState.Saver) { LazyListState(saved?.first ?: 0, saved?.second ?: 0) }
    DisposableEffect(path) {
        onDispose { vm.scrollMemory[path] = state.firstVisibleItemIndex to state.firstVisibleItemScrollOffset }
    }
    return state
}

/** Right pane on wide layouts: preview and details for the tapped file. */
@Composable
private fun DetailPane(entry: FileEntry?, vm: BrowseViewModel) {
    val context = LocalContext.current
    if (entry == null) {
        EmptyState(stringResource(R.string.action_info), stringResource(R.string.detail_pane_hint))
        return
    }
    Column(Modifier.fillMaxSize().padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Card(Modifier.fillMaxWidth()) {
            Box(Modifier.fillMaxWidth().padding(16.dp), contentAlignment = Alignment.Center) {
                FileThumbnail(entry, size = 200.dp)
            }
        }
        Text(entry.name, style = MaterialTheme.typography.titleMedium)
        Text(entry.category.label() + " · " + Formatters.size(entry.size), style = MaterialTheme.typography.bodyMedium)
        Text(Formatters.date(entry.lastModified), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(entry.path, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Spacer(Modifier.height(4.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(onClick = { vm.open(entry) }) { Text(stringResource(R.string.action_open)) }
            TextButton(onClick = { IntentHelpers.share(context, listOf(entry.path)) }) { Text(stringResource(R.string.action_share)) }
            TextButton(onClick = { vm.showInfo(entry) }) { Text(stringResource(R.string.action_info)) }
        }
        Spacer(Modifier.width(1.dp))
    }
}
