package local.salt.netease.ncmapi

import android.content.Context
import local.salt.netease.ncmapi.api.AccountApi
import local.salt.netease.ncmapi.api.ArtistApi
import local.salt.netease.ncmapi.api.AndroidSearchHistoryStore
import local.salt.netease.ncmapi.api.AudioApi
import local.salt.netease.ncmapi.api.InMemorySearchHistoryStore
import local.salt.netease.ncmapi.api.LyricApi
import local.salt.netease.ncmapi.api.PlaybackReportGateway
import local.salt.netease.ncmapi.api.PlaylistApi
import local.salt.netease.ncmapi.api.RecommendApi
import local.salt.netease.ncmapi.api.SearchApi
import local.salt.netease.ncmapi.api.SearchHistoryStore
import local.salt.netease.ncmapi.api.SongApi
import local.salt.netease.ncmapi.api.UnsupportedPlaybackReportGateway
import local.salt.netease.ncmapi.api.UserActionApi
import local.salt.netease.ncmapi.api.WeblogPlaybackReportGateway
import local.salt.netease.ncmapi.session.AccountSession
import local.salt.netease.ncmapi.session.AndroidSessionStore
import local.salt.netease.ncmapi.session.InMemorySessionStore
import local.salt.netease.ncmapi.session.SessionStore
import local.salt.netease.ncmapi.transport.NcmLogger
import local.salt.netease.ncmapi.transport.NcmTransport
import local.salt.netease.ncmapi.transport.TransportConfig
import java.io.Closeable

/** Owns one Ktor engine. Call close when the host is destroyed; API calls remain cancellation-aware. */
public class NeteaseClient internal constructor(
    transport: NcmTransport,
    public val session: AccountSession,
    historyStore: SearchHistoryStore,
    playbackReportGateway: PlaybackReportGateway,
) : Closeable {
    private val transport = transport
    public val account: AccountApi = AccountApi(transport, session)
    public val recommend: RecommendApi = RecommendApi(transport)
    public val search: SearchApi = SearchApi(transport, session, historyStore)
    public val songs: SongApi = SongApi(transport)
    public val artists: ArtistApi = ArtistApi(transport)
    public val playlists: PlaylistApi = PlaylistApi(transport, songs)
    public val lyric: LyricApi = LyricApi(transport)
    public val userActions: UserActionApi = UserActionApi(transport, playbackReportGateway)
    public val audio: AudioApi = AudioApi(transport, session)

    override fun close() = transport.close()

    public companion object {
        @JvmStatic
        @JvmOverloads
        public fun create(
            context: Context,
            config: TransportConfig = TransportConfig(),
            logger: NcmLogger = NcmLogger.None,
            playbackReportGateway: PlaybackReportGateway? = null,
        ): NeteaseClient {
            val session = AccountSession(AndroidSessionStore(context))
            val transport = NcmTransport(config, session, logger)
            return NeteaseClient(
                transport = transport,
                session = session,
                historyStore = AndroidSearchHistoryStore(context),
                playbackReportGateway = playbackReportGateway ?: WeblogPlaybackReportGateway(transport),
            )
        }

        @JvmStatic
        @JvmOverloads
        public fun create(
            sessionStore: SessionStore = InMemorySessionStore(),
            historyStore: SearchHistoryStore = InMemorySearchHistoryStore(),
            config: TransportConfig = TransportConfig(),
            logger: NcmLogger = NcmLogger.None,
            playbackReportGateway: PlaybackReportGateway? = null,
        ): NeteaseClient {
            val session = AccountSession(sessionStore)
            val transport = NcmTransport(config, session, logger)
            return NeteaseClient(
                transport,
                session,
                historyStore,
                playbackReportGateway ?: WeblogPlaybackReportGateway(transport),
            )
        }
    }
}
