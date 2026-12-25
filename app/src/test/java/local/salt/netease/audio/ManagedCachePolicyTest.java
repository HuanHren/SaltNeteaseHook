package local.salt.netease.audio;

import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;
import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import static org.junit.Assert.*;

public class ManagedCachePolicyTest {
    @Rule public TemporaryFolder temp = new TemporaryFolder();

    @Test public void directorySelectionUsesOnlyGivenAppRootsAndFallsBack() throws Exception {
        File internal = temp.newFolder("internal");
        File external = temp.newFolder("external");
        ManagedCacheDirectory.Selection selected = ManagedCacheDirectory.resolve(
                internal, external, ManagedCacheDirectory.Location.APP_EXTERNAL);
        assertEquals(ManagedCacheDirectory.Location.APP_EXTERNAL, selected.location);
        assertEquals(new File(external, "authorized_audio").getCanonicalFile(), selected.directory);
        ManagedCacheDirectory.Selection unavailable = ManagedCacheDirectory.resolve(
                internal, null, ManagedCacheDirectory.Location.APP_EXTERNAL);
        assertEquals(ManagedCacheDirectory.Location.INTERNAL, unavailable.location);
        assertTrue(unavailable.fallback);
        assertEquals(new File(internal, "authorized_audio").getCanonicalFile(), unavailable.directory);
    }

    @Test public void cleanupDoesNotDeleteUnknownFilesOrDirectories() throws Exception {
        File root = temp.newFolder("authorized_audio");
        File managed = new File(root, AudioCacheKey.sha256("a") + ".audio");
        File partial = new File(root, AudioCacheKey.sha256("b") + ".part");
        File personal = new File(root, "user-song.mid");
        File unknownMeta = new File(root, "personal.meta");
        File directory = new File(root, AudioCacheKey.sha256("c") + ".meta");
        Files.write(managed.toPath(), new byte[11]);
        Files.write(partial.toPath(), new byte[7]);
        Files.write(personal.toPath(), new byte[3]);
        Files.write(unknownMeta.toPath(), new byte[4]);
        assertTrue(directory.mkdir());
        assertEquals(18L, ManagedCacheDirectory.managedBytes(root));
        assertEquals(18L, ManagedCacheDirectory.clearManaged(root));
        assertFalse(managed.exists());
        assertFalse(partial.exists());
        assertTrue(personal.exists());
        assertTrue(unknownMeta.exists());
        assertTrue(directory.isDirectory());
    }

    @Test public void activeLeaseRejectsCleanupAndReleaseIsIdempotent() throws Exception {
        CacheAccessGate gate = new CacheAccessGate();
        CacheAccessGate.Lease lease = gate.open();
        assertTrue(gate.isActive());
        try {
            gate.whenIdle(() -> { fail("clear executed while reader active"); return 0L; });
            fail("expected busy exception");
        } catch (CacheManagementException expected) {}
        lease.close();
        lease.close();
        assertFalse(gate.isActive());
        assertEquals(5L, gate.whenIdle(() -> 5L));
    }

    @Test public void selectionRejectsSymlinkEscape() throws Exception {
        File internal = temp.newFolder("internal");
        File external = temp.newFolder("external");
        File outside = temp.newFolder("outside");
        try { Files.createSymbolicLink(new File(external, "authorized_audio").toPath(), outside.toPath()); }
        catch (UnsupportedOperationException | IOException e) { return; }
        ManagedCacheDirectory.Selection selected = ManagedCacheDirectory.resolve(
                internal, external, ManagedCacheDirectory.Location.APP_EXTERNAL);
        assertTrue(selected.fallback);
        assertEquals(ManagedCacheDirectory.Location.INTERNAL, selected.location);
    }
}
