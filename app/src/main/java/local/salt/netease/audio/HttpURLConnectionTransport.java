package local.salt.netease.audio;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.MalformedURLException;
import java.net.URL;
import java.util.List;
import java.util.Map;

/** Direct remote HTTPS transport. This class never opens a listening/local HTTP socket. */
public final class HttpURLConnectionTransport implements HttpTransport {
    private final int connectTimeoutMs;
    private final int readTimeoutMs;

    public HttpURLConnectionTransport(int connectTimeoutMs, int readTimeoutMs) {
        if (connectTimeoutMs <= 0 || readTimeoutMs <= 0) {
            throw new IllegalArgumentException("Timeouts must be positive");
        }
        this.connectTimeoutMs = connectTimeoutMs;
        this.readTimeoutMs = readTimeoutMs;
    }

    @Override
    public Response execute(Request request, CancellationToken token) throws IOException {
        token.throwIfCancelled();
        final HttpURLConnection connection;
        try {
            URL url = new URL(request.getUrl());
            if (!"http".equalsIgnoreCase(url.getProtocol())
                    && !https(url)) {
                throw new IOException("Only HTTP(S) audio URLs are supported");
            }
            connection = (HttpURLConnection) url.openConnection();
        } catch (MalformedURLException e) {
            throw new IOException("Invalid audio URL", e);
        }
        CancellationToken.Registration registration = token.onCancel(connection::disconnect);
        boolean handedOff = false;
        try {
            connection.setConnectTimeout(connectTimeoutMs);
            connection.setReadTimeout(readTimeoutMs);
            connection.setUseCaches(false);
            connection.setInstanceFollowRedirects(true);
            connection.setRequestMethod("GET");
            connection.setRequestProperty("Accept-Encoding", "identity");
            for (Map.Entry<String, String> header : request.getHeaders().entrySet()) {
                if (!"Range".equalsIgnoreCase(header.getKey())
                        && !"Accept-Encoding".equalsIgnoreCase(header.getKey())) {
                    connection.setRequestProperty(header.getKey(), header.getValue());
                }
            }
            String range = request.rangeHeader();
            if (range != null) {
                connection.setRequestProperty("Range", range);
            }
            int status = connection.getResponseCode();
            InputStream stream = status >= 400 ? connection.getErrorStream()
                    : connection.getInputStream();
            if (stream == null) {
                stream = new ByteArrayInputStream(new byte[0]);
            }
            Response response = new Response(status, flatten(connection.getHeaderFields()),
                    connection.getContentLengthLong(), stream, () -> {
                registration.close();
                connection.disconnect();
            });
            handedOff = true;
            return response;
        } catch (IOException error) {
            if (token.isCancelled()) {
                token.throwIfCancelled();
            }
            throw error;
        } finally {
            if (!handedOff) {
                registration.close();
                connection.disconnect();
            }
        }
    }

    private static boolean https(URL url) {
        return "https".equalsIgnoreCase(url.getProtocol());
    }

    private static Map<String, String> flatten(Map<String, List<String>> fields) {
        java.util.LinkedHashMap<String, String> result = new java.util.LinkedHashMap<>();
        if (fields != null) {
            for (Map.Entry<String, List<String>> field : fields.entrySet()) {
                if (field.getKey() != null && field.getValue() != null
                        && !field.getValue().isEmpty()) {
                    result.put(field.getKey(), field.getValue().get(0));
                }
            }
        }
        return result;
    }
}
