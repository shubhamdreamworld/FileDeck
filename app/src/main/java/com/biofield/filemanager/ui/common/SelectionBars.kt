package com.biofield.filemanager.ui.common

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.DriveFileMove
import androidx.compose.material.icons.filled.Archive
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.ContentCut
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.DeleteForever
import androidx.compose.material.icons.filled.FlipToBack
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.SelectAll
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.BottomAppBar
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.biofield.filemanager.R

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SelectionTopBar(count: Int, onClose: () -> Unit, onSelectAll: () -> Unit, onInvert: () -> Unit) {
    TopAppBar(
        title = { Text(stringResource(R.string.browse_selected_count, count)) },
        navigationIcon = {
            IconButton(onClick = onClose) { Icon(Icons.Default.Close, contentDescription = stringResource(R.string.browse_close_selection)) }
        },
        actions = {
            IconButton(onClick = onSelectAll) { Icon(Icons.Default.SelectAll, contentDescription = stringResource(R.string.browse_select_all)) }
            IconButton(onClick = onInvert) { Icon(Icons.Default.FlipToBack, contentDescription = stringResource(R.string.browse_invert)) }
        },
        colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.secondaryContainer),
    )
}

/** Contextual bottom action bar shown during multi-select. */
@Composable
fun SelectionBottomBar(
    paths: List<String>,
    onShare: () -> Unit,
    onCopy: () -> Unit,
    onCut: () -> Unit,
    onMoveTo: () -> Unit,
    onDelete: () -> Unit,
    onDeleteForever: () -> Unit,
    onCompress: () -> Unit,
    showCompress: Boolean = true,
) {
    var menu by remember { mutableStateOf(false) }
    BottomAppBar(containerColor = MaterialTheme.colorScheme.secondaryContainer) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 4.dp), horizontalArrangement = Arrangement.SpaceEvenly) {
            IconButton(onClick = onShare, enabled = paths.isNotEmpty()) { Icon(Icons.Default.Share, contentDescription = stringResource(R.string.action_share)) }
            IconButton(onClick = onCopy, enabled = paths.isNotEmpty()) { Icon(Icons.Default.ContentCopy, contentDescription = stringResource(R.string.action_copy)) }
            IconButton(onClick = onCut, enabled = paths.isNotEmpty()) { Icon(Icons.Default.ContentCut, contentDescription = stringResource(R.string.action_cut)) }
            IconButton(onClick = onMoveTo, enabled = paths.isNotEmpty()) { Icon(Icons.AutoMirrored.Filled.DriveFileMove, contentDescription = stringResource(R.string.dialog_destination_title)) }
            IconButton(onClick = onDelete, enabled = paths.isNotEmpty()) { Icon(Icons.Default.Delete, contentDescription = stringResource(R.string.action_delete)) }
            IconButton(onClick = { menu = true }) { Icon(Icons.Default.MoreVert, contentDescription = stringResource(R.string.action_more)) }
            DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                if (showCompress) {
                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.action_compress)) },
                        leadingIcon = { Icon(Icons.Default.Archive, contentDescription = null) },
                        onClick = { menu = false; onCompress() },
                    )
                }
                DropdownMenuItem(
                    text = { Text(stringResource(R.string.action_delete_forever)) },
                    leadingIcon = { Icon(Icons.Default.DeleteForever, contentDescription = null) },
                    onClick = { menu = false; onDeleteForever() },
                )
            }
        }
    }
}
