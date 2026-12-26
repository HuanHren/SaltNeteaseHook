package local.salt.netease.host;

import java.lang.ref.WeakReference;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.EnumSet;
import java.util.List;

/** Pure, main-thread state machine for the independently keyed experimental host row. */
final class SidebarInsertionGuard<T> {
    static final int SETTINGS_ICON = 0x7f080292;
    static final int SONG_ICON = 0x7f0802a8;
    static final int CHANGED_MASK = 196608;
    static final int DEFAULT_MASK = 24;
    private static final int[] PREFIX = {0x7f0802c1, 0x7f0802b9, 0x7f0802b5, SETTINGS_ICON};
    private final List<Mount<T>> mounts = new ArrayList<>();

    enum Result { NONE, INITIAL_INSERT, REPLAY, WAIT_INITIAL, MISMATCH }

    enum WaitReason {
        PARENT_REMEMBERED, SETTINGS_NOT_INSERTING, ACTIVITY_UNAVAILABLE, TITLE_MISMATCH, MOUNT_LIMIT
    }

    /** Observability only: never relaxes row(), and logs no identity, key, or title. */
    EnumSet<WaitReason> waitReasons(Scope<T> scope, boolean stillInserting,
                                    boolean activityUsable, boolean titleMatches) {
        EnumSet<WaitReason> reasons = EnumSet.noneOf(WaitReason.class);
        if (!scope.initiallyInserting) reasons.add(WaitReason.PARENT_REMEMBERED);
        if (!stillInserting) reasons.add(WaitReason.SETTINGS_NOT_INSERTING);
        if (!activityUsable) reasons.add(WaitReason.ACTIVITY_UNAVAILABLE);
        else if (!titleMatches) reasons.add(WaitReason.TITLE_MISMATCH);
        if (mounts.size() >= 32) reasons.add(WaitReason.MOUNT_LIMIT);
        return reasons;
    }

    static final class Scope<T> {
        final Scope<T> previous;
        final Object composer;
        final long parentKey;
        final boolean initiallyInserting;
        final boolean target;
        final Mount<T> existing;
        int position;
        boolean mismatch;
        boolean initialCommitted;
        T initialCallback;
        boolean activationGranted;

        Scope(Scope<T> previous, Object composer, long parentKey, boolean initiallyInserting,
              boolean target, Mount<T> existing) {
            this.previous = previous;
            this.composer = composer;
            this.parentKey = parentKey;
            this.initiallyInserting = initiallyInserting;
            this.target = target;
            this.existing = existing;
        }

        T replayCallback() { return existing == null ? null : existing.callback; }
        boolean mounted() { return initialCommitted || existing != null; }
        T mountedCallback() { return initialCommitted ? initialCallback : replayCallback(); }
    }

    private static final class Mount<T> {
        final WeakReference<Object> composer;
        final long parentKey;
        final T callback;

        Mount(Object composer, long parentKey, T callback) {
            this.composer = new WeakReference<>(composer);
            this.parentKey = parentKey;
            this.callback = callback;
        }
    }

    Scope<T> begin(Scope<T> previous, int selector, Object composer, long parentKey,
                   boolean inserting) {
        boolean target = selector == 1 && composer != null;
        Mount<T> mount = target ? find(composer, parentKey) : null;
        return new Scope<>(previous, composer, parentKey, inserting, target, mount);
    }

    private Mount<T> find(Object composer, long key) {
        Iterator<Mount<T>> iterator = mounts.iterator();
        Mount<T> result = null;
        while (iterator.hasNext()) {
            Mount<T> candidate = iterator.next();
            Object referent = candidate.composer.get();
            if (referent == null) iterator.remove();
            else if (referent == composer && candidate.parentKey == key) result = candidate;
        }
        return result;
    }

    Result row(Scope<T> scope, Object composer, long currentKey, int kind, int icon,
               int value, int changed, int defaults, boolean returnedNormally,
               boolean nodeExpected, boolean stillInserting, boolean canActivate) {
        if (scope == null || !scope.target) return Result.NONE;
        if (scope.mismatch) return Result.MISMATCH;
        // About itself is never rewritten. Its known icon variants and changed/default
        // masks certify that the native row sequence still concludes normally.
        if (scope.position == PREFIX.length && kind == 9) {
            boolean aboutExact = composer == scope.composer && currentKey == scope.parentKey
                    && returnedNormally && !nodeExpected && (icon == 0x7f080186 || icon == 0x7f0802e3)
                    && (value == 0 || value == 2) && changed == 0 && defaults == 8;
            if (aboutExact) { scope.position++; return Result.NONE; }
            scope.mismatch = true;
            return Result.MISMATCH;
        }
        if (scope.position >= PREFIX.length || composer != scope.composer
                || currentKey != scope.parentKey || !returnedNormally || nodeExpected
                || kind != 5 + scope.position || icon != PREFIX[scope.position] || value != 0
                || changed != CHANGED_MASK || defaults != DEFAULT_MASK) {
            scope.mismatch = true;
            return Result.MISMATCH;
        }
        if (++scope.position < PREFIX.length) return Result.NONE;
        if (scope.existing != null) return Result.REPLAY;
        // An old, remembered composition or a mid-tree insertion does not qualify.
        scope.activationGranted = scope.initiallyInserting && stillInserting
                && canActivate && mounts.size() < 32;
        return scope.activationGranted ? Result.INITIAL_INSERT : Result.WAIT_INITIAL;
    }

    boolean commitInitial(Scope<T> scope, T callback) {
        if (scope == null || !scope.target || scope.mismatch || scope.position != PREFIX.length
                || !scope.activationGranted || scope.existing != null || callback == null) return false;
        if (find(scope.composer, scope.parentKey) != null || mounts.size() >= 32) return false;
        mounts.add(new Mount<>(scope.composer, scope.parentKey, callback));
        scope.initialCommitted = true;
        scope.initialCallback = callback;
        return true;
    }

    boolean complete(Scope<T> scope, boolean normalReturn) {
        return scope != null && scope.target && !scope.mismatch && normalReturn
                && scope.position == PREFIX.length + 1;
    }
}
