package local.salt.netease.ncmapi

import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpMethod
import io.ktor.http.headersOf
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import local.salt.netease.ncmapi.api.AccountApi
import local.salt.netease.ncmapi.api.AudioApi
import local.salt.netease.ncmapi.api.LyricApi
import local.salt.netease.ncmapi.api.RecommendApi
import local.salt.netease.ncmapi.api.SearchApi
import local.salt.netease.ncmapi.api.SongApi
import local.salt.netease.ncmapi.api.UnsupportedPlaybackReportGateway
import local.salt.netease.ncmapi.api.UserActionApi
import local.salt.netease.ncmapi.api.InMemorySearchHistoryStore
import local.salt.netease.ncmapi.error.NcmException
import local.salt.netease.ncmapi.model.AudioLevel
import local.salt.netease.ncmapi.model.QrLoginEvent
import local.salt.netease.ncmapi.model.QrChallenge
import local.salt.netease.ncmapi.model.QrStatus
import local.salt.netease.ncmapi.model.SearchResults
import local.salt.netease.ncmapi.model.SearchType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.test.assertFailsWith

class ApiMappingTest {
    @Test fun nativeLyricFallbackOnlyFollowsSuccessfulEmptyResponse() = runTest {
        val anon = local.salt.netease.ncmapi.session.SessionInfo()
        val paths = mutableListOf<String>()
        val api = LyricApi(mockTransport(MockEngine { request ->
            paths += request.url.encodedPath
            if (paths.size == 1) respond("""{"code":200,"lrc":{"lyric":"[00:01] "}}""")
            else respond("""{"code":200,"yrc":{"lyric":"[1300,100](1300,100,0)fixture"}}""")
        }))
        assertEquals("[1300,100](1300,100,0)fixture", api.getForSession(7, anon).yrc)
        assertEquals(listOf("/weapi/song/lyric", "/weapi/song/lyric/v1"), paths)
        for (status in listOf(403, 429)) {
            var count = 0
            val denied = LyricApi(mockTransport(MockEngine {
                count++
                respond("""{"code":$status}""")
            }))
            assertFailsWith<NcmException> { denied.getForSession(7, anon) }
            assertEquals(1, count)
        }
    }

    @Test fun sparseAlbumFieldsResolveOnlyCompatibleArtwork() = runTest {
        val songs = RecommendApi(mockTransport(MockEngine {
            respond("""{"code":200,"data":{"dailySongs":[
                {"id":9,"al":{"id":7,"picUrl":"null"},"album":{"id":7,"picUrl":"//p2.music.126.net/a.jpg"}},
                {"id":10,"al":{"id":8},"album":{"id":7,"picUrl":"//p2.music.126.net/b.jpg"}},
                {"id":11,"al":{"picUrl":"null","blurPicUrl":"//p2.music.126.net/c.jpg"}}
            ]}}""")
        })).dailySongs()
        assertEquals("https://p2.music.126.net/a.jpg", songs[0].album?.pictureUrl)
        assertNull(songs[1].album?.pictureUrl)
        assertEquals("https://p2.music.126.net/c.jpg", songs[2].album?.pictureUrl)
    }

    @Test fun metadataOnlyEnhancedLyricsAllowPlainTimedFallback() = runTest {
        val api = LyricApi(mockTransport(MockEngine { request ->
            if (request.url.encodedPath.endsWith("/v1")) respond(
                """{"code":200,"lrc":{"lyric":"[00:00.000] "},"yrc":{"lyric":"{metadata}"}}""")
            else respond("""{"code":200,"lrc":{"lyric":"[00:01]fixture"}}""")
        }))
        assertEquals("[00:01]fixture", api.getEnhanced(7).original)
    }

    @Test
    fun dailyAndFmCoversCanLoadWithoutCleartextTraffic() = runTest {
        val api = RecommendApi(mockTransport(MockEngine { request ->
            when (request.url.encodedPath) {
                "/weapi/v3/discovery/recommend/songs" -> respond(
                    """{"code":200,"data":{"dailySongs":[
                    {"id":1,"al":{"picUrl":"http://p1.music.126.net/a%2Fb.jpg?param=120y120"}},
                    {"id":3,"name":"root","picUrl":"//p3.music.126.net/root.jpg","album":"Root album"},
                    {"id":4,"picUrl":"https://p4.music.126.net/fallback.jpg","al":{"name":"Nested"}}
                    ]}}""",
                )
                "/weapi/v1/radio/get" -> respond(
                    """{"code":200,"data":[{"id":2,"album":{"picUrl":"","blurPicUrl":"//p2.music.126.net/fm.jpg"}}]}""",
                )
                else -> error("unexpected route")
            }
        }))
        val daily = api.dailySongs()
        assertEquals("https://p1.music.126.net/a%2Fb.jpg?param=120y120",
            daily[0].album?.pictureUrl)
        assertEquals("https://p3.music.126.net/root.jpg", daily[1].album?.pictureUrl)
        assertEquals("Root album", daily[1].album?.name)
        assertEquals("https://p4.music.126.net/fallback.jpg", daily[2].album?.pictureUrl)
        assertEquals("Nested", daily[2].album?.name)
        assertEquals("https://p2.music.126.net/fm.jpg", api.personalFm().single().album?.pictureUrl)
    }

    @Test
    fun enhancedLyricsFallBackToLrcOnlyWhenUnavailable() = runTest {
        val paths = mutableListOf<String>()
        val api = LyricApi(mockTransport(MockEngine { request ->
            paths += request.url.encodedPath
            if (paths.size == 1) respond("""{"code":404}""")
            else respond("""{"code":200,"lrc":{"lyric":"[00:01]ok"}}""")
        }))
        assertEquals("[00:01]ok", api.getEnhanced(7).original)
        assertEquals(listOf("/weapi/song/lyric/v1", "/weapi/song/lyric"), paths)
    }

    @Test
    fun enhancedLyricsDoNotRetryPermissionFailures() = runTest {
        var calls = 0
        val api = LyricApi(mockTransport(MockEngine { calls++; respond("""{"code":403}""") }))
        assertFailsWith<NcmException> { api.getEnhanced(7) }
        assertEquals(1, calls)
    }

    @Test
    fun allFourSearchTypesSuggestionsAndHotAreMapped() = runTest {
        val transport = mockTransport(MockEngine { request ->
            when (request.url.encodedPath) {
                "/weapi/search/get" -> respond(
                    """
                    {"code":200,"result":{"hasMore":true,"songCount":1,"albumCount":1,
                    "artistCount":1,"playlistCount":1,
                    "songs":[{"id":1,"name":"s"}],
                    "albums":[{"id":2,"name":"a","size":9}],
                    "artists":[{"id":3,"name":"r","albumSize":4}],
                    "playlists":[{"id":4,"name":"p","trackCount":8}]}}
                    """.trimIndent(),
                )
                "/weapi/search/suggest/keyword" -> respond(
                    """{"code":200,"result":{"allMatch":[{"keyword":"suggest","type":1000}]}}""",
                )
                "/weapi/hotsearchlist/get" -> respond(
                    """{"code":200,"data":[{"searchWord":"hot","score":123,"content":"c"}]}""",
                )
                else -> error("unexpected ${request.url.encodedPath}")
            }
        })
        val api = SearchApi(transport, testSession(), InMemorySearchHistoryStore())
        assertTrue(api.search("x", SearchType.SONG) is SearchResults.Songs)
        assertTrue(api.search("x", SearchType.ALBUM) is SearchResults.Albums)
        assertTrue(api.search("x", SearchType.ARTIST) is SearchResults.Artists)
        val playlists = api.search("x", SearchType.PLAYLIST) as SearchResults.Playlists
        assertEquals(4, playlists.items.single().id)
        assertEquals(SearchType.PLAYLIST, api.suggestions("x").single().type)
        assertEquals(123L, api.hotSearches().single().score)
        transport.close()
    }

    @Test
    fun songPrivilegeAudioAndLyricFieldsArePreserved() = runTest {
        val transport = mockTransport(MockEngine { request ->
            when (request.url.encodedPath) {
                "/weapi/v3/song/detail" -> respond(
                    """
                    {"code":200,"songs":[{"id":7,"name":"song","dt":23000,"fee":8,
                    "ar":[{"id":1,"name":"artist"}],"al":{"id":2,"name":"album","picUrl":"pic"}}],
                    "privileges":[{"id":7,"fee":8,"payed":1,"maxBr":999000,
                    "playMaxBr":320000,"downloadMaxBr":999000,"flag":4,"st":0}]}
                    """.trimIndent(),
                )
                "/weapi/song/enhance/player/url/v1" -> respond(
                    """
                    {"code":200,"data":[
                    {"id":7,"url":"https://audio.test/7","level":"lossless","br":1411000,
                    "size":123456,"type":"flac","md5":"abc","fee":8,"payed":1,"time":23000,
                    "freeTrialInfo":{"start":0,"end":30},"code":200},
                    {"id":8,"url":null,"level":"standard","br":0,"size":0,"type":"mp3","code":404}]}
                    """.trimIndent(),
                )
                "/weapi/song/lyric" -> respond(
                    """{"code":200,"lrc":{"lyric":"[00:00]a","version":1},
                    "tlyric":{"lyric":"[00:00]b","version":2},
                    "romalrc":{"lyric":"[00:00]c","version":3}}""",
                )
                else -> error("unexpected ${request.url.encodedPath}")
            }
        })
        val song = SongApi(transport).detail(7)
        assertEquals("artist", song.artists.single().name)
        assertEquals("album", song.album?.name)
        assertEquals(999000L, song.privilege?.maxBitrate)
        assertEquals(320000L, song.privilege?.playMaxBitrate)

        assertEquals(
            listOf("standard", "higher", "exhigh", "lossless", "hires", "jyeffect", "sky", "jymaster", "dolby"),
            AudioLevel.entries.map { it.wireValue },
        )
        val audio = AudioApi(transport).urls(listOf(7, 8), AudioLevel.HIRES)
        assertEquals(AudioLevel.HIRES, audio[7]?.requestedLevel)
        assertEquals("lossless", audio[7]?.level)
        assertEquals(1411000L, audio[7]?.bitrate)
        assertEquals("flac", audio[7]?.format)
        assertEquals(30, audio[7]?.freeTrialInfo?.endSeconds)
        assertFalse(audio.getValue(8).playable)
        assertNull(audio[8]?.url)

        val lyric = LyricApi(transport).get(7)
        assertEquals("[00:00]b", lyric.translated)
        assertEquals(3, lyric.romanizedVersion)
        transport.close()
    }

    @Test
    fun qrLoginUsesRealSequenceAndBindsProfile() = runTest {
        var polls = 0
        val sessions = testSession(accountId = null, generation = 0, musicU = "old")
        val transport = mockTransport(MockEngine { request ->
            when (request.url.encodedPath) {
                "/weapi/login/qrcode/unikey/" -> {
                    assertEquals(HttpMethod.Post, request.method)
                    assertFalse(request.headers[HttpHeaders.Cookie].orEmpty().contains("MUSIC_U"))
                    respond("""{"code":200,"unikey":"qr-key"}""",
                        headers = headersOf(HttpHeaders.SetCookie, "NMTID=anon; Path=/; HttpOnly"))
                }
                "/api/login/qrcode/client/login" -> {
                    assertEquals(HttpMethod.Get, request.method)
                    assertEquals("qr-key", request.url.parameters["key"])
                    assertEquals("1", request.url.parameters["type"])
                    val cookies = request.headers[HttpHeaders.Cookie].orEmpty()
                    assertTrue(cookies.contains("NMTID=anon"))
                    assertFalse(cookies.contains("MUSIC_U"))
                    val code = when (polls++) { 0 -> 801; 1 -> 802; else -> 803 }
                    respond(
                        """{"code":$code,"message":"status"}""",
                        headers = io.ktor.http.headersOf(
                            io.ktor.http.HttpHeaders.SetCookie,
                            if (code == 803) "MUSIC_U=qr-token; Path=/; HttpOnly" else "NMTID=anon; Path=/",
                        ),
                    )
                }
                "/weapi/nuser/account/get/" -> respond(
                    """{"code":200,"account":{"id":99,"vipType":11},
                    "profile":{"userId":99,"nickname":"tester","avatarUrl":"avatar","followeds":5}}""",
                )
                else -> error("unexpected ${request.url.encodedPath}")
            }
        }, sessions = sessions)
        val events = withContext(Dispatchers.Default.limitedParallelism(1)) {
            AccountApi(transport, sessions).qrLogin(1, 1_000).toList()
        }
        assertTrue(events.first() is QrLoginEvent.Created)
        assertEquals(
            listOf(QrStatus.WAITING, QrStatus.SCANNED, QrStatus.CONFIRMED),
            events.filterIsInstance<QrLoginEvent.Progress>().map { it.poll.status },
        )
        assertEquals(99, (events.last() as QrLoginEvent.LoggedIn).profile.accountId)
        assertEquals("qr-token", sessions.store.load()?.cookies?.get("MUSIC_U"))
        assertEquals(99L, sessions.state.value.accountId)
        transport.close()
    }

    @Test
    fun qrRejectionDoesNotReplaceSessionOrRetry() = runTest {
        val sessions = testSession()
        val before = sessions.store.load()
        var calls = 0
        val transport = mockTransport(MockEngine {
            calls++
            respond("""{"code":8821}""", headers = headersOf(HttpHeaders.SetCookie, "MUSIC_U=ignored"))
        }, sessions)
        val error = assertFailsWith<NcmException> {
            AccountApi(transport, sessions).pollQr(QrChallenge("qr-key", "unused"))
        }
        assertEquals(8821, error.businessCode)
        assertEquals(1, calls)
        assertEquals(before, sessions.store.load())
        transport.close()
    }

    @Test
    fun qrReadsNestedFieldsAndEncodesQueryOnce() = runTest {
        val sessions = testSession()
        val transport = mockTransport(MockEngine { request ->
            if (request.url.encodedPath.contains("unikey")) {
                respond("""{"code":200,"data":{"unikey":"qr+&/="}}""")
            } else {
                assertEquals("qr+&/=", request.url.parameters["key"])
                respond("""{"data":{"code":800}}""")
            }
        }, sessions)
        val api = AccountApi(transport, sessions)
        assertEquals(QrStatus.EXPIRED, api.pollQr(api.createQrChallenge()).status)
        transport.close()
    }

    @Test
    fun cookieLoginValidatesAgainstProfileEndpoint() = runTest {
        val sessions = testSession(accountId = null, generation = 0, musicU = "old")
        var seenCookie: String? = null
        val transport = mockTransport(MockEngine { request ->
            seenCookie = request.headers[io.ktor.http.HttpHeaders.Cookie]
            respond(
                """{"code":200,"account":{"id":77},
                "profile":{"userId":77,"nickname":"cookie-user"}}""",
            )
        }, sessions = sessions)
        val profile = AccountApi(transport, sessions).loginWithCookie("MUSIC_U=cookie-token; __csrf=c")
        assertEquals("cookie-user", profile.nickname)
        assertTrue(seenCookie.orEmpty().contains("MUSIC_U=cookie-token"))
        assertFalse(seenCookie.orEmpty().contains("MUSIC_U=old"))
        transport.close()
    }

    @Test
    fun playbackReportingUnsupportedIsExplicit() = runTest {
        val transport = mockTransport(MockEngine { error("network must not be called") })
        val reportError = assertFailsWith<NcmException> {
            UserActionApi(transport, UnsupportedPlaybackReportGateway).reportPlayback(
                local.salt.netease.ncmapi.api.PlaybackReport(1, 1000, 1234),
            )
        }
        assertEquals(NcmException.Kind.UNSUPPORTED, reportError.kind)
        transport.close()
    }
}
