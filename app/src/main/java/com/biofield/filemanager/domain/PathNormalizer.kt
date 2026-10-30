package com.biofield.filemanager.domain

import java.io.File

/**
 * Normalises archive entry names and resolves them against a target root.
 * Rejects anything that would escape the root (traversal, absolute paths, drive letters).
 * Pure Kotlin so it is unit-testable without Android.
 */
object PathNormalizer {

    class UnsafePathException(message: String) : IllegalArgumentException(message)

    /**
     * Returns a cleaned, relative, forward-slash path with no dot segments,
     * or null when the entry is unsafe (absolute, escapes root, contains NUL, or empty).
     */
    fun normalizeEntryName(raw: String): String? {
        if (raw.isEmpty() || raw.contains('\u0000')) return null
        val s = raw.replace('\\', '/')
        // Reject Windows drive letters ("C:/x"), UNC prefixes and absolute paths.
        if (s.length >= 2 && s[1] == ':' && s[0].isLetter()) return null
        if (s.startsWith("/")) return null
        val segments = ArrayList<String>()
        for (seg in s.split('/')) {
            when (seg) {
                "", "." -> Unit
                ".." -> if (segments.isEmpty()) return null else segments.removeAt(segments.size - 1)
                else -> segments += seg
            }
        }
        if (segments.isEmpty()) return null
        return segments.joinToString("/")
    }

    /**
     * Resolves [entryName] under [root]; throws [UnsafePathException] when the result
     * is not strictly inside root. Compares canonical paths so symlinked roots still work.
     */
    fun resolveInside(root: File, entryName: String): File {
        val clean = normalizeEntryName(entryName)
            ?: throw UnsafePathException("Unsafe archive entry: $entryName")
        val rootCanonical = root.canonicalFile
        val target = File(rootCanonical, clean)
        val targetCanonical = target.canonicalFile
        val rootPrefix = rootCanonical.path.trimEnd(File.separatorChar) + File.separatorChar
        if (!targetCanonical.path.startsWith(rootPrefix)) {
            throw UnsafePathException("Entry escapes target directory: $entryName")
        }
        return target
    }

    /** True when [child] is the same as or is contained in [parent] (lexically). */
    fun isSameOrDescendant(parent: String, child: String): Boolean {
        val p = parent.trimEnd('/')
        val c = child.trimEnd('/')
        return c == p || c.startsWith("$p/")
    }
}
