package local.salt.netease.audio;

import java.io.IOException;

/** Cache-only failure; messages contain no credentials or protected audio details. */
public final class CacheManagementException extends IOException {
    public CacheManagementException(String message) { super(message); }
}
