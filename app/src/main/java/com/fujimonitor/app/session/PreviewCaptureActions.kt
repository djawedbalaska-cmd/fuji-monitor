package com.fujimonitor.app.session

import com.fujimonitor.core.PreviewFrame
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.withContext

/** Phone-side capture state shown in the monitor toolbar. */
data class CaptureUiState(
    val recording: Boolean = false,
    val status: String? = null,
    val error: String? = null,
)

/** UI-facing actions for preview recording and still grabs; independent of camera REC. */
interface PreviewCaptureActions {
    val state: StateFlow<CaptureUiState>
    fun toggleRecording(frames: Flow<PreviewFrame>)
    suspend fun grabStill(frame: PreviewFrame?)
    fun dispose()

    /** Used by Compose previews and callers with no camera source. */
    object NoOp : PreviewCaptureActions {
        private val emptyState = MutableStateFlow(CaptureUiState())
        override val state: StateFlow<CaptureUiState> = emptyState.asStateFlow()
        override fun toggleRecording(frames: Flow<PreviewFrame>) = Unit
        override suspend fun grabStill(frame: PreviewFrame?) = Unit
        override fun dispose() = Unit
    }
}

/**
 * Wires the monitor's clean shared frames to the already-tested [PreviewRecorder] via
 * [RecordingController], and still grabs to [StillGrabber]. Files are written only to
 * app-owned storage, so no extra runtime permission is needed.
 */
class PreviewCaptureController(
    private val source: com.fujimonitor.core.CameraSource,
    private val outputDirectory: File,
    private val recorder: com.fujimonitor.imaging.recording.PreviewRecorder =
        com.fujimonitor.imaging.recording.PreviewRecorder(),
    private val clock: () -> Long = System::currentTimeMillis,
) : PreviewCaptureActions {

    private val recordingController = RecordingController(source, recorder)
    private val _state = MutableStateFlow(CaptureUiState())

    init {
        outputDirectory.mkdirs()
    }
    override val state: StateFlow<CaptureUiState> = _state.asStateFlow()

    override fun toggleRecording(frames: Flow<PreviewFrame>) {
        if (recorder.isRecording) {
            recordingController.onPreviewRecordToggle(false, frames, File(""))
            _state.update {
                it.copy(
                    recording = false,
                    error = null,
                    status = "Preview recording stopped",
                )
            }
            return
        }

        val output = File(outputDirectory, "preview-${clock()}.mp4")
        runCatching { recordingController.onPreviewRecordToggle(true, frames, output) }.fold(
            onSuccess = { job ->
                _state.update {
                    it.copy(
                        recording = true,
                        status = "Recording preview: ${output.name}",
                        error = null,
                    )
                }
                job?.invokeOnCompletion { cause ->
                    if (cause != null && cause !is kotlinx.coroutines.CancellationException) {
                        _state.update {
                            it.copy(
                                recording = false,
                                error = cause.message ?: "Preview recording failed",
                            )
                        }
                    }
                }
            },
            onFailure = { error ->
                _state.update {
                    it.copy(recording = false, error = error.message ?: "Could not start preview recording")
                }
            },
        )
    }

    override suspend fun grabStill(frame: PreviewFrame?) = withContext(Dispatchers.IO) {
        if (frame == null) {
            _state.update { it.copy(error = "No preview frame available yet") }
            return@withContext
        }
        val output = File(outputDirectory, "still-${clock()}.jpg")
        val saved = runCatching {
            com.fujimonitor.imaging.recording.StillGrabber.save(frame, output).getOrThrow()
        }
        saved.fold(
            onSuccess = {
                _state.update { state ->
                    state.copy(status = "Saved still: ${output.name}", error = null)
                }
            },
            onFailure = { error ->
                _state.update { state ->
                    state.copy(error = error.message ?: "Could not save still")
                }
            },
        )
    }

    override fun dispose() {
        recordingController.dispose()
        _state.update { it.copy(recording = false) }
    }
}
