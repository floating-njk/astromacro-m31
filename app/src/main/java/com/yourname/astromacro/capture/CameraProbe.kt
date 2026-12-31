package com.yourname.astromacro.capture

import android.content.Context
import android.graphics.ImageFormat
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import android.hardware.camera2.CameraMetadata
import android.os.Build

data class CameraProbeResult(
    val cameraId: String,
    val facing: String,
    val hardwareLevel: String,
    val supportsRaw: Boolean,
    val rawSizes: List<String>,
    val jpegMaxSize: String,
    val yuvMaxSize: String,
    val exposureRangeNs: String,
    val isoRange: String,
    val minFocusDistanceDiopters: String,
    val supportsManualAe: Boolean,
    val supportsManualAf: Boolean,
    val supportsAwbLock: Boolean
) {
    fun toLogString(): String = buildString {
        appendLine("Device: ${Build.MANUFACTURER} ${Build.MODEL} (Android ${Build.VERSION.RELEASE}, API ${Build.VERSION.SDK_INT})")
        appendLine("Camera ID: $cameraId ($facing)")
        appendLine("Hardware Level: $hardwareLevel")
        appendLine("RAW_SENSOR supported: $supportsRaw")
        if (rawSizes.isNotEmpty()) appendLine("RAW sizes: ${rawSizes.joinToString()}")
        appendLine("Max JPEG: $jpegMaxSize | Max YUV_420_888: $yuvMaxSize")
        appendLine("Exposure Time Range: $exposureRangeNs")
        appendLine("ISO Range: $isoRange")
        appendLine("Min Focus Distance (diopters): $minFocusDistanceDiopters")
        appendLine("Manual AE (OFF): $supportsManualAe | Manual AF (OFF): $supportsManualAf | AWB Lock: $supportsAwbLock")
    }
}

object CameraProbe {
    fun runAll(context: Context): List<CameraProbeResult> {
        val manager = context.getSystemService(Context.CAMERA_SERVICE) as CameraManager
        return manager.cameraIdList.mapNotNull { id ->
            runCatching {
                val c = manager.getCameraCharacteristics(id)
                val facing = when (c.get(CameraCharacteristics.LENS_FACING)) {
                    CameraCharacteristics.LENS_FACING_BACK -> "Back"
                    CameraCharacteristics.LENS_FACING_FRONT -> "Front"
                    CameraCharacteristics.LENS_FACING_EXTERNAL -> "External"
                    else -> "Unknown"
                }

                val hwLevel = when (c.get(CameraCharacteristics.INFO_SUPPORTED_HARDWARE_LEVEL)) {
                    CameraCharacteristics.INFO_SUPPORTED_HARDWARE_LEVEL_FULL -> "FULL"
                    CameraCharacteristics.INFO_SUPPORTED_HARDWARE_LEVEL_3 -> "LEVEL_3"
                    CameraCharacteristics.INFO_SUPPORTED_HARDWARE_LEVEL_LIMITED -> "LIMITED"
                    CameraCharacteristics.INFO_SUPPORTED_HARDWARE_LEVEL_LEGACY -> "LEGACY"
                    else -> "UNKNOWN"
                }

                val caps = c.get(CameraCharacteristics.REQUEST_AVAILABLE_CAPABILITIES) ?: IntArray(0)
                val supportsRaw = caps.contains(CameraCharacteristics.REQUEST_AVAILABLE_CAPABILITIES_RAW)

                val map = c.get(CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP)
                val rawSizes = if (supportsRaw) {
                    map?.getOutputSizes(ImageFormat.RAW_SENSOR)
                        ?.sortedByDescending { it.width * it.height }
                        ?.map { "${it.width}x${it.height}" }
                        ?: emptyList()
                } else emptyList()

                val jpegMax = map?.getOutputSizes(ImageFormat.JPEG)
                    ?.maxByOrNull { it.width * it.height }
                    ?.let { "${it.width}x${it.height}" } ?: "N/A"

                val yuvMax = map?.getOutputSizes(ImageFormat.YUV_420_888)
                    ?.maxByOrNull { it.width * it.height }
                    ?.let { "${it.width}x${it.height}" } ?: "N/A"

                val expRange = c.get(CameraCharacteristics.SENSOR_INFO_EXPOSURE_TIME_RANGE)
                val expText = expRange?.let {
                    val minMs = it.lower / 1_000_000.0
                    val maxS = it.upper / 1_000_000_000.0
                    "${"%.3f".format(minMs)} ms – ${"%.2f".format(maxS)} s"
                } ?: "Not exposed"

                val isoRange = c.get(CameraCharacteristics.SENSOR_INFO_SENSITIVITY_RANGE)
                val isoText = isoRange?.let { "${it.lower} – ${it.upper}" } ?: "Not exposed"

                val minFocus = c.get(CameraCharacteristics.LENS_INFO_MINIMUM_FOCUS_DISTANCE)
                val focusText = minFocus?.let {
                    if (it == 0f) "0.0 (Fixed focus)" else "%.2f (nearest ~%.1f cm)".format(it, 100f / it)
                } ?: "Not exposed"

                val aeModes = c.get(CameraCharacteristics.CONTROL_AE_AVAILABLE_MODES) ?: IntArray(0)
                val afModes = c.get(CameraCharacteristics.CONTROL_AF_AVAILABLE_MODES) ?: IntArray(0)
                val awbLock = c.get(CameraCharacteristics.CONTROL_AWB_LOCK_AVAILABLE) ?: false

                CameraProbeResult(
                    cameraId = id,
                    facing = facing,
                    hardwareLevel = hwLevel,
                    supportsRaw = supportsRaw,
                    rawSizes = rawSizes,
                    jpegMaxSize = jpegMax,
                    yuvMaxSize = yuvMax,
                    exposureRangeNs = expText,
                    isoRange = isoText,
                    minFocusDistanceDiopters = focusText,
                    supportsManualAe = aeModes.contains(CameraMetadata.CONTROL_AE_MODE_OFF),
                    supportsManualAf = afModes.contains(CameraMetadata.CONTROL_AF_MODE_OFF),
                    supportsAwbLock = awbLock
                )
            }.getOrNull()
        }
    }
}
