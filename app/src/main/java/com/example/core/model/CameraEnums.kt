package com.example.core.model

enum class CameraMode(val label: String, val isVideo: Boolean, val isPro: Boolean) {
    PHOTO("PHOTO", false, false),
    VIDEO("VIDEO", true, false),
    PORTRAIT("PORTRAIT", false, false),
    NIGHT("NIGHT", false, false),
    PRO_PHOTO("PRO PHOTO", false, true),
    PRO_VIDEO("PRO VIDEO", true, true)
}

enum class CaptureFormat(val label: String, val shortLabel: String, val isVideoFormat: Boolean, val isLog: Boolean) {
    STANDARD("Standard", "STD", false, false),
    RAW1("RAW1 Sensor", "RAW1", false, false),
    RAW2("RAW2 Multi", "RAW2", false, false),
    ULTRA_HDR("Ultra HDR", "UHDR", false, false),
    REC709("Rec.709", "709", true, false),
    R_LOG_1("R-LOG 1", "RLOG1", true, true),
    R_LOG_2("R-LOG 2", "RLOG2", true, true),
    HLG("HLG10", "HLG", true, false),
    HDR10("HDR10", "HDR10", true, false)
}

enum class ColorProfile(val label: String, val description: String) {
    NATURAL("Natural", "Realistic tones, accurate greens & skin"),
    VIVID("Vivid", "+12% vibrance, rich contrast & skies"),
    CINEMA("Cinema", "Filmic separation, smooth highlights")
}

enum class HdrStrength(val label: String, val toneMapAmount: Float) {
    NATURAL("Natural", 0.35f),
    BALANCED("Balanced", 0.65f),
    MAXIMUM("Maximum", 0.92f)
}

enum class StabilizationLevel(val label: String, val cropFactor: Float) {
    OFF("Off", 1.0f),
    STANDARD("Standard", 1.06f),
    STRONG("Strong", 1.12f),
    ULTRA_STEADY("Ultra Steady", 1.22f)
}

enum class AiEnhancementLevel(val label: String) {
    OFF("Off"),
    NATURAL("Natural"),
    ADVANCED("Advanced")
}

enum class ZoomMode(val label: String) {
    NATURAL("Natural Zoom"),
    AI_ZOOM("AI Zoom")
}

enum class ProcessingTier(
    val label: String,
    val maxBurstFrames: Int,
    val supportsHighPrecisionLut: Boolean,
    val supports4kPipeline: Boolean,
    val summary: String
) {
    LITE("LITE", 5, false, false, "3-5 frame stack, 1080p efficient ISP"),
    STANDARD("STANDARD", 9, true, true, "5-9 frame stack, HDR & 4K ISP"),
    MAXIMUM("MAXIMUM", 15, true, true, "10-15+ frame stack, full FP32/10-bit ISP")
}

enum class GridOverlay(val label: String) {
    NONE("Off"),
    THIRDS("3×3"),
    GOLDEN("Golden"),
    SAFE_16_9("16:9"),
    SAFE_2_39("2.39:1")
}

enum class ScopeMode(val label: String) {
    OFF("Off"),
    LUMA_HIST("Luma"),
    RGB_HIST("RGB"),
    WAVEFORM("Wave")
}

enum class PeakingColor(val label: String, val r: Float, val g: Float, val b: Float) {
    AMBER("Amber", 0.96f, 0.65f, 0.14f),
    CYAN("Cyan", 0.22f, 0.74f, 0.97f),
    CRIMSON("Red", 1.0f, 0.23f, 0.19f)
}

enum class AntiBandingMode(val label: String) {
    AUTO("Auto"),
    HZ_50("50 Hz"),
    HZ_60("60 Hz"),
    OFF("Off")
}

enum class VideoCodecOption(val label: String, val mimeType: String) {
    H264("H.264", "video/avc"),
    HEVC("HEVC", "video/hevc")
}

enum class AudioCodecOption(val label: String) {
    AAC_HIGH("AAC 320 kbps"),
    PCM_WAV("PCM 48 kHz")
}

enum class FocusModeSetting(val label: String) {
    AUTO_CONTINUOUS("CAF"),
    AUTO_SINGLE("SAF"),
    MANUAL("MF")
}

enum class SupportStatus(val label: String) {
    NATIVE("NATIVE"),
    SOFTWARE("SOFTWARE"),
    LIMITED("LIMITED"),
    UNSUPPORTED("UNSUPPORTED")
}

enum class WhiteBalancePreset(val label: String, val kelvin: Int, val tint: Float) {
    TUNGSTEN("Tungsten", 2500, 0f),
    INDOOR("Indoor", 3200, 0f),
    FLUORESCENT("Fluor.", 4500, 4f),
    DAYLIGHT("Daylight", 5500, 0f),
    CLOUDY("Cloudy", 6500, 2f),
    SHADE("Shade", 7500, 3f)
}

enum class AperturePreset(val label: String, val fNumber: Float, val blurRadiusNorm: Float) {
    F1_4("f/1.4", 1.4f, 1.00f),
    F1_8("f/1.8", 1.8f, 0.85f),
    F2_8("f/2.8", 2.8f, 0.65f),
    F4_0("f/4.0", 4.0f, 0.45f),
    F5_6("f/5.6", 5.6f, 0.30f),
    F8_0("f/8.0", 8.0f, 0.18f),
    F11("f/11", 11.0f, 0.08f),
    F16("f/16", 16.0f, 0.02f)
}

enum class RLog2SubMode(val label: String) {
    STANDARD("Standard"),
    MAXIMUM("Maximum"),
    LOW_LIGHT("Low Light")
}

enum class NightVideoMode(val label: String) {
    STANDARD("Standard"),
    BOOST("Boost"),
    CINEMATIC("Cinematic")
}
