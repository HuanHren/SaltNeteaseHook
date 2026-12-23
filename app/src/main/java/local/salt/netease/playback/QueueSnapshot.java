package local.salt.netease.playback;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/** Fully resolved, immutable candidate queue submitted to a host exactly once. */
public final class QueueSnapshot {
    public enum PreparationError {
        EMPTY_QUEUE,
        INVALID_START_INDEX,
        NO_PLAYABLE_ENTRIES
    }

    public static final class PreparationException extends Exception {
        private final PreparationError error;

        PreparationException(PreparationError error, String message) {
            super(message);
            this.error = error;
        }

        public PreparationError getError() {
            return error;
        }
    }

    private final String requestId;
    private final String queueId;
    private final long revision;
    private final long sessionEpoch;
    private final List<QueueEntry> entries;
    private final int startIndex;
    private final int skippedCount;

    private QueueSnapshot(String requestId, String queueId, long revision, long sessionEpoch,
                          List<QueueEntry> entries, int startIndex, int skippedCount) {
        this.requestId = requestId;
        this.queueId = queueId;
        this.revision = revision;
        this.sessionEpoch = sessionEpoch;
        this.entries = Collections.unmodifiableList(new ArrayList<>(entries));
        this.startIndex = startIndex;
        this.skippedCount = skippedCount;
    }

    /**
     * Candidates correspond one-to-one with request entries. Unresolved or restricted candidates
     * are removed. If the requested entry is unavailable, the nearest following entry is selected,
     * then the nearest preceding entry.
     */
    public static QueueSnapshot prepare(PlaybackRequest request,
                                        List<QueueEntry> candidates) throws PreparationException {
        List<QueueEntry> original = request.getEntries();
        if (original.isEmpty()) {
            throw new PreparationException(PreparationError.EMPTY_QUEUE, "歌单为空");
        }
        if (request.getStartIndex() < 0 || request.getStartIndex() >= original.size()) {
            throw new PreparationException(PreparationError.INVALID_START_INDEX, "起播位置无效");
        }
        if (candidates.size() != original.size()) {
            throw new IllegalArgumentException("candidates must match request entries");
        }
        List<QueueEntry> playable = new ArrayList<>();
        int requestedPlayableIndex = -1;
        int following = -1;
        int preceding = -1;
        Set<String> entryIds = new HashSet<>();
        for (int originalIndex = 0; originalIndex < candidates.size(); originalIndex++) {
            QueueEntry candidate = candidates.get(originalIndex);
            QueueEntry requested = original.get(originalIndex);
            if (!requested.getEntryId().equals(candidate.getEntryId())) {
                throw new IllegalArgumentException("Candidate entry identity changed");
            }
            if (requested.getSong().getId() != candidate.getSong().getId()) {
                throw new IllegalArgumentException("Candidate song identity changed");
            }
            if (!candidate.getSong().isPlayable() || !candidate.hasAudio()) {
                continue;
            }
            if (!entryIds.add(candidate.getEntryId())) {
                throw new IllegalArgumentException("Duplicate entryId: " + candidate.getEntryId());
            }
            int newIndex = playable.size();
            playable.add(candidate);
            if (originalIndex == request.getStartIndex()) {
                requestedPlayableIndex = newIndex;
            }
            if (originalIndex > request.getStartIndex() && following < 0) {
                following = newIndex;
            }
            if (originalIndex < request.getStartIndex()) {
                preceding = newIndex;
            }
        }
        if (playable.isEmpty()) {
            throw new PreparationException(PreparationError.NO_PLAYABLE_ENTRIES,
                    "没有可播放的歌曲");
        }
        int start = requestedPlayableIndex >= 0 ? requestedPlayableIndex
                : following >= 0 ? following : preceding;
        if (start < 0) {
            throw new PreparationException(PreparationError.NO_PLAYABLE_ENTRIES,
                    "起播歌曲不可用");
        }
        return new QueueSnapshot(request.getRequestId(), request.getQueueId(), request.getRevision(),
                request.getSessionEpoch(), playable, start, original.size() - playable.size());
    }

    public String getRequestId() {
        return requestId;
    }

    public String getQueueId() {
        return queueId;
    }

    public long getRevision() {
        return revision;
    }

    public long getSessionEpoch() {
        return sessionEpoch;
    }

    public List<QueueEntry> getEntries() {
        return entries;
    }

    public int getStartIndex() {
        return startIndex;
    }

    public String getStartEntryId() {
        return entries.get(startIndex).getEntryId();
    }

    public int getSkippedCount() {
        return skippedCount;
    }

    public QueueSnapshot withSkippedCount(int count) {
        if (count < 0) {
            throw new IllegalArgumentException("skippedCount must be non-negative");
        }
        return new QueueSnapshot(requestId, queueId, revision, sessionEpoch, entries, startIndex,
                count);
    }

    public QueueEntry findEntry(String entryId) {
        if (entryId == null) {
            return null;
        }
        for (QueueEntry entry : entries) {
            if (entryId.equals(entry.getEntryId())) {
                return entry;
            }
        }
        return null;
    }
}
