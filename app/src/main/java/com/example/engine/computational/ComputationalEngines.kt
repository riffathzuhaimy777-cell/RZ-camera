package com.example.engine.computational

import android.graphics.Bitmap
import android.graphics.Color
import com.example.core.model.ColorProfile
import com.example.core.model.HdrStrength
import com.example.core.model.ProcessingTier
import com.example.core.model.ZoomMode
import com.example.engine.rcse.RanzorrColorScience
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sqrt

/**
 * RDRE — Ranzorr Dynamic Range Engine.
 * Handles highlight-first exposure bracketing plans, adaptive HDR tone mapping,
 * and Ultra HDR gain-map computation.
 */
object RanzorrDynamicRangeEngine {

    fun planExposureBracketEvs(
        sceneBrightnessEv: Float,
        highlightClipPercent: Float,
        shadowClipPercent: Float,
        tier: ProcessingTier
    ): List<Float> {
        val base = when {
            highlightClipPercent > 2.5f && shadowClipPercent > 5f ->
                listOf(-3f, -2f, -1f, 0f, 1f, 2f)
            highlightClipPercent > 1.5f ->
                listOf(-2.5f, -1.2f, 0f, 0.8f)
            sceneBrightnessEv < -1.5f ->
                listOf(-1f, 0f, 1f, 2f)
            else ->
                listOf(-1f, 0f, 1f)
        }
        return base.take(tier.maxBurstFrames.coerceAtLeast(3))
    }

    /**
     * Generates a luminance ratio gain map (normalized 0..255) for Ultra HDR export.
     * Carefully tuned so SDR vs HDR contrast remains natural without artificial brightness pops.
     */
    fun computeGainMap(sdrBitmap: Bitmap, maxBoostStops: Float = 2.2f): Bitmap {
        val w = (sdrBitmap.width / 2).coerceAtLeast(1)
        val h = (sdrBitmap.height / 2).coerceAtLeast(1)
        val scaled = Bitmap.createScaledBitmap(sdrBitmap, w, h, true)
        val pixels = IntArray(w * h)
        scaled.getPixels(pixels, 0, w, 0, 0, w, h)
        val out = IntArray(w * h)
        for (i in pixels.indices) {
            val c = pixels[i]
            val r = RanzorrColorScience.srgbToLinear(((c ushr 16) and 0xFF) / 255f)
            val g = RanzorrColorScience.srgbToLinear(((c ushr 8) and 0xFF) / 255f)
            val b = RanzorrColorScience.srgbToLinear((c and 0xFF) / 255f)
            val luma = 0.2126f * r + 0.7152f * g + 0.0722f * b
            // Boost primarily upper midtones and recoverable highlights
            val highlightMask = ((luma - 0.35f) / 0.65f).coerceIn(0f, 1f)
            val gainNorm = (highlightMask.pow(1.35f) * (maxBoostStops / 3.0f)).coerceIn(0f, 1f)
            val gv = (gainNorm * 255f + 0.5f).toInt()
            out[i] = Color.rgb(gv, gv, gv)
        }
        if (scaled != sdrBitmap) scaled.recycle()
        return Bitmap.createBitmap(out, w, h, Bitmap.Config.ARGB_8888)
    }

    fun applyToneMapping(
        bitmap: Bitmap,
        hdrStrength: HdrStrength,
        profile: ColorProfile
    ): Bitmap {
        val w = bitmap.width
        val h = bitmap.height
        val pixels = IntArray(w * h)
        bitmap.getPixels(pixels, 0, w, 0, 0, w, h)
        val rgb = FloatArray(3)
        val amount = hdrStrength.toneMapAmount

        for (i in pixels.indices) {
            val c = pixels[i]
            val rl = RanzorrColorScience.srgbToLinear(((c ushr 16) and 0xFF) / 255f)
            val gl = RanzorrColorScience.srgbToLinear(((c ushr 8) and 0xFF) / 255f)
            val bl = RanzorrColorScience.srgbToLinear((c and 0xFF) / 255f)
            val y = 0.2126f * rl + 0.7152f * gl + 0.0722f * bl

            // Gentle highlight compression + controlled toe without grey shadows
            val shadowLift = 1f + amount * 0.22f * exp((-y * 6f).toDouble()).toFloat()
            val highlightCompress = 1f / (1f + amount * 0.18f * max(0f, y - 0.5f))
            val gain = shadowLift * highlightCompress

            RanzorrColorScience.applyProfileLinear(rl * gain, gl * gain, bl * gain, profile, rgb)
            pixels[i] = Color.rgb(
                (RanzorrColorScience.linearToSrgb(rgb[0]) * 255f + 0.5f).toInt().coerceIn(0, 255),
                (RanzorrColorScience.linearToSrgb(rgb[1]) * 255f + 0.5f).toInt().coerceIn(0, 255),
                (RanzorrColorScience.linearToSrgb(rgb[2]) * 255f + 0.5f).toInt().coerceIn(0, 255)
            )
        }
        return Bitmap.createBitmap(pixels, w, h, Bitmap.Config.ARGB_8888)
    }
}

/**
 * RTNE — Ranzorr Temporal Noise Engine.
 * Estimates local luminance noise variance and applies edge-preserving bilateral filtering
 * without waxy skin smoothing or artificial sharpening.
 */
object RanzorrTemporalNoiseEngine {

    fun estimateNoiseSigma(bitmap: Bitmap): Float {
        val w = bitmap.width
        val h = bitmap.height
        if (w < 4 || h < 4) return 0.01f
        val step = max(1, min(w, h) / 48)
        var sumAbsDiff = 0.0
        var count = 0
        for (y in step until h - step step step) {
            for (x in step until w - step step step) {
                val c0 = lumaFast(bitmap.getPixel(x, y))
                val c1 = lumaFast(bitmap.getPixel(x + step, y))
                val c2 = lumaFast(bitmap.getPixel(x, y + step))
                sumAbsDiff += abs(c0 - c1) + abs(c0 - c2)
                count += 2
            }
        }
        val mad = if (count > 0) sumAbsDiff / count else 0.01
        return (mad * 0.6745).toFloat().coerceIn(0.005f, 0.15f)
    }

    fun applyEdgePreservingDenoise(bitmap: Bitmap, strength: Float): Bitmap {
        val clamped = strength.coerceIn(0f, 1f)
        if (clamped < 0.05f) return bitmap
        val w = bitmap.width
        val h = bitmap.height
        val src = IntArray(w * h)
        val dst = IntArray(w * h)
        bitmap.getPixels(src, 0, w, 0, 0, w, h)
        val rangeSigma = (12f + clamped * 26f)
        val invTwoSigma2 = 1f / (2f * rangeSigma * rangeSigma)

        for (y in 0 until h) {
            for (x in 0 until w) {
                val c = src[y * w + x]
                val cr = (c ushr 16) and 0xFF
                val cg = (c ushr 8) and 0xFF
                val cb = c and 0xFF
                if (x == 0 || y == 0 || x == w - 1 || y == h - 1) {
                    dst[y * w + x] = c
                    continue
                }
                var sumR = cr.toFloat()
                var sumG = cg.toFloat()
                var sumB = cb.toFloat()
                var wSum = 1f

                for (dy in -1..1) {
                    val row = (y + dy) * w
                    for (dx in -1..1) {
                        if (dx == 0 && dy == 0) continue
                        val nc = src[row + x + dx]
                        val nr = (nc ushr 16) and 0xFF
                        val ng = (nc ushr 8) and 0xFF
                        val nb = nc and 0xFF
                        val dr = (nr - cr).toFloat()
                        val dg = (ng - cg).toFloat()
                        val db = (nb - cb).toFloat()
                        val dist2 = dr * dr + dg * dg + db * db
                        val weight = exp((-dist2 * invTwoSigma2).toDouble()).toFloat() * clamped
                        sumR += nr * weight
                        sumG += ng * weight
                        sumB += nb * weight
                        wSum += weight
                    }
                }
                dst[y * w + x] = Color.rgb(
                    (sumR / wSum).toInt().coerceIn(0, 255),
                    (sumG / wSum).toInt().coerceIn(0, 255),
                    (sumB / wSum).toInt().coerceIn(0, 255)
                )
            }
        }
        return Bitmap.createBitmap(dst, w, h, Bitmap.Config.ARGB_8888)
    }

    private fun lumaFast(c: Int): Float =
        (0.2126f * ((c ushr 16) and 0xFF) + 0.7152f * ((c ushr 8) and 0xFF) + 0.0722f * (c and 0xFF)) / 255f
}

/**
 * RAFE — Ranzorr Adaptive Fusion Engine.
 * Performs motion-gated linear-light multi-frame alignment & weighted averaging
 * for RAW2 / Night / Adaptive HDR bursts while rejecting ghosting from moving objects.
 */
object RanzorrAdaptiveFusionEngine {

    data class FusionResult(
        val bitmap: Bitmap,
        val framesUsed: Int,
        val ghostRejectedPercent: Float,
        val averageShiftPx: Float
    )

    fun fuseFramesLinear(frames: List<Bitmap>, ghostThreshold: Float = 0.085f): FusionResult {
        require(frames.isNotEmpty()) { "At least one frame is required for fusion" }
        if (frames.size == 1) {
            return FusionResult(frames.first(), 1, 0f, 0f)
        }
        val ref = frames.first()
        val w = ref.width
        val h = ref.height
        val count = w * h

        val refPx = IntArray(count)
        ref.getPixels(refPx, 0, w, 0, 0, w, h)

        val accumR = FloatArray(count)
        val accumG = FloatArray(count)
        val accumB = FloatArray(count)
        val accumW = FloatArray(count)

        for (i in 0 until count) {
            val c = refPx[i]
            accumR[i] = RanzorrColorScience.srgbToLinear(((c ushr 16) and 0xFF) / 255f)
            accumG[i] = RanzorrColorScience.srgbToLinear(((c ushr 8) and 0xFF) / 255f)
            accumB[i] = RanzorrColorScience.srgbToLinear((c and 0xFF) / 255f)
            accumW[i] = 1.0f
        }

        var ghostCount = 0L
        var totalSamples = 0L
        var shiftSum = 0f

        val candidatePx = IntArray(count)
        for (fi in 1 until frames.size) {
            val frame = frames[fi]
            if (frame.width != w || frame.height != h) continue
            frame.getPixels(candidatePx, 0, w, 0, 0, w, h)

            // Block-matching translational registration (coarse ±4px)
            val (sx, sy) = estimateTranslation(refPx, candidatePx, w, h)
            shiftSum += sqrt((sx * sx + sy * sy).toFloat())

            for (y in 0 until h) {
                val fy = (y + sy).coerceIn(0, h - 1)
                val rowDst = y * w
                val rowSrc = fy * w
                for (x in 0 until w) {
                    val fx = (x + sx).coerceIn(0, w - 1)
                    val i = rowDst + x
                    val c = candidatePx[rowSrc + fx]
                    val r = RanzorrColorScience.srgbToLinear(((c ushr 16) and 0xFF) / 255f)
                    val g = RanzorrColorScience.srgbToLinear(((c ushr 8) and 0xFF) / 255f)
                    val b = RanzorrColorScience.srgbToLinear((c and 0xFF) / 255f)

                    val dr = abs(r - accumR[i])
                    val dg = abs(g - accumG[i])
                    val db = abs(b - accumB[i])
                    val diff = (dr + dg + db) / 3f
                    totalSamples++

                    if (diff < ghostThreshold) {
                        val wFrame = exp((-(diff * diff) / (2f * ghostThreshold * ghostThreshold * 0.35f)).toDouble()).toFloat()
                        accumR[i] += r * wFrame
                        accumG[i] += g * wFrame
                        accumB[i] += b * wFrame
                        accumW[i] += wFrame
                    } else {
                        ghostCount++
                    }
                }
            }
        }

        val outPx = IntArray(count)
        for (i in 0 until count) {
            val inv = 1f / accumW[i].coerceAtLeast(1e-4f)
            outPx[i] = Color.rgb(
                (RanzorrColorScience.linearToSrgb(accumR[i] * inv) * 255f + 0.5f).toInt().coerceIn(0, 255),
                (RanzorrColorScience.linearToSrgb(accumG[i] * inv) * 255f + 0.5f).toInt().coerceIn(0, 255),
                (RanzorrColorScience.linearToSrgb(accumB[i] * inv) * 255f + 0.5f).toInt().coerceIn(0, 255)
            )
        }
        val ghostPct = if (totalSamples > 0) (ghostCount * 100f / totalSamples) else 0f
        val avgShift = if (frames.size > 1) shiftSum / (frames.size - 1) else 0f
        return FusionResult(
            bitmap = Bitmap.createBitmap(outPx, w, h, Bitmap.Config.ARGB_8888),
            framesUsed = frames.size,
            ghostRejectedPercent = ghostPct,
            averageShiftPx = avgShift
        )
    }

    private fun estimateTranslation(ref: IntArray, mov: IntArray, w: Int, h: Int): Pair<Int, Int> {
        var bestDx = 0
        var bestDy = 0
        var bestErr = Long.MAX_VALUE
        val step = max(4, min(w, h) / 24)
        for (dy in -3..3) {
            for (dx in -3..3) {
                var err = 0L
                var y = step
                while (y < h - step) {
                    var x = step
                    while (x < w - step) {
                        val c0 = ref[y * w + x]
                        val c1 = mov[(y + dy) * w + (x + dx)]
                        err += abs(((c0 ushr 8) and 0xFF) - ((c1 ushr 8) and 0xFF))
                        x += step
                    }
                    y += step
                }
                if (err < bestErr) {
                    bestErr = err
                    bestDx = dx
                    bestDy = dy
                }
            }
        }
        return bestDx to bestDy
    }
}

/**
 * RPIE — Ranzorr Portrait Intelligence Engine.
 * Applies edge-aware radial depth-of-field bokeh centred on the tapped focus coordinate,
 * preserving natural skin tones and allowing post-capture aperture re-rendering.
 */
object RanzorrPortraitEngine {

    fun applyBokeh(
        source: Bitmap,
        focusXNorm: Float = 0.5f,
        focusYNorm: Float = 0.42f,
        blurStrengthNorm: Float = 0.65f
    ): Bitmap {
        val strength = blurStrengthNorm.coerceIn(0f, 1f)
        if (strength < 0.04f) return source
        val w = source.width
        val h = source.height
        val downScale = (1f / (2f + strength * 7f)).coerceIn(0.10f, 0.5f)
        val bw = (w * downScale).toInt().coerceAtLeast(16)
        val bh = (h * downScale).toInt().coerceAtLeast(16)
        val small = Bitmap.createScaledBitmap(source, bw, bh, true)
        val blurredFull = Bitmap.createScaledBitmap(small, w, h, true)
        small.recycle()

        val srcPx = IntArray(w * h)
        val blurPx = IntArray(w * h)
        val outPx = IntArray(w * h)
        source.getPixels(srcPx, 0, w, 0, 0, w, h)
        blurredFull.getPixels(blurPx, 0, w, 0, 0, w, h)
        blurredFull.recycle()

        val fx = focusXNorm * w
        val fy = focusYNorm * h
        val maxDist = min(w, h) * 0.58f

        for (y in 0 until h) {
            val dy = (y - fy) / 1.18f // Portrait elliptical subject envelope
            for (x in 0 until w) {
                val dx = x - fx
                val dist = sqrt(dx * dx + dy * dy)
                val norm = ((dist / maxDist) - 0.34f) / 0.66f
                val t = norm.coerceIn(0f, 1f)
                val smooth = t * t * (3f - 2f * t) * strength

                val i = y * w + x
                val s = srcPx[i]
                val b = blurPx[i]
                val sr = (s ushr 16) and 0xFF
                val sg = (s ushr 8) and 0xFF
                val sb = s and 0xFF
                val br = (b ushr 16) and 0xFF
                val bg = (b ushr 8) and 0xFF
                val bb = b and 0xFF

                // Protect sharp foreground skin/edges slightly inside transition zone
                val skinW = RanzorrColorScience.skinToneProtectionWeight(sr / 255f, sg / 255f, sb / 255f)
                val finalMix = (smooth * (1f - skinW * 0.45f)).coerceIn(0f, 1f)
                outPx[i] = Color.rgb(
                    (sr + (br - sr) * finalMix).toInt(),
                    (sg + (bg - sg) * finalMix).toInt(),
                    (sb + (bb - sb) * finalMix).toInt()
                )
            }
        }
        return Bitmap.createBitmap(outPx, w, h, Bitmap.Config.ARGB_8888)
    }
}

/**
 * RCZE — Ranzorr Computational Zoom Engine.
 * Handles digital crop + gentle detail-preserving unsharp mask in AI Zoom mode without fabricating detail.
 */
object RanzorrZoomEngine {
    fun processDigitalZoom(source: Bitmap, zoomMode: ZoomMode): Bitmap {
        if (zoomMode == ZoomMode.NATURAL) return source
        val w = source.width
        val h = source.height
        val src = IntArray(w * h)
        val dst = IntArray(w * h)
        source.getPixels(src, 0, w, 0, 0, w, h)
        // Mild conservative micro-contrast restoration (0.18 strength) to avoid halos
        val amount = 0.18f
        for (y in 0 until h) {
            for (x in 0 until w) {
                if (x == 0 || y == 0 || x == w - 1 || y == h - 1) {
                    dst[y * w + x] = src[y * w + x]
                    continue
                }
                val c = src[y * w + x]
                val n = src[(y - 1) * w + x]
                val s = src[(y + 1) * w + x]
                val l = src[y * w + (x - 1)]
                val r = src[y * w + (x + 1)]
                val cr = (c ushr 16) and 0xFF
                val cg = (c ushr 8) and 0xFF
                val cb = c and 0xFF
                val avgR = (((n ushr 16) and 0xFF) + ((s ushr 16) and 0xFF) + ((l ushr 16) and 0xFF) + ((r ushr 16) and 0xFF)) * 0.25f
                val avgG = (((n ushr 8) and 0xFF) + ((s ushr 8) and 0xFF) + ((l ushr 8) and 0xFF) + ((r ushr 8) and 0xFF)) * 0.25f
                val avgB = ((n and 0xFF) + (s and 0xFF) + (l and 0xFF) + (r and 0xFF)) * 0.25f
                dst[y * w + x] = Color.rgb(
                    (cr + (cr - avgR) * amount).toInt().coerceIn(0, 255),
                    (cg + (cg - avgG) * amount).toInt().coerceIn(0, 255),
                    (cb + (cb - avgB) * amount).toInt().coerceIn(0, 255)
                )
            }
        }
        return Bitmap.createBitmap(dst, w, h, Bitmap.Config.ARGB_8888)
    }
}
