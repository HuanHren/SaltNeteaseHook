package local.salt.netease.ui.data

import local.salt.netease.ui.model.SearchType
import org.junit.Assert.assertEquals
import org.junit.Test

class NcmSearchTypeMappingTest {
    @Test
    fun uiTypesMapToProtocolTypesWithoutEnumNameFailures() {
        assertEquals(local.salt.netease.ncmapi.model.SearchType.SONG, SearchType.Song.toNcmSearchType())
        assertEquals(local.salt.netease.ncmapi.model.SearchType.ALBUM, SearchType.Album.toNcmSearchType())
        assertEquals(local.salt.netease.ncmapi.model.SearchType.ARTIST, SearchType.Artist.toNcmSearchType())
        assertEquals(local.salt.netease.ncmapi.model.SearchType.PLAYLIST, SearchType.Playlist.toNcmSearchType())
    }
}
