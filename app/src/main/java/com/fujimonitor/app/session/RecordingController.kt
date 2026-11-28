package com.fujimonitor.app.session

import com.fujimonitor.core.CameraCommand
import com.fujimonitor.core.CameraSource
import com.fujimonitor.core.PreviewFrame
import com.fujimonitor.imaging.recording.PreviewRecorder
import java.io.File
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.launch

/**
 * Camera REC and phone preview recording are independent controls.
 *
 * Camera REC only sends [CameraCommand.RecordStart]/[CameraCommand.RecordStop]. Preview
 * recording only drives [PreviewRecorder]. A failure to start camera REC never starts
 * preview recording, and stopping preview never sends a camera command.
 *
 * [dispatcher] defaults to `Dispatchers.Unconfined` so a command reaches a synchronous
 * camera source before the non-suspend toggle returns.
 */
class RecordingController(
    private val source: CameraSource,
    private val recorder: PreviewRecorder,
    private val dispatcher: CoroutineDispatcher = Dispatchers.Unconfined,
) {

    private val scope = CoroutineScope(SupervisorJob() + dispatcher)
    private val cameraRecording = AtomicBoolean(false)

    /** Whether the camera most recently accepted a REC start. */
    val cameraRecActive: Boolean get() = cameraRecording.get()

    fun onCameraRecToggle(active: Boolean) {
        val command = if (active) CameraCommand.RecordStart else CameraCommand.RecordStop
        scope.launch {
            if (source.send(command).isSuccess) cameraRecording.set(active)
        }
    }

    /**
     * Starts or stops phone-side preview recording. The returned collection job lets the UI
     * surface a late encoder failure; stopping returns null. No camera command is ever sent.
     */
    fun onPreviewRecordToggle(
        active: Boolean,
        frames: Flow<PreviewFrame>,
        output: File,
    ): Job? = if (active) {
        recorder.start(frames, output)
    } else {
        recorder.stop()
        null
    }

    /**
     * Stops an active preview recording and an active camera REC, then cancels the scope.
     * The RecordStop is sent through the same Unconfined path as a normal toggle, so with a
     * synchronous source the command reaches it before dispose returns.
     */
    fun dispose() {
        if (recorder.isRecording) recorder.stop()
        if (cameraRecording.getAndSet(false)) {
            val stopJob = scope.launch {
                runCatching { source.send(CameraCommand.RecordStop) }
            }
            stopJob.invokeOnCompletion { scope.cancel() }
        } else {
            scope.cancel()
        }
    }
}
