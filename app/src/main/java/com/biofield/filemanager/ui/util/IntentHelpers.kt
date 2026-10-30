package com.biofield.filemanager.ui.util

import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.core.content.FileProvider
import com.biofield.filemanager.BuildConfig
import com.biofield.filemanager.R
import com.biofield.filemanager.domain.MimeTypes
import java.io.File

object IntentHelpers {
    private const val AUTHORITY = BuildConfig.APPLICATION_ID + ".fileprovider"

    fun uriFor(context: Context, file: File): Uri? = runCatching { FileProvider.getUriForFile(context, AUTHORITY, file) }.getOrNull()

    /** Returns null on success or an error message key. */
    fun openWith(context: Context, path: String, forceChooser: Boolean = false): Int? {
        val file = File(path)
        val uri = uriFor(context, file) ?: return R.string.err_cannot_open
        val mime = MimeTypes.fromName(file.name).let { if (it == "application/octet-stream") "*/*" else it }
        val intent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, mime)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        val target = if (forceChooser) Intent.createChooser(intent, context.getString(R.string.action_open_with)) else intent
        return try {
            context.startActivity(target)
            null
        } catch (e: ActivityNotFoundException) {
            if (!forceChooser && mime != "*/*") {
                // Retry with a generic type so the user can pick any app.
                intent.setDataAndType(uri, "*/*")
                try {
                    context.startActivity(Intent.createChooser(intent, context.getString(R.string.action_open_with)))
                    null
                } catch (e2: ActivityNotFoundException) {
                    R.string.err_cannot_open
                }
            } else {
                R.string.err_cannot_open
            }
        }
    }

    fun share(context: Context, paths: List<String>): Int? {
        val files = paths.map(::File).filter { it.isFile }
        if (files.isEmpty()) return R.string.snack_nothing_selected
        val uris = files.mapNotNull { uriFor(context, it) }
        if (uris.isEmpty()) return R.string.err_cannot_open
        val mimes = files.map { MimeTypes.fromName(it.name) }.toSet()
        val mime = when {
            mimes.size == 1 -> mimes.first()
            mimes.all { it.startsWith("image/") } -> "image/*"
            mimes.all { it.startsWith("video/") } -> "video/*"
            mimes.all { it.startsWith("audio/") } -> "audio/*"
            else -> "*/*"
        }
        val intent = if (uris.size == 1) {
            Intent(Intent.ACTION_SEND).apply { putExtra(Intent.EXTRA_STREAM, uris[0]) }
        } else {
            Intent(Intent.ACTION_SEND_MULTIPLE).apply { putParcelableArrayListExtra(Intent.EXTRA_STREAM, ArrayList(uris)) }
        }
        intent.type = mime
        intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        intent.clipData = ClipData.newUri(context.contentResolver, "files", uris[0]).apply {
            uris.drop(1).forEach { addItem(ClipData.Item(it)) }
        }
        return try {
            context.startActivity(Intent.createChooser(intent, context.getString(R.string.action_share)))
            null
        } catch (e: ActivityNotFoundException) {
            R.string.err_cannot_open
        }
    }

    fun copyToClipboard(context: Context, label: String, text: String) {
        val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager ?: return
        cm.setPrimaryClip(ClipData.newPlainText(label, text))
    }

    /** Resolves a directory path from an ACTION_VIEW intent, or null. */
    fun directoryFromIntent(intent: Intent?): String? {
        if (intent?.action != Intent.ACTION_VIEW) return null
        val uri = intent.data ?: return null
        val path = when (uri.scheme) {
            "file", null -> uri.path
            "content" -> {
                // DocumentsUI external storage provider: content://com.android.externalstorage.documents/document/primary:DCIM
                val doc = uri.lastPathSegment ?: return null
                if (doc.startsWith("primary:")) {
                    File(android.os.Environment.getExternalStorageDirectory(), doc.removePrefix("primary:")).absolutePath
                } else {
                    null
                }
            }
            else -> null
        } ?: return null
        val f = File(path)
        return if (f.isDirectory) f.absolutePath else f.parentFile?.takeIf { it.isDirectory }?.absolutePath
    }
}
