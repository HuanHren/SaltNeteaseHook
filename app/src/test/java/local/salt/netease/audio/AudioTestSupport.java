package local.salt.netease.audio;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

final class AudioTestSupport {
    private AudioTestSupport() {
    }

    static AudioGrant grant(String account, long song, long version) {
        return grant(account, song, version, 120);
    }

    static AudioGrant grant(String account, long song, long version, int expi) {
        AudioSourceInfo info = new AudioSourceInfo(AudioSourceInfo.Level.EXHIGH, "exhigh", "mp3",
                320_000L, false, 0L, 0L, expi, version);
        return new AudioGrant(account, song, info, "https://cdn.example/audio/" + song
                + "?version=" + version, Collections.emptyMap(), 1_000L);
    }

    static byte[] bytes(int length, int seed) {
        byte[] result = new byte[length];
        for (int i = 0; i < result.length; i++) {
            result[i] = (byte) (seed + i * 31);
        }
        return result;
    }

    static HttpTransport.Response response(int status, byte[] body, long declaredLength,
                                           String contentRange, String etag) {
        Map<String, String> headers = new LinkedHashMap<>();
        if (contentRange != null) {
            headers.put("Content-Range", contentRange);
        }
        if (etag != null) {
            headers.put("ETag", etag);
        }
        return new HttpTransport.Response(status, headers, declaredLength,
                new ByteArrayInputStream(body));
    }

    static HttpTransport.Response partial(byte[] all, HttpTransport.Request request) {
        return partial(all, request, "\"" + all.length + "\"");
    }

    static HttpTransport.Response partial(byte[] all, HttpTransport.Request request, String etag) {
        long start = request.getRangeStart();
        long requestedEnd = request.getRangeEnd();
        int from = (int) Math.min(start, all.length);
        int to = requestedEnd < 0L ? all.length
                : (int) Math.min(all.length, requestedEnd + 1L);
        if (from >= to) {
            return response(416, new byte[0], 0L, "bytes */" + all.length, etag);
        }
        byte[] body = new byte[to - from];
        System.arraycopy(all, from, body, 0, body.length);
        String range = "bytes " + from + "-" + (to - 1) + "/" + all.length;
        return response(206, body, body.length, range, etag);
    }

    static final class FakeTransport implements HttpTransport {
        interface Responder {
            Response respond(Request request, CancellationToken token) throws IOException;
        }

        private final Responder responder;
        private final List<Request> requests = Collections.synchronizedList(new ArrayList<>());

        FakeTransport(Responder responder) {
            this.responder = responder;
        }

        @Override
        public Response execute(Request request, CancellationToken token) throws IOException {
            requests.add(request);
            return responder.respond(request, token);
        }

        int requestCount() {
            return requests.size();
        }
    }

    static final class DisconnectStream extends InputStream {
        private final byte[] prefix;
        private int offset;
        private boolean closed;

        DisconnectStream(byte[] prefix) {
            this.prefix = prefix;
        }

        @Override
        public int read(byte[] buffer, int offset, int length) throws IOException {
            if (closed) {
                throw new IOException("Connection closed");
            }
            if (this.offset < prefix.length) {
                int count = Math.min(length, prefix.length - this.offset);
                System.arraycopy(prefix, this.offset, buffer, offset, count);
                this.offset += count;
                return count;
            }
            throw new IOException("Simulated peer disconnect");
        }

        @Override
        public int read() throws IOException {
            byte[] one = new byte[1];
            int read = read(one, 0, 1);
            return read == 1 ? one[0] & 0xff : -1;
        }

        @Override
        public void close() {
            closed = true;
        }
    }
}
