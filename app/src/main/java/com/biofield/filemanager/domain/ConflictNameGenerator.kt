package com.biofield.filemanager.domain

/** Produces "file (1).txt", "file (2).txt" ... until [exists] returns false. */
object ConflictNameGenerator {
    private val suffixRegex = Regex("^(.*) \\((\\d+)\\)$")

    fun splitName(name: String, isDirectory: Boolean): Pair<String, String> {
        if (isDirectory) return name to ""
        val dot = name.lastIndexOf('.')
        // Hidden files like ".bashrc" or names with no extension keep the whole name as base.
        return if (dot <= 0) name to "" else name.substring(0, dot) to name.substring(dot)
    }

    fun nextName(name: String, isDirectory: Boolean, exists: (String) -> Boolean): String {
        if (!exists(name)) return name
        val (base0, ext) = splitName(name, isDirectory)
        var base = base0
        var n = 1
        suffixRegex.matchEntire(base0)?.let { m ->
            base = m.groupValues[1]
            n = (m.groupValues[2].toIntOrNull() ?: 0) + 1
        }
        while (true) {
            val candidate = "$base ($n)$ext"
            if (!exists(candidate)) return candidate
            n++
            if (n > 10_000) return "$base (${System.currentTimeMillis()})$ext"
        }
    }
}
