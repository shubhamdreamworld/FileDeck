package com.biofield.filemanager.data.db

import androidx.room.Database
import androidx.room.RoomDatabase
import androidx.room.TypeConverter
import androidx.room.TypeConverters

class Converters {
    @TypeConverter fun opTypeToString(v: OperationType): String = v.name
    @TypeConverter fun stringToOpType(v: String): OperationType = runCatching { OperationType.valueOf(v) }.getOrDefault(OperationType.COPY)
    @TypeConverter fun opStateToString(v: OperationState): String = v.name
    @TypeConverter fun stringToOpState(v: String): OperationState = runCatching { OperationState.valueOf(v) }.getOrDefault(OperationState.FAILED)
    @TypeConverter fun itemStateToString(v: ItemState): String = v.name
    @TypeConverter fun stringToItemState(v: String): ItemState = runCatching { ItemState.valueOf(v) }.getOrDefault(ItemState.FAILED)
    @TypeConverter fun policyToString(v: ConflictPolicy): String = v.name
    @TypeConverter fun stringToPolicy(v: String): ConflictPolicy = runCatching { ConflictPolicy.valueOf(v) }.getOrDefault(ConflictPolicy.ASK)
}

@Database(
    entities = [
        IndexedFileEntity::class, IndexedFileFts::class,
        OperationEntity::class, OperationItemEntity::class,
        TrashEntity::class, FavoriteEntity::class, RecentEntity::class,
        HashCacheEntity::class, DuplicateEntryEntity::class,
    ],
    version = 1,
    exportSchema = true,
)
@TypeConverters(Converters::class)
abstract class FilesDatabase : RoomDatabase() {
    abstract fun indexedFileDao(): IndexedFileDao
    abstract fun operationDao(): OperationDao
    abstract fun trashDao(): TrashDao
    abstract fun favoriteDao(): FavoriteDao
    abstract fun recentDao(): RecentDao
    abstract fun hashCacheDao(): HashCacheDao
}
