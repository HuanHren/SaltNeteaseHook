package local.salt.netease.audio;

import java.io.IOException;
import java.io.InputStream;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.Map;

/** Lazy random reader with bounded block metadata/data and immutable source-version sessions. */
public final class RangedAudioReader implements AudioReadSession {
    public interface GrantRefresher {
        AudioGrant refresh(AudioGrant previous, CancellationToken token) throws Exception;
    }

    private static final Block FILE = new Block(-1L, null);
    private static final Block EOF = new Block(-2L, null);

    private final Object networkLock = new Object();
    private final AudioBlobStore store;
    private final HttpTransport transport;
    private final AudioDownloader downloader;
    private final GrantRefresher refresher;
    private final int blockSize;
    private final int maxBlocks;
    private final LinkedHashMap<Long, byte[]> blocks =
            new LinkedHashMap<>(16, 0.75f, true);
    private final AudioCancellation closeCancellation = new AudioCancellation();
    private volatile RemoteState state;
    private volatile FileAudioReadSession file;
    private volatile boolean closed;

    public RangedAudioReader(AudioGrant initialGrant, AudioBlobStore store,
                             HttpTransport transport, AudioDownloader downloader,
                             GrantRefresher refresher, int blockSize, int maxBlocks)
            throws IOException {
        if (initialGrant == null || store == null || transport == null || downloader == null
                || blockSize <= 0 || maxBlocks <= 0) {
            throw new IllegalArgumentException("Invalid ranged reader arguments");
        }
        this.store = store;
        this.transport = transport;
        this.downloader = downloader;
        this.refresher = refresher;
        this.blockSize = blockSize;
        this.maxBlocks = maxBlocks;
        this.state = new RemoteState(initialGrant, -1L, null);
        AudioBlobStore.CacheEntry cached = store.findValid(initialGrant.cacheKey());
        if (cached != null) {
            this.file = new FileAudioReadSession(cached);
        }
    }

    @Override
    public long length(CancellationToken token) throws Exception {
        token.throwIfCancelled();
        checkOpen();
        FileAudioReadSession complete = file;
        if (complete != null) {
            return complete.length(token);
        }
        if (state.length >= 0L) {
            return state.length;
        }
        try (CombinedCancellationToken linked = linked(token)) {
            Block first = blockFor(0L, linked);
            if (first == FILE) {
                return file.length(linked);
            }
            if (state.length < 0L) {
                throw new IOException("Server did not establish an audio length");
            }
            return state.length;
        }
    }

    @Override
    public int read(long position, byte[] buffer, int offset, int count,
                    CancellationToken token) throws Exception {
        if (position < 0L || buffer == null || offset < 0 || count < 0
                || offset > buffer.length - count) {
            throw new IndexOutOfBoundsException("Invalid audio read");
        }
        token.throwIfCancelled();
        checkOpen();
        if (count == 0) {
            return 0;
        }
        try (CombinedCancellationToken linked = linked(token)) {
            FileAudioReadSession complete = file;
            if (complete != null) {
                return complete.read(position, buffer, offset, count, linked);
            }
            long knownLength = state.length;
            if (knownLength >= 0L && position >= knownLength) {
                return -1;
            }
            int wanted = knownLength < 0L ? count : (int) Math.min((long) count,
                    knownLength - position);
            int copied = 0;
            while (copied < wanted) {
                complete = file;
                if (complete != null) {
                    return complete.read(position, buffer, offset, count, linked);
                }
                long currentPosition = position + copied;
                long index = currentPosition / blockSize;
                Block block = blockFor(index, linked);
                if (block == FILE) {
                    continue;
                }
                if (block == EOF) {
                    return copied == 0 ? -1 : copied;
                }
                int inBlock = (int) (currentPosition % blockSize);
                if (inBlock >= block.data.length) {
                    return copied == 0 ? -1 : copied;
                }
                int amount = Math.min(wanted - copied, block.data.length - inBlock);
                System.arraycopy(block.data, inBlock, buffer, offset + copied, amount);
                copied += amount;
            }
            return copied;
        }
    }

    private Block blockFor(long index, CancellationToken token) throws Exception {
        token.throwIfCancelled();
        checkOpen();
        FileAudioReadSession complete = file;
        if (complete != null) {
            return FILE;
        }
        long start = Math.multiplyExact(index, (long) blockSize);
        boolean refreshed = false;
        while (true) {
            synchronized (networkLock) {
                token.throwIfCancelled();
                checkOpen();
                if (file != null) {
                    return FILE;
                }
                long knownLength = state.length;
                if (knownLength >= 0L && start >= knownLength) {
                    return EOF;
                }
                byte[] cached = blocks.get(index);
                if (cached != null) {
                    return new Block(index, cached);
                }
                long end = knownLength < 0L ? start + blockSize - 1L
                        : Math.min(start + blockSize - 1L, knownLength - 1L);
                if (end < start) {
                    end = Long.MAX_VALUE;
                }
                RemoteState before = state;
                HttpTransport.Response response = transport.execute(
                        HttpTransport.Request.range(before.grant, start, end), token);
                try (HttpTransport.Response closeable = response) {
                    int status = response.getStatusCode();
                    if (status == 200) {
                        AudioBlobStore.CacheEntry entry = downloader.consumeComplete(before.grant,
                                response, before.length, token);
                        openComplete(entry);
                        return FILE;
                    }
                    if (status == 206) {
                        RangeHeaders.ContentRange range = RangeHeaders.requireSatisfied(response,
                                start, end);
                        String validator = RangeHeaders.validator(response);
                        ensureSameVersion(before, range.total, validator);
                        byte[] data = readExact(response.getBody(), range.length(), token);
                        state = new RemoteState(before.grant, range.total,
                                validator != null ? validator : before.validator);
                        putBlock(index, data);
                        return new Block(index, data);
                    }
                    if (status == 401 || status == 403) {
                        if (refreshed || refresher == null) {
                            throw new HttpStatusException(status,
                                    "Audio authorization failed: HTTP " + status);
                        }
                        refresh(before, token);
                        refreshed = true;
                        continue;
                    }
                    if (status == 416) {
                        RangeHeaders.ContentRange range = RangeHeaders.requireUnsatisfied(response);
                        if (before.length < 0L && start >= range.total) {
                            state = new RemoteState(before.grant, range.total, before.validator);
                            return EOF;
                        }
                        if (refreshed || refresher == null) {
                            throw new RangeNotSatisfiableException(range.total);
                        }
                        refresh(before, token);
                        refreshed = true;
                        continue;
                    }
                    throw new HttpStatusException(status, "Unexpected audio HTTP status " + status);
                } catch (SourceChangedException error) {
                    if (refreshed || refresher == null) {
                        throw error;
                    }
                    refresh(before, token);
                    refreshed = true;
                } catch (RangeNotSatisfiableException error) {
                    if (refreshed || refresher == null || before.length < 0L) {
                        throw error;
                    }
                    refresh(before, token);
                    refreshed = true;
                }
            }
        }
    }

    private void ensureSameVersion(RemoteState before, long total, String validator)
            throws SourceChangedException {
        if (before.length >= 0L && before.length != total) {
            throw new SourceChangedException("Remote audio length changed from " + before.length
                    + " to " + total);
        }
        if (before.validator != null && validator != null && !before.validator.equals(validator)) {
            throw new SourceChangedException("Remote audio validator changed");
        }
    }

    private void refresh(RemoteState previous, CancellationToken token) throws Exception {
        if (state != previous) {
            blocks.clear();
            return;
        }
        AudioGrant fresh = refresher.refresh(previous.grant, token);
        validateGrant(previous.grant, fresh);
        state = new RemoteState(fresh, -1L, null);
        blocks.clear();
        AudioBlobStore.CacheEntry cached = store.findValid(fresh.cacheKey());
        if (cached != null) {
            openComplete(cached);
        }
    }

    private static void validateGrant(AudioGrant previous, AudioGrant fresh) throws IOException {
        if (fresh == null || !fresh.getAccountId().equals(previous.getAccountId())
                || fresh.getSongId() != previous.getSongId()
                || fresh.getSourceInfo().getRequestedLevel()
                != previous.getSourceInfo().getRequestedLevel()) {
            throw new IOException("Refreshed grant changed account, song or requested level");
        }
    }

    private void openComplete(AudioBlobStore.CacheEntry entry) throws IOException {
        FileAudioReadSession opened = new FileAudioReadSession(entry);
        if (closed) {
            opened.close();
            throw new IOException("Audio reader is closed");
        }
        file = opened;
        blocks.clear();
    }

    private void putBlock(long index, byte[] data) {
        blocks.put(index, data);
        while (blocks.size() > maxBlocks) {
            Iterator<Map.Entry<Long, byte[]>> iterator = blocks.entrySet().iterator();
            iterator.next();
            iterator.remove();
        }
    }

    private static byte[] readExact(InputStream input, long expected, CancellationToken token)
            throws IOException {
        if (expected < 0L || expected > Integer.MAX_VALUE - 8L) {
            throw new IOException("Invalid range body length");
        }
        byte[] result = new byte[(int) expected];
        int offset = 0;
        while (offset < result.length) {
            token.throwIfCancelled();
            int read = input.read(result, offset, result.length - offset);
            if (read < 0) {
                throw new IOException("Truncated HTTP 206 body");
            }
            if (read == 0) {
                int value = input.read();
                if (value < 0) {
                    throw new IOException("Truncated HTTP 206 body");
                }
                result[offset++] = (byte) value;
            } else {
                offset += read;
            }
        }
        token.throwIfCancelled();
        if (input.read() >= 0) {
            throw new IOException("HTTP 206 body exceeds Content-Range");
        }
        return result;
    }

    private CombinedCancellationToken linked(CancellationToken caller) {
        return new CombinedCancellationToken(caller, closeCancellation);
    }

    private void checkOpen() throws IOException {
        if (closed) {
            throw new IOException("Audio reader is closed");
        }
    }

    @Override
    public void close() throws IOException {
        if (closed) {
            return;
        }
        closed = true;
        closeCancellation.cancel();
        synchronized (networkLock) {
            blocks.clear();
            FileAudioReadSession complete = file;
            file = null;
            if (complete != null) {
                complete.close();
            }
        }
    }

    private static final class RemoteState {
        private final AudioGrant grant;
        private volatile long length;
        private final String validator;

        private RemoteState(AudioGrant grant, long length, String validator) {
            this.grant = grant;
            this.length = length;
            this.validator = validator;
        }
    }

    private static final class Block {
        private final long index;
        private final byte[] data;

        private Block(long index, byte[] data) {
            this.index = index;
            this.data = data;
        }
    }
}
