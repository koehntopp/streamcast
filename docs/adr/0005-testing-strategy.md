# 0005 — Testing strategy

Status: proposed (2026-12-28)

## Context

The app is one screen with real state: playback position, chapters, progress
bars, subscriptions. The user asked for tests covering the build, including the
car-friendly geometry (row play button same size as the cover).

## Decision

- Unit tests (JVM, JUnit4 + Turbine for flows):
  - OPML parse/write: golden files, nested outlines, duplicates, malformed input.
  - RSS parsing: fixtures for enclosures, dates, durations, missing fields.
  - Chapter extraction: Podcasting 2.0 JSON, inline psc:chapters, absent chapters.
  - Progress math: played fraction, elapsed/remaining formatting, resume
    position, seek-bar drag x → position mapping (including clamping at both
    ends).
  - URL detection in the add dialog: http/https prefix, mixed case, surrounding
    whitespace; non-URL text stays a search query.
  - Direct feed add against a fake fetcher: success, redirect, 404, and
    HTML-that-is-not-a-feed.
  - Mark listened / mark new: progress and state transitions, row bar update.
  - OPML import availability check against a fake fetcher: available feeds,
    timeouts, HTTP errors, non-feed HTML, redirects; duplicate detection
    against existing subscriptions.
  - ViewModels: library list state (including the show-only filter and clearing
    it), player state transitions, add/remove subscription.
- Compose UI tests (instrumented):
  - Row geometry: play button bounds equal the cover bounds (64dp), targets >= 48dp.
  - Bottom bar shows all five controls and the chapter dropdown; dropdown opens
    a chapter list with titles and timestamps.
  - Episode without chapters: the chapter title renders as static text (no
    chevron), chapter back/forward are disabled, skip buttons stay enabled.
  - Tapping a row play button loads that episode into the bottom player
    (fake media source); the active row shows the pause icon.
  - Top bar: + opens the add dialog with a search field, menu shows
    Import/Export OPML entries.
  - Long-press on a row opens a context menu with "Mark listened",
    "Mark new", "Unsubscribe from <show name>", and the filter toggle. The
    toggle reads "Show only <show name>" when unfiltered and "Show all
    podcasts" for the already-filtered show. Activating it narrows the list to
    that show and changes the top bar title; the × clears the filter.
  - OPML import dialog: lists parsed entries with status, "Select all" toggle,
    unavailable and duplicate rows disabled; confirming subscribes only the
    selected available feeds.
  - Theme dialog offers Auto / Dark / Light; the choice survives a relaunch
    (DataStore fake in unit tests).
- Playback integration (instrumented): ExoPlayer + MediaSession with a fake
  media source — play, pause, skip, chapter seek, seek-bar drag (touch down,
  move, release seeks to the dragged position; time bubble shows the target),
  position persistence.
  Unsubscribing the show of the currently playing episode stops playback and
  clears the bottom player.
- Feed refresh and network: repository tests against a fake fetcher; no live
  network in tests.
- Coverage goal: domain/data layer >= 85%; the single screen gets smoke-level UI
  tests. No E2E framework in v1. Instrumented suite runs on an emulator, not CI
  per-push.

## Consequences

- Geometry assertions (button == cover size) are explicit tests, not eyeballing.
- Fake fetcher and fake media source keep the suite fast and deterministic.
- Anything needing a real device (Bluetooth, Android Auto) is out of scope for
  automated tests and gets a manual checklist.
