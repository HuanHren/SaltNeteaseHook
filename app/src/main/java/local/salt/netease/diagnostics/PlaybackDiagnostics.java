package local.salt.netease.diagnostics;

import java.text.SimpleDateFormat;
import java.util.ArrayDeque;
import java.util.Date;
import java.util.Locale;

/** Bounded, process-local playback evidence. No URLs, cookies, responses or audio contents. */
public final class PlaybackDiagnostics {
    public enum Stage {
        MODULE_LOADED,
        HOST_CONNECTED,
        HOST_VERSION_CHECKED,
        HOST_ADAPTER_INITIALIZED,
        CONTROLLER_READY,
        CAPABILITIES_CHECKED,
        PLAY_REQUEST_CREATED,
        AUDIO_RESOLVED,
        AUDIO_SOURCE_READY,
        PROVIDER_READY,
        HOST_SONG_CREATED,
        QUEUE_DISPATCHED,
        QUEUE_CONFIRMED,
        CURRENT_SONG_CONFIRMED,
        PLAYBACK_STARTED,
        AUDIO_OUTPUT_ACTIVE,
    }

    public enum Outcome {
        SUCCESS,
        FAILED,
        SKIPPED,
    }

    private static final int MAX_EVENTS = 192;
    private static final ArrayDeque<Event> EVENTS = new ArrayDeque<>();
    private static String processName = "unknown";
    private static String currentRequestId;

    private PlaybackDiagnostics() {
    }

    public static synchronized void configureProcess(String process) {
        processName = sanitize(process, 80);
    }

    public static void success(String requestId, String entryId, Stage stage, long durationMs,
                               String detail) {
        record(requestId, entryId, stage, Outcome.SUCCESS, durationMs, detail, null);
    }

    public static void skipped(String requestId, String entryId, Stage stage, String detail) {
        record(requestId, entryId, stage, Outcome.SKIPPED, 0L, detail, null);
    }

    public static void failure(String requestId, String entryId, Stage stage, long durationMs,
                               Throwable error) {
        record(requestId, entryId, stage, Outcome.FAILED, durationMs,
                error == null ? "unspecified" : sanitize(error.getMessage(), 180), error);
    }

    public static synchronized void record(String requestId, String entryId, Stage stage,
                                           Outcome outcome, long durationMs, String detail,
                                           Throwable error) {
        if (stage == null || outcome == null) {
            return;
        }
        String safeRequest = sanitize(requestId, 80);
        if (!safeRequest.isEmpty()) {
            currentRequestId = safeRequest;
        }
        if (EVENTS.size() == MAX_EVENTS) {
            EVENTS.removeFirst();
        }
        EVENTS.addLast(new Event(
                System.currentTimeMillis(),
                safeRequest,
                sanitize(entryId, 120),
                stage,
                outcome,
                Math.max(0L, durationMs),
                processName,
                Thread.currentThread().getName(),
                sanitize(detail, 240),
                error == null ? "" : error.getClass().getSimpleName()
        ));
    }

    public static synchronized String report() {
        StringBuilder result = new StringBuilder(2048);
        result.append("process=").append(processName)
                .append(" currentRequest=").append(currentRequestId)
                .append(" events=").append(EVENTS.size()).append('\n');
        for (Event event : EVENTS) {
            result.append(formatTimestamp(event.timestampMs)).append(' ')
                    .append(event.stage.name()).append(' ').append(event.outcome.name())
                    .append(" request=").append(event.requestId)
                    .append(" entry=").append(event.entryId)
                    .append(" durationMs=").append(event.durationMs)
                    .append(" process=").append(event.process)
                    .append(" thread=").append(event.thread);
            if (!event.errorType.isEmpty()) {
                result.append(" errorType=").append(event.errorType);
            }
            if (!event.detail.isEmpty()) {
                result.append(" detail=").append(event.detail);
            }
            result.append('\n');
        }
        return result.toString();
    }

    public static synchronized int eventCount() {
        return EVENTS.size();
    }

    public static synchronized void clearForTests() {
        EVENTS.clear();
        currentRequestId = null;
    }

    private static String sanitize(String value, int maxLength) {
        if (value == null) {
            return "";
        }
        String sanitized = value
                .replaceAll("(?i)https?://\\S+", "<redacted-uri>")
                .replaceAll("(?i)(cookie|token|authorization|music_u|password)\\s*[:=]\\s*\\S+",
                        "$1=<redacted>")
                .replaceAll("[\\r\\n\\t]+", " ")
                .trim();
        if (sanitized.length() > maxLength) {
            return sanitized.substring(0, maxLength) + "…";
        }
        return sanitized;
    }

    private static String formatTimestamp(long timestampMs) {
        return new SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss.SSSXXX", Locale.US)
                .format(new Date(timestampMs));
    }

    private static final class Event {
        final long timestampMs;
        final String requestId;
        final String entryId;
        final Stage stage;
        final Outcome outcome;
        final long durationMs;
        final String process;
        final String thread;
        final String detail;
        final String errorType;

        Event(long timestampMs, String requestId, String entryId, Stage stage, Outcome outcome,
              long durationMs, String process, String thread, String detail, String errorType) {
            this.timestampMs = timestampMs;
            this.requestId = requestId;
            this.entryId = entryId;
            this.stage = stage;
            this.outcome = outcome;
            this.durationMs = durationMs;
            this.process = process;
            this.thread = thread;
            this.detail = detail;
            this.errorType = errorType;
        }
    }
}
