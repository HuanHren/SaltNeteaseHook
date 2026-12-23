package local.salt.netease.metadata;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;

import java.io.File;
import java.nio.file.Files;

public class ArtworkCacheTest {
    private File directory;
    private ArtworkCache cache;

    @Before
    public void setUp() throws Exception {
        directory = Files.createTempDirectory("artwork-test").toFile();
        cache = new ArtworkCache(directory, 2);
    }

    @After
    public void tearDown() {
        cache.clear();
        directory.delete();
    }

    @Test
    public void completeArtworkRoundTripUsesIdentity() throws Exception {
        ArtworkIdentity identity = identity("a", 1, "e1", 1);
        cache.put(identity, new byte[]{1, 2, 3});
        ArtworkResource resource = cache.get(identity, "e1");
        assertNotNull(resource);
        assertEquals(3, resource.getBytes().length);
        assertEquals(identity, resource.getIdentity());
    }

    @Test
    public void oldEntryCannotOverwriteOrReadNewEntry() throws Exception {
        ArtworkIdentity oldEntry = identity("a", 1, "old", 1);
        ArtworkIdentity current = identity("a", 1, "current", 1);
        cache.put(oldEntry, new byte[]{1});
        assertNull(cache.get(oldEntry, "current"));
        assertNull(cache.get(current, "current"));
    }

    @Test
    public void accountIsolationDeletesOnlyThatAccount() throws Exception {
        ArtworkIdentity first = identity("a", 1, "a1", 1);
        ArtworkIdentity second = identity("b", 1, "b1", 1);
        cache.put(first, new byte[]{1});
        cache.put(second, new byte[]{2});
        cache.invalidateAccount("a");
        assertNull(cache.get(first, "a1"));
        assertNotNull(cache.get(second, "b1"));
    }

    @Test
    public void tamperedBytesAreRejected() throws Exception {
        ArtworkIdentity identity = identity("a", 1, "e1", 1);
        cache.put(identity, new byte[]{1, 2});
        // Use the actual cache file name rather than relying on the identity object for lookup.
        File[] files = directory.listFiles();
        if (files != null && files.length > 0) {
            Files.write(files[0].toPath(), new byte[]{9, 9});
        }
        assertNull(cache.get(identity, "e1"));
    }

    @Test
    public void leastRecentlyUsedEntryIsEvicted() throws Exception {
        ArtworkIdentity first = identity("a", 1, "first", 1);
        ArtworkIdentity second = identity("a", 2, "second", 1);
        ArtworkIdentity third = identity("a", 3, "third", 1);
        cache.put(first, new byte[]{1});
        cache.put(second, new byte[]{2});
        cache.get(first, "first");
        cache.put(third, new byte[]{3});
        assertNotNull(cache.get(first, "first"));
        assertNull(cache.get(second, "second"));
        assertNotNull(cache.get(third, "third"));
    }

    private static ArtworkIdentity identity(String account, long song, String entry, long version) {
        return new ArtworkIdentity(account, song, entry, version, "https://img.test/cover.jpg", 640, 640);
    }
}
