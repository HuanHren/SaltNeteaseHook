package local.salt.netease.host;

/** Per-thread observation of native row calls, never a statement that a UI node was rendered. */
final class SidebarObservationMatcher {
    enum Result { MATCHED, NOT_OBSERVED, PARTIAL, MISMATCH, FAILED }

    static final class Scope {
        private final Scope previous;
        private final boolean target;
        private final Object composer;
        private int sequence;
        private boolean mismatch;

        private Scope(Scope previous, boolean target, Object composer) {
            this.previous = previous;
            this.target = target;
            this.composer = composer;
        }
    }

    private final ThreadLocal<Scope> active = new ThreadLocal<>();

    Scope begin(int selector, Object composer) {
        Scope previous = active.get();
        Scope scope = new Scope(previous, selector == 1, composer);
        if (scope.target && composer == null) scope.mismatch = true;
        active.set(scope);
        return scope;
    }

    Scope current() { return active.get(); }

    void row(Object composer, int callbackKind, int icon, boolean returnedNormally) {
        Scope scope = active.get();
        if (scope == null || !scope.target || (callbackKind != 8 && callbackKind != 9)) return;
        boolean expectedIcon = callbackKind == 8 ? icon == 0x7f080292
                : icon == 0x7f080186 || icon == 0x7f0802e3;
        if (composer != scope.composer || !returnedNormally || !expectedIcon) {
            scope.mismatch = true;
            return;
        }
        if (callbackKind == 8 && scope.sequence == 0) scope.sequence = 1;
        else if (callbackKind == 9 && scope.sequence == 1) scope.sequence = 2;
        else scope.mismatch = true;
    }

    Result end(Scope scope, boolean returnedNormally) {
        if (scope == null || active.get() != scope) {
            active.remove();
            return Result.MISMATCH;
        }
        if (scope.previous == null) active.remove(); else active.set(scope.previous);
        if (!scope.target) return null;
        if (!returnedNormally) return Result.FAILED;
        if (scope.mismatch) return Result.MISMATCH;
        if (scope.sequence == 2) return Result.MATCHED;
        return scope.sequence == 0 ? Result.NOT_OBSERVED : Result.PARTIAL;
    }

    void clear() { active.remove(); }
}
