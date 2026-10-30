package com.biofield.filemanager.di

import android.content.Context
import androidx.room.Room
import com.biofield.filemanager.data.db.FavoriteDao
import com.biofield.filemanager.data.db.FilesDatabase
import com.biofield.filemanager.data.db.HashCacheDao
import com.biofield.filemanager.data.db.IndexedFileDao
import com.biofield.filemanager.data.db.OperationDao
import com.biofield.filemanager.data.db.RecentDao
import com.biofield.filemanager.data.db.TrashDao
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import javax.inject.Qualifier
import javax.inject.Singleton

@Qualifier
@Retention(AnnotationRetention.BINARY)
annotation class ApplicationScope

@Module
@InstallIn(SingletonComponent::class)
object AppModule {
    @Provides
    @Singleton
    fun database(@ApplicationContext ctx: Context): FilesDatabase =
        Room.databaseBuilder(ctx, FilesDatabase::class.java, "filedeck.db")
            .fallbackToDestructiveMigration(dropAllTables = true)
            .build()

    @Provides fun indexedFileDao(db: FilesDatabase): IndexedFileDao = db.indexedFileDao()
    @Provides fun operationDao(db: FilesDatabase): OperationDao = db.operationDao()
    @Provides fun trashDao(db: FilesDatabase): TrashDao = db.trashDao()
    @Provides fun favoriteDao(db: FilesDatabase): FavoriteDao = db.favoriteDao()
    @Provides fun recentDao(db: FilesDatabase): RecentDao = db.recentDao()
    @Provides fun hashCacheDao(db: FilesDatabase): HashCacheDao = db.hashCacheDao()

    @Provides
    @Singleton
    @ApplicationScope
    fun applicationScope(): CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
}
