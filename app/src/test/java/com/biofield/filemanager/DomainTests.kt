package com.biofield.filemanager

import com.biofield.filemanager.domain.ArchiveBombGuard
import com.biofield.filemanager.domain.ConflictNameGenerator
import com.biofield.filemanager.domain.DuplicateGrouper
import com.biofield.filemanager.domain.FileEntry
import com.biofield.filemanager.domain.Formatters
import com.biofield.filemanager.domain.HashedFile
import com.biofield.filemanager.domain.MimeTypes
import com.biofield.filemanager.domain.FileCategory
import com.biofield.filemanager.domain.NaturalOrder
import com.biofield.filemanager.domain.PathNormalizer
import com.biofield.filemanager.domain.SortComparators
import com.biofield.filemanager.domain.SortKey
import com.biofield.filemanager.domain.SortOrder
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.util.Locale

class PathNormalizerTest {
    @get:Rule val tmp = TemporaryFolder()

    @Test fun normalisesSimpleAndDotSegments() {
        assertEquals("a/b/c.txt", PathNormalizer.normalizeEntryName("a/./b//c.txt"))
        assertEquals("a/c.txt", PathNormalizer.normalizeEntryName("a/b/../c.txt"))
        assertEquals("a/b", PathNormalizer.normalizeEntryName("a\\b"))
    }

    @Test fun rejectsTraversalAndAbsolute() {
        assertNull(PathNormalizer.normalizeEntryName("../evil"))
        assertNull(PathNormalizer.normalizeEntryName("a/../../evil"))
        assertNull(PathNormalizer.normalizeEntryName("/etc/passwd"))
        assertNull(PathNormalizer.normalizeEntryName("C:/Windows"))
        assertNull(PathNormalizer.normalizeEntryName("\\\\server\\share"))
        assertNull(PathNormalizer.normalizeEntryName(""))
        assertNull(PathNormalizer.normalizeEntryName("."))
        assertNull(PathNormalizer.normalizeEntryName("a\u0000b"))
    }

    @Test fun resolveInsideStaysInRoot() {
        val root = tmp.newFolder("root")
        val f = PathNormalizer.resolveInside(root, "sub/file.txt")
        assertTrue(f.canonicalPath.startsWith(root.canonicalPath))
        try {
            PathNormalizer.resolveInside(root, "../escape.txt")
            fail("expected exception")
        } catch (e: PathNormalizer.UnsafePathException) {
            // expected
        }
    }

    @Test fun descendantCheck() {
        assertTrue(PathNormalizer.isSameOrDescendant("/a/b", "/a/b/c"))
        assertTrue(PathNormalizer.isSameOrDescendant("/a/b", "/a/b"))
        assertFalse(PathNormalizer.isSameOrDescendant("/a/b", "/a/bc"))
        assertFalse(PathNormalizer.isSameOrDescendant("/a/b/c", "/a/b"))
    }
}

class ArchiveBombGuardTest {
    @Test fun allowsNormalExpansion() {
        val g = ArchiveBombGuard(compressedSize = 1000, maxRatio = 100, maxTotalBytes = 1_000_000)
        g.checkDeclared(5000)
        g.addBytes(5000)
        assertEquals(5000, g.extractedBytes)
    }

    @Test fun rejectsRatioBomb() {
        val g = ArchiveBombGuard(compressedSize = 1000, maxRatio = 100, maxTotalBytes = Long.MAX_VALUE / 2)
        try {
            g.checkDeclared(1_000_000)
            fail("expected bomb")
        } catch (e: ArchiveBombGuard.BombException) {
            // expected
        }
    }

    @Test fun rejectsObservedOverflow() {
        val g = ArchiveBombGuard(compressedSize = 10, maxRatio = 10, maxTotalBytes = 1_000)
        g.checkDeclared(-1)
        g.addBytes(50)
        try {
            g.addBytes(100)
            fail("expected bomb")
        } catch (e: ArchiveBombGuard.BombException) {
            // expected
        }
    }

    @Test fun rejectsTooManyEntries() {
        val g = ArchiveBombGuard(compressedSize = 10, maxEntries = 2)
        g.checkDeclared(1)
        g.checkDeclared(1)
        try {
            g.checkDeclared(1)
            fail("expected bomb")
        } catch (e: ArchiveBombGuard.BombException) {
            // expected
        }
    }

    @Test fun capForFreeSpace() {
        assertEquals(900, ArchiveBombGuard.capForFreeSpace(1000))
        assertEquals(ArchiveBombGuard.DEFAULT_MAX_TOTAL_BYTES, ArchiveBombGuard.capForFreeSpace(Long.MAX_VALUE / 2))
    }

    @Test fun unknownFreeSpaceFallsBackToHardCap() {
        // StatFs failure reports 0; that must not turn into a 0-byte cap that flags every archive as a bomb.
        assertEquals(ArchiveBombGuard.DEFAULT_MAX_TOTAL_BYTES, ArchiveBombGuard.capForFreeSpace(0))
        assertEquals(ArchiveBombGuard.DEFAULT_MAX_TOTAL_BYTES, ArchiveBombGuard.capForFreeSpace(-1))
    }
}

class ConflictNameGeneratorTest {
    @Test fun unchangedWhenFree() {
        assertEquals("file.txt", ConflictNameGenerator.nextName("file.txt", false) { false })
    }

    @Test fun addsCounterBeforeExtension() {
        val taken = setOf("file.txt", "file (1).txt")
        assertEquals("file (2).txt", ConflictNameGenerator.nextName("file.txt", false) { it in taken })
    }

    @Test fun incrementsExistingCounter() {
        val taken = setOf("file (3).txt", "file (4).txt")
        assertEquals("file (5).txt", ConflictNameGenerator.nextName("file (3).txt", false) { it in taken })
    }

    @Test fun directoriesAndDotfiles() {
        assertEquals("photos (1)", ConflictNameGenerator.nextName("photos", true) { it == "photos" })
        assertEquals("archive.tar (1).gz", ConflictNameGenerator.nextName("archive.tar.gz", false) { it == "archive.tar.gz" })
        assertEquals(".bashrc (1)", ConflictNameGenerator.nextName(".bashrc", false) { it == ".bashrc" })
    }

    @Test fun unicodeNames() {
        assertEquals("\u0928\u092E\u0938\u094D\u0924\u0947 (1).pdf", ConflictNameGenerator.nextName("\u0928\u092E\u0938\u094D\u0924\u0947.pdf", false) { it == "\u0928\u092E\u0938\u094D\u0924\u0947.pdf" })
    }
}

class FormattersTest {
    @Test fun sizes() {
        assertEquals("0 B", Formatters.size(0, Locale.US))
        assertEquals("999 B", Formatters.size(999, Locale.US))
        assertEquals("1.00 KB", Formatters.size(1000, Locale.US))
        assertEquals("1.50 MB", Formatters.size(1_500_000, Locale.US))
        assertEquals("12.3 GB", Formatters.size(12_345_678_901, Locale.US))
        assertEquals("123 GB", Formatters.size(123_456_789_012, Locale.US))
        assertEquals("1.00 TB", Formatters.size(1_000_000_000_000, Locale.US))
    }

    @Test fun negativeIsDash() {
        assertEquals("\u2014", Formatters.size(-1))
        assertEquals("\u2014", Formatters.date(0))
    }

    @Test fun percentClamped() {
        assertEquals(50, Formatters.percent(50, 100))
        assertEquals(0, Formatters.percent(5, 0))
        assertEquals(100, Formatters.percent(200, 100))
    }

    @Test fun buckets() {
        val now = 1_700_000_000_000L
        assertEquals(Formatters.DayBucket.TODAY, Formatters.bucket(now, now))
        assertEquals(Formatters.DayBucket.EARLIER, Formatters.bucket(now - 30 * Formatters.DAY_MS, now))
    }

    @Test fun durations() {
        assertEquals("0:05", Formatters.duration(5))
        assertEquals("1:01:01", Formatters.duration(3661))
    }
}

class SortComparatorsTest {
    private fun f(name: String, dir: Boolean = false, size: Long = 0, mtime: Long = 0) =
        FileEntry("/x/$name", name, dir, size, mtime)

    @Test fun naturalOrder() {
        val names = listOf("file10.txt", "file2.txt", "File1.txt", "file02.txt")
        val sorted = names.sortedWith(NaturalOrder)
        assertEquals(listOf("File1.txt", "file2.txt", "file02.txt", "file10.txt"), sorted)
    }

    @Test fun foldersFirstThenName() {
        val list = listOf(f("b.txt"), f("a", dir = true), f("a.txt"), f("c", dir = true))
        val sorted = list.sortedWith(SortComparators.comparator(SortOrder(SortKey.NAME, true)))
        assertEquals(listOf("a", "c", "a.txt", "b.txt"), sorted.map { it.name })
    }

    @Test fun sizeDescendingKeepsFoldersFirst() {
        val list = listOf(f("small", size = 1), f("big", size = 100), f("dir", dir = true))
        val sorted = list.sortedWith(SortComparators.comparator(SortOrder(SortKey.SIZE, false)))
        assertEquals(listOf("dir", "big", "small"), sorted.map { it.name })
    }

    @Test fun serializeRoundTrip() {
        val o = SortOrder(SortKey.DATE, false)
        assertEquals(o, SortOrder.parse(o.serialize()))
        assertEquals(SortOrder(), SortOrder.parse("garbage"))
    }
}

class DuplicateGrouperTest {
    @Test fun sizePrefilter() {
        assertEquals(setOf(10L), DuplicateGrouper.candidateSizes(listOf(10, 10, 20, 0, 0)))
    }

    @Test fun groupsByHashAndSize() {
        val files = listOf(
            HashedFile("/a", 10, "h1"), HashedFile("/b", 10, "h1"), HashedFile("/c", 10, "h2"),
            HashedFile("/d", 20, "h3"), HashedFile("/e", 20, "h3"), HashedFile("/f", 20, "h3"),
            HashedFile("/g", 5, null),
        )
        val groups = DuplicateGrouper.group(files)
        assertEquals(2, groups.size)
        assertEquals("h3", groups[0].hash)
        assertEquals(40, groups[0].reclaimable)
        assertEquals(listOf("/a", "/b"), groups[1].paths)
    }
}

class MimeTypesTest {
    @Test fun categories() {
        assertEquals(FileCategory.IMAGE, MimeTypes.category("a.JPG"))
        assertEquals(FileCategory.VIDEO, MimeTypes.category("a.mkv"))
        assertEquals(FileCategory.AUDIO, MimeTypes.category("a.mp3"))
        assertEquals(FileCategory.DOCUMENT, MimeTypes.category("a.pdf"))
        assertEquals(FileCategory.DOCUMENT, MimeTypes.category("a.docx"))
        assertEquals(FileCategory.ARCHIVE, MimeTypes.category("a.tar.gz"))
        assertEquals(FileCategory.APK, MimeTypes.category("a.apk"))
        assertEquals(FileCategory.OTHER, MimeTypes.category("a.bin"))
        assertEquals(FileCategory.OTHER, MimeTypes.category("noext"))
    }

    @Test fun browsableArchives() {
        assertTrue(MimeTypes.isBrowsableArchive("x.zip"))
        assertTrue(MimeTypes.isBrowsableArchive("x.tar.gz"))
        assertTrue(MimeTypes.isBrowsableArchive("x.7z"))
        assertFalse(MimeTypes.isBrowsableArchive("x.rar"))
    }

    @Test fun extensions() {
        assertEquals("", MimeTypes.extensionOf(".hidden"))
        assertEquals("", MimeTypes.extensionOf("trailing."))
        assertEquals("gz", MimeTypes.extensionOf("a.tar.gz"))
    }
}
