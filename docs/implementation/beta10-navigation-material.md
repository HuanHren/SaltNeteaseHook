# Beta.10 navigation geometry and rendering variants

User device images showed line icons shifted over their label text, making the floating bar unusable.
The prior bottom material used a third-party FloatingBottomBar over a separate fixed-width
selection layer (80dp per cell, 56dp height), while the intended gesture width and screen constraints
did not come from the row itself. The child now owns exactly one measured weighted row, independent
icon and text rows with retained font scaling, and a real dynamic selection lens placement.
This removes the previous mixed geometry; the device-specific prior render bug is not asserted
reproduced without the exact handset.

- Four equal measured slots; a 24dp line icon centered over a separately bounded 12sp label
  with 16sp line height. The longest (three-character) label wraps up to three lines when
  the cell width requires it. At narrow widths / large fonts the bar grows; mini-player position
  follows the same geometry. Scroll padding uses the measured mini-player height plus system
  navigation inset and clearance, while the content can still scroll behind the optical material.
- Position springs to the current tab; the selection lens stretches on drag with real layout
  bounds (not only a post-render translation). Drag commits once on release, cancelled drag
  restores the prior state, tap remains selectable, and reduced-motion mode uses snap/no stretch.
  The entire group stays inside the clipped pill; the layout is shared between materials.
- Independent `glass` flavor (API31+), `legacy` flavor (API24+, no Glasmio class references).
  Both build the same app identity with versionCode 16; no library overrideLibrary, new package,
  or replacement key. Glass uses published io.github.neoruaa.glasmio:glasmio-glass:0.1.7, excludes
  glasmio-icons; does not copy or call high-level Apple-symbol controls. Glasmio's Apache notices
  remain packaged, as verified in the previous isolated experiment. Final artifact still requires
  its own DEX and license inspection, especially R8 stripping of unreachable high-level icon references.
- Glass draws an actual layerBackdrop from the same live, opaque page source into a blurred
  bar and a separate selected lens with stronger refraction. lens() is a runtime-shader
  rendering effect only on API33+. On API31–32, real blur remains with no claim of optical refraction.
  Software/inspection mode, disabled glass, and landscape-wide rail use plain rendering.
  rememberNavigationMaterial refreshes hardware state on attachment/layout so an unattached
  view does not permanently select fallback.
- Compatibility mode is a plain opaque background;
  no unsupported GPU operation is attempted. It is not marketed as refraction.

## Verification task names

Run `./gradlew :app:testLegacyDebugUnitTest :app:testGlassDebugUnitTest :ncmapi:testDebugUnitTest`,
then `./gradlew :app:assembleLegacyRelease :app:assembleGlassRelease`. The unit test components
cover geometry at large font scaling, actual high-density narrow Compose layouts, separated/icon
center vs label center, selection, drag, cancellation, and API-specific renderer capability.
Existing full app snapshots should also be visually checked for dark/light contrast and overlay
geometry. Consult reports for both variants and check each APK's manifest minSdk, Xposed scope,
ABI coverage/16KB alignment, and the absence of restricted icon artifacts.

The shader can be verified only on a hardware-accelerated API33+ device using a real backdrop
pattern during scroll and navigation drag. Robolectric/layoutlib verifies placement and logic, not
actual GPU refraction, frame pacing, or physical touch feel. Do not assert those pass without
device evidence. The unsigned compatibility and modern products must remain clearly distinguished.
