package local.salt.netease.playback;

import local.salt.netease.model.Song;

/** Resolves queue audio on the coordinator worker. */
public interface QueueAudioResolver {
    final class Result {
        private final String uri;
        private final long size;
        private final local.salt.netease.model.AudioSource source;
        private final boolean available;

        public Result(String uri, long size, local.salt.netease.model.AudioSource source,
                      boolean available) {
            this.uri = uri;
            this.size = size;
            this.source = source;
            this.available = available;
        }

        public static Result available(String uri, long size,
                                       local.salt.netease.model.AudioSource source) {
            return new Result(uri, size, source, true);
        }

        public static Result unavailable() {
            return new Result(null, 0L, null, false);
        }

        public String getUri() {
            return uri;
        }

        public long getSize() {
            return size;
        }

        public local.salt.netease.model.AudioSource getSource() {
            return source;
        }

        public boolean isAvailable() {
            return available;
        }
    }

    /** Called on the coordinator worker. A null result also means no authorized source. */
    Result resolve(Song song) throws Exception;

    /**
     * True only when resolution is local and cheap, such as creating a signed lazy Provider URI.
     * Network URL lookup and cache downloads must keep the default eager boundary.
     */
    default boolean isLazy() {
        return false;
    }
}
