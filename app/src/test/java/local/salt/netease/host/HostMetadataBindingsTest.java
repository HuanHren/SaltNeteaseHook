package local.salt.netease.host;

import static org.junit.Assert.*;
import java.util.Collections;
import local.salt.netease.model.Song;
import local.salt.netease.playback.PlaybackRequest;
import local.salt.netease.playback.QueueEntry;
import local.salt.netease.playback.QueueSnapshot;
import local.salt.netease.playback.QueueSnapshotTest;
import org.junit.After;
import org.junit.Test;

public class HostMetadataBindingsTest {
    @After public void reset() { HostMetadataBindings.setInstalled(false); }

    @Test public void normalCleanupAndBindingDoNotRequireInjectedClasses() throws Exception {
        QueueSnapshot snapshot = snapshot();
        Object song = new String("fixture");
        HostMetadataBindings.setInstalled(false);
        HostMetadataBindings.clear();
        HostMetadataBindings.bind(snapshot, Collections.singletonList(song));
        assertNull(HostMetadataBindings.owned(song));

        HostMetadataBindings.setInstalled(true);
        HostMetadataBindings.bind(snapshot, Collections.singletonList(song));
        assertSame(snapshot, HostMetadataBindings.owned(song).snapshot);
        assertSame(snapshot.getEntries().get(0), HostMetadataBindings.owned(song).entry);
        assertNull(HostMetadataBindings.owned(new String("fixture")));
        HostMetadataBindings.clear();
        assertNull(HostMetadataBindings.owned(song));
    }

    @Test public void queueReplacementAndDisableDropPriorIdentity() throws Exception {
        QueueSnapshot first = snapshot();
        QueueSnapshot next = snapshot();
        Object oldSong = new Object(), newSong = new Object();
        HostMetadataBindings.setInstalled(true);
        HostMetadataBindings.bind(first, Collections.singletonList(oldSong));
        HostMetadataBindings.bind(next, Collections.singletonList(newSong));
        assertNull(HostMetadataBindings.owned(oldSong));
        assertSame(next, HostMetadataBindings.owned(newSong).snapshot);
        HostMetadataBindings.bind(next, Collections.emptyList());
        assertNull(HostMetadataBindings.owned(newSong));
        HostMetadataBindings.bind(next, Collections.singletonList(newSong));
        HostMetadataBindings.setInstalled(false);
        assertNull(HostMetadataBindings.owned(newSong));
    }

    private QueueSnapshot snapshot() throws Exception {
        Song song = QueueSnapshotTest.song(2L, true);
        PlaybackRequest request = PlaybackRequest.create(Collections.singletonList(song), 0, 1L, "fixture");
        QueueEntry resolved = QueueEntry.resolved(request.getEntries().get(0).getEntryId(), song,
                "content://local.salt.netease.audio/audio/2", 100L, null);
        return QueueSnapshot.prepare(request, Collections.singletonList(resolved));
    }
}
