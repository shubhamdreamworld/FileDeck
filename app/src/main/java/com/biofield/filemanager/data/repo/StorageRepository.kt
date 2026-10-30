package com.biofield.filemanager.data.repo

import android.content.Context
import android.os.Build
import android.os.Environment
import android.os.StatFs
import android.os.storage.StorageManager
import androidx.core.content.ContextCompat
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import javax.inject.Inject
import javax.inject.Singleton

data class StorageVolumeInfo(
    val id: String,
    val label: String,
    val path: String,
    val isPrimary: Boolean,
    val isRemovable: Boolean,
    val totalBytes: Long,
    val freeBytes: Long,
) {
    val usedBytes: Long get() = (totalBytes - freeBytes).coerceAtLeast(0)
}

@Singleton
class StorageRepository @Inject constructor(@ApplicationContext private val context: Context) {

    val primaryRoot: String get() = Environment.getExternalStorageDirectory().absolutePath

    val downloadsPath: String
        get() = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS).absolutePath

    val appPrivateRoot: String get() = context.filesDir.absolutePath

    /** Trash lives inside app-private storage so it survives scoped-storage rules on every API level. */
    val trashRoot: File get() = File(context.filesDir, "trash").apply { mkdirs() }

    suspend fun volumes(): List<StorageVolumeInfo> = withContext(Dispatchers.IO) {
        val result = ArrayList<StorageVolumeInfo>()
        val primary = Environment.getExternalStorageDirectory()
        result += volumeFor("primary", "Internal storage", primary, isPrimary = true, isRemovable = false)
        // Secondary (SD card) volumes: derive their roots from the app-specific dirs on each volume.
        val sm = ContextCompat.getSystemService(context, StorageManager::class.java)
        val seen = HashSet<String>()
        seen += primary.absolutePath
        ContextCompat.getExternalFilesDirs(context, null).filterNotNull().forEach { appDir ->
            val root = appDir.absolutePath.substringBefore("/Android/")
            if (root in seen || root.isBlank()) return@forEach
            seen += root
            val rootFile = File(root)
            if (!rootFile.exists()) return@forEach
            val removable = runCatching { Environment.isExternalStorageRemovable(appDir) }.getOrDefault(true)
            val label = sm?.let { runCatching { it.getStorageVolume(appDir)?.getDescription(context) }.getOrNull() } ?: "SD card"
            result += volumeFor(root.hashCode().toString(), label, rootFile, isPrimary = false, isRemovable = removable)
        }
        result
    }

    private fun volumeFor(id: String, label: String, root: File, isPrimary: Boolean, isRemovable: Boolean): StorageVolumeInfo {
        val stats = runCatching { StatFs(root.absolutePath) }.getOrNull()
        return StorageVolumeInfo(
            id = id,
            label = label,
            path = root.absolutePath,
            isPrimary = isPrimary,
            isRemovable = isRemovable,
            totalBytes = stats?.totalBytes ?: 0,
            freeBytes = stats?.availableBytes ?: 0,
        )
    }

    suspend fun freeBytesAt(path: String): Long = withContext(Dispatchers.IO) {
        var f = File(path)
        while (!f.exists() && f.parentFile != null) f = f.parentFile!!
        runCatching { StatFs(f.absolutePath).availableBytes }.getOrDefault(0L)
    }

    /** Human label for a volume root, e.g. "Internal storage", or null if [path] is not a root. */
    suspend fun labelForRoot(path: String): String? = volumes().firstOrNull { it.path == path }?.label
}
