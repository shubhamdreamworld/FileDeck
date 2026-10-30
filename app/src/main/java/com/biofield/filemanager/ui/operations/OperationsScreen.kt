package com.biofield.filemanager.ui.operations

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Pending
import androidx.compose.material3.Card
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.navigation.NavController
import com.biofield.filemanager.R
import com.biofield.filemanager.data.db.ItemState
import com.biofield.filemanager.data.db.OperationEntity
import com.biofield.filemanager.data.db.OperationItemEntity
import com.biofield.filemanager.data.db.OperationState
import com.biofield.filemanager.data.db.OperationType
import com.biofield.filemanager.domain.Formatters
import com.biofield.filemanager.ops.LiveProgress
import com.biofield.filemanager.ops.OperationRepository
import com.biofield.filemanager.ops.OperationRunner
import com.biofield.filemanager.ui.components.BackIconButton
import com.biofield.filemanager.ui.components.EmptyState
import com.biofield.filemanager.ui.components.SectionHeader
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

@HiltViewModel
class OperationsViewModel @Inject constructor(
    private val ops: OperationRepository,
    runner: OperationRunner,
) : ViewModel() {
    val all: StateFlow<List<OperationEntity>> = ops.all.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())
    val live: StateFlow<LiveProgress?> = runner.live

    init { viewModelScope.launch { ops.pruneHistory() } }

    fun items(opId: Long): Flow<List<OperationItemEntity>> = ops.observeItems(opId)
    fun cancel(id: Long) = ops.cancel(id)
    fun retry(id: Long) { viewModelScope.launch { ops.retryFailed(id) } }
    fun dismiss(id: Long) { viewModelScope.launch { ops.dismiss(id) } }
    fun resume() = ops.startService()
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun OperationsScreen(navController: NavController, vm: OperationsViewModel = hiltViewModel()) {
    val all by vm.all.collectAsStateWithLifecycle()
    val live by vm.live.collectAsStateWithLifecycle()
    val active = all.filter { it.state == OperationState.PENDING || it.state == OperationState.RUNNING || it.state == OperationState.TIME_LIMIT }
    val history = all - active.toSet()
    Scaffold(
        topBar = { TopAppBar(title = { Text(stringResource(R.string.ops_title)) }, navigationIcon = { BackIconButton { navController.popBackStack() } }) },
    ) { padding ->
        if (all.isEmpty()) {
            EmptyState(stringResource(R.string.ops_empty_title), stringResource(R.string.ops_empty_body), icon = Icons.Outlined.Pending, modifier = Modifier.padding(padding))
        } else {
            LazyColumn(Modifier.padding(padding).fillMaxSize(), contentPadding = PaddingValues(bottom = 24.dp)) {
                if (active.isNotEmpty()) {
                    item("h_active") { SectionHeader(stringResource(R.string.ops_active)) }
                    items(active, key = { it.id }) { op -> OperationCard(op, live?.takeIf { it.opId == op.id }, vm) }
                }
                if (history.isNotEmpty()) {
                    item("h_hist") { SectionHeader(stringResource(R.string.ops_history)) }
                    items(history, key = { it.id }) { op -> OperationCard(op, null, vm) }
                }
            }
        }
    }
}

@Composable
private fun OperationCard(op: OperationEntity, live: LiveProgress?, vm: OperationsViewModel) {
    var expanded by remember { mutableStateOf(false) }
    val doneBytes = live?.doneBytes ?: op.doneBytes
    val totalBytes = live?.totalBytes ?: op.totalBytes
    val pct = Formatters.percent(doneBytes, totalBytes)
    val running = op.state == OperationState.RUNNING || op.state == OperationState.PENDING
    Card(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp)) {
        Column(Modifier.padding(16.dp)) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text(titleFor(op.type), style = MaterialTheme.typography.titleSmall)
                Text(stateLabel(op), style = MaterialTheme.typography.labelMedium, color = stateColor(op))
            }
            if (op.destination.isNotEmpty() && op.type != OperationType.COMPRESS) {
                Text(stringResource(R.string.ops_destination, op.destination), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            Spacer(Modifier.height(8.dp))
            if (running) {
                val current = live?.currentItem ?: op.currentItem
                if (current.isNotEmpty()) Text(current, style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Spacer(Modifier.height(6.dp))
                val desc = stringResource(R.string.cd_progress, pct)
                if (totalBytes > 0) {
                    LinearProgressIndicator(progress = { pct / 100f }, modifier = Modifier.fillMaxWidth().semantics { contentDescription = desc })
                } else {
                    LinearProgressIndicator(Modifier.fillMaxWidth().semantics { contentDescription = desc })
                }
                Spacer(Modifier.height(6.dp))
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text(stringResource(R.string.ops_items, (live?.doneItems ?: (op.doneItems + op.failedItems + op.skippedItems)), op.totalItems), style = MaterialTheme.typography.bodySmall)
                    if (totalBytes > 0) {
                        val speed = live?.bytesPerSecond ?: 0
                        val eta = if (speed > 0) (totalBytes - doneBytes) / speed else -1
                        Text(
                            "${Formatters.size(doneBytes)} / ${Formatters.size(totalBytes)}" +
                                (if (speed > 0) " · ${stringResource(R.string.ops_speed, Formatters.size(speed))}" else "") +
                                (if (eta >= 0) " · ${stringResource(R.string.ops_eta, Formatters.duration(eta))}" else ""),
                            style = MaterialTheme.typography.bodySmall,
                        )
                    }
                }
            } else {
                Text(summary(op), style = MaterialTheme.typography.bodyMedium)
            }
            Spacer(Modifier.height(8.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                when {
                    running -> TextButton(onClick = { vm.cancel(op.id) }) { Text(stringResource(R.string.action_cancel)) }
                    op.state == OperationState.TIME_LIMIT -> TextButton(onClick = { vm.retry(op.id) }) { Text(stringResource(R.string.action_retry)) }
                    else -> {
                        if (op.failedItems > 0) TextButton(onClick = { vm.retry(op.id) }) { Text(stringResource(R.string.action_retry)) }
                        if (op.failedItems > 0 || op.skippedItems > 0) TextButton(onClick = { expanded = !expanded }) { Text(stringResource(R.string.ops_failed_items)) }
                        TextButton(onClick = { vm.dismiss(op.id) }) { Text(stringResource(R.string.action_dismiss)) }
                    }
                }
            }
            if (expanded) {
                val items by vm.items(op.id).collectAsStateWithLifecycle(initialValue = emptyList())
                items.filter { it.state == ItemState.FAILED || it.state == ItemState.SKIPPED }.forEach { item ->
                    Column(Modifier.padding(vertical = 4.dp)) {
                        Text(item.source.substringAfter("::").substringAfterLast('/'), style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(
                            if (item.state == ItemState.SKIPPED) stringResource(R.string.conflict_skip) else item.failureReason,
                            style = MaterialTheme.typography.bodySmall, color = if (item.state == ItemState.FAILED) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
        }
    }
}

@Composable
fun titleFor(type: OperationType): String = stringResource(
    when (type) {
        OperationType.COPY -> R.string.op_copying
        OperationType.MOVE -> R.string.op_moving
        OperationType.DELETE -> R.string.op_deleting
        OperationType.TRASH -> R.string.op_trashing
        OperationType.RESTORE -> R.string.op_restoring
        OperationType.EXTRACT -> R.string.op_extracting
        OperationType.COMPRESS -> R.string.op_compressing
        OperationType.EMPTY_TRASH -> R.string.op_emptying_trash
    },
)

@Composable
private fun stateLabel(op: OperationEntity): String = when (op.state) {
    OperationState.PENDING -> if (op.conflictPolicy == com.biofield.filemanager.data.db.ConflictPolicy.ASK && op.doneItems + op.failedItems > 0) stringResource(R.string.ops_conflict_waiting) else stringResource(R.string.ops_state_pending)
    OperationState.RUNNING -> stringResource(R.string.ops_state_running)
    OperationState.DONE -> stringResource(R.string.ops_state_done)
    OperationState.PARTIAL -> stringResource(R.string.ops_state_partial)
    OperationState.FAILED -> stringResource(R.string.ops_state_failed)
    OperationState.CANCELLED -> stringResource(R.string.ops_state_cancelled)
    OperationState.TIME_LIMIT -> stringResource(R.string.ops_state_time_limit)
}

@Composable
private fun stateColor(op: OperationEntity) = when (op.state) {
    OperationState.FAILED, OperationState.PARTIAL -> MaterialTheme.colorScheme.error
    OperationState.DONE -> MaterialTheme.colorScheme.primary
    else -> MaterialTheme.colorScheme.onSurfaceVariant
}

@Composable
private fun summary(op: OperationEntity): String = when {
    op.failedItems > 0 && op.message.isNotEmpty() -> stringResource(R.string.op_summary_partial_reason, op.doneItems, op.totalItems, op.failedItems, op.message)
    op.failedItems > 0 -> stringResource(R.string.op_summary_partial, op.doneItems, op.totalItems, op.failedItems)
    op.skippedItems > 0 -> stringResource(R.string.op_summary_skipped, op.doneItems, op.totalItems, op.skippedItems)
    op.message.isNotEmpty() -> op.message
    else -> stringResource(R.string.op_summary_done, op.doneItems, op.totalItems)
}
