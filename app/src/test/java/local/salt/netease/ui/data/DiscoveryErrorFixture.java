package local.salt.netease.ui.data;

import local.salt.netease.ncmapi.error.NcmException;

/** Synthetic errors from the transport contract; no network request or account. */
public final class DiscoveryErrorFixture {
    private DiscoveryErrorFixture() {}

    public static NcmException notFound(boolean http) {
        return new NcmException(NcmException.Kind.NOT_FOUND, "fixture list response",
                http ? 404 : null, http ? null : 404, null);
    }
}
