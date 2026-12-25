# Beta.7 background playback priority and cache reporting
Real beta.6 feedback: only the bridge needed HyperOS battery "unrestricted" for the background silence to stop.
Test hypothesis: the native player is the real media playback owner; a second priority-only binding
(`BIND_AUTO_CREATE | BIND_IMPORTANT`) from its process to the existing bridge service may improve the
bridge's ordinary OS scheduling when a verified, current authorized bridge entry is actually playing
or buffering. There is no second playback engine, notification, new always-on service, wake lock,
automatic restart or exemption from system battery policy. Pause, stop, failure, replacement and
owner disconnection release the lease. Duplicate receipts and stale owners are ignored. Failure of
the priority-only bind does not change queue control and does not retry in a loop.
OEM policy can still restrict background tasks; Android semantics alone do not establish a fix.
Test on the same Xiaomi with default optimization enabled, foreground and Home/app-switch/lock-screen
conditions unchanged from beta.6. Host logs "Active playback priority" and module diagnostics
distinguish binding life and audio reads. Stop if user explicitly stops playback; never alter battery settings.
System package cache accounting, authorized audio disk files and Coil image disk entries are
presented separately. The latter uses the existing Coil 3 singleton DiskCache size/clear APIs,
and does not delete an active cache directory recursively. Open image snapshots are evicted
when released; the reported entry sizes exclude cache bookkeeping. In-memory audio read buffers
are not on-disk cache. Unknown statistics stay unknown; clearing audio or covers requires
separate confirmation and neither operation clears app data.
