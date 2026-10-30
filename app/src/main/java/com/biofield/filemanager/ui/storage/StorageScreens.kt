package com.biofield.filemanager.ui.storage

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.FolderOff
import androidx.compose.material.icons.outlined.Inventory2
import androidx.compose.material.icons.automirrored.outlined.ManageSearch
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.ElevatedCard
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavController
import com.biofield.filemanager.R
import com.biofield.filemanager.domain.FileEntry
import com.biofield.filemanager.domain.Formatters
import com.biofield.filemanager.ui.common.FileDialogsHost
import com.biofield.filemanager.ui.common.HandleUiEvents
import com.biofield.filemanager.ui.components.BackIconButton
import com.biofield.filemanager.ui.components.EmptyState
import com.biofield.filemanager.ui.components.FileRow
import com.biofield.filemanager.ui.components.FileThumbnail
import com.biofield.filemanager.ui.components.SectionHeader
import com.biofield.filemanager.ui.components.StorageMeter
import com.biofield.filemanager.ui.components.label
import com.biofield.filemanager.ui.components.tint

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun StorageScreen(
    navController: NavController,
    onLargeFiles: () -> Unit,
    onDuplicates: () -> Unit,
    onEmptyFolders: () -> Unit,
    onTrash: () -> Unit,
    onSettings: () -> Unit,
    vm: StorageViewModel = hiltViewModel(),
) {
    val state by vm.state.collectAsStateWithLifecycle()
    val snackbar = remember { SnackbarHostState() }
    HandleUiEvents(vm.events, navController, snackbar)
    LifecycleResumeEffect(Unit) {
        vm.refresh()
        onPauseOrDispose { }
    }
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.storage_title)) },
                actions = {
                    androidx.compose.material3.IconButton(onClick = onSettings) {
                        Icon(Icons.Default.Settings, contentDescription = stringResource(R.string.nav_settings))
                    }
                },
            )
        },
        snackbarHost = { SnackbarHost(snackbar) },
    ) { padding ->
        LazyColumn(Modifier.padding(padding).fillMaxSize(), contentPadding = PaddingValues(bottom = 24.dp)) {
            items(state.volumes, key = { it.id }) { vol ->
                Column(Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) {
                    Text(vol.label, style = MaterialTheme.typography.titleMedium)
                    Spacer(Modifier.height(8.dp))
                    StorageMeter(vol.usedBytes, vol.totalBytes)
                    Spacer(Modifier.height(4.dp))
                    Text(
                        stringResource(R.string.storage_volume_used, Formatters.size(vol.usedBytes), Formatters.size(vol.totalBytes)),
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            item("breakdown") {
                SectionHeader(stringResource(R.string.storage_breakdown)) {
                    Text(stringResource(R.string.label_estimated), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                ElevatedCard(Modifier.fillMaxWidth().padding(horizontal = 16.dp)) {
                    Column(Modifier.padding(16.dp)) {
                        if (state.usage.isEmpty()) {
                            Text(stringResource(R.string.storage_index_never), style = MaterialTheme.typography.bodyMedium)
                            Spacer(Modifier.height(8.dp))
                            OutlinedButton(onClick = vm::buildIndex, enabled = !state.indexBuilding) { Text(stringResource(R.string.action_build_index)) }
                        } else {
                            CategoryBars(state)
                        }
                        Spacer(Modifier.height(8.dp))
                        Text(stringResource(R.string.storage_breakdown_note), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
            item("tools") {
                Spacer(Modifier.height(8.dp))
                ListItem(
                    headlineContent = { Text(stringResource(R.string.storage_large_files)) },
                    supportingContent = { Text(stringResource(R.string.storage_large_files_desc, state.largeThresholdMb)) },
                    leadingContent = { Icon(Icons.Outlined.Inventory2, contentDescription = null) },
                    modifier = Modifier.clickable(onClick = onLargeFiles),
                )
                ListItem(
                    headlineContent = { Text(stringResource(R.string.storage_duplicates)) },
                    supportingContent = {
                        Text(
                            if (state.duplicates.isNotEmpty()) stringResource(R.string.storage_dup_groups, state.duplicates.size, Formatters.size(state.duplicates.sumOf { it.reclaimable }))
                            else stringResource(R.string.storage_duplicates_desc),
                        )
                    },
                    leadingContent = { Icon(Icons.Outlined.ContentCopy, contentDescription = null) },
                    modifier = Modifier.clickable(onClick = onDuplicates),
                )
                ListItem(
                    headlineContent = { Text(stringResource(R.string.storage_empty_folders)) },
                    supportingContent = { Text(stringResource(R.string.storage_empty_folders_desc)) },
                    leadingContent = { Icon(Icons.Outlined.FolderOff, contentDescription = null) },
                    modifier = Modifier.clickable(onClick = onEmptyFolders),
                )
                ListItem(
                    headlineContent = { Text(stringResource(R.string.storage_trash)) },
                    supportingContent = { Text(stringResource(R.string.storage_trash_desc, state.trashCount, Formatters.size(state.trashBytes))) },
                    leadingContent = { Icon(Icons.Default.Delete, contentDescription = null) },
                    modifier = Modifier.clickable(onClick = onTrash),
                )
                HorizontalDivider(Modifier.padding(vertical = 8.dp))
                ListItem(
                    headlineContent = { Text(stringResource(R.string.storage_index_title)) },
                    supportingContent = {
                        Text(
                            when {
                                state.indexBuilding -> stringResource(R.string.storage_index_building, state.indexProgress)
                                state.indexCount == 0 -> stringResource(R.string.storage_index_never)
                                else -> stringResource(R.string.storage_index_desc, state.indexCount)
                            },
                        )
                    },
                    leadingContent = { Icon(Icons.AutoMirrored.Outlined.ManageSearch, contentDescription = null) },
                    trailingContent = { TextButton(onClick = vm::buildIndex, enabled = !state.indexBuilding) { Text(stringResource(R.string.action_build_index)) } },
                )
                if (state.indexBuilding) LinearProgressIndicator(Modifier.fillMaxWidth().padding(horizontal = 16.dp))
            }
        }
    }
}

/** Simple horizontal bar chart drawn with Canvas: one bar per category, proportional to the largest. */
@Composable
private fun CategoryBars(state: StorageState) {
    val max = state.usage.maxOfOrNull { it.bytes }?.coerceAtLeast(1) ?: 1
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        state.usage.filter { it.bytes > 0 }.take(7).forEach { u ->
            val color = u.category.tint()
            val label = u.category.label()
            val sizeText = Formatters.size(u.bytes)
            val desc = stringResource(R.string.cd_category_bar, label, sizeText)
            Column(Modifier.semantics { contentDescription = desc }) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text(label, style = MaterialTheme.typography.bodyMedium)
                    Text("$sizeText · ${u.count}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                Spacer(Modifier.height(4.dp))
                val track = MaterialTheme.colorScheme.surfaceVariant
                Canvas(Modifier.fillMaxWidth().height(10.dp).clip(RoundedCornerShape(5.dp))) {
                    drawRect(track, size = size)
                    val w = size.width * (u.bytes.toFloat() / max.toFloat())
                    drawRoundRect(color, topLeft = Offset.Zero, size = Size(w.coerceAtLeast(4f), size.height), cornerRadius = androidx.compose.ui.geometry.CornerRadius(5.dp.toPx()))
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LargeFilesScreen(navController: NavController, vm: StorageViewModel = hiltViewModel()) {
    val state by vm.state.collectAsStateWithLifecycle()
    val selection by vm.selection.collectAsStateWithLifecycle()
    val snackbar = remember { SnackbarHostState() }
    HandleUiEvents(vm.events, navController, snackbar)
    LaunchedEffect(Unit) { vm.loadLargeFiles() }
    val selected = selection.toList()
    Scaffold(
        topBar = {
            if (selection.isNotEmpty()) {
                com.biofield.filemanager.ui.common.SelectionTopBar(selection.size, vm::clearSelection, { vm.clearSelection(); state.largeFiles.forEach { vm.enterSelection(it.path) } }, vm::invertSelection)
            } else {
                TopAppBar(title = { Text(stringResource(R.string.storage_large_files)) }, navigationIcon = { BackIconButton { navController.popBackStack() } })
            }
        },
        bottomBar = {
            if (selection.isNotEmpty()) {
                com.biofield.filemanager.ui.common.SelectionBottomBar(
                    paths = selected, onShare = { vm.share(selected) }, onCopy = { vm.copy(selected) }, onCut = { vm.cut(selected) },
                    onMoveTo = { vm.requestTransfer(selected, true) }, onDelete = { vm.requestTrash(selected) },
                    onDeleteForever = { vm.requestDeleteForever(selected) }, onCompress = {}, showCompress = false,
                )
            }
        },
        snackbarHost = { SnackbarHost(snackbar) },
    ) { padding ->
        Column(Modifier.padding(padding).fillMaxSize()) {
            Row(Modifier.padding(horizontal = 16.dp, vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(stringResource(R.string.storage_threshold_label), style = MaterialTheme.typography.labelLarge)
                listOf(50, 100, 250, 500, 1000).forEach { mb ->
                    FilterChip(selected = state.largeThresholdMb == mb, onClick = { vm.setLargeThreshold(mb) }, label = { Text(mb.toString()) })
                }
            }
            if (state.loadingLists) LinearProgressIndicator(Modifier.fillMaxWidth())
            if (!state.loadingLists && state.largeFiles.isEmpty()) {
                EmptyState(stringResource(R.string.storage_large_files), stringResource(R.string.storage_no_large_files, state.largeThresholdMb), icon = Icons.Outlined.Inventory2)
            } else {
                LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 24.dp)) {
                    items(state.largeFiles, key = { it.path }) { e ->
                        FileRow(
                            entry = e, selected = e.path in selection, selectionMode = selection.isNotEmpty(),
                            onClick = { if (selection.isEmpty()) vm.open(e) else vm.toggleSelect(e.path) },
                            onLongClick = { if (selection.isEmpty()) vm.enterSelection(e.path) else vm.toggleSelect(e.path) },
                            onMore = { vm.showContextMenu(e) },
                            supporting = "${Formatters.size(e.size)} · ${e.parentPath}",
                        )
                    }
                }
            }
        }
    }
    FileDialogsHost(vm, state.trashRetentionDays, startPathForPicker = android.os.Environment.getExternalStorageDirectory().absolutePath)
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun EmptyFoldersScreen(navController: NavController, vm: StorageViewModel = hiltViewModel()) {
    val state by vm.state.collectAsStateWithLifecycle()
    val selection by vm.selection.collectAsStateWithLifecycle()
    val snackbar = remember { SnackbarHostState() }
    HandleUiEvents(vm.events, navController, snackbar)
    LaunchedEffect(Unit) { vm.loadEmptyFolders() }
    val selected = selection.toList()
    Scaffold(
        topBar = {
            if (selection.isNotEmpty()) {
                com.biofield.filemanager.ui.common.SelectionTopBar(selection.size, vm::clearSelection, { state.emptyFolders.forEach { vm.enterSelection(it.path) } }, vm::invertSelection)
            } else {
                TopAppBar(title = { Text(stringResource(R.string.storage_empty_folders)) }, navigationIcon = { BackIconButton { navController.popBackStack() } })
            }
        },
        bottomBar = {
            if (selection.isNotEmpty()) {
                com.biofield.filemanager.ui.common.SelectionBottomBar(
                    paths = selected, onShare = {}, onCopy = { vm.copy(selected) }, onCut = { vm.cut(selected) },
                    onMoveTo = { vm.requestTransfer(selected, true) }, onDelete = { vm.requestTrash(selected) },
                    onDeleteForever = { vm.requestDeleteForever(selected) }, onCompress = {}, showCompress = false,
                )
            }
        },
        snackbarHost = { SnackbarHost(snackbar) },
    ) { padding ->
        Column(Modifier.padding(padding).fillMaxSize()) {
            if (state.loadingLists) LinearProgressIndicator(Modifier.fillMaxWidth())
            if (!state.loadingLists && state.emptyFolders.isEmpty()) {
                EmptyState(stringResource(R.string.storage_empty_folders), stringResource(R.string.storage_no_empty_folders))
            } else {
                LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 24.dp)) {
                    items(state.emptyFolders, key = { it.path }) { e ->
                        FileRow(
                            entry = e, selected = e.path in selection, selectionMode = selection.isNotEmpty(),
                            onClick = { if (selection.isEmpty()) vm.open(e) else vm.toggleSelect(e.path) },
                            onLongClick = { if (selection.isEmpty()) vm.enterSelection(e.path) else vm.toggleSelect(e.path) },
                            onMore = { vm.showContextMenu(e) },
                            supporting = e.parentPath,
                        )
                    }
                }
            }
        }
    }
    FileDialogsHost(vm, state.trashRetentionDays, startPathForPicker = android.os.Environment.getExternalStorageDirectory().absolutePath)
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DuplicatesScreen(navController: NavController, vm: StorageViewModel = hiltViewModel()) {
    val state by vm.state.collectAsStateWithLifecycle()
    val snackbar = remember { SnackbarHostState() }
    HandleUiEvents(vm.events, navController, snackbar)
    Scaffold(
        topBar = { TopAppBar(title = { Text(stringResource(R.string.storage_duplicates)) }, navigationIcon = { BackIconButton { navController.popBackStack() } }) },
        snackbarHost = { SnackbarHost(snackbar) },
    ) { padding ->
        LazyColumn(Modifier.padding(padding).fillMaxSize(), contentPadding = PaddingValues(bottom = 24.dp)) {
            item("disclosure") {
                Card(Modifier.fillMaxWidth().padding(16.dp)) {
                    Column(Modifier.padding(16.dp)) {
                        val total = vm.totalIndexedBytes()
                        Text(
                            if (total > 0) stringResource(R.string.storage_scan_disclosure, Formatters.size(total)) else stringResource(R.string.storage_scan_disclosure_unknown),
                            style = MaterialTheme.typography.bodyMedium,
                        )
                        Spacer(Modifier.height(12.dp))
                        Text(stringResource(R.string.storage_dup_min_size), style = MaterialTheme.typography.labelLarge)
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(top = 4.dp)) {
                            listOf(0, 1, 10, 100).forEach { mb ->
                                FilterChip(selected = state.minDupSizeMb == mb, onClick = { vm.setMinDupSize(mb) }, label = { Text(if (mb == 0) stringResource(R.string.filter_any) else "$mb MB") })
                            }
                        }
                        Spacer(Modifier.height(12.dp))
                        when (state.scanPhase) {
                            ScanPhase.RUNNING -> {
                                Text(stringResource(R.string.storage_scan_progress, state.scanDone, state.scanTotal), style = MaterialTheme.typography.bodySmall)
                                Spacer(Modifier.height(6.dp))
                                if (state.scanTotal > 0) {
                                    LinearProgressIndicator(progress = { state.scanDone.toFloat() / state.scanTotal.toFloat() }, modifier = Modifier.fillMaxWidth())
                                } else {
                                    LinearProgressIndicator(Modifier.fillMaxWidth())
                                }
                                Spacer(Modifier.height(8.dp))
                                OutlinedButton(onClick = vm::cancelDuplicateScan) { Text(stringResource(R.string.action_stop_scan)) }
                            }
                            else -> {
                                if (state.scanPhase == ScanPhase.FAILED) Text(stringResource(R.string.storage_dup_scan_failed, state.scanError), color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                                if (state.scanPhase == ScanPhase.CANCELLED) Text(stringResource(R.string.storage_dup_scan_cancelled), style = MaterialTheme.typography.bodySmall)
                                Button(onClick = vm::startDuplicateScan) { Text(stringResource(R.string.action_find_duplicates)) }
                            }
                        }
                    }
                }
            }
            if (state.duplicates.isEmpty()) {
                if (state.scanPhase == ScanPhase.DONE) {
                    item("none") { Text(stringResource(R.string.storage_dup_none), modifier = Modifier.padding(16.dp), style = MaterialTheme.typography.bodyMedium) }
                }
            } else {
                item("summary") {
                    SectionHeader(stringResource(R.string.storage_dup_groups, state.duplicates.size, Formatters.size(state.duplicates.sumOf { it.reclaimable })))
                }
                state.duplicates.forEach { group ->
                    item("g_" + group.hash + group.size) {
                        Text(
                            stringResource(R.string.storage_dup_group_title, group.paths.size, Formatters.size(group.size)),
                            style = MaterialTheme.typography.labelLarge, modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp),
                        )
                    }
                    items(group.paths, key = { "p_" + it }) { path ->
                        val entry = FileEntry(path, path.substringAfterLast('/'), false, group.size, 0)
                        ListItem(
                            headlineContent = { Text(entry.name, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                            supportingContent = { Text(entry.parentPath, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodySmall) },
                            leadingContent = { FileThumbnail(entry) },
                            trailingContent = { TextButton(onClick = { vm.keepOnly(group, path) }) { Text(stringResource(R.string.action_keep_this)) } },
                            modifier = Modifier.clickable { vm.open(entry) },
                        )
                    }
                    item("d_" + group.hash + group.size) { HorizontalDivider(Modifier.padding(horizontal = 16.dp)) }
                }
            }
        }
    }
    FileDialogsHost(vm, state.trashRetentionDays, startPathForPicker = android.os.Environment.getExternalStorageDirectory().absolutePath)
}
