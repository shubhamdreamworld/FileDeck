package com.biofield.filemanager.ui.storage

import androidx.lifecycle.viewModelScope
import androidx.work.WorkInfo
import com.biofield.filemanager.data.repo.CategoryUsage
import com.biofield.filemanager.data.repo.CleanRepository
import com.biofield.filemanager.data.repo.IndexRepository
import com.biofield.filemanager.data.repo.StorageRepository
import com.biofield.filemanager.data.repo.StorageVolumeInfo
import com.biofield.filemanager.data.repo.TrashRepository
import com.biofield.filemanager.domain.DuplicateGroup
import com.biofield.filemanager.domain.FileEntry
import com.biofield.filemanager.ui.common.FileActions
import com.biofield.filemanager.ui.common.FileListViewModel
import com.biofield.filemanager.ui.common.UiEvent
import com.biofield.filemanager.work.DuplicateScanWorker
import com.biofield.filemanager.work.IndexWalkWorker
import com.biofield.filemanager.work.WorkScheduler
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.io.File
import javax.inject.Inject

enum class ScanPhase { IDLE, RUNNING, DONE, FAILED, CANCELLED }

data class StorageState(
    val volumes: List<StorageVolumeInfo> = emptyList(),
    val usage: List<CategoryUsage> = emptyList(),
    val largeThresholdMb: Int = 100,
    val largeFiles: List<FileEntry> = emptyList(),
    val emptyFolders: List<FileEntry> = emptyList(),
    val duplicates: List<DuplicateGroup> = emptyList(),
    val scanPhase: ScanPhase = ScanPhase.IDLE,
    val scanDone: Int = 0,
    val scanTotal: Int = 0,
    val scanError: String = "",
    val indexCount: Int = 0,
    val indexBuilding: Boolean = false,
    val indexProgress: Int = 0,
    val trashCount: Int = 0,
    val trashBytes: Long = 0,
    val trashRetentionDays: Int = 30,
    val loadingLists: Boolean = false,
    val minDupSizeMb: Int = 1,
)

@HiltViewModel
class StorageViewModel @Inject constructor(
    actions: FileActions,
    private val storage: StorageRepository,
    private val clean: CleanRepository,
    private val index: IndexRepository,
    private val work: WorkScheduler,
    trash: TrashRepository,
) : FileListViewModel(actions) {

    private val local = MutableStateFlow(StorageState())

    val state: StateFlow<StorageState> = combine(
        local,
        clean.duplicates,
        work.duplicateScanInfo(),
        work.indexNowInfo().combine(index.count) { a, b -> a to b },
        trash.count.combine(trash.totalSize) { a, b -> a to b },
    ) { s, dups, scan, (idxInfo, idxCount), (tCount, tBytes) ->
        val info = scan.firstOrNull()
        val phase = when (info?.state) {
            WorkInfo.State.RUNNING, WorkInfo.State.ENQUEUED -> ScanPhase.RUNNING
            WorkInfo.State.SUCCEEDED -> ScanPhase.DONE
            WorkInfo.State.FAILED -> ScanPhase.FAILED
            WorkInfo.State.CANCELLED -> ScanPhase.CANCELLED
            else -> ScanPhase.IDLE
        }
        val idx = idxInfo.firstOrNull()
        val liveDups = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
            dups.filter { g -> g.paths.all { File(it).exists() } }.filter { it.paths.size >= 2 }
        }
        s.copy(
            duplicates = liveDups,
            scanPhase = phase,
            scanDone = info?.progress?.getInt(DuplicateScanWorker.KEY_DONE, 0) ?: 0,
            scanTotal = info?.progress?.getInt(DuplicateScanWorker.KEY_TOTAL, 0) ?: 0,
            scanError = info?.outputData?.getString(DuplicateScanWorker.KEY_ERROR) ?: "",
            indexCount = idxCount,
            indexBuilding = idx?.state == WorkInfo.State.RUNNING || idx?.state == WorkInfo.State.ENQUEUED,
            indexProgress = idx?.progress?.getInt(IndexWalkWorker.KEY_COUNT, 0) ?: 0,
            trashCount = tCount, trashBytes = tBytes,
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), StorageState())

    init { refresh() }

    override fun visibleEntries(): List<FileEntry> = local.value.largeFiles + local.value.emptyFolders + local.value.duplicates.flatMap { g -> g.paths.map { FileEntry(it, it.substringAfterLast('/'), false, g.size, 0) } }

    fun refresh() {
        viewModelScope.launch {
            val prefs = actions.prefs.current()
            local.update { it.copy(largeThresholdMb = prefs.largeFileThresholdMb, trashRetentionDays = prefs.trashRetentionDays) }
            local.update { it.copy(volumes = storage.volumes()) }
            local.update { it.copy(usage = runCatching { clean.categoryUsage() }.getOrDefault(emptyList())) }
        }
    }

    fun loadLargeFiles() {
        viewModelScope.launch {
            local.update { it.copy(loadingLists = true) }
            val mb = actions.prefs.current().largeFileThresholdMb
            val list = runCatching { clean.largeFiles(mb * 1_000_000L) }.getOrDefault(emptyList())
            local.update { it.copy(largeFiles = list, largeThresholdMb = mb, loadingLists = false) }
        }
    }

    fun setLargeThreshold(mb: Int) {
        viewModelScope.launch {
            actions.prefs.setLargeFileThresholdMb(mb)
            loadLargeFiles()
        }
    }

    fun loadEmptyFolders() {
        viewModelScope.launch {
            local.update { it.copy(loadingLists = true) }
            val list = runCatching { clean.emptyFolders() }.getOrDefault(emptyList())
            local.update { it.copy(emptyFolders = list, loadingLists = false) }
        }
    }

    fun setMinDupSize(mb: Int) = local.update { it.copy(minDupSizeMb = mb.coerceIn(0, 1024)) }

    fun startDuplicateScan() = work.startDuplicateScan(local.value.minDupSizeMb * 1_000_000L)

    fun cancelDuplicateScan() = work.cancelDuplicateScan()

    fun buildIndex() {
        work.indexNow()
        emit(UiEvent.Message(actions.str(com.biofield.filemanager.R.string.snack_index_started)))
    }

    /** Trash every copy in the group except [keep]. User-initiated; never automatic. */
    fun keepOnly(group: DuplicateGroup, keep: String) {
        val others = group.paths.filter { it != keep }
        viewModelScope.launch {
            emit(actions.trash(others))
            others.forEach { clean.forgetDuplicate(it) }
            clean.forgetDuplicate(keep)
        }
    }

    fun totalIndexedBytes(): Long = local.value.usage.sumOf { it.bytes }

    fun afterOperation() {
        loadLargeFiles()
        loadEmptyFolders()
    }
}
