package local.salt.netease.host;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotEquals;

import local.salt.netease.model.AudioSource;
import local.salt.netease.playback.QueueEntry;
import local.salt.netease.playback.QueueSnapshotTest;

import org.junit.Test;

public class HostSongSpecTest {
    @Test
    public void mapsAllThirtyTwoConstructorArguments() {
        QueueEntry entry = QueueEntry.resolved("entry-1", QueueSnapshotTest.song(42L, true),
                "file:///music/42.flac", 123456L,
                new AudioSource("https://invalid.example/audio", "lossless", "lossless",
                        "flac", 921600L));
        Object[] args = HostSongSpec.from(entry, 3, 1000L).toConstructorArguments();
        assertEquals(32, args.length);
        assertEquals("netease_entry-1", args[0]);
        assertEquals(3, args[1]);
        assertEquals(2, args[2]);
        assertEquals("file:///music/42.flac", args[6]);
        assertEquals("Song 42", args[9]);
        assertEquals(921600, args[14]);
        assertEquals(123456L, args[15]);
        assertEquals(180000L, args[16]);
        assertEquals(true, args[24]);
    }

    @Test
    public void repeatedSongsHaveDifferentHostIdsAndPositions() {
        QueueEntry first = QueueEntry.resolved("first", QueueSnapshotTest.song(7L, true),
                "file:///a.mp3", 100L, null);
        QueueEntry second = QueueEntry.resolved("second", QueueSnapshotTest.song(7L, true),
                "file:///a.mp3", 100L, null);
        Object[] firstArgs = HostSongSpec.from(first, 0, 1000L).toConstructorArguments();
        Object[] secondArgs = HostSongSpec.from(second, 2, 1000L).toConstructorArguments();
        assertNotEquals(firstArgs[0], secondArgs[0]);
        assertEquals(0, firstArgs[1]);
        assertEquals(2, secondArgs[1]);
    }

    @Test
    public void unknownAudioMetadataUsesNeutralValues() {
        QueueEntry entry = QueueEntry.resolved("local", QueueSnapshotTest.song(9L, true),
                "content://local/audio/9", 0L, null);
        Object[] args = HostSongSpec.from(entry, 0, 500L).toConstructorArguments();
        assertEquals(0, args[14]);
        assertEquals(0L, args[15]);
        assertEquals("content://local/audio/9", args[6]);
    }

    @Test(expected = IllegalArgumentException.class)
    public void unresolvedEntryCannotBeMapped() {
        QueueEntry unresolved = new QueueEntry("unresolved", QueueSnapshotTest.song(1L, true));
        HostSongSpec.from(unresolved, 0, 1L);
    }
}
