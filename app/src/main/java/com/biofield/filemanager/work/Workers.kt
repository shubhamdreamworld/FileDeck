package com.biofield.filemanager.work

import android.content.Context
import androidx.hilt.work.HiltWorker
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.Data
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkInfo
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import com.biofield.filemanager.data.prefs.UserPrefsRepository
import com.biofield.filemanager.data.repo.CleanRepository
import com.biofield.filemanager.data.repo.IndexRepository
import com.biofield.filemanager.data.repo.TrashRepository
import dagger.assisted.Assisted
import dagger.assisted.AssistedInject
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import java.util.concurrent.TimeUnit
import javax.inject.Inject
import javax.inject.Singleton

/** Purges Trash items older than the configured retention. Periodic, battery-not-low. */
@HiltWorker
class TrashPurgeWorker @AssistedInject constructor(
    @Assisted context: Context,
    @Assisted params: WorkerParameters,
    private val trash: TrashRepository,
    private val prefs: UserPrefsRepository,
) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        val days = prefs.current().trashRetentionDays
        val cutoff = System.currentTimeMillis() - days * 86_400_000L
        trash.reconcile()
        trash.olderThan(cutoff).forEach { trash.deleteForever(it) }
        return Result.success()
    }
}

/** Rebuilds the filename index. Periodic (battery-not-low) and also on demand. */
@HiltWorker
class IndexWalkWorker @AssistedInject constructor(
    @Assisted context: Context,
    @Assisted params: WorkerParameters,
    private val index: IndexRepository,
) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result = try {
        val n = index.rebuild { count -> setProgress(workDataOf(KEY_COUNT to count)) }
        Result.success(workDataOf(KEY_COUNT to n))
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        if (runAttemptCount < 2) Result.retry() else Result.failure()
    }

    companion object {
        const val KEY_COUNT = "count"
    }
}

/** User-initiated duplicate scan; cancellable; never deletes anything. */
@HiltWorker
class DuplicateScanWorker @AssistedInject constructor(
    @Assisted context: Context,
    @Assisted params: WorkerParameters,
    private val clean: CleanRepository,
) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result = try {
        val minSize = inputData.getLong(KEY_MIN_SIZE, 1)
        val groups = clean.scanDuplicates(minSize) { done, total ->
            setProgress(workDataOf(KEY_DONE to done, KEY_TOTAL to total))
        }
        Result.success(workDataOf(KEY_GROUPS to groups))
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        Result.failure(workDataOf(KEY_ERROR to (e.message ?: "error")))
    }

    companion object {
        const val KEY_MIN_SIZE = "min_size"
        const val KEY_DONE = "done"
        const val KEY_TOTAL = "total"
        const val KEY_GROUPS = "groups"
        const val KEY_ERROR = "error"
    }
}

@Singleton
class WorkScheduler @Inject constructor(private val workManager: WorkManager) {

    fun schedulePeriodic() {
        val constraints = Constraints.Builder().setRequiresBatteryNotLow(true).build()
        workManager.enqueueUniquePeriodicWork(
            TRASH_PURGE, ExistingPeriodicWorkPolicy.KEEP,
            PeriodicWorkRequestBuilder<TrashPurgeWorker>(24, TimeUnit.HOURS).setConstraints(constraints).build(),
        )
        workManager.enqueueUniquePeriodicWork(
            INDEX_PERIODIC, ExistingPeriodicWorkPolicy.KEEP,
            PeriodicWorkRequestBuilder<IndexWalkWorker>(12, TimeUnit.HOURS).setConstraints(constraints).build(),
        )
    }

    fun indexNow() {
        workManager.enqueueUniqueWork(
            INDEX_NOW, ExistingWorkPolicy.KEEP,
            OneTimeWorkRequestBuilder<IndexWalkWorker>().build(),
        )
    }

    fun indexNowInfo(): Flow<List<WorkInfo>> = workManager.getWorkInfosForUniqueWorkFlow(INDEX_NOW)

    fun startDuplicateScan(minSize: Long) {
        workManager.enqueueUniqueWork(
            DUP_SCAN, ExistingWorkPolicy.REPLACE,
            OneTimeWorkRequestBuilder<DuplicateScanWorker>()
                .setInputData(Data.Builder().putLong(DuplicateScanWorker.KEY_MIN_SIZE, minSize).build())
                .setConstraints(Constraints.Builder().setRequiresBatteryNotLow(true).build())
                .build(),
        )
    }

    fun cancelDuplicateScan() = workManager.cancelUniqueWork(DUP_SCAN)

    fun duplicateScanInfo(): Flow<List<WorkInfo>> = workManager.getWorkInfosForUniqueWorkFlow(DUP_SCAN)

    fun purgeTrashNow() {
        workManager.enqueueUniqueWork(TRASH_PURGE_NOW, ExistingWorkPolicy.KEEP, OneTimeWorkRequestBuilder<TrashPurgeWorker>().build())
    }

    companion object {
        const val TRASH_PURGE = "trash_purge"
        const val TRASH_PURGE_NOW = "trash_purge_now"
        const val INDEX_PERIODIC = "index_periodic"
        const val INDEX_NOW = "index_now"
        const val DUP_SCAN = "duplicate_scan"
    }
}
