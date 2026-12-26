package local.salt.netease.ui

import local.salt.netease.ui.model.*
import org.junit.Assert.*
import org.junit.Test

class DiscoverLayoutModelTest {
    private fun playlist(id: Long) = PlaylistUi(id, "合成榜单$id", null, 10, "", false, false)
    @Test fun playlistGridDeduplicatesAndKeepsPartialFinalRow() {
        val lists = (1L..7L).map(::playlist)
        assertEquals(listOf(listOf(1L,2L,3L), listOf(4L,5L,6L), listOf(7L)),
            (lists + playlist(3) + playlist(0)).playlistGridRows().map { row -> row.map { it.id } })
    }

    @Test fun onlyActualPreviewTracksEnableRankingCards() {
        val first = playlist(1).copy(rankingPreview = listOf(
            local.salt.netease.ncmapi.model.RankingTrackPreview(1, "合成曲目", "合成作者")))
        val second = playlist(2)
        val groups = listOf(first, second, first).rankingPreviewGroups()
        assertEquals(listOf(1L), groups.withPreview.map { it.id })
        assertEquals(listOf(2L), groups.withoutPreview.map { it.id })
    }
}
