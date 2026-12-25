package dev.macroid.protocol

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class FileBrowsePathTest {
    @Test
    fun sanitizeAllowsRootAndNestedPaths() {
        assertEquals("", FileBrowsePath.sanitize(""))
        assertEquals("Downloads", FileBrowsePath.sanitize("Downloads"))
        assertEquals("Downloads/notes.txt", FileBrowsePath.sanitize("Downloads/notes.txt"))
    }

    @Test
    fun sanitizeRejectsTraversalAndAbsolutePaths() {
        assertNull(FileBrowsePath.sanitize(".."))
        assertNull(FileBrowsePath.sanitize("Downloads/../secret"))
        assertNull(FileBrowsePath.sanitize("/Downloads"))
        assertNull(FileBrowsePath.sanitize("Downloads\\notes.txt"))
        assertNull(FileBrowsePath.sanitize("Downloads//notes.txt"))
    }

    @Test
    fun parentAndJoin() {
        assertEquals("Downloads", FileBrowsePath.parent("Downloads/notes.txt"))
        assertEquals("", FileBrowsePath.parent("Downloads"))
        assertEquals("Downloads/notes.txt", FileBrowsePath.joining("Downloads", "notes.txt"))
        assertNull(FileBrowsePath.joining("Downloads", "../secret.txt"))
    }
}
