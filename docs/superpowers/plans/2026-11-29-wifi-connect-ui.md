# Wi‑Fi Connect Screen and Full-Screen Monitor Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Replace the silent Wi‑Fi failure path with a manual Camera Wi‑Fi connect screen, then enter a Monitor+-styled full-screen monitor with readable status, compact bars, four-corner scopes, AF overlay, and reconnect handling.

**Architecture:** App navigation moves from a single source picker/shell to three explicit screens: source picker, Camera Wi‑Fi connect, and full-screen monitor. A source-scoped session host owns one `MonitorViewModel`, capture controller, control ViewModel, and frame watchdog so navigation never starts a second frame reader. The connect gate waits for both `Connected` and a first frame before entering the monitor; after entry, a frame watchdog drives a reconnect overlay.

**Tech Stack:** Kotlin, Jetpack Compose, Robolectric Compose tests, coroutines/Flow, existing `:app`, `:camera-core`, `:imaging`, `:monitor` modules.

**Spec:** `docs/superpowers/specs/2026-11-29-wifi-connect-ui-design.md`

## Global Constraints

- `minSdk 30`, `targetSdk 35`, `compileSdk 35`; Java/Kotlin JVM target 17.
- Source selection stays manual: no automatic connect on app launch or on Android Wi‑Fi association.
- Wi‑Fi requires Location on Android 13+ because SSID reads may be redacted; document this in release notes.
- Wi‑Fi PTP/IP targets `192.168.0.1`: control `55740`, events `55741`, MJPEG `55742`; do not change the protocol.
- HDMI/UVC is video-only: camera controls stay hidden and `CameraSource.send()` must never be used for UVC.
- Camera REC is controlled only through the camera-control channel; phone preview recording stays separate and silent by default.
- Quality presets remain local decode/scope caps for X‑T30 II; do not invent camera property opcodes.
- MF stepping stays disabled unless `XT30IIManifest.MF_STEP_OPCODE` is non-null and verified.
- No GPL code is copied or vendored; pinned MIT `petabyt/libfuji`, Apache-2.0 `libpict`, LGPL-2.1 `droiduvc`/libusb notices remain in release packaging.
- Do not delete files, including documented orphans `JpegDecoder` and `FrameRingBuffer`; move removable items to `C:\Users\Djawed\Desktop\safe to delete\` instead.
- Do not run Gradle `clean`; use plain `testDebugUnitTest assembleDebug`.
- Working tree is on `main`; no push/merge/PR occurs until the final release task.

## Review Focus

- **Phone switches away from camera AP / SSID check fails** → connect screen shows the specific error and Retry; pinned in Task 2 by `camera_wifi_screen_shows_error_and_retry`.
- **Camera accepts PTP but sends no live frames** → connect screen stays on `Connected — waiting for live view`, then shows no-preview error after timeout; pinned in Task 1 by `no_frame_timeout_emits_error_only_after_connected`.
- **Camera drops live view after monitor entry** → centered reconnect overlay with Reconnect and Back; pinned in Task 7 by `frame_watchdog_marks_frames_stale_after_timeout`.
- **Letterbox tap or magnifier drag** → no invalid AF command is sent; pinned in Task 5 by `letterbox_tap_sends_no_af_command` and `magnifier_drag_sends_no_af_command`.
- **360dp phone with all monitor controls** → no clipped or unreachable critical control; pinned in Task 4 by `bottom_bar_keeps_critical_controls_reachable_at_360dp`.

---

### Task 1: App navigation state and connect gate

**Files:**
- Create: `app/src/main/java/com/fujimonitor/app/navigation/AppScreen.kt`
- Create: `app/src/main/java/com/fujimonitor/app/connect/CameraConnectGate.kt`
- Test: `app/src/test/java/com/fujimonitor/app/connect/CameraConnectGateTest.kt`

**Interfaces:**
- Consumes: `ConnectionState` and `Flow<ProcessedFrame>` from `camera-core`/`imaging`.
- Produces: `AppScreen` (`SourcePicker`, `CameraConnect`, `Monitor`) and `CameraConnectStatus` (`Setup`, `Connecting`, `WaitingForLiveView`, `Ready`, `Error(message)`), plus `CameraConnectGate.status: StateFlow<CameraConnectStatus>`.

- [x] **Step 1: Write the failing test**

Create `CameraConnectGateTest.kt` using `runTest` and a `TestScope`. Assert:
- `connection = MutableStateFlow(ConnectionState.Disconnected)`, empty frame flow → status starts `Setup`.
- `ConnectionState.Connecting` → `Connecting`.
- `ConnectionState.Connected` → `WaitingForLiveView`.
- A frame emitted after `Connected` → `Ready`.
- `ConnectionState.Error("Camera Wi-Fi is not the active network; join the camera AP manually")` → `Error` with that exact message.
- With timeout `1_000L`, `Connected` and no frame → after `advanceTimeBy(1_001L)` status is `Error("No live view from camera. Check camera output and Wi-Fi connection.")`.
- A frame arriving before `Connected` does not produce `Ready`.

- [x] **Step 2: Run test to verify it fails**

Run: `.\gradlew.bat :app:testDebugUnitTest --tests "com.fujimonitor.app.connect.CameraConnectGateTest" --console=plain --no-daemon`

Expected: FAIL because `CameraConnectGate` and `AppScreen` do not exist.

- [x] **Step 3: Implement `AppScreen` and `CameraConnectGate`**

In `AppScreen.kt`, define the sealed interface and three data objects exactly as listed in Interfaces.

In `CameraConnectGate.kt`, define `CameraConnectStatus` exactly as listed. Define `CameraConnectGate(connection: Flow<ConnectionState>, frames: Flow<ProcessedFrame>, scope: CoroutineScope, noFrameTimeoutMs: Long = 10_000L)` with `val status: StateFlow<CameraConnectStatus>`. Map connection changes to status; start a fresh timeout each time `Connecting`/`Connected` is observed after an error or timeout; cancel it on `Ready`, `Error`, or `Disconnected`; ignore frames until `Connected`. Put the exact no-frame message in `companion object const val NO_FRAME_MESSAGE`.

- [x] **Step 4: Run test to verify it passes**

Run: `.\gradlew.bat :app:testDebugUnitTest --tests "com.fujimonitor.app.connect.CameraConnectGateTest" --console=plain --no-daemon`

Expected: PASS.

- [x] **Step 5: Commit**

```bash
git add app/src/main/java/com/fujimonitor/app/navigation/AppScreen.kt app/src/main/java/com/fujimonitor/app/connect/CameraConnectGate.kt app/src/test/java/com/fujimonitor/app/connect/CameraConnectGateTest.kt
git commit -m "feat: add manual connect screen state gate"
```

---

### Task 2: Camera Wi‑Fi connect screen

**Files:**
- Create: `app/src/main/java/com/fujimonitor/app/connect/CameraConnectScreen.kt`
- Test: `app/src/test/java/com/fujimonitor/app/connect/CameraConnectScreenTest.kt`

**Interfaces:**
- Consumes: `CameraConnectStatus` from Task 1.
- Produces: `@Composable fun CameraConnectScreen(status: CameraConnectStatus, onRetry: () -> Unit, onBack: () -> Unit, modifier: Modifier = Modifier)`.

- [x] **Step 1: Write the failing test**

Create `CameraConnectScreenTest.kt` with `createComposeRule()`. Wrap content in `Box(Modifier.width(360.dp))` so phone width is enforced. Assert:
- `camera_wifi_screen_shows_setup_steps`: nodes with texts `Camera Wi‑Fi`, `Join the camera's FUJIFILM-… network`, `Keep mobile data / "Switch to mobile data" off`, `Approve the pairing prompt on the camera`, `Retry`, and `Back to sources` are displayed when status is `Setup`.
- `camera_wifi_screen_shows_error_and_retry`: status `Error("Camera Wi-Fi is not the active network; join the camera AP manually")` displays that exact message and `Retry`; clicking Retry increments the callback once.
- `camera_wifi_screen_shows_live_view_waiting`: status `WaitingForLiveView` displays `Connected — waiting for live view`.
- `camera_wifi_screen_back_returns_to_sources`: clicking `Back to sources` increments the callback once.

- [x] **Step 2: Run test to verify it fails**

Run: `.\gradlew.bat :app:testDebugUnitTest --tests "com.fujimonitor.app.connect.CameraConnectScreenTest" --console=plain --no-daemon`

Expected: FAIL because `CameraConnectScreen` does not exist.

- [x] **Step 3: Implement `CameraConnectScreen`**

Use MaterialTheme with a dark `Color(0xFF050708)` background, large status card, numbered steps, primary `Retry` button, secondary `Back to sources` button, and the exact status strings from the spec. Map `Setup` to `Waiting — turn off mobile data if the phone leaves the camera network`, `Connecting` to `Connecting…`, `WaitingForLiveView` to `Connected — waiting for live view`, `Ready` to `Live view ready`, and `Error(message)` to `Error: $message`. Keep the status text at least 18sp and centered.

- [x] **Step 4: Run test to verify it passes**

Run: `.\gradlew.bat :app:testDebugUnitTest --tests "com.fujimonitor.app.connect.CameraConnectScreenTest" --console=plain --no-daemon`

Expected: PASS.

- [x] **Step 5: Commit**

```bash
git add app/src/main/java/com/fujimonitor/app/connect/CameraConnectScreen.kt app/src/test/java/com/fujimonitor/app/connect/CameraConnectScreenTest.kt
git commit -m "feat: add camera wifi connect screen"
```

---

### Task 3: Navigation and source-scoped session host

**Files:**
- Create: `app/src/main/java/com/fujimonitor/app/session/MonitorSessionHost.kt`
- Modify: `app/src/main/java/com/fujimonitor/app/MainActivity.kt`
- Modify: `app/src/test/java/com/fujimonitor/app/AppShellTest.kt`

**Interfaces:**
- Consumes: `AppScreen`, `CameraConnectGate`, `CameraConnectScreen`, `MonitorScreen` from later Task 4. Until Task 4 lands, keep the existing `MonitorScreen` call inside the host and update it in Task 4.
- Produces: `internal @Composable fun FujiMonitorApp(switcher: SourceSwitcher, store: OverlayLayoutStore, screenOnPreference: ScreenOnSessionController, initialScreen: AppScreen = AppScreen.SourcePicker, ...callbacks...)`, and `MonitorSessionHost(...)`.

- [x] **Step 1: Write the failing test**

Update `AppShellTest.kt` to assert:
- `source_picker_is_visible_at_launch`: existing picker texts still displayed.
- `camera_connect_screen_is_visible_when_navigated`: set `FujiMonitorApp(initialScreen = AppScreen.CameraConnect, ...)` with a `DemoSource` switcher and assert `Camera Wi‑Fi` is displayed.
- `monitor_button_returns_to_source_picker`: from `initialScreen = AppScreen.CameraConnect`, click `Back to sources` and assert `Fuji Monitor` is displayed.

- [x] **Step 2: Run test to verify it fails**

Run: `.\gradlew.bat :app:testDebugUnitTest --tests "com.fujimonitor.app.AppShellTest" --console=plain --no-daemon`

Expected: FAIL because `FujiMonitorApp` and `AppScreen` wiring do not exist.

- [x] **Step 3: Implement `MonitorSessionHost` and refactor `MainActivity`**

In `MonitorSessionHost.kt`, define a composable that takes `source`, `store`, `screen`, `connection`, `captureDirectory`, `onRetry`, `onLiveViewReady`, `onBackToSources`, and `onStopSession`. It creates one `SourceViewModelStoreOwner`, `MonitorViewModel`, `ControlViewModel`, `PreviewCaptureController`, and `CameraConnectGate` keyed by `source`; disposes them in `DisposableEffect`; renders `CameraConnectScreen` when `screen == AppScreen.CameraConnect` and `MonitorScreen` otherwise. Pass `cameraControls` as a composable slot containing `ControlPanel(controlViewModel)` only when `controlViewModel.controlsAvailable`. Use `monitorViewModel.frames` as the gate's frame flow.

In `MainActivity.kt`, extract the body of `setContent` into `internal fun FujiMonitorApp(...)` with `initialScreen`. Add `var screen by remember { mutableStateOf(initialScreen) }`. Wi‑Fi permission grant creates `WifiFujiSource`, calls `switcher.switch`, starts the session, and sets `screen = AppScreen.CameraConnect`; UVC and Demo go directly to `AppScreen.Monitor`. Keep `LaunchedEffect(source, sessionActive)` for the single `source.connect()` call. Back from connect and reconnect-overlay Back call `stopSession()` and set `screen = AppScreen.SourcePicker`. Gate `Ready` sets `screen = AppScreen.Monitor`. Remove the old `trailingControls` block and the always-visible `ControlPanel`.

- [x] **Step 4: Run test to verify it passes**

Run: `.\gradlew.bat :app:testDebugUnitTest --tests "com.fujimonitor.app.AppShellTest" --console=plain --no-daemon`

Expected: PASS.

- [x] **Step 5: Commit**

```bash
git add app/src/main/java/com/fujimonitor/app/session/MonitorSessionHost.kt app/src/main/java/com/fujimonitor/app/MainActivity.kt app/src/test/java/com/fujimonitor/app/AppShellTest.kt
git commit -m "feat: wire manual connect navigation"
```

---

### Task 4: Full-screen Monitor+ chrome

**Files:**
- Create: `app/src/main/java/com/fujimonitor/app/ui/MonitorPalette.kt`
- Create: `app/src/main/java/com/fujimonitor/app/ui/MonitorTestTags.kt`
- Modify: `app/src/main/java/com/fujimonitor/app/monitor/MonitorScreen.kt`
- Modify: `app/src/test/java/com/fujimonitor/app/monitor/MonitorToolBarTest.kt`

**Interfaces:**
- Consumes: `MonitorViewModel`, `ConnectionState`, `PreviewCaptureActions`, `ToolId`, `QualityPreset`.
- Produces: `MonitorScreen(viewModel, modifier, status: ConnectionState, capture: PreviewCaptureActions, onRetry: () -> Unit, onBackToSources: () -> Unit, cameraControls: (@Composable () -> Unit)? = null, frameStale: Boolean = false)`, `MonitorTopBar`, `MonitorBottomBar`, and test tags.

- [x] **Step 1: Write the failing test**

Replace `MonitorToolBarTest.kt` contents with tests using `createComposeRule()` at `Modifier.width(360.dp)`:
- `bottom_bar_keeps_critical_controls_reachable_at_360dp`: render `MonitorBottomBar` at 360dp and assert tags `rec-button`, `grab-button`, `quality-button`, `reset-tc-button`, `tools-button`, `lut-button`, and `cam-button` exist. Click `cam-button` once and assert callback.
- `top_bar_shows_status_and_timecode`: render `MonitorTopBar(status = ConnectionState.Error("Camera Wi-Fi is not the active network; join the camera AP manually"), timecode = "01:02:14:07")` and assert both are displayed.
- `camera_controls_are_hidden_until_cam_tapped`: render `MonitorScreen` with `cameraControls = { Text("Camera controls") }`; assert `Camera controls` does not exist; click `cam-button`; assert it exists.
- `reconnect_overlay_is_visible_when_frames_are_stale`: render `MonitorScreen(frameStale = true)` and assert `reconnect-overlay`, `Reconnect`, and `Back to sources` are displayed; click Reconnect once.
- Keep a test that `reset-tc-button` invokes the callback and quality selection still works.

- [x] **Step 2: Run test to verify it fails**

Run: `.\gradlew.bat :app:testDebugUnitTest --tests "com.fujimonitor.app.monitor.*" --console=plain --no-daemon`

Expected: FAIL because new signatures, tags, and composables do not exist.

- [x] **Step 3: Implement palette, tags, and full-screen chrome**

In `MonitorPalette.kt`, define `object MonitorPalette` with `Color` constants: `Background = 0xFF050708`, `Panel = 0xC80A0E12`, `Border = 0xFF38404A`, `Text = 0xFFDBE3EC`, `Muted = 0xFF8FA3B6`, `Rec = 0xFFE5484D`, `Live = 0xFF78D58B`, `Wave = 0xFFFFB454`, `Vector = 0xFF8FD694`.

In `MonitorTestTags.kt`, define `object MonitorTestTags` with string constants `TOP_BAR = "top-bar"`, `BOTTOM_BAR = "bottom-bar"`, `REC = "rec-button"`, `GRAB = "grab-button"`, `QUALITY = "quality-button"`, `RESET_TC = "reset-tc-button"`, `TOOLS = "tools-button"`, `LUT = "lut-button"`, `CAM = "cam-button"`, `RECONNECT_OVERLAY = "reconnect-overlay"`, `AF_BOX = "af-box"`, `PREVIEW = "preview"`, `CAPTURE_STATUS = "capture-status"`, and `PREVIEW_REC = "preview-rec-button"`.

In `MonitorScreen.kt`, remove `MonitorToolBar`/the outer `Column` toolbar row. Root becomes `Box(Modifier.fillMaxSize().background(MonitorPalette.Background))`. Keep `MonitorSurface` behind and tool windows above. Add `MonitorTopBar` as a thin translucent top overlay and `MonitorBottomBar` as a horizontally scrollable bottom overlay using compact 38–42dp buttons, uppercase 10sp labels, `FontFamily.Monospace` timecode, and `Modifier.testTag(...)`. Map `ConnectionState` to short status text (`LIVE`, `RECONNECT`, `ERROR`) and color. `cam-button` toggles the `cameraControls` slot in an overlay. `frameStale = true` shows `MonitorReconnectOverlay` centered with `Reconnect` and `Back to sources`. Keep existing capture, LUT, quality, reset, and tool toggle callbacks wired to the new bar. Single tap sets AF without hiding chrome; double tap toggles chrome; chrome fades after 3 seconds and any preview touch brings it back. Hide `Cam` and camera `REC` when `cameraControlsAvailable == false`, and surface `CaptureUiState.status/error` in the monitor.

- [x] **Step 4: Run test to verify it passes**

Run: `.\gradlew.bat :app:testDebugUnitTest --tests "com.fujimonitor.app.monitor.*" --console=plain --no-daemon`

Expected: PASS.

- [x] **Step 5: Commit**

```bash
git add app/src/main/java/com/fujimonitor/app/ui/MonitorPalette.kt app/src/main/java/com/fujimonitor/app/ui/MonitorTestTags.kt app/src/main/java/com/fujimonitor/app/monitor/MonitorScreen.kt app/src/test/java/com/fujimonitor/app/monitor/MonitorToolBarTest.kt
git commit -m "feat: add full-screen monitor chrome"
```

---

### Task 5: Full-screen AF and magnifier gesture routing

**Files:**
- Modify: `app/src/main/java/com/fujimonitor/app/monitor/MonitorScreen.kt`
- Test: `app/src/test/java/com/fujimonitor/app/monitor/MonitorGestureTest.kt`

**Interfaces:**
- Consumes: `MonitorViewModel.onTap(point, frameRect)`, `moveMagnifierCrop(offset)`, `FrameGeometry.mapPoint`, `Rect`, `MonitorTestTags.AF_BOX`.
- Produces: a visible corners-only AF box in the preview overlay and unchanged `onTap` semantics.

- [x] **Step 1: Write the failing test**

Create `MonitorGestureTest.kt`:
- `letterbox_tap_sends_no_af_command`: construct `DemoSource(25)`, `MonitorViewModel`, call `onTap(Offset(-10f, 100f), Rect(100f, 100f, 500f, 400f))`, advance coroutines, assert `source.commands` is empty.
- `inside_tap_sends_one_af_command`: call `onTap(Offset(200f, 200f), Rect(100f, 100f, 500f, 400f))`, assert exactly one `CameraCommand.SetAFPoint` with normalized coordinates in `0f..1f`.
- `magnifier_drag_sends_no_af_command`: call `moveMagnifierCrop(Offset(0.4f, 0.6f))`, assert `uiState.value.magnifierCrop == Offset(0.4f, 0.6f)` and `source.commands` is empty.
- `af_box_is_displayed_in_full_screen_preview`: render `MonitorScreen` at 360dp with a `DemoSource` ViewModel and assert node with tag `af-box` exists.

- [x] **Step 2: Run test to verify it fails**

Run: `.\gradlew.bat :app:testDebugUnitTest --tests "com.fujimonitor.app.monitor.MonitorGestureTest" --console=plain --no-daemon`

Expected: FAIL because the AF box tag/drawing does not exist and/or imports are missing.

- [x] **Step 3: Implement AF overlay drawing**

In `MonitorScreen.kt`, draw a `Canvas` or four small `Box` corner strokes at `uiState.magnifierCrop`-independent AF position stored in state (add `afPoint: Offset = Offset(0.5f, 0.5f)` to `MonitorUiState`, updated by a new `viewModel.setAfPoint(point)` called from `onTap` only when inside the frame). Tag the box with `MonitorTestTags.AF_BOX`. Do not change `onTap`'s letterbox guard or its no-op when `controlsAvailable == false`. Ensure magnifier drag continues to call only `moveMagnifierCrop`.

- [x] **Step 4: Run test to verify it passes**

Run: `.\gradlew.bat :app:testDebugUnitTest --tests "com.fujimonitor.app.monitor.MonitorGestureTest" --console=plain --no-daemon`

Expected: PASS.

- [x] **Step 5: Commit**

```bash
git add app/src/main/java/com/fujimonitor/app/monitor/MonitorScreen.kt app/src/main/java/com/fujimonitor/app/monitor/MonitorViewModel.kt app/src/test/java/com/fujimonitor/app/monitor/MonitorGestureTest.kt
git commit -m "feat: add full-screen AF overlay gestures"
```

---

### Task 6: Vectorscope and four-corner scope defaults

**Files:**
- Create: `imaging/src/main/java/com/fujimonitor/imaging/scope/VectorscopeData.kt`
- Modify: `imaging/src/main/java/com/fujimonitor/imaging/scope/ScopeCalculator.kt`
- Modify: `monitor/src/main/java/com/fujimonitor/monitor/overlay/ToolWindowState.kt`
- Modify: `app/src/main/java/com/fujimonitor/app/monitor/MonitorViewModel.kt`
- Modify: `app/src/main/java/com/fujimonitor/app/monitor/MonitorScreen.kt`
- Test: `imaging/src/test/java/com/fujimonitor/imaging/scope/VectorscopeTest.kt`

**Interfaces:**
- Consumes: `PreviewFrame`, `ScopeSnapshot`, `ToolId`, `OverlayLimits`.
- Produces: `VectorscopeData`, `ScopeCalculator.vectorscope(frame): VectorscopeData`, `ToolId.VECTORSCOPE`, `ScopeSnapshot.vectorscope`, and corner default placements.

- [x] **Step 1: Write the failing test**

Create `VectorscopeTest.kt` with `PreviewFrame(Size(4, 4), IntArray(16) { ... }, 0L, 25f)` using pure red, green, blue, and grey pixels:
- `vectorscope_counts_red_green_blue_clusters`: assert the returned data has non-zero bins in the expected red, green, and blue quadrants and a near-centre bin for grey.
- `vectorscope_accepts_empty_frame`: a zero-filled frame returns data with all bins zero.

- [x] **Step 2: Run test to verify it fails**

Run: `.\gradlew.bat :imaging:testDebugUnitTest --tests "com.fujimonitor.imaging.scope.VectorscopeTest" --console=plain --no-daemon`

Expected: FAIL because `VectorscopeData` and `ScopeCalculator.vectorscope` do not exist.

- [x] **Step 3: Implement vectorscope data, calculator, ToolId, and defaults**

Define `VectorscopeData(val bins: IntArray, val size: Int)` with `size = 64` and `bins = IntArray(64 * 64)`. Compute U/V from each pixel's RGB (`u = -0.169R - 0.331G + 0.5B`, `v = 0.5R - 0.419G - 0.081B`), map to a 64×64 grid, increment the bin. Add `VECTORSCOPE` to `ToolId`. Add `vectorscope: VectorscopeData? = null` to `ScopeSnapshot` and compute it in `MonitorViewModel.scopes` only when its window is visible. Add `VectorscopeCanvas` in `MonitorScreen.kt` drawing non-zero bins as small points using `MonitorPalette.Vector`.

Update `MonitorViewModel.defaultWindows()` so `WAVEFORM`, `HISTOGRAM`, `PARADE`, and `VECTORSCOPE` start `visible = true` with corner placements: waveform `(0.02f, 0.10f, 0.28f, 0.18f)`, histogram `(0.70f, 0.10f, 0.28f, 0.18f)`, parade `(0.02f, 0.70f, 0.28f, 0.18f)`, vectorscope `(0.70f, 0.70f, 0.28f, 0.18f)`. Keep all other tools initially hidden.

- [x] **Step 4: Run test to verify it passes**

Run: `.\gradlew.bat :imaging:testDebugUnitTest --tests "com.fujimonitor.imaging.scope.VectorscopeTest" --console=plain --no-daemon`

Expected: PASS.

- [x] **Step 5: Commit**

```bash
git add imaging/src/main/java/com/fujimonitor/imaging/scope/VectorscopeData.kt imaging/src/main/java/com/fujimonitor/imaging/scope/ScopeCalculator.kt monitor/src/main/java/com/fujimonitor/monitor/overlay/ToolWindowState.kt app/src/main/java/com/fujimonitor/app/monitor/MonitorViewModel.kt app/src/main/java/com/fujimonitor/app/monitor/MonitorScreen.kt imaging/src/test/java/com/fujimonitor/imaging/scope/VectorscopeTest.kt
git commit -m "feat: add vectorscope and corner scope defaults"
```

---

### Task 7: Runtime frame watchdog and reconnect overlay wiring

**Files:**
- Create: `app/src/main/java/com/fujimonitor/app/monitor/FrameWatchdog.kt`
- Test: `app/src/test/java/com/fujimonitor/app/monitor/FrameWatchdogTest.kt`
- Modify: `app/src/main/java/com/fujimonitor/app/session/MonitorSessionHost.kt`

**Interfaces:**
- Consumes: `Flow<ProcessedFrame>` from `MonitorViewModel.frames`, `CoroutineScope`.
- Produces: `FrameWatchdog(frames, scope, timeoutMs = 3_000L)` with `val stale: StateFlow<Boolean>`; wired `frameStale` into `MonitorScreen`.

- [x] **Step 1: Write the failing test**

Create `FrameWatchdogTest.kt` using `runTest` and `MutableSharedFlow<ProcessedFrame>()`:
- `frame_watchdog_starts_fresh`: initial `stale.value == false`.
- `frame_watchdog_marks_frames_stale_after_timeout`: after `advanceTimeBy(3_001L)` with no frames, `stale.value == true`.
- `fresh_frame_clears_stale_state`: emit a frame after stale, assert `stale.value == false`.
- `timeout_restarts_after_each_frame`: emit a frame, advance `2_999L`, assert not stale; advance `2L`, assert stale.

- [x] **Step 2: Run test to verify it fails**

Run: `.\gradlew.bat :app:testDebugUnitTest --tests "com.fujimonitor.app.monitor.FrameWatchdogTest" --console=plain --no-daemon`

Expected: FAIL because `FrameWatchdog` does not exist.

- [x] **Step 3: Implement and wire `FrameWatchdog`**

Define `FrameWatchdog` to collect `frames`, set `stale = false` on each frame, and launch a timeout that sets `stale = true` after `timeoutMs` of silence; cancel/restart the timeout on every frame. In `MonitorSessionHost.kt`, create `FrameWatchdog(monitorViewModel.frames, viewModelScope-like host scope)` keyed by `source` and pass `frameStale = watchdog.stale.collectAsState().value` to `MonitorScreen`. Reconnect callback calls `source.disconnect()` then `source.connect()` on IO before returning to `AppScreen.CameraConnect` for Wi‑Fi or staying in `Monitor` for UVC/Demo.

- [x] **Step 4: Run test to verify it passes**

Run: `.\gradlew.bat :app:testDebugUnitTest --tests "com.fujimonitor.app.monitor.FrameWatchdogTest" --console=plain --no-daemon`

Expected: PASS.

- [x] **Step 5: Commit**

```bash
git add app/src/main/java/com/fujimonitor/app/monitor/FrameWatchdog.kt app/src/main/java/com/fujimonitor/app/session/MonitorSessionHost.kt app/src/test/java/com/fujimonitor/app/monitor/FrameWatchdogTest.kt
git commit -m "feat: detect live view loss and offer reconnect"
```

---

### Task 8: Verification, version bump, and release asset

**Files:**
- Modify: `app/build.gradle.kts`
- Modify: `docs/superpowers/specs/2026-11-29-wifi-connect-ui-design.md` verification status section
- Modify: `.superpowers/sdd/2026-11-27-fuji-wifi-monitor/progress.md` delivery ledger

**Interfaces:**
- Consumes: green build from Tasks 1–7.
- Produces: APK `app/build/outputs/apk/debug/app-debug.apk`, GitHub release `v0.1.1-debug`, updated ledger.

- [x] **Step 1: Bump version and write release notes**

Set `versionCode = 2` and `versionName = "0.1.1"` in `app/build.gradle.kts`. Add a release-notes section to the spec's Verification area stating: manual Wi‑Fi connect screen, full-screen Monitor+-style UI, four-corner scopes including vectorscope, AF box/gestures, frame-loss reconnect, and the Android 13+ Location requirement.

- [x] **Step 2: Run full verification**

Run: `.\gradlew.bat testDebugUnitTest assembleDebug --console=plain --no-daemon`

Expected: `BUILD SUCCESSFUL`, exit `0`, zero test failures/errors. Record aggregated XML counts in the ledger.

- [x] **Step 3: Commit version and documentation updates**

```bash
git add app/build.gradle.kts docs/superpowers/specs/2026-11-29-wifi-connect-ui-design.md .superpowers/sdd/2026-11-27-fuji-wifi-monitor/progress.md
git commit -m "chore: prepare v0.1.1 debug release"
```

- [ ] **Step 4: Create GitHub release and upload APK**

Using the existing GitHub API credential from Git Credential Manager, create tag `v0.1.1-debug` on `main`, upload `app-debug.apk` as the release asset, and verify the download URL returns HTTP 200 with the expected byte count. Include the SHA-256 in release notes and ledger.

- [ ] **Step 5: Report final links**

Return the repo link, release link, direct APK link, verification summary, and the manual phone checklist to the user. Do not push or merge any additional branches.

---

## Self-Review Notes

- Spec coverage: manual picker launch (Task 3), connect screen status/steps/retry/back (Tasks 1–3), first-frame gate (Task 1), no-preview error (Task 1), full-screen Monitor+ chrome (Task 4), four-corner scopes + vectorscope (Task 6), AF/magnifier routing (Task 5), runtime frame loss/reconnect (Task 7), control reachability (Task 4), release/APK (Task 8).
- Type consistency: `AppScreen`, `CameraConnectStatus`, `CameraConnectGate`, `MonitorScreen`, `MonitorTopBar`, `MonitorBottomBar`, `FrameWatchdog`, `VectorscopeData`, and `MonitorTestTags` names are used consistently across tasks.
- Review Focus coverage: each listed failure mode has a dedicated test in its owning task.

## Post-implementation review fixes

- Critical: `CameraConnectGate` now clears `sawConnected` on `Connecting`/`Error`, so retry after a no-frame timeout accepts a new `Connected` and first frame. `MainActivity.reconnectSource()` disconnects before exactly one `connect()` and reuses one callback for Retry and Reconnect.
- Important: `MainActivity` calls `enableEdgeToEdge()` with transparent dark system bars; `MonitorScreen` hides chrome after 3 seconds, restores it on touch, and toggles it only on double tap; HDMI/UVC hides `Cam` and camera `REC`; phone capture status/error is visible in the monitor.
- Minor: vectorscope comment corrected and points batched; AF box has a centre tick; focus magnifier has a crosshair; this plan and the design spec are committed with the release.

## Verification

- Targeted red/green tests covered the retry gate, one-connect retry, edge-to-edge window, overlay gestures, video-only controls, and capture feedback.
- Final gate: `.\gradlew.bat testDebugUnitTest assembleDebug --console=plain --no-daemon`; aggregate XML counts and APK hash are recorded in `.superpowers/sdd/2026-11-27-fuji-wifi-monitor/progress.md`.
