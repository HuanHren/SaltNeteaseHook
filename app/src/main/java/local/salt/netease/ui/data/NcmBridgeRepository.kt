package local.salt.netease.ui.data

import android.content.Context
import android.content.Intent
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.launch
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import local.salt.netease.ncmapi.NeteaseClient
import local.salt.netease.ncmapi.session.SessionInfo
import local.salt.netease.ncmapi.model.Album
import local.salt.netease.ncmapi.model.Artist
import local.salt.netease.ncmapi.model.AudioLevel
import local.salt.netease.ncmapi.model.PlaylistBrief
import local.salt.netease.ncmapi.model.QrStatus
import local.salt.netease.ncmapi.model.SearchResults
import local.salt.netease.ncmapi.model.Song
import local.salt.netease.ncmapi.error.NcmException
import local.salt.netease.ui.model.AccountUi
import local.salt.netease.ui.model.HandoffUiState
import local.salt.netease.ui.model.PlaylistDetailUi
import local.salt.netease.ui.model.PlaylistUi
import local.salt.netease.ui.model.QrLoginUiState
import local.salt.netease.ui.model.RoamResult
import local.salt.netease.ui.model.SearchPage
import local.salt.netease.ui.model.SearchType
import local.salt.netease.ui.model.SongUi
import local.salt.netease.ui.model.UiSettings

class NcmBridgeRepository private constructor(
    private val appContext: Context,
    private val client: NeteaseClient,
) : BridgeRepository {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val recent = RecentSelectionStore(appContext)
    private val handoffController = HandoffController.get(appContext, client)
    internal fun sharedHandoffController(): HandoffController = handoffController
    private val mutableAccount = MutableStateFlow<AccountUi?>(null)
    override val account: StateFlow<AccountUi?> = mutableAccount.asStateFlow()
    override val accountSessions = client.session.state
    override val handoff: StateFlow<HandoffUiState> = handoffController.state

    init {
        scope.launch {
            runCatching { refreshAccount() }
        }
    }

    override suspend fun trashFmSong(target: local.salt.netease.ui.model.FmTrashTarget) {
        check(captureAccountScope() == target.scope) { "账号已变化，请重新确认" }
        val seconds = checkNotNull(target.positionSeconds(handoff.value)) { "当前播放的 FM 歌曲已变化，请重新确认" }
        client.recommend.trashFmSong(target.song.songId, seconds, target.scope)
    }

    override suspend fun dailySongs(): List<SongUi> = client.recommend.dailySongs().toUi("daily")

    override suspend fun recommendedPlaylists(): List<PlaylistUi> =
        client.recommend.dailyPlaylists().map { it.toUi() }

    override suspend fun rankings(): List<PlaylistUi> =
        client.recommend.rankingSummaries().map { it.playlist.toUi() }

    override suspend fun hotPlaylists(): List<PlaylistUi> =
        client.recommend.topPlaylists().map { it.toUi() }

    override suspend fun personalFm(): List<SongUi> = client.recommend.personalFm().toUi("fm")

    override suspend fun personalRoam(cursor: String?): RoamResult = try {
        RoamResult(supported = true, songs = client.recommend.privateRoaming().toUi("roam:${cursor.orEmpty()}"))
    } catch (cancel: CancellationException) {
        throw cancel
    } catch (error: NcmException) {
        if (error.kind != NcmException.Kind.UNSUPPORTED) throw error
        RoamResult(supported = false, message = ErrorMapper.message(error))
    }

    override suspend fun refreshDailySongs(): List<SongUi> = client.recommend.refreshDailySongs().toUi("daily")

    override suspend fun dislikeDailySong(songId: Long, scope: SessionInfo): SongUi? {
        check(captureAccountScope() == scope) { "账号已变化，请重新确认" }
        return client.recommend.dislikeDailySong(songId, scope.accountId, scope.generation)?.toUi()
    }

    override suspend fun personalRoamMode(
        mode: local.salt.netease.ncmapi.model.RoamingMode,
        scene: String?,
    ): RoamResult = RoamResult(supported = true, songs = client.recommend.privateRoaming(mode, scene).toUi("roam"))

    override suspend fun discoverExtras(
        section: local.salt.netease.ui.model.DiscoverySection,
        selection: String?,
    ): local.salt.netease.ui.model.DiscoveryExtras {
        val api = client.recommend
        val empty = local.salt.netease.ui.model.DiscoveryExtras(section = section, selected = selection)
        return when (section) {
            local.salt.netease.ui.model.DiscoverySection.BANNERS -> empty.copy(banners = api.banners())
            local.salt.netease.ui.model.DiscoverySection.STYLES -> {
                val styles = api.styles()
                val page = selection?.toLongOrNull()?.let { api.styleSongPage(it) }
                empty.copy(
                    choices = styles.map { it.id.toString() },
                    choiceLabels = styles.associate { it.id.toString() to it.name },
                    songs = page?.items?.toUi("style:$selection").orEmpty(),
                    nextCursor = page?.nextCursor,
                )
            }
            local.salt.netease.ui.model.DiscoverySection.STYLE_PREFERENCES -> {
                val styles = api.stylePreferences()
                val selected = selection?.toLongOrNull()?.takeIf { id -> styles.any { it.id == id } }
                val page = selected?.let { api.styleSongPage(it) }
                empty.copy(
                    choices = styles.map { it.id.toString() },
                    choiceLabels = styles.associate { style ->
                        style.id.toString() to listOfNotNull(style.name ?: style.id.toString(), style.ratio).joinToString(" · ")
                    },
                    songs = page?.items?.toUi("preference:$selection").orEmpty(),
                    nextCursor = page?.nextCursor,
                )
            }
            local.salt.netease.ui.model.DiscoverySection.RANKINGS -> {
                val summaries = api.rankingSummaries()
                empty.copy(playlists = summaries.map { it.playlist.toUi() },
                    rankingSummaries = summaries.mapNotNull { entry ->
                        entry.updateFrequency?.let { entry.playlist.id to it }
                    }.toMap())
            }
            local.salt.netease.ui.model.DiscoverySection.ARTIST_RANKINGS -> empty.copy(
                choices = listOf("1", "2", "3", "4"),
                choiceLabels = mapOf("1" to "华语", "2" to "欧美", "3" to "韩国", "4" to "日本"),
                artistRankings = api.artistRankings(selection?.toIntOrNull() ?: 1),
            )
            local.salt.netease.ui.model.DiscoverySection.NEW_SONGS ->
                empty.copy(songs = api.newSongs(selection?.toIntOrNull() ?: 0).toUi("new"),
                    choices = listOf("0", "7", "96", "8", "16"))
            local.salt.netease.ui.model.DiscoverySection.NEW_ALBUMS ->
                empty.copy(albums = api.newAlbums(selection ?: "ALL").map {
                    local.salt.netease.ui.model.AlbumUi(it.id, it.name,
                        it.artists.joinToString(" / ") { artist -> artist.name }, it.pictureUrl, it.size ?: 0)
                }, choices = listOf("ALL", "ZH", "EA", "KR", "JP"))
            local.salt.netease.ui.model.DiscoverySection.CATEGORIES -> {
                val catalog = api.playlistCatalog()
                val page = api.categorizedPlaylistPage(selection ?: "全部")
                empty.copy(choices = (listOf("全部") + catalog.map { it.name }).distinct(),
                    choiceLabels = catalog.associate { it.name to listOfNotNull(it.group, it.name).joinToString(" · ") },
                    playlists = page.items.map { it.toUi() }, nextCursor = page.nextCursor)
            }
            local.salt.netease.ui.model.DiscoverySection.QUALITY -> {
                val page = api.highQualityPlaylistPage(selection ?: "全部")
                empty.copy(choices = (listOf("全部") + api.qualityTags()).distinct(),
                    playlists = page.items.map { it.toUi() }, nextCursor = page.nextCursor)
            }
            local.salt.netease.ui.model.DiscoverySection.FOLLOWED ->
                empty.copy(songs = api.followedArtistSongs().toUi("followed"))
            local.salt.netease.ui.model.DiscoverySection.HISTORY ->
                if (selection == null) empty.copy(choices = api.historyDates())
                else empty.copy(choices = api.historyDates(), songs = api.historySongs(selection).toUi("history:$selection"))
            local.salt.netease.ui.model.DiscoverySection.SIMILAR ->
                empty.copy(songs = api.similarSongs(requireNotNull(selection?.toLongOrNull())).toUi("similar"))
        }
    }

    override suspend fun discoverMore(
        section: local.salt.netease.ui.model.DiscoverySection,
        selection: String?,
        cursor: Long,
    ): local.salt.netease.ui.model.DiscoveryExtras {
        require(cursor > 0)
        val empty = local.salt.netease.ui.model.DiscoveryExtras(section = section, selected = selection)
        val api = client.recommend
        return when (section) {
            local.salt.netease.ui.model.DiscoverySection.CATEGORIES -> {
                require(cursor <= Int.MAX_VALUE)
                val page = api.categorizedPlaylistPage(selection ?: "全部", offset = cursor.toInt())
                empty.copy(playlists = page.items.map { it.toUi() }, nextCursor = page.nextCursor)
            }
            local.salt.netease.ui.model.DiscoverySection.QUALITY -> {
                val page = api.highQualityPlaylistPage(selection ?: "全部", before = cursor)
                empty.copy(playlists = page.items.map { it.toUi() }, nextCursor = page.nextCursor)
            }
            local.salt.netease.ui.model.DiscoverySection.STYLES,
            local.salt.netease.ui.model.DiscoverySection.STYLE_PREFERENCES -> {
                val id = requireNotNull(selection?.toLongOrNull())
                val page = api.styleSongPage(id, cursor = cursor)
                empty.copy(songs = page.items.toUi("style:$id:$cursor"), nextCursor = page.nextCursor)
            }
            else -> empty
        }
    }

    override suspend fun defaultSearchKeyword(): String? = client.search.defaultKeyword()

    override suspend fun typedSearchSuggestions(query: String): List<local.salt.netease.ui.model.SearchSuggestionUi> =
        client.search.suggestionsWithVerifiedFallback(query).map { suggestion ->
            local.salt.netease.ui.model.SearchSuggestionUi(suggestion.keyword,
                SearchType.entries.firstOrNull { it.apiValue == suggestion.type?.wireValue })
        }
    override suspend fun heartModeBatch(
        accountId: Long,
        playlistId: Long,
        seedSongId: Long,
    ): local.salt.netease.ui.model.HeartModeBatch {
        val session = client.session.state.value
        check(session.loggedIn && session.accountId == accountId && mutableAccount.value?.userId == accountId) {
            "账号已变化，请重新打开歌单"
        }
        val songs = client.recommend.heartMode(playlistId, seedSongId, session.accountId, session.generation).map { it.song }.toUi("heart:$playlistId:$seedSongId")
        check(client.session.state.value == session && mutableAccount.value?.userId == accountId) {
            "账号已变化，请重新打开歌单"
        }
        return local.salt.netease.ui.model.HeartModeBatch(accountId, session.generation, playlistId, seedSongId, songs)
    }

    override suspend fun playHeartModeBatch(batch: local.salt.netease.ui.model.HeartModeBatch) {
        val session = client.session.state.value
        check(session.loggedIn && session.accountId == batch.accountId && session.generation == batch.sessionGeneration &&
            mutableAccount.value?.userId == batch.accountId) { "登录状态已变化，请重新获取心动歌曲" }
        val songs = batch.songs.filter { it.playable }
        if (songs.isNotEmpty()) submitPinnedQueue(songs, 0, session)
    }

    override suspend fun searchSuggestions(query: String): List<String> =
        typedSearchSuggestions(query).map { it.keyword }

    override suspend fun hotSearch(): List<String> = client.search.hotSearches().map { it.keyword }

    override suspend fun searchHistory(): List<String> =
        client.search.history().first().map { it.keyword }

    override suspend fun addSearchHistory(query: String) = client.search.addHistory(query)

    override suspend fun removeSearchHistory(query: String) = client.search.removeHistory(query)

    override suspend fun clearSearchHistory() = client.search.clearHistory()

    override suspend fun search(query: String, type: SearchType, offset: Int, limit: Int): SearchPage {
        if (type == SearchType.All) {
            val matches = client.search.multiMatch(query)
            return SearchPage(
                songs = matches.songs.toSearchUi("match:$query"),
                albums = matches.albums.map {
                    local.salt.netease.ui.model.AlbumUi(it.id, it.name,
                        it.artists.joinToString(" / ") { artist -> artist.name }, it.pictureUrl, it.size ?: 0)
                },
                artists = matches.artists.map {
                    local.salt.netease.ui.model.ArtistUi(it.id, it.name, it.pictureUrl,
                        it.musicSize ?: 0, it.albumSize ?: 0)
                },
                playlists = matches.playlists.map { it.toUi() },
                totalCount = matches.songs.size + matches.albums.size + matches.artists.size + matches.playlists.size,
                nextOffset = -1,
            )
        }
        if (type == SearchType.Song || type == SearchType.Lyric) {
            val page = if (type == SearchType.Lyric) client.search.modernSongs(query, limit, offset, lyrics = true)
                else client.search.songsWithVerifiedFallback(query, limit, offset)
            return SearchPage(songs = page.items.toSearchUi("search:${query}:$offset"),
                totalCount = page.total ?: 0, nextOffset = if (page.hasMore) offset + limit else -1)
        }
        val apiType = type.toNcmSearchType()
        val result = client.search.search(query, apiType, limit, offset)
        val next = if (result.hasMore) offset + limit else -1
        return when (result) {
            is SearchResults.Songs -> SearchPage(
                songs = result.items.toUi("search:${query}:$offset"), totalCount = result.songCount ?: 0,
                nextOffset = next,
            )
            is SearchResults.Albums -> SearchPage(
                albums = result.items.map {
                    local.salt.netease.ui.model.AlbumUi(
                        id = it.id,
                        name = it.name,
                        artist = it.artists.joinToString(" / ") { artist -> artist.name },
                        coverUrl = it.pictureUrl,
                        size = it.size ?: 0,
                    )
                }, totalCount = result.albumCount ?: 0,
                nextOffset = next,
            )
            is SearchResults.Artists -> SearchPage(
                artists = result.items.map {
                    local.salt.netease.ui.model.ArtistUi(
                        id = it.id,
                        name = it.name,
                        coverUrl = it.pictureUrl,
                        musicSize = it.musicSize ?: 0,
                        albumSize = it.albumSize ?: 0,
                    )
                }, totalCount = result.artistCount ?: 0,
                nextOffset = next,
            )
            is SearchResults.Playlists -> SearchPage(
                playlists = result.items.map { it.toUi() }, totalCount = result.playlistCount ?: 0,
                nextOffset = next,
            )
        }
    }

    override suspend fun artistDetail(id: Long): local.salt.netease.ui.model.ArtistDetailUi {
        val songs = client.artists.songs(id)
        val albums = client.artists.albums(id)
        val artist = local.salt.netease.ui.model.ArtistUi(id,
            songs.firstOrNull()?.artists?.firstOrNull()?.name ?: "歌手",
            songs.firstOrNull()?.artists?.firstOrNull()?.pictureUrl, songs.size, albums.size)
        return local.salt.netease.ui.model.ArtistDetailUi(
            artist = artist,
            songs = songs.toUi("artist:$id"),
            albums = albums.map {
                local.salt.netease.ui.model.AlbumUi(it.id, it.name,
                    it.artists.joinToString(" / ") { a -> a.name }, it.pictureUrl, it.size ?: 0)
            },
        )
    }

    override suspend fun albumDetail(id: Long): local.salt.netease.ui.model.AlbumDetailUi {
        val songs = client.artists.albumSongs(id)
        val album = local.salt.netease.ui.model.AlbumUi(id, songs.firstOrNull()?.album?.name ?: "专辑",
            songs.firstOrNull()?.artists?.joinToString(" / ") { it.name }.orEmpty(),
            songs.firstOrNull()?.album?.pictureUrl, songs.size)
        return local.salt.netease.ui.model.AlbumDetailUi(album, songs.toUi("album:$id"))
    }

    override suspend fun createdPlaylists(): List<PlaylistUi> {
        val userId = currentUserId()
        return client.playlists.createdPlaylists(userId).toList().map { it.toUi().copy(createdByMe = true) }
    }

    override suspend fun collectedPlaylists(): List<PlaylistUi> {
        val userId = currentUserId()
        return client.playlists.collectedPlaylists(userId).toList().map { it.toUi().copy(createdByMe = false) }
    }

    override suspend fun likedSongs(): List<SongUi> {
        val ids = client.userActions.likedSongIds(currentUserId())
        if (ids.isEmpty()) return emptyList()
        return client.songs.details(ids)
            .toUi("liked")
            .map { it.copy(liked = true) }
    }

    override suspend fun recentPlays(): List<SongUi> =
        client.userActions.playRecords(currentUserId()).mapIndexed { index, record ->
            record.song.toUi().copy(
                entryId = "recent-play:${record.song.id}:$index",
                recommendReason = if (record.playCount > 0) "播放 ${record.playCount} 次" else null,
            )
        }

    override suspend fun playlistDetail(id: Long, offset: Int, limit: Int): PlaylistDetailUi {
        val page = client.playlists.page(id, offset, limit)
        val brief = page.playlist.toUi()
        return PlaylistDetailUi(
            playlist = brief.copy(createdByMe = brief.creatorId != null && brief.creatorId == mutableAccount.value?.userId),
            songs = page.songs.toUi("playlist:$id:$offset"),
            loadedCount = offset + page.songs.size,
            totalCount = page.total,
            updatedAt = System.currentTimeMillis(),
        )
    }

    override suspend fun recentSelections(): List<SongUi> = recent.list(mutableAccount.value?.userId)

    override suspend fun createPlaylist(name: String): PlaylistUi =
        client.playlists.create(name).toUi().copy(createdByMe = true)

    override suspend fun deletePlaylist(id: Long) = client.playlists.delete(id)

    override suspend fun setPlaylistSubscribed(id: Long, subscribed: Boolean) =
        client.playlists.setSubscribed(id, subscribed)

    override suspend fun addSongsToPlaylist(id: Long, songs: List<SongUi>) =
        client.playlists.addSongs(id, songs.map { it.songId })

    override suspend fun removeSongsFromPlaylist(id: Long, songs: List<SongUi>) =
        client.playlists.removeSongs(id, songs.map { it.songId })

    override suspend fun loginWithCookie(raw: String): AccountUi {
        val profile = client.account.loginWithCookie(raw)
        return profile.toUi().also { mutableAccount.value = it }
    }

    override suspend fun createQrChallenge(): QrLoginUiState {
        val challenge = client.account.createQrChallenge()
        return QrLoginUiState(challenge = challenge, status = "请使用网易云扫码", waiting = true)
    }

    override suspend fun pollQrChallenge(state: QrLoginUiState): QrLoginUiState {
        val result = client.account.pollQr(requireNotNull(state.challenge))
        return when (result.status) {
            QrStatus.WAITING -> state.copy(status = "等待扫码…")
            QrStatus.SCANNED -> state.copy(status = "已扫码，请在网易云确认")
            QrStatus.CONFIRMED -> {
                val profile = client.account.profile()
                mutableAccount.value = profile.toUi()
                QrLoginUiState(status = "登录成功")
            }
            QrStatus.EXPIRED -> QrLoginUiState(status = "二维码已过期，请刷新", expired = true)
        }
    }

    override suspend fun logout() {
        val previous = mutableAccount.value?.userId
        try {
            client.account.logout()
        } finally {
            mutableAccount.value = null
            handoffController.onAccountChanged(previous)
        }
    }

    override suspend fun refreshAccount(): AccountUi? = try {
        client.account.refreshProfile().toUi().also { mutableAccount.value = it }
    } catch (error: Exception) {
        if (error is NcmException && error.kind == NcmException.Kind.AUTHENTICATION &&
            !client.session.state.value.loggedIn) {
            val previous = mutableAccount.value?.userId
            mutableAccount.value = null
            handoffController.onAccountChanged(previous)
        }
        throw error
    }

    override suspend fun renewAccount(): AccountUi? = try {
        client.account.refreshSession().toUi().also { mutableAccount.value = it }
    } catch (error: Exception) {
        if (error is NcmException && error.kind == NcmException.Kind.AUTHENTICATION &&
            !client.session.state.value.loggedIn) {
            val previous = mutableAccount.value?.userId
            mutableAccount.value = null
            handoffController.onAccountChanged(previous)
        }
        throw error
    }
    override suspend fun accountLevel() = client.account.level()
    override suspend fun vipDetails(): local.salt.netease.ncmapi.model.VipDetails {
        val scope = captureAccountScope() ?: error("请先确认账号")
        val details = client.account.vipDetails(scope)
        check(scope == captureAccountScope()) { "账号已变化" }
        return details
    }
    override suspend fun listeningReport(period: local.salt.netease.ncmapi.model.ListeningPeriod): local.salt.netease.ncmapi.model.ListeningReport {
        val scope = captureAccountScope() ?: error("请先登录并确认账号")
        val report = client.userActions.listeningReport(requireNotNull(scope.accountId), period, scope)
        check(scope == captureAccountScope()) { "登录状态已变化，请重新读取报告" }
        return report
    }
    override fun captureAccountScope(): SessionInfo? =
        client.session.state.value.takeIf { it.loggedIn && it.accountId != null && mutableAccount.value?.userId == it.accountId }
    override suspend fun updatePlaylistName(id: Long, name: String, scope: SessionInfo) = client.playlists.rename(id, name, scope)
    override suspend fun updatePlaylistDescription(id: Long, desc: String, scope: SessionInfo) = client.playlists.updateDescription(id, desc, scope)
    override suspend fun updatePlaylistTags(id: Long, tags: List<String>, scope: SessionInfo) = client.playlists.updateTags(id, tags, scope)
    override suspend fun importPlaylistSongIds(id: Long, ids: List<Long>, scope: SessionInfo) {
        require(ids.isNotEmpty() && ids.size <= 100 && ids.all { it > 0 } && ids.distinct().size == ids.size)
        // Only caller-provided service song IDs; no remote URL or raw file ingestion.
        client.playlists.addSongs(id, ids, scope)
    }
    override suspend fun reorderPlaylistTracks(id: Long, ids: List<Long>, scope: SessionInfo) = client.playlists.reorderTracks(id, ids, scope)
    override suspend fun collectedArtistPage(offset: Int) = client.playlists.collectedArtists(offset)
    override suspend fun collectedAlbumPage(offset: Int) = client.playlists.collectedAlbums(offset)
    override suspend fun setArtistCollection(id: Long, subscribed: Boolean, scope: SessionInfo) = client.playlists.setArtistSubscribed(id, subscribed, scope)
    override suspend fun setAlbumCollection(id: Long, subscribed: Boolean, scope: SessionInfo) = client.playlists.setAlbumSubscribed(id, subscribed, scope)

    override suspend fun setLiked(song: SongUi, liked: Boolean) {
        setLiked(song, liked, checkNotNull(captureAccountScope()) { "请先登录网易云账号" })
    }

    override suspend fun setLiked(song: SongUi, liked: Boolean, expected: SessionInfo) {
        check(expected == captureAccountScope()) { "账号已变化或未登录，请重新确认" }
        client.userActions.setLiked(song.songId, liked, song.durationMs, expected)
    }

    override suspend fun songMetadata(song: SongUi): local.salt.netease.ui.model.SongMetadataUi {
        val detail = client.songs.detail(song.songId)
        val similar = client.songs.similarSongs(song.songId).toUi("similar:${song.songId}")
        val related = client.songs.relatedPlaylists(song.songId).map { it.toUi() }
        return local.salt.netease.ui.model.SongMetadataUi(detail.toUi(),
            detail.privilege?.playMaxBitrate, similar, related)
    }

    override suspend fun chorusSegment(song: SongUi) = client.songs.chorusSegment(song.songId, song.durationMs)

    override suspend fun wikiSummaryText(song: SongUi) = client.songs.wikiSummaryText(song.songId)

    override suspend fun dynamicCoverMetadata(song: SongUi): local.salt.netease.ncmapi.model.DynamicCoverMetadata? {
        val identity = checkNotNull(captureAccountScope()) { "请先登录网易云账号" }
        return client.songs.dynamicCoverMetadata(song.songId, identity.accountId, identity.generation).also {
            check(captureAccountScope() == identity) { "账号已变化，请重新查询" }
        }
    }

    override fun lyricMarkIdentity(): Pair<Long, Long>? {
        val session = client.session.state.value
        val id = session.accountId ?: return null
        if (!session.loggedIn || account.value?.userId != id) return null
        return id to session.generation
    }

    override suspend fun saveLyricMark(song: SongUi, line: local.salt.netease.ui.model.TimedLyricLineUi,
        identity: Pair<Long, Long>) {
        client.lyric.saveMark(song.songId, listOf(
            local.salt.netease.ncmapi.model.LyricMarkLine(
                startTimeStamp = line.startMs,
                originalLyricsText = line.text,
                translateLyricsText = line.translated,
            )
        ), expectedAccountId = identity.first, expectedGeneration = identity.second)
    }

    override suspend fun lyricPreview(song: SongUi): local.salt.netease.ui.model.LyricPreviewUi = try {
        toLyricPreviewUi(song, client.lyric.getEnhanced(song.songId))
    } catch (cancel: CancellationException) {
        throw cancel
    } catch (error: Exception) {
        local.salt.netease.ui.model.LyricPreviewUi(error = ErrorMapper.message(error))
    }

    override suspend fun setQuality(level: String) {
        handoffController.setQuality(AudioLevel.valueOf(level.uppercase()))
        appContext.getSharedPreferences("bridge_ui", Context.MODE_PRIVATE)
            .edit().putString("quality", level).apply()
    }

    override fun uiSettings(): UiSettings {
        val preferences = appContext.getSharedPreferences("bridge_ui", Context.MODE_PRIVATE)
        return UiSettings(
            glassEnabled = preferences.getBoolean("glass", true),
            reduceMotion = preferences.getBoolean("reduce_motion", false),
            darkTheme = if (preferences.contains("dark")) preferences.getBoolean("dark", false) else null,
            quality = handoffController.qualityLevel,
        )
    }

    override fun writeUiSettings(settings: UiSettings) {
        appContext.getSharedPreferences("bridge_ui", Context.MODE_PRIVATE).edit()
            .putBoolean("glass", settings.glassEnabled)
            .putBoolean("reduce_motion", settings.reduceMotion)
            .putString("quality", settings.quality)
            .apply {
                if (settings.darkTheme == null) remove("dark") else putBoolean("dark", settings.darkTheme)
            }
            .apply()
    }

    override fun setPlaybackReporting(enabled: Boolean) = handoffController.setPlaybackReporting(enabled)

    override fun playbackReportingEnabled(): Boolean = handoffController.playbackReportingEnabled

    override fun hostDiagnostics(): local.salt.netease.ui.model.HostDiagnostics {
        return try {
            val info = appContext.packageManager.getPackageInfo("com.salt.music", 0)
            val capabilities = handoffController.capabilities
            val versionCode = if (android.os.Build.VERSION.SDK_INT >= 28) {
                info.longVersionCode
            } else {
                info.versionCode.toLong()
            }
            local.salt.netease.ui.model.HostDiagnostics(
                installed = true,
                version = "${info.versionName} ($versionCode)",
                compatible = local.salt.netease.host.SaltHostContract.forVersion(versionCode) != null,
                queue = capabilities.hasQueueSubmission(),
                playback = capabilities.hasPlaybackObservation(),
            )
        } catch (error: Exception) {
            local.salt.netease.ui.model.HostDiagnostics()
        }
    }

    override suspend fun clearCache(): Long = kotlinx.coroutines.withContext(Dispatchers.IO) {
        // Only this bridge's authorized cache. Never clear independent host/legacy player files.
        local.salt.netease.audio.AudioProviderRuntime.get(appContext).clearCache()
    }

    override suspend fun coverCacheUsage(): Long = kotlinx.coroutines.withContext(Dispatchers.IO) {
        local.salt.netease.audio.CoverDiskCache.bytes(local.salt.netease.audio.CoverDiskCache.cache(appContext))
    }

    override suspend fun clearCoverCache(): Unit = kotlinx.coroutines.withContext(Dispatchers.IO) {
        local.salt.netease.audio.CoverDiskCache.clear(local.salt.netease.audio.CoverDiskCache.cache(appContext))
    }

    override suspend fun managedCacheStatus(): local.salt.netease.audio.ManagedCacheStatus =
        kotlinx.coroutines.withContext(Dispatchers.IO) {
            local.salt.netease.audio.AudioProviderRuntime.get(appContext).cacheStatus()
        }

    override suspend fun selectCacheLocation(location: local.salt.netease.audio.ManagedCacheDirectory.Location):
            local.salt.netease.audio.ManagedCacheStatus = kotlinx.coroutines.withContext(Dispatchers.IO) {
        local.salt.netease.audio.AudioProviderRuntime.get(appContext).selectCacheLocation(location)
    }

    override suspend fun cacheUsage(): Long = managedCacheStatus().currentBytes

    override suspend fun playQueue(songs: List<SongUi>, startIndex: Int) {
        client.session.initialize()
        val expected = client.session.state.value
        // The user has explicitly selected playback. Resolve only search hits whose service
        // metadata omitted permission state, then retain the existing authorization-aware host
        // audio resolver. Do not convert denied status into a playable candidate.
        val pending = songs.filter { it.playAuthorizationUnverified }.map { it.songId }.distinct()
        val verified = if (pending.isEmpty()) songs else {
            val details = client.songs.details(pending).associateBy { it.id }
            check(client.session.state.value == expected) { "登录状态已变化，请重新搜索" }
            songs.map { item ->
                if (!item.playAuthorizationUnverified) item else {
                    val st = details[item.songId]?.privilege?.st
                    item.copy(playable = st != null && st >= 0,
                        playAuthorizationUnverified = st == null,
                        unavailableReason = if (st == null) "播放权限待验证" else if (st < 0) "服务未允许播放" else null)
                }
            }
        }
        submitPinnedQueue(verified, startIndex, expected)
    }

    private suspend fun submitPinnedQueue(songs: List<SongUi>, startIndex: Int, expected: SessionInfo) {
        handoffController.playQueue(songs, startIndex, expected)
        if (client.session.state.value == expected) {
            // Even if a switch races the local write, never file an old selection
            // under the new account's identity.
            recent.add(expected.accountId, listOf(songs[startIndex]))
        }
    }

    override fun openSaltPlayer() {
        appContext.packageManager.getLaunchIntentForPackage("com.salt.music")?.apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            appContext.startActivity(this)
        }
    }

    override fun togglePlayback() = handoffController.toggle()
    override fun nextPlayback() = handoffController.next()
    override fun previousPlayback() = handoffController.previous()
    override fun pausePlayback() = handoffController.pause()

    private suspend fun currentUserId(): Long = mutableAccount.value?.userId
        ?: client.account.profile().also { mutableAccount.value = it.toUi() }.accountId

    companion object {
        @Volatile private var instance: NcmBridgeRepository? = null

        fun get(context: Context): NcmBridgeRepository = instance ?: synchronized(this) {
            instance ?: NcmBridgeRepository(
                appContext = context.applicationContext,
                client = local.salt.netease.net.ModuleNeteaseClient.get(context),
            ).also { instance = it }
        }
    }
}

private fun local.salt.netease.ncmapi.model.UserProfile.toUi() = AccountUi(
    userId = accountId,
    nickname = nickname,
    avatarUrl = avatarUrl,
    vip = (vipType ?: 0) > 0,
    signature = signature,
    vipType = vipType,
)

private fun Song.toUi() = SongUi(
    entryId = "song:$id",
    songId = id,
    title = name,
    artists = artists.joinToString(" / ") { it.name },
    album = album?.name.orEmpty(),
    coverUrl = album?.pictureUrl,
    durationMs = durationMs,
    playable = playable,
    recommendReason = recommendReason,
)

private fun List<Song>.toUi(source: String) = mapIndexed { index, song ->
    song.toUi().copy(entryId = "$source:${song.id}:$index")
}

private fun List<Song>.toSearchUi(source: String) = mapIndexed { index, song ->
    val st = song.privilege?.st
    song.toUi().copy(entryId = "$source:${song.id}:$index",
        playable = st != null && st >= 0,
        playAuthorizationUnverified = st == null,
        unavailableReason = if (st == null) "播放权限待验证" else if (st < 0) "服务未允许播放" else null)
}

internal fun toLyricPreviewUi(
    song: SongUi,
    lyric: local.salt.netease.ncmapi.model.Lyric,
): local.salt.netease.ui.model.LyricPreviewUi {
    val originalDocument = parseLrcOrEmpty(song, lyric.original)
    val rawYrc = lyric.yrc
    val yrcDocument = if (rawYrc.isNullOrBlank()) null else parseYrcOrNull(song, rawYrc)
    val usesYrc = yrcDocument != null && yrcDocument.lines.any { it.text.isNotBlank() }
    val mainDocument = if (usesYrc) requireNotNull(yrcDocument) else originalDocument
    val translatedRaw = if (usesYrc && !lyric.yrcTranslated.isNullOrBlank()) {
        lyric.yrcTranslated
    } else {
        lyric.translated
    }
    val romanizedRaw = if (usesYrc && !lyric.yrcRomanized.isNullOrBlank()) {
        lyric.yrcRomanized
    } else {
        lyric.romanized
    }
    val translatedDocument = parseSupplemental(song, translatedRaw, usesYrc)
    val romanizedDocument = parseSupplemental(song, romanizedRaw, usesYrc)
    val merged = local.salt.netease.metadata.LyricParser.mergeTranslation(
        mainDocument, translatedDocument, romanizedDocument,
    )
    return local.salt.netease.ui.model.LyricPreviewUi(
        original = lyric.original,
        yrc = lyric.yrc,
        translated = translatedRaw,
        romanized = romanizedRaw,
        yrcTranslated = lyric.yrcTranslated,
        yrcRomanized = lyric.yrcRomanized,
        lines = merged.lines.map {
            local.salt.netease.ui.model.TimedLyricLineUi(
                startMs = it.startMs,
                text = it.text,
                translated = it.translation,
                romanized = it.romanized,
            )
        },
    )
}

private fun parseLrcOrEmpty(song: SongUi, raw: String?) = try {
    local.salt.netease.metadata.LyricParser.parseDisplayLrc(song.songId, song.entryId, 0L, raw)
} catch (_: local.salt.netease.metadata.LyricParseException) {
    local.salt.netease.metadata.LyricDocument.empty(
        song.songId, song.entryId, 0L, raw, raw.isNullOrBlank(),
    )
}

private fun parseYrcOrNull(song: SongUi, raw: String) = try {
    local.salt.netease.metadata.LyricParser.parseYrc(
        song.songId, song.entryId, 0L, raw,
        local.salt.netease.metadata.LyricParser.YrcUnit.MILLISECONDS,
    )
} catch (_: local.salt.netease.metadata.LyricParseException) {
    null
}

private fun parseSupplemental(song: SongUi, raw: String?, preferYrc: Boolean) =
    (if (preferYrc && !raw.isNullOrBlank()) parseYrcOrNull(song, raw) else null)
        ?.takeIf { it.lines.isNotEmpty() }
        ?: parseLrcOrEmpty(song, raw)

private fun PlaylistBrief.toUi() = PlaylistUi(
    id = id,
    name = name,
    coverUrl = coverUrl,
    trackCount = trackCount,
    creator = creatorName.orEmpty(),
    createdByMe = false,
    subscribed = subscribed,
    creatorId = creatorId,
    description = description,
    tags = tags,
    rankingPreview = rankingPreview,
    rankingUpdateFrequency = rankingUpdateFrequency,
    rankingRecommended = rankingRecommended,
    rankingToplistType = rankingToplistType,
)

internal fun SearchType.toNcmSearchType(): local.salt.netease.ncmapi.model.SearchType = when (this) {
    SearchType.Song, SearchType.Lyric, SearchType.All -> local.salt.netease.ncmapi.model.SearchType.SONG
    SearchType.Album -> local.salt.netease.ncmapi.model.SearchType.ALBUM
    SearchType.Artist -> local.salt.netease.ncmapi.model.SearchType.ARTIST
    SearchType.Playlist -> local.salt.netease.ncmapi.model.SearchType.PLAYLIST
}
