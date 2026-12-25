package local.salt.netease.handoff;

/**
 * Android owns a successful binding until explicit unbind. A temporary process
 * disconnect clears only the connected binder; terminal binding failure is
 * explicitly unbound and retried by the owner. Caller serializes callbacks.
 */
public final class ServiceBindingState<T> {
    private boolean bound;
    private T current;

    public boolean canBind() { return !bound; }

    public void markBound(boolean value) {
        bound = value;
        if (!value) current = null;
    }

    public T current() { return current; }

    /** Returns false for a delayed or duplicate callback. */
    public boolean connect(T binder) {
        if (!bound || binder == null || current == binder) return false;
        current = binder;
        return true;
    }

    /** Identity comparison is intentional: stale death never affects another binder. */
    public boolean disconnect(T expected) {
        if (expected == null || current != expected) return false;
        current = null;
        return true;
    }

    /** Release the framework binding exactly once. */
    public boolean takeBinding() {
        boolean wasBound = bound;
        bound = false;
        current = null;
        return wasBound;
    }
}
