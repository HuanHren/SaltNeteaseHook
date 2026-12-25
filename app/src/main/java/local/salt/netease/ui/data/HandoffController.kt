package local.salt.netease.ui.data

import android.content.Context
import android.content.SharedPreferences
import androidx.core.content.edit
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.runBlocking
import local.salt.netease.handoff.RemoteHostAdapter
import local.salt.netease.metadata.HostMetadataBridge
import local.salt.netease.audio.AudioProviderRuntime
import local.salt.netease.audio.AudioRequest
import local.salt.netease.audio.AudioSessionIdentity
import local.salt.netease.model.Song
import local.salt.netease.ncmapi.NeteaseClient
import local.salt.netease.ncmapi.session.SessionInfo
import local.salt.netease.ncmapi.model.AudioLevel
import local.salt.netease.playback.PlaybackReceipt
import local.salt.netease.playback.PlaybackRequest
import local.salt.netease.playback.QueueAudioResolver
import local.salt.netease.playback.QueueCoordinator
import local.salt.netease.playback.QueueSnapshot
import local.salt.netease.ui.model.HandoffUiState
import local.salt.netease.ui.model.SongUi
import java.util.concurrent.Executors
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.withContext

/** Owns queue preparation in the module process; the host only receives a manifest. */
class HandoffController private constructor(context: Context, private val client: NeteaseClient) {
    private val appContext = context.applicationContext
    private val audioRuntime = AudioProviderRuntime.get(appContext)
    private val adapter = RemoteHostAdapter(appContext)
    private val preferences: SharedPreferences = appContext.getSharedPreferences(
        "handoff_preferences", Context.MODE_PRIVATE,
    )
    private var quality = AudioLevel.valueOf(
        preferences.getString("quality", AudioLevel.EXHIGH.name) ?: AudioLevel.EXHIGH.name,
    )
    private val mutableState = MutableStateFlow(HandoffUiState())
    val state: StateFlow<HandoffUiState> = mutableState.asStateFlow()
    private val recordTracker = PlaybackRecordTracker()
    @Volatile private var observedSession: SessionInfo? = null
    @Volatile private var playbackReporting = preferences.getBoolean("record_playback", false)
    private val reportingScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val coordinator = QueueCoordinator(
        adapter,
        Executors.newSingleThreadExecutor(),
        { command -> command.run() },
        Executors.newSingleThreadScheduledExecutor(),
        { client.session.state.value.generation },
        { receipt, snapshot -> publish(receipt, snapshot) },
    )
    @Volatile private var currentCallback: ((PlaybackReceipt, QueueSnapshot?) -> Unit)? = null

    init {
        HostMetadataBridge.initialize(client)
        reportingScope.launch {
            client.session.state.collect { info ->
                val previous = observedSession
                observedSession = info
                if (previous != null && previous != info) {
                    resetForPreviousSession(previous)
                }
            }
        }
        currentCallback = { receipt, snapshot ->
            if (playbackReporting) {
                recordTracker.onReceipt(receipt, snapshot)
                recordTracker.drainReports().forEach { report ->
                    reportingScope.launch {
                        runCatching { client.userActions.reportPlayback(report) }
                    }
                }
            }
        }
    }

    fun onAccountChanged(previousAccountId: Long?) {
        // Explicit logout may race the session observer; never invalidate a newer
        // generation merely because it has the same numeric account.
        val previous = observedSession?.takeIf {
            it.accountId == previousAccountId && it != client.session.state.value
        }
        resetForPreviousSession(previous)
    }

    private fun resetForPreviousSession(previous: SessionInfo?) {
        HostMetadataBridge.clear()
        coordinator.reset()
        adapter.pause()
        recordTracker.onAccountChanged()
        recordTracker.drainReports()
        playbackReporting = false
        preferences.edit { putBoolean("record_playback", false) }
        previous?.let { old ->
            runCatching { AudioSessionIdentity.key(old) }.getOrNull()
                ?.let { audioRuntime.invalidateAuthorization(it) }
        }
        mutableState.value = HandoffUiState()
    }

    fun setPlaybackReporting(enabled: Boolean) {
        playbackReporting = enabled
        preferences.edit { putBoolean("record_playback", enabled) }
        if (!enabled) {
            recordTracker.onAccountChanged()
            recordTracker.drainReports()
        }
    }

    val playbackReportingEnabled: Boolean get() = playbackReporting
    val qualityLevel: String get() = quality.wireValue

    val capabilities get() = adapter.getCapabilities()

    suspend fun playQueue(songs: List<SongUi>, startIndex: Int, expected: SessionInfo) {
        require(songs.isNotEmpty() && startIndex in songs.indices)
        withPinnedHandoffAccount(expected,
            { withContext(Dispatchers.IO) { client.session.initialize() } },
            { client.session.state.value },
        ) { pinned ->
            val request = PlaybackRequest.create(
                songs.map { it.toSongModel() },
                songs.map { it.entryId },
                startIndex,
                pinned.generation,
                quality.name,
            )
            val accountKey = AudioSessionIdentity.key(pinned)
            // This resolver closes over the exact generation approved for this request,
            // rather than reading the newest session after the coordinator suspends.
            val contentResolver = object : QueueAudioResolver {
                override fun resolve(song: Song): QueueAudioResolver.Result = resolveContentAudio(song, accountKey)
                override fun isLazy(): Boolean = true
            }
            coordinator.submit(request, contentResolver)
        }
    }

    fun setQuality(level: AudioLevel) {
        quality = level
        preferences.edit { putString("quality", level.name) }
    }

    fun toggle() = adapter.toggle()
    fun next() = adapter.next()
    fun previous() = adapter.previous()
    fun pause() = adapter.pause()
    fun setQueueMode(mode: Int) = adapter.setQueueMode(mode)

    private fun resolveAudio(song: Song): QueueAudioResolver.Result {
        val expected = client.session.state.value
        val source = runBlocking { client.audio.urlWithFallback(song.id, quality, expected) }
        val uri = source.url ?: return QueueAudioResolver.Result.unavailable()
        return QueueAudioResolver.Result.available(
            uri,
            source.sizeBytes ?: 0L,
            local.salt.netease.model.AudioSource(
                uri,
                source.requestedLevel.wireValue,
                source.level,
                source.format,
                source.bitrate ?: 0L,
            ),
        )
    }

    private fun resolveContentAudio(song: Song, accountKey: String): QueueAudioResolver.Result {
        val level = local.salt.netease.audio.AudioSourceInfo.Level.fromApiValue(quality.wireValue)
        val uri = audioRuntime.resolveContentUri(
            AudioRequest(accountKey, song.id, level, -1L),
            local.salt.netease.audio.CancellationToken.NONE,
        )
        return QueueAudioResolver.Result.available(uri.toString(), 0L, null)
    }

    private fun publish(receipt: PlaybackReceipt, snapshot: QueueSnapshot?) {
        if (snapshot != null) {
            when (receipt.state) {
                local.salt.netease.playback.PlaybackState.QUEUE_CONFIRMED,
                local.salt.netease.playback.PlaybackState.PLAYBACK_CONFIRMED,
                local.salt.netease.playback.PlaybackState.PLAYING,
                local.salt.netease.playback.PlaybackState.PAUSED,
                local.salt.netease.playback.PlaybackState.BUFFERING,
                local.salt.netease.playback.PlaybackState.OUTPUT_UNCONFIRMED ->
                    HostMetadataBridge.advance(snapshot.requestId, snapshot.queueId, receipt.entryId)
                local.salt.netease.playback.PlaybackState.CANCELLED,
                local.salt.netease.playback.PlaybackState.FAILED,
                local.salt.netease.playback.PlaybackState.TIMEOUT ->
                    HostMetadataBridge.clearRequest(snapshot.requestId)
                else -> Unit
            }
        }
        val grant = audioRuntime.lastGrant
        val entry = snapshot?.findEntry(receipt.entryId)
        val song = entry?.song
        val quality = if (grant != null && entry != null && grant.songId == entry.song.id) {
            "${grant.sourceInfo.actualLevel}/${grant.sourceInfo.format}/${grant.sourceInfo.bitrate}"
        } else {
            null
        }
        mutableState.value = HandoffUiState(
            stage = receipt.state,
            requestId = receipt.requestId,
            queueId = receipt.queueId,
            currentEntryId = receipt.entryId,
            acceptedCount = snapshot?.entries?.size ?: 0,
            skippedCount = snapshot?.skippedCount ?: 0,
            actualQuality = quality,
            title = song?.name,
            artists = song?.artists,
            coverUrl = song?.picUrl?.takeIf { it.isNotBlank() },
            durationMs = song?.durationMs ?: 0L,
            positionMs = receipt.positionMs,
            playing = receipt.state == local.salt.netease.playback.PlaybackState.PLAYING,
            message = receipt.reason,
        )
        currentCallback?.invoke(receipt, snapshot)
    }

    companion object {
        @Volatile private var instance: HandoffController? = null

        // One account session per UI process. A second NeteaseClient caches its own
        // credential generation and does not observe updates from this repository.
        // Debug-only Java entry follows the repository-owned client too.
        fun get(context: Context): HandoffController = NcmBridgeRepository.get(context).sharedHandoffController()

        fun get(context: Context, client: NeteaseClient): HandoffController = instance ?: synchronized(this) {
            instance ?: HandoffController(context, client).also { instance = it }
        }
    }
}

private fun SongUi.toSongModel() = Song(
    songId,
    title,
    artists,
    album,
    coverUrl.orEmpty(),
    durationMs,
    0,
    playable,
    recommendReason.orEmpty(),
)


// Pure account guard for queue handoff, exercised without an Android runtime.
internal suspend inline fun withPinnedHandoffAccount(
    expected: SessionInfo,
    initialize: suspend () -> Unit,
    current: () -> SessionInfo,
    submit: (SessionInfo) -> Unit,
) {
    initialize()
    check(current() == expected) { "登录状态已变化，请重新选择歌曲" }
    submit(expected)
}
