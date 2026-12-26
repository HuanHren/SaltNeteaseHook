# Background playback under the default battery policy (research)

> 以下为早期研究记录。beta.15 的缓冲、租约、后台观测结果和限制已单独记录。详见[测试版验收记录](../reviews/test24-device.md)。

Baseline published beta.8, production tree 25d3fa08e14c5425ceb917772cb45a93c74ee1fd.
User reported background silence with transport stopped while player position kept advancing;
only changing the bridge (not Salt Player) to unrestricted resolved the observed behavior.
Beta.7's extra playback-scoped BIND_IMPORTANT binding did not solve it on the phone.

## Established code evidence
- HandoffController resolves a signed **content URI**, lazily. It does not submit ephemeral
  remote media URLs to the native queue. Salt's DIRECT/AudioTrack output engine selection
  is not the same as the unused AudioProviderRuntime.resolveDirect remote URL method.
- API 26+ AudioContentProvider always returns an openProxyFileDescriptor. Its read callbacks
  run inside the bridge process, on one shared SaltAudioProxy HandlerThread for all descriptors.
  AuthorizedProxyFileDescriptorCallback checks the exact account generation before/after each
  read. A blocked read from one descriptor can delay other callback work. Existing success
  logs sample every 10 seconds and record duration=0, no descriptor correlation, so the
  original logs cannot distinguish an outstanding read, frozen process, or host not requesting.
- The per-descriptor reader uses 256 KiB blocks, up to 16 blocks (4 MiB memory). This is not
  guaranteed forward buffering; cached chunks can correspond to distant seeks. With a cold
  range, HTTP 15s connect/30s read timeouts and one bounded transient retry can exceed decoder
  tolerance. HTTP 429 is not retried; source version/validator and authorization must stay pinned.
- Existing complete-file cache only materializes a full response path (API 24/25, HTTP 200);
  API 26+ still uses a callback even when file bytes are present. Clearing cache guarded by
  leases. A bare file FD could remove provider callbacks but cannot revoke bytes already
  delegated on logout/account change; do not switch API 26+ to bare file FD as a silent fix.

## Synthetic characterization (no actual media, no network)
BackgroundNetworkIsolationTest: two JUnit tests run against the built beta.8 Java classes.
1. Simulate network suspension after reading the first block. Cached read succeeds without
   transport; uncached read retries once then throws; it is not zero-filled or false EOF.
   Once transport resumes, a same-offset read returns the exact fixture bytes.
2. A validated complete cache can read/seek while transport is blocked, making zero new
   network requests **when the provider process is alive**. This does not simulate a frozen
   or killed provider and cannot prove real-device uninterrupted playback.
Both tests passed (2/2).

## Candidate approaches, in priority order
1. Instrument two boundaries before changing behavior: per-descriptor aliases; sampled
   read-start/end monotonic durations; exact byte counts and outcome categories; current
   request revision; process importance / lifecycle and user-visible playback state on each
   endpoint. Bounded logs, no URLs/headers/cookies/account IDs or audio. Compare default vs
   unrestricted on same track, engine/quality and network. Check if onset coincides with no
   callback start, start without completion, HTTP error, or continuing successful reads.
2. Investigate moving **only authorized streaming I/O** into Salt's existing real playback
   ownership/scheduler, not a duplicate player. This would remove dependence on a second
   process's background network for reads. Do not put signed URLs into persisted queue,
   preferences, logs, metadata or external interfaces. The host-side code would need an
   ephemeral per-entry grant and explicit in-memory authorization contract, revocation,
   validators, short expiry and refresh; bridge remains account authority. If bridge cannot
   authorize a later track or session renewal, fail safely; no access-control bypass. First
   validate if the verified host ABI can open the current source adapter without losing
   account/queue or metadata semantics, using synthetic local fixtures; do not blindly
   call resolveDirect or leak cookies/URL tokens to the host. Actual OEM policy still needs
   phone testing.
3. A small strictly playback-scoped read-ahead for already-authorized stream bytes could
   tolerate temporary short outages. Do not pre-download a library, create persistent
   music copies or request additional tracks. Keep guard, bounded memory, cancellation,
   sample exact bytes, seek and version pinning. It cannot fix indefinite suspension or
   frozen provider. Evaluate after the boundary diagnostics.
4. Android specifies a mediaPlayback foreground service for real media playback; Salt is
   currently the playback owner. Do not create a fake second player/media notification or
   declare an unrelated foreground-service type to keep the bridge alive. A user-visible
   genuine data transfer service has constraints including Android 15 dataSync 6h/24h
   limit and foreground start restrictions; no guarantee about Xiaomi restrictions.
   WorkManager, repeated alarms and wake locks are not a live streaming solution.

Official references:
- https://developer.android.com/reference/android/os/storage/StorageManager#openProxyFileDescriptor(int,android.os.ProxyFileDescriptorCallback,android.os.Handler)
- https://developer.android.com/training/monitoring-device-state/doze-standby
- https://developer.android.com/develop/background-work/services/fgs/service-types
- https://developer.android.com/develop/background-work/services/fgs/timeout
- https://source.android.com/docs/core/perf/cached-apps-freezer

## Required acceptance
Use synthetic bytes/local authorized fixture for tests only. Test mid-track app switching,
screen off, seek, track transition, re-open, logout/relogin and stale grant invalidation;
inject short/long network loss and rate-limit/authorization failures; verify no silent
fake EOF, no unauthorized access, one active playback owner, no stale callbacks or
hidden always-on work. Actual default-battery playback requires user device validation.

## Integrated experimental checkpoint
Research branch adds proxy callback entry/exit aliases and monotonic read duration, current
authorized artwork prewarming shared with the existing fetch flight, and a read-only Compose
sidebar observation for the verified 13.1.0 ABI. The sidebar experiment deliberately does not
insert UI, modify slots, or remove the floating entry. Artwork prewarming does not trigger a
native re-decode after the host already displayed a placeholder. None of these is a release.

Integrated cloud :app:assembleDebug succeeded. App 246/251 passed, ncmapi 85/85 passed,
total 331/336. The five prior PreviewPaparazziTest failures remain. New synthetic network
isolation 2/2, proxy evidence 3/3, sidebar matcher 6/6, artwork entry suite 6/6 passed.
No real music, real account, phone or native menu insertion was tested.

## Diagnostic refinement for next device comparison
The host's copied diagnostic report previously filtered its actual strings
`matches=`, `playing=`, and `output=` out of HOST_OUTPUT_OBSERVED because
the sanitized allowlist expected different labels. The candidate now records
typed queueMatches/controllerPlaying/outputActive/playbackAvailable fields in
the report, with unchanged observed values. Sampled descriptor begin/end/fail
and existing rate-limited host output observations also capture a best-effort
numeric ActivityManager.getMyMemoryState importance; -1 means unavailable.
There is no new poll, keepalive or privilege change. This is instantaneous
Android process importance, not proof of a freeze or network cutoff.
Synthetic unit tests verify allowlisting, omission of malformed fields and
sampling without extra queries for fast unsampled reads.
