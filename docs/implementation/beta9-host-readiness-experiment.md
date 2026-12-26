# Host readiness: no eager MusicService binding
The beta.9 rollback removes the newer secondary BIND_IMPORTANT bridge binding entirely.
A separate, older HostServiceKeeper used to bind Salt's actual MusicService whenever the
main Activity was opened, even while the bridge was only browsing. Its actual readiness
request is already reachable from HostRecoveryController only when a user's requested queue
cannot dispatch because the verified native controller is not ready.

Experiment independently: no eager HostServiceKeeper.connect from MainActivity init;
re-arm only an instance that was actually requested, and retain explicit requestReadiness()
fallback, bounded reconnect, and real host observations. Do not add a background timer,
duplicate player, or automatic battery exemption. Do not release the host service under
active playback until its actual native started/service ownership semantics are verified.
The normal cross-process IPC binding to HandoffService remains necessary.
This is a startup/lifecycle simplification and NOT proof that the user's silence is fixed.
A genuine device must check unopened bridge -> first online queue, normal native local play,
pause/reopen/actual MusicService restart, background and lock screen, with one playback owner.
