package local.salt.netease.ncmapi

import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.MockRequestHandleScope
import io.ktor.client.engine.mock.respond
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.headersOf
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import local.salt.netease.ncmapi.api.AccountApi
import local.salt.netease.ncmapi.api.AudioApi
import local.salt.netease.ncmapi.api.LyricApi
import local.salt.netease.ncmapi.api.PlaylistApi
import local.salt.netease.ncmapi.api.RecommendApi
import local.salt.netease.ncmapi.api.SearchApi
import local.salt.netease.ncmapi.api.SongApi
import local.salt.netease.ncmapi.error.NcmException
import local.salt.netease.ncmapi.model.AudioLevel
import local.salt.netease.ncmapi.model.QrStatus
import local.salt.netease.ncmapi.model.SearchType
import local.salt.netease.ncmapi.model.SearchResults
import local.salt.netease.ncmapi.session.AccountSession
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class NcmApiTest {
    @Test
    fun rankingsAreReadFromToplist() = runTest {
        val api = RecommendApi(mockTransport(MockEngine {
            respondJson("""{"code":200,"list":[{"id":19723756,"name":"飙升榜","trackCount":100,"playCount":123}]}""")
        }))
        val ranking = api.rankings().single()
        assertEquals(19723756L, ranking.id)
        assertEquals(100, ranking.trackCount)
        assertEquals(123L, ranking.playCount)
    }

    @Test
    fun dailySongsPreservePrivilegesAndReasons() = runTest {
        val api = RecommendApi(mockTransport(MockEngine {
            respondJson("""{"code":200,"data":{"dailySongs":[{"id":7,"name":"Song","dt":1000,"al":{"name":"A"},"artists":[{"name":"S"}]}],"recommendReasons":[{"songId":7,"reason":"For you"}]}}""")
        }))
        val songs = api.dailySongs()
        assertEquals(1, songs.size)
        assertEquals("For you", songs.single().recommendReason)
        assertEquals("A", songs.single().album?.name)
    }

    @Test
    fun searchPlaylistsUsesTypeAndPagination() = runTest {
        val api = SearchApi(mockTransport(MockEngine {
            respondJson("""{"code":200,"result":{"playlists":[{"id":9,"name":"List","trackCount":1001,"creator":{"userId":42,"nickname":"Me"}}],"playlistCount":1001,"hasMore":true}}""")
        }), testSession(), local.salt.netease.ncmapi.api.InMemorySearchHistoryStore())
        val result = api.search("salt", SearchType.PLAYLIST, 50, 50) as SearchResults.Playlists
        assertTrue(result.hasMore)
        assertEquals(1001, result.playlistCount)
        assertEquals(9L, result.items.single().id)
    }

    @Test
    fun playlistDetailLoadsEveryTrackBeyondOneThousand() = runTest {
        val ids = (1L..1001L).toList()
        var metadataCalls = 0
        var batchCalls = 0
        val engine = MockEngine { request ->
            val path = request.url.toString()
            when {
                path.contains("playlist/detail") -> {
                    metadataCalls++
                    val trackIds = ids.joinToString(",") { """{"id":$it}""" }
                    respondJson("""{"code":200,"playlist":{"id":1,"name":"Large","trackCount":1001,"trackIds":[$trackIds],"tracks":[]}}""")
                }
                path.contains("song/detail") -> {
                    batchCalls++
                    val requested = when (batchCalls) {
                        1 -> ids.take(500)
                        2 -> ids.drop(500).take(500)
                        else -> ids.drop(1000)
                    }
                    val songs = requested.joinToString(",") { """{"id":$it,"name":"S$it"}""" }
                    respondJson("""{"code":200,"songs":[$songs],"privileges":[]}""")
                }
                else -> error("Unexpected $path")
            }
        }
        val api = PlaylistApi(mockTransport(engine), SongApi(mockTransport(engine)))
        val detail = api.detail(1)
        assertEquals(1001, detail.tracks.size)
        assertEquals(1, metadataCalls)
        assertEquals(3, batchCalls)
    }

    @Test
    fun failedCookieValidationRestoresPreviousAccountWithNewGeneration() = runTest {
        val session = testSession()
        val api = AccountApi(mockTransport(MockEngine {
            respondJson("""{"code":401,"message":"bad cookie"}""")
        }), session)
        val previousGeneration = session.state.value.generation
        val error = runCatching { api.loginWithCookie("token-B") }.exceptionOrNull()
        assertTrue(error is NcmException)
        assertEquals("token-A", session.store.load()?.cookies?.get("MUSIC_U"))
        assertTrue(session.state.value.generation > previousGeneration)
    }

    @Test
    fun audioFallbackPreservesRequestedLevelAndExpiry() = runTest {
        val responses = ArrayDeque(
            listOf(
                """{"code":200,"data":[{"id":7,"url":null,"code":404}]}""",
                """{"code":200,"data":[{"id":7,"url":"https://audio.test/file","code":200,"level":"exhigh","type":"flac","br":320000,"expi":1200}]}""",
            ),
        )
        val api = AudioApi(mockTransport(MockEngine {
            respondJson(responses.removeFirst())
        }))
        val source = api.urlWithFallback(7, AudioLevel.LOSSLESS)
        assertEquals(AudioLevel.LOSSLESS, source.requestedLevel)
        assertEquals("exhigh", source.level)
        assertEquals(1200L, source.expiSeconds)
        assertTrue(source.completePlaybackGranted)
    }

    @Test
    fun searchHistoryCanRemoveOneKeyword() = runTest {
        val store = local.salt.netease.ncmapi.api.InMemorySearchHistoryStore()
        store.add(42, 1, "first")
        store.add(42, 1, "second")
        store.remove(42, 1, "first")
        assertEquals(listOf("second"), store.observe(42, 1).first().map { it.keyword })
    }

    @Test
    fun businessAuthenticationErrorIsNotAnEmptyRecommendation() = runTest {
        val api = RecommendApi(mockTransport(MockEngine {
            respondJson("""{"code":301,"message":"expired"}""")
        }))
        val error = runCatching { api.dailySongs() }.exceptionOrNull()
        assertTrue(error is NcmException)
        assertEquals(NcmException.Kind.AUTHENTICATION, (error as NcmException).kind)
    }

    @Test
    fun enhancedLyricsExposeYrcTranslationAndRomanization() = runTest {
        val api = LyricApi(mockTransport(MockEngine {
            respondJson("""{"code":200,"yrc":{"lyric":"[0,100]word","version":1},"ytlrc":{"lyric":"translation"},"yromalrc":{"lyric":"roman"}}""")
        }))
        val lyric = api.getEnhanced(7)
        assertEquals("[0,100]word", lyric.yrc)
        assertEquals("translation", lyric.yrcTranslated)
        assertEquals("roman", lyric.yrcRomanized)
    }

    @Test
    fun qrLoginTransitionsFromChallengeToConfirmedAccount() = runTest {
        val session = AccountSession(local.salt.netease.ncmapi.session.InMemorySessionStore())
        val calls = ArrayDeque(
            listOf(
                """{"code":200,"unikey":"qr-key"}""",
                """{"code":803,"cookie":"MUSIC_U=token-A; __csrf=csrf-A"}""",
                """{"code":200,"account":{"id":42},"profile":{"userId":42,"nickname":"User","vipType":1}}""",
            ),
        )
        val api = AccountApi(mockTransport(MockEngine {
            respondJson(calls.removeFirst())
        }), session)
        val challenge = api.createQrChallenge()
        assertEquals("qr-key", challenge.key)
        val poll = api.pollQr(challenge)
        assertEquals(QrStatus.CONFIRMED, poll.status)
        val profile = api.profile()
        assertEquals(42L, profile.accountId)
        assertTrue(session.state.value.loggedIn)
    }

    @Test
    fun pagedPlaylistDoesNotDownloadWholeDetail() = runTest {
        val ids = (1L..1001L).toList()
        var metadataCalls = 0
        var batchCalls = 0
        val engine = MockEngine { request ->
            val path = request.url.toString()
            when {
                path.contains("playlist/detail") -> {
                    metadataCalls++
                    val trackIds = ids.joinToString(",") { """{"id":$it}""" }
                    respondJson("""{"code":200,"playlist":{"id":1,"name":"Large","trackCount":1001,"trackIds":[$trackIds],"tracks":[]}}""")
                }
                path.contains("song/detail") -> {
                    batchCalls++
                    val songs = ids.drop(500).take(500).joinToString(",") { """{"id":$it,"name":"S$it"}""" }
                    respondJson("""{"code":200,"songs":[$songs],"privileges":[]}""")
                }
                else -> error("Unexpected $path")
            }
        }
        val api = PlaylistApi(mockTransport(engine), SongApi(mockTransport(engine)))
        val page = api.page(1, 500, 500)
        assertEquals(500, page.songs.size)
        assertEquals(1000, page.nextOffset)
        assertEquals(1, metadataCalls)
        assertEquals(1, batchCalls)
    }

    @Test
    fun oversizedResponseIsRejected() = runTest {
        val large = buildString(16 * 1024 * 1024 + 100) { append('a') }
        val api = RecommendApi(mockTransport(MockEngine {
            respondJson(large)
        }))
        val error = runCatching { api.dailySongs() }.exceptionOrNull()
        assertTrue(error is NcmException)
        assertEquals(NcmException.Kind.DECODE, (error as NcmException).kind)
    }
}

private fun MockRequestHandleScope.respondJson(text: String) = respond(
    content = text,
    headers = headersOf(HttpHeaders.ContentType, ContentType.Application.Json.toString()),
)
