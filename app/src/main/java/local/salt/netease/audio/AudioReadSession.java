package local.salt.netease.audio;

import java.io.Closeable;
import java.io.IOException;

public interface AudioReadSession extends Closeable {
    long length(CancellationToken token) throws Exception;

    /** Returns -1 at EOF and zero only for a zero-length read. */
    int read(long position, byte[] buffer, int offset, int length,
             CancellationToken token) throws Exception;

    @Override
    void close() throws IOException;
}
