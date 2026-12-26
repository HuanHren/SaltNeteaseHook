# Beta.6 cover reliability

Beta.5 real-device feedback: some tracks display artwork in Salt, others retain the music-note placeholder. The subsequent user screenshots showed correctly displayed native lyrics on two tracks with the gray music-note cover placeholder; therefore at least those lyric handoffs succeeded, while artwork delivery independently failed. Neither screenshot identifies the exact artwork failure; no song/cover was looked up externally. The code had three independent failure paths:
- The handoff sent the queue row's original cover URL only. Some sparse search/recommendation rows lack a picture field; the row mapper cannot reconstruct it from a numeric album/picture ID.
- The module decoded and compressed an image once; >192 KiB JPEG results were simply rejected although a reduced-quality/smaller raster could fit Binder.
- A concurrent same-current-track artwork request returned null while loading. That permits the native caller to fall back to a placeholder even though the first request is about to finish.

Changes:
- Only missing/invalid queue artwork triggers a single exact-song detail metadata request with the bound session/account generation; anonymous requests do not use cookies from a later account. No alternate URLs after CDN denial/failure, no bypass or guesses from titles/album IDs.
- Image source remains bounded (8 MiB, dimensions <=8192, downsample to <=768 edge, short connect/read/deadline) and the IPC payload remains <=192 KiB. Adaptive quality and smaller raster are tried deterministically before failing. HTTPS approved NetEase image hosts only, MIME validated, no redirects, no credential forwarding or URI/media logging.
- Concurrent identical requests share a bounded future; queue replacement, next track, logout and invalidation drop the future/results. Every result must still match the original account, request, queue, entry, full content URI and revision. Module artwork network/decode runs on a separate 2-worker executor with one queued task at most, and all provider reads wait at most 2.2 seconds (including setup). Native background decoder uses a separate two-thread/no-queue Binder caller and waits at most 2.4 seconds; this bounds its synchronous waiting even if a Binder worker stalls. Completion, cancellation or worker rejection resolves the future; unchanged current-entry results may warm the cache after a caller times out. Sparse detail timeout is 1.5s, image connection/read 1.5s each with a four-second read/encode deadline. A platform DNS/Binder call may not honor cancellation, but both worker counts and native/module caller waits stay bounded. No change to audio cache/download, no second player.
- Stage-only diagnostics distinguish sparse/invalid detail, authorization/HTTP rejection, MIME/source/decode/payload limits, stale result and successful payload. The host logs only rate-limited outcome tags such as `binding_not_current`, `main_thread_skipped`, `provider_no_payload`, `bitmap_supplied`, never raw identity, URLs, auth or image content.

Offline fixtures: exact-session song detail route, sparse fallback/no second source on access denial, stale queue revocation, adaptive synthetic encoded-size policy, bounded image encode and the same module provider-read entry point with synthetic artwork transport (one fetch, both identical reads, old queue/logout rejected). No real artwork URLs accessed by tests.

Remaining real-device verification: actual original files may exceed all limits or have no service artwork; remote redirects/outage remain safe fallback. Host object replacement or a native decoder invocation outside the verified current-object/background contract can still skip the bridge, now distinguishable by reason-only logs; do not infer the cause without actual log evidence. Test one track that showed a cover, one that did not, next/previous, switching quickly, logout, local non-bridge music and [provider/host] outcome pairs. Cloud fixtures cannot assert native Salt actually rendered pixels. For the two screenshot tracks, compare only reason tags in module `SaltNeteaseMetadata` and host `SaltNeteaseHook` logs; `READY` plus `bitmap_supplied` indicates payload supplied, not a verified rendered pixel. `binding_not_current`, `main_thread_skipped`, `ipc_timeout` or `WAIT_TIMEOUT` distinguish missed eligibility/timing from CDN/size/decode failure. Verify native playback remains responsive when a cover load times out.

## Beta.8 diagnostic follow-up

The module's copyable report now distinguishes `NO_ACTIVE_QUEUE`, `ENTRY_NOT_CURRENT`
(an exact otherwise-authorized entry is not the module-confirmed current track),
`SESSION_OR_REQUEST_MISMATCH`, `COOLDOWN`, `CACHE_HIT`, and `LATE_READY` (successful
current-entry bytes committed after the original 2200 ms wait). No original song
ID, request URI, cookies, or raw exception is included. The existing authorization
and network access policy are unchanged. The late result does **not** confirm
native rendering or schedule a native refresh without a verified ABI.

To distinguish switch timing from missing artwork, reproduce the same authorized
track as the first selected track, then after transitioning from another track;
if the placeholder remains, wait and re-open the native player. Copy the module
diagnostic report and the LSPosed artwork outcome lines separately. Compare
`ENTRY_NOT_CURRENT` or `WAIT_TIMEOUT` / `LATE_READY` / `CACHE_HIT` with the host's
`provider_no_payload` or `bitmap_supplied`. Offline fixtures simulate these
ordering cases; actual timing and display still require device evidence.

## Current-entry prewarm experiment

For the exact known 13.1 host artwork ABI, module queue submission asynchronously
starts one flight for the already authorized initial entry, and an observed
current-entry transition starts one for that entry. The same single-flight and
memory cache are used by the host's native metadata reads; no additional queue
items are prefetched. Old/unknown native metadata ABI versions retain their
previous on-demand behavior. Package-version inspection failures disable only
the optimization, not playback.

Switching, clearing, or logging out completes the old waiters with no payload,
cancels its FutureTask and removes queued work. A blocking network operation
which cannot interrupt promptly remains subject to the existing connection/read
limits and cannot populate the new current-entry cache. The existing 1500 ms
detail wait, 2200 ms provider wait, 8 MiB source / 192 KiB payload ceilings and
failure cooldown are unchanged. No new retry or alternate media source is
introduced. This can fetch the initially authorized cover before its first
native read (including cases where a native decoder never requests it); at most
one current-entry flight is created, not a prefetch of the entire queue.

DEX evidence: SongPicture.<clinit> at 0x11d852c–0x11d8578 establishes its
one-thread dispatcher. lx3.invokeSuspend at 0xd56d0e uses decodeSongCover,
then returns decoded artwork or obtains getDefaultCoverBitmap and invokes its
specific ac0 callback with a Boolean success flag. Another caller at
0x10b3dbc–0x10b3dd2 writes its returned bitmap to its own UI state. Calling
the decoder alone does not refresh that completed consumer. No verified
public/native refresh ABI is assumed; the optimization can improve first
successful delivery but cannot claim a late placeholder automatically changes.

Synthetic provider fixtures added for stage/advance without a native read,
shared read/cache hit without duplicate fetch, no next-track prefetch, and
interrupted or non-interruptible old transport that cannot commit after
switch/logout. They use only synthetic URLs and bytes.
