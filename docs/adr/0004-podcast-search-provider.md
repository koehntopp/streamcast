# 0004 — Podcast search provider

Status: proposed (2026-12-28)

## Context

The + button opens podcast search so users can add subscriptions without
handling feed URLs.

## Decision

v1 uses the iTunes Search API (`itunes.apple.com/search?media=podcast&term=`)
behind a `PodcastSearchProvider` interface. It is free, needs no API key, and
is stable enough for podcast lookup by name.

Input handling in the add dialog: trimmed text that starts with `http://` or
`https://` (case-insensitive) is treated as a feed URL — the search is skipped
and the app subscribes directly (ADR 0003). Everything else is a search query.
If the pasted URL is not a valid podcast feed, the app shows the error instead
of falling back to search.

Known gaps: the catalogue is incomplete and search is basic. Mitigations:
manual feed-URL entry stays available, and OPML import covers bulk adds.
Podcast Index (requires an API key, larger catalogue) is the candidate for v2,
added behind the same interface without UI changes.

## Consequences

- The interface costs a little early design and buys a provider swap later.
- Search results map to feed URLs ( iTunes `feedUrl` ), which is what the
  subscription store needs anyway.
- No secrets in the app for v1.
- The search provider only serves name queries; direct URL adds bypass it, so
  adding a podcast still works when the provider is down.
