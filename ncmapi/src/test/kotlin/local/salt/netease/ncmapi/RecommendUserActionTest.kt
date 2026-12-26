package local.salt.netease.ncmapi

import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import kotlinx.coroutines.test.runTest
import local.salt.netease.ncmapi.api.RecommendApi
import local.salt.netease.ncmapi.api.UnsupportedPlaybackReportGateway
import local.salt.netease.ncmapi.api.UserActionApi
import local.salt.netease.ncmapi.model.PlayRecordType
import local.salt.netease.ncmapi.error.NcmException
import local.salt.netease.ncmapi.session.SessionInfo
import org.junit.Assert.assertEquals
import org.junit.Test

class RecommendUserActionTest {
    @Test fun likeRequiresOriginalAccountAndGenerationBeforeAnyRequest() = runTest {
        var calls = 0
        mockTransport(MockEngine {
            calls++
            respond("""{"code":200}""")
        }).use { transport ->
            val actions = UserActionApi(transport, UnsupportedPlaybackReportGateway)
            for (stale in listOf(SessionInfo(42, 0, true), SessionInfo(43, 1, true))) {
                val result = runCatching { actions.setLiked(3, false, 1000, stale) }
                assertEquals(NcmException.Kind.STALE_ACCOUNT, (result.exceptionOrNull() as? NcmException)?.kind)
            }
            assertEquals(0, calls)
            actions.setLiked(3, true, 1000, SessionInfo(42, 1, true))
            assertEquals(1, calls)
        }
    }

    @Test
    fun recommendationsLikesAndRealPlayRecordEndpointAreMapped() = runTest {
        val transport = mockTransport(MockEngine { request ->
            when (request.url.encodedPath) {
                "/weapi/v3/discovery/recommend/songs" -> respond(
                    """{"code":200,"data":{"dailySongs":[{"id":1,"name":"daily"}],
                    "recommendReasons":[{"songId":1,"reason":"reason"}]}}""",
                )
                "/weapi/v1/discovery/recommend/resource" -> respond(
                    """{"code":200,"recommend":[{"id":2,"name":"playlist","trackCount":1}]}""",
                )
                "/weapi/v1/radio/get" -> respond("""{"code":200,"data":[{"id":3,"name":"fm"}]}""")
                "/weapi/radio/like" -> respond("""{"code":200}""")
                "/weapi/song/like/get" -> respond("""{"code":200,"ids":[1,"2"]}""")
                "/weapi/v1/play/record" -> respond(
                    """{"code":200,"allData":[{"playCount":4,"playTime":123456,
                    "song":{"id":3,"name":"played"}}]}""",
                )
                else -> error("unexpected ${request.url.encodedPath}")
            }
        })
        val recommend = RecommendApi(transport)
        assertEquals("reason", recommend.dailySongs().single().recommendReason)
        assertEquals(2L, recommend.dailyPlaylists().single().id)
        assertEquals(3L, recommend.personalFm().single().id)

        val actions = UserActionApi(transport, UnsupportedPlaybackReportGateway)
        actions.setLiked(3, true, 10_000)
        assertEquals(listOf(1L, 2L), actions.likedSongIds(42))
        val record = actions.playRecords(42, PlayRecordType.ALL).single()
        assertEquals(3L, record.song.id)
        assertEquals(4, record.playCount)
        assertEquals(123456L, record.playedAtEpochMs)
        transport.close()
    }
}
