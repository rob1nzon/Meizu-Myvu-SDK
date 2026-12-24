# Changelog

## [0.4.23] — 2026-12-24

### Fixed
- Ring swipes now stop the trackpad session after the swipe, matching taps.

## [0.4.22] — 2026-12-24

### Changed
- Two separate single ring taps within 600 ms now send a single double click
  to the glasses instead of two single clicks.

## [0.4.21] — 2026-12-24

### Changed
- A ring tap now sends two clicks separated by a 300 ms pause instead of a
  single click.

## [0.4.20] — 2026-12-23

### Added
- Added a "New Hermes session" button that clears the Hermes dialogue
  history and shows a confirmation on the glasses.

## [0.4.19] — 2026-12-23

### Changed
- Hermes voice mode now sends the recognized request in the background and
  shows the reply on the glasses teleprompter instead of waiting for it in the
  AI voice session. The Hermes dialogue history is kept across requests.

## [0.4.18] — 2026-12-23

### Added
- Added a Hermes voice mode. When enabled in the app, a long ring press routes
  voice input to `https://hermes.rob1nzon.ru/api/v1/chat/completions` with the
  `hermes-agent` model instead of the regular AI endpoint. The Hermes API key
  is stored separately.

All notable changes to this project are documented here. The format is based on
[Keep a Changelog](https://keepachangelog.com/en/1.1.0/), and this project
adheres to [Semantic Versioning](https://semver.org/spec/v2.0.0.html).

## [0.4.17] — 2026-12-21

### Changed
- Shopping lists are now plain items without checkboxes or bought-state
  controls. R08 swipes still select items and long press still starts voice AI;
  a tap no longer changes the list.

## [0.4.16] — 2026-12-21

### Added
- Added a persistent shopping-list mode backed by the glasses' teleprompter.
  Paste one item per line; common bullets, numbers and checkbox markers are
  normalized automatically.
- While the list is active, R08 swipes select the previous/next item and a tap
  marks it bought. The updated checklist is sent without relaunching the
  teleprompter; long press remains assigned to voice AI.
- Completed state survives app/service restarts, and an active list reopens
  after the glasses reconnect at the first unfinished item.

## [0.4.15] — 2026-12-18

### Fixed
- When the glasses leave the ready state, MYVU Connect now sends the R08
  `TOUCH_DISABLE` command before closing GATT. This powers down the capacitive
  gesture sensor instead of merely ignoring its events, reducing idle drain.
- Manual ring disable and service shutdown use the same graceful power-down,
  with a bounded fallback timeout when the BLE link is already unhealthy.

## [0.4.14] — 2026-12-17

### Changed
- Redesigned MYVU Connect around a compact live-status card, clearer feature
  switches, a prominent voice action and consistent Material controls.
- Connection states are now human-readable; ring selection and auto-connect
  state update live without reopening the app.

### Fixed
- Denying the optional notification permission no longer prevents the glasses
  service from starting on Android 13 and newer.
- Lightweight service actions can safely cold-start the foreground service.
- Reopening the activity no longer duplicates the entire diagnostics history.
- Ring discovery handles unavailable BLE scanners and revoked Bluetooth access
  without crashing.

## [0.3.0] — 2026-07-22

### Changed
- **Assistant answers now use the glasses' LLM card scene.** `AiSession` sends
  `assistantConfig` (code 2) at the start of a conversation, opens the card with
  `chatQuery` (code 102) on every turn, and commits the answer with `chatAnswer`
  (code 122) at `base_status` 1 then 2 — matching a btsnoop of the official app.
  Previously the answer went out as a `code:5` card, which is not the surface
  the official app uses.
- Spoken follow-up turns are now opt-in via `AiSession.setSpokenFollowUpTurns`.
  They are off by default because the glasses expect an `isNextRecorded` signal
  that only the official cloud NLU produces; forcing a turn without it wedges
  the session.

### Deprecated
- `AiProtocol.answerCard` / `CODE_TTS_PLAY_REQ` — superseded by
  `chatQuery` + `chatAnswer`. Still present so existing callers compile.

## [0.2.1] — 2026-07-21

### Added
- **Weather support.** `myvu-core` gains the `weather` wire format
  (`MyvuClient.sendWeather`) and surfaces the glasses' `syncWeather` requests as
  `GlassesEvent.WeatherRequested`.
- **New `myvu-weather` module** — `WeatherSync` keeps the glasses' weather panel
  fed (push on connect, refresh every 30 min, retry after 30 s), backed by
  Open-Meteo (no API key). Location comes from a swappable `WeatherLocation`:
  `DeviceWeatherLocation` (platform LocationManager, no Play Services),
  `PlaceWeatherLocation` (geocoded name or `"lat,lon"`) or
  `FixedWeatherLocation`.

### Fixed
- AI voice capture on real hardware: wake the relay supervisor on an AI button
  press, calibrate the VAD noise floor from quiet chunks only, clear the
  no-speech timeout once speech starts, and open mic capture only after the Opus
  decoder is live.
- Tests and docs no longer carry a real device MAC.

## [0.1.0] — 2026-07-21

Initial release. Extracted from the working reverse-engineered Android client
into a reusable multi-module SDK.

### Added
- **`myvu-core`** — `MyvuClient` (Java) and `MyvuGlasses` (Kotlin coroutine
  facade): BLE + classic-Bluetooth connection, ECDH pairing, RunAsOne session,
  init burst, relay supervision and auto-reconnect. Features: teleprompter,
  notifications, system settings, clock sync, trackpad, queries, raw actions.
  Configurable via `MyvuConfig`; pluggable logging via `SdkLog` / `MyvuLogger`;
  glasses events via `GlassesEvent`.
- **`myvu-nav`** — `NavSession` turn-by-turn HUD navigation with a swappable
  `RouteProvider` (default `OsrmRouteProvider`) and `LocationSource`
  (`FusedLocationSource` or the Play-Services-free `LocationManagerSource`).
- **`myvu-ai`** — `AiSession` driving the glasses-microphone assistant protocol,
  with pluggable `SpeechToText` / `LanguageModel` / `TtsEngine` engines.
- **`sample-app`** — reference control panel, foreground-service pattern, and
  Groq/Claude engine adapters.
- JitPack publishing for all three library modules; byte-level protocol test
  suite (`./gradlew testDebugUnitTest`).
