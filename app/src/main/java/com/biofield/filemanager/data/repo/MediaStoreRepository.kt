package com.biofield.filemanager.data.repo

import android.content.ContentUris
import android.content.Context
import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import com.biofield.filemanager.domain.FileCategory
import com.biofield.filemanager.domain.FileEntry
import com.biofield.filemanager.domain.MimeTypes
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.File
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Bulk MediaStore queries for the category views. Works in MEDIA_ONLY mode too, because
 * MediaStore enforces the granular media permissions itself.
 */
@Singleton
class MediaStoreRepository @Inject constructor(@ApplicationContext private val context: Context) {

    private val filesUri: Uri
        get() = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            MediaStore.Files.getContentUri(MediaStore.VOLUME_EXTERNAL)
        } else {
            @Suppress("DEPRECATION")
            MediaStore.Files.getContentUri("external")
        }

    suspend fun byCategory(category: FileCategory, limit: Int = 2000): List<FileEntry> = withContext(Dispatchers.IO) {
        val (selection, args) = selectionFor(category) ?: return@withContext emptyList()
        query(selection, args, "${MediaStore.MediaColumns.DATE_MODIFIED} DESC", limit)
    }

    suspend fun recents(limit: Int = 200): List<FileEntry> = withContext(Dispatchers.IO) {
        val sel = "${MediaStore.Files.FileColumns.MEDIA_TYPE} != ${MediaStore.Files.FileColumns.MEDIA_TYPE_NONE} " +
            "OR ${MediaStore.MediaColumns.MIME_TYPE} IS NOT NULL"
        query(sel, emptyArray(), "${MediaStore.MediaColumns.DATE_MODIFIED} DESC", limit)
    }

    suspend fun largeFiles(minBytes: Long, limit: Int = 500): List<FileEntry> = withContext(Dispatchers.IO) {
        query("${MediaStore.MediaColumns.SIZE} >= ?", arrayOf(minBytes.toString()), "${MediaStore.MediaColumns.SIZE} DESC", limit)
    }

    /** Totals per category as MediaStore knows them. Labelled "estimated" in the UI. */
    suspend fun categoryTotals(): Map<FileCategory, Pair<Int, Long>> = withContext(Dispatchers.IO) {
        val result = HashMap<FileCategory, Pair<Int, Long>>()
        val projection = arrayOf(MediaStore.MediaColumns.SIZE, MediaStore.MediaColumns.MIME_TYPE, MediaStore.MediaColumns.DISPLAY_NAME)
        try {
            val cursor = context.contentResolver.query(filesUri, projection, null, null, null)
            if (cursor != null) try {
                val c = cursor
                val sizeIx = c.getColumnIndex(MediaStore.MediaColumns.SIZE)
                val mimeIx = c.getColumnIndex(MediaStore.MediaColumns.MIME_TYPE)
                val nameIx = c.getColumnIndex(MediaStore.MediaColumns.DISPLAY_NAME)
                while (c.moveToNext()) {
                    currentCoroutineContext().ensureActive()
                    val name = c.getString(nameIx) ?: continue
                    val mime = c.getString(mimeIx) ?: MimeTypes.fromName(name)
                    val size = c.getLong(sizeIx)
                    val cat = MimeTypes.category(name, mime)
                    val prev = result[cat] ?: (0 to 0L)
                    result[cat] = (prev.first + 1) to (prev.second + size)
                }
            } finally {
                cursor.close()
            }
        } catch (e: SecurityException) {
            // No media permission: return what we have (nothing).
        } catch (e: IllegalArgumentException) {
            // Some OEM providers reject the projection; treat as unavailable.
        }
        result
    }

    private fun selectionFor(category: FileCategory): Pair<String, Array<String>>? = when (category) {
        FileCategory.IMAGE -> "${MediaStore.Files.FileColumns.MEDIA_TYPE} = ?" to arrayOf(MediaStore.Files.FileColumns.MEDIA_TYPE_IMAGE.toString())
        FileCategory.VIDEO -> "${MediaStore.Files.FileColumns.MEDIA_TYPE} = ?" to arrayOf(MediaStore.Files.FileColumns.MEDIA_TYPE_VIDEO.toString())
        FileCategory.AUDIO -> "${MediaStore.Files.FileColumns.MEDIA_TYPE} = ?" to arrayOf(MediaStore.Files.FileColumns.MEDIA_TYPE_AUDIO.toString())
        FileCategory.DOCUMENT -> {
            val mimes = listOf(
                "application/pdf", "text/%", "application/msword", "application/vnd.%", "application/rtf",
                "application/epub+zip", "application/json",
            )
            mimes.joinToString(" OR ") { "${MediaStore.MediaColumns.MIME_TYPE} LIKE ?" } to mimes.toTypedArray()
        }
        FileCategory.ARCHIVE -> {
            val mimes = listOf(
                "application/zip", "application/x-7z-compressed", "application/vnd.rar", "application/x-rar-compressed",
                "application/x-tar", "application/gzip", "application/x-gzip", "application/x-bzip2", "application/x-xz",
                "application/java-archive",
            )
            mimes.joinToString(" OR ") { "${MediaStore.MediaColumns.MIME_TYPE} = ?" } to mimes.toTypedArray()
        }
        FileCategory.APK -> "${MediaStore.MediaColumns.MIME_TYPE} = ?" to arrayOf("application/vnd.android.package-archive")
        FileCategory.OTHER -> null
    }

    private fun query(selection: String, args: Array<String>, order: String, limit: Int): List<FileEntry> {
        val projection = arrayOf(
            MediaStore.MediaColumns._ID,
            MediaStore.MediaColumns.DATA,
            MediaStore.MediaColumns.DISPLAY_NAME,
            MediaStore.MediaColumns.SIZE,
            MediaStore.MediaColumns.DATE_MODIFIED,
            MediaStore.MediaColumns.MIME_TYPE,
        )
        val out = ArrayList<FileEntry>()
        try {
            val bundle = android.os.Bundle().apply {
                putString(android.content.ContentResolver.QUERY_ARG_SQL_SELECTION, selection)
                putStringArray(android.content.ContentResolver.QUERY_ARG_SQL_SELECTION_ARGS, args)
                putString(android.content.ContentResolver.QUERY_ARG_SQL_SORT_ORDER, order)
                putInt(android.content.ContentResolver.QUERY_ARG_LIMIT, limit)
            }
            val cursor = context.contentResolver.query(filesUri, projection, bundle, null)
            if (cursor != null) try {
                val c = cursor
                val dataIx = c.getColumnIndex(MediaStore.MediaColumns.DATA)
                val nameIx = c.getColumnIndex(MediaStore.MediaColumns.DISPLAY_NAME)
                val sizeIx = c.getColumnIndex(MediaStore.MediaColumns.SIZE)
                val dateIx = c.getColumnIndex(MediaStore.MediaColumns.DATE_MODIFIED)
                val mimeIx = c.getColumnIndex(MediaStore.MediaColumns.MIME_TYPE)
                // MediaStore can hold stale duplicate rows for one path; paths are LazyColumn keys downstream.
                val seen = HashSet<String>()
                while (c.moveToNext() && out.size < limit) {
                    val path = c.getString(dataIx) ?: continue
                    if (!seen.add(path)) continue
                    val name = c.getString(nameIx) ?: path.substringAfterLast('/')
                    val mime = c.getString(mimeIx) ?: MimeTypes.fromName(name)
                    if (mime == "vnd.android.document/directory") continue
                    out += FileEntry(
                        path = path,
                        name = name,
                        isDirectory = false,
                        size = c.getLong(sizeIx),
                        lastModified = c.getLong(dateIx) * 1000L,
                        mime = mime,
                    )
                }
            } finally {
                cursor.close()
            }
        } catch (e: SecurityException) {
            // Permission not granted; caller falls back to the index or shows an empty state.
        } catch (e: IllegalArgumentException) {
            // Unsupported query args on this device.
        }
        return out
    }

    /** Content URI for a file path if MediaStore knows it; used for sharing media without FileProvider. */
    suspend fun contentUriFor(path: String): Uri? = withContext(Dispatchers.IO) {
        try {
            val c = context.contentResolver.query(
                filesUri, arrayOf(MediaStore.MediaColumns._ID),
                "${MediaStore.MediaColumns.DATA} = ?", arrayOf(path), null,
            ) ?: return@withContext null
            try {
                if (c.moveToFirst()) ContentUris.withAppendedId(filesUri, c.getLong(0)) else null
            } finally {
                c.close()
            }
        } catch (e: Exception) {
            null
        }
    }

    /** Tells MediaStore about files we created/removed so galleries stay in sync. */
    fun scan(paths: List<String>) {
        if (paths.isEmpty()) return
        runCatching {
            android.media.MediaScannerConnection.scanFile(context, paths.toTypedArray(), null, null)
        }
    }

    fun scanTree(root: File) {
        runCatching {
            val paths = ArrayList<String>()
            root.walkTopDown().maxDepth(3).filter { it.isFile }.take(500).forEach { paths += it.absolutePath }
            if (paths.isNotEmpty()) scan(paths)
        }
    }
}
