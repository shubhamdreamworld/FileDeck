package com.biofield.filemanager.domain

import java.util.Locale

enum class FileCategory { IMAGE, VIDEO, AUDIO, DOCUMENT, ARCHIVE, APK, OTHER }

object MimeTypes {
    private val map: Map<String, String> = mapOf(
        "jpg" to "image/jpeg", "jpeg" to "image/jpeg", "png" to "image/png", "gif" to "image/gif",
        "webp" to "image/webp", "bmp" to "image/bmp", "heic" to "image/heic", "heif" to "image/heif",
        "svg" to "image/svg+xml", "avif" to "image/avif", "tif" to "image/tiff", "tiff" to "image/tiff",
        "mp4" to "video/mp4", "mkv" to "video/x-matroska", "webm" to "video/webm", "3gp" to "video/3gpp",
        "mov" to "video/quicktime", "avi" to "video/x-msvideo", "ts" to "video/mp2t", "m4v" to "video/x-m4v",
        "mp3" to "audio/mpeg", "aac" to "audio/aac", "m4a" to "audio/mp4", "ogg" to "audio/ogg",
        "opus" to "audio/opus", "flac" to "audio/flac", "wav" to "audio/x-wav", "amr" to "audio/amr",
        "mid" to "audio/midi", "wma" to "audio/x-ms-wma",
        "pdf" to "application/pdf", "doc" to "application/msword",
        "docx" to "application/vnd.openxmlformats-officedocument.wordprocessingml.document",
        "xls" to "application/vnd.ms-excel",
        "xlsx" to "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet",
        "ppt" to "application/vnd.ms-powerpoint",
        "pptx" to "application/vnd.openxmlformats-officedocument.presentationml.presentation",
        "odt" to "application/vnd.oasis.opendocument.text",
        "ods" to "application/vnd.oasis.opendocument.spreadsheet",
        "txt" to "text/plain", "md" to "text/markdown", "csv" to "text/csv", "json" to "application/json",
        "xml" to "text/xml", "html" to "text/html", "htm" to "text/html", "log" to "text/plain",
        "kt" to "text/x-kotlin", "java" to "text/x-java", "py" to "text/x-python", "js" to "text/javascript",
        "css" to "text/css", "ini" to "text/plain", "cfg" to "text/plain", "conf" to "text/plain",
        "yml" to "text/yaml", "yaml" to "text/yaml", "epub" to "application/epub+zip", "rtf" to "application/rtf",
        "zip" to "application/zip", "7z" to "application/x-7z-compressed", "rar" to "application/vnd.rar",
        "tar" to "application/x-tar", "gz" to "application/gzip", "tgz" to "application/gzip",
        "bz2" to "application/x-bzip2", "xz" to "application/x-xz", "jar" to "application/java-archive",
        "apk" to "application/vnd.android.package-archive",
        "apks" to "application/vnd.android.package-archive",
    )

    private val textLike = setOf(
        "text/plain", "text/markdown", "text/csv", "application/json", "text/xml", "text/html",
        "text/x-kotlin", "text/x-java", "text/x-python", "text/javascript", "text/css", "text/yaml",
    )

    val archiveExtensions = setOf("zip", "7z", "tar", "gz", "tgz", "bz2", "xz", "jar", "tbz2", "txz", "rar")

    fun extensionOf(name: String): String {
        val dot = name.lastIndexOf('.')
        if (dot <= 0 || dot == name.length - 1) return ""
        return name.substring(dot + 1).lowercase(Locale.ROOT)
    }

    fun fromName(name: String): String = map[extensionOf(name)] ?: "application/octet-stream"

    fun isText(mime: String): Boolean = mime.startsWith("text/") || mime in textLike

    fun isArchiveExtension(ext: String): Boolean = ext in archiveExtensions

    fun category(name: String, mime: String = fromName(name)): FileCategory {
        val ext = extensionOf(name)
        return when {
            mime.startsWith("image/") -> FileCategory.IMAGE
            mime.startsWith("video/") -> FileCategory.VIDEO
            mime.startsWith("audio/") -> FileCategory.AUDIO
            ext == "apk" || ext == "apks" -> FileCategory.APK
            isArchiveExtension(ext) -> FileCategory.ARCHIVE
            isText(mime) || mime == "application/pdf" || mime.startsWith("application/vnd.") ||
                mime == "application/msword" || mime == "application/rtf" || mime == "application/epub+zip" ->
                FileCategory.DOCUMENT
            else -> FileCategory.OTHER
        }
    }

    /** Archives this app can browse with Commons Compress (RAR is not supported). */
    fun isBrowsableArchive(name: String): Boolean {
        val lower = name.lowercase(Locale.ROOT)
        return lower.endsWith(".zip") || lower.endsWith(".jar") || lower.endsWith(".7z") ||
            lower.endsWith(".tar") || lower.endsWith(".tar.gz") || lower.endsWith(".tgz") ||
            lower.endsWith(".tar.bz2") || lower.endsWith(".tbz2")
    }
}
