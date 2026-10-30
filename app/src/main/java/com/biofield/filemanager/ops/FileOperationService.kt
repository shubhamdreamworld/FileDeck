package com.biofield.filemanager.ops

import android.app.PendingIntent
import android.app.Service
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import androidx.core.app.ServiceCompat
import com.biofield.filemanager.data.db.OperationDao
import com.biofield.filemanager.data.db.OperationState
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import javax.inject.Inject

/**
 * dataSync foreground service that drains the operation queue. Started directly from user actions
 * (not via WorkManager). Handles Android 15 `onTimeout` by checkpointing and stopping.
 */
@AndroidEntryPoint
class FileOperationService : Service() {

    @Inject lateinit var dao: OperationDao
    @Inject lateinit var runner: OperationRunner
    @Inject lateinit var notifier: ProgressNotifier

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var drainJob: Job? = null
    private var currentOpId: Long = -1
    private var currentJob: Job? = null
    private var inForeground = false

    override fun onCreate() {
        super.onCreate()
        notifier.ensureChannels()
        startInForeground()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (!inForeground) {
            // startForeground was refused (background-start restriction or Android 15 time budget).
            // Stop now so the system does not raise ForegroundServiceDidNotStartInTimeException; the
            // journal stays PENDING and MainViewModel resumes it on the next launch.
            stopSelf()
            return START_NOT_STICKY
        }
        if (intent?.action == ACTION_CANCEL) {
            val id = intent.getLongExtra(EXTRA_OP_ID, -1)
            cancel(id)
            return START_NOT_STICKY
        }
        if (drainJob?.isActive != true) drainJob = scope.launch { drain() }
        return START_NOT_STICKY
    }

    private fun startInForeground() {
        val notification = notifier.buildProgress(null, cancelIntent(-1))
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                ServiceCompat.startForeground(this, ProgressNotifier.PROGRESS_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
            } else {
                startForeground(ProgressNotifier.PROGRESS_ID, notification)
            }
            inForeground = true
        } catch (e: Exception) {
            // ForegroundServiceStartNotAllowedException or time-limit exhaustion; handled in onStartCommand.
            inForeground = false
        }
    }

    private suspend fun drain() {
        try {
            while (scope.isActive) {
                val next = dao.pendingOrRunning().firstOrNull { it.state == OperationState.PENDING || it.state == OperationState.RUNNING }
                if (next == null) break
                // Operations waiting on a conflict answer have policy ASK and were already attempted.
                if (next.state == OperationState.PENDING && runner.conflict.value?.opId == next.id) break
                currentOpId = next.id
                val job = scope.launch {
                    try {
                        val result = runner.run(next) { op ->
                            notifier.postProgress(ProgressNotifier.PROGRESS_ID, notifier.buildProgress(op, cancelIntent(op.id)))
                        }
                        if (result.state != OperationState.PENDING && result.state != OperationState.CANCELLED) {
                            notifier.postResult(result)
                        }
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        // A journal/database failure outside the per-item handlers must not crash the service.
                        runCatching { dao.setState(next.id, OperationState.FAILED, System.currentTimeMillis(), e.message ?: "") }
                    }
                }
                currentJob = job
                job.join()
                currentOpId = -1
                currentJob = null
                if (runner.conflict.value != null) break
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            // Database unavailable: stop; the journal is re-read on the next launch.
        }
        stopSelf()
    }

    private fun cancel(opId: Long) {
        scope.launch {
            // A cancelled operation must not keep its conflict dialog alive (answering it would resurrect it).
            val pendingConflict = runner.conflict.value
            if (pendingConflict != null && (opId < 0 || pendingConflict.opId == opId)) runner.clearConflict()
            if (opId < 0 || opId == currentOpId) {
                currentJob?.cancel()
                currentJob?.join()
                if (opId >= 0) dao.setState(opId, OperationState.CANCELLED, System.currentTimeMillis())
                else dao.cancelAllActive(System.currentTimeMillis())
            } else {
                dao.setState(opId, OperationState.CANCELLED, System.currentTimeMillis())
            }
            if (currentJob == null && drainJob?.isActive != true) stopSelf()
        }
    }

    override fun onTimeout(startId: Int, fgsType: Int) {
        // Android 15: dataSync budget exhausted. Checkpoint (journal is already persisted per item),
        // mark the running operation and stop within the allowed window.
        scope.launch {
            currentJob?.cancel()
            currentJob?.join()
            if (currentOpId >= 0) dao.setState(currentOpId, OperationState.TIME_LIMIT, System.currentTimeMillis())
            notifier.postTimeout()
            stopSelf()
        }
    }

    override fun onDestroy() {
        scope.cancel()
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    private fun cancelIntent(opId: Long): PendingIntent {
        val intent = Intent(this, FileOperationService::class.java).apply {
            action = ACTION_CANCEL
            putExtra(EXTRA_OP_ID, opId)
        }
        return PendingIntent.getService(this, (opId % Int.MAX_VALUE).toInt() + 10, intent, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
    }

    companion object {
        const val ACTION_CANCEL = "com.biofield.filemanager.action.CANCEL"
        const val EXTRA_OP_ID = "op_id"
    }
}
