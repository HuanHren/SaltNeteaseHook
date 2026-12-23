package local.salt.netease.audio;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.ByteArrayInputStream;
import java.io.File;
import java.io.FileOutputStream;

public class AudioBlobStoreTest {
    @Rule
    public final TemporaryFolder temporary = new TemporaryFolder();

    @Test
    public void processReconstructionRestoresManifestAndFullValidationRejectsTampering()
            throws Exception {
        File directory = temporary.newFolder("cache");
        AudioGrant grant = AudioTestSupport.grant("a", 1L, 1L);
        byte[] bytes = AudioTestSupport.bytes(4_096, 3);
        AudioBlobStore first = new AudioBlobStore(directory);
        AudioBlobStore.CacheEntry stored = first.put(grant.cacheKey(),
                new ByteArrayInputStream(bytes), bytes.length, bytes.length,
                CancellationToken.NONE);
        assertArrayEquals(bytes, java.nio.file.Files.readAllBytes(stored.getFile().toPath()));

        AudioBlobStore rebuilt = new AudioBlobStore(directory);
        assertEquals(1, rebuilt.size());
        assertNotNull(rebuilt.findValid(grant.cacheKey()));
        try (FileOutputStream output = new FileOutputStream(stored.getFile(), true)) {
            output.write(99);
        }
        assertNull(rebuilt.findValid(grant.cacheKey()));
        assertEquals(0, rebuilt.size());
    }

    @Test
    public void digestNotOnlyLengthDetectsChangedBytes() throws Exception {
        AudioBlobStore store = new AudioBlobStore(temporary.newFolder("digest"));
        AudioGrant grant = AudioTestSupport.grant("a", 1L, 1L);
        byte[] bytes = AudioTestSupport.bytes(512, 8);
        AudioBlobStore.CacheEntry entry = store.put(grant.cacheKey(),
                new ByteArrayInputStream(bytes), bytes.length, bytes.length,
                CancellationToken.NONE);
        try (FileOutputStream output = new FileOutputStream(entry.getFile(), false)) {
            bytes[10]++;
            output.write(bytes);
        }
        assertNull(store.findValid(grant.cacheKey()));
    }

    @Test
    public void accountsVersionsLruAndCleanupAreSeparated() throws Exception {
        AudioBlobStore store = new AudioBlobStore(temporary.newFolder("lru"), 1_024L, 2_048L, 2);
        AudioGrant a1 = AudioTestSupport.grant("a", 1L, 1L);
        AudioGrant a2 = AudioTestSupport.grant("a", 1L, 2L);
        AudioGrant b1 = AudioTestSupport.grant("b", 1L, 1L);
        put(store, a1, 100);
        put(store, a2, 100);
        put(store, b1, 100);
        assertEquals(2, store.size());
        assertNull(store.findValid(a1.cacheKey()));
        assertNotNull(store.findValid(a2.cacheKey()));
        assertNotNull(store.findValid(b1.cacheKey()));
        store.removeAccount("a");
        assertEquals(1, store.size());
        assertNull(store.findValid(a2.cacheKey()));
        assertNotNull(store.findValid(b1.cacheKey()));
        assertTrue(store.clear() > 0L);
        assertEquals(0, store.size());
        assertEquals(0L, store.getTotalBytes());
    }

    @Test
    public void truncationAndCancellationNeverPublishPartialFiles() throws Exception {
        File directory = temporary.newFolder("partial");
        AudioBlobStore store = new AudioBlobStore(directory);
        AudioGrant grant = AudioTestSupport.grant("a", 1L, 1L);
        try {
            store.put(grant.cacheKey(), new ByteArrayInputStream(new byte[10]), 20L, 20L,
                    CancellationToken.NONE);
            fail("Expected truncation");
        } catch (java.io.IOException expected) {
            assertTrue(expected.getMessage().contains("Truncated"));
        }
        assertNull(store.findValid(grant.cacheKey()));
        AudioCancellation cancellation = new AudioCancellation();
        cancellation.cancel();
        try {
            store.put(grant.cacheKey(), new ByteArrayInputStream(new byte[20]), 20L, 20L,
                    cancellation);
            fail("Expected cancellation");
        } catch (java.io.InterruptedIOException expected) {
            // Expected.
        }
        assertNull(store.findValid(grant.cacheKey()));
        File[] leftovers = directory.listFiles();
        assertNotNull(leftovers);
        for (File leftover : leftovers) {
            assertTrue(leftover.getName(), !leftover.getName().endsWith(".part"));
        }
    }

    private static void put(AudioBlobStore store, AudioGrant grant, int length) throws Exception {
        byte[] bytes = AudioTestSupport.bytes(length, (int) grant.getSourceInfo().getVersion());
        store.put(grant.cacheKey(), new ByteArrayInputStream(bytes), bytes.length, bytes.length,
                CancellationToken.NONE);
    }
}
