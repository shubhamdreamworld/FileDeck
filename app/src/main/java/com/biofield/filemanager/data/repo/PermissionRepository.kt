package com.biofield.filemanager.data.repo

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Environment
import android.provider.Settings
import androidx.core.content.ContextCompat
import androidx.core.net.toUri
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import javax.inject.Inject
import javax.inject.Singleton

enum class StorageAccess {
    /** MANAGE_EXTERNAL_STORAGE (30+) or legacy READ/WRITE (26-29) granted: full shared storage. */
    FULL,
    /** Only media permissions: category views work, free browsing does not. */
    MEDIA_ONLY,
    /** Nothing granted: app-private storage only. */
    NONE,
}

@Singleton
class PermissionRepository @Inject constructor(@ApplicationContext private val context: Context) {

    private val _access = MutableStateFlow(compute())
    val access: StateFlow<StorageAccess> = _access

    fun refresh(): StorageAccess = compute().also { _access.value = it }

    private fun compute(): StorageAccess = when {
        hasFullAccess() -> StorageAccess.FULL
        hasAnyMediaAccess() -> StorageAccess.MEDIA_ONLY
        else -> StorageAccess.NONE
    }

    fun hasFullAccess(): Boolean =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            Environment.isExternalStorageManager()
        } else {
            granted(Manifest.permission.READ_EXTERNAL_STORAGE) && granted(Manifest.permission.WRITE_EXTERNAL_STORAGE)
        }

    fun hasAnyMediaAccess(): Boolean =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            granted(Manifest.permission.READ_MEDIA_IMAGES) || granted(Manifest.permission.READ_MEDIA_VIDEO) ||
                granted(Manifest.permission.READ_MEDIA_AUDIO) ||
                (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE &&
                    granted(Manifest.permission.READ_MEDIA_VISUAL_USER_SELECTED))
        } else {
            granted(Manifest.permission.READ_EXTERNAL_STORAGE)
        }

    fun hasNotificationPermission(): Boolean =
        Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU || granted(Manifest.permission.POST_NOTIFICATIONS)

    private fun granted(p: String) = ContextCompat.checkSelfPermission(context, p) == PackageManager.PERMISSION_GRANTED

    /** Runtime permissions to request with the system dialog for the current API level. */
    fun runtimePermissionsToRequest(): Array<String> = when {
        // 34+: include the partial-access permission so the system dialog offers "Select photos and videos".
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE -> arrayOf(
            Manifest.permission.READ_MEDIA_IMAGES,
            Manifest.permission.READ_MEDIA_VIDEO,
            Manifest.permission.READ_MEDIA_AUDIO,
            Manifest.permission.READ_MEDIA_VISUAL_USER_SELECTED,
        )
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU -> arrayOf(
            Manifest.permission.READ_MEDIA_IMAGES,
            Manifest.permission.READ_MEDIA_VIDEO,
            Manifest.permission.READ_MEDIA_AUDIO,
        )
        // 30-32: MEDIA_ONLY mode needs READ_EXTERNAL_STORAGE (declared with maxSdkVersion=32); without
        // offering it there was no way to reach the limited mode when All files access is declined.
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.R -> arrayOf(Manifest.permission.READ_EXTERNAL_STORAGE)
        else -> arrayOf(Manifest.permission.READ_EXTERNAL_STORAGE, Manifest.permission.WRITE_EXTERNAL_STORAGE)
    }

    /** Intent that opens the All files access settings page (API 30+), or null below that. */
    fun allFilesAccessIntent(): Intent? {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) return null
        return Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION, "package:${context.packageName}".toUri())
    }

    /** Opens the best available settings page for granting storage access. */
    fun launchAccessSettings(from: Context) {
        val candidates = buildList {
            allFilesAccessIntent()?.let { add(it) }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) add(Intent(Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION))
            add(appSettingsIntent())
        }
        for (intent in candidates) {
            try {
                if (from !is android.app.Activity) intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                from.startActivity(intent)
                return
            } catch (e: Exception) {
                // try next
            }
        }
    }

    fun appSettingsIntent(): Intent =
        Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, "package:${context.packageName}".toUri())
}
