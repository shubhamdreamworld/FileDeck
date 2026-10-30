package com.biofield.filemanager.ui.settings

import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.navigation.NavController
import com.biofield.filemanager.BuildConfig
import com.biofield.filemanager.R
import com.biofield.filemanager.data.db.HashCacheDao
import com.biofield.filemanager.data.prefs.ThemeMode
import com.biofield.filemanager.data.prefs.UserPrefs
import com.biofield.filemanager.data.prefs.UserPrefsRepository
import com.biofield.filemanager.data.prefs.ViewMode
import com.biofield.filemanager.data.repo.BookmarksRepository
import com.biofield.filemanager.data.repo.IndexRepository
import com.biofield.filemanager.data.repo.PermissionRepository
import com.biofield.filemanager.data.repo.StorageAccess
import com.biofield.filemanager.ui.components.BackIconButton
import com.biofield.filemanager.ui.components.SectionHeader
import com.biofield.filemanager.work.WorkScheduler
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

@HiltViewModel
class SettingsViewModel @Inject constructor(
    private val prefs: UserPrefsRepository,
    private val index: IndexRepository,
    private val hashDao: HashCacheDao,
    private val bookmarks: BookmarksRepository,
    private val work: WorkScheduler,
    val permissions: PermissionRepository,
) : ViewModel() {
    val prefsState: StateFlow<UserPrefs> = prefs.prefs.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), UserPrefs())
    private val _messages = Channel<Int>(Channel.BUFFERED)
    val messages = _messages.receiveAsFlow()

    fun setTheme(m: ThemeMode) = launch { prefs.setThemeMode(m) }
    fun setDynamic(v: Boolean) = launch { prefs.setDynamicColor(v) }
    fun setView(v: ViewMode) = launch { prefs.setViewMode(v) }
    fun setHidden(v: Boolean) = launch { prefs.setShowHidden(v) }
    fun setFoldersFirst(v: Boolean) = launch { prefs.setFoldersFirst(v) }
    fun setRetention(days: Int) = launch { prefs.setTrashRetentionDays(days) }
    fun setLargeThreshold(mb: Int) = launch { prefs.setLargeFileThresholdMb(mb) }
    fun clearIndex() = launch {
        index.clear()
        hashDao.clear()
        hashDao.clearDuplicates()
        _messages.send(R.string.settings_index_cleared)
    }
    fun rebuildIndex() = launch {
        work.indexNow()
        _messages.send(R.string.snack_index_started)
    }
    fun clearRecents() = launch { bookmarks.clearRecents() }

    private fun launch(block: suspend () -> Unit) { viewModelScope.launch { block() } }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(navController: NavController, vm: SettingsViewModel = hiltViewModel()) {
    val p by vm.prefsState.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val snackbar = remember { SnackbarHostState() }
    val resources = LocalResources.current
    LaunchedEffect(Unit) { vm.messages.collect { snackbar.showSnackbar(resources.getString(it)) } }
    val access by vm.permissions.access.collectAsStateWithLifecycle()
    androidx.lifecycle.compose.LifecycleResumeEffect(Unit) {
        vm.permissions.refresh()
        onPauseOrDispose { }
    }
    Scaffold(
        topBar = { TopAppBar(title = { Text(stringResource(R.string.settings_title)) }, navigationIcon = { BackIconButton { navController.popBackStack() } }) },
        snackbarHost = { SnackbarHost(snackbar) },
    ) { padding ->
        Column(Modifier.padding(padding).fillMaxSize().verticalScroll(rememberScrollState())) {
            SectionHeader(stringResource(R.string.settings_appearance))
            Text(stringResource(R.string.settings_theme), style = MaterialTheme.typography.bodyLarge, modifier = Modifier.padding(horizontal = 16.dp))
            SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp)) {
                val options = listOf(ThemeMode.SYSTEM to R.string.settings_theme_system, ThemeMode.LIGHT to R.string.settings_theme_light, ThemeMode.DARK to R.string.settings_theme_dark)
                options.forEachIndexed { i, (mode, label) ->
                    SegmentedButton(selected = p.themeMode == mode, onClick = { vm.setTheme(mode) }, shape = SegmentedButtonDefaults.itemShape(i, options.size)) { Text(stringResource(label)) }
                }
            }
            SwitchRow(stringResource(R.string.settings_dynamic_color), stringResource(R.string.settings_dynamic_color_desc), p.dynamicColor, vm::setDynamic)
            HorizontalDivider()
            SectionHeader(stringResource(R.string.settings_browsing))
            Text(stringResource(R.string.settings_default_view), style = MaterialTheme.typography.bodyLarge, modifier = Modifier.padding(horizontal = 16.dp))
            SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp)) {
                val options = listOf(ViewMode.LIST to R.string.view_list, ViewMode.GRID to R.string.view_grid)
                options.forEachIndexed { i, (mode, label) ->
                    SegmentedButton(selected = p.viewMode == mode, onClick = { vm.setView(mode) }, shape = SegmentedButtonDefaults.itemShape(i, options.size)) { Text(stringResource(label)) }
                }
            }
            SwitchRow(stringResource(R.string.settings_show_hidden), null, p.showHidden, vm::setHidden)
            SwitchRow(stringResource(R.string.settings_folders_first), null, p.foldersFirst, vm::setFoldersFirst)
            HorizontalDivider()
            SectionHeader(stringResource(R.string.settings_trash))
            Text(stringResource(R.string.settings_trash_retention), style = MaterialTheme.typography.bodyLarge, modifier = Modifier.padding(horizontal = 16.dp))
            ChipRow(listOf(7, 14, 30, 60, 90), p.trashRetentionDays, { stringResource(R.string.settings_days, it) }, vm::setRetention)
            HorizontalDivider()
            SectionHeader(stringResource(R.string.settings_storage))
            Text(stringResource(R.string.settings_large_threshold), style = MaterialTheme.typography.bodyLarge, modifier = Modifier.padding(horizontal = 16.dp))
            ChipRow(listOf(50, 100, 250, 500, 1000), p.largeFileThresholdMb, { stringResource(R.string.settings_mb, it) }, vm::setLargeThreshold)
            ListItem(
                headlineContent = { Text(stringResource(R.string.settings_rebuild_index)) },
                modifier = Modifier.clickable { vm.rebuildIndex() },
            )
            ListItem(
                headlineContent = { Text(stringResource(R.string.settings_clear_index)) },
                supportingContent = { Text(stringResource(R.string.settings_clear_index_desc)) },
                modifier = Modifier.clickable { vm.clearIndex() },
            )
            ListItem(headlineContent = { Text(stringResource(R.string.settings_clear_recents)) }, modifier = Modifier.clickable { vm.clearRecents() })
            HorizontalDivider()
            SectionHeader(stringResource(R.string.settings_permissions))
            ListItem(
                headlineContent = {
                    Text(
                        stringResource(
                            when (access) {
                                StorageAccess.FULL -> R.string.settings_permissions_full
                                StorageAccess.MEDIA_ONLY -> R.string.settings_permissions_media
                                StorageAccess.NONE -> R.string.settings_permissions_none
                            },
                        ),
                    )
                },
                supportingContent = { Text(stringResource(R.string.settings_permissions_manage)) },
                modifier = Modifier.clickable { vm.permissions.launchAccessSettings(context) },
            )
            HorizontalDivider()
            SectionHeader(stringResource(R.string.settings_about))
            ListItem(headlineContent = { Text(stringResource(R.string.app_name)) }, supportingContent = { Text(stringResource(R.string.settings_version, BuildConfig.VERSION_NAME)) })
            ListItem(headlineContent = { Text(stringResource(R.string.settings_privacy_title)) }, supportingContent = { Text(stringResource(R.string.settings_privacy_body)) })
            ListItem(headlineContent = { Text(stringResource(R.string.settings_licenses)) }, supportingContent = { Text(stringResource(R.string.settings_licenses_body)) })
        }
    }
}

@Composable
private fun SwitchRow(title: String, subtitle: String?, checked: Boolean, onChange: (Boolean) -> Unit) {
    // One toggleable node (row + switch) so TalkBack announces a single switch instead of two targets.
    ListItem(
        headlineContent = { Text(title) },
        supportingContent = subtitle?.let { { Text(it) } },
        trailingContent = { Switch(checked = checked, onCheckedChange = null) },
        modifier = Modifier.toggleable(value = checked, role = Role.Switch, onValueChange = onChange),
    )
}

@Composable
private fun ChipRow(values: List<Int>, selected: Int, label: @Composable (Int) -> String, onPick: (Int) -> Unit) {
    Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp).horizontalScroll(rememberScrollState()), horizontalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(8.dp)) {
        values.forEach { v ->
            androidx.compose.material3.FilterChip(selected = selected == v, onClick = { onPick(v) }, label = { Text(label(v)) })
        }
    }
}
