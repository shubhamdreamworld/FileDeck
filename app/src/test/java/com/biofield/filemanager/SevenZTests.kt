package com.biofield.filemanager

import com.biofield.filemanager.archive.ArchiveExtractor
import com.biofield.filemanager.archive.ArchiveKind
import com.biofield.filemanager.archive.ArchiveReader
import com.biofield.filemanager.archive.ExistingFilePolicy
import kotlinx.coroutines.runBlocking
import org.apache.commons.compress.archivers.sevenz.SevenZArchiveEntry
import org.apache.commons.compress.archivers.sevenz.SevenZMethod
import org.apache.commons.compress.archivers.sevenz.SevenZOutputFile
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

/**
 * 7z support needs the LZMA/LZMA2 codec from `org.tukaani:xz`, which Commons Compress declares only as an optional
 * dependency. Before 1.0.2 it was missing from the APK, so every 7z open would have thrown `NoClassDefFoundError`
 * at runtime. These tests write a real LZMA2-compressed archive with the same library and read it back through
 * the app's reader and extractor, so a missing codec fails the build instead of the user.
 */
class SevenZTests {
    @get:Rule val tmp = TemporaryFolder()

    private val reader = ArchiveReader()
    private val extractor = ArchiveExtractor(reader)

    private fun sevenZ(name: String, entries: Map<String, String>, method: SevenZMethod = SevenZMethod.LZMA2): File {
        val f = File(tmp.root, name)
        SevenZOutputFile(f).use { out ->
            out.setContentCompression(method)
            entries.forEach { (entryName, content) ->
                val e = SevenZArchiveEntry().apply { this.name = entryName; isDirectory = entryName.endsWith("/") }
                out.putArchiveEntry(e)
                if (!e.isDirectory) out.write(content.toByteArray())
                out.closeArchiveEntry()
            }
            out.finish()
        }
        return f
    }

    @Test fun sevenZIsRecognised() {
        assertEquals(ArchiveKind.SEVEN_Z, reader.kindOf("Backup.7Z"))
        assertEquals(ArchiveKind.SEVEN_Z, reader.kindOf("x.7z"))
    }

    @Test fun listsLzma2Entries() = runBlocking {
        val archive = sevenZ("a.7z", mapOf("docs/readme.txt" to "hello 7z", "top.txt" to "x".repeat(5000)))
        val entries = reader.listEntries(archive)
        val paths = entries.map { it.path }.toSet()
        assertTrue(paths.toString(), paths.any { it.endsWith("readme.txt") })
        assertTrue(paths.any { it.endsWith("top.txt") })
        val top = entries.first { it.path.endsWith("top.txt") }
        assertEquals(5000L, top.size)
        assertFalse(top.isDirectory)
    }

    @Test fun extractsLzma2Archive() = runBlocking {
        val archive = sevenZ("b.7z", mapOf("docs/readme.txt" to "hello 7z", "top.txt" to "x".repeat(5000)))
        val out = tmp.newFolder("out7z")
        val result = extractor.extract(archive, out, freeBytes = 10_000_000, onExisting = ExistingFilePolicy.KEEP_BOTH) { _, _ -> }
        assertEquals(2, result.files)
        assertEquals("hello 7z", File(out, "docs/readme.txt").readText())
        assertEquals(5000, File(out, "top.txt").length().toInt())
        assertTrue(result.skipped.isEmpty())
    }

    @Test fun extractsLzmaAndCopyMethodsToo() = runBlocking {
        for (method in listOf(SevenZMethod.LZMA, SevenZMethod.COPY, SevenZMethod.BZIP2)) {
            val archive = sevenZ("m-$method.7z", mapOf("f.txt" to "payload $method"), method)
            val out = tmp.newFolder("out-$method")
            val result = extractor.extract(archive, out, freeBytes = 10_000_000, onExisting = ExistingFilePolicy.REPLACE) { _, _ -> }
            assertEquals(method.toString(), 1, result.files)
            assertEquals("payload $method", File(out, "f.txt").readText())
        }
    }

    @Test fun readsSingleEntryForPreview() = runBlocking {
        val archive = sevenZ("c.7z", mapOf("notes/a.txt" to "first", "notes/b.txt" to "second"))
        val bytes = extractor.readEntry(archive, "notes/b.txt", maxBytes = 1_000)
        assertEquals("second", bytes.toString(Charsets.UTF_8))
    }

    @Test fun traversalEntriesInSevenZAreSkipped() = runBlocking {
        val archive = sevenZ("evil.7z", mapOf("../escape.txt" to "bad", "ok.txt" to "fine"))
        val out = tmp.newFolder("out-evil")
        val result = extractor.extract(archive, out, freeBytes = 10_000_000, onExisting = ExistingFilePolicy.KEEP_BOTH) { _, _ -> }
        assertEquals(1, result.files)
        assertFalse(File(tmp.root, "escape.txt").exists())
        assertEquals("fine", File(out, "ok.txt").readText())
    }
}
