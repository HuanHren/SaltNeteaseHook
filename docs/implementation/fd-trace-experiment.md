# FD correlation diagnosis (default off, 13.1.0 exact APK)

> 以下为 beta.14 的观察方案。beta.15 将精确 APK 的解码归属核对与日志开关分离。诊断日志默认关闭，仅由真实解码器与活动队列共同确认的仍存活代理可以预读。详见[测试版验收记录](../reviews/test24-device.md)。


This is an observer, not the read-ahead experiment, and does not call the read-ahead
scheduler. No new media reads, buffering, download, playback, seek, reset, descriptor
duplication or URI rewriting. The exact user-supplied APK SHA-256 and six public
method signatures/bytecode call boundaries must match.

## Static evidence

* Salt 13.1.0 `ml4.\u0588(Context,Uri,F,ce6,cl2) -> rk4` invokes
  ContentResolver.openFileDescriptor(uri, "r") @0x20. It passes the actual
  ParcelFileDescriptor to `ml4.\u079b(PFD,I)` @0x118/0x2bc; that method invokes
  native BASS_StreamCreateFile(PFD,...) @0xe and BASS_MusicLoad(PFD,...) @0xa8.
  Other branches use ge6/je6, or BASS-derived processing, before closing the original
  Java object @0xd4/0x2aa/0x2c6. A successful return is NOT proof the original FD
  lives for playback. Native code can retain another handle or duplicate.
* `ml4.\u0793(Context,Uri,Integer,F,J,J,String,ce6,cl2)V` invokes MediaPlayer
  setDataSource(Context, Uri) @0xf0 and prepareAsync @0x126; other paths invoke
  `ml4.\u0794` and its native open. A successful return is NOT proof that Android
  prepared, owns or is consuming a descriptor.
* `ml4.\u0860(J)V` calls MediaPlayer.seekTo; `ml4.\u0861(J)V` calls decoder
  je6 seek; `ml4.\u078c(hf2,Z,I,Z)Z` contains MediaPlayer reset/release. Hooks
  report entry into these boundaries with last known confirmed current source,
  **not** actual seek/reset execution, success, or specific FD closure.
* Direct callers of native open include gl4's coroutine, ml4's own native setup
  path, and ml4's uk4 reconstruction path. Different calls for one URI can be
  format/metadata inspection or actual audio decode; no static guarantee distinguishes
  them. Host ABI package name androidx.media3 does not mean the engine is exclusively
  Media3 (BASS and platform MediaPlayer are both present).

`PYTHONPATH=../toolchain/abi-python python tools/verify_salt_fd_trace_1310.py ../13.1.0-2026122401-official-arm64-v8a.apk`
verifies hash, six exact signatures and the above selected call evidence.

## Diagnostics and privacy

The module option is explicit, private and default false. The authorized host requests
a short-lived 32-byte random trace key over the existing UID-gated read-only provider
call with no arguments. It is not an audio grant or URI signing key; never persisted
or logged. Both processes HMAC the exact bridge content URI to 96-bit truncated
`src-<24 hex>` tags. No ID/path/URL/cookie/tokens are logged (including raw URI or
its actual signature). Foreign/malformed/non-content URIs rejected. Queue+entry
binding tags independently domain separated. Tags match *one URI group* only, not
a unique FD. Disabling clears module key; host must restart to forget its copy.
A module restart/expiry or disabled option makes config unavailable; restart both
processes after changing option; no key refresh within an ongoing trace.

Provider records `FD_TRACE step=proxy_open source=src-... fd=fd-... monoMs=...`
only after existing successful authorized proxy open; `probe_query` records explicit
provider query (other read probes may still be ordinary openFile calls). Existing
PROVIDER_READY/AUDIO_RANGE_READ records contain anonymous FD ID and callback read
offsets / release; they are linked to the new open record by module FD ID, not inferred
from a kernel descriptor number. No additional URI IO or fstat; existing read path
and per-read account checks unchanged. Module diagnostics ring remains bounded.
The experimental trace expires after 15 minutes or 512 events; no further alias emission.

Host logs LSPosed `SaltNetease FD_TRACE`: native_open/platform_open begin/return/throw,
native_stream nonzero/zero/throw in the *same nested native call scope*,
current_source/current_lost when confirmed queue/current/published identity matches or
is lost, independent queue-entry binding alias distinguishes duplicate songs.
platform_seek/native_seek/reset mark observation of last confirmed source only.
Each uses Android elapsedRealtime for rough cross-process comparison; different or
missing events are unknown, never a match. No account or media identifiers appear in logs.

## Manual acceptance (not completed)

1. In module standalone settings → 我的 → 连接与诊断 → 播放文件诊断（实验） enable,
   completely exit/restart both host and bridge. Leave prefetch and output protection off.
   Confirm LSPosed `status=INSTALLED`; unsupported APK/start errors fail closed.
2. On a device, use a legitimate user-authorized test source, preferably a nonprotected
   self-created fixture. No network source is fetched by this development experiment.
   Observe the initial open(s), repeated header/metadata reads, steady playback,
   pause/resume, a distant seek, next entry, and queue replacement. If possible use
   separate true-local and normally authorized bridge playback to compare.
3. Copy module playback diagnostics at each short stage before its ring overwrites;
   collect corresponding filtered LSPosed FD_TRACE lines. Do not send whole logs
   that may contain unrelated private information. Compare `source`, `binding`,
   `monoMs`, and matching module `fd` open/read/release.
4. Same alias and overlapping time only demonstrate co-occurrence; multiple simultaneous
   opens for one URI, native stream ownership, duplicated handles and system MediaPlayer
   internal provider reads remain unresolved. To enable read-ahead later, prove a unique
   mapping from actual decoder consumption to module descriptor, validated across
   seek/reopen/queue switch/account revocation/process suspension. Current data does
   not prove this and must not drive prefetch decisions.
5. Disable the option and restart both processes. Ensure no new FD_TRACE lines.
   No assertion of real-world performance, buffer seconds or background stability.

Pure JVM fixture tests validate alias equality/privacy/rejection, typed report sanitizer,
and confirmed-current invalidation. Preferences test additionally verifies default-off
and key rotation on Robolectric (root's Gradle run required). No true-device execution.
