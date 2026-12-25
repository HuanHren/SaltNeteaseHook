package local.salt.netease.handoff;

import java.net.URI;
import local.salt.netease.playback.PlaybackReceipt;
import local.salt.netease.playback.PlaybackState;
import local.salt.netease.playback.QueueEntry;
import local.salt.netease.playback.QueueSnapshot;

/** A temporary, user-playback-scoped importance lease, not an always-on keepalive. */
final class ActivePlaybackPriority {
    interface Binding {
        boolean acquire();
        void release();
    }

    private final Binding binding;
    private Object owner;
    private QueueSnapshot snapshot;
    private long sequence;
    private boolean held;
    private boolean attempted;

    ActivePlaybackPriority(Binding binding) { this.binding = binding; }

    synchronized void begin(Object newOwner, QueueSnapshot queue) {
        if (owner == newOwner && snapshot != null
                && snapshot.getRequestId().equals(queue.getRequestId())
                && snapshot.getQueueId().equals(queue.getQueueId())
                && snapshot.getRevision() == queue.getRevision()) return;
        end();
        owner = newOwner;
        snapshot = queue;
        sequence = Long.MIN_VALUE;
    }

    synchronized void observe(Object source, PlaybackReceipt receipt) {
        if (owner != source || snapshot == null || receipt == null
                || !snapshot.getRequestId().equals(receipt.getRequestId())
                || !snapshot.getQueueId().equals(receipt.getQueueId())
                || snapshot.getRevision() != receipt.getRevision()
                || receipt.getSequence() <= sequence) return;
        sequence = receipt.getSequence();
        PlaybackState state = receipt.getState();
        switch (state) {
            case PLAYING:
            case PLAYBACK_CONFIRMED:
            case BUFFERING:
            case OUTPUT_UNCONFIRMED:
                QueueEntry entry = receipt.getEntryId() == null ? null
                        : snapshot.findEntry(receipt.getEntryId());
                if (!bridgeEntry(entry)) {
                    release();
                    break;
                }
                if (!attempted) {
                    attempted = true;
                    held = binding.acquire();
                }
                break;
            case PAUSED:
                release();
                break;
            case COMPLETED:
            case FAILED:
            case CANCELLED:
            case TIMEOUT:
            case IDLE:
                end();
                break;
            default:
                // Queue preparation/confirmation alone is not proof of active streaming.
                break;
        }
    }

    synchronized void cancel(Object source, String requestId) {
        if (owner == source && snapshot != null && snapshot.getRequestId().equals(requestId)) end();
    }

    synchronized void releaseOwner(Object source) {
        if (owner == source) end();
    }

    private void end() {
        release();
        owner = null;
        snapshot = null;
        sequence = Long.MIN_VALUE;
    }

    private void release() {
        if (held) {
            held = false;
            binding.release();
        }
        attempted = false;
    }

    private static boolean bridgeEntry(QueueEntry entry) {
        if (entry == null || !entry.hasAudio()) return false;
        try {
            URI uri = URI.create(entry.getAudioUri());
            return "content".equals(uri.getScheme())
                    && "local.salt.netease.audio".equals(uri.getAuthority())
                    && uri.getPath() != null && uri.getPath().startsWith("/audio/");
        } catch (IllegalArgumentException invalid) {
            return false;
        }
    }
}
