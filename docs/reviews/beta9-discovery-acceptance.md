# Beta.9 discovery UI independent release acceptance

Baseline c148a19 has a searchable discovery overview and separate routes but a
fixed 148 dp playlist tile leads to only two complete cards on a 360 dp phone;
ranking detail and playlist square use horizontal rails, and a loaded FM
list precedes roaming controls. Existing new-music preview logic bounds and
deduplicates three groups of three.

## Release checks (fixture data, never real music/account requests)

* 360×800 dp: four visible shortcuts with click semantics and unchanged route
  callbacks, 48 dp minimum controls, and three complete recommendation cards;
  card click hands real playlist ID to existing navigation.
* 320×640 / 430×932 and 720dp width, landscape, 1.3–1.5 font scale, dark/light:
  no clipped action, overlapping tiles, cut text without affordance, or
  unreachable last list entry; horizontal rail must not steal vertical scroll.
* New songs/albums: groups of up to three actual distinct records, correct
  route and more-menu index, swipe groups, preserve empty/error/loading state.
* Ranking: preserve actual response positions, display no fabricated chart,
  category, or title; missing preview gets explicit unavailable state, not an
  invented top 3. Real playlist ID only for chart detail.
* Playlist square: vertical 3-column grid, aligned partial final row, scroll
  to last item/load-more/retry without hiding behind bottom navigation, dedupe.
* Radio: visible mode switch/roaming actions in first screen with loaded FM
  fixture; selection state and authorization/error info preserved. Fetching
  and playing remain separate, no automatic host queue changes. FM trash
  remains explicitly confirmed and restricted to current matched host receipt.
* Navigation/back and now-playing tap/drag remain operational, including
  reduced motion, glass off, API24 fallback; no direct protected music/audio
  network requests and no permission, account, or host lifecycle changes.
* Screen reader role/selected state for controls, labeled icon actions,
  readable contrast, no purely color-coded selected/disabled state.
* Existing app/network unit suites and bundle/apk verification before release.
  Cloud synthetic semantics and screenshot inspection are not a phone test.

## Dependency and data evidence

Glasmio v0.1.7 build.gradle.kts:
https://github.com/NEORUAA/Glasmio/blob/v0.1.7/build.gradle.kts
sets minSdk 31 for all libraries, compileSdk37.1. APK24 cannot directly merge
AAR via @RequiresApi conditional; no tools:overrideLibrary. Preserve API24
compatibility and license/notice for any independently ported eligible code.
GPL sample is visual reference only; no copied Apple assets.

The v0.1.7 third-party notices
https://github.com/NEORUAA/Glasmio/blob/v0.1.7/THIRD_PARTY_NOTICES.md
identify Apple-owned original Tapback images in glasmio-ui and CoreGlyphs
symbol geometry/listening-mode images in glasmio-icons. Those assets are not
Apache-2.0. The glass module's v0.1.7 build.gradle.kts declares glasmio-icons
as a transitive API dependency, so its full published artifact graph cannot
be treated as all Apache-licensed content. Exclude Apple assets from any
deliverable, including an experimental flavor; check actual resolved
dependency graph and APK ZIP contents, not just the project's license header.
Pure independently used core code must retain applicable notices and preserve
API24 fallback.

Ranking summary endpoint source:
https://github.com/MFC-Creations/NeteaseCloudMusicApi/blob/main/module/toplist_detail.js
uses WEAPI /api/toplist/detail with no parameters.
Public Hana replay fixtures:
https://github.com/campanula-music/hana-music-api/blob/538220355f2e9e614196cee27ffb168c1de7aaaf/tests/fixtures/netease/toplist/toplist_detail.default.json
contains an item with three string first/second entries and other items with
empty tracks. The separate toplist.default.json fixture has no tracks; its
four core chart values are S/N/O/H, other charts lack ToplistType. Tags and
opRecommend may be present but must not be inferred for missing fields; a
specialType=10 alone does not prove official status. No real service was called.

Independent tests: DiscoveryExperienceReviewTest assertions exercise home
route targets, full-fit 3-card rail, and grid rows/handoff IDs. Full Compose
execution must run on integrated version; baseline lacks tags and intended grid.
