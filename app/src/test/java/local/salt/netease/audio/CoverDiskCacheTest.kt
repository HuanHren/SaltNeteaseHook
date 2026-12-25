package local.salt.netease.audio

import coil3.disk.DiskCache
import okio.Path.Companion.toOkioPath
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class CoverDiskCacheTest {
    @get:Rule val temporary = TemporaryFolder()

    @Test fun unknownCacheIsNotEmptyAndCannotBeCleared() {
        assertEquals(-1L, CoverDiskCache.bytes(null))
        assertThrows(CacheManagementException::class.java) { CoverDiskCache.clear(null) }
    }

    @Test fun officialClearRespectsOpenSnapshotsAndLeavesOtherFilesAlone() {
        val other = temporary.newFile("user-data").apply { writeText("preserve") }
        val cache = DiskCache.Builder()
            .directory(temporary.newFolder("covers").toOkioPath())
            .maxSizeBytes(1024L * 1024L)
            .build()
        try {
            val editor = checkNotNull(cache.openEditor("synthetic-cover"))
            cache.fileSystem.write(editor.metadata) { writeUtf8("meta") }
            cache.fileSystem.write(editor.data) { writeUtf8("image") }
            editor.commit()
            assertEquals(9L, CoverDiskCache.bytes(cache))
            val snapshot = checkNotNull(cache.openSnapshot("synthetic-cover"))
            try {
                CoverDiskCache.clear(cache)
                assertNull(cache.openSnapshot("synthetic-cover"))
                assertEquals("image", cache.fileSystem.read(snapshot.data) { readUtf8() })
                assertTrue(CoverDiskCache.bytes(cache) > 0L)
            } finally {
                snapshot.close()
            }
            assertEquals(0L, CoverDiskCache.bytes(cache))
            assertEquals("preserve", other.readText())
        } finally {
            cache.shutdown()
        }
    }
}
