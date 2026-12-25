# Beta.5 feedback implementation plan
> **For agentic workers:** test before implementation where toolchain is available; separate confirmed results from device-only acceptance.
**Goal:** resolve four user-reported playback/UI issues without losing earlier functionality.
**Architecture:** preserve remote native player handoff; separate UI row/batch semantics, metadata path, discovery branch, Mine branch; integrate tested changes.
**Spec:** docs/superpowers/specs/2026-12-25-beta5-feedback-design.md
- [ ] Compose test: click second song then Play All; verify exact list and index. Change playlist click callback to singleton, preserve explicit batch.
- [ ] Trace native metadata from song manifest through host read path, static 13.1 APK ABI; add synthetic regression tests and account/track guards.
- [ ] Refactor discovery and daily detail, test navigation/actions and non-duplicated layout.
- [ ] Refactor Mine grouped screens and real login/report flows; regression UI tests.
- [ ] Merge, complete API and app tests, build both APKs, verify identity and signatures, push independent branch with factual limitations. Real device validation left to user.
