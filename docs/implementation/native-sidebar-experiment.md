# Native sidebar entry — opt-in 13.1.0 experiment

This branch implements an actual host Compose row call in addition to the existing
read-only observer. It remains **disabled by default** until the user explicitly opts
in under My → Connection & diagnostics → Native sidebar research. The preference
is stored in the bridge's private settings. No new exported write interface exists:
the existing queue-manifest provider exposes a UID-gated read-only boolean call.
The option is read once per Salt process, not while a remembered composition exists.
Fully exit/restart Salt after enabling or disabling. If the test is not stable, open
the standalone bridge app, disable the option, and restart Salt; the floating
entry remains untouched regardless of the option.

## Exact input and verified host layout boundary

`tools/verify_salt_sidebar_1310.py`, run against the supplied official APK,
confirmed the exact SHA-256
`c2353bb3ba39495aaa7061607b12a314a5885e73a715fccde1af60d059566a46`,
package com.salt.music 13.1.0 build 2026122401, and the following:

- `mc2.\u0528(Object,Object,Object)`, selector 1, enters parent content through
  `uc0.\u079b(int,boolean)` @00ca and skips it entirely @0262–0267.
  Four original sibling calls `v23.\u052c(kb0,int,String,int,long,uc0,int,int)`
  occur @0104/@013d/@0174/@01ae with callback discriminators 5/6/7/8, icon
  IDs 0x7f0802c1/0x7f0802b9/0x7f0802b5/0x7f080292 and masks 196608/24.
  Settings loads 0x7f1205c2; about loads 0x7f120020. After settings returns,
  the parent immediately consumes about's own remembered seasonal state @01b1
  and eventually calls about @025e (callback discriminator 9, icon
  0x7f080186 or 0x7f0802e3, masks 0/8). The native `ct.invoke()` routes
  settings and about independently. None of their callbacks, arguments, or
  resources are replaced.
- The row opens its restart key 511133465 at @000b and closes the restart
  group @01dc, creating a standalone `lc2.\u052f(Object,Object)` restart callback
  which can later invoke the row independently. Never append from that
  standalone callback: the parent scope must be present.
- `uc0.\u07a2(int,Object)` calls the host's movable-group primitive
  `uc0.\u079f(object,key,null,0)`. The host itself uses this start at
  `sy5.\u0528` @0031 with an object key and closes it via
  `uc0.\u0781(false)` @0054. This experiment uses its own distinct
  key 0x4e434d42/string data key, not the row's native restart key.
- The native renderer's icon parameter is an Android drawable resource. The
  supplied APK has `drawable/ic_song` 0x7f0802a8; no proprietary resource is
  copied or repackaged. The new label is "网易云音乐"; tint is the host
  settings row's own packed color. The callback implements the actual host
  Function0 interface and returns its actual Unit singleton.

## Runtime boundaries

The installed APK bytes are hashed on a worker after reading the user's option;
only byte-exact SHA, version contract, strict reflection method and field types,
native icon resource name, and main-thread scope permit hooks. A different split,
ABI, or repackaged APK fails closed. No network operation or provider read runs
inside Compose.

At the selected parent call, insertion requires an entirely new composing
parent (`uc0.\u079f` true initially and at the settings row return), the same
composer and parent composite key (`uc0.\u07a0`), all four verified original
callback/icon/mask prefixes in order, a successful native settings row return
with no node outstanding (`uc0.\u0783` false), and the active Activity's
localized settings resource matching the actual row title. Settings returns
before the experiment opens its own keyed movable group; the native row call
runs within that group, and the group is closed before the untouched parent
continues into the native about state and row. No direct slot index/write code
or replacement of the parent composable is used.

A successful first insertion stores a bounded weak-identity composer/parent-key
record plus a stable weak-Activity callback. Every qualifying subsequent parent
body replay emits the same keyed group and callback, even if the parent is no
longer inserting or the Activity has temporarily stopped. Parent skip executes
no row calls, so it does not open the group again. Standalone row restart has
no parent scope and is not treated as a new insertion. If the first body predates
activation, or if it is not a fresh insertion composition, wait for a new
qualifying composition (e.g. restart host again, close/open sidebar, rotate).

The callback opens the same explicit BridgeActivity as the floating entry on
the main thread; stale/inactive Activity callbacks do nothing. The existing
native drawer state, settings/about navigation, player, and account are not
mutated. Opening it does not force a drawer closure.

If ABI/config/hash/gates are unavailable before mutation, log a clear reason
and leave the original entry fallback. If an already-mounted group cannot be
safely replayed, propagate a composition error instead of pretending it was
replayed. Once an attempted group operation might have modified slots and then
fails, propagate the original throwable with `param.setThrowable` (Xposed
otherwise catches hook exceptions); do not guess the outstanding group depth
or blindly end a group. Disable the experiment's further attempts for that
process and use the explicit preference/restart rollback. This is still
experimental because static matching cannot prove real Compose reconciliation.

## Acceptance and evidence

Verified in cloud: exact APK hash + semantic ABI verifier; pure Java guard and
reflection/emitter tests (including initial insertion, non-inserting replay,
skip/independent restart, native prefix mismatch, inactive/remembered startup,
about seasonal variants, and propagation on partial group failure). No Gradle
or real-device render is claimed by this branch's author.

On device:
1. Open standalone bridge → My → Connection & diagnostics → enable experiment
   and confirm risk; fully exit/restart Salt. The read-only observer remains on.
2. Inspect LSPosed logs for `SIDEBAR_NATIVE state=OPT_IN_INSTALLED`. If
   `WAIT_INITIAL_COMPOSITION`, the initial tree already existed; reopen/recreate
   sidebar. `ROW_CALL_INSERTED` is an actual compositor invocation, **not proof
   of visual presence**; `NATIVE_SEQUENCE_COMPLETE` means native about also
   returned. Verify the visible row between settings/about, no duplicates.
3. Tap settings and about normally; tap the new row and verify bridge opens;
   return, reopen, switch theme, rotate, background/foreground, navigate and
   restart repeatedly. Expect `ROW_CALL_REPLAYED` when the parent body recomposes.
   Repeat with playing and idle host. The floating entry must remain usable.
4. Test disabling in standalone bridge and restarting Salt; no injected row
   should appear. A differing APK hash must log APK_MISMATCH and never inject.
5. **Not a production acceptance** until real-device navigation, rendering,
   composition restart, and failure recovery pass. Default stays off.

### Diagnosing a missing row before relaxing any guard

On the beta.14 phone run the first inserting parent and both original rows
appeared about 72 ms after `PREPARE_STARTED`. They were observed **before**
installation. About 87 ms later the single provider call failed with
`CONFIG_UNAVAILABLE:IllegalArgumentException`. The first service bind also
failed and the next one succeeded. This establishes a missed body and an
unavailable setting, without establishing the value of the setting or an ABI
failure. The device's startup policy remains unchanged.

The expanded APK verifier checks the manifest Application and both exact
lifecycle methods. MainActivity.onCreate @0016 reaches the two superclass
implementations. The base virtual call @002d dispatches to MainActivity's
content method. Its @0034 helper reaches ComposeView.setContent at @0024 or
@0031. This is a call path, not a timestamp for the first actual composition.

The updated experiment starts a worker before com.salt.music.App.onCreate.
The worker reads the option, then checks the exact single APK when requested.
Only a null provider result or IllegalArgumentException schedules another
read, after 80, 250 and 750 ms at most. `CONFIG_RETRY` is logged once.
Permission denial, opt-out, APK mismatch and ABI failure are terminal.
No result is reported as `CONFIG_UNAVAILABLE:NO_RESULT`. An actual false
option is reported as `DISABLED`. A matching split base alone cannot qualify.

Before MainActivity.onCreate the read-only observer starts (`CREATING`) and
`BEFORE_ACTIVITY_CREATE` drains any verified, pending installation on the
main thread. The posted completion and the onStart fallback can also consume
that result, at most once, without blocking on the worker. A service-only
process never consumes the UI installation. Mutation still requires the
started Activity and every existing insertion guard. Late verification can
still miss the first body. No existing composition is rebuilt or retrofitted.
`ORIGINAL_SEQUENCE_ONLY` distinguishes a complete settings/about call pair
without an inserted group from `NATIVE_SEQUENCE_COMPLETE`.

The read-only observer reports fixed timing enums alongside
SIDEBAR_NATIVE without exposing a composer identity, composite key or title:
`PREPARE_STARTED`, `PARENT_OBSERVED_BEFORE_INSTALL_INSERTING`,
`NATIVE_ROWS_OBSERVED_BEFORE_INSTALL`, `OPT_IN_INSTALLED`, and corresponding
`AFTER_INSTALL`/ `REMEMBERED` observation states. BEFORE native rows proves
the native hook missed a call sequence; first observation AFTER and REMEMBERED
does not establish the time of first creation. `TARGET_PARENT_NO_ROWS` means
the verified parent returned without native row calls, consistent with skip.

When `WAIT_INITIAL_COMPOSITION` appears, the additional fixed reason(s) are:
`WAIT_PARENT_REMEMBERED`, `WAIT_SETTINGS_NOT_INSERTING`,
`WAIT_ACTIVITY_UNAVAILABLE`, `WAIT_TITLE_MISMATCH`, `WAIT_MOUNT_LIMIT`.
Several can apply together. Host Compose uses composition-local Resources for
the settings title, whereas the guard uses the active Activity resource; a
locale/configuration difference is a possible title failure, not evidence to
bypass the comparison. No insertion gate was relaxed. Older logs without
these enums cannot distinguish those reasons.
