package com.yourname.astromacro.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import com.yourname.astromacro.capture.BurstCaptureController
import com.yourname.astromacro.capture.CameraProbe
import com.yourname.astromacro.capture.CaptureConfig
import com.yourname.astromacro.capture.CaptureMode
import com.yourname.astromacro.capture.FrameType
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

@Composable
fun ProbeScreen(modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    val controller = remember { BurstCaptureController(context) }
    val telemetry by controller.telemetry.collectAsState()

    var probeLog by remember { mutableStateOf("Tap 'Run Camera Probe' to inspect SM-M315F.") }
    var mode by remember { mutableStateOf(CaptureMode.ASTRO_BURST) }
    var frameType by remember { mutableStateOf(FrameType.LIGHT) }
    var frameCount by remember { mutableIntStateOf(20) }
    var desiredIso by remember { mutableIntStateOf(800) }
    var captureJob by remember { mutableStateOf<Job?>(null) }

    Column(
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Text("AstroMacro M31 — Probe & Capture", style = MaterialTheme.typography.titleLarge)

        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(
                onClick = {
                    val results = CameraProbe.runAll(context)
                    probeLog = if (results.isEmpty()) {
                        "No cameras returned."
                    } else {
                        results.joinToString("\n\n") { it.toLogString() }
                    }
                }
            ) {
                Text("Run Camera Probe")
            }

            if (!telemetry.isRunning) {
                Button(
                    onClick = {
                        val exposureNs = if (mode == CaptureMode.ASTRO_BURST) {
                            100_000_000L
                        } else {
                            16_666_667L
                        }
                        val config = CaptureConfig(
                            cameraId = "0",
                            mode = mode,
                            frameType = frameType,
                            frameCount = frameCount,
                            desiredIso = desiredIso,
                            desiredExposureNs = exposureNs,
                            focusDistanceDiopters = if (mode == CaptureMode.MACRO_BRACKET) 2f else 0f
                        )
                        captureJob = scope.launch {
                            controller.runSession(config)
                        }
                    }
                ) {
                    Text("Start Burst")
                }
            } else {
                OutlinedButton(
                    onClick = {
                        controller.stop()
                        captureJob?.cancel()
                    }
                ) {
                    Text("Stop")
                }
            }
        }

        Text("Mode", style = MaterialTheme.typography.labelLarge)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            CaptureMode.entries.forEach { m ->
                FilterChip(
                    selected = mode == m,
                    onClick = { mode = m },
                    label = { Text(m.name) }
                )
            }
        }

        Text("Frame Type", style = MaterialTheme.typography.labelLarge)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FrameType.entries.forEach { ft ->
                FilterChip(
                    selected = frameType == ft,
                    onClick = { frameType = ft },
                    label = { Text(ft.name) }
                )
            }
        }

        Text("Frames: $frameCount")
        Slider(
            value = frameCount.toFloat(),
            onValueChange = { frameCount = it.toInt().coerceIn(1, 100) },
            valueRange = 1f..100f
        )

        Text("Target ISO: $desiredIso")
        Slider(
            value = desiredIso.toFloat(),
            onValueChange = { desiredIso = (it.toInt() / 50 * 50).coerceIn(50, 3200) },
            valueRange = 50f..3200f
        )

        Surface(tonalElevation = 2.dp, modifier = Modifier.fillMaxWidth()) {
            Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text("Telemetry", style = MaterialTheme.typography.titleSmall)
                Text("Progress: ${telemetry.captured} / ${telemetry.target} (running=${telemetry.isRunning})")
                Text("Actual ISO: ${telemetry.actualIso ?: "-"} | Exp ns: ${telemetry.actualExposureNs ?: "-"}")
                if (telemetry.skippedLowStorage) Text("Stopped: low storage guard")
                if (telemetry.stoppedThermal) Text("Stopped: thermal guard")
                telemetry.error?.let { Text("Error: $it", color = MaterialTheme.colorScheme.error) }
                telemetry.lastSavedPath?.let { Text("Last file: $it", style = MaterialTheme.typography.bodySmall) }
            }
        }

        Spacer(modifier = Modifier.height(4.dp))

        Surface(tonalElevation = 1.dp, modifier = Modifier.fillMaxWidth()) {
            Text(
                text = probeLog,
                fontFamily = FontFamily.Monospace,
                style = MaterialTheme.typography.bodySmall,
                modifier = Modifier.padding(12.dp)
            )
        }
    }
}
