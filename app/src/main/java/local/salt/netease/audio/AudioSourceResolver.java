package local.salt.netease.audio;

public interface AudioSourceResolver {
    /** Resolves only the requested song. Implementations must not resolve adjacent queue entries. */
    AudioGrant resolve(String accountId, long songId, AudioSourceInfo.Level requestedLevel,
                       CancellationToken token) throws Exception;
}
