# APK size audit (same-source rollback baseline and conservative R8 variant)
Measured packaged unsigned Release artifacts using the same version (15/beta.9), same
minSDK24 and toolchain. User's beta.8 signed APK was 2,831,367 bytes; compressed DEX
2,335,400, resources 210,467, native libraries 71,784 across four ABIs, assets 59,918.
The release APK is already small, so don't remove ABI coverage or third-party license
notices for marginal gains.

Beta.9 rollback baseline unsigned: 2,811,692 bytes, compressed DEX 2,333,124.
One experimental R8 rule only permits unreachable legacy HostUi/PlayerController members
to be removed while keeping names. Build succeeded; resulting unsigned APK 2,795,308
bytes, compressed DEX 2,316,423. Saved 16,384 bytes (0.58%), HostUi methods 208->66,
PlayerController 42->26, module classes removed 15. Manifest version/minSDK and
16KB alignment unchanged. DEX external-required method signatures for Xposed entry,
BridgeActivity.onCreate, HandoffService.onBind, QueueManifestProvider.openAssetFile,
AudioContentProvider.openFile/call, and three AIDL Stub.onTransact matched baseline.
Internal obfuscation synthetic signatures may change; not an externally observable ABI claim.
No runtime-host device test. Keep optimization experiment isolated, do not include the
rule automatically for a 0.58% gain until the integrated UI/core candidate is stable.
Do not remove fallback architectures, legitimate features, license notices, cache
protections, or existing ABI coverage to artificially shrink the package.
