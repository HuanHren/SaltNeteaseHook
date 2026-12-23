package local.salt.netease.audio;

public final class RangeNotSatisfiableException extends HttpStatusException {
    private final long totalLength;

    public RangeNotSatisfiableException(long totalLength) {
        super(416, "HTTP range not satisfiable; total=" + totalLength);
        this.totalLength = totalLength;
    }

    public long getTotalLength() {
        return totalLength;
    }
}
