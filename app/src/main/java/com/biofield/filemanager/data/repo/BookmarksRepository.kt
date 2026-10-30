package com.biofield.filemanager.data.repo

import com.biofield.filemanager.data.db.FavoriteDao
import com.biofield.filemanager.data.db.FavoriteEntity
import com.biofield.filemanager.data.db.RecentDao
import com.biofield.filemanager.data.db.RecentEntity
import kotlinx.coroutines.flow.Flow
import javax.inject.Inject
import javax.inject.Singleton

/** Favourites and recently opened folders/files. */
@Singleton
class BookmarksRepository @Inject constructor(
    private val favoriteDao: FavoriteDao,
    private val recentDao: RecentDao,
) {
    val favorites: Flow<List<FavoriteEntity>> = favoriteDao.observeAll()
    fun recentFolders(limit: Int = 8): Flow<List<RecentEntity>> = recentDao.observeFolders(limit)
    fun recentFiles(limit: Int = 50): Flow<List<RecentEntity>> = recentDao.observeFiles(limit)
    fun isFavorite(path: String): Flow<Boolean> = favoriteDao.isFavorite(path)

    suspend fun toggleFavorite(path: String, name: String, isDirectory: Boolean, currentlyFavorite: Boolean) {
        if (currentlyFavorite) favoriteDao.delete(path) else favoriteDao.upsert(FavoriteEntity(path, name, isDirectory))
    }

    suspend fun removeFavorite(path: String) = favoriteDao.delete(path)

    suspend fun recordOpened(path: String, name: String, isDirectory: Boolean) {
        recentDao.upsert(RecentEntity(path, name, isDirectory))
        recentDao.prune()
    }

    suspend fun onPathRemoved(path: String) {
        recentDao.deletePathAndChildren(path, "$path/%")
        favoriteDao.delete(path)
    }

    suspend fun onPathRenamed(oldPath: String, newPath: String, newName: String) {
        favoriteDao.rename(oldPath, newPath, newName)
        recentDao.deletePathAndChildren(oldPath, "$oldPath/%")
    }

    suspend fun clearRecents() = recentDao.clear()
}
