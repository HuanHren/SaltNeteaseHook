package local.salt.netease.ncmapi

import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import kotlinx.coroutines.test.runTest
import local.salt.netease.ncmapi.api.SongApi
import org.junit.Assert.*
import org.junit.Test

class SongSupplementTest {
    @Test fun chorusIsMatchedBySongIdAndRange() = runTest {
        val api = SongApi(mockTransport(MockEngine {
            respond("""{"code":200,"chorus":[{"id":1,"startTime":1,"endTime":2},
                {"id":90,"startTime":1200,"endTime":2500}],"data":[]}""")
        }))
        val segment = requireNotNull(api.chorusSegment(90, 4000))
        assertEquals(1200L, segment.startTimeMs)
        assertEquals(2500L, segment.endTimeMs)
        assertNull(api.chorusSegment(91, 4000))
        assertNull(api.chorusSegment(90, 2000))
    }

    @Test fun missingReversedAndConflictingRangesAreNotInvented() = runTest {
        for (data in listOf(
            """{"id":90,"startTime":null,"endTime":500}""",
            """{"id":90,"startTime":-1,"endTime":500}""",
            """{"id":90,"startTime":900,"endTime":500}""",
            """{"id":90,"startTime":1,"endTime":500},{"id":90,"startTime":500,"endTime":1200}"""
        )) {
            val api = SongApi(mockTransport(MockEngine {
                respond("""{"code":200,"data":[$data]}""")
            }))
            assertNull(api.chorusSegment(90, 2000))
        }
    }

    @Test fun dynamicCoverOnlyReportsMetadataForValidHttpsUrl() = runTest {
        val urls = listOf("https://fixture.invalid/silent-cover.mp4?token=ephemeral",
            "http://fixture.invalid/silent-cover.mp4", "file:///tmp/cover", "https://user@fixture.invalid/a")
        for (url in urls) {
            val api = SongApi(mockTransport(MockEngine {
                respond("""{"code":200,"data":{"videoPlayUrl":"$url","height":720,"weight":720,"needTransition":true}}""")
            }))
            val metadata = api.dynamicCoverMetadata(90)
            assertEquals(url.startsWith("https://fixture.invalid"), metadata != null)
            if (metadata != null) {
                assertEquals(720, metadata.height)
                assertEquals(720, metadata.width)
                assertFalse(metadata.toString().contains("ephemeral"))
            }
        }
    }

    @Test fun wikiOnlyExtractsKnownPlainTextAndSkipsInvalidResources() = runTest {
        val api = SongApi(mockTransport(MockEngine {
            respond("""{"code":200,"data":{"blocks":[{"id":"fixture","uiElement":{"mainTitle":{"title":"Fixture facts"},
                "descriptions":[{"description":"Synthetic description"}],"textLinks":[{"text":"Skip me","url":"https://fixture.invalid"}]},
                "creatives":[{"resources":[{"valid":false,"uiElement":{"mainTitle":{"title":"Invalid"}}},
                {"valid":true,"uiElement":{"mainTitle":{"title":"Fixture contributor"},"subTitles":[{"title":"Producer"}]}}]}]}]}}""")
        }))
        val items = api.wikiSummaryText(90)
        assertEquals(listOf("Fixture facts", "Synthetic description", "Fixture contributor", "Producer"), items)
    }
}
