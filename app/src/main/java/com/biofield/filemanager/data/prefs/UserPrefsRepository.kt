package com.biofield.filemanager.data.prefs

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.core.handlers.ReplaceFileCorruptionHandler
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.biofield.filemanager.domain.SortOrder
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import javax.inject.Inject
import javax.inject.Singleton

// A corrupt preferences file must not crash-loop the app at the splash screen: fall back to defaults.
private val Context.dataStore: DataStore<Preferences> by preferencesDataStore(
    name = "user_prefs",
    corruptionHandler = ReplaceFileCorruptionHandler { emptyPreferences() },
)

enum class ThemeMode { SYSTEM, LIGHT, DARK }
enum class ViewMode { LIST, GRID }

data class UserPrefs(
    val onboardingDone: Boolean = false,
    val themeMode: ThemeMode = ThemeMode.SYSTEM,
    val dynamicColor: Boolean = true,
    val viewMode: ViewMode = ViewMode.LIST,
    val showHidden: Boolean = false,
    val foldersFirst: Boolean = true,
    val sortOrder: SortOrder = SortOrder(),
    val trashRetentionDays: Int = 30,
    val largeFileThresholdMb: Int = 100,
    val lastBrowsePath: String = "",
    val indexBuiltAt: Long = 0,
    val notificationAsked: Boolean = false,
)

@Singleton
class UserPrefsRepository @Inject constructor(@ApplicationContext private val context: Context) {

    private object Keys {
        val onboardingDone = booleanPreferencesKey("onboarding_done")
        val themeMode = stringPreferencesKey("theme_mode")
        val dynamicColor = booleanPreferencesKey("dynamic_color")
        val viewMode = stringPreferencesKey("view_mode")
        val showHidden = booleanPreferencesKey("show_hidden")
        val foldersFirst = booleanPreferencesKey("folders_first")
        val sortOrder = stringPreferencesKey("sort_order")
        val trashRetentionDays = intPreferencesKey("trash_retention_days")
        val largeFileThresholdMb = intPreferencesKey("large_file_threshold_mb")
        val lastBrowsePath = stringPreferencesKey("last_browse_path")
        val indexBuiltAt = longPreferencesKey("index_built_at")
        val notificationAsked = booleanPreferencesKey("notification_asked")
    }

    val prefs: Flow<UserPrefs> = context.dataStore.data.map { p ->
        UserPrefs(
            onboardingDone = p[Keys.onboardingDone] ?: false,
            themeMode = p[Keys.themeMode]?.let { runCatching { ThemeMode.valueOf(it) }.getOrNull() } ?: ThemeMode.SYSTEM,
            dynamicColor = p[Keys.dynamicColor] ?: true,
            viewMode = p[Keys.viewMode]?.let { runCatching { ViewMode.valueOf(it) }.getOrNull() } ?: ViewMode.LIST,
            showHidden = p[Keys.showHidden] ?: false,
            foldersFirst = p[Keys.foldersFirst] ?: true,
            sortOrder = SortOrder.parse(p[Keys.sortOrder]),
            trashRetentionDays = p[Keys.trashRetentionDays] ?: 30,
            largeFileThresholdMb = p[Keys.largeFileThresholdMb] ?: 100,
            lastBrowsePath = p[Keys.lastBrowsePath] ?: "",
            indexBuiltAt = p[Keys.indexBuiltAt] ?: 0L,
            notificationAsked = p[Keys.notificationAsked] ?: false,
        )
    }

    suspend fun current(): UserPrefs = prefs.first()

    suspend fun setOnboardingDone(v: Boolean) = context.dataStore.edit { it[Keys.onboardingDone] = v }
    suspend fun setThemeMode(v: ThemeMode) = context.dataStore.edit { it[Keys.themeMode] = v.name }
    suspend fun setDynamicColor(v: Boolean) = context.dataStore.edit { it[Keys.dynamicColor] = v }
    suspend fun setViewMode(v: ViewMode) = context.dataStore.edit { it[Keys.viewMode] = v.name }
    suspend fun setShowHidden(v: Boolean) = context.dataStore.edit { it[Keys.showHidden] = v }
    suspend fun setFoldersFirst(v: Boolean) = context.dataStore.edit { it[Keys.foldersFirst] = v }
    suspend fun setSortOrder(v: SortOrder) = context.dataStore.edit { it[Keys.sortOrder] = v.serialize() }
    suspend fun setTrashRetentionDays(v: Int) = context.dataStore.edit { it[Keys.trashRetentionDays] = v.coerceIn(1, 365) }
    suspend fun setLargeFileThresholdMb(v: Int) = context.dataStore.edit { it[Keys.largeFileThresholdMb] = v.coerceIn(1, 100_000) }
    suspend fun setLastBrowsePath(v: String) = context.dataStore.edit { it[Keys.lastBrowsePath] = v }
    suspend fun setIndexBuiltAt(v: Long) = context.dataStore.edit { it[Keys.indexBuiltAt] = v }
    suspend fun setNotificationAsked(v: Boolean) = context.dataStore.edit { it[Keys.notificationAsked] = v }
}
