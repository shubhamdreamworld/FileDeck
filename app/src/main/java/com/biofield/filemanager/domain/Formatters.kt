package com.biofield.filemanager.domain

import java.text.DateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

object Formatters {
    private val units = arrayOf("B", "KB", "MB", "GB", "TB")

    /** Human size using 1000-based units (1 KB = 1000 B), matching Android's Formatter. */
    fun size(bytes: Long, locale: Locale = Locale.getDefault()): String {
        if (bytes < 0) return "—"
        if (bytes < 1000) return "$bytes B"
        var value = bytes.toDouble()
        var idx = 0
        while (value >= 1000 && idx < units.size - 1) {
            value /= 1000.0
            idx++
        }
        val pattern = when {
            value >= 100 -> "%.0f"
            value >= 10 -> "%.1f"
            else -> "%.2f"
        }
        return String.format(locale, "$pattern %s", value, units[idx])
    }

    fun date(epochMillis: Long, locale: Locale = Locale.getDefault()): String {
        if (epochMillis <= 0) return "—"
        val df = DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT, locale)
        return df.format(Date(epochMillis))
    }

    fun dateOnly(epochMillis: Long, locale: Locale = Locale.getDefault()): String {
        if (epochMillis <= 0) return "—"
        return DateFormat.getDateInstance(DateFormat.MEDIUM, locale).format(Date(epochMillis))
    }

    enum class DayBucket { TODAY, YESTERDAY, THIS_WEEK, EARLIER }

    fun bucket(epochMillis: Long, now: Long = System.currentTimeMillis()): DayBucket {
        val c = Calendar.getInstance().apply { timeInMillis = now }
        c.set(Calendar.HOUR_OF_DAY, 0)
        c.set(Calendar.MINUTE, 0)
        c.set(Calendar.SECOND, 0)
        c.set(Calendar.MILLISECOND, 0)
        val startToday = c.timeInMillis
        val startYesterday = startToday - DAY_MS
        val startWeek = startToday - 6 * DAY_MS
        return when {
            epochMillis >= startToday -> DayBucket.TODAY
            epochMillis >= startYesterday -> DayBucket.YESTERDAY
            epochMillis >= startWeek -> DayBucket.THIS_WEEK
            else -> DayBucket.EARLIER
        }
    }

    fun percent(part: Long, total: Long): Int =
        if (total <= 0) 0 else ((part.toDouble() / total.toDouble()) * 100).toInt().coerceIn(0, 100)

    fun duration(seconds: Long): String {
        if (seconds < 0) return "—"
        val h = seconds / 3600
        val m = (seconds % 3600) / 60
        val s = seconds % 60
        return if (h > 0) {
            String.format(Locale.US, "%d:%02d:%02d", h, m, s)
        } else {
            String.format(Locale.US, "%d:%02d", m, s)
        }
    }

    const val DAY_MS = 86_400_000L
}
