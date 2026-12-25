package local.salt.netease.host;

/** Exact, immutable host ABI profiles, selected only by the installed version code.
 * 13.1.0 symbols were checked against the supplied official arm64 APK (2026122401),
 * SHA-256 c2353bb3ba39495aaa7061607b12a314a5885e73a715fccde1af60d059566a46.
 * No nearest-version fallback: the obfuscated host symbols may change independently.
 */
public final class SaltHostContract {
    public final long versionCode;
    public final String versionName;
    public final String CONTROLLER_CLASS;
    public final String HOST_SONG_CLASS;
    public final String QUEUE_CLASS;
    public final String QUEUE_STATE_CLASS;
    public final String QUEUE_ITEM_CLASS;
    public final String QUEUE_MODE_CLASS;
    public final String MEDIA_SESSION_CLASS;
    public final String OUTPUT_CLASS;
    public final String MEDIA_ACTIVITY_CLASS;
    public final String PLAYBACK_MODE_CLASS;
    public final String SNAPSHOT_PARAMETER_CLASS;
    public final String CONTROLLER_INSTANCE;
    public final String QUEUE_FLOW;
    public final String CURRENT_SONG_FLOW;
    public final String PLAYING_FLOW;
    public final String SUBMIT_QUEUE;
    public final String PAUSE;
    public final String CONTROLLER_READY;
    public final String CHANGE_PLAYBACK_MODE;
    public final String PLAYBACK_PUBLICATION;
    public final String READ_MEDIA_SNAPSHOT;
    public final String QUEUE_PUBLICATION;
    public final String MEDIA_SESSION_PUBLICATION;
    public final String QUEUE_MODE;
    public final String NORMAL_QUEUE;
    public final String NORMAL_INDEX;
    public final String RANDOM_QUEUE;
    public final String RANDOM_INDEX;
    public final String QUEUE_ITEM_SONG;
    public final String RANDOM_MODE;
    public final String OUTPUT_SINGLETON;
    public final String OUTPUT_ACTIVE;
    public final String BUFFERING_ACTIVITY;
    public final String MEDIA_ACTIVITY;
    public final String MEDIA_POSITION;
    public final String MEDIA_SNAPSHOT_CLASS;

    // 13.1.0 only: signatures and field types checked against user APK DEX.
    public final String METADATA_COVER_CLASS;
    public final String METADATA_COVER_DECODE;
    public final String METADATA_COVER_CALLBACK_CLASS;
    public final String METADATA_COVER_CONTINUATION_CLASS;
    public final String METADATA_LYRIC_CLASS;
    public final String METADATA_LYRIC_CALLBACK_CLASS;
    public final String METADATA_LYRIC_FALLBACK_CLASS;
    public final String METADATA_LYRIC_RESULT_CLASS;
    public final String METADATA_LYRIC_FILE;
    public final String METADATA_LYRIC_READ;
    public final String METADATA_LYRIC_PARSE;
    public final String METADATA_LYRIC_DOCUMENT_FIELD;
    public final String METADATA_LYRIC_LINES_FIELD;

    public boolean hasNativeMetadataAbi() { return METADATA_COVER_CLASS != null; }

    private SaltHostContract(boolean newer) {
        versionCode = newer ? 2026122401L : 2026122201L;
        versionName = newer ? "13.1.0" : "13.0.0";
        CONTROLLER_CLASS = Salt1300Contract.CONTROLLER_CLASS;
        HOST_SONG_CLASS = Salt1300Contract.HOST_SONG_CLASS;
        QUEUE_CLASS = newer ? "androidx.media3.ao3" : Salt1300Contract.QUEUE_CLASS;
        QUEUE_STATE_CLASS = newer ? "androidx.media3.mo3" : Salt1300Contract.QUEUE_STATE_CLASS;
        QUEUE_ITEM_CLASS = newer ? "androidx.media3.do3" : Salt1300Contract.QUEUE_ITEM_CLASS;
        QUEUE_MODE_CLASS = newer ? "androidx.media3.in3" : Salt1300Contract.QUEUE_MODE_CLASS;
        MEDIA_SESSION_CLASS = newer ? "androidx.media3.ri2" : Salt1300Contract.MEDIA_SESSION_CLASS;
        OUTPUT_CLASS = newer ? "androidx.media3.ml4" : Salt1300Contract.OUTPUT_CLASS;
        MEDIA_ACTIVITY_CLASS = newer ? "androidx.media3.xi2" : Salt1300Contract.MEDIA_ACTIVITY_CLASS;
        PLAYBACK_MODE_CLASS = newer ? "androidx.media3.zv2" : Salt1300Contract.PLAYBACK_MODE_CLASS;
        SNAPSHOT_PARAMETER_CLASS = newer ? "androidx.media3.\u0a8f" : Salt1300Contract.SNAPSHOT_PARAMETER_CLASS;
        CONTROLLER_INSTANCE = Salt1300Contract.CONTROLLER_INSTANCE;
        QUEUE_FLOW = Salt1300Contract.QUEUE_FLOW;
        CURRENT_SONG_FLOW = Salt1300Contract.CURRENT_SONG_FLOW;
        PLAYING_FLOW = Salt1300Contract.PLAYING_FLOW;
        SUBMIT_QUEUE = Salt1300Contract.SUBMIT_QUEUE;
        PAUSE = Salt1300Contract.PAUSE;
        CONTROLLER_READY = Salt1300Contract.CONTROLLER_READY;
        CHANGE_PLAYBACK_MODE = Salt1300Contract.CHANGE_PLAYBACK_MODE;
        PLAYBACK_PUBLICATION = newer ? "\u088d" : Salt1300Contract.PLAYBACK_PUBLICATION;
        READ_MEDIA_SNAPSHOT = Salt1300Contract.READ_MEDIA_SNAPSHOT;
        QUEUE_PUBLICATION = Salt1300Contract.QUEUE_PUBLICATION;
        MEDIA_SESSION_PUBLICATION = newer ? "\u0863" : Salt1300Contract.MEDIA_SESSION_PUBLICATION;
        QUEUE_MODE = Salt1300Contract.QUEUE_MODE;
        NORMAL_QUEUE = Salt1300Contract.NORMAL_QUEUE;
        NORMAL_INDEX = Salt1300Contract.NORMAL_INDEX;
        RANDOM_QUEUE = Salt1300Contract.RANDOM_QUEUE;
        RANDOM_INDEX = Salt1300Contract.RANDOM_INDEX;
        QUEUE_ITEM_SONG = Salt1300Contract.QUEUE_ITEM_SONG;
        RANDOM_MODE = Salt1300Contract.RANDOM_MODE;
        OUTPUT_SINGLETON = Salt1300Contract.OUTPUT_SINGLETON;
        OUTPUT_ACTIVE = newer ? "\u0792" : Salt1300Contract.OUTPUT_ACTIVE;
        BUFFERING_ACTIVITY = Salt1300Contract.BUFFERING_ACTIVITY;
        MEDIA_ACTIVITY = Salt1300Contract.MEDIA_ACTIVITY;
        MEDIA_POSITION = Salt1300Contract.MEDIA_POSITION;
        METADATA_COVER_CLASS = newer ? "com.salt.music.service.SongPicture" : null;
        METADATA_COVER_DECODE = newer ? "decodeSongCover" : null;
        METADATA_COVER_CALLBACK_CLASS = newer ? "androidx.media3.zb0" : null;
        METADATA_COVER_CONTINUATION_CLASS = newer ? "androidx.media3.z0" : null;
        METADATA_LYRIC_CLASS = newer ? "androidx.media3.hz0" : null;
        METADATA_LYRIC_CALLBACK_CLASS = newer ? "androidx.media3.kb0" : null;
        METADATA_LYRIC_FALLBACK_CLASS = newer ? "androidx.media3.s22" : null;
        METADATA_LYRIC_RESULT_CLASS = newer ? "androidx.media3.a82" : null;
        METADATA_LYRIC_FILE = newer ? "\u037f" : null;
        METADATA_LYRIC_PARSE = newer ? "\u0528" : null;
        METADATA_LYRIC_READ = newer ? "\u0529" : null;
        METADATA_LYRIC_DOCUMENT_FIELD = newer ? "\u052a" : null;
        METADATA_LYRIC_LINES_FIELD = newer ? "\u0528" : null;
        MEDIA_SNAPSHOT_CLASS = newer ? "androidx.media3.yi2" : "androidx.media3.zf2";
    }

    private static final SaltHostContract V1300 = new SaltHostContract(false);
    private static final SaltHostContract V1310 = new SaltHostContract(true);

    public static SaltHostContract forVersion(long versionCode) {
        if (versionCode == V1300.versionCode) return V1300;
        if (versionCode == V1310.versionCode) return V1310;
        return null;
    }
}
