package com.yourname.astromacro.capture

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.ImageFormat
import android.hardware.camera2.*
import android.media.ImageReader
import android.os.Build
import android.os.Handler
import android.os.HandlerThread
import android.os.PowerManager
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.suspendCancellableCoroutine
import java.io.File
import java.io.FileOutputStream
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.coroutines.resume

class BurstCaptureController(private val context: Context) {
    private val storage = SessionStorage(context)
    private val _telemetry = MutableStateFlow(CaptureTelemetry())
    val telemetry: StateFlow<CaptureTelemetry> = _telemetry

    private val stopRequested = AtomicBoolean(false)

    fun stop() {
        stopRequested.set(true)
    }

    @SuppressLint("MissingPermission")
    suspend fun runSession(config: CaptureConfig) {
        stopRequested.set(false)
        val sessionDir = storage.createSessionDir(config.mode)
        val thread = HandlerThread("Camera2Capture").apply { start() }
        val handler = Handler(thread.looper)

        val cameraManager = context.getSystemService(Context.CAMERA_SERVICE) as CameraManager
        val powerManager = context.getSystemService(Context.POWER_SERVICE) as PowerManager

        var cameraDevice: CameraDevice? = null
        var reader: ImageReader? = null

        try {
            val chars = cameraManager.getCameraCharacteristics(config.cameraId)
            val map = chars.get(CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP)
            val size = map?.getOutputSizes(ImageFormat.JPEG)
                ?.maxByOrNull { it.width * it.height }
                ?: throw IllegalStateException("No JPEG output size")

            reader = ImageReader.newInstance(size.width, size.height, ImageFormat.JPEG, 3)

            cameraDevice = openCameraSuspend(cameraManager, config.cameraId, handler)

            val session = createSessionSuspend(cameraDevice, listOf(reader.surface), handler)

            _telemetry.value = CaptureTelemetry(
                captured = 0,
                target = config.frameCount,
                isRunning = true
            )

            for (i in 1..config.frameCount) {
                if (stopRequested.get()) break

                val freeMb = storage.freeMegabytes()
                if (freeMb < config.minFreeMbGuard) {
                    _telemetry.value = _telemetry.value.copy(
                        skippedLowStorage = true,
                        isRunning = false
                    )
                    break
                }

                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    val thermal = powerManager.currentThermalStatus
                    if (thermal >= config.maxThermalStatusGuard) {
                        _telemetry.value = _telemetry.value.copy(
                            stoppedThermal = true,
                            isRunning = false
                        )
                        break
                    }
                }

                val stepFocus = if (config.mode == CaptureMode.MACRO_BRACKET && config.frameCount > 1) {
                    val maxDiopters = chars.get(CameraCharacteristics.LENS_INFO_MINIMUM_FOCUS_DISTANCE) ?: 0f
                    val progress = (i - 1).toFloat() / (config.frameCount - 1).toFloat()
                    (config.focusDistanceDiopters + progress * (maxDiopters - config.focusDistanceDiopters))
                        .coerceIn(0f, maxDiopters)
                } else {
                    config.focusDistanceDiopters
                }

                val reqBuilder = cameraDevice.createCaptureRequest(CameraDevice.TEMPLATE_STILL_CAPTURE).apply {
                    addTarget(reader.surface)
                    set(CaptureRequest.CONTROL_MODE, CameraMetadata.CONTROL_MODE_OFF)
                    set(CaptureRequest.CONTROL_AE_MODE, CameraMetadata.CONTROL_AE_MODE_OFF)
                    set(CaptureRequest.CONTROL_AF_MODE, CameraMetadata.CONTROL_AF_MODE_OFF)
                    set(CaptureRequest.CONTROL_AWB_LOCK, true)
                    set(CaptureRequest.LENS_FOCUS_DISTANCE, stepFocus)

                    val isoRange = chars.get(CameraCharacteristics.SENSOR_INFO_SENSITIVITY_RANGE)
                    val expRange = chars.get(CameraCharacteristics.SENSOR_INFO_EXPOSURE_TIME_RANGE)
                    val clampedIso = isoRange?.clamp(config.desiredIso) ?: config.desiredIso
                    val clampedExp = expRange?.clamp(config.desiredExposureNs) ?: config.desiredExposureNs

                    val effectiveExp = when (config.frameType) {
                        FrameType.BIAS -> expRange?.lower ?: clampedExp
                        FrameType.DARK, FrameType.LIGHT -> clampedExp
                    }

                    set(CaptureRequest.SENSOR_SENSITIVITY, clampedIso)
                    set(CaptureRequest.SENSOR_EXPOSURE_TIME, effectiveExp)

                    if (config.disableNrAndEdge) {
                        set(CaptureRequest.NOISE_REDUCTION_MODE, CameraMetadata.NOISE_REDUCTION_MODE_OFF)
                        set(CaptureRequest.EDGE_MODE, CameraMetadata.EDGE_MODE_OFF)
                    }
                }

                val outFile = storage.frameFile(
                    sessionDir = sessionDir,
                    type = config.frameType,
                    index = i,
                    stepTag = if (config.mode == CaptureMode.MACRO_BRACKET) "f${"%.2f".format(stepFocus)}" else null
                )

                val result = captureSingleFrame(session, reqBuilder.build(), reader, outFile, handler)
                val actualIso = result.get(CaptureResult.SENSOR_SENSITIVITY)
                val actualExp = result.get(CaptureResult.SENSOR_EXPOSURE_TIME)

                _telemetry.value = _telemetry.value.copy(
                    captured = i,
                    actualIso = actualIso,
                    actualExposureNs = actualExp,
                    lastSavedPath = outFile.absolutePath
                )

                if (i < config.frameCount && config.intervalMs > 0) {
                    delay(config.intervalMs)
                }
            }
        } catch (_: CancellationException) {
            // Normal cancellation
        } catch (t: Throwable) {
            _telemetry.value = _telemetry.value.copy(error = t.message ?: "Capture error")
        } finally {
            _telemetry.value = _telemetry.value.copy(isRunning = false)
            runCatching { cameraDevice?.close() }
            runCatching { reader?.close() }
            thread.quitSafely()
        }
    }

    @SuppressLint("MissingPermission")
    private suspend fun openCameraSuspend(
        manager: CameraManager,
        cameraId: String,
        handler: Handler
    ): CameraDevice = suspendCancellableCoroutine { cont ->
        manager.openCamera(cameraId, object : CameraDevice.StateCallback() {
            override fun onOpened(device: CameraDevice) {
                if (cont.isActive) cont.resume(device) else device.close()
            }
            override fun onDisconnected(device: CameraDevice) {
                device.close()
            }
            override fun onError(device: CameraDevice, error: Int) {
                device.close()
                if (cont.isActive) cont.cancel(IllegalStateException("Camera open error: $error"))
            }
        }, handler)
    }

    @Suppress("DEPRECATION")
    private suspend fun createSessionSuspend(
        device: CameraDevice,
        outputs: List<android.view.Surface>,
        handler: Handler
    ): CameraCaptureSession = suspendCancellableCoroutine { cont ->
        device.createCaptureSession(outputs, object : CameraCaptureSession.StateCallback() {
            override fun onConfigured(session: CameraCaptureSession) {
                if (cont.isActive) cont.resume(session)
            }
            override fun onConfigureFailed(session: CameraCaptureSession) {
                if (cont.isActive) cont.cancel(IllegalStateException("CaptureSession config failed"))
            }
        }, handler)
    }

    private suspend fun captureSingleFrame(
        session: CameraCaptureSession,
        request: CaptureRequest,
        reader: ImageReader,
        outFile: File,
        handler: Handler
    ): TotalCaptureResult = suspendCancellableCoroutine { cont ->
        var capturedResult: TotalCaptureResult? = null
        var imageSaved = false

        fun tryFinish() {
            val res = capturedResult
            if (res != null && imageSaved && cont.isActive) {
                cont.resume(res)
            }
        }

        reader.setOnImageAvailableListener({ ir ->
            val image = ir.acquireLatestImage() ?: return@setOnImageAvailableListener
            image.use {
                val buf = it.planes[0].buffer
                val bytes = ByteArray(buf.remaining())
                buf.get(bytes)
                FileOutputStream(outFile).use { fos -> fos.write(bytes) }
                imageSaved = true
                tryFinish()
            }
        }, handler)

        session.capture(request, object : CameraCaptureSession.CaptureCallback() {
            override fun onCaptureCompleted(
                session: CameraCaptureSession,
                request: CaptureRequest,
                result: TotalCaptureResult
            ) {
                capturedResult = result
                tryFinish()
            }

            override fun onCaptureFailed(
                session: CameraCaptureSession,
                request: CaptureRequest,
                failure: CaptureFailure
            ) {
                if (cont.isActive) {
                    cont.cancel(IllegalStateException("Frame capture failed: ${failure.reason}"))
                }
            }
        }, handler)
    }
}
