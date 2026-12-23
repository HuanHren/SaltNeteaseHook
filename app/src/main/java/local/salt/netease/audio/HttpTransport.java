package local.salt.netease.audio;

import java.io.Closeable;
import java.io.IOException;
import java.io.InputStream;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;

/** Minimal synchronous transport abstraction so all Range rules run in local JVM tests. */
public interface HttpTransport {
    Response execute(Request request, CancellationToken token) throws IOException;

    final class Request {
        private final String url;
        private final Map<String, String> headers;
        private final long rangeStart;
        private final long rangeEnd;

        public Request(String url, Map<String, String> headers, long rangeStart, long rangeEnd) {
            if (url == null || rangeStart < -1L || rangeEnd < -1L
                    || rangeStart < 0L && rangeEnd >= 0L
                    || rangeStart >= 0L && rangeEnd >= 0L && rangeEnd < rangeStart) {
                throw new IllegalArgumentException("Invalid HTTP request range");
            }
            this.url = url;
            LinkedHashMap<String, String> copy = new LinkedHashMap<>();
            if (headers != null) {
                copy.putAll(headers);
            }
            this.headers = Collections.unmodifiableMap(copy);
            this.rangeStart = rangeStart;
            this.rangeEnd = rangeEnd;
        }

        public static Request range(AudioGrant grant, long start, long endInclusive) {
            if (start < 0L) {
                throw new IllegalArgumentException("Range start must be nonnegative");
            }
            return new Request(grant.getUrl(), grant.getHeaders(), start, endInclusive);
        }

        public String getUrl() {
            return url;
        }

        public Map<String, String> getHeaders() {
            return headers;
        }

        public long getRangeStart() {
            return rangeStart;
        }

        public long getRangeEnd() {
            return rangeEnd;
        }

        public String rangeHeader() {
            if (rangeStart < 0L) {
                return null;
            }
            return "bytes=" + rangeStart + "-" + (rangeEnd < 0L ? "" : rangeEnd);
        }
    }

    final class Response implements Closeable {
        private final int statusCode;
        private final Map<String, String> headers;
        private final long contentLength;
        private final InputStream body;
        private final Closeable connection;
        private boolean closed;

        public Response(int statusCode, Map<String, String> headers, long contentLength,
                        InputStream body) {
            this(statusCode, headers, contentLength, body, null);
        }

        public Response(int statusCode, Map<String, String> headers, long contentLength,
                        InputStream body, Closeable connection) {
            if (body == null) {
                throw new NullPointerException("body == null");
            }
            this.statusCode = statusCode;
            LinkedHashMap<String, String> copy = new LinkedHashMap<>();
            if (headers != null) {
                for (Map.Entry<String, String> entry : headers.entrySet()) {
                    if (entry.getKey() != null && entry.getValue() != null) {
                        copy.put(entry.getKey().toLowerCase(Locale.ROOT), entry.getValue());
                    }
                }
            }
            this.headers = Collections.unmodifiableMap(copy);
            this.contentLength = contentLength;
            this.body = body;
            this.connection = connection;
        }

        public int getStatusCode() {
            return statusCode;
        }

        public String header(String name) {
            return name == null ? null : headers.get(name.toLowerCase(Locale.ROOT));
        }

        public long getContentLength() {
            return contentLength;
        }

        public InputStream getBody() {
            return body;
        }

        @Override
        public void close() throws IOException {
            if (closed) {
                return;
            }
            closed = true;
            IOException failure = null;
            try {
                body.close();
            } catch (IOException e) {
                failure = e;
            }
            if (connection != null) {
                try {
                    connection.close();
                } catch (IOException e) {
                    if (failure == null) {
                        failure = e;
                    } else {
                        failure.addSuppressed(e);
                    }
                }
            }
            if (failure != null) {
                throw failure;
            }
        }
    }
}
