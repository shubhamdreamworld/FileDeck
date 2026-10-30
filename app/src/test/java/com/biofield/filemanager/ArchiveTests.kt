package com.biofield.filemanager

import com.biofield.filemanager.archive.ArchiveExtractor
import com.biofield.filemanager.archive.ArchiveReader
import com.biofield.filemanager.archive.ExistingFilePolicy
import com.biofield.filemanager.domain.ArchiveBombGuard
import kotlinx.coroutines.runBlocking
import org.apache.commons.compress.archivers.zip.ZipArchiveEntry
import org.apache.commons.compress.archivers.zip.ZipArchiveOutputStream
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

/** JVM-only tests of the extractor against real zip files written with Commons Compress. */
class ArchiveExtractorTest {
    @get:Rule val tmp = TemporaryFolder()

    private val extractor = ArchiveExtractor(ArchiveReader())

    private fun zip(name: String, entries: Map<String, String>): File {
        val f = File(tmp.root, name)
        ZipArchiveOutputStream(f).use { zos ->
            entries.forEach { (entryName, content) ->
                zos.putArchiveEntry(ZipArchiveEntry(entryName))
                zos.write(content.toByteArray())
                zos.closeArchiveEntry()
            }
        }
        return f
    }

    private fun extract(archive: File, target: File, policy: ExistingFilePolicy, free: Long = 1_000_000) = runBlocking {
        extractor.extract(archive, target, free, onExisting = policy) { _, _ -> }
    }

    @Test fun extractsFilesAndSynthesisesFolders() {
        val archive = zip("a.zip", mapOf("docs/readme.txt" to "hello", "top.txt" to "x"))
        val out = tmp.newFolder("out")
        val result = extract(archive, out, ExistingFilePolicy.KEEP_BOTH)
        assertEquals(2, result.files)
        assertEquals("hello", File(out, "docs/readme.txt").readText())
        assertEquals("x", File(out, "top.txt").readText())
        assertTrue(result.skipped.isEmpty())
    }

    @Test fun traversalEntriesAreSkippedNotWritten() {
        val archive = zip("evil.zip", mapOf("../escape.txt" to "bad", "/abs.txt" to "bad", "ok.txt" to "fine"))
        val out = tmp.newFolder("out2")
        val result = extract(archive, out, ExistingFilePolicy.KEEP_BOTH)
        assertEquals(1, result.files)
        assertEquals(listOf("../escape.txt", "/abs.txt"), result.skipped)
        assertFalse(File(tmp.root, "escape.txt").exists())
        assertFalse(File(out, "abs.txt").exists())
    }

    @Test fun existingFileKeepBothNeverOverwrites() {
        val archive = zip("b.zip", mapOf("report.txt" to "new"))
        val out = tmp.newFolder("out3")
        File(out, "report.txt").writeText("old")
        extract(archive, out, ExistingFilePolicy.KEEP_BOTH)
        assertEquals("old", File(out, "report.txt").readText())
        assertEquals("new", File(out, "report (1).txt").readText())
    }

    @Test fun existingFileSkipLeavesTargetAlone() {
        val archive = zip("c.zip", mapOf("report.txt" to "new"))
        val out = tmp.newFolder("out4")
        File(out, "report.txt").writeText("old")
        val result = extract(archive, out, ExistingFilePolicy.SKIP)
        assertEquals("old", File(out, "report.txt").readText())
        assertEquals(0, result.files)
        assertEquals(1, result.existingSkipped)
        assertEquals(1, out.listFiles()!!.size)
    }

    @Test fun existingFileReplaceOverwrites() {
        val archive = zip("d.zip", mapOf("report.txt" to "new"))
        val out = tmp.newFolder("out5")
        File(out, "report.txt").writeText("old")
        extract(archive, out, ExistingFilePolicy.REPLACE)
        assertEquals("new", File(out, "report.txt").readText())
        assertEquals(1, out.listFiles()!!.size)
    }

    @Test fun bombGuardAbortsAndLeavesNoPartialFile() {
        val big = "0".repeat(200_000)
        val archive = zip("bomb.zip", mapOf("zeros.bin" to big))
        val out = tmp.newFolder("out6")
        try {
            // 1 KB of free space -> cap of 900 bytes -> must abort before writing 200 KB.
            extract(archive, out, ExistingFilePolicy.REPLACE, free = 1_000)
            fail("expected bomb")
        } catch (e: ArchiveBombGuard.BombException) {
            // expected
        }
        assertFalse(File(out, "zeros.bin").exists())
        assertTrue(out.listFiles()!!.none { it.name.endsWith(".filedeck-part") })
    }
}
