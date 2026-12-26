package local.salt.netease.audio;

import java.io.IOException;
import java.io.EOFException;
import java.io.ByteArrayOutputStream;
import java.net.SocketException;
import java.net.SocketTimeoutException;
import java.util.function.LongSupplier;
import local.salt.netease.diagnostics.PlaybackDiagnostics;
import java.io.InputStream;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.Map;

/** Lazy random reader with bounded block metadata/data and immutable source-version sessions. */
public final class RangedAudioReader implements AudioReadSession {
    public interface GrantRefresher {
        AudioGrant refresh(AudioGrant previous, CancellationToken token) throws Exception;
    }

    private static final int MAX_FRAGMENTS_PER_BLOCK = 64;
    private static final long URL_EXPIRY_SAFETY_MS = 5_000L;
    private static final Block FILE = new Block(-1L, null);
    private static final Block EOF = new Block(-2L, null);

    private final java.util.concurrent.locks.ReentrantLock networkLock =
            new java.util.concurrent.locks.ReentrantLock();
    private final java.util.concurrent.atomic.AtomicInteger demand = new java.util.concurrent.atomic.AtomicInteger();
    private volatile AudioCancellation speculative;
    private boolean speculationDisabled; // guarded by networkLock
    private static final int MAX_AHEAD_BLOCKS = 4;
    private final AudioBlobStore store;
    private final HttpTransport transport;
    private final AudioDownloader downloader;
    private final GrantRefresher refresher;
    private final int blockSize;
    private final int maxBlocks;
    private final LongSupplier clock;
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
        this(initialGrant, store, transport, downloader, refresher, blockSize, maxBlocks,
                System::currentTimeMillis);
    }

    RangedAudioReader(AudioGrant initialGrant, AudioBlobStore store,
                      HttpTransport transport, AudioDownloader downloader,
                      GrantRefresher refresher, int blockSize, int maxBlocks,
                      LongSupplier clock) throws IOException {
        if (initialGrant == null || store == null || transport == null || downloader == null
                || blockSize <= 0 || maxBlocks <= 0 || clock == null) {
            throw new IllegalArgumentException("Invalid ranged reader arguments");
        }
        this.store = store;
        this.transport = transport;
        this.downloader = downloader;
        this.refresher = refresher;
        this.blockSize = blockSize;
        this.maxBlocks = maxBlocks;
        this.clock = clock;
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
                    if (state.length >= 0L && currentPosition >= state.length) {
                        return copied == 0 ? -1 : copied;
                    }
                    // A short non-final read is an I/O failure, never an artificial EOF.
                    throw new IOException("Audio block ended before the declared resource length");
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
        long start = Math.multiplyExact(index, (long) blockSize);
        demand.incrementAndGet();
        cancelSpeculative();
        networkLock.lock();
        try {
            token.throwIfCancelled();
            checkOpen();
            if (file != null) return FILE;
            long knownLength = state.length;
            if (knownLength >= 0L && start >= knownLength) return EOF;
            byte[] cached = blocks.get(index);
            if (cached != null) return new Block(index, cached);

            // A 206 may legally cover only a prefix of the requested range. Assemble the
            // full block before publishing it. A short prefix is not an end-of-file marker.
            ByteArrayOutputStream assembled = new ByteArrayOutputStream(blockSize);
            boolean refreshed = false;
            boolean retried = false;
            int fragments = 0;
            while (true) {
                token.throwIfCancelled();
                checkOpen();
                if (file != null) return FILE;
                RemoteState before = state;
                if (before.length >= 0L && start >= before.length) return EOF;
                if (!refreshed && refresher != null &&
                        before.grant.isExpired(clock.getAsLong(), URL_EXPIRY_SAFETY_MS)) {
                    refresh(before, token);
                    refreshed = true;
                    continue;
                }
                long requestedStart = start + assembled.size();
                long blockEnd = start > Long.MAX_VALUE - blockSize + 1L
                        ? Long.MAX_VALUE : start + blockSize - 1L;
                long requestedEnd = before.length < 0L ? blockEnd
                        : Math.min(blockEnd, before.length - 1L);
                if (requestedStart > requestedEnd) {
                    byte[] data = assembled.toByteArray();
                    putBlock(index, data);
                    return new Block(index, data);
                }
                try (HttpTransport.Response response = transport.execute(
                        HttpTransport.Request.range(before.grant, requestedStart, requestedEnd), token)) {
                    int status = response.getStatusCode();
                    if (status == 200) {
                        long total = response.getContentLength();
                        String validator = RangeHeaders.validator(response);
                        if (total >= 0L) ensureSameVersion(before, total, validator);
                        else verifyValidator(before, validator);
                        AudioBlobStore.CacheEntry entry = downloader.consumeComplete(before.grant,
                                response, before.length, token);
                        openComplete(entry);
                        return FILE;
                    }
                    if (status == 206) {
                        RangeHeaders.ContentRange range = RangeHeaders.requireSatisfied(response,
                                requestedStart, requestedEnd);
                        String validator = RangeHeaders.validator(response);
                        ensureSameVersion(before, range.total, validator);
                        byte[] data = readExact(response.getBody(), range.length(), token);
                        state = new RemoteState(before.grant, range.total,
                                validator != null ? validator : before.validator, before.requirePinnedValidator);
                        assembled.write(data, 0, data.length);
                        fragments++;
                        if (assembled.size() == blockSize || range.end == range.total - 1L) {
                            byte[] complete = assembled.toByteArray();
                            putBlock(index, complete);
                            return new Block(index, complete);
                        }
                        if (fragments >= MAX_FRAGMENTS_PER_BLOCK) {
                            throw new IOException("Audio response made insufficient range progress");
                        }
                        continue;
                    }
                    if (status == 401 || status == 403) {
                        if (refreshed || refresher == null) {
                            throw new HttpStatusException(status, "Audio authorization failed: HTTP " + status);
                        }
                        refresh(before, token);
                        refreshed = true;
                        continue;
                    }
                    if (status == 416) {
                        RangeHeaders.ContentRange range = RangeHeaders.requireUnsatisfied(response);
                        if (before.length < 0L && start >= range.total && assembled.size() == 0) {
                            state = new RemoteState(before.grant, range.total, before.validator);
                            return EOF;
                        }
                        throw new RangeNotSatisfiableException(range.total);
                    }
                    throw new HttpStatusException(status, "Unexpected audio HTTP status " + status);
                } catch (SourceChangedException error) {
                    if (refreshed || refresher == null) throw error;
                    // Request another authorization once; the open file may never change
                    // its byte identity, established length or validator during renewal.
                    refresh(before, token);
                    refreshed = true;
                } catch (RangeNotSatisfiableException error) {
                    if (refreshed || refresher == null || before.length < 0L) throw error;
                    refresh(before, token);
                    refreshed = true;
                } catch (IOException error) {
                    token.throwIfCancelled();
                    if (retried || !isTransient(error)) throw error;
                    // Re-read only the current uncommitted fragment. A prior successful
                    // fragment is kept, and no state/permission failure is retried here.
                    retried = true;
                    PlaybackDiagnostics.record(null, null, PlaybackDiagnostics.Stage.AUDIO_RANGE_READ,
                            PlaybackDiagnostics.Outcome.SKIPPED, 0L,
                            "retry offset=" + requestedStart + " error=" + error.getClass().getSimpleName()
                                    + (error instanceof HttpStatusException ? " http=" + ((HttpStatusException) error).getStatusCode() : ""), null);
                }
            }
        } finally {
            networkLock.unlock();
            demand.decrementAndGet();
        }
    }

    /**
     * Experimental, externally scheduled read-ahead. Caller MUST have evidence of the
     * actual current decoder descriptor and two completed adjacent reads (not metadata
     * probes), and supply a revocable current-account/descriptor guard. Not wired to
     * ambiguous provider opens. One short contiguous batch, same grant/version only.
     *
     * Demand cancels this request before waiting for the shared reader lock. The transport
     * must observe cancellation; a stuck platform network stack can still delay demand.
     * Never call from a proxy callback or main thread. No retries, refresh, whole-file
     * fallback or disk writes; failure disables speculation for this descriptor.
     */
    int prefetchFollowingBlocks(long previousOffset, int previousCount, long offset, int count,
                                java.util.function.BooleanSupplier isCurrent,
                                CancellationToken caller) throws Exception {
        if (previousOffset < 0L || previousCount <= 0 || count <= 0
                || previousOffset > Long.MAX_VALUE - previousCount
                || previousOffset + previousCount != offset
                || offset > Long.MAX_VALUE - count || !isCurrent.getAsBoolean()
                || caller.isCancelled() || demand.get() != 0 || !networkLock.tryLock()) return 0;
        AudioCancellation operation = new AudioCancellation();
        int filled = 0;
        try (CombinedCancellationToken owner = linked(caller);
             CombinedCancellationToken token = new CombinedCancellationToken(owner, operation)) {
            speculative = operation;
            if (closed || speculationDisabled || file != null || demand.get() != 0
                    || state.length < 0L || !strongValidator(state.validator)
                    || state.grant.isExpired(clock.getAsLong(), URL_EXPIRY_SAFETY_MS)) return 0;
            long consumed = offset + count;
            long lastConsumed = (consumed - 1L) / blockSize;
            // Prove the reported demand actually reached this block. Never leap over
            // unconsumed holes or evict any block ahead of the confirmed consumption.
            if (!blocks.containsKey(lastConsumed)) return 0;
            for (int i = 1; i <= Math.min(MAX_AHEAD_BLOCKS, maxBlocks - 1); i++) {
                if (!isCurrent.getAsBoolean() || demand.get() != 0 || token.isCancelled()) break;
                long index = lastConsumed + i;
                if (index <= lastConsumed || index > Long.MAX_VALUE / blockSize) break;
                long start = index * blockSize;
                RemoteState before = state;
                if (start >= before.length || before.grant.isExpired(clock.getAsLong(), URL_EXPIRY_SAFETY_MS)) break;
                if (blocks.containsKey(index)) continue;
                Long evict = null;
                if (blocks.size() >= maxBlocks) {
                    for (Long cached : blocks.keySet()) if (cached < lastConsumed) { evict = cached; break; }
                    if (evict == null) break;
                }
                long end = start + Math.min((long) blockSize, before.length - start) - 1L;
                try (HttpTransport.Response response = transport.execute(
                        HttpTransport.Request.range(before.grant, start, end), token)) {
                    if (response.getStatusCode() != 206) {
                        speculationDisabled = true;
                        break;
                    }
                    RangeHeaders.ContentRange range = RangeHeaders.requireSatisfied(response, start, end);
                    String validator = RangeHeaders.validator(response);
                    ensureSameVersion(before, range.total, validator);
                    // Speculation never assembles fragments or accepts unpinned identity.
                    if (range.end != end || !strongValidator(before.validator)
                            || !java.util.Objects.equals(before.validator, validator)) {
                        speculationDisabled = true;
                        break;
                    }
                    byte[] data = readExact(response.getBody(), range.length(), token);
                    if (!isCurrent.getAsBoolean() || demand.get() != 0 || token.isCancelled()) break;
                    if (evict != null) blocks.remove(evict);
                    putBlock(index, data);
                    filled++;
                } catch (IOException failure) {
                    if (!token.isCancelled()) speculationDisabled = true;
                    break;
                }
            }
            return filled;
        } finally {
            speculative = null;
            networkLock.unlock();
        }
    }

    private void cancelSpeculative() {
        AudioCancellation active = speculative;
        if (active != null) active.cancel();
    }

    private static boolean isTransient(IOException error) {
        if (error instanceof SocketTimeoutException || error instanceof SocketException
                || error instanceof EOFException) return true;
        if (error instanceof HttpStatusException) {
            int status = ((HttpStatusException) error).getStatusCode();
            return status == 408 || status == 500 || status == 502 || status == 503 || status == 504;
        }
        return false;
    }

    private void ensureSameVersion(RemoteState before, long total, String validator)
            throws SourceChangedException {
        if (before.length >= 0L && before.length != total) {
            throw new SourceChangedException("Remote audio length changed from " + before.length
                    + " to " + total);
        }
        verifyValidator(before, validator);
    }

    private static void verifyValidator(RemoteState before, String validator) throws SourceChangedException {
        if (before.requirePinnedValidator && !java.util.Objects.equals(before.validator, validator)) {
            throw new SourceChangedException("Refreshed unknown-version source did not confirm its validator");
        }
        if (before.validator != null && validator != null && !before.validator.equals(validator)) {
            throw new SourceChangedException("Remote audio validator changed");
        }
    }

    private static boolean strongValidator(String validator) {
        // RangeHeaders.validator starts with ETag followed by a newline and Last-Modified.
        return validator != null && validator.startsWith("\"") && validator.indexOf("\"\n", 1) >= 1;
    }

    private void refresh(RemoteState previous, CancellationToken token) throws Exception {
        if (state != previous) return;
        AudioGrant fresh;
        try {
            fresh = refresher.refresh(previous.grant, token);
            validateGrant(previous.grant, fresh);
            if (previous.grant.getSourceInfo().getVersion() == 0L && previous.length >= 0L
                    && !strongValidator(previous.validator)) {
                throw new SourceChangedException("Cannot confirm refreshed audio bytes without a known version or strong validator");
            }
            PlaybackDiagnostics.success(null, null, PlaybackDiagnostics.Stage.AUDIO_GRANT_RENEWAL,
                    0L, "sameIdentity=true");
        } catch (Exception error) {
            PlaybackDiagnostics.record(null, null, PlaybackDiagnostics.Stage.AUDIO_GRANT_RENEWAL,
                    PlaybackDiagnostics.Outcome.FAILED, 0L, "error=" + error.getClass().getSimpleName(), null);
            throw error;
        }
        // Existing cached blocks were authorized for the exact same source identity.
        // Retain the pinned length and validator, not just the account/song ID.
        boolean requireValidator = previous.requirePinnedValidator
                || (previous.grant.getSourceInfo().getVersion() == 0L && previous.length >= 0L);
        state = new RemoteState(fresh, previous.length, previous.validator, requireValidator);
        // A cache hit for unknown version lacks the remote validator needed to resume.
        AudioBlobStore.CacheEntry cached = requireValidator ? null : store.findValid(fresh.cacheKey());
        if (cached != null) {
            if (previous.length >= 0L && previous.length != cached.getLength()) {
                throw new SourceChangedException("Refreshed cache length changed");
            }
            openComplete(cached);
        }
    }

    private static void validateGrant(AudioGrant previous, AudioGrant fresh) throws IOException {
        if (fresh == null || !fresh.cacheKey().equals(previous.cacheKey())) {
            throw new SourceChangedException("Refreshed grant changed audio identity");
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
                throw new EOFException("Truncated HTTP 206 body");
            }
            if (read == 0) {
                int value = input.read();
                if (value < 0) {
                    throw new EOFException("Truncated HTTP 206 body");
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
        cancelSpeculative();
        networkLock.lock();
        try {
            blocks.clear();
            FileAudioReadSession complete = file;
            file = null;
            if (complete != null) {
                complete.close();
            }
        } finally {
            networkLock.unlock();
        }
    }

    private static final class RemoteState {
        private final AudioGrant grant;
        private volatile long length;
        private final String validator;
        private final boolean requirePinnedValidator;

        private RemoteState(AudioGrant grant, long length, String validator) {
            this(grant, length, validator, false);
        }

        private RemoteState(AudioGrant grant, long length, String validator, boolean requirePinnedValidator) {
            this.grant = grant;
            this.length = length;
            this.validator = validator;
            this.requirePinnedValidator = requirePinnedValidator;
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
