package local.salt.netease.audio;

import java.io.IOException;

public class HttpStatusException extends IOException {
    private final int statusCode;

    public HttpStatusException(int statusCode, String message) {
        super(message);
        this.statusCode = statusCode;
    }

    public int getStatusCode() {
        return statusCode;
    }

    public boolean isAuthorizationFailure() {
        return statusCode == 401 || statusCode == 403;
    }
}
