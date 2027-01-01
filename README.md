# StreamCast

**The goal: the most car-friendly podcast player for Android, controlled from a single screen.**

Most podcast apps are built for browsing: tabs, queues, recommendations, a
separate player page. In a car that is all in the way. StreamCast has one
screen. Your latest episodes are at the top, the player is always at the
bottom, and anything else opens on top of that screen and closes again.

<p>
  <img src="docs/screenshots/list.png" width="24%" alt="Episode list with the player below it; the playing episode is highlighted">
  <img src="docs/screenshots/popup.png" width="24%" alt="Episode window with the description and a large play button">
  <img src="docs/screenshots/chapters.png" width="24%" alt="Chapter panel, opened at the current chapter">
  <img src="docs/screenshots/dark.png" width="24%" alt="The same screen in the dark theme, with a starred episode">
</p>

*The shows and episodes in the screenshots are made up.*

## What makes it car-friendly

- **One screen.** There are no tabs and no separate player page, so you never
  have to find your way back.
- **Large targets in fixed places.** The whole episode row is a target. The
  play button is always at the bottom centre, in the player and in the episode
  window.
- **Readable at a glance.** Unplayed episodes are bold, finished ones are grey
  and move to the end, and the playing one is highlighted. A bar on the cover
  shows how far you got.
- **Time left, not time played.** "36 min left" tells you whether an episode
  fits the drive.
- **Chapters within reach.** Tap or swipe up on the chapter line and pick from
  large rows. The panel opens at the current chapter.
- **A short list.** It goes back four weeks; "More…" adds older episodes. Star
  an episode to keep it at the top.
- **Made to work with the car.** Playback uses Android's media session, which
  handles Bluetooth and steering wheel buttons and the lock screen controls. It
  is set up to pause for calls and when Bluetooth disconnects.

## Also included

- Add podcasts by search (iTunes directory) or by pasting a feed address
- Import and export subscriptions as OPML, with a check for dead feeds
- Export and import the whole library as one file: shows, positions, finished
  episodes and stars. The file contains your feed addresses, so keep it to
  yourself if you follow private feeds
- Chapters from Podcasting 2.0 and Podlove feeds
- Streaming with the screen off; your position is saved in every episode
- New episodes every 6 hours in the background, or pull down to refresh
- Light, dark and automatic theme
- No account, no ads, no tracking in the app

## Status

StreamCast is a young personal project (version 0.2.0), in use on a Pixel
running Android 17. Things to know:

- The app does not update itself; new versions appear on the releases page.
- It streams only. Episodes cannot be downloaded for offline listening.
- It does not support Android Auto. It runs on the phone.
- Android 8 or newer should work, but versions before 17 are untested.

Set things up before you drive, and keep your eyes on the road.

## Installing

Download the APK from the
[latest release](https://github.com/koehntopp/streamcast/releases/latest) on
your phone and open it. Android asks you once to allow installs from your
browser.

Releases are signed with a certificate that has this SHA-256 fingerprint:

```text
916ff056310f17830b0e606e28fff199cfd4b03bab30a18d27eab0d95de3a11b
```

## Building

You need JDK 17 or newer and the Android SDK with API level 37.

```bash
./gradlew testDebugUnitTest assembleDebug
```

The app is then in `app/build/outputs/apk/debug/app-debug.apk`.

It is written in Kotlin with Jetpack Compose, Media3, Room and WorkManager. The
design decisions, and the reasons for them, are in [docs/adr](docs/adr).

## Licence

[MIT](LICENSE)
