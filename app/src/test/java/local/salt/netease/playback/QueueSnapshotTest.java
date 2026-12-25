package local.salt.netease.playback;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.fail;

import local.salt.netease.model.Song;

import org.junit.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

public class QueueSnapshotTest {
    @Test
    public void emptyQueueIsRejected() {
        PlaybackRequest request = PlaybackRequest.create(Collections.emptyList(), 0, 1L, "test");
        assertPreparationError(request, QueueSnapshot.PreparationError.EMPTY_QUEUE);
    }

    @Test
    public void invalidStartIndexIsRejected() {
        PlaybackRequest request = PlaybackRequest.create(Arrays.asList(song(1L, true)), 1, 1L, "test");
        assertPreparationError(request, QueueSnapshot.PreparationError.INVALID_START_INDEX);
    }

    @Test
    public void filteringBeforeStartRecomputesIndex() throws Exception {
        PlaybackRequest request = request(2, true, false, true, true);
        QueueSnapshot snapshot = QueueSnapshot.prepare(request, resolved(request));
        assertEquals(3, snapshot.getEntries().size());
        assertEquals(1, snapshot.getStartIndex());
        assertEquals(1, snapshot.getSkippedCount());
        assertEquals(request.getEntries().get(2).getEntryId(), snapshot.getStartEntryId());
    }

    @Test
    public void unavailableFirstEntryStartsAtNextPlayable() throws Exception {
        PlaybackRequest request = request(0, false, true, true);
        QueueSnapshot snapshot = QueueSnapshot.prepare(request, resolved(request));
        assertEquals(0, snapshot.getStartIndex());
        assertEquals(request.getEntries().get(1).getEntryId(), snapshot.getStartEntryId());
    }

    @Test
    public void unavailableSelectedEntryUsesFollowingEntry() throws Exception {
        PlaybackRequest request = request(1, true, false, true);
        QueueSnapshot snapshot = QueueSnapshot.prepare(request, resolved(request));
        assertEquals(1, snapshot.getStartIndex());
        assertEquals(request.getEntries().get(2).getEntryId(), snapshot.getStartEntryId());
    }

    @Test
    public void unavailableSelectedLastEntryUsesPrecedingEntry() throws Exception {
        PlaybackRequest request = request(2, true, true, false);
        QueueSnapshot snapshot = QueueSnapshot.prepare(request, resolved(request));
        assertEquals(1, snapshot.getStartIndex());
        assertEquals(request.getEntries().get(1).getEntryId(), snapshot.getStartEntryId());
    }

    @Test
    public void allUnavailableIsRejected() {
        PlaybackRequest request = request(0, false, false, false);
        assertPreparationError(request, QueueSnapshot.PreparationError.NO_PLAYABLE_ENTRIES);
    }

    @Test
    public void duplicateSongsKeepDistinctEntryIdentity() throws Exception {
        PlaybackRequest request = PlaybackRequest.create(Arrays.asList(
                song(1L, true), song(2L, true), song(1L, true), song(3L, true)), 2, 1L, "test");
        QueueSnapshot snapshot = QueueSnapshot.prepare(request, resolved(request));
        assertEquals(2, snapshot.getStartIndex());
        assertNotEquals(snapshot.getEntries().get(0).getEntryId(),
                snapshot.getEntries().get(2).getEntryId());
        assertEquals(request.getEntries().get(2).getEntryId(), snapshot.getStartEntryId());
    }

    @Test
    public void suppliedEntryIdsSurviveQueuePreparation() throws Exception {
        List<Song> songs = Arrays.asList(song(1L, true), song(1L, true));
        PlaybackRequest request = PlaybackRequest.create(songs,
                Arrays.asList("source:first", "source:second"), 1, 1L, "test");
        QueueSnapshot snapshot = QueueSnapshot.prepare(request, resolved(request));
        assertEquals("source:first", snapshot.getEntries().get(0).getEntryId());
        assertEquals("source:second", snapshot.getStartEntryId());
    }

    @Test
    public void unresolvedCandidatesAreExcluded() throws Exception {
        PlaybackRequest request = request(1, true, true, true);
        List<QueueEntry> candidates = resolved(request);
        candidates.set(1, request.getEntries().get(1));
        QueueSnapshot snapshot = QueueSnapshot.prepare(request, candidates);
        assertEquals(2, snapshot.getEntries().size());
        assertEquals(1, snapshot.getStartIndex());
        assertEquals(request.getEntries().get(2).getEntryId(), snapshot.getStartEntryId());
    }

    @Test(expected = UnsupportedOperationException.class)
    public void snapshotEntriesAreImmutable() throws Exception {
        PlaybackRequest request = request(0, true);
        QueueSnapshot snapshot = QueueSnapshot.prepare(request, resolved(request));
        snapshot.getEntries().clear();
    }

    private static void assertPreparationError(PlaybackRequest request,
                                               QueueSnapshot.PreparationError expected) {
        try {
            QueueSnapshot.prepare(request, request.getEntries());
            fail("Expected preparation failure");
        } catch (QueueSnapshot.PreparationException error) {
            assertEquals(expected, error.getError());
        }
    }

    static PlaybackRequest request(int start, boolean... playable) {
        List<Song> songs = new ArrayList<>();
        for (int i = 0; i < playable.length; i++) {
            songs.add(song(i + 1L, playable[i]));
        }
        return PlaybackRequest.create(songs, start, 1L, "test");
    }

    static List<QueueEntry> resolved(PlaybackRequest request) {
        List<QueueEntry> result = new ArrayList<>();
        for (QueueEntry entry : request.getEntries()) {
            result.add(entry.withAudio("file:///audio/" + entry.getSong().getId() + ".mp3",
                    100L, null));
        }
        return result;
    }

    public static Song song(long id, boolean playable) {
        return new Song(id, "Song " + id, "Artist", "Album", "", 180_000L, 0, playable);
    }
}
