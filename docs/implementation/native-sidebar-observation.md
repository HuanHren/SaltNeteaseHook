# Native sidebar discovery: observation only

This experiment does not add an item to the native sidebar. The existing floating entry
is unchanged. No host argument, return value, route, composer slot, account, or playback
state is modified.

Host reference: user-supplied official Salt Player 13.1.0 ARM64 APK, versionCode
2026122401, SHA-256 `c2353bb3ba39495aaa7061607b12a314a5885e73a715fccde1af60d059566a46`.
The static classes.dex evidence confirms:

- `w50.\u052f(Object,Object)Object` @0183 constructs `mc2(vb0,kb0,1)` and wraps it
  in a Compose lambda, key 0x551bafc7. Selector 0 constructs the separate library group.
- `mc2.\u0528(Object,Object,Object)Object` selector 1 branch @00ad–0267 renders
  settings (resource 0x7f1205c2, icon 0x7f080292) at @01ae and about
  (resource 0x7f120020, icon 0x7f080186 or seasonal 0x7f0802e3) at @025e.
  The parent skip branch @0262 may make neither call.
- `v23.\u052c(kb0,int,String,int,long,uc0,int,int)V` is a restartable row
  compositor. @000b opens restart group key 0x1e774719; its `lc2` restart
  callback can invoke the row outside the parent. Hook installation therefore
  never proves rendering or presence of a node in the displayed sidebar.
- `ct.\u0560` callback discriminator 8 opens settings; 9 opens about.
  Their existing callbacks are never invoked or replaced by the observer.

Runtime binding checks exact 13.1.0 host contract and public field/method/constructor
types before installing callbacks. Unsupported and failed bindings leave floating
navigation intact. Observations are scoped to the active main Activity and main thread,
same composer identity, exact parent selector and callback/icon, normal method return,
and settings followed by about. Nested scopes unwind even after a host exception.
A matched invocation can still skip native drawing; it is evidence of call order only.
Only a fixed anonymous result is logged once per Activity start; no argument values,
identities, titles, stack traces, URLs, credentials, or account information are logged.

Device-side verification (not done in cloud): inspect LSPosed logs after opening and
closing the native sidebar repeatedly, navigating settings and about normally, changing
theme, rotating, backgrounding/restoring, and restarting host. Expect
`SIDEBAR_OBSERVED state=INSTALLED_READ_ONLY`, `STARTED`, `MATCHED` on a qualifying
composition if observed, and `STOPPED`. `NOT_OBSERVED` may mean skipped composition;
`PARTIAL`, `MISMATCH`, `FAILED`, or `UNAVAILABLE` must not enable an injected entry.
Verify a non-13.1 host has no sidebar observer. The floating entry must remain usable
and settings/about navigation and playback must remain unchanged. No future insertion
should be enabled merely because this experiment matched.
