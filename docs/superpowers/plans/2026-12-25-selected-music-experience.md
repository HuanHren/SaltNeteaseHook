# Selected Music Experience Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: use test-driven-development and verification-before-completion. Steps are independently tested and committed.

**Goal:** Implement the user's selected feature groups 1–8 and 10 on the verified 13.1.0 compatibility base, preserving Salt Player as the sole playback engine.

**Architecture:** Extend the existing typed `ncmapi` transport and repository, using the actual upstream endpoint implementation as reference. UI uses existing Compose/SaltUI screens and ViewModels. Separate verification of API mapping, screen behavior, host integration and real account/device behavior.

**Tech stack:** Kotlin/Java, Compose, SaltUI, Ktor/OkHttp, Gradle 9.9.1/Android SDK 37.2/JDK 21, existing dependencies.

**Scope:** 1 daily recommendation refresh/history/dislike/style; 2 FM/roaming modes and user feedback, queue continuation/heart mode/similar; 3 updated search/pagination/lyrics/suggest/default/trending/multimatch; 4 discovery banners/new music/albums/categories/high-quality/rankings/followed artists; 5 account/session/read-only status/profile/level/VIP; 6 song detail/wiki/creator/similar/related playlists/chorus/available quality; 7 lyrics/translation/romanization/dynamic artwork/bookmarks; 8 playlist edit/sort/tags/import/artist/album collections; 10 listening reports and actual play records. Do not add download/cloud-drive, comments, radio/podcasts, or unrelated redesign.

## Constraints
- 13.1.0 host mapping retained; 13.0.0 compatibility retained; unknown host rejected. No local PC/phone or installation, no real account requests, no protected music fetch, no unauthorized music/rights bypass, geo/risk-control evasion or fake playback reports. Only legitimately available service capabilities; explain unavailable paths.
- Use the upstream documentation `https://docs-neteasecloudmusicapi.focalors.ltd/` and inspect actual endpoint source before mapping. Existing private transport is reference, not a promise that every undocumented endpoint is authorized or available. Never use public proxy for credentials or spoof location, device IDs, membership, telemetry, or rights. No hardcoded keys/token values; use synthetic fixture tests.
- Preserve current sessions, storage, existing user data, host playback queue and signing/identity. User-triggered writes need clear confirmation; no automatic like/dislike/account modifications.
- Existing baseline: 141/146 app tests and 41/41 ncmapi tests; 5 Paparazzi failures are known and must not be silently hidden. 85 APK static checks; debug and unsigned release built. Don't count real services/device behavior as verified.

## Independent vertical slices
1. Agent recommender: groups 1, 2, 4, extend RecommendApi and Discover UI/repository/screen/model as needed; test request mapping, stale response cancellation, no side effects on refresh, FM batch progression and dedupe; report missing/unsupported APIs explicitly.
2. Agent metadata/search: groups 3, 6, 7, extend SearchApi, SongApi, LyricApi, ArtistApi (read-only), UI search/details/lyrics/dynamic cover; preserve fallback and licensed data; test paging, missing fields, account/session, lyrics and image display fallback.
3. Agent account/library: groups 5, 8, 10, extend AccountApi, PlaylistApi and UserActionApi, UI Mine/Library and appropriate screen flows; only real listen evidence, account-scoped reports, safe confirm writes, no payment/account security changes; tests for stale session, failures, validation, reporting.
4. Root integration: merge independent commits; resolve bridge/repository/model/UI overlaps without dropping behavior; compile and run complete tests, verify APK and known issues, report implemented/partial/real device/auth blocked, publish separate branch only (do not merge main or release).

## Review focus
- No account state crossed on logout/switch and no old async result overwrites newer state.
- Keep stable IDs, explicit cursor pagination, sensible limits, single flight; avoid retrying state-changing endpoints automatically.
- If a service returns 401/403/429, explain and stop/obey retry rules; no bypass.
- Unsupported metadata fields are absent, not fabricated.
- Actual playback and listening reports only from confirmed host position/receipt; no separate playback service.
- Each slice supplies test commands and real outputs, a local commit, and clear unresolved scope. Integration checks source tree and artifacts.
