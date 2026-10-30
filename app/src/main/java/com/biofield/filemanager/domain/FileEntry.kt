package com.biofield.filemanager.domain

/** Immutable model of a listed file or folder. [path] is the stable key. */
data class FileEntry(
    val path: String,
    val name: String,
    val isDirectory: Boolean,
    val size: Long,
    val lastModified: Long,
    val isHidden: Boolean = name.startsWith("."),
    val mime: String = if (isDirectory) DIRECTORY_MIME else MimeTypes.fromName(name),
) {
    val category: FileCategory get() = if (isDirectory) FileCategory.OTHER else MimeTypes.category(name, mime)
    val extension: String get() = MimeTypes.extensionOf(name)
    val parentPath: String get() = path.substringBeforeLast('/', "")

    companion object {
        const val DIRECTORY_MIME = "inode/directory"
    }
}
