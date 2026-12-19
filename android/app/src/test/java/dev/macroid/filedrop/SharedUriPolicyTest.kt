package dev.macroid.filedrop

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SharedUriPolicyTest {
    @Test
    fun allowsContentUris() {
        assertTrue(SharedUriPolicy.isAllowed("content", "/document/123"))
        assertTrue(SharedUriPolicy.isAllowed("CONTENT", "/picker/1"))
    }

    @Test
    fun rejectsFileAndOtherSchemes() {
        assertFalse(SharedUriPolicy.isAllowed("file", "/data/data/dev.macroid/shared_prefs/macroid.tokens.xml"))
        assertFalse(SharedUriPolicy.isAllowed("file", "/sdcard/Download/notes.txt"))
        assertFalse(SharedUriPolicy.isAllowed("http", "/tmp"))
        assertFalse(SharedUriPolicy.isAllowed(null, "/x"))
        assertFalse(SharedUriPolicy.isAllowed("content", "/foo/../secret"))
        assertFalse(SharedUriPolicy.isAllowed("content", "/foo/\u0000bar"))
    }
}
