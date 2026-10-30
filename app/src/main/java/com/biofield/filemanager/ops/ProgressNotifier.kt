package com.biofield.filemanager.ops

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.biofield.filemanager.MainActivity
import com.biofield.filemanager.R
import com.biofield.filemanager.data.db.OperationEntity
import com.biofield.filemanager.data.db.OperationType
import com.biofield.filemanager.domain.Formatters
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton

/** Builds and posts the foreground-service notification, throttled to one update per second. */
@Singleton
class ProgressNotifier @Inject constructor(@ApplicationContext private val context: Context) {

    private var lastPost = 0L

    fun ensureChannels() {
        val nm = context.getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(
            NotificationChannel(CHANNEL_OPS, context.getString(R.string.notif_channel_ops), NotificationManager.IMPORTANCE_LOW).apply {
                description = context.getString(R.string.notif_channel_ops_desc)
                setShowBadge(false)
            },
        )
        nm.createNotificationChannel(
            NotificationChannel(CHANNEL_RESULTS, context.getString(R.string.notif_channel_results), NotificationManager.IMPORTANCE_DEFAULT).apply {
                description = context.getString(R.string.notif_channel_results_desc)
            },
        )
    }

    fun buildProgress(op: OperationEntity?, cancelIntent: PendingIntent): Notification {
        val title = op?.let { titleFor(it.type) } ?: context.getString(R.string.notif_preparing)
        val builder = NotificationCompat.Builder(context, CHANNEL_OPS)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(title)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setSilent(true)
            .setContentIntent(openAppIntent())
            .setCategory(NotificationCompat.CATEGORY_PROGRESS)
            .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
            .addAction(0, context.getString(R.string.action_cancel), cancelIntent)
        if (op != null) {
            val text = buildString {
                if (op.currentItem.isNotEmpty()) append(op.currentItem).append(" · ")
                append(context.getString(R.string.notif_items_progress, op.doneItems + op.failedItems + op.skippedItems, op.totalItems))
                if (op.totalBytes > 0) append(" · ").append(Formatters.size(op.doneBytes)).append(" / ").append(Formatters.size(op.totalBytes))
            }
            builder.setContentText(text)
            if (op.totalBytes > 0) {
                builder.setProgress(100, Formatters.percent(op.doneBytes, op.totalBytes), false)
            } else if (op.totalItems > 0) {
                builder.setProgress(op.totalItems, op.doneItems + op.failedItems + op.skippedItems, false)
            } else {
                builder.setProgress(0, 0, true)
            }
        } else {
            builder.setProgress(0, 0, true)
        }
        return builder.build()
    }

    /** Posts at most once per second unless [force]. */
    fun postProgress(id: Int, notification: Notification, force: Boolean = false) {
        val now = System.currentTimeMillis()
        if (!force && now - lastPost < 1000) return
        lastPost = now
        notify(id, notification)
    }

    fun postResult(op: OperationEntity) {
        val title = titleFor(op.type)
        val text = summaryFor(op)
        val n = NotificationCompat.Builder(context, CHANNEL_RESULTS)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(title)
            .setContentText(text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setAutoCancel(true)
            .setContentIntent(openAppIntent())
            .build()
        notify(RESULT_ID_BASE + (op.id % 1000).toInt(), n)
    }

    fun postTimeout() {
        val n = NotificationCompat.Builder(context, CHANNEL_RESULTS)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(context.getString(R.string.notif_paused_title))
            .setContentText(context.getString(R.string.notif_paused_text))
            .setAutoCancel(true)
            .setContentIntent(openAppIntent())
            .build()
        notify(TIMEOUT_ID, n)
    }

    fun summaryFor(op: OperationEntity): String {
        val done = op.doneItems
        val total = op.totalItems
        return when {
            op.failedItems > 0 && op.message.isNotEmpty() ->
                context.getString(R.string.op_summary_partial_reason, done, total, op.failedItems, op.message)
            op.failedItems > 0 -> context.getString(R.string.op_summary_partial, done, total, op.failedItems)
            op.skippedItems > 0 -> context.getString(R.string.op_summary_skipped, done, total, op.skippedItems)
            op.message.isNotEmpty() -> op.message
            else -> context.getString(R.string.op_summary_done, done, total)
        }
    }

    fun titleFor(type: OperationType): String = context.getString(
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

    private fun notify(id: Int, n: Notification) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(context, android.Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            return
        }
        try {
            NotificationManagerCompat.from(context).notify(id, n)
        } catch (e: SecurityException) {
            // Notifications disabled by the user; progress is still visible in-app.
        }
    }

    private fun openAppIntent(): PendingIntent {
        val intent = Intent(context, MainActivity::class.java).apply {
            action = MainActivity.ACTION_SHOW_OPERATIONS
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP
        }
        return PendingIntent.getActivity(context, 1, intent, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
    }

    companion object {
        const val CHANNEL_OPS = "file_operations"
        const val CHANNEL_RESULTS = "operation_results"
        const val PROGRESS_ID = 1001
        const val TIMEOUT_ID = 1002
        const val RESULT_ID_BASE = 2000
    }
}
