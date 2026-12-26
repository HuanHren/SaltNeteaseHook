# Current-descriptor sequential read-ahead (isolated experiment)

## What is known / what is not

The host's Salt 13.1.0 / 2026122401 paths observed in the supplied official APK are
`androidx.media3.ml4.\u0588(Context,Uri,F,ce6,cl2) rk4` (ContentResolver
openFileDescriptor(uri,"r")) and `ml4.\u0793(Context,Uri,Integer,F,J,J,String,ce6,cl2)V`
(MediaPlayer.setDataSource(Context,Uri)). These are leads, not evidence of a particular
decoder owning a returned descriptor for the whole playback lifecycle. MediaPlayer's
URI overload may open the provider internally. The URI is HMAC-authenticated, binds
account generation, song, quality and version, and is verified by the bridge runtime.
The provider also verifies host/module caller UID and rechecks account state before and
after each read. Multiple simultaneous provider opens for the same URI include probes,
seek/metadata extraction and real playback. A queue's confirmed current entry plus URI
does not identify **which descriptor** is the decoder. No signed URLs, cookies or music
are transmitted to the host by this experiment.

A regular host-owned FD containing all bytes could outlive bridge suspension, but would
also outlive per-read revocation, and obtaining the protected bytes is not an authorized
cloud test. No migration to host MediaDataSource/real FD is enabled. No second player or
fake foreground service. Device ownership/caller attribution, FD close/seek behavior and
authorization revocation must be observed and tested before production integration.

## Implemented, deliberately not wired

`CurrentDescriptorReadAhead` is a scheduler for a *proven current decoder descriptor*
with a revocable current-owner/account guard. It accepts only actual positive completed
reads, not arbitrary URI opens. Two adjacent reads trigger automatic read-ahead on a
dedicated single bounded worker. One task at a time; seek/discontinuity cancels old
speculation; owner revocation closes the scheduler; descriptor close must close scheduler.
The caller must signal ownership change/close immediately, not merely rely on polling.

`RangedAudioReader.prefetchFollowingBlocks` asks for at most four contiguous following
blocks (256 KiB each in production, up to 1 MiB ahead per call), skips cached blocks,
never leaps over gaps, requires prior consumption of the anchor block, known length and
strong matching validator. Uses the existing 16-block LRU capacity (4 MiB for this
reader; no independent music cache, no writes). Evicts only blocks strictly behind the
consumption anchor if room is needed. One range response per block, strict full 206,
same grant/version/length/validator; no grant renewal, retry, HTTP 200 full-download
fallback, or writes on speculative reads. Any failed non-cancelled speculative fetch
disables speculation for that descriptor; actual demand path retains existing strict
error/refresh logic. Check cancellation/current-owner again before publication.
Demand increments a priority count and cancels the speculative operation before acquiring
the shared reader lock. The worker cannot claim it when demand or another worker is active.
A cooperative transport promptly aborts speculative I/O; a stuck Android networking API
may still block cancellation, so this is not yet proof of real-device latency.

Only an explicit opted-in, verified lifecycle binding should instantiate the scheduler:
1. Pin exact host version/hash and real decoder constructor/open callback, confirm actual
   returned FD identity, then bind it to current entry, authenticated URI, queue ID/revision
   and account epoch. No metadata-probe inference or all-queue scanning.
2. Prove FD lifetime, close/dispose and seek/reopen on both Media3 and MediaPlayer paths;
   revoke ownership on queue/account change, logout, host pause/close and process death.
3. Use a bounded background worker; ensure production guard is cheap and does not do
   synchronous network/IPC while holding internal reader locks, and cancellation is real.
4. Report aggregate anonymous counts for buffered/demand reads and failures (never URLs,
   cookies, song identity or audio). Test status 403/429 and network loss, no false EOF.

## Synthetic offline acceptance

Unit tests exercise 64-byte blocks with deterministic fixture bytes, not actual music:
- Demand first 64 bytes, prefetch 4 blocks / 256 bytes, disable network; the next 256
  bytes are byte-identical and require zero new requests; beyond the window a real
  IOException, not synthetic silence/EOF.
- Scheduler emits zero requests on first read or a distant seek; automatically emits
  four following-block requests after contiguous current decoder consumption.
- Revocation during a speculative response discards that block.
- Explicitly not current or non-adjacent read produces no speculative network request.
- HTTP 403/429 and HTTP 200 each cause exactly one speculative request, never retry
  or full-file fallback.
- A simultaneous demand cancels in-flight cooperative speculation and reads real bytes.

This mitigates brief **network** interruption only for bytes already buffered and while
the bridge process remains runnable; it cannot make an Android-frozen bridge proxy
callback run, prevent all silent-output bugs, or establish an exact number of playable
seconds (codec bitrate, consumption direction and buffer occupancy vary). It does not
yet alter production playback. Real-device evidence is a hard blocker for activation.
