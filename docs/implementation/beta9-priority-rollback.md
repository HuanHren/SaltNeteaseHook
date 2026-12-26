# Beta.9 priority-binding rollback
User reports beta.8 still sometimes goes silent even with the bridge set to unrestricted.
Revert ONLY beta.7's experimental secondary BIND_IMPORTANT connection (416f195).
The ordinary BIND_AUTO_CREATE connection, host registration, Binder reconnect, LSPosed host scope,
native playback queue, ContentProvider, playback state callbacks, and beta.8 cache/UI/diagnostic
changes remain. This isolates one variable. No need to uninstall, change account, or alter
system app permissions. User's device playback must be rechecked; do not claim a fix.
The separate research branch contains additional unshipped experiments and is intentionally
not part of this rollback build.
