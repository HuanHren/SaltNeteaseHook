# Beta.9 independent light-render review (candidate r4)

Status: synthetic cloud render, not a hardware or real-account acceptance.
The screenshots were produced by the actual Compose/Paparazzi renderer;
no bitmap editing or injected fake window background was used. The application
activity manifest selects Theme.SaltNeteaseBridge (Light.NoActionBar). The
test now selects that existing theme, rather than Paparazzi's default dark
Theme.Material.NoActionBar.Fullscreen. This restores actual light window colors.

Evidence: r4 report run files `app/build/reports/paparazzi/debug/runs/202612250844*.js`
and `202612250845*.js`; all nine reported PNGs are 461x1000. Five critical
screens were visually checked, including the whole-app discovery screenshot:

| Screenshot | Report PNG basename | Independent observations |
|---|---|---|
| Discovery compact | d50e55b98fccd76dcf7f64aa345149754e1cbf63.png | Search and 4 shortcuts visible; three complete aligned recommendation cards; three compact song rows; genuine 1–3 chart preview and horizontal next card |
| Ranking detail | 4327c7581c77dc2537cb46f69b4581994363ebe2.png | Real fixture-tag tabs, recommended horizontal chart, vertically stacked main charts; a missing preview is explicitly labeled, not invented |
| Playlist square | 2bad2d80ef0202241a3f19d2b60f5cf4ab1677e1.png | Nine fixture playlists, three columns and three rows, no clipped columns or unnecessary gaps between rows |
| Radio compact | b7c7f42fdf976dd345f608c5be89ddf6cbd2104c.png | Roam/FM tabs, visible mode choices, explicit play and fetch buttons separately, actual fixture batch below |
| Complete discover screen | 34fc443c1f51583f46716f7141612f9bce87375a.png | Real BridgeApp, mini-player and existing floating navigation visible; fixture only returns two playlists, so no fabricated third; lower ranking section can scroll past the existing overlay |
| Search | 640f5dc1246b6d71bbc65de771caf0ec1fc0b8e6.png | Normalized result uses real search deduplication helper, populated mixed-resource page renders instead of key collision |

These are actual rendered screenshots, not golden comparison to the user's
recording or proof of hardware optical fidelity. No remote artwork was
requested for the synthetic fixture; blank artwork placeholders are expected.
The r3 independent Compose tests passed 5/5, including 320dp/large-font
controls, correct selection actions, 3-column fit, grid IDs, actual chart
positions/tags and explicit radio playback. r4 full test status belongs to
the integrated build report.

## Measured contrast

Color samples were obtained from the darkest actual glyph pixels in small
text crops and their dominant local background by sampling the r4 PNGs.
Contrast uses sRGB relative luminance (lighter + 0.05)/(darker + 0.05).
Antialiasing can further reduce individual pixel contrast; this is a
screen-sample diagnostic, not a claim of comprehensive WCAG conformance.

| Location | Foreground RGB | Background RGB | Ratio |
|---|---|---|---:|
| Main discovery heading | 30,23,21 | 250,250,250 | 16.93:1 |
| Blue refresh action | 4,112,230 | 250,250,250 | 4.51:1 |
| Recommendation track-count caption | 142,142,142 | 250,250,250 | 3.14:1 |
| Roam batch-count caption | 140,140,140 | 253,253,253 | 3.31:1 |
| Ranking no-preview caption | 142,142,142 | 253,253,253 | 3.22:1 |

The small secondary text does not reach the common 4.5:1 target, while
main headings and the measured blue action are clear. No layout or
interaction blocker was observed. This is inherited from the existing
SaltUI secondary-text palette; do not restart the current integrated release
build solely for this nonblocking polish.

## Minimal follow-up option, not applied

The exact dependency's public source confirms feasibility:
- [SaltUI 3.1.0 SaltColors](https://github.com/Moriafly/SaltUI/blob/3.1.0/ui2/src/commonMain/kotlin/com/moriafly/salt/ui/SaltColors.kt):
  defaultLight subText #8C8C8C, public copy(subText = ...), and separate
  SaltDynamicColors.light / dark.
- [SaltUI 3.1.0 SaltTheme](https://github.com/Moriafly/SaltUI/blob/3.1.0/ui2/src/commonMain/kotlin/com/moriafly/salt/ui/SaltTheme.kt):
  public dynamicColors parameter, config-based light/dark selection.

A follow-up can use a shared application theme adapter around BridgeApp
and all real previews, preserving existing colors and selecting an accessible
light secondary value:

```kotlin
val original = SaltDynamicColors.default()
val readable = original.copy(
    light = original.light.copy(subText = Color(0xFF6F6F6F))
)
SaltTheme(
    configs = SaltConfigs.default(isDarkTheme = effectiveDark),
    dynamicColors = readable,
) { /* existing app content */ }
```

The nested copy preserves the original highlight, primary text, surfaces,
popup, stroke, semantic colors and materials, and keeps the original dark
palette untouched. The candidate #6F6F6F predicts contrast 4.81:1 on #FAFAFA
and 4.94:1 on #FDFDFD. SaltUI 3.1.0 Android source also defines its
default light base as #F3F3F3, card tint as #80FFFFFF (composite over the base),
and popup as white. The same candidate achieves 4.53:1 against #F3F3F3;
a test should check the real base, composite card and popup, not just the
near-white rendered screenshots. Use the app's real palette as the base rather
than overwriting future dynamic/themed accent values. The token also colors
secondary icons in existing components, so if the requirement is **strictly
text only**, apply a small shared secondary-text color helper only to Text
calls in the discovery components and leave icon tint untouched. Both are
public-API options; the choice should depend on whether app-wide matching
secondary icons are desired. Preserve dark glass behavior; verify actual
light/dark screenshots, high-font modes and text on all relevant surfaces.
No code modification or new Gradle invocation was done for this proposal.
