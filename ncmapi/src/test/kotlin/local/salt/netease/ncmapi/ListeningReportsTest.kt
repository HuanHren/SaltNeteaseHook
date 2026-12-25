package local.salt.netease.ncmapi

import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import kotlinx.coroutines.test.runTest
import local.salt.netease.ncmapi.api.AccountApi
import local.salt.netease.ncmapi.api.ListeningReports
import local.salt.netease.ncmapi.model.ListeningPeriod
import local.salt.netease.ncmapi.session.SessionInfo
import org.junit.Assert.*
import org.junit.Test

class ListeningReportsTest {
    private val scope = SessionInfo(42, 1, true)

    @Test fun todayHasSecondTimestampAndOnlyMatchingDateMusicMinutes() = runTest {
        val api = ListeningReports(mockTransport(MockEngine { req ->
            when (req.url.encodedPath) {
                "/eapi/content/activity/listen/data/today/song/play/rank" ->
                    respond("""{"code":200,"data":{"songDTOs":[{"songId":5,"songName":"fixture","lastPlayTime":1790000000}]}}""")
                "/eapi/content/activity/listen/data/realtime/report" ->
                    respond("""{"code":200,"data":{"listenTimeDistributionBlock":{"playDuration":100,"durationDetails":[{"period":"2026-12-24","duration":22},{"period":"2026-12-25","duration":3,"podcastDuration":2,"audiobookDuration":0}]}}}""")
                else -> error("unexpected route")
            }
        }), scope) { "2026-12-25" }
        val result = api.load(42, ListeningPeriod.TODAY)
        assertEquals(1790000000000L, result.rows.single().playedAtEpochMs)
        assertNull(result.rows.single().playCount)
        assertEquals(180000L, result.durationMs)
        assertEquals(120000L, result.days.single().podcastMs)
        assertEquals(0L, result.days.single().audiobookMs)
    }

    @Test fun monthRankAndRealtimeTotalKeepMusicSeparateAndDoNotInventTrackDuration() = runTest {
        val api = ListeningReports(mockTransport(MockEngine { req ->
            when (req.url.encodedPath) {
                "/eapi/content/activity/listen/data/song/play/rank" ->
                    respond("""{"code":200,"data":{"songItems":[{"songId":7,"playCount":4}]}}""")
                "/eapi/content/activity/listen/data/realtime/report" ->
                    respond("""{"code":200,"data":{"listenTimeDistributionBlock":{"playDuration":11,"durationDetails":[{"period":"2026-12-25","duration":8,"podcastDuration":3}]}}}""")
                "/weapi/v3/song/detail" -> respond("""{"code":200,"songs":[{"id":7,"name":"fixture","dt":10000}]}""")
                else -> error("unexpected route")
            }
        }), scope)
        val result = api.load(42, ListeningPeriod.MONTH)
        assertEquals("fixture", result.rows.single().song.name)
        assertEquals(4, result.rows.single().playCount)
        assertNull(result.rows.single().listenedDurationMs)
        assertEquals(660000L, result.durationMs)
        assertEquals(480000L, result.days.single().musicMs)
        assertNull(result.days.single().audiobookMs)
    }

    @Test fun yearUsesSecondsAndKeepsMissingCountsUnknown() = runTest {
        val api = ListeningReports(mockTransport(MockEngine { req ->
            assertEquals("/eapi/content/activity/listen/data/year/report", req.url.encodedPath)
            respond("""{"code":200,"data":{"yearItems":[{"year":2024,"playDuration":120,"playNum":5},{"year":2025,"playDuration":0}]}}""")
        }), scope)
        val result = api.load(42, ListeningPeriod.YEAR)
        assertNull(result.durationMs)
        assertEquals(0L, result.years.first().durationMs)
        assertNull(result.years.first().listenCount)
        assertEquals(120000L, result.years.last().durationMs)
        assertEquals(5L, result.years.last().listenCount)
    }

    @Test fun rateLimitedDurationStopsFurtherRequestsAndPreservesOnlyRank() = runTest {
        val paths = mutableListOf<String>()
        val api = ListeningReports(mockTransport(MockEngine { req ->
            paths += req.url.encodedPath
            if (paths.size == 1) respond("""{"code":200,"data":{"songItems":[{"songId":7,"playCount":4}]}}""")
            else respond("""{"code":429}""")
        }), scope)
        val result = api.load(42, ListeningPeriod.WEEK)
        assertEquals(2, paths.size)
        assertNull(result.durationMs)
        assertEquals(7L, result.rows.single().song.id)
        assertTrue(result.notes.orEmpty().contains("RATE_LIMITED"))
    }

    @Test fun vipReadsExactCurrentScopeWithoutInventingMissingLevel() = runTest {
        val session = testSession()
        val api = AccountApi(mockTransport(MockEngine { req ->
            assertEquals("/weapi/music-vip-membership/front/vip/info", req.url.encodedPath)
            respond("""{"code":200,"data":{"redVipLevel":4,"associator":{"vipLevel":2},"familyVip":null}}""")
        }, session), session)
        val result = api.vipDetails(scope)
        assertEquals(4, result.redVipLevel)
        assertEquals("associator", result.memberships.single().category)
        assertEquals(2, result.memberships.single().level)
        assertNull(result.memberships.single().code)
    }
}
