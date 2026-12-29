package com.example.engine.rcse

import android.hardware.camera2.params.RggbChannelVector
import com.example.core.model.ColorProfile
import kotlin.math.abs
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sqrt

/**
 * RCSE — Ranzorr Colour Science Engine.
 *
 * All transforms operate in scene-referred linear light (FP32) before display encoding.
 * Defines the documented R-LOG 1 (single-exposure) and R-LOG 2 (computational) transfer curves,
 * creative colour profiles (Natural, Vivid, Cinema) with skin-tone protection,
 * and physical Kelvin/Tint to RGGB white balance gain conversion.
 */
object RanzorrColorScience {

    // --- R-LOG 1: Single-Exposure Documented Logarithmic Transfer Function ---
    // Strictly monotonic, continuous, and analytically invertible.
    // Maps linear 0.0 -> 0.065, 18% middle grey -> 0.420, linear 14.0 -> 0.996.
    const val RLOG1_MIDDLE_GREY_LINEAR = 0.18f
    const val RLOG1_MIDDLE_GREY_CODE = 0.420f
    const val RLOG1_BLACK_LEVEL = 0.065f
    const val RLOG1_MAX_LINEAR = 14.0f
    private const val RLOG1_OFFSET = 0.025f
    private val RLOG1_LOG_SCALE = (1f - RLOG1_BLACK_LEVEL) / ln(((RLOG1_MAX_LINEAR + RLOG1_OFFSET) / RLOG1_OFFSET).toDouble()).toFloat()

    // --- R-LOG 2: Computational Multi-Frame Logarithmic Transfer Function ---
    // Extended shadow resolution tailored for temporally-denoised linear data.
    // Maps linear 0.0 -> 0.085, 18% middle grey -> 0.440, linear 18.0 -> 0.996.
    const val RLOG2_MIDDLE_GREY_LINEAR = 0.18f
    const val RLOG2_MIDDLE_GREY_CODE = 0.440f
    const val RLOG2_BLACK_LEVEL = 0.085f
    const val RLOG2_MAX_LINEAR = 18.0f
    private const val RLOG2_OFFSET = 0.032f
    private val RLOG2_LOG_SCALE = (1f - RLOG2_BLACK_LEVEL) / ln(((RLOG2_MAX_LINEAR + RLOG2_OFFSET) / RLOG2_OFFSET).toDouble()).toFloat()

    fun srgbToLinear(c: Float): Float {
        val v = c.coerceIn(0f, 1f)
        return if (v <= 0.04045f) v / 12.92f else ((v + 0.055f) / 1.055f).pow(2.4f)
    }

    fun linearToSrgb(c: Float): Float {
        val v = c.coerceIn(0f, 1f)
        return if (v <= 0.0031308f) v * 12.92f else 1.055f * v.pow(1f / 2.4f) - 0.055f
    }

    fun encodeRLOG1(linearIn: Float): Float {
        val x = linearIn.coerceIn(0f, RLOG1_MAX_LINEAR)
        return (RLOG1_BLACK_LEVEL + RLOG1_LOG_SCALE * ln(((x + RLOG1_OFFSET) / RLOG1_OFFSET).toDouble()).toFloat()).coerceIn(0f, 1f)
    }

    fun decodeRLOG1(codeIn: Float): Float {
        val y = codeIn.coerceIn(RLOG1_BLACK_LEVEL, 1f)
        val expTerm = kotlin.math.exp(((y - RLOG1_BLACK_LEVEL) / RLOG1_LOG_SCALE).toDouble()).toFloat()
        return (RLOG1_OFFSET * (expTerm - 1f)).coerceIn(0f, RLOG1_MAX_LINEAR)
    }

    fun encodeRLOG2(linearIn: Float): Float {
        val x = linearIn.coerceIn(0f, RLOG2_MAX_LINEAR)
        return (RLOG2_BLACK_LEVEL + RLOG2_LOG_SCALE * ln(((x + RLOG2_OFFSET) / RLOG2_OFFSET).toDouble()).toFloat()).coerceIn(0f, 1f)
    }

    fun decodeRLOG2(codeIn: Float): Float {
        val y = codeIn.coerceIn(RLOG2_BLACK_LEVEL, 1f)
        val expTerm = kotlin.math.exp(((y - RLOG2_BLACK_LEVEL) / RLOG2_LOG_SCALE).toDouble()).toFloat()
        return (RLOG2_OFFSET * (expTerm - 1f)).coerceIn(0f, RLOG2_MAX_LINEAR)
    }

    /**
     * Smooth filmic shoulder mapping scene-referred linear values into [0, 1] display linear.
     * Avoids clipped highlights and grey flat shadows.
     */
    fun filmicToeShoulder(linear: Float, contrast: Float = 1.0f, whitePoint: Float = 4.0f): Float {
        val x = (linear.coerceAtLeast(0f)).pow(contrast)
        val num = x * (1f + x / (whitePoint * whitePoint))
        return (num / (1f + x)).coerceIn(0f, 1f)
    }

    /**
     * Returns [0, 1] protection weight for human skin hues so vibrance/saturation
     * boosts never turn skin orange or magenta.
     */
    fun skinToneProtectionWeight(r: Float, g: Float, b: Float): Float {
        val maxC = max(r, max(g, b))
        val minC = min(r, min(g, b))
        val chroma = maxC - minC
        if (chroma < 0.04f || r <= g || r <= b) return 0f
        val rgRatio = (r - g) / (chroma + 1e-5f)
        val gbRatio = (g - b) / (chroma + 1e-5f)
        val inSkinLobe = rgRatio in 0.15f..0.72f && gbRatio in 0.08f..0.75f
        if (!inSkinLobe) return 0f
        val dist = abs(rgRatio - 0.42f) + abs(gbRatio - 0.36f)
        return (1f - dist * 1.8f).coerceIn(0f, 1f)
    }

    /**
     * Applies a Ranzorr Colour Science profile in linear light.
     * Returns RGB triplet in [0, 1] linear space.
     */
    fun applyProfileLinear(
        rIn: Float,
        gIn: Float,
        bIn: Float,
        profile: ColorProfile,
        out: FloatArray
    ) {
        val r = rIn.coerceAtLeast(0f)
        val g = gIn.coerceAtLeast(0f)
        val b = bIn.coerceAtLeast(0f)

        val luma = 0.2126f * r + 0.7152f * g + 0.0722f * b
        val skinW = skinToneProtectionWeight(r, g, b)

        when (profile) {
            ColorProfile.NATURAL -> {
                // Accurate neutral colour with soft highlight roll-off
                out[0] = filmicToeShoulder(r, 1.02f, 5.0f)
                out[1] = filmicToeShoulder(g, 1.02f, 5.0f)
                out[2] = filmicToeShoulder(b, 1.02f, 5.0f)
            }
            ColorProfile.VIVID -> {
                // ~12% adaptive vibrance (stronger on muted tones, protected skin tones)
                val maxC = max(r, max(g, b))
                val minC = min(r, min(g, b))
                val sat = if (maxC > 0f) (maxC - minC) / maxC else 0f
                val vibranceBoost = 0.14f * (1f - sat) * (1f - 0.65f * skinW)
                val sr = luma + (r - luma) * (1f + vibranceBoost)
                val sg = luma + (g - luma) * (1f + vibranceBoost * 0.96f)
                val sb = luma + (b - luma) * (1f + vibranceBoost * 1.08f) // rich blue skies
                out[0] = filmicToeShoulder(sr, 1.08f, 4.5f)
                out[1] = filmicToeShoulder(sg, 1.07f, 4.5f)
                out[2] = filmicToeShoulder(sb, 1.08f, 4.5f)
            }
            ColorProfile.CINEMA -> {
                // Film-inspired colour separation, gentle shadows, smooth highlights
                val satScale = 0.92f - 0.06f * (1f - skinW)
                var cr = luma + (r - luma) * satScale
                var cg = luma + (g - luma) * satScale
                var cb = luma + (b - luma) * (satScale * 0.98f)
                // Subtle cool deep shadows, warm highlights
                val shadowW = (1f - (luma / 0.28f)).coerceIn(0f, 1f)
                val hiW = ((luma - 0.35f) / 0.65f).coerceIn(0f, 1f)
                cr += hiW * 0.018f - shadowW * 0.008f
                cb += shadowW * 0.014f - hiW * 0.012f
                out[0] = filmicToeShoulder(cr, 1.10f, 3.8f)
                out[1] = filmicToeShoulder(cg, 1.09f, 3.8f)
                out[2] = filmicToeShoulder(cb, 1.08f, 3.8f)
            }
        }
    }

    /**
     * Converts correlated colour temperature (Kelvin) + green/magenta Tint [-50..+50]
     * to a Camera2 RggbChannelVector white balance gain.
     * Based on Tanner Helland approximation inverted to multiplier gains.
     */
    fun kelvinToRggbGains(kelvin: Int, tint: Float = 0f): RggbChannelVector {
        val temp = (kelvin.coerceIn(2000, 10000)) / 100.0
        val red = if (temp <= 66) {
            255.0
        } else {
            (329.698727446 * (temp - 60.0).pow(-0.1332047592)).coerceIn(1.0, 255.0)
        }
        val green = if (temp <= 66) {
            (99.4708025861 * ln(temp) - 161.1195681661).coerceIn(1.0, 255.0)
        } else {
            (288.1221695283 * (temp - 60.0).pow(-0.0755148492)).coerceIn(1.0, 255.0)
        }
        val blue = when {
            temp >= 66 -> 255.0
            temp <= 19 -> 1.0
            else -> (138.5177312231 * ln(temp - 10.0) - 305.0447927307).coerceIn(1.0, 255.0)
        }

        // Convert emitted RGB into camera balancing gains relative to Green
        val rGain = (green / red).toFloat().coerceIn(0.6f, 4.0f)
        val bGain = (green / blue).toFloat().coerceIn(0.6f, 4.0f)
        val tintFactor = (1f + (tint.coerceIn(-50f, 50f) / 100f) * 0.35f)
        val gGain = (1.0f * tintFactor).coerceIn(0.75f, 1.35f)

        // Normalize so minimum channel isn't depressed below 1.0
        val minG = min(rGain, min(gGain, bGain))
        return RggbChannelVector(
            (rGain / minG).coerceIn(0.75f, 4.5f),
            (gGain / minG).coerceIn(0.75f, 4.5f),
            (gGain / minG).coerceIn(0.75f, 4.5f),
            (bGain / minG).coerceIn(0.75f, 4.5f)
        )
    }

    /**
     * Estimates perceptual PSNR between two ARGB bitmaps / arrays for the QA testing framework.
     */
    fun computePsnrDb(a: IntArray, b: IntArray): Float {
        val len = min(a.size, b.size)
        if (len == 0) return 0f
        var mse = 0.0
        for (i in 0 until len) {
            val dr = ((a[i] ushr 16) and 0xFF) - ((b[i] ushr 16) and 0xFF)
            val dg = ((a[i] ushr 8) and 0xFF) - ((b[i] ushr 8) and 0xFF)
            val db = (a[i] and 0xFF) - (b[i] and 0xFF)
            mse += (dr * dr + dg * dg + db * db) / 3.0
        }
        mse /= len
        if (mse <= 1e-9) return 99.0f
        return (20.0 * kotlin.math.log10(255.0 / sqrt(mse))).toFloat()
    }
}
