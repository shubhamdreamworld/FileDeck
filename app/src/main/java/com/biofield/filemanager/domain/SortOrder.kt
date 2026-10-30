package com.biofield.filemanager.domain

enum class SortKey { NAME, DATE, SIZE, TYPE }

data class SortOrder(val key: SortKey = SortKey.NAME, val ascending: Boolean = true) {
    fun serialize(): String = "${key.name}:$ascending"

    companion object {
        fun parse(s: String?): SortOrder {
            if (s.isNullOrBlank()) return SortOrder()
            val parts = s.split(':')
            val key = runCatching { SortKey.valueOf(parts[0]) }.getOrDefault(SortKey.NAME)
            val asc = parts.getOrNull(1)?.toBooleanStrictOrNull() ?: true
            return SortOrder(key, asc)
        }
    }
}

object SortComparators {
    private val naturalName: Comparator<FileEntry> = Comparator { a, b -> NaturalOrder.compare(a.name, b.name) }

    fun comparator(order: SortOrder, foldersFirst: Boolean = true): Comparator<FileEntry> {
        val base: Comparator<FileEntry> = when (order.key) {
            SortKey.NAME -> naturalName
            SortKey.DATE -> compareBy<FileEntry> { it.lastModified }.then(naturalName)
            SortKey.SIZE -> compareBy<FileEntry> { it.size }.then(naturalName)
            SortKey.TYPE -> compareBy<FileEntry> { it.extension }.then(naturalName)
        }
        val directional = if (order.ascending) base else base.reversed()
        return if (foldersFirst) {
            compareByDescending<FileEntry> { it.isDirectory }.then(directional)
        } else {
            directional
        }
    }
}

/** Case-insensitive natural ("file2" before "file10") comparison. */
object NaturalOrder : Comparator<String> {
    override fun compare(a: String, b: String): Int {
        var i = 0
        var j = 0
        while (i < a.length && j < b.length) {
            val ca = a[i]
            val cb = b[j]
            if (ca.isDigit() && cb.isDigit()) {
                var ei = i
                while (ei < a.length && a[ei].isDigit()) ei++
                var ej = j
                while (ej < b.length && b[ej].isDigit()) ej++
                val na = a.substring(i, ei).trimStart('0')
                val nb = b.substring(j, ej).trimStart('0')
                val c = if (na.length != nb.length) na.length.compareTo(nb.length) else na.compareTo(nb)
                if (c != 0) return c
                val lz = (ei - i).compareTo(ej - j)
                if (lz != 0) return lz
                i = ei
                j = ej
            } else {
                val c = ca.lowercaseChar().compareTo(cb.lowercaseChar())
                if (c != 0) return c
                i++
                j++
            }
        }
        return (a.length - i).compareTo(b.length - j)
    }
}
