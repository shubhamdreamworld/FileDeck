package com.biofield.filemanager

import com.biofield.filemanager.data.repo.DateFilter
import com.biofield.filemanager.data.repo.SearchFilters
import com.biofield.filemanager.data.repo.SearchRepository
import com.biofield.filemanager.data.repo.SizeFilter
import com.biofield.filemanager.domain.FileCategory
import com.biofield.filemanager.domain.FileEntry
import com.biofield.filemanager.ui.browse.BrowseState
import com.biofield.filemanager.ui.components.breadcrumbs
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SearchQueryTest {
    @Test fun ftsQueryIsNameScopedPrefixPerToken() {
        assertEquals("name:Aadhaar* name:2024*", SearchRepository.ftsQuery("Aadhaar 2024"))
    }

    @Test fun ftsQueryStripsEverythingThatCouldBeSyntax() {
        // Quotes, wildcards, NOT-dashes, column separators and keywords must never reach the FTS parser raw.
        assertEquals("name:tax* name:OR* name:file*", SearchRepository.ftsQuery("\"tax\" OR -file*"))
        assertEquals("name:a* name:b*", SearchRepository.ftsQuery("a:b"))
        assertEquals("name:नमस्ते*", SearchRepository.ftsQuery(" नमस्ते "))
    }

    @Test fun ftsQueryNullWhenNoToken() {
        assertNull(SearchRepository.ftsQuery("..."))
        assertNull(SearchRepository.ftsQuery("\"*-\""))
        assertNull(SearchRepository.ftsQuery(""))
    }

    @Test fun likePatternEscapesWildcards() {
        assertEquals("%100\\%\\_done\\\\x%", SearchRepository.likePattern("100%_done\\x"))
        assertEquals("%plain%", SearchRepository.likePattern("plain"))
    }
}

class BrowseStateParentTest {
    private val roots = listOf("Internal storage" to "/storage/emulated/0")

    @Test fun parentOfNestedFolder() {
        assertEquals("/storage/emulated/0/DCIM", BrowseState(path = "/storage/emulated/0/DCIM/Camera", roots = roots).parent)
    }

    @Test fun volumeRootHasNoParent() {
        assertNull(BrowseState(path = "/storage/emulated/0", roots = roots).parent)
    }

    @Test fun filesystemRootHasNoParent() {
        // Previously "/" resolved to "/" again, so Back was consumed forever on non-volume paths.
        assertNull(BrowseState(path = "/", roots = roots).parent)
        assertEquals("/", BrowseState(path = "/data", roots = roots).parent)
        assertNull(BrowseState(path = "", roots = roots).parent)
    }
}

class BreadcrumbsTest {
    private val roots = listOf("Internal storage" to "/storage/emulated/0", "SD card" to "/storage/1234-5678")

    @Test fun rootOnly() {
        assertEquals(listOf("Internal storage" to "/storage/emulated/0"), breadcrumbs("/storage/emulated/0", roots))
    }

    @Test fun nestedUnderRoot() {
        val crumbs = breadcrumbs("/storage/emulated/0/DCIM/Camera", roots)
        assertEquals(listOf("Internal storage", "DCIM", "Camera"), crumbs.map { it.first })
        assertEquals("/storage/emulated/0/DCIM", crumbs[1].second)
    }

    @Test fun secondaryVolumeNotConfusedWithPrefix() {
        val crumbs = breadcrumbs("/storage/1234-5678/Music", roots)
        assertEquals("SD card", crumbs[0].first)
    }

    @Test fun unknownRootFallsBackToSegments() {
        val crumbs = breadcrumbs("/data/user/0/app/files", roots)
        assertEquals("/data", crumbs[0].first)
        assertEquals("/data/user/0/app/files", crumbs.last().second)
    }

    @Test fun emptyPath() = assertTrue(breadcrumbs("", roots).isEmpty())
}

class SearchFiltersTest {
    private val now = 1_700_000_000_000L
    private fun file(name: String, size: Long, age: Long) = FileEntry("/x/$name", name, false, size, now - age)

    @Test fun categoryFilter() {
        val f = SearchFilters(category = FileCategory.IMAGE)
        assertTrue(f.matches(file("a.jpg", 10, 0), now))
        assertFalse(f.matches(file("a.pdf", 10, 0), now))
        assertFalse(f.matches(FileEntry("/d", "d", true, 0, now), now))
    }

    @Test fun sizeFilter() {
        val f = SearchFilters(size = SizeFilter.LARGE)
        assertTrue(f.matches(file("big.bin", 200_000_000, 0), now))
        assertFalse(f.matches(file("small.bin", 5, 0), now))
    }

    @Test fun dateFilter() {
        val f = SearchFilters(date = DateFilter.WEEK)
        assertTrue(f.matches(file("new.txt", 1, 3 * 86_400_000L), now))
        assertFalse(f.matches(file("old.txt", 1, 30 * 86_400_000L), now))
    }

    @Test fun noFiltersMatchEverything() {
        assertTrue(SearchFilters().matches(FileEntry("/d", "d", true, 0, 0), now))
    }
}
