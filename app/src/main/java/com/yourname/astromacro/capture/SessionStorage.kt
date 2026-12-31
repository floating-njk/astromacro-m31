package com.yourname.astromacro.capture

import android.content.Context
import android.os.StatFs
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class SessionStorage(private val context: Context) {
    private val rootDir: File by lazy {
        File(context.getExternalFilesDir(null) ?: context.filesDir, "AstroMacroSessions").apply {
            mkdirs()
        }
    }

    fun createSessionDir(mode: CaptureMode): File {
        val stamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())
        return File(rootDir, "${mode.name}_$stamp").apply { mkdirs() }
    }

    fun frameFile(sessionDir: File, type: FrameType, index: Int, stepTag: String? = null): File {
        val sub = File(sessionDir, type.name).apply { mkdirs() }
        val suffix = stepTag?.let { "_$it" } ?: ""
        return File(sub, "${type.name}_${"%04d".format(index)}$suffix.jpg")
    }

    fun freeMegabytes(): Long {
        val stat = StatFs(rootDir.absolutePath)
        return stat.availableBytes / (1024L * 1024L)
    }
}
