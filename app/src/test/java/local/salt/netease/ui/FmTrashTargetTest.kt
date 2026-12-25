package local.salt.netease.ui

import local.salt.netease.ncmapi.session.SessionInfo
import local.salt.netease.ui.model.HandoffUiState
import local.salt.netease.ui.model.SongUi
import local.salt.netease.ui.model.createFmTrashTarget
import org.junit.Assert.*
import org.junit.Test

class FmTrashTargetTest {
    @Test fun onlyCurrentFmEntryWithConfirmedPositivePlayheadCanCreateFeedback() {
        val song = SongUi("fm:1:0", 1, "fixture", "", "", null, 5000, true)
        val receipt = HandoffUiState(requestId = "r", queueId = "q", currentEntryId = song.entryId,
            playing = true, positionMs = 1800, durationMs = 5000)
        val scope = SessionInfo(1, 2, true)
        val target = requireNotNull(createFmTrashTarget(song, receipt, scope))
        assertEquals(1L, target.positionSeconds(receipt))
        assertNull(target.positionSeconds(receipt.copy(queueId = "other")))
        assertNull(target.positionSeconds(receipt.copy(currentEntryId = "fm:2:0")))
        assertNull(target.positionSeconds(receipt.copy(playing = false)))
        assertNull(target.positionSeconds(receipt.copy(positionMs = 0)))
        assertNull(target.positionSeconds(receipt.copy(positionMs = 6000)))
        assertNull(createFmTrashTarget(song.copy(entryId = "daily:1:0"), receipt, scope))
        assertNull(createFmTrashTarget(song, receipt, scope.copy(loggedIn = false)))
    }
}
