package com.example.engine.telemetry

import kotlin.math.max

data class FrameScopeData(
    val lumaHistogram: FloatArray,
    val redHistogram: FloatArray,
    val greenHistogram: FloatArray,
    val blueHistogram: FloatArray,
    val waveformColumns: FloatArray,
    val highlightClipPercent: Float,
    val shadowClipPercent: Float,
    val averageLuma: Float
)

/**
 * Computes real-time luminance/RGB histograms, waveform monitor columns,
 * and highlight/shadow clipping percentages from sampled preview pixels.
 */
object LiveTelemetryAnalyzer {

    const val HIST_BINS = 32
    const val WAVE_COLS = 48

    fun analyzeRgbaBuffer(rgba: ByteArray, width: Int, height: Int): FrameScopeData {
        val lumaBins = FloatArray(HIST_BINS)
        val rBins = FloatArray(HIST_BINS)
        val gBins = FloatArray(HIST_BINS)
        val bBins = FloatArray(HIST_BINS)
        val waveBins = FloatArray(WAVE_COLS)
        val waveCounts = IntArray(WAVE_COLS)

        var hiClip = 0
        var shClip = 0
        var total = 0
        var lumaSum = 0.0

        val stride = 4
        for (y in 0 until height) {
            val rowOff = y * width * stride
            for (x in 0 until width) {
                val idx = rowOff + x * stride
                if (idx + 2 >= rgba.size) break
                val r = rgba[idx].toInt() and 0xFF
                val g = rgba[idx + 1].toInt() and 0xFF
                val b = rgba[idx + 2].toInt() and 0xFF
                val luma = (0.2126f * r + 0.7152f * g + 0.0722f * b).coerceIn(0f, 255f)

                val lBin = ((luma / 256f) * HIST_BINS).toInt().coerceIn(0, HIST_BINS - 1)
                val rBin = ((r / 256f) * HIST_BINS).toInt().coerceIn(0, HIST_BINS - 1)
                val gBin = ((g / 256f) * HIST_BINS).toInt().coerceIn(0, HIST_BINS - 1)
                val bBin = ((b / 256f) * HIST_BINS).toInt().coerceIn(0, HIST_BINS - 1)
                lumaBins[lBin]++
                rBins[rBin]++
                gBins[gBin]++
                bBins[bBin]++

                val col = ((x.toFloat() / width.coerceAtLeast(1)) * WAVE_COLS).toInt().coerceIn(0, WAVE_COLS - 1)
                waveBins[col] += luma / 255f
                waveCounts[col]++

                if (luma >= 248f) hiClip++
                if (luma <= 7f) shClip++
                lumaSum += luma / 255.0
                total++
            }
        }

        val maxL = lumaBins.maxOrNull()?.coerceAtLeast(1f) ?: 1f
        val maxRgb = max(
            rBins.maxOrNull() ?: 1f,
            max(gBins.maxOrNull() ?: 1f, bBins.maxOrNull() ?: 1f)
        ).coerceAtLeast(1f)

        for (i in 0 until HIST_BINS) {
            lumaBins[i] = (lumaBins[i] / maxL).coerceIn(0f, 1f)
            rBins[i] = (rBins[i] / maxRgb).coerceIn(0f, 1f)
            gBins[i] = (gBins[i] / maxRgb).coerceIn(0f, 1f)
            bBins[i] = (bBins[i] / maxRgb).coerceIn(0f, 1f)
        }
        for (c in 0 until WAVE_COLS) {
            waveBins[c] = if (waveCounts[c] > 0) (waveBins[c] / waveCounts[c]).coerceIn(0f, 1f) else 0f
        }

        val denom = total.coerceAtLeast(1).toFloat()
        return FrameScopeData(
            lumaHistogram = lumaBins,
            redHistogram = rBins,
            greenHistogram = gBins,
            blueHistogram = bBins,
            waveformColumns = waveBins,
            highlightClipPercent = (hiClip * 100f) / denom,
            shadowClipPercent = (shClip * 100f) / denom,
            averageLuma = (lumaSum / denom).toFloat()
        )
    }
}
