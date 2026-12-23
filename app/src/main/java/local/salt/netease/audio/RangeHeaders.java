package local.salt.netease.audio;

import java.io.IOException;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

final class RangeHeaders {
    static final class ContentRange {
        final long start;
        final long end;
        final long total;
        final boolean unsatisfied;

        ContentRange(long start, long end, long total, boolean unsatisfied) {
            this.start = start;
            this.end = end;
            this.total = total;
            this.unsatisfied = unsatisfied;
        }

        long length() {
            return end - start + 1L;
        }
    }

    private static final Pattern SATISFIED = Pattern.compile(
            "bytes (0|[1-9][0-9]*)-(0|[1-9][0-9]*)/(0|[1-9][0-9]*)");
    private static final Pattern UNSATISFIED = Pattern.compile(
            "bytes \\*/(0|[1-9][0-9]*)");

    private RangeHeaders() {
    }

    static ContentRange requireSatisfied(HttpTransport.Response response, long requestedStart,
                                         long requestedEnd) throws IOException {
        String value = response.header("Content-Range");
        if (value == null) {
            throw new IOException("HTTP 206 is missing Content-Range");
        }
        Matcher matcher = SATISFIED.matcher(value);
        if (!matcher.matches()) {
            throw new IOException("Malformed Content-Range for HTTP 206");
        }
        long start = parseLong(matcher.group(1));
        long end = parseLong(matcher.group(2));
        long total = parseLong(matcher.group(3));
        if (start != requestedStart || end < start || end >= total
                || requestedEnd >= 0L && end > requestedEnd) {
            throw new IOException("Content-Range does not match the requested byte range");
        }
        if (total == 0L) {
            throw new IOException("HTTP 206 cannot describe an empty resource");
        }
        ContentRange range = new ContentRange(start, end, total, false);
        long declared = response.getContentLength();
        if (declared >= 0L && declared != range.length()) {
            throw new IOException("HTTP 206 Content-Length differs from Content-Range");
        }
        return range;
    }

    static ContentRange requireUnsatisfied(HttpTransport.Response response) throws IOException {
        String value = response.header("Content-Range");
        if (value == null) {
            throw new IOException("HTTP 416 is missing Content-Range");
        }
        Matcher matcher = UNSATISFIED.matcher(value);
        if (!matcher.matches()) {
            throw new IOException("Malformed Content-Range for HTTP 416");
        }
        return new ContentRange(-1L, -1L, parseLong(matcher.group(1)), true);
    }

    static String validator(HttpTransport.Response response) {
        String etag = trim(response.header("ETag"));
        String modified = trim(response.header("Last-Modified"));
        if (etag == null && modified == null) {
            return null;
        }
        return (etag == null ? "" : etag) + "\n" + (modified == null ? "" : modified);
    }

    private static String trim(String value) {
        if (value == null || value.trim().isEmpty()) {
            return null;
        }
        return value.trim();
    }

    private static long parseLong(String value) throws IOException {
        try {
            return Long.parseLong(value);
        } catch (NumberFormatException e) {
            throw new IOException("Content-Range integer overflow", e);
        }
    }
}
