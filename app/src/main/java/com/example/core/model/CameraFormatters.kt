package com.example.core.model

import kotlin.math.abs
import kotlin.math.roundToInt

object CameraFormatters {

    val STANDARD_SHUTTER_DENOMINATORS = listOf(
        8000, 4000, 2000, 1000, 500, 250, 125, 60, 50, 30, 25, 15, 8, 4, 2, 1
    )

    val STANDARD_ISOS = listOf(
        50, 64, 80, 100, 125, 160, 200, 250, 320, 400, 500, 640, 800, 1000, 1250, 1600, 2500, 3200, 6400, 12800
    )

    fun formatShutter(exposureTimeNs: Long): String {
        if (exposureTimeNs <= 0L) return "AUTO"
        val seconds = exposureTimeNs / 1_000_000_000.0
        return if (seconds >= 0.75) {
            String.format("%.1f\"", seconds)
        } else {
            val denom = (1.0 / seconds).roundToInt().coerceAtLeast(1)
            "1/$denom"
        }
    }

    fun formatShutterAngle(exposureTimeNs: Long, fps: Int): String {
        if (exposureTimeNs <= 0L || fps <= 0) return "--°"
        val framePeriodNs = 1_000_000_000.0 / fps.toDouble()
        val angle = (exposureTimeNs / framePeriodNs) * 360.0
        return "${angle.roundToInt()}°"
    }

    fun target180ShutterNs(fps: Int): Long {
        if (fps <= 0) return 16_666_667L
        return (1_000_000_000.0 / (fps * 2.0)).toLong()
    }

    fun isNear180Shutter(exposureTimeNs: Long, fps: Int): Boolean {
        if (exposureTimeNs <= 0L || fps <= 0) return true
        val target = target180ShutterNs(fps)
        val ratio = exposureTimeNs.toDouble() / target.toDouble()
        return ratio in 0.80..1.25
    }

    fun supportedShutters(minNs: Long, maxNs: Long): List<Long> {
        val list = mutableListOf<Long>()
        for (denom in STANDARD_SHUTTER_DENOMINATORS) {
            val ns = (1_000_000_000.0 / denom).toLong()
            if (ns in minNs..maxNs) {
                list.add(ns)
            }
        }
        // Include longer exposures up to 30s if supported
        val longSecs = listOf(2L, 4L, 8L, 15L, 30L)
        for (s in longSecs) {
            val ns = s * 1_000_000_000L
            if (ns in minNs..maxNs) {
                list.add(ns)
            }
        }
        if (list.isEmpty() && maxNs > 0L) {
            list.add(minNs.coerceAtLeast(1L))
            if (maxNs > minNs) list.add(maxNs)
        }
        return list.sorted()
    }

    fun supportedIsos(minIso: Int, maxIso: Int): List<Int> {
        val filtered = STANDARD_ISOS.filter { it in minIso..maxIso }
        return if (filtered.isNotEmpty()) filtered else listOf(minIso.coerceAtLeast(50), maxIso.coerceAtLeast(minIso))
    }

    fun formatEv(evStops: Float): String {
        val rounded = (evStops * 10f).roundToInt() / 10f
        return when {
            abs(rounded) < 0.05f -> "0.0"
            rounded > 0f -> "+${String.format("%.1f", rounded)}"
            else -> String.format("%.1f", rounded)
        }
    }

    fun formatStorageEstimateMbPerMin(bitrateMbps: Int, includePcmAudio: Boolean): Float {
        val audioMbps = if (includePcmAudio) 2.304f else 0.32f
        return ((bitrateMbps + audioMbps) * 60f) / 8f
    }
}
