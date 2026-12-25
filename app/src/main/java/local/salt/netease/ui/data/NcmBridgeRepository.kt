package local.salt.netease.ui.data

import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.util.Log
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
import local.salt.netease.ncmapi.transport.NcmLogger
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
    private val handoffController = HandoffController.get(appContext)
    private val mutableAccount = MutableStateFlow<AccountUi?>(null)
    override val account: StateFlow<AccountUi?> = mutableAccount.asStateFlow()
    override val handoff: StateFlow<HandoffUiState> = handoffController.state

    init {
        scope.launch {
            runCatching { refreshAccount() }
        }
    }

    override suspend fun dailySongs(): List<SongUi> = client.recommend.dailySongs().toUi("daily")

    override suspend fun recommendedPlaylists(): List<PlaylistUi> =
        client.recommend.dailyPlaylists().map { it.toUi() }

    override suspend fun rankings(): List<PlaylistUi> = client.recommend.rankings().map { it.toUi() }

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

    override suspend fun searchSuggestions(query: String): List<String> =
        client.search.suggestions(query).map { it.keyword }

    override suspend fun hotSearch(): List<String> = client.search.hotSearches().map { it.keyword }

    override suspend fun searchHistory(): List<String> =
        client.search.history().first().map { it.keyword }

    override suspend fun addSearchHistory(query: String) = client.search.addHistory(query)

    override suspend fun removeSearchHistory(query: String) = client.search.removeHistory(query)

    override suspend fun clearSearchHistory() = client.search.clearHistory()

    override suspend fun search(query: String, type: SearchType, offset: Int, limit: Int): SearchPage {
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
            playlist = brief,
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
        client.account.profile().toUi().also { mutableAccount.value = it }
    } catch (error: Exception) {
        if (error is NcmException && error.kind == NcmException.Kind.AUTHENTICATION) {
            mutableAccount.value = null
            handoffController.onAccountChanged(null)
        }
        throw error
    }

    override suspend fun setLiked(song: SongUi, liked: Boolean) {
        client.userActions.setLiked(song.songId, liked, song.durationMs)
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

    override suspend fun clearCache(): Long {
        val providerBytes = audioRuntimeBytes(clear = true)
        return providerBytes + local.salt.netease.AudioCache.get(appContext).clear()
    }

    override suspend fun cacheUsage(): Long = audioRuntimeBytes(clear = false)

    override suspend fun playQueue(songs: List<SongUi>, startIndex: Int) {
        handoffController.playQueue(songs, startIndex)
        recent.add(mutableAccount.value?.userId, listOf(songs[startIndex]))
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

    private fun audioRuntimeBytes(clear: Boolean): Long {
        val runtime = local.salt.netease.audio.AudioProviderRuntime.get(appContext)
        return if (clear) runtime.clearCache() else runtime.cacheBytes
    }

    companion object {
        @Volatile private var instance: NcmBridgeRepository? = null

        private val qrLogger = object : NcmLogger {
            private val status = Regex("""NCM (/weapi/login/qrcode/unikey/|/api/login/qrcode/client/login|/weapi/nuser/account/get/) attempt=\d+ http=\d+ code=-?\d+""")
            override fun debug(message: String) {
                if (status.matches(message)) Log.d("SaltNeteaseQr", message)
            }
            override fun warn(message: String) = Unit
        }

        fun get(context: Context): NcmBridgeRepository = instance ?: synchronized(this) {
            instance ?: NcmBridgeRepository(
                appContext = context.applicationContext,
                client = NeteaseClient.create(context, logger =
                    if (context.applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE != 0) qrLogger
                    else NcmLogger.None
                ),
            ).also { instance = it }
        }
    }
}

private fun local.salt.netease.ncmapi.model.UserProfile.toUi() = AccountUi(
    userId = accountId,
    nickname = nickname,
    avatarUrl = avatarUrl,
    vip = (vipType ?: 0) > 0,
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

internal fun toLyricPreviewUi(
    song: SongUi,
    lyric: local.salt.netease.ncmapi.model.Lyric,
): local.salt.netease.ui.model.LyricPreviewUi {
    val originalDocument = parseLrcOrEmpty(song, lyric.original)
    val rawYrc = lyric.yrc
    val yrcDocument = if (rawYrc.isNullOrBlank()) null else parseYrcOrNull(song, rawYrc)
    val usesYrc = yrcDocument != null && yrcDocument.lines.isNotEmpty()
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
    local.salt.netease.metadata.LyricParser.parseLrc(song.songId, song.entryId, 0L, raw)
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
)

internal fun SearchType.toNcmSearchType(): local.salt.netease.ncmapi.model.SearchType = when (this) {
    SearchType.Song -> local.salt.netease.ncmapi.model.SearchType.SONG
    SearchType.Album -> local.salt.netease.ncmapi.model.SearchType.ALBUM
    SearchType.Artist -> local.salt.netease.ncmapi.model.SearchType.ARTIST
    SearchType.Playlist -> local.salt.netease.ncmapi.model.SearchType.PLAYLIST
}
