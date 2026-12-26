# Paint the resolved page appearance, including the glass capture

A real BridgeApp snapshot with a saved dark override on the light Activity XML
theme showed white page canvas and dark-theme light text. The existing opaque
mini player card remained readable: the resolved dark palette was correct;
the page root was transparent.

BridgeTheme now fills the whole Compose viewport with the resolved
SaltUI background made opaque. Its background covers the inset areas around
the existing scaffold. The full page Box in BridgeScaffold also paints that
same resolved background *after* glassSource in modifier order, so the
backdrop recorder sees the actual light/dark page, not transparent pixels.
The status/navigation padding, sampled content, mini player, bottom/side
navigation, shared transitions and overlay structure otherwise remain unchanged.
No other palette token was changed.

BridgeApp reports only changes of the resolved appearance through an optional
callback. The actual BridgeActivity supplies the callback and updates its own
WindowInsetsControllerCompat status/navigation icon appearance. Preview and
test views use the no-op default unless deliberately testing dispatch. This
does not touch the Salt Player window or call enableEdgeToEdge again: AndroidX
Activity 1.12.2's API35 setup adds ProtectionLayout, so repeated setup can add
unwanted layers. API26–28 retain AndroidX's two existing default navigation
scrims (verified in the exact AAR) but choose the one matching the resolved
app theme; API24–25 cannot set dark navigation icons and retain the existing
dark scrim. API29+ retain existing system-managed contrast/edge setup.
Actual device system-bar appearance remains a physical-device validation item.

The independent Paparazzi screenshot test passes the full BridgeApp the saved
light/dark preference over a light Activity theme and reads the actual
BufferedImage. It requires the exact opaque theme background on >=40% of the
rendered canvas and >=60% of outside gutters, and verifies rendered dark
primary/light secondary glyph colors in the upper 75% of the body (not the
mini-player/bottom controls) have >=4.5:1 contrast against that background. A transparent black canvas, entirely black blank frame, or a
white window showing dark-theme glyphs cannot meet the requirements.
The existing report-producing preview snapshots are unchanged. A separate
Compose regression verifies the stored preference overrides opposite system
appearance and reaches the callback exactly once.

Tests are added but not run in the isolated patch worktree while the main
candidate build is managed elsewhere. No local PC, phone, music service,
host hook, signing or release operation is part of this fix.
