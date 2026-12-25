package local.salt.netease.audio;

public interface AudioSourceResolver {
    /** Production resolvers must check this before cache hits as well as before network refresh. */
    default void requireCurrentAccount(String accountKey) throws Exception {
        // Standalone injected fixture/custom resolvers have no ambient module account.
    }

    /** Resolves only the requested song. Implementations must not resolve adjacent queue entries. */
    AudioGrant resolve(String accountId, long songId, AudioSourceInfo.Level requestedLevel,
                       CancellationToken token) throws Exception;
}
