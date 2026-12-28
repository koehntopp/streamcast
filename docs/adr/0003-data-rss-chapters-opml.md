# 0003 — Data: RSS, chapters, OPML import/export

Status: proposed (2026-12-28)

## Context

The app subscribes to podcasts via feed URLs, shows latest episodes, plays them,
and must exchange subscription lists with other podcast apps via OPML.

## Decision

- Feeds: fetch RSS/Atom and parse with XmlPullParser (kotlinx). No heavy feed
  library. Extract per episode: title, pubDate, enclosure URL and type,
  duration.
- Chapters: v1 reads chapter metadata from the feed only — Podcasting 2.0
  `<podcast:chapters>` (JSON file referenced by url, fetched when the episode
  is played, not during feed refresh) and
  the older Podcasting `psc:chapters` inline format. ID3 CHAP frames inside the
  audio file are out of scope for v1 (expensive, inconsistent).
- Chapters missing: the chapter title area degrades to static text — episode
  title, no chevron, no dropdown — and the chapter back/forward buttons are
  disabled while the 30s skip buttons stay active. Decided 2026-12-28: static
  text instead of mapping chapter buttons onto skip, because the skip buttons
  already exist and doubled controls would be ambiguous. The UI must never
  dead-end on feeds without chapters, because many feeds lack them.
- OPML: import and export through the Storage Access Framework
  (ACTION_OPEN_DOCUMENT / ACTION_CREATE_DOCUMENT). No storage permissions.
  OPML 2.0; import flattens nested outlines (categories), deduplicates by feed
  URL, and tolerates missing or extra attributes. Export writes one outline per
  subscription (title, xmlUrl, language where known).
- Import flow (decided 2026-12-28): after parsing the OPML, the app checks
  every feed URL for availability before asking the user to choose. Feeds are
  fetched with bounded parallelism and a per-feed timeout; each entry gets a
  status: available, unavailable (with reason: timeout, HTTP error, not a
  podcast feed), or already subscribed. The import dialog lists all entries
  with checkboxes and a "Select all" toggle; available, not-yet-subscribed
  entries are selectable and preselected; unavailable and duplicate entries
  show their status but are disabled. Confirm subscribes only the selected
  available feeds. The check runs with a progress indicator and is
  cancellable; an OPML with hundreds of feeds must not freeze the UI.
- OPML carries subscriptions only, never play progress or device state.
- Direct feed add: when the add dialog receives a pasted feed URL (ADR 0004),
  the app fetches it (following redirects), parses it as RSS/Atom, and
  subscribes on success. A URL that does not resolve or is not a podcast feed
  produces an error message; the dialog stays open.
- Episode state: new / in progress / listened. "Mark listened" sets progress to
  100% and state to listened; "Mark new" resets progress to 0 and state to
  new. The row progress bar reflects progress.
- Unsubscribe: the episode long-press menu unsubscribes from the SHOW the
  episode belongs to. It removes the show and its episodes from the library.
  If the unsubscribed show contains the episode currently playing, playback
  stops and the player clears. The menu labels the action with the show name
  ("Unsubscribe from Tech Talk Weekly") because the target is the show, not
  the episode.

## Consequences

- Parsing and OPML read/write are pure functions over strings/bytes: fully unit
  testable with fixture files (golden OPML in, expected subscriptions out).
- Import from other apps can bring junk or duplicate feeds; the availability
  check and the selection dialog (above) are the safeguard, and duplicates are
  detected against existing subscriptions by feed URL.
- Chapter support varies by feed; product copy must not promise chapters
  everywhere.
- Unsubscribe deletes the show and its episodes with no undo in v1; the
  confirmation dialog must state what is lost.
