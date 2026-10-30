package com.biofield.filemanager.ui.search

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.outlined.SearchOff
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.navigation.NavController
import com.biofield.filemanager.R
import com.biofield.filemanager.data.repo.DateFilter
import com.biofield.filemanager.data.repo.IndexRepository
import com.biofield.filemanager.data.repo.SearchFilters
import com.biofield.filemanager.data.repo.SearchRepository
import com.biofield.filemanager.data.repo.SizeFilter
import com.biofield.filemanager.domain.FileCategory
import com.biofield.filemanager.domain.FileEntry
import com.biofield.filemanager.domain.Formatters
import com.biofield.filemanager.ui.common.FileActions
import com.biofield.filemanager.ui.common.FileDialogsHost
import com.biofield.filemanager.ui.common.FileListViewModel
import com.biofield.filemanager.ui.common.HandleUiEvents
import com.biofield.filemanager.ui.common.SelectionBottomBar
import com.biofield.filemanager.ui.common.SelectionTopBar
import com.biofield.filemanager.ui.components.EmptyState
import com.biofield.filemanager.ui.components.FileRow
import com.biofield.filemanager.ui.components.label
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject

data class SearchState(
    val query: String = "",
    val filters: SearchFilters = SearchFilters(),
    val results: List<FileEntry> = emptyList(),
    val searching: Boolean = false,
    val indexEmpty: Boolean = false,
    val trashRetentionDays: Int = 30,
)

@OptIn(FlowPreview::class)
@HiltViewModel
class SearchViewModel @Inject constructor(
    actions: FileActions,
    private val search: SearchRepository,
    private val index: IndexRepository,
) : FileListViewModel(actions) {

    private val _state = MutableStateFlow(SearchState())
    val state: StateFlow<SearchState> = _state
    private var job: Job? = null

    init {
        viewModelScope.launch {
            _state.update { it.copy(indexEmpty = index.isEmpty(), trashRetentionDays = actions.prefs.current().trashRetentionDays) }
        }
        viewModelScope.launch {
            _state.combine(index.count) { s, c -> s.query to (s.filters to c) }
                .distinctUntilChanged()
                .debounce(120)
                .collect { (q, pair) ->
                    val (f, count) = pair
                    _state.update { it.copy(indexEmpty = count == 0) }
                    run(q, f)
                }
        }
    }

    override fun visibleEntries(): List<FileEntry> = _state.value.results

    // Mark as searching immediately so the debounce window never shows a misleading "No matches".
    fun setQuery(q: String) = _state.update { it.copy(query = q, searching = q.isNotBlank()) }
    fun setCategory(c: FileCategory?) = _state.update { it.copy(filters = it.filters.copy(category = c)) }
    fun setSize(s: SizeFilter) = _state.update { it.copy(filters = it.filters.copy(size = s)) }
    fun setDate(d: DateFilter) = _state.update { it.copy(filters = it.filters.copy(date = d)) }
    fun clearFilters() = _state.update { it.copy(filters = SearchFilters()) }

    private fun run(q: String, f: SearchFilters) {
        job?.cancel()
        clearSelection()
        if (q.isBlank()) {
            _state.update { it.copy(results = emptyList(), searching = false) }
            return
        }
        _state.update { it.copy(searching = true) }
        job = viewModelScope.launch {
            search.search(q, f)
                .catch { _state.update { s -> s.copy(searching = false) } }
                .collect { list -> _state.update { it.copy(results = list) } }
            _state.update { it.copy(searching = false) }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SearchScreen(navController: NavController, vm: SearchViewModel = hiltViewModel()) {
    val state by vm.state.collectAsStateWithLifecycle()
    val selection by vm.selection.collectAsStateWithLifecycle()
    val snackbar = remember { SnackbarHostState() }
    HandleUiEvents(vm.events, navController, snackbar)
    BackHandler(enabled = selection.isNotEmpty()) { vm.clearSelection() }
    val selected = selection.toList()

    Scaffold(
        topBar = {
            if (selection.isNotEmpty()) {
                SelectionTopBar(selection.size, vm::clearSelection, vm::selectAll, vm::invertSelection)
            } else {
                TopAppBar(title = { Text(stringResource(R.string.nav_search)) })
            }
        },
        bottomBar = {
            if (selection.isNotEmpty()) {
                SelectionBottomBar(
                    paths = selected,
                    onShare = { vm.share(selected) }, onCopy = { vm.copy(selected) }, onCut = { vm.cut(selected) },
                    onMoveTo = { vm.requestTransfer(selected, true) }, onDelete = { vm.requestTrash(selected) },
                    onDeleteForever = { vm.requestDeleteForever(selected) }, onCompress = { vm.requestCompress(selected) }, showCompress = false,
                )
            }
        },
        snackbarHost = { SnackbarHost(snackbar) },
    ) { padding ->
        Column(Modifier.padding(padding).fillMaxSize()) {
            OutlinedTextField(
                value = state.query,
                onValueChange = vm::setQuery,
                placeholder = { Text(stringResource(R.string.search_hint)) },
                leadingIcon = { Icon(Icons.Default.Search, contentDescription = null) },
                trailingIcon = {
                    if (state.query.isNotEmpty()) {
                        IconButton(onClick = { vm.setQuery("") }) { Icon(Icons.Default.Close, contentDescription = stringResource(R.string.search_clear)) }
                    }
                },
                singleLine = true,
                keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(imeAction = ImeAction.Search),
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
            )
            FilterRow(state, vm)
            if (state.searching) LinearProgressIndicator(Modifier.fillMaxWidth())
            if (state.indexEmpty && state.query.isNotBlank()) {
                Text(
                    stringResource(R.string.search_indexing), style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
                )
            }
            when {
                state.query.isBlank() -> EmptyState(stringResource(R.string.nav_search), stringResource(R.string.search_empty_prompt), icon = Icons.Default.Search)
                !state.searching && state.results.isEmpty() -> EmptyState(
                    stringResource(R.string.search_no_results_title), stringResource(R.string.search_no_results_body, state.query), icon = Icons.Outlined.SearchOff,
                )
                else -> LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 24.dp)) {
                    item("count") {
                        Text(
                            stringResource(R.string.search_results_count, state.results.size), style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
                        )
                    }
                    items(state.results, key = { it.path }) { e ->
                        FileRow(
                            entry = e, selected = e.path in selection, selectionMode = selection.isNotEmpty(),
                            onClick = { if (selection.isEmpty()) vm.open(e) else vm.toggleSelect(e.path) },
                            onLongClick = { if (selection.isEmpty()) vm.enterSelection(e.path) else vm.toggleSelect(e.path) },
                            onMore = { vm.showContextMenu(e) },
                            supporting = (if (e.isDirectory) "" else Formatters.size(e.size) + " · ") + e.parentPath,
                        )
                    }
                }
            }
        }
    }
    FileDialogsHost(vm, state.trashRetentionDays, startPathForPicker = android.os.Environment.getExternalStorageDirectory().absolutePath)
}

@Composable
private fun FilterRow(state: SearchState, vm: SearchViewModel) {
    LazyRow(contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        item("type") {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf(FileCategory.IMAGE, FileCategory.VIDEO, FileCategory.AUDIO, FileCategory.DOCUMENT, FileCategory.ARCHIVE).forEach { c ->
                    FilterChip(selected = state.filters.category == c, onClick = { vm.setCategory(if (state.filters.category == c) null else c) }, label = { Text(c.label(), maxLines = 1, overflow = TextOverflow.Ellipsis) })
                }
            }
        }
        item("size") {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf(SizeFilter.SMALL to R.string.filter_size_small, SizeFilter.MEDIUM to R.string.filter_size_medium, SizeFilter.LARGE to R.string.filter_size_large).forEach { (sf, label) ->
                    FilterChip(selected = state.filters.size == sf, onClick = { vm.setSize(if (state.filters.size == sf) SizeFilter.ANY else sf) }, label = { Text(stringResource(label)) })
                }
            }
        }
        item("date") {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf(DateFilter.TODAY to R.string.filter_date_today, DateFilter.WEEK to R.string.filter_date_week, DateFilter.MONTH to R.string.filter_date_month, DateFilter.YEAR to R.string.filter_date_year).forEach { (df, label) ->
                    FilterChip(selected = state.filters.date == df, onClick = { vm.setDate(if (state.filters.date == df) DateFilter.ANY else df) }, label = { Text(stringResource(label)) })
                }
            }
        }
    }
}
