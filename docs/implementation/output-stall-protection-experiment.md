# Output-stall protection — independent opt-in, not a keepalive claim

The user confirmed that MIUI unrestricted battery policy alone is insufficient,
and wants behavior like a real player: wait/pause on network interruption instead
of falsely advancing. Android's reference Media3 architecture runs the real
player and MediaSession inside a mediaPlayback foreground service; a true
BUFFERING state is distinct from playing. See
https://developer.android.com/media/media3/session/background-playback and
https://developer.android.com/media/media3/exoplayer/listening-to-player-events.

Our module has a different ownership boundary: Salt Player is the sole decoder
and actual playback service, the bridge owns authentication and cross-process
data-provision callbacks. No background service, permission, wake lock or
permanent binding was added. No copyrighted audio is fetched in tests.

## Implemented opt-in safety guard

- Explicit default-off setting in the module's Connection/diagnostics page.
  Restart the host to reload once via a caller-checked provider method that
  accepts no parameters. The known 13.1 contract only. Worker, not host main
  thread. Missing permission, unavailable service or wrong host: disabled.
- Host must still have the exact submitted queue, active and published song,
  confirmed output for this specific entry, and reported controllerPlaying=true,
  outputActive=false, buffering=false for at least 4 continuous seconds.
- At least 3 samples and at least 1500 ms advancing position are necessary.
  Changed track/queue, invalid observation, pause, seek/discontinuity, restart
  or normal buffering break evidence. Native reported buffering is untouched.
- Try the existing native pause method once per qualifying episode; wait for
  actual paused observation before showing PAUSED. Never auto-resume or skip a
  track. The output flag is not proof of audible PCM or network failure.
- Probe remains finite and request-scoped, six 750-ms observations only if
  opted in; otherwise existing three read-only probes remain.

## Next architecture research; not implemented

Move ephemeral, authorized current-track source I/O into Salt's real playback
ownership rather than attempting to keep the whole UI bridge alive. The
existing signed content-URI path is safe and generation-bound, but its provider
callbacks can be suspended with the bridge process. A host-side reader must
prove the exact media data-source ABI and keep credentials/signed source
addresses ephemeral, account/revision-bound, and absent from persistent queues,
metadata and logs. Never use unauthorized direct stream URLs, fake media
playback notifications or a second player to retain priority. A bounded
playback-only read-ahead may bridge short outages while the reader process is
alive, but cannot promise uninterrupted network. Device A/B tests and
actual output/transport evidence are required before switching the architecture.
