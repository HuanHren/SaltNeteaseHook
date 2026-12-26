package local.salt.netease.host;

/** Deliberately not a try/finally: if a renderer fails after opening nested groups,
 * the current slot depth is unknown. Let the real composition fail, not blindly end
 * an unrelated group and continue. */
final class SidebarGroupEmitter {
    interface Call { void run() throws Throwable; }
    static void emit(Call startMovableGroup, Call row, Call endMovableGroup) throws Throwable {
        startMovableGroup.run();
        row.run();
        endMovableGroup.run();
    }
    private SidebarGroupEmitter() {}
}
