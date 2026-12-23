package local.salt.netease.audio;

import java.io.IOException;
import java.io.RandomAccessFile;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;

/** Positional FileChannel reads are safe across provider binder threads. */
public final class FileAudioReadSession implements AudioReadSession {
    private final FileChannel channel;
    private final long length;

    public FileAudioReadSession(AudioBlobStore.CacheEntry entry) throws IOException {
        this.channel = new RandomAccessFile(entry.getFile(), "r").getChannel();
        this.length = entry.getLength();
    }

    @Override
    public long length(CancellationToken token) throws IOException {
        token.throwIfCancelled();
        return length;
    }

    @Override
    public int read(long position, byte[] buffer, int offset, int count,
                    CancellationToken token) throws IOException {
        if (position < 0L || buffer == null || offset < 0 || count < 0
                || offset > buffer.length - count) {
            throw new IndexOutOfBoundsException("Invalid audio read");
        }
        token.throwIfCancelled();
        if (count == 0) {
            return 0;
        }
        if (position >= length) {
            return -1;
        }
        int wanted = (int) Math.min((long) count, length - position);
        int read = channel.read(ByteBuffer.wrap(buffer, offset, wanted), position);
        if (read < 0) {
            throw new IOException("Validated cache file was truncated while open");
        }
        return read;
    }

    @Override
    public void close() throws IOException {
        channel.close();
    }
}
