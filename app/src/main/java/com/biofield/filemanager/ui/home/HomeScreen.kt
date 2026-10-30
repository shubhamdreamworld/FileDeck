package com.biofield.filemanager.ui.home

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
import androidx.compose.foundation.layout.sizeIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.outlined.Archive
import androidx.compose.material.icons.outlined.AudioFile
import androidx.compose.material.icons.outlined.Description
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.Folder
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.outlined.Image
import androidx.compose.material.icons.outlined.Inventory2
import androidx.compose.material.icons.outlined.Star
import androidx.compose.material.icons.outlined.VideoFile
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Badge
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ElevatedCard
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedCard
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.biofield.filemanager.R
import com.biofield.filemanager.data.repo.StorageAccess
import com.biofield.filemanager.domain.FileCategory
import com.biofield.filemanager.domain.FileEntry
import com.biofield.filemanager.domain.Formatters
import com.biofield.filemanager.ui.components.FileThumbnail
import com.biofield.filemanager.ui.components.LimitedAccessBanner
import com.biofield.filemanager.ui.components.SectionHeader
import com.biofield.filemanager.ui.components.StorageMeter
import com.biofield.filemanager.ui.nav.HomeCategory

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HomeScreen(
    onCategory: (HomeCategory) -> Unit,
    onBrowse: (String) -> Unit,
    onOpenFile: (FileEntry) -> Unit,
    onSearch: () -> Unit,
    onTrash: () -> Unit,
    onSettings: () -> Unit,
    onGrantAccess: () -> Unit,
    vm: HomeViewModel = hiltViewModel(),
) {
    val state by vm.state.collectAsStateWithLifecycle()
    LifecycleResumeEffect(Unit) {
        vm.refresh()
        onPauseOrDispose { }
    }
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.app_name)) },
                actions = {
                    IconButton(onClick = onTrash) {
                        androidx.compose.material3.BadgedBox(badge = { if (state.trashCount > 0) Badge { Text(state.trashCount.coerceAtMost(99).toString()) } }) {
                            Icon(Icons.Default.Delete, contentDescription = stringResource(R.string.nav_trash))
                        }
                    }
                    IconButton(onClick = onSettings) { Icon(Icons.Default.Settings, contentDescription = stringResource(R.string.nav_settings)) }
                },
            )
        },
    ) { padding ->
        LazyColumn(Modifier.padding(padding).fillMaxSize(), contentPadding = PaddingValues(bottom = 24.dp)) {
            item("search") {
                OutlinedCard(
                    onClick = onSearch,
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp).sizeIn(minHeight = 56.dp),
                    shape = RoundedCornerShape(28.dp),
                ) {
                    Row(Modifier.padding(horizontal = 16.dp, vertical = 14.dp), verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Default.Search, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
                        Spacer(Modifier.size(12.dp))
                        Text(stringResource(R.string.home_search_hint), color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodyLarge)
                    }
                }
            }
            if (state.access != StorageAccess.FULL && !state.bannerDismissed) {
                item("banner") { LimitedAccessBanner(onGrant = onGrantAccess, onDismiss = vm::dismissBanner) }
            }
            items(state.volumes, key = { "vol_" + it.id }) { vol ->
                ElevatedCard(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp).clickable { onBrowse(vol.path) },
                ) {
                    Column(Modifier.padding(16.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween, modifier = Modifier.fillMaxWidth()) {
                            Text(vol.label, style = MaterialTheme.typography.titleMedium)
                            Text(stringResource(R.string.home_storage_free, Formatters.size(vol.freeBytes)), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.primary)
                        }
                        Spacer(Modifier.height(10.dp))
                        StorageMeter(vol.usedBytes, vol.totalBytes)
                        Spacer(Modifier.height(6.dp))
                        Text(
                            stringResource(R.string.home_storage_used, Formatters.size(vol.usedBytes), Formatters.size(vol.totalBytes)),
                            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
            item("categories_header") { SectionHeader(stringResource(R.string.home_categories)) }
            item("categories") { CategoryGrid(state, onCategory) }
            item("fav_header") { SectionHeader(stringResource(R.string.home_favorites)) }
            if (state.favorites.isEmpty()) {
                item("fav_empty") {
                    Text(stringResource(R.string.home_no_favorites), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(horizontal = 16.dp))
                }
            } else {
                items(state.favorites, key = { "fav_" + it.path }) { fav ->
                    val entry = FileEntry(fav.path, fav.name, fav.isDirectory, 0, 0)
                    ListItem(
                        headlineContent = { Text(fav.name, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                        supportingContent = { Text(fav.path, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodySmall) },
                        leadingContent = { FileThumbnail(entry) },
                        trailingContent = { TextButton(onClick = { vm.removeFavorite(fav.path) }) { Text(stringResource(R.string.action_remove)) } },
                        modifier = Modifier.clickable { if (fav.isDirectory) onBrowse(fav.path) else onOpenFile(entry) },
                    )
                }
            }
            item("recent_header") { SectionHeader(stringResource(R.string.home_recent_folders)) }
            if (state.recentFolders.isEmpty()) {
                item("recent_empty") {
                    Text(stringResource(R.string.home_no_recent), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(horizontal = 16.dp))
                }
            } else {
                item("recent_row") {
                    LazyRow(contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        items(state.recentFolders, key = { it.path }) { r ->
                            AssistChip(
                                onClick = { onBrowse(r.path) },
                                label = { Text(r.name, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                                leadingIcon = { Icon(Icons.Outlined.Folder, contentDescription = null, modifier = Modifier.size(18.dp)) },
                            )
                        }
                    }
                }
            }
        }
    }
}

private data class CategoryTile(val category: HomeCategory, val label: Int, val icon: ImageVector, val fileCategory: FileCategory?)

@Composable
private fun CategoryGrid(state: HomeState, onCategory: (HomeCategory) -> Unit) {
    val tiles = listOf(
        CategoryTile(HomeCategory.RECENTS, R.string.cat_recents, Icons.Outlined.History, null),
        CategoryTile(HomeCategory.DOWNLOADS, R.string.cat_downloads, Icons.Outlined.Download, null),
        CategoryTile(HomeCategory.IMAGES, R.string.cat_images, Icons.Outlined.Image, FileCategory.IMAGE),
        CategoryTile(HomeCategory.VIDEOS, R.string.cat_videos, Icons.Outlined.VideoFile, FileCategory.VIDEO),
        CategoryTile(HomeCategory.AUDIO, R.string.cat_audio, Icons.Outlined.AudioFile, FileCategory.AUDIO),
        CategoryTile(HomeCategory.DOCUMENTS, R.string.cat_documents, Icons.Outlined.Description, FileCategory.DOCUMENT),
        CategoryTile(HomeCategory.ARCHIVES, R.string.cat_archives, Icons.Outlined.Archive, FileCategory.ARCHIVE),
        CategoryTile(HomeCategory.LARGE, R.string.cat_large, Icons.Outlined.Inventory2, null),
        CategoryTile(HomeCategory.BROWSE, R.string.cat_browse, Icons.Outlined.Folder, null),
    )
    Column(Modifier.padding(horizontal = 12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        tiles.chunked(3).forEach { row ->
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                row.forEach { tile ->
                    val usage = tile.fileCategory?.let { fc -> state.usage.firstOrNull { it.category == fc } }
                    Card(
                        onClick = { onCategory(tile.category) },
                        modifier = Modifier.weight(1f).sizeIn(minHeight = 96.dp),
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
                    ) {
                        Column(Modifier.padding(12.dp).fillMaxWidth()) {
                            Icon(tile.icon, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(28.dp))
                            Spacer(Modifier.height(8.dp))
                            Text(stringResource(tile.label), style = MaterialTheme.typography.labelLarge, maxLines = 2, overflow = TextOverflow.Ellipsis)
                            if (usage != null) {
                                Text(
                                    "${usage.count} · ${Formatters.size(usage.bytes)}",
                                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1, overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                    }
                }
                repeat(3 - row.size) { Spacer(Modifier.weight(1f)) }
            }
        }
        if (state.usage.isNotEmpty()) {
            Row(Modifier.padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Outlined.Star, contentDescription = null, modifier = Modifier.size(12.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                Spacer(Modifier.size(4.dp))
                Text(stringResource(R.string.label_estimated), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}
