package local.salt.netease.ui

import local.salt.netease.ui.model.*
import org.junit.Assert.*
import org.junit.Test

class DiscoverHomePreviewTest {
    @Test fun previewsAreBoundedThreeRowGroupsWithoutDailySongLeakage() {
        val sample = SongUi("new-1", 1, "新歌", "", "", null, 0, true)
        val newSongs = (1L..20L).map { sample.copy(entryId = "new:$it", songId = it) }
        val daily = sample.copy(entryId = "daily:100", songId = 100, title = "日推独立曲目")
        val state = DiscoverUiState(dailySongs = listOf(daily), homeNewSongs = newSongs + newSongs)
        val previews = state.homePreviewSongGroups()
        assertEquals(listOf(3, 3, 3), previews.map { it.size })
        assertEquals((1L..9L).toList(), previews.flatten().map { it.songId })
        assertFalse(previews.flatten().any { it.entryId.startsWith("daily:") })
    }
}
