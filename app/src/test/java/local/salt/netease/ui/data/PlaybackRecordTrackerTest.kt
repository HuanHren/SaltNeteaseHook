package local.salt.netease.ui.data

import local.salt.netease.model.Song
import local.salt.netease.playback.PlaybackReceipt
import local.salt.netease.playback.PlaybackRequest
import local.salt.netease.playback.PlaybackState
import local.salt.netease.playback.QueueEntry
import local.salt.netease.playback.QueueSnapshot
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PlaybackRecordTrackerTest {
    private val snapshot = run {
        val entries = listOf(
            QueueEntry.resolved("e1", song(1), "file:///a", 100, null),
            QueueEntry.resolved("e2", song(2), "file:///b", 100, null),
        )
        QueueSnapshot.prepare(PlaybackRequest("r", "q", 1, 1, "test", entries, 0), entries)
    }

    @Test
    fun playingThenPauseCountsOnlyPositionProgress() {
        val tracker = PlaybackRecordTracker()
        tracker.onReceipt(receipt(PlaybackState.PLAYING, "e1", 1, 1000), snapshot)
        tracker.onReceipt(receipt(PlaybackState.PLAYING, "e1", 2, 5000), snapshot)
        tracker.onReceipt(receipt(PlaybackState.PAUSED, "e1", 3, 5000), snapshot)
        assertEquals(4000L, tracker.drainReports().single().listenedDurationMs)
    }

    @Test
    fun duplicatePlayingDoesNotDoubleCount() {
        val tracker = PlaybackRecordTracker()
        tracker.onReceipt(receipt(PlaybackState.PLAYING, "e1", 1, 1000), snapshot)
        tracker.onReceipt(receipt(PlaybackState.PLAYING, "e1", 2, 5000), snapshot)
        tracker.onReceipt(receipt(PlaybackState.PLAYING, "e1", 3, 5000), snapshot)
        tracker.onReceipt(receipt(PlaybackState.PAUSED, "e1", 4, 5000), snapshot)
        assertEquals(4000L, tracker.drainReports().single().listenedDurationMs)
    }

    @Test
    fun bufferingStopsTheCurrentInterval() {
        val tracker = PlaybackRecordTracker()
        tracker.onReceipt(receipt(PlaybackState.PLAYING, "e1", 1, 1000), snapshot)
        tracker.onReceipt(receipt(PlaybackState.PLAYING, "e1", 2, 5000), snapshot)
        tracker.onReceipt(receipt(PlaybackState.BUFFERING, "e1", 3, 5000), snapshot)
        assertEquals(4000L, tracker.drainReports().single().listenedDurationMs)
        assertTrue(tracker.drainReports().isEmpty())
    }

    @Test
    fun seekBackwardsNeverCreatesNegativeTime() {
        val tracker = PlaybackRecordTracker()
        tracker.onReceipt(receipt(PlaybackState.PLAYING, "e1", 1, 5000), snapshot)
        tracker.onReceipt(receipt(PlaybackState.PLAYING, "e1", 2, 1000), snapshot)
        tracker.onReceipt(receipt(PlaybackState.PAUSED, "e1", 3, 1000), snapshot)
        assertTrue(tracker.drainReports().isEmpty())
    }

    @Test
    fun changingEntryClosesOldInterval() {
        val tracker = PlaybackRecordTracker()
        tracker.onReceipt(receipt(PlaybackState.PLAYING, "e1", 1, 1000), snapshot)
        tracker.onReceipt(receipt(PlaybackState.PLAYING, "e1", 2, 4000), snapshot)
        tracker.onReceipt(receipt(PlaybackState.PLAYING, "e2", 3, 0), snapshot)
        assertEquals(3000L, tracker.drainReports().single().listenedDurationMs)
    }

    @Test
    fun queueChangeDropsPreviousWork() {
        val tracker = PlaybackRecordTracker()
        tracker.onReceipt(receipt(PlaybackState.PLAYING, "e1", 1, 1000), snapshot)
        tracker.onReceipt(receipt(PlaybackState.PLAYING, "e1", 2, 5000, queue = "other"), snapshot)
        tracker.onReceipt(receipt(PlaybackState.PAUSED, "e1", 3, 5000), snapshot)
        assertTrue(tracker.drainReports().isEmpty())
    }

    @Test
    fun staleSequenceIsIgnored() {
        val tracker = PlaybackRecordTracker()
        tracker.onReceipt(receipt(PlaybackState.PLAYING, "e1", 2, 5000), snapshot)
        tracker.onReceipt(receipt(PlaybackState.PLAYING, "e1", 1, 1000), snapshot)
        tracker.onReceipt(receipt(PlaybackState.PAUSED, "e1", 3, 5000), snapshot)
        assertTrue(tracker.drainReports().isEmpty())
    }

    @Test
    fun subsecondIntervalsAreNotReported() {
        val tracker = PlaybackRecordTracker()
        tracker.onReceipt(receipt(PlaybackState.PLAYING, "e1", 1, 0), snapshot)
        tracker.onReceipt(receipt(PlaybackState.PAUSED, "e1", 2, 500), snapshot)
        assertTrue(tracker.drainReports().isEmpty())
    }

    private fun song(id: Long) = Song(id, "Song$id", "Artist", "Album", "", 100_000, 0, true)

    private fun receipt(state: PlaybackState, entry: String, sequence: Long, position: Long,
                        queue: String = "q") = PlaybackReceipt(
        "r", queue, 1, entry, sequence, state, position, "",
    )
}
