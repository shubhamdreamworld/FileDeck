package com.biofield.filemanager.ui.common

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.DriveFileMove
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.filled.Archive
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.ContentCut
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.DeleteForever
import androidx.compose.material.icons.filled.DriveFileRenameOutline
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.StarBorder
import androidx.compose.material.icons.filled.Unarchive
import androidx.compose.material.icons.outlined.Link
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.biofield.filemanager.R
import com.biofield.filemanager.domain.FileEntry
import com.biofield.filemanager.domain.Formatters
import com.biofield.filemanager.domain.MimeTypes
import com.biofield.filemanager.ui.components.ConfirmDialog
import com.biofield.filemanager.ui.components.FileThumbnail
import com.biofield.filemanager.ui.components.FolderPickerDialog
import com.biofield.filemanager.ui.components.NameDialog
import com.biofield.filemanager.ui.components.label

/** Renders whichever [FileDialog] the view model currently requests. */
@Composable
fun FileDialogsHost(vm: FileListViewModel, trashRetentionDays: Int, startPathForPicker: String) {
    val dialog by vm.dialog.collectAsStateWithLifecycle()
    when (val d = dialog) {
        null -> Unit
        FileDialog.NewFolder -> NameDialog(
            title = stringResource(R.string.dialog_new_folder_title), initial = "",
            confirmLabel = stringResource(R.string.action_create), onConfirm = vm::createFolder, onDismiss = vm::dismissDialog,
        )
        FileDialog.NewFile -> NameDialog(
            title = stringResource(R.string.dialog_new_file_title), initial = "",
            confirmLabel = stringResource(R.string.action_create), onConfirm = vm::createFile, onDismiss = vm::dismissDialog,
        )
        is FileDialog.Rename -> NameDialog(
            title = stringResource(R.string.dialog_rename_title), initial = d.entry.name, selectBaseName = !d.entry.isDirectory,
            confirmLabel = stringResource(R.string.action_save), onConfirm = { vm.rename(d.entry, it) }, onDismiss = vm::dismissDialog,
        )
        is FileDialog.ConfirmTrash -> ConfirmDialog(
            title = stringResource(R.string.dialog_delete_title),
            body = stringResource(R.string.dialog_delete_body, d.paths.size, trashRetentionDays),
            confirmLabel = stringResource(R.string.action_delete),
            onConfirm = { vm.confirmTrash(d.paths) }, onDismiss = vm::dismissDialog,
        )
        is FileDialog.ConfirmDeleteForever -> DeleteForeverDialog(
            count = d.paths.size, onConfirm = { vm.confirmDeleteForever(d.paths) }, onDismiss = vm::dismissDialog,
        )
        is FileDialog.Compress -> NameDialog(
            title = stringResource(R.string.dialog_compress_title),
            initial = (if (d.paths.size == 1) d.paths.first().substringAfterLast('/').substringBeforeLast('.').ifBlank { "archive" } else "archive") + ".zip",
            selectBaseName = true,
            confirmLabel = stringResource(R.string.action_create), onConfirm = { vm.compress(d.paths, it) }, onDismiss = vm::dismissDialog,
        )
        is FileDialog.PickDestination -> FolderPickerDialog(
            title = stringResource(R.string.dialog_destination_title), startPath = startPathForPicker,
            onPick = { vm.transfer(d.paths, it, d.isMove) }, onDismiss = vm::dismissDialog,
        )
        is FileDialog.PickExtractDestination -> FolderPickerDialog(
            title = stringResource(R.string.action_extract_to), startPath = startPathForPicker,
            onPick = { vm.extractTo(d.archive, it) }, onDismiss = vm::dismissDialog,
        )
        is FileDialog.Info -> FileInfoSheet(entry = d.entry, vm = vm, onDismiss = vm::dismissDialog)
        is FileDialog.ContextMenu -> FileContextSheet(entry = d.entry, vm = vm, onDismiss = vm::dismissDialog)
    }
}

@Composable
fun DeleteForeverDialog(count: Int, onConfirm: () -> Unit, onDismiss: () -> Unit) {
    var typed by rememberSaveable { mutableStateOf("") }
    val ok = typed.trim().equals("DELETE", ignoreCase = true)
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.dialog_delete_forever_title)) },
        text = {
            Column {
                Text(stringResource(R.string.dialog_delete_forever_body, count))
                Spacer(Modifier.height(12.dp))
                OutlinedTextField(
                    value = typed, onValueChange = { typed = it }, singleLine = true,
                    label = { Text(stringResource(R.string.dialog_delete_forever_confirm_label)) },
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        },
        confirmButton = {
            TextButton(onClick = onConfirm, enabled = ok) {
                Text(stringResource(R.string.action_delete_forever), color = if (ok) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant)
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.action_cancel)) } },
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun FileContextSheet(entry: FileEntry, vm: FileListViewModel, onDismiss: () -> Unit) {
    val isFav by vm.isFavorite(entry.path).collectAsStateWithLifecycle(initialValue = false)
    val isArchive = !entry.isDirectory && MimeTypes.isBrowsableArchive(entry.name)
    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(Modifier.verticalScroll(rememberScrollState()).navigationBarsPadding()) {
            ListItem(
                headlineContent = { Text(entry.name, maxLines = 2) },
                supportingContent = { Text(if (entry.isDirectory) stringResource(R.string.browse_folder) else Formatters.size(entry.size)) },
                leadingContent = { FileThumbnail(entry) },
            )
            HorizontalDivider()
            val items = buildList<Triple<ImageVector, Int, () -> Unit>> {
                add(Triple(Icons.AutoMirrored.Filled.OpenInNew, R.string.action_open) { onDismiss(); vm.open(entry) })
                if (!entry.isDirectory) add(Triple(Icons.AutoMirrored.Filled.OpenInNew, R.string.action_open_with) { onDismiss(); vm.openWith(entry) })
                if (!entry.isDirectory) add(Triple(Icons.Default.Share, R.string.action_share) { onDismiss(); vm.share(listOf(entry.path)) })
                add(Triple(Icons.Default.ContentCopy, R.string.action_copy) { onDismiss(); vm.copy(listOf(entry.path)) })
                add(Triple(Icons.Default.ContentCut, R.string.action_cut) { onDismiss(); vm.cut(listOf(entry.path)) })
                add(Triple(Icons.AutoMirrored.Filled.DriveFileMove, R.string.dialog_destination_title) { vm.requestTransfer(listOf(entry.path), isMove = false) })
                add(Triple(Icons.Default.DriveFileRenameOutline, R.string.action_rename) { vm.requestRename(entry) })
                if (isArchive) {
                    add(Triple(Icons.Default.Unarchive, R.string.action_extract_here) { vm.extractHere(entry.path) })
                    add(Triple(Icons.Default.Unarchive, R.string.action_extract_to) { vm.requestExtractTo(entry.path) })
                }
                add(Triple(Icons.Default.Archive, R.string.action_compress) { vm.requestCompress(listOf(entry.path)) })
                add(Triple(if (isFav) Icons.Default.Star else Icons.Default.StarBorder, if (isFav) R.string.action_unfavorite else R.string.action_favorite) { onDismiss(); vm.toggleFavorite(entry, isFav) })
                add(Triple(Icons.Outlined.Link, R.string.action_copy_path) { onDismiss(); vm.copyPath(entry.path) })
                add(Triple(Icons.Default.Info, R.string.action_info) { vm.showInfo(entry) })
                add(Triple(Icons.Default.Delete, R.string.action_delete) { vm.requestTrash(listOf(entry.path)) })
                add(Triple(Icons.Default.DeleteForever, R.string.action_delete_forever) { vm.requestDeleteForever(listOf(entry.path)) })
            }
            items.forEach { (icon, label, onClick) ->
                ListItem(
                    headlineContent = { Text(stringResource(label)) },
                    leadingContent = { Icon(icon, contentDescription = null) },
                    modifier = Modifier.fillMaxWidth().clickable(onClick = onClick),
                )
            }
            Spacer(Modifier.height(8.dp))
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun FileInfoSheet(entry: FileEntry, vm: FileListViewModel, onDismiss: () -> Unit) {
    var hash by remember { mutableStateOf<String?>(null) }
    var hashing by remember { mutableStateOf(false) }
    val stats by produceState<Pair<Long, Int>?>(initialValue = null, entry.path) {
        value = if (entry.isDirectory) vm.folderStats(entry.path) else null
    }
    LaunchedEffect(hashing) {
        if (hashing && hash == null) {
            hash = vm.computeHash(entry.path)
            hashing = false
        }
    }
    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(Modifier.verticalScroll(rememberScrollState()).padding(horizontal = 16.dp).navigationBarsPadding()) {
            Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                FileThumbnail(entry, size = 56.dp)
                Spacer(Modifier.padding(8.dp))
                Text(entry.name, style = MaterialTheme.typography.titleMedium)
            }
            Spacer(Modifier.height(12.dp))
            InfoRow(stringResource(R.string.info_type), if (entry.isDirectory) stringResource(R.string.browse_folder) else entry.category.label())
            if (!entry.isDirectory) InfoRow(stringResource(R.string.info_mime), entry.mime)
            if (entry.isDirectory) {
                InfoRow(
                    stringResource(R.string.info_contents),
                    stats?.let { stringResource(R.string.info_items_and_size, it.second, Formatters.size(it.first)) } ?: stringResource(R.string.info_calculating),
                )
            } else {
                InfoRow(stringResource(R.string.info_size), "${Formatters.size(entry.size)} (${entry.size} B)")
            }
            InfoRow(stringResource(R.string.info_modified), Formatters.date(entry.lastModified))
            InfoRow(stringResource(R.string.info_path), entry.path)
            InfoRow(stringResource(R.string.info_hidden), stringResource(if (entry.isHidden) R.string.info_yes else R.string.info_no))
            if (!entry.isDirectory) {
                Spacer(Modifier.height(8.dp))
                Text(stringResource(R.string.info_hash), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                when {
                    hash != null -> Text(hash!!, style = MaterialTheme.typography.bodySmall, fontFamily = FontFamily.Monospace)
                    hashing -> Text(stringResource(R.string.info_hash_computing), style = MaterialTheme.typography.bodySmall)
                    else -> TextButton(onClick = { hashing = true }) { Text(stringResource(R.string.action_compute_hash)) }
                }
            }
            Spacer(Modifier.height(24.dp))
        }
    }
}

@Composable
private fun InfoRow(label: String, value: String) {
    Column(Modifier.fillMaxWidth().padding(vertical = 6.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(label, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(value, style = MaterialTheme.typography.bodyMedium)
    }
}
