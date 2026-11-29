# Design: manual Wi‑Fi connect screen and full-screen monitor

Date: 2026-11-29

## Intent

The user wants source selection to stay manual, but tapping Wi‑Fi must lead to a screen that clearly shows what the app is doing. Today the phone can leave the camera AP, the camera reports `FUJIMONITOR disconnected`, and the app looks empty because the only error label is pushed off the crowded monitor toolbar. The monitor can also stay black after a camera-side drop because runtime disconnect is never detected.

The monitoring view itself must be full-screen: the live feed fills the entire display, Android system bars are hidden or translucent, and controls float over the feed instead of consuming layout space. The user then asked for the monitor UI to look similar to **Monitor+** (Jet Sun Tech Ltd), matching its overall look, top/bottom bars, scope windows, button icons/colors, focus box, spacing, and typography.

## Goals

- Keep app launch manual: no automatic connection when the app opens.
- After tapping Wi‑Fi, show a dedicated Camera Wi‑Fi connection screen with large status, setup steps, Retry, and Back.
- Never show an unexplained black monitor: wait for the first live frame before entering the monitor view.
- Surface connection failures and no-preview states in the center of the screen, readable at phone width.
- Detect loss of frames after connection and offer a visible reconnect path.
- Make the monitor edge-to-edge: preview fills the whole screen, with controls overlaid on top.
- Make the monitor follow Monitor+'s visual language: dark minimal chrome, compact bars, hairline scope windows, small uppercase labels, and a thin AF box.
- Make controls reachable on a phone without a crowded, non-scrolling toolbar row.

## Non-goals

- No app-managed `WifiNetworkSpecifier` network request in this change. Android/OEM switching away from a no-internet camera AP is still handled with explicit guidance to turn off mobile data / “Switch to mobile data”.
- No change to the X‑T30 II PTP/JNI protocol.
- No auto-connect on app launch or on Android Wi‑Fi association.
- No copying of Monitor+ artwork, icons, logos, trademarks, or proprietary assets. Only the general layout and interaction language is referenced.
- No redesign of the underlying scope algorithms; this pass changes presentation only.
- No separate settings page for overlay behavior in v1; control visibility is a simple tap-to-show/fade interaction inside the monitor.

## Visual reference: Monitor+

The user selected **all** available details from the Monitor+ screenshots:

- **Overall look as close as possible** — near-black background, low-opacity dark panels, tight professional layout, minimal chrome.
- **Top/bottom bar styling** — thin translucent top status strip and compact bottom icon bar.
- **Scope window style** — small bordered rectangles with hairline traces and tiny uppercase labels.
- **Button icons and colors** — compact line icons, red accent for camera REC, green/live status accent, muted grey inactive controls.
- **Focus/AF box** — thin corners-only square with small centre tick, plus outlined magnifier crop.
- **Spacing and typography** — tight 8dp rhythm, 10–11sp uppercase labels, monospaced numerals for timecode and values.

Palette direction: background `#050708`, panel `rgba(10,14,18,0.78)`, border `#38404a`, text `#dbe3ec`, muted `#8fa3b6`, REC `#e5484d`, live `#78d58b`, waveform `#ffb454`, vectorscope `#8fd694`.

## Approaches considered

1. **Minimal banner** — keep the current flow and add a small banner to the monitor screen. Rejected: errors remain easy to miss and the black preview remains unexplained.
2. **Status everywhere** — add a status card to the picker and a center message to the monitor. Viable, but leaves two places to reason about and still enters the monitor before a frame exists.
3. **Dedicated connect screen + full-screen monitor (chosen)** — tapping Wi‑Fi opens a Camera Wi‑Fi page. It owns permissions, preflight, connection, waiting-for-first-frame, errors, Retry, and Back. It enters a full-screen monitor only once live view is ready. The monitor uses the Monitor+-inspired layout described above. This matches the user's manual-start choice and gives errors an unmissable home.

## Flow

### Launch and source picker

- App opens to `SourcePickerScreen` with Wi‑Fi, HDMI/UVC, and Demo choices.
- No connection starts automatically.
- Tapping Wi‑Fi requests `NEARBY_WIFI_DEVICES` and `ACCESS_FINE_LOCATION`. On Android 13+, Location is required because the SSID check can be redacted otherwise.

### Camera Wi‑Fi screen

Shows:

- Title: `Camera Wi‑Fi`.
- Steps:
  1. Join the camera's `FUJIFILM-…` network.
  2. Keep mobile data / “Switch to mobile data” off.
  3. Approve the pairing prompt on the camera.
- Large status block with one of:
  - `Waiting — turn off mobile data if the phone leaves the camera network`
  - `Connecting…`
  - `Connected — waiting for live view`
  - `Live view ready`
  - `Error: <specific reason>` with remediation text.
- Primary button: `Retry`.
- Secondary button: `Back to sources`.

### State transitions

1. Enter screen → show waiting/setup state.
2. User taps `Retry` or the first automatic attempt starts after permission grant → run preflight:
   - Location permission present, else permission error.
   - SSID is `FUJIFILM-…`, else “phone is not on the camera AP” error.
   - Camera Wi‑Fi is active network, else “phone switched away; turn off mobile data” error.
3. Preflight passes → `Connecting…` → call `WifiFujiSource.connect()`.
4. Connect succeeds → `Connected — waiting for live view`.
5. First frame arrives within 10 seconds → navigate to the full-screen `MonitorScreen`.
6. No frame within 10 seconds → no-preview error with Retry.
7. Connection error at any point → center error with Retry.

### Full-screen monitor screen

- The monitor owns the entire display; there is no separate toolbar row in the layout.
- The live preview is edge-to-edge behind all overlays. Android status/navigation bars are hidden with immersive sticky behavior or drawn translucent over the preview.
- Overlays follow the Monitor+ visual language:
  - **Top bar:** thin translucent strip with source icon, connection state (`LIVE`/`RECONNECT`), small status icons, and monospaced timecode on the right.
  - **Four-corner scopes:** waveform top-left, histogram top-right, RGB parade bottom-left, vectorscope bottom-right. Each is a small near-black rectangle with a hairline border, tiny uppercase label, and thin coloured trace.
  - **Bottom bar:** compact horizontally scrollable icon strip with Cam (opens the camera-control overlay), REC (red accent), Grab still, Quality, Reset TC, Tools, LUT, Guides, Zebra, False Color, Peaking, Focus Check, and Vectorscope. Inactive controls are muted; active controls use a subtle fill. Camera controls stay hidden until Cam is tapped, preserving the full-screen feed. Cam and camera REC are omitted entirely for HDMI/UVC, which has no control channel; phone preview recording (`PRec`) remains available.
  - **AF overlay:** thin corners-only focus square with a centre tick; tap-to-AF moves it. Magnifier mode shows an outlined crop with crosshair and drag moves only the crop.
  - **Effects:** false color, zebra, peaking and guides render over the preview or in the active corner scope.
  - **Idle behavior:** double-tap the preview toggles overlay visibility; single tap sets AF. Controls fade after 3 seconds of inactivity and reappear on any preview touch. Double-tap was chosen over single-tap toggling so decluttering the feed never changes focus.
- Controls remain reachable at 360dp width through the scrollable bottom bar; no critical control is hidden or clipped.
- Connection state/error remains visible in the top bar and can open a reconnect overlay.
- If no frame arrives for 3 seconds after entering monitor, show a centered reconnect overlay with `Reconnect` and `Back to sources`.
- Letterboxing for non-phone-aspect input is part of the preview geometry; taps in letterbox areas must not trigger AF.

## Implementation touchpoints (expected)

- `app/src/main/java/com/fujimonitor/app/MainActivity.kt` — add screen state for picker / camera-connect / monitor, wire navigation and permissions, enable edge-to-edge for the monitor screen.
- New `app/src/main/java/com/fujimonitor/app/connect/CameraConnectScreen.kt` and small state holder/ViewModel.
- `app/src/main/java/com/fujimonitor/app/monitor/MonitorScreen.kt` — full-screen preview, Monitor+-style top bar, four-corner scopes, compact bottom icon bar, AF/magnifier overlays, double-tap-to-toggle overlays with idle fade, phone capture feedback, reconnect overlay.
- `monitor` module drawables/styling — new compact line icons and palette constants matching the Monitor+ visual language without copying assets.
- `camera-core` connection errors — preserve specific messages; no protocol changes.
- Tests under `app/src/test` using Compose at phone width for reachability, status visibility, overlay toggling, AF tap routing, and no-frame recovery.

## Verification

- Failing tests first for: connect-screen error visibility, retry action, no-frame timeout, runtime no-frame reconnect overlay, four-corner scope visibility, bottom-bar reachability at 360dp width, overlay visibility toggle, and AF/magnifier gesture routing.
- Full `testDebugUnitTest` green.
- `assembleDebug` green.
- Rebuild APK and publish a new GitHub release tag (`v0.1.1-debug`) with the new asset.
- Manual phone pass: stay on source picker at launch, tap Wi‑Fi, see connect screen, reproduce phone-switch-away error, turn off mobile data, retry, reach full-screen live view, confirm Monitor+-style bars/scopes/icons, confirm four-corner scopes and bottom bar fade/reappear, tap AF and drag magnifier, then cause a camera-side disconnect and confirm reconnect UI.

## Release notes — v0.1.1-debug

- Manual Camera Wi‑Fi connect screen with explicit retry, source switching, and a first-frame gate before the monitor opens.
- Full-screen Monitor+-style monitor with compact top/bottom bars, original icons, edge-to-edge preview, double-tap chrome toggle with 3-second idle fade, and camera controls hidden until `Cam` is tapped. HDMI/UVC hides `Cam` and camera `REC`; phone preview recording (`PRec`) remains available.
- Four always-visible corner scopes: waveform, histogram, RGB parade, and vectorscope.
- Corners-only AF box with inside-frame tap routing; magnifier dragging never sends AF commands or moves the AF box.
- Runtime frame-loss detection with a reconnect overlay; camera REC stays separate from silent phone preview recording.
- Android 13+ requires Location permission for the app's Wi‑Fi connection flow. The app does not auto-connect at launch or when Android associates with the camera AP; join the camera network manually, then tap Wi‑Fi in the source picker.

## Risks

- Android may still disconnect from a no-internet camera AP; this design makes that visible and gives instructions instead of pretending the app is connected.
- Waiting for the first frame before entering monitor changes navigation timing but avoids the black-screen failure mode.
- Edge-to-edge preview plus double-tap overlay toggling must not interfere with single-tap AF or magnifier drag; gesture routing has explicit tests.
- A close visual match must be achieved with original icons and styling, not copied Monitor+ assets.
- Adding a connect state is a small navigation refactor; existing session/service behavior must remain intact.
