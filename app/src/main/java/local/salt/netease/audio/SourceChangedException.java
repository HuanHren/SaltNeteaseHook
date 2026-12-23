package local.salt.netease.audio;

import java.io.IOException;

/** Prevents bytes from two lengths/validators/versions entering one read session. */
public final class SourceChangedException extends IOException {
    public SourceChangedException(String message) {
        super(message);
    }
}
