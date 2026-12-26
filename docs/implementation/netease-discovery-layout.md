# Discovery experience: beta.9 layout

The user-provided recording is the layout reference, not copied assets. Discovery uses
the existing Salt UI theme, text, artwork loader, native queue handoff and account
repository. No audio or login request was used during cloud development.

- Home: search, four shortcuts (daily, roaming, playlist square, charts), three small
  playlist covers per available-width rail, actual new-song/new-album three-row
  scrolling groups, chart previews and remaining exploration/history entrances.
- Playlist square/quality: three-column rows with stable IDs, service-returned category
  chips and explicit bounded pagination at the end. Failed and empty lists remain
  visible as failure/empty states, never fabricated content.
- Charts: one existing detail API call replaces the old homepage list call because
  the public list fixture lacks the actual top-three summaries. The existing detail
  page also uses that same API. No parallel N+1 playlist-detail requests are added.
  A successful chart result contains `tracks` summaries only when the service sent
  them, so titles and artists cannot be clicked as individual songs (no reliable IDs);
  each card opens its existing playlist. Invalid/missing first-three rows are omitted
  while retaining the original returned positions. No invented rank change.
- Public field evidence: [MFC toplist_detail module](https://github.com/MFC-Creations/NeteaseCloudMusicApi/blob/main/module/toplist_detail.js),
  [Hana toplist detail schema fixture](https://github.com/campanula-music/hana-music-api/blob/538220355f2e9e614196cee27ffb168c1de7aaaf/tests/fixtures/netease/toplist/toplist_detail.default.json)
  and [list fixture](https://github.com/campanula-music/hana-music-api/blob/538220355f2e9e614196cee27ffb168c1de7aaaf/tests/fixtures/netease/toplist/toplist.default.json).
  The detail response can report `tracks[].first`, `tracks[].second`, `updateFrequency`,
  `opRecommend` and tags. Only explicitly true opRecommend enables the recommended
  rail. The known ToplistType S/N/O/H are grouped as main charts, not as an unsupported
  universal official/non-official category. Other service tags are shown as actual
  filters; unsupported categories are not guessed. Real endpoint coverage is still
  device/session verification, not guaranteed by a public fixture.
- Private roaming/FM: separate local tabs with immediate access to mode/loaded count
  and explicit fetch/play controls above any accumulated tracks. The existing account-
  pinned FM trash confirmation remains intact. Song taps retain one-song handoff;
  explicit batch playback is the only list operation. No queue mutation on fetching.

Regression coverage uses synthetic model/API tests and independent Compose fixtures.
Cloud UI tests cannot prove pixel-equivalent device rendering; final light/dark, font
scale, navigation and real permitted service responses require user device validation.
