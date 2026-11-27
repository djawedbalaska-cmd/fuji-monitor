# Fuji Wi‑Fi Monitor — Design

Date: 2026-11-27

## Intent

Build an Android app that turns a phone/tablet into a professional live monitor for a Fujifilm X‑T30 II, with per-tool floating windows, exposure/focus scopes, LUT preview, framing guides/timecode, preview recording/stills, and camera/focus control. Two inputs ship in v1: **Wi‑Fi** (live view plus full camera control) and **HDMI via a UVC capture card over USB‑C** (live view only). iOS and other camera brands come later.

The user's primary use case is monitoring their own X‑T30 II over Wi‑Fi while shooting. The X‑T30 II is the only camera available for testing. The app must be useful with a real camera, not just a mock.

## Goals

- Connect to the X‑T30 II's Wi‑Fi access point and show a live MJPEG preview.
- Connect a UVC capture card carrying the camera's clean HDMI output and show a live preview over USB.
- Camera control over Wi‑Fi: shutter, video start/stop, aperture, shutter speed, ISO, white balance, film simulation, AF/AF point, MF focus stepping. HDMI/UVC is video-only; camera controls are disabled in that mode.
- Floating, adjustable, individually toggleable windows for: waveform, histogram, RGB parade, false color, zebra, focus peaking, focus check (magnifier), aspect-ratio guides, grid guides, LUT preview, timecode.
- Preview quality presets: Low / Medium / High (trade latency and resolution).
- Record the live preview to a video file and grab a still.
- Keep a simulated camera source so UI/overlay work can be tested without the camera.

## Non-goals

- iOS/iPadOS in v1.
- USB‑C PTP tether as a third input in v1 (interface stub only).
- Other camera brands/models beyond X‑T30 II in v1.
- RAW transfer, film-recipe management, geotagging, multi-camera views.
- Replacing the camera's own recording: preview recordings are compressed monitoring copies, not camera originals.

## Anti-goals

- A pretty demo that never connects to the real camera.
- Copying GPL-licensed code into the app.
- Blocking the UI thread with JPEG decode or scope computation.

## Constraints and findings

- Fuji exposes a PTP/IP server at `192.168.0.1` (TCP 55740 control, 55741 events, 55742 MJPEG live view). Handshake requires the user to accept the client on the camera the first time.
- Fuji's official Camera Control SDK supports Android over **USB only** and does not list the X‑T30 II. It is unusable for this Wi‑Fi-first product.
- `petabyt/libfuji` (MIT) is a reverse-engineered C library implementing Fuji Wi‑Fi/USB protocols, including remote mode and live view. `petabyt/fudge` is GPLv3 and must not be copied into this app.
- XApp supports the X‑T30 II and shows that live-view shooting, tap-to-focus, exposure settings, WB and film simulation are available on this body. Exact PTP property codes for every control must be verified against the real camera.
- Android needs location/nearby-device permissions to connect to the camera's Wi‑Fi AP; foreground-service permission for preview recording.
- UVC capture cards on Android need USB host (OTG), the CAMERA permission and per-device USB permission; support is device-dependent. `droiduvc` (permissive license, Kotlin/Compose API, MJPEG/YUYV, minSdk 24) is the chosen library; another UVC library can be substituted if it fails on the test card.
- HDMI carries video only. UVC mode cannot control the camera's shutter, REC, exposure, WB, film sim or focus; those controls are hidden in that mode. The X‑T30 II's HDMI output settings must be configured on the camera.
- Test hardware: the user will use a **Realme 9 Pro+** (Android 12+, USB‑C OTG — primary test device) and a **Samsung Galaxy A60** (officially max Android 11 — secondary/lower-end test device). `minSdk 30` fits the A60 only if it is on Android 11; verify before installing. No capture card has been purchased yet, so UVC mode is built to the UVC spec and exercised with synthetic frames until real hardware is available.

## Approaches considered

1. **Native Android (Kotlin + Jetpack Compose), `libfuji` via JNI** — chosen. Direct access to sockets, threads, MediaCodec and OpenGL; MIT protocol base; no license contamination; best path to low-latency scopes. Cost: JNI/NDK setup and per-model protocol verification.
2. **Fork Fudge (GPLv3)** — fastest route to a working Wi‑Fi connection, but forces GPL on the whole app and its UI is XML/Java. Rejected.
3. **Flutter cross-platform** — quicker shared UI later, but camera protocol, MJPEG streaming and scopes still need native plugins; iOS is not a v1 goal. Rejected for now.
4. **Browser/PWA client** — cannot open the raw TCP sockets Fuji's protocol needs. Rejected.

## Design

### Modules

- `app` — Compose UI, navigation, permissions, foreground service, settings persistence.
- `camera-core` — `CameraSource` interface plus `WifiFujiSource` (libfuji JNI), `UvcSource` (droiduvc over USB host), `DemoSource` (synthetic JPEG frames + fake properties), and a placeholder for `UsbPtpSource`. `CameraSource` exposes a `controlsAvailable` flag so the UI can hide camera controls for UVC.
- `imaging` — MJPEG/JPEG decode, frame ring buffer, scope computation, LUT (.cube) parse/apply, false-color/zebra/peaking pixel processing.
- `monitor` — custom OpenGL ES surface for the live frame and shader-based LUT/false-color/zebra/peaking; Compose overlay for draggable/resizable tool windows drawn with `Canvas`.

### Connection flow

1. User enables Wireless Communication on the camera and selects the `FUJIFILM-…` Wi‑Fi network; the app guides them through this rather than trying to associate by itself. It verifies the connected SSID and binds its sockets to that network through `ConnectivityManager` where the API allows (Android 13+ uses NEARBY_WIFI_DEVICES, older versions use location).
2. App opens PTP/IP session to `192.168.0.1:55740`, completes Fuji's proprietary handshake, enters remote mode, opens event and MJPEG sockets, then starts the frame loop.
3. First-time camera pairing prompt is handled by showing clear instructions; connection progress and failures are surfaced in the UI (no silent retries).
4. On disconnect, UI shows a reconnect button and preserves tool layout/settings.
5. The phone/tablet screen stays live while connected: the app holds a screen-on flag during an active monitoring session (user-toggleable), because Android dimming/locking would interrupt live view and recording.
6. Camera rear LCD: Fuji documents that the phone "replaces" the camera's LCD in remote live view, so the X‑T30 II's rear screen is expected to show a remote-control/status screen rather than a second live image. It should not go black. Exact behaviour will be confirmed on the user's camera during first device testing. HDMI/UVC mode does not change the camera's rear LCD behaviour.
7. UVC connection: with the camera's clean HDMI output enabled, plug the capture card into a USB‑host phone/tablet; the app requests CAMERA permission plus per-device USB permission, enumerates UVC devices, lists supported modes, and starts MJPEG (preferred) or YUYV streaming at the highest usable resolution/fps. Switching sources preserves tool layout and settings.

### Frame pipeline

- JNI exposes raw stream bytes and PTP property operations; `imaging` owns the 18-byte Fuji frame-header parser, JPEG decode, and the per-model property manifest. A specific libfuji commit is pinned in the build.
- MJPEG frames are read from port 55742, parsed using the 18-byte Fuji header, decoded off the UI thread.
- Low/Medium/High presets select the camera's live-view size/quality property where supported and cap decoder/scope resolution locally.
- A single decoded frame is shared by the monitor surface and all active tools; scopes downsample it (e.g. 1/4 size) to keep 30 fps achievable.
- Overlay windows are independent Compose surfaces: drag to move, corner handle to resize, per-window opacity, close/minimize, and position persisted per device.

### Tools

- All monitoring tools work on frames from **either** source (Wi‑Fi MJPEG or UVC HDMI capture): waveform, histogram, RGB parade, false color, zebra, focus peaking, focus check, grids/aspect guides, LUT, timecode, preview recording and grab still. Only camera-control commands are unavailable in UVC mode.
- In UVC mode, Low/Medium/High select the capture card's negotiated resolution/fps (or local downscale) rather than a camera live-view property.
- Exposure: waveform, histogram, RGB parade, false color, zebra — each has its own toggle and floating window.
- Rendering order: scopes always analyze the **clean** decoded frame. The display pass applies LUT first; zebra and focus peaking draw on top of the LUT result. False color replaces the LUT rather than stacking with it. Aspect/grid guides and timecode draw last.
- Focus: peaking (edge-detect overlay) and focus check (magnifier window). A tap on the main feed sets the AF point; the magnifier follows that point, and dragging inside the magnifier window moves the crop without changing AF.
- Framing: 16:9, 3:2, 4:3, 1:1, 2.39:1 aspect guides plus safe-area margins.
- Grid guides: rule of thirds, 4×4 grid, crosshair and diagonals; each toggleable, drawn on the same guide layer as aspect/framing guides and aligned to the displayed frame rect.
- LUT: load `.cube` files from device storage, apply to preview only (never to recorded originals); none by default. LUT values are treated as display-referred video/sRGB values; no scene-linear conversion in v1.
- Control semantics: absolute pickers for aperture/shutter/ISO/WB/film simulation, querying current values and valid ranges from the camera and updating when the event socket reports a change made on the camera. Unsupported controls are hidden for that model.
- Timecode: app-generated, frame-based `HH:MM:SS:FF` overlay that follows the camera's current video frame rate (primarily 25/50 fps; non-drop-frame, since both are integer rates). It free-runs from `00:00:00:00` when the monitoring session starts, with a reset button; starting camera REC does not reset it. Use camera timecode only if a supported property is discovered on the X‑T30 II. No claim of jam-sync.

### Capture and controls

- The REC button starts/stops the **camera's** video recording only. The camera writes the real file.
- Preview recording is a separate, independent option in the UI: `MediaCodec` + `MediaMuxer` from decoded preview frames, MP4/H.264 at the current preview resolution/fps, silent (the Wi‑Fi preview has no audio track), clean frame by default with a future option to burn overlays in. The two can be started together by the user but are not linked internally.
- Grab still: save the current decoded frame as JPEG to app-owned storage.
- Shutter, video REC start/stop, exposure/film-sim/WB controls, tap-to-set AF point, and MF step controls are routed through `CameraSource` so they also work with the demo source.

### Platform target

- Native Android app, `minSdk 30` (Android 11, matching XApp's floor), `targetSdk 35`, Kotlin + Jetpack Compose, NDK for the libfuji JNI layer.
- UVC mode requires a device with USB host/OTG. Both planned test phones support OTG (Realme 9 Pro+ explicitly; confirm OTG is enabled on the A60). The capture card is not purchased yet; when selecting one, prefer a class-compliant UVC 1.x card with MJPEG 1080p30 support and clean HDMI input from the X‑T30 II. Many cheap cards only reach 30 fps at 1080p. A powered hub or card with PD may be needed for stable capture while charging.
- Performance target: sustained 30 fps at Medium preview on a mid-range phone/tablet; Low is the fallback on slower devices. Overlay windows redraw from the same shared frame, never from separate decoder loops.

### Testing strategy

- Unit tests: Fuji frame header parser, `.cube` parser, scope math, overlay rect math, quality preset mapping.
- UI tests with `DemoSource`: toggles, drag/resize, persistence, permission-denied and disconnected states.
- Manual device checklist with the X‑T30 II: connect, live view at each quality, every control, each scope, LUT, focus check, record, still, reconnect. Protocol property codes found during this pass get written into a per-model manifest.
- Manual UVC checklist with the test capture card, once purchased: plug/unplug, permission flows, mode negotiation, clean HDMI from the X‑T30 II, overlays, preview recording, and source switching back to Wi‑Fi. Until then, UVC behavior is covered only by unit/synthetic-source tests and is explicitly marked unverified on hardware.

### Left to the builder

- Exact PTP property/opcodes for X‑T30 II controls, confirmed on the real camera; start from libfuji's model data and log unknown properties.
- Whether to vendor libfuji source or build it as a separate AAR; both are acceptable.
- Concrete Low/Medium/High values after measuring the camera's live-view modes.
- Recommend a specific capture card to the user (class-compliant UVC, MJPEG 1080p30 preferred) and verify UVC mode once it is purchased.
- Fallback UVC library if `droiduvc` cannot drive the purchased capture card.
- Kotlin/package names, module layout details and UI styling.
