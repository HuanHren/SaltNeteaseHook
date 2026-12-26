package local.salt.netease.ncmapi.api

import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import local.salt.netease.ncmapi.internal.albumFrom
import local.salt.netease.ncmapi.internal.artistFrom
import local.salt.netease.ncmapi.model.PlaylistCategory
import local.salt.netease.ncmapi.model.RankingSummary
import local.salt.netease.ncmapi.model.RankingTrackPreview
import local.salt.netease.ncmapi.model.ArtistRanking
import local.salt.netease.ncmapi.model.StylePreference
import local.salt.netease.ncmapi.model.DiscoveryPage
import local.salt.netease.ncmapi.model.Album
import local.salt.netease.ncmapi.internal.array
import local.salt.netease.ncmapi.internal.long
import local.salt.netease.ncmapi.internal.int
import local.salt.netease.ncmapi.internal.bool
import local.salt.netease.ncmapi.model.HeartModeEntry
import local.salt.netease.ncmapi.model.DiscoveryBanner
import local.salt.netease.ncmapi.model.MusicStyle
import local.salt.netease.ncmapi.internal.obj
import local.salt.netease.ncmapi.internal.objects
import local.salt.netease.ncmapi.internal.playlistFrom
import local.salt.netease.ncmapi.internal.songFrom
import local.salt.netease.ncmapi.internal.string
import local.salt.netease.ncmapi.model.Capability
import local.salt.netease.ncmapi.model.PlaylistBrief
import local.salt.netease.ncmapi.model.RoamingMode
import local.salt.netease.ncmapi.model.Song
import local.salt.netease.ncmapi.transport.NcmRequest
import local.salt.netease.ncmapi.transport.NcmTransport
import local.salt.netease.ncmapi.transport.RequestCrypto
import local.salt.netease.ncmapi.transport.SessionMode

public class RecommendApi internal constructor(private val transport: NcmTransport) {
    public suspend fun dailySongs(): List<Song> {
        val response = transport.request(NcmRequest("/weapi/v3/discovery/recommend/songs"))
        return parseDaily(response.body)
    }

    public suspend fun refreshDailySongs(): List<Song> = parseDaily(
        transport.request(NcmRequest("/weapi/v3/discovery/recommend/songs",
            mapOf("afresh" to true), maxRetries = 0)).body,
    )

    private fun parseDaily(body: JsonObject): List<Song> {
        val data = body.obj("data") ?: body
        val reasons = data.objects("recommendReasons").associateBy(
            { it.long("songId") },
            { it.string("reason").orEmpty() },
        )
        return data.objects("dailySongs").map { songFrom(it, recommendReason = reasons[it.long("id")]) }.validSongs()
    }

    public suspend fun dailyPlaylists(): List<PlaylistBrief> {
        val response = transport.request(NcmRequest("/weapi/v1/discovery/recommend/resource",
            sessionMode = SessionMode.OPTIONAL))
        return response.body.objects("recommend").map(::playlistFrom)
    }

    public suspend fun topPlaylists(limit: Int = 30): List<PlaylistBrief> {
        val response = transport.request(
            NcmRequest("/weapi/top/playlist", mapOf("limit" to limit.toString(), "order" to "hot"),
                sessionMode = SessionMode.OPTIONAL),
        )
        return response.body.objects("playlists").map(::playlistFrom)
    }

    public suspend fun rankings(): List<PlaylistBrief> {
        val response = transport.request(
            NcmRequest("/weapi/toplist", sessionMode = SessionMode.OPTIONAL),
        )
        return response.body.objects("list").map(::rankingPlaylistFrom)
    }

    public suspend fun personalFm(): List<Song> {
        val response = transport.request(NcmRequest("/weapi/v1/radio/get", maxRetries = 0))
        val values = response.body.array("data").orEmpty()
        return values.mapNotNull { element ->
            (element as? kotlinx.serialization.json.JsonObject)?.let { songFrom(it) }
        }.validSongs()
    }

    /** User-confirmed FM trash feedback with the actual host-reported playhead position. */
    public suspend fun trashFmSong(id: Long, positionSeconds: Long, scope: local.salt.netease.ncmapi.session.SessionInfo) {
        require(id > 0 && positionSeconds > 0 && scope.loggedIn && scope.accountId != null)
        transport.request(NcmRequest("/weapi/radio/trash/add",
            mapOf("songId" to id.toString(), "alg" to "RT", "time" to positionSeconds),
            maxRetries = 0, expectedAccountId = scope.accountId, expectedGeneration = scope.generation))
    }

    public val privateRoamingCapability: Capability = Capability.SUPPORTED

    public suspend fun privateRoaming(
        mode: RoamingMode = RoamingMode.DEFAULT,
        subMode: String? = null,
        limit: Int = 3,
    ): List<Song> {
        require(limit in 1..3) { "Roaming batches are limited to 1..3 songs" }
        val normalizedSubMode = subMode?.trim()?.uppercase()?.takeIf { it.isNotEmpty() }
        require(normalizedSubMode == null || normalizedSubMode.matches(Regex("[A-Z0-9_]{1,32}")))
        if (mode == RoamingMode.SCENE_RCMD) {
            require(normalizedSubMode != null) { "SCENE_RCMD requires subMode" }
        } else {
            require(normalizedSubMode == null) { "subMode is only valid for SCENE_RCMD" }
        }
        val data = mutableMapOf<String, Any>(
            "mode" to mode.wireValue,
            "limit" to limit.toString(),
        )
        normalizedSubMode?.let { data["subMode"] = it }
        val response = transport.request(
            NcmRequest(
                path = "/api/v1/radio/get",
                data = data,
                sessionMode = SessionMode.REQUIRED,
                crypto = RequestCrypto.EAPI,
                // A response may already have advanced this account's roaming batch.
                maxRetries = 0,
            ),
        )
        return response.body.array("data").orEmpty().mapNotNull { element ->
            (element as? kotlinx.serialization.json.JsonObject)?.let(::songFrom)
        }.filter { it.id > 0L }.distinctBy { it.id }
    }

    public suspend fun historyDates(): List<String> {
        val body = transport.request(NcmRequest("/weapi/discovery/recommend/songs/history/recent")).body
        val dates = body.obj("data")?.array("dates") ?: body.array("data") ?: body.array("dates")
        return dates.orEmpty().mapNotNull { (it as? JsonPrimitive)?.contentOrNull }
            .filter { validDate(it) }.distinct()
    }

    public suspend fun historySongs(date: String): List<Song> {
        require(validDate(date))
        val body = transport.request(NcmRequest("/weapi/discovery/recommend/songs/history/detail",
            mapOf("date" to date))).body
        val data = body.obj("data") ?: body
        return data.objects("songs").ifEmpty {
            data.objects("dailySongs")
        }.map(::songFrom).validSongs()
    }

    /** Only call after explicit confirmation. A transport failure is never retried automatically. */
    public suspend fun dislikeDailySong(id: Long, expectedAccountId: Long? = null, expectedGeneration: Long? = null): Song? {
        require(id > 0)
        val body = transport.request(NcmRequest("/weapi/v2/discovery/recommend/dislike",
            mapOf("resId" to id.toString(), "resType" to 4, "sceneType" to 1),
            maxRetries = 0, expectedAccountId = expectedAccountId, expectedGeneration = expectedGeneration)).body
        return body.obj("data")?.let(::songFrom)?.takeIf { it.id > 0 }
    }

    public suspend fun similarSongs(id: Long, limit: Int = 30, offset: Int = 0): List<Song> {
        require(id > 0 && limit in 1..50 && offset >= 0)
        return transport.request(NcmRequest("/weapi/v1/discovery/simiSong",
            mapOf("songid" to id.toString(), "limit" to limit, "offset" to offset),
            sessionMode = SessionMode.OPTIONAL)).body.objects("songs").map(::songFrom).validSongs()
    }

    public suspend fun newSongs(area: Int = 0): List<Song> {
        require(area in setOf(0, 7, 96, 8, 16))
        return transport.request(NcmRequest("/weapi/v1/discovery/new/songs",
            mapOf("areaId" to area, "total" to true), sessionMode = SessionMode.OPTIONAL))
            .body.objects("data").map(::songFrom).validSongs()
    }

    public suspend fun newAlbums(area: String = "ALL", limit: Int = 30, offset: Int = 0): List<Album> {
        require(area in setOf("ALL", "ZH", "EA", "KR", "JP") && limit in 1..50 && offset >= 0)
        return transport.request(NcmRequest("/weapi/album/new",
            mapOf("area" to area, "limit" to limit, "offset" to offset, "total" to true),
            sessionMode = SessionMode.OPTIONAL)).body.objects("albums").map(::albumFrom)
            .filter { it.id > 0 }.distinctBy { it.id }
    }

    public suspend fun playlistCategories(): List<String> = playlistCatalog().map { it.name }

    public suspend fun playlistCatalog(): List<PlaylistCategory> {
        val body = transport.request(NcmRequest("/api/playlist/catalogue", sessionMode = SessionMode.OPTIONAL,
            crypto = RequestCrypto.EAPI)).body
        val groups = body.obj("categories")
        return body.objects("sub").mapNotNull { entry ->
            val name = entry.string("name")?.takeIf { it.isNotBlank() } ?: return@mapNotNull null
            PlaylistCategory(name, entry.int("category")?.let { groups?.string(it.toString()) })
        }.distinctBy { it.name }
    }

    public suspend fun rankingSummaries(): List<RankingSummary> =
        transport.request(NcmRequest("/weapi/toplist/detail", sessionMode = SessionMode.OPTIONAL))
            .body.objects("list").map { item ->
                val playlist = rankingPlaylistFrom(item)
                RankingSummary(playlist, playlist.rankingUpdateFrequency)
            }
            .filter { it.playlist.id > 0 }.distinctBy { it.playlist.id }

    private fun rankingPlaylistFrom(item: JsonObject): PlaylistBrief = playlistFrom(item).copy(
        rankingPreview = item.array("tracks").orEmpty().take(3).mapIndexedNotNull { index, value ->
            val track = value as? JsonObject ?: return@mapIndexedNotNull null
            val title = (track["first"] as? kotlinx.serialization.json.JsonPrimitive)
                ?.takeIf { it.isString }?.content?.takeIf { it.isNotBlank() }
                ?: return@mapIndexedNotNull null
            RankingTrackPreview(index + 1, title, (track["second"] as? kotlinx.serialization.json.JsonPrimitive)
                ?.takeIf { it.isString }?.content?.takeIf { it.isNotBlank() })
        },
        rankingUpdateFrequency = item.string("updateFrequency")?.takeIf { it.isNotBlank() },
        rankingRecommended = item.bool("opRecommend"),
        rankingToplistType = item.string("ToplistType")?.takeIf { it in setOf("S", "N", "O", "H") },
    )

    public suspend fun artistRankings(region: Int = 1): List<ArtistRanking> {
        require(region in 1..4)
        return transport.request(NcmRequest("/weapi/toplist/artist",
            mapOf("type" to region, "limit" to 100, "offset" to 0, "total" to true),
            sessionMode = SessionMode.OPTIONAL)).body.obj("list")?.objects("artists").orEmpty()
            .mapIndexed { index, artist -> ArtistRanking(artistFrom(artist), index + 1, artist.int("lastRank"), artist.long("score")) }
            .filter { it.artist.id > 0 }.distinctBy { it.artist.id }
    }

    public suspend fun stylePreferences(): List<StylePreference> {
        val body = transport.request(NcmRequest("/weapi/tag/my/preference/get")).body
        return body.obj("data")?.objects("tagPreferenceVos").orEmpty().mapNotNull {
            val id = it.long("tagId")?.takeIf { id -> id > 0 } ?: return@mapNotNull null
            StylePreference(id, it.string("tagName"), it.string("ratio"))
        }.distinctBy { it.id }
    }

    public suspend fun categorizedPlaylists(category: String, limit: Int = 30, offset: Int = 0): List<PlaylistBrief> =
        categorizedPlaylistPage(category, limit, offset).items

    public suspend fun categorizedPlaylistPage(category: String, limit: Int = 30, offset: Int = 0): DiscoveryPage<PlaylistBrief> {
        require(category.isNotBlank() && category.length <= 64 && limit in 1..50 && offset >= 0)
        val body = transport.request(NcmRequest("/weapi/playlist/list",
            mapOf("cat" to category, "order" to "hot", "limit" to limit, "offset" to offset, "total" to true),
            sessionMode = SessionMode.OPTIONAL)).body
        val rows = body.objects("playlists")
        val next = (offset.toLong() + rows.size).takeIf { rows.isNotEmpty() && body.bool("more") == true }
        return DiscoveryPage(rows.map(::playlistFrom).filter { it.id > 0 }.distinctBy { it.id }, next)
    }

    public suspend fun qualityTags(): List<String> =
        transport.request(NcmRequest("/weapi/playlist/highquality/tags",
            sessionMode = SessionMode.OPTIONAL)).body.objects("tags").mapNotNull { it.string("name") }
            .filter { it.isNotBlank() }.distinct()

    public suspend fun highQualityPlaylists(category: String, limit: Int = 30, before: Long = 0): List<PlaylistBrief> =
        highQualityPlaylistPage(category, limit, before).items

    public suspend fun highQualityPlaylistPage(category: String, limit: Int = 30, before: Long = 0): DiscoveryPage<PlaylistBrief> {
        require(category.isNotBlank() && category.length <= 64 && limit in 1..50 && before >= 0)
        val body = transport.request(NcmRequest("/weapi/playlist/highquality/list",
            mapOf("cat" to category, "limit" to limit, "lasttime" to before, "total" to true),
            sessionMode = SessionMode.OPTIONAL)).body
        val rows = body.objects("playlists")
        val next = body.long("lasttime")?.takeIf { it > 0 && it != before && rows.isNotEmpty() && body.bool("more") == true }
        return DiscoveryPage(rows.map(::playlistFrom).filter { it.id > 0 }.distinctBy { it.id }, next)
    }

    public suspend fun followedArtistSongs(): List<Song> {
        val body = transport.request(NcmRequest("/api/sub/artist/new/works/song/playall",
            crypto = RequestCrypto.EAPI)).body
        val data = body.obj("data")
        return (data?.objects("songs") ?: body.objects("songs")).map(::songFrom).validSongs()
    }

    public suspend fun banners(): List<DiscoveryBanner> =
        transport.request(NcmRequest("/api/v2/banner/get", mapOf("clientType" to "android"),
            sessionMode = SessionMode.OPTIONAL, crypto = RequestCrypto.EAPI)).body.objects("banners")
            .map { DiscoveryBanner(
                title = it.string("typeTitle").orEmpty(),
                imageUrl = (it.string("imageUrl") ?: it.string("pic"))?.takeIf { url -> url.startsWith("https://") },
                targetId = it.long("targetId")?.takeIf { id -> id > 0 },
                targetType = it.int("targetType"),
            ) }.filter { it.title.isNotBlank() || it.imageUrl != null }

    public suspend fun styles(): List<MusicStyle> {
        val body = transport.request(NcmRequest("/weapi/tag/list/get",
            sessionMode = SessionMode.OPTIONAL)).body
        fun collect(entries: List<JsonObject>, depth: Int = 0): List<MusicStyle> {
            if (depth >= 5) return emptyList()
            return entries.flatMap { item ->
                val id = item.long("tagId")
                val name = item.string("tagName")
                val nested = item.objects("childrenTags").ifEmpty { item.objects("children") }
                listOfNotNull(if (id != null && id > 0 && !name.isNullOrBlank()) MusicStyle(id, name) else null) +
                    collect(nested, depth + 1)
            }
        }
        return collect(body.objects("data").ifEmpty { body.obj("data")?.objects("tags").orEmpty() })
            .distinctBy { it.id }
    }

    public suspend fun styleSongs(id: Long, cursor: Long = 0, size: Int = 20): List<Song> =
        styleSongPage(id, cursor, size).items

    public suspend fun styleSongPage(id: Long, cursor: Long = 0, size: Int = 20): DiscoveryPage<Song> {
        require(id > 0 && cursor >= 0 && size in 1..50)
        val body = transport.request(NcmRequest("/weapi/style-tag/home/song",
            mapOf("tagId" to id, "cursor" to cursor, "size" to size, "sort" to 0),
            sessionMode = SessionMode.OPTIONAL)).body
        val data = body.obj("data")
        val rows = data?.objects("songs").orEmpty()
        val page = data?.obj("page")
        val next = page?.long("cursor")?.takeIf { it > 0 && it != cursor && rows.isNotEmpty() && page?.bool("more") == true }
        return DiscoveryPage(rows.map(::songFrom).validSongs(), next)
    }

    /**
     * Explicit request for smart-playback suggestions for a real playlist and seed.
     * A failed or unsupported batch is not automatically retried or replaced with FM.
     */
    public suspend fun heartMode(playlistId: Long, seedSongId: Long, expectedAccountId: Long? = null, expectedGeneration: Long? = null): List<HeartModeEntry> {
        require(playlistId > 0 && seedSongId > 0)
        val body = transport.request(NcmRequest(
            "/api/playmode/intelligence/list",
            mapOf("songId" to seedSongId.toString(), "playlistId" to playlistId.toString(),
                "startMusicId" to seedSongId.toString(), "type" to "fromPlayOne", "count" to 1),
            crypto = RequestCrypto.EAPI, maxRetries = 0,
            expectedAccountId = expectedAccountId, expectedGeneration = expectedGeneration,
        )).body
        return body.objects("data").mapNotNull { entry ->
            val song = entry.obj("songInfo")?.let(::songFrom) ?: return@mapNotNull null
            if (song.id <= 0 || song.name.isBlank() ||
                entry.long("id")?.let { it != song.id } == true) return@mapNotNull null
            HeartModeEntry(song, entry.bool("recommended"))
        }.distinctBy { it.song.id }.take(150)
    }

    private fun validDate(date: String): Boolean {
        if (!date.matches(Regex("[0-9]{4}-[0-9]{2}-[0-9]{2}"))) return false
        return runCatching {
            java.text.SimpleDateFormat("yyyy-MM-dd", java.util.Locale.ROOT).apply {
                isLenient = false
            }.parse(date) != null
        }.getOrDefault(false)
    }

    private fun List<Song>.validSongs(): List<Song> = filter { it.id > 0 }.distinctBy { it.id }
}
