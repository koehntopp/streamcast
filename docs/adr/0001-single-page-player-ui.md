# 0001 — Single-page player UI

Status: proposed (2026-12-28)

## Context

The player is used mainly while driving and one-handed. The user wants no page
switching: the latest episodes and the current playback must live on one screen,
with controls large enough to hit without looking.

## Decision

One Activity, Jetpack Compose, no navigation graph in v1. The screen is a fixed
vertical stack:

1. Top bar: "Latest Episodes" title, an add-podcast button (+, opens an
   add-podcast dialog with a search field; a pasted feed URL is added directly,
   see ADR 0004), and an overflow menu holding Import OPML, Export OPML, and
   Theme. No standalone search button. Import OPML opens a feed-selection
   dialog with availability check and "Select all" (ADR 0003). Theme opens a
   dialog with Auto / Dark / Light.
2. Episode list (LazyColumn): each row has a 64dp cover on the left, then
   the title (up to two lines) and a line with date, length and show. Started
   episodes have a thin progress bar along the bottom edge of the cover and
   show the time left instead of the length; finished ones have a faded cover.
   Each row is a card of its own, white (dark grey in the dark theme) with
   continuous rounded corners and a soft shadow, 8dp apart on a warm grey
   ground; the playing episode's card is amber with an outline, and finished
   ones are nearly transparent (device feedback, 2027-01-01; this replaces
   "nothing else separates the rows", 2026-12-28). There is no
   play button in the row, which leaves the room to the title (device feedback,
   2026-12-28).
   Unplayed titles are bold, finished episodes are light grey and move to the
   end of the list; both parts are sorted newest first. The
   list goes back 4 weeks; a "More…" button before the finished episodes adds
   4 weeks at a time (skipping empty periods). Starting an episode goes
   back to 4 weeks; reading its text does not. Starred episodes come first,
   newest first and regardless of age, until they are finished. Started
   episodes and the newest one of each show are always listed, and a list
   filtered to one show is complete. A tap on the row opens
   a dialog with the full episode text and, centred below it, a 72dp play/pause
   button, which also closes the dialog. Long-press on a row
   opens a context menu with five actions: Star, Mark listened, Mark new,
   Unsubscribe (the show the episode belongs to; see ADR 0003), and a filter
   toggle — "Show only <show name>" when the list is unfiltered, "Show all
   podcasts" when the row's show is already the active filter. While filtered,
   the list shows only that show's episodes and the top bar title becomes the
   show name with a clear (×) affordance that returns to the unfiltered view.
3. Bottom player, always visible, floating above the list as a glass panel
   with continuous rounded corners: the list scrolls underneath and shows
   through blurred (Haze glass; a translucent panel where the device cannot
   blur, below Android 12). It has a thin overall progress line that doubles as
   the seek bar — the user can drag along it to scrub the playback position,
   with a time bubble showing the target position while dragging and a
   comfortable-enlarged touch area (the visual line stays thin but the gesture
   target is at least 48dp tall), the current chapter title with "5 of
   12", and the control row:
   skip back 30s, chapter back, play/pause (72dp), chapter forward, skip
   forward 30s. Elapsed and remaining time below.
   The player shows no cover, episode title or show name (device feedback,
   2026-12-28); instead, the playing episode has a coloured background in the
   list. Without chapters the chapter line is left out.
   A tap or a swipe up on the chapter line opens a bottom sheet with all
   chapters: start time and title in 64dp rows, opened at the current chapter,
   which has the same background as the playing episode and a progress bar. It
   covers two thirds of the screen and can be dragged larger; a tap on a
   chapter jumps there and closes it. Dragging the list never moves the sheet
   down, only the part above the list does (device feedback, 2026-12-28).

All touch targets are at least 48dp. Starting an episode takes two taps, both
on large targets: the row, then the button in the dialog.

## Consequences

- The screen owns all visible state; a LazyColumn is required because the list
  can hold hundreds of episodes.
- Adding settings or subscription management later forces a navigation decision
  (bottom sheet or second screen). Not solved here.
- The chapter line is the entry point to the chapter list; if a feed has no
  chapters the line and chapter buttons degrade (see ADR 0003).
- The seek bar is the bottom player's progress line only; the
  progress bars on the covers stay display-only so a stray touch in a scrolling
  list cannot seek.
