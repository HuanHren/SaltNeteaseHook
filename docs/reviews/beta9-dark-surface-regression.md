# Beta.9 r5b saved-dark regression and experimental glass review

## Reproduction (real Compose render)
The r5b Paparazzi test `discoverPhoneDarkSetting` uses the production
BridgeApp under the actual Light.NoActionBar window theme, with a synthetic
repository whose saved darkTheme is true while the system/default parameter
is false. It does not paint any test-only background.

The generated screenshot
`e0ff4e79e6f6be291229998e2886d4845cfc2241.png` (461×1000) reproduces a genuine
production visual defect: a light page background with the dark-theme
light foreground. Pixel sampling found 371,055 of 461,000 pixels (80.5%)
exactly RGB250/250/250. The page heading's RGB235/238/241 on that surface
gives only 1.12:1 contrast; secondary album/count text is around 1.15:1.
The independently painted dark mini-player has RGB24/24/24 background and
RGB235/238/241 title, contrast 15.25:1. This proves the dark palette is
honored but the transparent page exposes the actual light window.

The same r5b light screenshot
`eafb7a4b7613606b9b48adde6d9f7a1f76eb98e9.png` has the caption contrast
improvement (track count 4.68:1; song subtitle 4.94:1; normal page heading
16.93:1). Keep the light secondary-color correction.

## Root and verification requirements
BridgeApp selects effectiveDark from saved MineViewModel setting; SaltTheme
only supplies tokens, and BridgeScaffold's root and page glass capture
container do not currently paint the selected background. BridgeActivity
uses a Light.NoActionBar theme with transparent system bars and initially
calls enableEdgeToEdge.

Minimal production fix: draw the selected SaltTheme background over the
full Compose root, including system inset areas; record it within the page
glass source as well so blur samples the actual page theme. Use
WindowInsetsControllerCompat and the same effectiveDark for status/navigation
icon appearance, respecting supported API levels and safely handling previews
that have no Activity window. Do not replace host UI, playback or account
logic. Preserve transparent edge-to-edge behavior and existing light shape /
surface semantics as far as the actual theme permits.

Re-run the real saved-dark screenshot in the same window theme. A regression
assertion must examine actual rendered pixels (e.g. most upper-page pixels
have dark luminance, selected gutter pixels are dark) instead of only
checking SaltTheme.colors.background. Also check light screenshots, dark
text/mini-player/navigation contrast, and the existing tap-and-drag tests.
Hardware and system-bar actual rendering still require device acceptance;
a host screenshot does not certify the latter.

## Independent experimental Glasmio Release review
Separately from the production API24 branch, the API31 experimental unsigned
APK has SHA-256
324377306dd2fa6dc0a6ddef02abb5a423dabaca2cb15d031ff2cfc2c2c6d2fd,
6,740,779 bytes, 147 ZIP entries. Independent parsing of its single classes.dex
found zero forbidden icon/UI type references, definitions or method-owner
references and zero raw SfSymbolKt/getLocalSfToolbarSymbols strings.
The earlier unshrunk Debug artifact retained a missing high-level SfSymbol
method reference; the Release shrink removed it. R8 mapping retains actual
low-level renderer code.

No forbidden Apple asset path names or exact hashes of the four documented
Apple listening/adaptive raster assets were found; original core and glass
Apache notices are retained. aapt2 reports minSdk31, targetSdk35,
versionName 1.0.0-beta.9-glasmio-experimental; all four ABI-specific
libglasmio_liquid_menu_sdf.so files are present. zipalign -c -P 16 -v 4
verifies successfully. apksigner correctly fails for an unsigned artifact
(Missing META-INF/MANIFEST.MF). These checks do not authorize signing,
publishing, installing or substituting the experimental APK for production,
and no hardware GPU parity has been demonstrated.
