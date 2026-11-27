# Fuji Wi‑Fi Monitor Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Build an Android live monitor for the Fujifilm X‑T30 II with Wi‑Fi live view and full camera control, HDMI/UVC live view, floating exposure/focus tools, guides, LUT, timecode, preview recording and still grabs.

**Architecture:** Four Gradle modules. `camera-core` exposes one `CameraSource` interface that delivers decoded `PreviewFrame`s plus a camera-command API; Wi‑Fi (libfuji JNI), UVC (droiduvc) and Demo implementations share it. `imaging` owns frame parsing, scopes, LUT/pixel processing, recording and stills. `monitor` renders one shared frame on an OpenGL surface and hosts draggable Compose overlay windows. `app` wires permissions, foreground service, settings, control UI and source switching.

**Tech Stack:** Kotlin, Jetpack Compose, coroutines/Flow, OpenGL ES 3.0, MediaCodec/MediaMuxer, NDK/CMake with pinned MIT `petabyt/libfuji`, `droiduvc` for UVC, JUnit4 + Robolectric + Compose UI tests, Gradle version catalog.

**Spec:** `docs/superpowers/specs/2026-11-27-fuji-wifi-monitor-design.md`

## Global Constraints

- Android only; iOS is out of scope.
- `minSdk 30` (Android 11), `targetSdk 35`; Kotlin + Jetpack Compose; NDK only for the libfuji JNI layer.
- Use `petabyt/libfuji` at a pinned commit (MIT). Do not copy code from `petabyt/fudge` (GPLv3).
- Test camera is the Fujifilm X‑T30 II only; the app must work with the real camera, with `DemoSource` retained for UI tests.
- Wi‑Fi PTP/IP: `192.168.0.1`, TCP `55740` control, `55741` events, `55742` MJPEG; frames carry an 18-byte Fuji header.
- HDMI/UVC is video-only: `controlsAvailable = false`, all camera/focus control UI hidden in that mode.
- UVC uses `droiduvc` with MJPEG preferred and YUYV fallback; MJPEG 1080p30 class-compliant cards are the recommendation; no capture card is purchased yet, so hardware validation is deferred and explicitly marked unverified until one arrives.
- All monitoring tools run on frames from either source; scopes always analyze the clean decoded frame.
- Display order: LUT → zebra/peaking → grid/aspect guides → timecode. False color replaces LUT, never stacks with it.
- Timecode is app-generated, frame-based `HH:MM:SS:FF`, non-drop-frame, following camera fps (25/50 fps primary), free-running from `00:00:00:00` with a reset button; camera REC does not reset it; no jam-sync claim.
- REC button starts/stops the **camera's** recording only. Phone-side preview recording is a separate silent MP4/H.264 option, clean frame by default.
- Tap on main feed sets AF; focus-check magnifier follows that point; dragging inside the magnifier moves the crop only.
- Phone screen stays on during an active session via a user-toggleable screen-on flag.
- Performance target: sustained 30 fps at Medium preview on a mid-range device; Low is the fallback.
- Test devices: Realme 9 Pro+ (primary, Android 12+, USB‑C OTG) and Samsung Galaxy A60 (secondary; officially max Android 11, so `minSdk 30` requires it to be on Android 11).

## Review Focus

- Real-camera Wi‑Fi handshake failure or first-time pairing rejection → clear error and reconnect button, no silent retries. Test: `WifiFujiSourceTest.handshake_failure_emits_error_state` (Task 11).
- Timecode rollover at 25 and 50 fps → correct `HH:MM:SS:FF`, no frame `24` at 25 fps, reset works. Test: `TimecodeTest.formats_25_and_50_fps_rollover` (Task 7).
- UVC hot-plug / USB permission denial → source list refreshes and an error is shown, no crash. Test: `UvcSourceTest.permission_denied_emits_error` (Task 12).
- REC semantics → camera REC and phone preview recording are independent; stopping camera REC must not stop the phone file. Test: `RecordingControllerTest.camera_rec_and_preview_rec_are_independent` (Task 10).
- Scopes with LUT/false color active → waveform/histogram/parade values are unchanged because they read the clean frame. Test: `RenderPipelineTest.scopes_use_clean_frame_with_lut_and_false_color` (Task 6).

---

## File Structure

```text
D:/monitor app/
├── settings.gradle.kts
├── build.gradle.kts
├── gradle.properties
├── gradle/libs.versions.toml
├── app/
│   ├── build.gradle.kts
│   └── src/
│       ├── main/AndroidManifest.xml
│       ├── main/java/com/fujimonitor/app/{MonitorApp,MainActivity}.kt
│       ├── main/java/com/fujimonitor/app/monitor/{MonitorScreen,MonitorViewModel}.kt
│       ├── main/java/com/fujimonitor/app/control/{ControlPanel,ControlViewModel}.kt
│       ├── main/java/com/fujimonitor/app/session/{MonitorService,SourceSwitcher}.kt
│       └── test/java/com/fujimonitor/app/... (Robolectric + unit tests)
├── camera-core/
│   ├── build.gradle.kts
│   └── src/
│       ├── main/cpp/{CMakeLists.txt,fuji_jni.cpp}
│       ├── main/java/com/fujimonitor/core/{PreviewFrame,CameraSource,ConnectionState,SourceCapabilities,QualityPreset,SourceType,CameraProperty,PropertyValue,CameraCommand}.kt
│       ├── main/java/com/fujimonitor/core/demo/DemoSource.kt
│       ├── main/java/com/fujimonitor/core/wifi/{FujiNative,WifiConnector,WifiFujiSource,XT30IIManifest}.kt
│       ├── main/java/com/fujimonitor/core/uvc/{UvcSource,UsbPermissionRequester}.kt
│       └── test/java/com/fujimonitor/core/... (unit tests)
├── imaging/
│   ├── build.gradle.kts
│   └── src/
│       ├── main/java/com/fujimonitor/imaging/frame/{FujiFrameHeader,JpegDecoder,FrameRingBuffer}.kt
│       ├── main/java/com/fujimonitor/imaging/scope/{ScopeData,ScopeCalculator}.kt
│       ├── main/java/com/fujimonitor/imaging/lut/{CubeLut,CubeLutParser}.kt
│       ├── main/java/com/fujimonitor/imaging/tools/{FalseColor,Zebra,FocusPeaking}.kt
│       ├── main/java/com/fujimonitor/imaging/pipeline/RenderPipeline.kt
│       ├── main/java/com/fujimonitor/imaging/recording/{Encoder,MediaCodecEncoder,PreviewRecorder,StillGrabber}.kt
│       └── test/java/com/fujimonitor/imaging/... (unit tests)
├── monitor/
│   ├── build.gradle.kts
│   └── src/
│       ├── main/java/com/fujimonitor/monitor/render/{FrameGeometry,GlFrameRenderer,MonitorSurface}.kt
│       ├── main/java/com/fujimonitor/monitor/timecode/Timecode.kt
│       ├── main/java/com/fujimonitor/monitor/overlay/{GuideLayer,ToolWindow,ToolWindowState,OverlayLayoutStore}.kt
│       └── test/java/com/fujimonitor/monitor/... (unit tests)
└── docs/superpowers/{specs,plans}/... (spec and this plan)
```

Package root for all modules is `com.fujimonitor`.

---

### Task 1: Gradle scaffold and app shell

**Files:**
- Create: `settings.gradle.kts`, `build.gradle.kts`, `gradle.properties`, `gradle/libs.versions.toml`
- Create: `app/build.gradle.kts`, `camera-core/build.gradle.kts`, `imaging/build.gradle.kts`, `monitor/build.gradle.kts`
- Create: `app/src/main/AndroidManifest.xml`, `app/src/main/java/com/fujimonitor/app/MonitorApp.kt`, `app/src/main/java/com/fujimonitor/app/MainActivity.kt`
- Test: `app/src/test/java/com/fujimonitor/app/AppShellTest.kt`

**Interfaces:**
- Consumes: nothing.
- Produces: Gradle modules `:app`, `:camera-core`, `:imaging`, `:monitor`; `applicationId = "com.fujimonitor.app"`; `minSdk = 30`, `targetSdk = 35`.

- [ ] **Step 1: Write the failing test**

```kotlin
@RunWith(RobolectricTestRunner::class)
class AppShellTest {
    @Test fun source_picker_is_visible() {
        val activity = Robolectric.buildActivity(MainActivity::class.java).setup().get()
        onView(withText("Fuji Monitor")).check(matches(isDisplayed()))
        onView(withText("Wi‑Fi")).check(matches(isDisplayed()))
        onView(withText("HDMI / UVC")).check(matches(isDisplayed()))
        onView(withText("Demo")).check(matches(isDisplayed()))
    }
}
```

- [ ] **Step 2: Run test to verify it fails**

Run: `./gradlew :app:testDebugUnitTest --tests "*AppShellTest"`
Expected: FAIL — `MainActivity` and modules do not exist yet.

- [ ] **Step 3: Implement the scaffold**

Create the four modules, version catalog (AGP, Kotlin, Compose BOM, coroutines, Robolectric, JUnit4, kotlinx-serialization, droiduvc), AndroidManifest with `INTERNET`, `ACCESS_WIFI_STATE`, `ACCESS_FINE_LOCATION`, `NEARBY_WIFI_DEVICES`, `CAMERA`, `USB_DEVICE`, `FOREGROUND_SERVICE`, `WAKE_LOCK`, and a `MainActivity` hosting a Compose screen with the title and three source buttons. Compose test dependencies use `debugImplementation` for the manifest and `testImplementation` for Robolectric/Compose assertions.

- [ ] **Step 4: Run test to verify it passes**

Run: `./gradlew :app:testDebugUnitTest --tests "*AppShellTest"`
Expected: PASS.

- [ ] **Step 5: Verify debug assemble**

Run: `./gradlew :app:assembleDebug`
Expected: BUILD SUCCESSFUL.

- [ ] **Step 6: Commit**

```bash
git init
git add .
git commit -m "feat: scaffold Android monitor project and source picker shell"
```

---

### Task 2: Core camera model and demo source

**Files:**
- Create: `camera-core/src/main/java/com/fujimonitor/core/PreviewFrame.kt`
- Create: `camera-core/src/main/java/com/fujimonitor/core/CameraSource.kt`
- Create: `camera-core/src/main/java/com/fujimonitor/core/ConnectionState.kt`
- Create: `camera-core/src/main/java/com/fujimonitor/core/SourceCapabilities.kt`
- Create: `camera-core/src/main/java/com/fujimonitor/core/{QualityPreset,SourceType,CameraProperty,PropertyValue,CameraCommand}.kt`
- Create: `camera-core/src/main/java/com/fujimonitor/core/demo/DemoSource.kt`
- Test: `camera-core/src/test/java/com/fujimonitor/core/demo/DemoSourceTest.kt`

**Interfaces:**
- Consumes: nothing.
- Produces:

```kotlin
enum class QualityPreset { LOW, MEDIUM, HIGH }
enum class SourceType { WIFI, UVC, DEMO }
data class Size(val width: Int, val height: Int)
data class PreviewFrame(val size: Size, val pixels: IntArray, val timestampUs: Long, val frameRate: Float)
sealed interface ConnectionState { data object Disconnected : ConnectionState; data object Connecting : ConnectionState; data object Connected : ConnectionState; data class Error(val message: String) : ConnectionState }
data class SourceCapabilities(val controlsAvailable: Boolean, val supportedQualities: List<QualityPreset>, val fps: Float)
enum class CameraProperty { APERTURE, SHUTTER, ISO, WHITE_BALANCE, FILM_SIMULATION }
data class PropertyValue(val raw: String, val label: String)
sealed interface CameraCommand {
    data object Shutter : CameraCommand
    data object RecordStart : CameraCommand
    data object RecordStop : CameraCommand
    data class SetAFPoint(val x: Float, val y: Float) : CameraCommand
    data class FocusStep(val steps: Int) : CameraCommand
    data class SetProperty(val property: CameraProperty, val value: PropertyValue) : CameraCommand
}
interface CameraSource {
    val type: SourceType
    val capabilities: SourceCapabilities
    val frames: Flow<PreviewFrame>
    val connectionState: Flow<ConnectionState>
    val propertyEvents: Flow<CameraProperty>
    suspend fun connect(): Result<Unit>
    fun disconnect()
    suspend fun setQuality(preset: QualityPreset): Result<Unit>
    suspend fun send(command: CameraCommand): Result<Unit>
    suspend fun readProperties(): Map<CameraProperty, PropertyValue>
}
```

- [ ] **Step 1: Write the failing test**

```kotlin
@Test fun demo_source_emits_frames_and_fake_properties() = runTest {
    val source = DemoSource(fps = 25)
    source.connect()
    val frames = source.frames.take(3).toList()
    assertEquals(25f, frames.first().frameRate)
    assertEquals(Size(640, 360), frames.first().size)
    assertEquals(PropertyValue("F8", "f/8"), source.readProperties()[CameraProperty.APERTURE])
    assertTrue(source.send(CameraCommand.Shutter).isSuccess)
    source.disconnect()
}
```

- [ ] **Step 2: Run test to verify it fails**

Run: `./gradlew :camera-core:testDebugUnitTest --tests "*DemoSourceTest"`
Expected: FAIL — classes do not exist yet.

- [ ] **Step 3: Implement the model and `DemoSource`**

`DemoSource` generates a synthetic gradient into `IntArray` at the requested fps using `flow { ... }`, emits `Connecting` then `Connected`, records received commands in a public `commands: MutableList<CameraCommand>` for assertions, and reports `controlsAvailable = true` so control UI can be exercised without hardware. Its fake properties are `APERTURE = PropertyValue("F8", "f/8")`, `SHUTTER = PropertyValue("1/250", "1/250")`, `ISO = PropertyValue("400", "400")`, `WHITE_BALANCE = PropertyValue("5500K", "Daylight")`, `FILM_SIMULATION = PropertyValue("PROVIA", "PROVIA/Standard")`.

- [ ] **Step 4: Run test to verify it passes**

Run: `./gradlew :camera-core:testDebugUnitTest --tests "*DemoSourceTest"`
Expected: PASS.

- [ ] **Step 5: Commit**

```bash
git add camera-core
git commit -m "feat: add camera source model and demo source"
```

---

### Task 3: Frame parsing and decode pipeline

**Files:**
- Create: `imaging/src/main/java/com/fujimonitor/imaging/frame/FujiFrameHeader.kt`
- Create: `imaging/src/main/java/com/fujimonitor/imaging/frame/JpegDecoder.kt`
- Create: `imaging/src/main/java/com/fujimonitor/imaging/frame/FrameRingBuffer.kt`
- Test: `imaging/src/test/java/com/fujimonitor/imaging/frame/FujiFrameHeaderTest.kt`
- Test: `imaging/src/test/java/com/fujimonitor/imaging/frame/JpegDecoderTest.kt`
- Test: `imaging/src/test/java/com/fujimonitor/imaging/frame/FrameRingBufferTest.kt`

**Interfaces:**
- Consumes: `PreviewFrame`, `Size` from Task 2.
- Produces:

```kotlin
data class FujiFrameInfo(val width: Int, val height: Int, val jpegOffset: Int, val jpegLength: Int)
object FujiFrameHeader { fun parse(header: ByteArray): Result<FujiFrameInfo> }
object JpegDecoder { fun decode(jpeg: ByteArray, timestampUs: Long, frameRate: Float): Result<PreviewFrame> }
class FrameRingBuffer(capacity: Int) { fun publish(frame: PreviewFrame); fun latest(): PreviewFrame?; fun asFlow(): Flow<PreviewFrame> }
```

- [ ] **Step 1: Write the failing tests**

```kotlin
@Test fun parses_18_byte_header() {
    val header = ByteArray(18).apply {
        this[0] = 0x01; this[1] = 0x02                     // protocol marker
        (4..7).forEach { this[it] = 0 }; this[6] = 0x05    // width 1280
        (8..11).forEach { this[it] = 0 }; this[10] = 0x04  // height 1024
        (12..15).forEach { this[it] = 0 }; this[14] = 0x10 // jpeg length 4096
    }
    val info = FujiFrameHeader.parse(header).getOrThrow()
    assertEquals(FujiFrameInfo(1280, 1024, 18, 4096), info)
}

@Test fun decodes_1x1_jpeg_to_argb() {
    val jpeg = Base64.getDecoder().decode("/9j/4AAQSkZJRgABAQEAYABgAAD/2wBDAP//////////////////////////////////////////////////////////////////////////////////////2wBDAf//////////////////////////////////////////////////////////////////////////////////////wAARCAABAAEDASIAAhEBAxEB/8QAFQABAQAAAAAAAAAAAAAAAAAAAAX/xAAUEAEAAAAAAAAAAAAAAAAAAAAA/8QAFQEBAQAAAAAAAAAAAAAAAAAAAAX/xAAUEQEAAAAAAAAAAAAAAAAAAAAA/9oADAMBAAIRAxEAPwCdABmX/9k=")
    val frame = JpegDecoder.decode(jpeg, 42L, 25f).getOrThrow()
    assertEquals(Size(1, 1), frame.size)
    assertEquals(42L, frame.timestampUs)
}
```

Also add `FrameRingBufferTest`: publish 3 frames into capacity 2, assert `latest()` is the third and `asFlow()` replays only the last two.

- [ ] **Step 2: Run tests to verify they fail**

Run: `./gradlew :imaging:testDebugUnitTest --tests "*imaging.frame.*"`
Expected: FAIL — classes do not exist yet.

- [ ] **Step 3: Implement parser, decoder and ring buffer**

`parse` must validate `header.size == 18` and return `Result.failure` otherwise. `decode` uses `BitmapFactory.decodeByteArray` with `Bitmap.Config.ARGB_8888` and copies pixels into an `IntArray`. The ring buffer keeps the newest N frames and exposes a replay flow.

- [ ] **Step 4: Run tests to verify they pass**

Run: `./gradlew :imaging:testDebugUnitTest --tests "*imaging.frame.*"`
Expected: PASS.

- [ ] **Step 5: Commit**

```bash
git add imaging
git commit -m "feat: add Fuji frame header parsing and frame buffer"
```

---

### Task 4: Shared frame geometry and OpenGL surface

**Files:**
- Create: `monitor/src/main/java/com/fujimonitor/monitor/render/FrameGeometry.kt`
- Create: `monitor/src/main/java/com/fujimonitor/monitor/render/GlFrameRenderer.kt`
- Create: `monitor/src/main/java/com/fujimonitor/monitor/render/MonitorSurface.kt`
- Test: `monitor/src/test/java/com/fujimonitor/monitor/render/FrameGeometryTest.kt`

**Interfaces:**
- Consumes: `PreviewFrame`, `Size` from Task 2.
- Produces:

```kotlin
data class Rect(val left: Float, val top: Float, val right: Float, val bottom: Float)
object FrameGeometry {
    fun fit(frame: Size, viewport: Size): Rect
    fun mapPoint(point: Offset, frameRect: Rect): Offset // x/y in 0f..1f
}
interface FrameRenderer { fun render(frame: PreviewFrame) }
```

- [ ] **Step 1: Write the failing test**

```kotlin
@Test fun fits_frame_inside_viewport_with_letterboxing() {
    val rect = FrameGeometry.fit(Size(1920, 1080), Size(1000, 1000))
    assertEquals(Rect(0f, 208.33334f, 1000f, 791.6667f), rect)
}

@Test fun maps_tap_to_normalized_frame_coordinates() {
    val rect = Rect(0f, 100f, 1000f, 700f)
    assertEquals(Offset(0.5f, 0.5f), FrameGeometry.mapPoint(Offset(500f, 400f), rect))
}
```

- [ ] **Step 2: Run test to verify it fails**

Run: `./gradlew :monitor:testDebugUnitTest --tests "*FrameGeometryTest"`
Expected: FAIL.

- [ ] **Step 3: Implement geometry and renderer**

`fit` preserves aspect ratio and centers the frame. `MonitorSurface` is a Compose `AndroidView` hosting `GLSurfaceView`; `GlFrameRenderer` uploads one `IntArray` frame as a texture and draws it with a textured quad. No separate decoder loop: it subscribes to the shared `Flow<PreviewFrame>`.

- [ ] **Step 4: Run test to verify it passes**

Run: `./gradlew :monitor:testDebugUnitTest --tests "*FrameGeometryTest"`
Expected: PASS.

- [ ] **Step 5: Commit**

```bash
git add monitor
git commit -m "feat: add shared-frame geometry and OpenGL monitor surface"
```

---

### Task 5: Exposure scopes

**Files:**
- Create: `imaging/src/main/java/com/fujimonitor/imaging/scope/ScopeData.kt`
- Create: `imaging/src/main/java/com/fujimonitor/imaging/scope/ScopeCalculator.kt`
- Test: `imaging/src/test/java/com/fujimonitor/imaging/scope/ScopeCalculatorTest.kt`

**Interfaces:**
- Consumes: `PreviewFrame` from Task 2.
- Produces:

```kotlin
data class WaveformData(val columns: Int, val bins: Int, val values: IntArray)
data class HistogramData(val bins: Int, val r: IntArray, val g: IntArray, val b: IntArray, val luma: IntArray)
data class ParadeData(val columns: Int, val bins: Int, val r: IntArray, val g: IntArray, val b: IntArray)
object ScopeCalculator {
    fun waveform(frame: PreviewFrame, columns: Int = 256, bins: Int = 64): WaveformData
    fun histogram(frame: PreviewFrame, bins: Int = 256): HistogramData
    fun parade(frame: PreviewFrame, columns: Int = 256, bins: Int = 64): ParadeData
}
```

- [ ] **Step 1: Write the failing tests**

Use a 2×2 `PreviewFrame` with pure red, green, blue and white pixels. Assert that `histogram(..., bins = 2)` puts two pixels in the top bin for each of R/G/B and four in luma's top bin; assert `waveform(..., columns = 2, bins = 2)` and `parade(..., columns = 2, bins = 2)` return non-zero counts only in the expected channels/columns.

- [ ] **Step 2: Run tests to verify they fail**

Run: `./gradlew :imaging:testDebugUnitTest --tests "*ScopeCalculatorTest"`
Expected: FAIL.

- [ ] **Step 3: Implement scope calculations**

Sample at most 1/4 of the frame's pixels for 30 fps, accumulate into fixed-size arrays, and return counts. No allocation per pixel.

- [ ] **Step 4: Run tests to verify they pass**

Run: `./gradlew :imaging:testDebugUnitTest --tests "*ScopeCalculatorTest"`
Expected: PASS.

- [ ] **Step 5: Commit**

```bash
git add imaging/src/main/java/com/fujimonitor/imaging/scope imaging/src/test/java/com/fujimonitor/imaging/scope
git commit -m "feat: add waveform, histogram and RGB parade calculations"
```

---

### Task 6: LUT, pixel tools and render pipeline

**Files:**
- Create: `imaging/src/main/java/com/fujimonitor/imaging/lut/CubeLut.kt`
- Create: `imaging/src/main/java/com/fujimonitor/imaging/lut/CubeLutParser.kt`
- Create: `imaging/src/main/java/com/fujimonitor/imaging/tools/{FalseColor,Zebra,FocusPeaking}.kt`
- Create: `imaging/src/main/java/com/fujimonitor/imaging/pipeline/RenderPipeline.kt`
- Test: `imaging/src/test/java/com/fujimonitor/imaging/lut/CubeLutParserTest.kt`
- Test: `imaging/src/test/java/com/fujimonitor/imaging/pipeline/RenderPipelineTest.kt`

**Interfaces:**
- Consumes: `PreviewFrame`, `ScopeCalculator` from Task 5.
- Produces:

```kotlin
data class CubeLut(val size: Int, val data: FloatArray) { fun apply(argb: IntArray): IntArray }
object CubeLutParser { fun parse(text: String): Result<CubeLut> }
object FalseColor { fun apply(argb: IntArray): IntArray }
object Zebra { fun apply(argb: IntArray, threshold: Int = 242): IntArray }
object FocusPeaking { fun apply(argb: IntArray, size: Size, threshold: Int = 40): IntArray }
data class RenderOptions(val lut: CubeLut?, val falseColor: Boolean, val zebra: Boolean, val peaking: Boolean)
data class ProcessedFrame(val pixels: IntArray, val scopeSource: PreviewFrame)
object RenderPipeline { fun process(frame: PreviewFrame, options: RenderOptions): ProcessedFrame }
```

- [ ] **Step 1: Write the failing tests**

```kotlin
@Test fun parses_identity_2x2x2_cube_lut() {
    val text = "TITLE \"identity\"\nLUT_3D_SIZE 2\n0 0 0\n1 0 0\n0 1 0\n1 1 0\n0 0 1\n1 0 1\n0 1 1\n1 1 1\n"
    val lut = CubeLutParser.parse(text).getOrThrow()
    assertEquals(2, lut.size)
    assertArrayEquals(intArrayOf(-1), intArrayOf(lut.apply(intArrayOf(-1))[0]))
}

@Test fun scopes_use_clean_frame_with_lut_and_false_color() {
    val clean = PreviewFrame(Size(2, 1), intArrayOf(-1, -1), 0L, 25f)
    val cleanHistogram = ScopeCalculator.histogram(clean, bins = 2)
    val processed = RenderPipeline.process(clean, RenderOptions(lut = identityLut, falseColor = true, zebra = true, peaking = true))
    assertArrayEquals(cleanHistogram.luma, ScopeCalculator.histogram(processed.scopeSource, bins = 2).luma)
    assertFalse(processed.pixels.contentEquals(clean.pixels))
}
```

- [ ] **Step 2: Run tests to verify they fail**

Run: `./gradlew :imaging:testDebugUnitTest --tests "*CubeLutParserTest" --tests "*RenderPipelineTest"`
Expected: FAIL.

- [ ] **Step 3: Implement LUT parsing, tools and pipeline order**

Parse 3D `.cube` values into a flat `FloatArray` in red-fastest order. `RenderPipeline.process` computes scopes from the untouched input frame, then applies false color **instead of** LUT when `falseColor` is true, then zebra and peaking on the result, and returns `scopeSource = frame` unchanged.

- [ ] **Step 4: Run tests to verify they pass**

Run: `./gradlew :imaging:testDebugUnitTest --tests "*CubeLutParserTest" --tests "*RenderPipelineTest"`
Expected: PASS.

- [ ] **Step 5: Commit**

```bash
git add imaging/src/main/java/com/fujimonitor/imaging/lut imaging/src/main/java/com/fujimonitor/imaging/tools imaging/src/main/java/com/fujimonitor/imaging/pipeline imaging/src/test/java/com/fujimonitor/imaging/lut imaging/src/test/java/com/fujimonitor/imaging/pipeline
git commit -m "feat: add LUT and pixel tools with clean-frame scope pipeline"
```

---

### Task 7: Timecode, guide geometry and overlay persistence

**Files:**
- Create: `monitor/src/main/java/com/fujimonitor/monitor/timecode/Timecode.kt`
- Create: `monitor/src/main/java/com/fujimonitor/monitor/overlay/GuideLayer.kt`
- Create: `monitor/src/main/java/com/fujimonitor/monitor/overlay/ToolWindowState.kt`
- Create: `monitor/src/main/java/com/fujimonitor/monitor/overlay/OverlayLayoutStore.kt`
- Test: `monitor/src/test/java/com/fujimonitor/monitor/timecode/TimecodeTest.kt`
- Test: `monitor/src/test/java/com/fujimonitor/monitor/overlay/GuideLayerTest.kt`
- Test: `monitor/src/test/java/com/fujimonitor/monitor/overlay/OverlayLayoutStoreTest.kt`

**Interfaces:**
- Consumes: `Rect`, `FrameGeometry` from Task 4.
- Produces:

```kotlin
data class TimecodeState(val fps: Int, val frame: Long) {
    fun tick(): TimecodeState
    fun reset(): TimecodeState = copy(frame = 0L)
    fun formatted(): String // HH:MM:SS:FF
}
enum class GuideStyle { THIRDS, GRID_4X4, CROSSHAIR, DIAGONALS, SAFE_AREA, ASPECT_16_9, ASPECT_3_2, ASPECT_4_3, ASPECT_1_1, ASPECT_2_39_1 }
data class Line(val start: Offset, val end: Offset)
object GuideLayer { fun lines(style: GuideStyle, frameRect: Rect): List<Line> }
enum class ToolId { WAVEFORM, HISTOGRAM, PARADE, FALSE_COLOR, ZEBRA, PEAKING, FOCUS_CHECK, GUIDES, GRID, LUT, TIMECODE }
data class ToolWindowState(val id: ToolId, val visible: Boolean, val x: Float, val y: Float, val width: Float, val height: Float, val opacity: Float = 1f)
class OverlayLayoutStore { fun load(): Map<ToolId, ToolWindowState>; fun save(states: Map<ToolId, ToolWindowState>) }
```

- [ ] **Step 1: Write the failing tests**

```kotlin
@Test fun formats_25_and_50_fps_rollover() {
    assertEquals("00:00:00:24", TimecodeState(25, 24).formatted())
    assertEquals("00:00:01:00", TimecodeState(25, 25).formatted())
    assertEquals("00:00:03:24", TimecodeState(50, 174).formatted())
    assertEquals("01:00:00:00", TimecodeState(25, 90_000).formatted())
    assertEquals("00:00:00:00", TimecodeState(25, 100).reset().formatted())
}

@Test fun thirds_guides_are_inside_frame_rect() {
    val lines = GuideLayer.lines(GuideStyle.THIRDS, Rect(0f, 100f, 900f, 700f))
    assertEquals(4, lines.size)
    assertEquals(Offset(300f, 100f), lines[0].start)
    assertEquals(Offset(300f, 700f), lines[0].end)
}

@Test fun overlay_layout_survives_reload() {
    val store = OverlayLayoutStore()
    val state = ToolWindowState(ToolId.WAVEFORM, true, 0.1f, 0.2f, 0.3f, 0.4f)
    store.save(mapOf(ToolId.WAVEFORM to state))
    assertEquals(state, OverlayLayoutStore().load()[ToolId.WAVEFORM])
}
```

- [ ] **Step 2: Run tests to verify they fail**

Run: `./gradlew :monitor:testDebugUnitTest --tests "*TimecodeTest" --tests "*GuideLayerTest" --tests "*OverlayLayoutStoreTest"`
Expected: FAIL.

- [ ] **Step 3: Implement timecode, guides and store**

Format with non-drop `HH:MM:SS:FF`; `Tick` increments frames by one. Guide rects are computed from the displayed frame rect only. Store persists to `SharedPreferences` via `kotlinx.serialization` JSON; the test store uses an in-memory delegate so Robolectric context is unnecessary.

- [ ] **Step 4: Run tests to verify they pass**

Run: `./gradlew :monitor:testDebugUnitTest --tests "*TimecodeTest" --tests "*GuideLayerTest" --tests "*OverlayLayoutStoreTest"`
Expected: PASS.

- [ ] **Step 5: Commit**

```bash
git add monitor
git commit -m "feat: add timecode, guide geometry and overlay layout persistence"
```

---

### Task 8: Monitor screen composition

**Files:**
- Create: `monitor/src/main/java/com/fujimonitor/monitor/overlay/ToolWindow.kt`
- Create: `app/src/main/java/com/fujimonitor/app/monitor/MonitorViewModel.kt`
- Create: `app/src/main/java/com/fujimonitor/app/monitor/MonitorScreen.kt`
- Test: `app/src/test/java/com/fujimonitor/app/monitor/MonitorViewModelTest.kt`

**Interfaces:**
- Consumes: `CameraSource`, `PreviewFrame` (Task 2), `RenderPipeline` (Task 6), `ToolWindowState`/`OverlayLayoutStore` (Task 7).
- Produces:

```kotlin
data class MonitorUiState(
    val frames: Flow<ProcessedFrame>,
    val windows: Map<ToolId, ToolWindowState>,
    val timecode: String,
    val activeLut: CubeLut?,
    val showZebra: Boolean,
    val showPeaking: Boolean,
    val showFalseColor: Boolean
)
class MonitorViewModel(private val source: CameraSource, private val store: OverlayLayoutStore) {
    val uiState: StateFlow<MonitorUiState>
    fun toggleTool(id: ToolId)
    fun moveTool(id: ToolId, x: Float, y: Float)
    fun resizeTool(id: ToolId, width: Float, height: Float)
    fun onTap(point: Offset, frameRect: Rect)
    fun tickTimecode()
    fun resetTimecode()
    fun loadLut(text: String)
}
```

- [ ] **Step 1: Write the failing test**

```kotlin
@Test fun toggles_window_and_persists_layout() = runTest {
    val vm = MonitorViewModel(DemoSource(25), OverlayLayoutStore())
    assertFalse(vm.uiState.value.windows[ToolId.WAVEFORM]!!.visible)
    vm.toggleTool(ToolId.WAVEFORM)
    assertTrue(vm.uiState.value.windows[ToolId.WAVEFORM]!!.visible)
    vm.moveTool(ToolId.WAVEFORM, 0.7f, 0.2f)
    assertEquals(0.7f, OverlayLayoutStore().load()[ToolId.WAVEFORM]!!.x)
}

@Test fun tap_sets_af_point_from_frame_coordinates() = runTest {
    val source = DemoSource(25)
    val vm = MonitorViewModel(source, OverlayLayoutStore())
    vm.onTap(Offset(500f, 400f), Rect(0f, 100f, 1000f, 700f))
    assertEquals(CameraCommand.SetAFPoint(0.5f, 0.5f), source.commands.last())
}

@Test fun dragging_magnifier_moves_crop_without_changing_af() = runTest {
    val source = DemoSource(25)
    val vm = MonitorViewModel(source, OverlayLayoutStore())
    vm.onTap(Offset(500f, 400f), Rect(0f, 100f, 1000f, 700f))
    val before = source.commands.size
    vm.moveMagnifierCrop(Offset(0.2f, 0.3f))
    assertEquals(before, source.commands.size)
}
```

And add `fun moveMagnifierCrop(offset: Offset)` to `MonitorViewModel`.

- [ ] **Step 2: Run test to verify it fails**

Run: `./gradlew :app:testDebugUnitTest --tests "*MonitorViewModelTest"`
Expected: FAIL.

- [ ] **Step 3: Implement view model and Compose monitor screen**

`MonitorViewModel` maps each shared frame through `RenderPipeline`, exposes the processed flow, maintains timecode state at the source fps, and sends `SetAFPoint` on tap. `moveMagnifierCrop` changes only the crop offset; it never sends `SetAFPoint`. `MonitorScreen` hosts `MonitorSurface` plus one `ToolWindow` per visible tool; scope windows draw their own data, guide windows draw `GuideLayer.lines`, and the timecode window draws the formatted string. The `.cube` file picker reads text and calls `loadLut`. `ToolWindow` supports drag, corner resize, opacity and close.

- [ ] **Step 4: Run test to verify it passes**

Run: `./gradlew :app:testDebugUnitTest --tests "*MonitorViewModelTest"`
Expected: PASS.

- [ ] **Step 5: Commit**

```bash
git add app/src/main/java/com/fujimonitor/app/monitor monitor/src/main/java/com/fujimonitor/monitor/overlay/ToolWindow.kt app/src/test/java/com/fujimonitor/app/monitor
git commit -m "feat: compose monitor screen with floating tool windows"
```

---

### Task 9: Camera control UI and property sync

**Files:**
- Create: `app/src/main/java/com/fujimonitor/app/control/ControlViewModel.kt`
- Create: `app/src/main/java/com/fujimonitor/app/control/ControlPanel.kt`
- Test: `app/src/test/java/com/fujimonitor/app/control/ControlViewModelTest.kt`

**Interfaces:**
- Consumes: `CameraSource`, `CameraProperty`, `PropertyValue`, `CameraCommand` (Task 2).
- Produces:

```kotlin
data class ControlUiState(val values: Map<CameraProperty, PropertyValue>, val available: Set<CameraProperty>, val recActive: Boolean, val focusMagnifier: Boolean)
class ControlViewModel(private val source: CameraSource) {
    val uiState: StateFlow<ControlUiState>
    suspend fun load(): Result<Unit>
    fun onValuePicked(property: CameraProperty, value: PropertyValue)
    fun onShutter()
    fun onRecToggle()
    fun onFocusStep(steps: Int)
    fun onFocusMagnifierToggle()
    fun dispose()
}
```

- [ ] **Step 1: Write the failing tests**

```kotlin
@Test fun property_events_update_pickers() = runTest {
    val source = DemoSource(25)
    val vm = ControlViewModel(source)
    vm.load()
    vm.onValuePicked(CameraProperty.ISO, PropertyValue("800", "800"))
    assertEquals(PropertyValue("800", "800"), vm.uiState.value.values[CameraProperty.ISO])
    assertEquals(CameraCommand.SetProperty(CameraProperty.ISO, PropertyValue("800", "800")), source.commands.last())
}

@Test fun unsupported_controls_are_hidden() = runTest {
    val source = object : CameraSource by DemoSource(25) {
        override suspend fun readProperties() = mapOf(CameraProperty.ISO to PropertyValue("400", "400"))
    }
    val vm = ControlViewModel(source)
    vm.load()
    assertEquals(setOf(CameraProperty.ISO), vm.uiState.value.available)
}

@Test fun camera_property_events_refresh_pickers() = runTest {
    val events = MutableSharedFlow<CameraProperty>()
    val source = object : CameraSource by DemoSource(25) {
        override val propertyEvents: Flow<CameraProperty> = events
    }
    val vm = ControlViewModel(source)
    vm.load()
    events.emit(CameraProperty.SHUTTER)
    assertEquals(PropertyValue("1/250", "1/250"), vm.uiState.value.values[CameraProperty.SHUTTER])
}
```

- [ ] **Step 2: Run tests to verify they fail**

Run: `./gradlew :app:testDebugUnitTest --tests "*ControlViewModelTest"`
Expected: FAIL.

- [ ] **Step 3: Implement control view model and panel**

Collect `propertyEvents` and refresh `readProperties()` on each event. Only properties returned by the source appear in `available`; `ControlPanel` hides itself entirely when `capabilities.controlsAvailable == false`. REC toggle sends `RecordStart`/`RecordStop` to the camera source only.

- [ ] **Step 4: Run tests to verify it passes**

Run: `./gradlew :app:testDebugUnitTest --tests "*ControlViewModelTest"`
Expected: PASS.

- [ ] **Step 5: Commit**

```bash
git add app/src/main/java/com/fujimonitor/app/control app/src/test/java/com/fujimonitor/app/control
git commit -m "feat: add absolute camera control pickers and property sync"
```

---

### Task 10: Preview recording, still grab and REC semantics

**Files:**
- Create: `imaging/src/main/java/com/fujimonitor/imaging/recording/Encoder.kt`
- Create: `imaging/src/main/java/com/fujimonitor/imaging/recording/MediaCodecEncoder.kt`
- Create: `imaging/src/main/java/com/fujimonitor/imaging/recording/PreviewRecorder.kt`
- Create: `imaging/src/main/java/com/fujimonitor/imaging/recording/StillGrabber.kt`
- Create: `app/src/main/java/com/fujimonitor/app/session/RecordingController.kt`
- Test: `imaging/src/test/java/com/fujimonitor/imaging/recording/PreviewRecorderTest.kt`
- Test: `app/src/test/java/com/fujimonitor/app/session/RecordingControllerTest.kt`

**Interfaces:**
- Consumes: `PreviewFrame`, `CameraCommand`, `CameraSource` (Task 2).
- Produces:

```kotlin
interface Encoder { fun start(width: Int, height: Int, fps: Float, output: File); fun encode(frame: PreviewFrame); fun stop(): File }
class MediaCodecEncoder : Encoder // H.264/MP4, no audio track
class PreviewRecorder(private val encoder: Encoder = MediaCodecEncoder()) {
    val isRecording: Boolean
    fun start(frames: Flow<PreviewFrame>, output: File): Job
    fun stop(): File?
}
object StillGrabber { fun save(frame: PreviewFrame, output: File): Result<File> }
class RecordingController(private val source: CameraSource, private val recorder: PreviewRecorder) {
    fun onCameraRecToggle(active: Boolean)
    fun onPreviewRecordToggle(active: Boolean, frames: Flow<PreviewFrame>, output: File)
    val cameraRecActive: Boolean
}
```

- [ ] **Step 1: Write the failing tests**

```kotlin
@Test fun preview_recorder_uses_fake_encoder() = runTest {
    val encoder = FakeEncoder()
    val recorder = PreviewRecorder(encoder)
    val job = recorder.start(flowOf(frame), File("preview.mp4"))
    job.join()
    val out = recorder.stop()!!
    assertEquals("preview.mp4", out.name)
    assertEquals(1, encoder.encodedFrames)
}

@Test fun camera_rec_and_preview_rec_are_independent() = runTest {
    val source = DemoSource(25)
    val recorder = PreviewRecorder(FakeEncoder())
    val controller = RecordingController(source, recorder)
    controller.onCameraRecToggle(true)
    controller.onPreviewRecordToggle(true, source.frames, File("phone.mp4"))
    controller.onCameraRecToggle(false)
    assertEquals(CameraCommand.RecordStop, source.commands.last())
    assertTrue(recorder.isRecording)
}
```

- [ ] **Step 2: Run tests to verify they fail**

Run: `./gradlew :imaging:testDebugUnitTest --tests "*PreviewRecorderTest" && ./gradlew :app:testDebugUnitTest --tests "*RecordingControllerTest"`
Expected: FAIL.

- [ ] **Step 3: Implement encoder, recorder and controller**

`MediaCodecEncoder` uses `MediaFormat.MIMETYPE_VIDEO_AVC` and `MediaMuxer` with a single video track (no audio). `PreviewRecorder` writes the clean frame by default and collects the shared frame flow on `Dispatchers.Default`. `StillGrabber` writes ARGB pixels as JPEG through `Bitmap.compress`. `RecordingController` never couples the two toggles.

- [ ] **Step 4: Run tests to verify they pass**

Run: `./gradlew :imaging:testDebugUnitTest --tests "*PreviewRecorderTest" && ./gradlew :app:testDebugUnitTest --tests "*RecordingControllerTest"`
Expected: PASS.

- [ ] **Step 5: Commit**

```bash
git add imaging/src/main/java/com/fujimonitor/imaging/recording imaging/src/test/java/com/fujimonitor/imaging/recording app/src/main/java/com/fujimonitor/app/session/RecordingController.kt app/src/test/java/com/fujimonitor/app/session
git commit -m "feat: add independent camera REC and phone preview recording"
```

---

### Task 11: Wi‑Fi source with libfuji JNI

**Files:**
- Create: `camera-core/src/main/cpp/CMakeLists.txt`, `camera-core/src/main/cpp/fuji_jni.cpp`
- Create: `camera-core/src/main/java/com/fujimonitor/core/wifi/FujiNative.kt`
- Create: `camera-core/src/main/java/com/fujimonitor/core/wifi/WifiConnector.kt`
- Create: `camera-core/src/main/java/com/fujimonitor/core/wifi/WifiFujiSource.kt`
- Create: `camera-core/src/main/java/com/fujimonitor/core/wifi/XT30IIManifest.kt`
- Modify: `app/src/main/AndroidManifest.xml`, `camera-core/build.gradle.kts`
- Test: `camera-core/src/test/java/com/fujimonitor/core/wifi/WifiFujiSourceTest.kt`

**Interfaces:**
- Consumes: `CameraSource` and all model types from Task 2, `FujiFrameHeader`/`JpegDecoder` from Task 3.
- Produces:

```kotlin
interface FujiNative {
    fun open(host: String, controlPort: Int, eventPort: Int, streamPort: Int): Long
    fun readFrame(handle: Long): ByteArray?
    fun readEvent(handle: Long): String?
    fun sendCommand(handle: Long, opcode: Int, payload: ByteArray): Result<Unit>
    fun close(handle: Long)
}
class WifiConnector { fun verifySsid(ssid: String): Boolean; fun bindToCameraNetwork(): Boolean }
class WifiFujiSource(private val native: FujiNative, private val connector: WifiConnector) : CameraSource
```

- [ ] **Step 1: Write the failing test**

```kotlin
@Test fun handshake_failure_emits_error_state() = runTest {
    val fake = FakeFujiNative(openResult = Result.failure(IllegalStateException("handshake rejected")))
    val source = WifiFujiSource(fake, FakeConnector(ssid = "FUJIFILM-XT30II", verified = true))
    val result = source.connect()
    assertTrue(result.isFailure)
    assertEquals(ConnectionState.Error("handshake rejected"), source.connectionState.first())
}

@Test fun streams_parsed_frames_from_wifi() = runTest {
    val source = WifiFujiSource(FakeFujiNative(), FakeConnector("FUJIFILM-XT30II", true))
    source.connect()
    val frame = source.frames.first()
    assertEquals(1280, frame.size.width)
    assertEquals(25f, frame.frameRate)
}

@Test fun wrong_ssid_fails_before_connect() = runTest {
    val fake = FakeFujiNative()
    val source = WifiFujiSource(fake, FakeConnector("SomeOtherNetwork", true))
    assertTrue(source.connect().isFailure)
    assertEquals(0, fake.openCalls)
}
```

- [ ] **Step 2: Run tests to verify they fail**

Run: `./gradlew :camera-core:testDebugUnitTest --tests "*WifiFujiSourceTest"`
Expected: FAIL — Wi‑Fi classes do not exist yet.

- [ ] **Step 3: Implement Wi‑Fi source and JNI bridge**

Pin the libfuji commit in `gradle/libs.versions.toml` and build it via CMake with `externalNativeBuild`. `FujiNative` wraps the C API: connect to `192.168.0.1:55740/55741/55742`, parse the 18-byte stream header, and decode JPEG. `WifiConnector` verifies the SSID starts with `FUJIFILM-` and binds sockets through `ConnectivityManager` where the API allows. `XT30IIManifest` holds property opcodes discovered on device; unknown properties are logged, not guessed. Handle first-time pairing rejection with a distinct user-facing message and a reconnect button path. The test `FakeFujiNative` records `openCalls` so the wrong-SSID test can prove no socket was opened.

- [ ] **Step 4: Run tests to verify they pass**

Run: `./gradlew :camera-core:testDebugUnitTest --tests "*WifiFujiSourceTest"`
Expected: PASS with the fake native interface.

- [ ] **Step 5: Verify native build**

Run: `./gradlew :camera-core:assembleDebug`
Expected: BUILD SUCCESSFUL with JNI library packaged.

- [ ] **Step 6: Commit**

```bash
git add camera-core app/src/main/AndroidManifest.xml gradle/libs.versions.toml
git commit -m "feat: add Fuji Wi-Fi source over libfuji JNI"
```

---

### Task 12: UVC/HDMI source

**Files:**
- Create: `camera-core/src/main/java/com/fujimonitor/core/uvc/UsbPermissionRequester.kt`
- Create: `camera-core/src/main/java/com/fujimonitor/core/uvc/UvcSource.kt`
- Modify: `app/src/main/AndroidManifest.xml`
- Test: `camera-core/src/test/java/com/fujimonitor/core/uvc/UvcSourceTest.kt`

**Interfaces:**
- Consumes: `CameraSource`, `PreviewFrame` from Task 2.
- Produces:

```kotlin
class UsbPermissionRequester { fun request(device: UsbDevice): Boolean }
class UvcSource(private val requester: UsbPermissionRequester) : CameraSource {
    override val capabilities: SourceCapabilities // controlsAvailable = false
}
```

- [ ] **Step 1: Write the failing tests**

```kotlin
@Test fun permission_denied_emits_error() = runTest {
    val source = UvcSource(FakePermissionRequester(granted = false))
    val result = source.connect()
    assertTrue(result.isFailure)
    assertTrue(source.connectionState.first() is ConnectionState.Error)
    assertEquals(SourceType.UVC, source.type)
}

@Test fun uvc_reports_no_camera_controls() {
    val source = UvcSource(FakePermissionRequester(granted = true))
    assertFalse(source.capabilities.controlsAvailable)
}
```

- [ ] **Step 2: Run tests to verify they fail**

Run: `./gradlew :camera-core:testDebugUnitTest --tests "*UvcSourceTest"`
Expected: FAIL.

- [ ] **Step 3: Implement UVC source**

Use `droiduvc` over USB host: enumerate attached devices, request CAMERA plus per-device USB permission, list supported resolutions/fps, prefer MJPEG and fall back to YUYV, convert frames into `PreviewFrame`. Low/Medium/High map to negotiated capture modes or local downscale. Handle attach/detach by refreshing the device list and emitting an error state on denial. `controlsAvailable` is always false. Add a manifest `<uses-feature android.hardware.usb.host>` entry and device-attached intent filter.

- [ ] **Step 4: Run tests to verify it passes**

Run: `./gradlew :camera-core:testDebugUnitTest --tests "*UvcSourceTest"`
Expected: PASS.

- [ ] **Step 5: Commit**

```bash
git add camera-core/src/main/java/com/fujimonitor/core/uvc camera-core/src/test/java/com/fujimonitor/core/uvc app/src/main/AndroidManifest.xml
git commit -m "feat: add HDMI/UVC source with USB permission handling"
```

---

### Task 13: Session service, source switching and full verification

**Files:**
- Create: `app/src/main/java/com/fujimonitor/app/session/MonitorService.kt`
- Create: `app/src/main/java/com/fujimonitor/app/session/SourceSwitcher.kt`
- Modify: `app/src/main/java/com/fujimonitor/app/MainActivity.kt`
- Modify: `app/src/main/java/com/fujimonitor/app/monitor/MonitorScreen.kt`
- Test: `app/src/test/java/com/fujimonitor/app/session/SourceSwitcherTest.kt`
- Test: `app/src/test/java/com/fujimonitor/app/session/SessionWakeLockTest.kt`

**Interfaces:**
- Consumes: `CameraSource` implementations (Tasks 2, 11, 12), `OverlayLayoutStore` (Task 7).
- Produces:

```kotlin
class SourceSwitcher(private val store: OverlayLayoutStore) {
    val source: StateFlow<CameraSource>
    fun switch(source: CameraSource)
}
class MonitorService {
    fun acquireScreenOn(enabled: Boolean)
    fun releaseScreenOn()
}
```

- [ ] **Step 1: Write the failing tests**

```kotlin
@Test fun switching_source_preserves_tool_layout() = runTest {
    val store = OverlayLayoutStore()
    store.save(mapOf(ToolId.WAVEFORM to ToolWindowState(ToolId.WAVEFORM, true, 0.2f, 0.3f, 0.4f, 0.5f)))
    val switcher = SourceSwitcher(store)
    switcher.switch(DemoSource(25))
    switcher.switch(UvcSource(UsbPermissionRequester()))
    assertEquals(0.2f, store.load()[ToolId.WAVEFORM]!!.x)
    assertEquals(SourceType.UVC, switcher.source.value.type)
}

@Test fun screen_on_flag_is_toggleable() {
    val service = MonitorService()
    service.acquireScreenOn(true)
    assertTrue(service.screenOnHeld)
    service.releaseScreenOn()
    assertFalse(service.screenOnHeld)
}
```

- [ ] **Step 2: Run tests to verify they fail**

Run: `./gradlew :app:testDebugUnitTest --tests "*SourceSwitcherTest" --tests "*SessionWakeLockTest"`
Expected: FAIL.

- [ ] **Step 3: Integrate session wiring**

`MonitorService` is a foreground service holding a `WAKE_LOCK` while an active session is running, with a user toggle. `SourceSwitcher` disconnects the old source, keeps overlay settings through the switch, and exposes the active source to `MonitorScreen` and `ControlViewModel`. Hide `ControlPanel` when `capabilities.controlsAvailable == false`. Surface connection errors with reconnect buttons.

- [ ] **Step 4: Run tests to verify they pass**

Run: `./gradlew :app:testDebugUnitTest --tests "*SourceSwitcherTest" --tests "*SessionWakeLockTest"`
Expected: PASS.

- [ ] **Step 5: Full build and test suite**

Run: `./gradlew clean testDebugUnitTest assembleDebug`
Expected: BUILD SUCCESSFUL, all unit tests pass.

- [ ] **Step 6: Real-device verification (manual, not yet automatable)**

On the Realme 9 Pro+ with the X‑T30 II: connect Wi‑Fi, accept camera pairing, confirm live view at Low/Medium/High, every scope, LUT, false color, zebra, peaking, focus check tap-and-drag, all grid/aspect guides, timecode at 25 and 50 fps, camera REC, phone preview recording, grab still, and reconnect. On the Galaxy A60 (Android 11): repeat the Wi‑Fi connection and 30 fps Medium target. Record discovered PTP property codes in `XT30IIManifest.kt`. UVC verification is deferred until a capture card is purchased; mark it unverified in the release notes.

- [ ] **Step 7: Commit**

```bash
git add app/src/main/java/com/fujimonitor/app/session app/src/main/java/com/fujimonitor/app/MainActivity.kt app/src/main/java/com/fujimonitor/app/monitor app/src/test/java/com/fujimonitor/app/session
git commit -m "feat: wire monitoring session, source switching and screen-on flag"
```
