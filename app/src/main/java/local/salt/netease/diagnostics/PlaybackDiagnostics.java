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
        AUDIO_RANGE_READ,
        AUDIO_GRANT_RENEWAL,
        HOST_OUTPUT_OBSERVED,
        ARTWORK_DELIVERY,
        OUTPUT_PROTECTION,
        FD_TRACE,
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
    private static long nextAlias;
    // At most two identifiers per retained event. Never include their original values in a report.
    private static final java.util.LinkedHashMap<String, String> ALIASES =
            new java.util.LinkedHashMap<>();

    private PlaybackDiagnostics() {
    }

    public static synchronized void configureProcess(String process) {
        processName = "local.salt.netease".equals(process) ? "module"
                : "com.salt.music".equals(process) ? "host" : "unknown";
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
                null, error);
    }

    public static synchronized void record(String requestId, String entryId, Stage stage,
                                           Outcome outcome, long durationMs, String detail,
                                           Throwable error) {
        if (stage == null || outcome == null) {
            return;
        }
        String safeRequest = alias("request", requestId);
        if (!safeRequest.isEmpty()) {
            currentRequestId = safeRequest;
        }
        if (EVENTS.size() == MAX_EVENTS) {
            EVENTS.removeFirst();
        }
        EVENTS.addLast(new Event(
                System.currentTimeMillis(),
                safeRequest,
                alias("entry", entryId),
                stage,
                outcome,
                Math.max(0L, durationMs),
                processName,
                "main".equals(Thread.currentThread().getName()) ? "main" : "other",
                safeDetail(stage, detail),
                error == null ? "" : safeError(error.getClass().getSimpleName())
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
        ALIASES.clear();
        nextAlias = 0;
    }

    private static String alias(String kind, String raw) {
        if (raw == null || raw.isEmpty() || raw.length() > 512) return "";
        String key = kind + ':' + raw;
        String value = ALIASES.get(key);
        if (value == null) {
            if (ALIASES.size() >= MAX_EVENTS * 2) {
                ALIASES.remove(ALIASES.keySet().iterator().next());
            }
            value = kind + "-" + (++nextAlias);
            ALIASES.put(key, value);
        }
        return value;
    }

    private static String safeError(String name) {
        switch (name) {
            case "IOException": case "InterruptedIOException": case "SocketTimeoutException":
            case "TimeoutException": case "CancellationException": case "SecurityException":
            case "IllegalStateException": case "IllegalArgumentException": case "HttpStatusException":
            case "RangeNotSatisfiableException": case "SourceChangedException":
            case "FileNotFoundException": case "NcmException": case "CacheManagementException":
            case "RejectedExecutionException": case "DeadObjectException": case "RemoteException":
                return name;
            default: return "OtherError";
        }
    }

    // Never redact free-form text heuristically: only copy fixed typed fields actually emitted
    // by each stage. Unknown values, identifiers, paths, headers and exception messages are dropped.
    private static String safeDetail(Stage stage, String detail) {
        if (detail == null || detail.length() > 1024) return "";
        // Provider uses a fixed sentence instead of key=value. Parse only the complete known
        // shape so no unknown text, exception name or embedded raw cause escapes.
        if (stage == Stage.AUDIO_RANGE_READ) {
            java.util.regex.Matcher provider = java.util.regex.Pattern.compile(
                    "Authorized audio (open|inspection) failed: ([A-Za-z]+)(?: HTTP ([1-5][0-9]{2}))?")
                    .matcher(detail);
            if (provider.matches()) {
                return "operation=" + provider.group(1) + " error=" + safeError(provider.group(2))
                        + (provider.group(3) == null ? "" : " http=" + provider.group(3));
            }
        }
        StringBuilder safe = new StringBuilder();
        for (String field : detail.split(" ")) {
            String allowed = "";
            switch (stage) {
                case PLAY_REQUEST_CREATED:
                    if (field.matches("(entries|start|queue)=[0-9]{1,9}")) allowed = field;
                    break;
                case AUDIO_RESOLVED:
                    if (field.matches("available=(true|false)")) allowed = field;
                    break;
                case AUDIO_SOURCE_READY:
                    if (field.matches("accepted=[0-9]{1,9}")) allowed = field;
                    break;
                case PROVIDER_READY:
                    if (field.matches("state=(opened|released)|mode=(proxy|legacy)|fd=fd-[0-9]{1,19}")) allowed = field;
                    break;
                case AUDIO_RANGE_READ:
                case AUDIO_GRANT_RENEWAL:
                    if (field.matches("budgetBytes=[0-9]{1,8}|estimatedMs=-?[0-9]{1,12}|limited=(true|false)")) allowed = field;
                    if (field.matches("processImportance=(-1|[0-9]{1,3})")) allowed = field;
                    if (field.matches("(offset|count|requested)=-?[0-9]{1,19}|http=[1-5][0-9]{2}|sameIdentity=(true|false)|retry|onRead|onGetSize|fd=fd-[0-9]{1,19}|phase=(begin|end|fail)")) allowed = field;
                    if (field.startsWith("error=")) allowed = "error=" + safeError(field.substring(6));
                    break;
                case FD_TRACE:
                    if (field.matches("step=(proxy_open|probe_query)|source=src-[a-f0-9]{24}|fd=fd-[0-9]{1,19}|monoMs=[0-9]{1,19}")) allowed = field;
                    break;
                case OUTPUT_PROTECTION:
                    if (field.equals("pause=requested")) allowed = field;
                    break;
                case ARTWORK_DELIVERY:
                    if (field.matches("artwork=(READY|MISSING_DETAIL|UNAPPROVED_URI|DETAIL_UNAVAILABLE|STALE|ACCESS_DENIED|HTTP_FAILURE|BAD_MIME|SOURCE_LIMIT|DECODE_FAILED|PAYLOAD_LIMIT|IO_FAILURE|WORKER_BUSY|WAIT_TIMEOUT|NO_ACTIVE_QUEUE|ENTRY_NOT_CURRENT|SESSION_OR_REQUEST_MISMATCH|CACHE_HIT|COOLDOWN|LATE_READY)")) allowed = field;
                    break;
                case HOST_VERSION_CHECKED:
                    if (field.matches("versionCode=[0-9]{1,12}|profile=13\\.(0|1)\\.0")) allowed = field;
                    break;
                case CAPABILITIES_CHECKED:
                    if (field.matches("(submission|startIndex|queueObserver|playbackObserver)=(true|false)")) allowed = field;
                    break;
                case CONTROLLER_READY:
                case CURRENT_SONG_CONFIRMED:
                case PLAYBACK_STARTED:
                case AUDIO_OUTPUT_ACTIVE:
                case HOST_OUTPUT_OBSERVED:
                    if (field.matches("processImportance=(-1|[0-9]{1,3})")) allowed = field;
                    if (field.matches("(ready|activeEntryMatches|controllerPlaying|outputActive|buffering|playheadAdvanced|systemMusicActive|musicMuted|queueMatches|playbackAvailable)=(true|false)|positionMs=-?[0-9]{1,19}|musicVolume=[0-9]{1,3}/[0-9]{1,3}|systemAudioObservation=unavailable")) allowed = field;
                    break;
                case QUEUE_DISPATCHED:
                    if (field.equals("invocation=returned")) allowed = field;
                    break;
                case QUEUE_CONFIRMED:
                    if (field.matches("queueSize=[0-9]{1,9}")) allowed = field;
                    break;
                case HOST_SONG_CREATED:
                    if (field.matches("(size|durationMs)=[0-9]{1,19}")) allowed = field;
                    break;
                default: break;
            }
            if (!allowed.isEmpty()) {
                if (safe.length() > 0) safe.append(' ');
                safe.append(allowed);
            }
        }
        return safe.toString();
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
