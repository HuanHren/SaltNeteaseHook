package local.salt.netease.ui.model

import local.salt.netease.ncmapi.session.SessionInfo

data class FmTrashTarget(val song: SongUi, val queueId: String, val requestId: String, val scope: SessionInfo) {
    /** No fallback guessed duration or position. The same current FM entry must still be playing. */
    fun positionSeconds(receipt: HandoffUiState): Long? {
        if (!song.entryId.startsWith("fm:") || !receipt.playing ||
            receipt.queueId != queueId || receipt.requestId != requestId ||
            receipt.currentEntryId != song.entryId || receipt.positionMs < 1000 ||
            receipt.durationMs <= 0 || receipt.positionMs > receipt.durationMs) return null
        return receipt.positionMs / 1000
    }
}

fun createFmTrashTarget(song: SongUi, receipt: HandoffUiState, scope: SessionInfo?): FmTrashTarget? {
    if (scope == null || !scope.loggedIn || scope.accountId == null) return null
    val queueId = receipt.queueId ?: return null
    val requestId = receipt.requestId ?: return null
    return FmTrashTarget(song, queueId, requestId, scope).takeIf { it.positionSeconds(receipt) != null }
}
