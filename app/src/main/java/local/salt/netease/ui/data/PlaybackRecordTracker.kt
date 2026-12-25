package local.salt.netease.ui.data

import local.salt.netease.ncmapi.api.PlaybackReport
import local.salt.netease.playback.PlaybackReceipt
import local.salt.netease.playback.PlaybackState
import local.salt.netease.playback.QueueSnapshot

/** Accumulates only host-confirmed, position-supported listening intervals. */
class PlaybackRecordTracker(
    private val now: () -> Long = System::currentTimeMillis,
) {
    private var queueId: String? = null
    private var entryId: String? = null
    private var songId: Long = 0L
    private var startedAt = 0L
    private var lastPosition = 0L
    private var lastEventAt = 0L
    private var accumulatedMs = 0L
    private var lastSequence = -1L
    private var playing = false
    private val completedReports = mutableListOf<PlaybackReport>()

    fun onReceipt(receipt: PlaybackReceipt, snapshot: QueueSnapshot?) {
        if (receipt.sequence <= lastSequence) return
        lastSequence = receipt.sequence
        if (queueId != null && receipt.queueId != queueId) {
            closeCurrent(completed = false)
            reset()
        }
        when (receipt.state) {
            PlaybackState.PLAYING -> startOrResume(receipt, snapshot)
            PlaybackState.PAUSED, PlaybackState.BUFFERING, PlaybackState.OUTPUT_UNCONFIRMED -> closeCurrent(completed = false)
            PlaybackState.COMPLETED -> closeCurrent(completed = true)
            PlaybackState.FAILED, PlaybackState.CANCELLED -> {
                closeCurrent(completed = false)
                reset()
            }
            else -> Unit
        }
    }

    fun onAccountChanged() {
        reset()
    }

    fun drainReports(): List<PlaybackReport> {
        val result = completedReports.filter { it.listenedDurationMs >= 1_000L }
        completedReports.clear()
        return result
    }

    private fun startOrResume(receipt: PlaybackReceipt, snapshot: QueueSnapshot?) {
        val entry = snapshot?.findEntry(receipt.entryId) ?: return
        val position = receipt.positionMs
        if (entry.entryId != entryId || queueId != receipt.queueId) {
            closeCurrent(completed = false)
            queueId = receipt.queueId
            entryId = entry.entryId
            songId = entry.song.id
            startedAt = now()
            lastPosition = position
            lastEventAt = startedAt
            playing = true
            return
        }
        if (position < lastPosition) {
            closeCurrent(completed = false)
            lastPosition = position
            lastEventAt = now()
        } else if (playing) {
            accumulatedMs += position - lastPosition
            lastPosition = position
        }
        playing = true
    }

    private fun closeCurrent(completed: Boolean) {
        if (!playing || songId <= 0L) return
        val listened = accumulatedMs
        if (listened > 0L) {
            completedReports += PlaybackReport(
                songId = songId,
                listenedDurationMs = listened,
                startedAtEpochMs = startedAt,
                completed = completed,
            )
        }
        playing = false
        lastEventAt = now()
        accumulatedMs = 0L
    }

    private fun reset() {
        queueId = null
        entryId = null
        songId = 0L
        startedAt = 0L
        lastPosition = 0L
        lastEventAt = 0L
        accumulatedMs = 0L
        playing = false
    }
}
