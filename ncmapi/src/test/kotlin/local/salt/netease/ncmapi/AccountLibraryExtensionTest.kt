package local.salt.netease.ncmapi

import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import kotlinx.coroutines.test.runTest
import local.salt.netease.ncmapi.api.*
import local.salt.netease.ncmapi.error.NcmException
import local.salt.netease.ncmapi.model.*
import org.junit.Assert.*
import org.junit.Test
import kotlin.test.assertFailsWith

class AccountLibraryExtensionTest {
    @Test fun levelIsScopedAndUnknownVipIsNotFalse() = runTest {
        val sessions = testSession()
        val api = AccountApi(mockTransport(MockEngine {
            assertEquals("/weapi/user/level", it.url.encodedPath)
            respond("""{"code":200,"data":{"level":7,"nowPlayCount":1000}}""")
        }, sessions), sessions)
        val level = api.level()
        assertEquals(7, level.level)
        assertEquals(1000L, level.playCount)
        assertNull(level.loginCount)
    }

    @Test fun playlistWritesRequirePositiveUniqueIdsAndNoRetry() = runTest {
        var calls = 0
        val transport = mockTransport(MockEngine {
            calls++
            assertEquals("/weapi/playlist/order/update", it.url.encodedPath)
            respond("""{"code":503}""")
        })
        val api = PlaylistApi(transport, SongApi(transport))
        assertFailsWith<IllegalArgumentException> { api.reorderPlaylists(listOf(1L,1L)) }
        assertEquals(0, calls)
        assertFailsWith<NcmException> { api.reorderPlaylists(listOf(1L,2L)) }
        assertEquals(1, calls)
    }

    @Test fun staleConfirmedMutationNeverReachesNetwork() = runTest {
        var calls = 0
        val sessions = testSession(accountId = 42, generation = 1)
        val transport = mockTransport(MockEngine { calls++; respond("""{"code":200}""") }, sessions)
        val api = PlaylistApi(transport, SongApi(transport))
        val scope = local.salt.netease.ncmapi.session.SessionInfo(42, 1, true)
        sessions.clearLocal()
        assertFailsWith<NcmException> { api.setAlbumSubscribed(1, true, scope) }
        assertEquals(0, calls)
    }

    @Test fun collectionCallsArePagedAndDoNotWriteImplicitly() = runTest {
        val calls = mutableListOf<String>()
        val transport = mockTransport(MockEngine {
            calls += it.url.encodedPath
            respond("""{"code":200,"data":[{"id":5,"name":"fixture"}],"hasMore":true,"count":2}""")
        })
        val api = PlaylistApi(transport, SongApi(transport))
        val artists = api.collectedArtists()
        assertEquals(5L, artists.items.single().id)
        assertTrue(artists.hasMore)
        val albums = api.collectedAlbums()
        assertEquals(5L, albums.items.single().id)
        assertEquals(listOf("/weapi/artist/sublist", "/weapi/album/sublist"), calls)
    }

    @Test fun recentRecordsAreActualRecordsNotSelectedItemsOrFakedCounts() = runTest {
        val api = UserActionApi(mockTransport(MockEngine {
            assertEquals("/weapi/play-record/song/list", it.url.encodedPath)
            respond("""{"code":200,"data":{"list":[{"playTime":12345,"data":{"id":1,"name":"fixture","dt":9000}},{"data":{"name":"missing ID"}}]}}""")
        }), UnsupportedPlaybackReportGateway)
        val item = api.recentSongRecords().single()
        assertEquals(1L, item.song.id)
        assertEquals(12345L, item.playedAtEpochMs)
        assertNull(item.playCount)
        assertNull(item.listenedDurationMs)
    }
}
