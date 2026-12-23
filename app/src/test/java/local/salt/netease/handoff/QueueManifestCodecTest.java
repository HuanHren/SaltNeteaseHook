package local.salt.netease.handoff;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotEquals;

import local.salt.netease.model.Song;
import local.salt.netease.playback.PlaybackRequest;
import local.salt.netease.playback.QueueEntry;
import local.salt.netease.playback.QueueSnapshot;

import org.junit.Test;

import java.util.Arrays;
import java.util.List;

public class QueueManifestCodecTest {
    @Test
    public void manifestPreservesDuplicateIdentityStartAndSkippedCount() throws Exception {
        List<QueueEntry> entries = Arrays.asList(
                entry("a", 1, true),
                entry("b", 2, true),
                entry("a2", 1, true),
                entry("c", 3, true));
        PlaybackRequest request = new PlaybackRequest("request", "queue", 3, 4, "test", entries, 2);
        QueueSnapshot original = QueueSnapshot.prepare(request, entries).withSkippedCount(2);
        String json = QueueManifestCodec.write(original);
        QueueSnapshot restored = QueueManifestCodec.read(json);
        assertEquals(original.getRequestId(), restored.getRequestId());
        assertEquals(original.getQueueId(), restored.getQueueId());
        assertEquals(2, restored.getStartIndex());
        assertEquals(2, restored.getSkippedCount());
        assertEquals(4, restored.getEntries().size());
        assertNotEquals(restored.getEntries().get(0).getEntryId(),
                restored.getEntries().get(2).getEntryId());
        assertEquals("file:///a.mp3", restored.getEntries().get(0).getAudioUri());
    }

    private static QueueEntry entry(String entryId, long songId, boolean playable) {
        return QueueEntry.resolved(entryId,
                new Song(songId, "Song" + songId, "Artist", "Album", "", 1000, 0, playable),
                "file:///" + entryId + ".mp3", 100, null);
    }
}
