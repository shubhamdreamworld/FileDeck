package com.biofield.filemanager.ui.home

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.biofield.filemanager.data.db.FavoriteEntity
import com.biofield.filemanager.data.db.RecentEntity
import com.biofield.filemanager.data.repo.BookmarksRepository
import com.biofield.filemanager.data.repo.CategoryUsage
import com.biofield.filemanager.data.repo.CleanRepository
import com.biofield.filemanager.data.repo.PermissionRepository
import com.biofield.filemanager.data.repo.StorageAccess
import com.biofield.filemanager.data.repo.StorageRepository
import com.biofield.filemanager.data.repo.StorageVolumeInfo
import com.biofield.filemanager.data.repo.TrashRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

data class HomeState(
    val volumes: List<StorageVolumeInfo> = emptyList(),
    val usage: List<CategoryUsage> = emptyList(),
    val favorites: List<FavoriteEntity> = emptyList(),
    val recentFolders: List<RecentEntity> = emptyList(),
    val access: StorageAccess = StorageAccess.FULL,
    val bannerDismissed: Boolean = false,
    val trashCount: Int = 0,
    val downloadsPath: String = "",
    val primaryRoot: String = "",
)

@HiltViewModel
class HomeViewModel @Inject constructor(
    private val storage: StorageRepository,
    private val clean: CleanRepository,
    private val bookmarks: BookmarksRepository,
    private val permissions: PermissionRepository,
    trash: TrashRepository,
) : ViewModel() {

    private val volumes = MutableStateFlow<List<StorageVolumeInfo>>(emptyList())
    private val usage = MutableStateFlow<List<CategoryUsage>>(emptyList())
    private val bannerDismissed = MutableStateFlow(false)

    val state: StateFlow<HomeState> = combine(
        volumes, usage, bookmarks.favorites, bookmarks.recentFolders(), permissions.access,
    ) { v, u, f, r, a -> HomeState(v, u, f, r, a) }
        .combine(bannerDismissed) { s, d -> s.copy(bannerDismissed = d) }
        .combine(trash.count) { s, c -> s.copy(trashCount = c, downloadsPath = storage.downloadsPath, primaryRoot = storage.primaryRoot) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), HomeState())

    init { refresh() }

    fun refresh() {
        permissions.refresh()
        viewModelScope.launch { volumes.value = storage.volumes() }
        viewModelScope.launch { usage.value = runCatching { clean.categoryUsage() }.getOrDefault(emptyList()) }
    }

    fun dismissBanner() { bannerDismissed.value = true }

    fun removeFavorite(path: String) { viewModelScope.launch { bookmarks.removeFavorite(path) } }
}
