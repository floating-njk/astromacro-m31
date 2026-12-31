package com.yourname.astromacro.capture

enum class FrameType { LIGHT, DARK, BIAS }

enum class CaptureMode { ASTRO_BURST, MACRO_BRACKET }

data class CaptureConfig(
    val cameraId: String = "0",
    val mode: CaptureMode = CaptureMode.ASTRO_BURST,
    val frameType: FrameType = FrameType.LIGHT,
    val frameCount: Int = 30,
    val intervalMs: Long = 350L,
    val desiredIso: Int = 800,
    val desiredExposureNs: Long = 100_000_000L, // 100 ms max reported by M31 Camera 0
    val focusDistanceDiopters: Float = 0f, // 0f ~ infinity/far; up to 10f for ~10 cm macro
    val disableNrAndEdge: Boolean = true,
    val minFreeMbGuard: Long = 512L,
    val maxThermalStatusGuard: Int = 2 // THERMAL_STATUS_MODERATE
)

data class CaptureTelemetry(
    val captured: Int = 0,
    val target: Int = 0,
    val skippedLowStorage: Boolean = false,
    val stoppedThermal: Boolean = false,
    val actualIso: Int? = null,
    val actualExposureNs: Long? = null,
    val lastSavedPath: String? = null,
    val isRunning: Boolean = false,
    val error: String? = null
)
