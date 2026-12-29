package com.example.core.model

data class ManualCameraSettings(
    val isManualExposure: Boolean = false,
    val iso: Int = 100,
    val autoIsoMin: Int = 50,
    val autoIsoMax: Int = 3200,
    val exposureTimeNs: Long = 16_666_667L, // ~1/60s
    val evIndex: Int = 0,
    val aeLocked: Boolean = false,
    val focusMode: FocusModeSetting = FocusModeSetting.AUTO_CONTINUOUS,
    val manualFocusDistance: Float = 0f, // diopters
    val afLocked: Boolean = false,
    val isManualWhiteBalance: Boolean = false,
    val kelvin: Int = 5500,
    val tint: Float = 0f,
    val awbLocked: Boolean = false,
    val zoomRatio: Float = 1.0f,
    val bracketingEnabled: Boolean = false,
    val bracketingStops: List<Float> = listOf(-2f, -1f, 0f, 1f, 2f),
    val shutterRule180Enabled: Boolean = true,
    val antiBandingMode: AntiBandingMode = AntiBandingMode.AUTO
)

data class VideoRecordingConfig(
    val width: Int = 1920,
    val height: Int = 1080,
    val fps: Int = 30,
    val codec: VideoCodecOption = VideoCodecOption.HEVC,
    val bitrateMbps: Int = 50,
    val audioCodec: AudioCodecOption = AudioCodecOption.AAC_HIGH,
    val audioEnabled: Boolean = true,
    val windFilterEnabled: Boolean = true,
    val limiterEnabled: Boolean = true,
    val selectedMicId: Int = -1,
    val nightVideoMode: NightVideoMode = NightVideoMode.STANDARD,
    val rLog2SubMode: RLog2SubMode = RLog2SubMode.STANDARD
)

data class OverlaySettings(
    val gridOverlay: GridOverlay = GridOverlay.THIRDS,
    val scopeMode: ScopeMode = ScopeMode.LUMA_HIST,
    val showLevelIndicator: Boolean = true,
    val showZebras: Boolean = false,
    val zebraThreshold: Float = 0.92f,
    val showShadowClipping: Boolean = false,
    val showFocusPeaking: Boolean = false,
    val peakingColor: PeakingColor = PeakingColor.AMBER,
    val showFalseColor: Boolean = false,
    val showAudioMeters: Boolean = true,
    val showSafeArea: Boolean = false
)

data class LensOption(
    val cameraId: String,
    val physicalId: String? = null,
    val label: String,
    val focalLengthMm: Float,
    val equivalentFocalMm: Int,
    val aperture: Float,
    val zoomFactor: Float,
    val isFront: Boolean
)

data class LiveTelemetry(
    val currentIso: Int = 0,
    val currentExposureTimeNs: Long = 0L,
    val currentFocusDistanceDiopters: Float = 0f,
    val currentKelvinEstimate: Int = 5500,
    val lumaHistogram: FloatArray = FloatArray(32),
    val redHistogram: FloatArray = FloatArray(32),
    val greenHistogram: FloatArray = FloatArray(32),
    val blueHistogram: FloatArray = FloatArray(32),
    val waveformColumns: FloatArray = FloatArray(48),
    val highlightClipPercent: Float = 0f,
    val shadowClipPercent: Float = 0f,
    val pitchDegrees: Float = 0f,
    val rollDegrees: Float = 0f,
    val shakeMagnitude: Float = 0f,
    val audioLeftDb: Float = -60f,
    val audioRightDb: Float = -60f,
    val sceneBrightnessEv: Float = 0f,
    val recommendedBurstFrames: Int = 1,
    val recommendedIso: Int = 100,
    val motionWarning: Boolean = false,
    val activeFps: Float = 0f,
    val droppedFrames: Int = 0
)

data class FeatureCapability(
    val name: String,
    val status: SupportStatus,
    val detail: String
)

data class ResolutionFpsOption(
    val width: Int,
    val height: Int,
    val label: String,
    val supportedFps: List<Int>
)

data class CodecCapability(
    val name: String,
    val mimeType: String,
    val isHardwareAccelerated: Boolean,
    val supportsMain10: Boolean,
    val maxBitrateMbps: Int
)

data class AudioInputDeviceInfo(
    val id: Int,
    val name: String,
    val typeLabel: String
)

data class CameraLensCapability(
    val cameraId: String,
    val physicalCameraIds: List<String>,
    val isLogicalMultiCamera: Boolean,
    val facing: String,
    val hardwareLevel: String,
    val sensorWidthPx: Int,
    val sensorHeightPx: Int,
    val megapixels: Float,
    val activeArrayRect: String,
    val focalLengthsMm: List<Float>,
    val apertures: List<Float>,
    val isoMin: Int,
    val isoMax: Int,
    val exposureTimeMinNs: Long,
    val exposureTimeMaxNs: Long,
    val minFocusDistanceDiopters: Float,
    val minZoomRatio: Float,
    val maxZoomRatio: Float,
    val supportsRawSensor: Boolean,
    val supportsRaw10: Boolean,
    val supportsRaw12: Boolean,
    val supportsManualSensor: Boolean,
    val supportsManualPostProcessing: Boolean,
    val supportsReadSensorSettings: Boolean,
    val supportsOis: Boolean,
    val supportsEis: Boolean,
    val supportsPreviewStabilization: Boolean,
    val supportsHlg10: Boolean,
    val supportsHdr10: Boolean,
    val supportsHdr10Plus: Boolean,
    val supports10BitOutput: Boolean,
    val videoOptions: List<ResolutionFpsOption>,
    val highSpeedFpsOptions: List<String>,
    val availableOutputFormats: List<String>,
    val maxJpegWidth: Int,
    val maxJpegHeight: Int
)

data class DeviceHardwareReport(
    val generatedAtIso: String,
    val manufacturer: String,
    val model: String,
    val device: String,
    val androidVersion: String,
    val sdkInt: Int,
    val cpuCores: Int,
    val totalRamMb: Long,
    val processingTier: ProcessingTier,
    val hasGyroscope: Boolean,
    val hasAccelerometer: Boolean,
    val openGlEsVersion: String,
    val supports48kHzStereoAudio: Boolean,
    val cameras: List<CameraLensCapability>,
    val codecs: List<CodecCapability>,
    val audioInputs: List<AudioInputDeviceInfo>,
    val featureMatrix: List<FeatureCapability>,
    val benchmarkScoreMs: Float
)

data class LutMetadata(
    val id: String,
    val name: String,
    val category: String,
    val inputColorSpace: String,
    val outputColorSpace: String,
    val inputTransfer: String,
    val outputTransfer: String,
    val recommendedEvRange: String,
    val description: String,
    val isTechnical: Boolean,
    val isCustom: Boolean = false,
    val compatibleFormats: List<String> = emptyList(),
    val cubeSize: Int = 17
)

data class CaptureSummary(
    val id: Long = 0,
    val uriString: String,
    val displayName: String,
    val mimeType: String,
    val isVideo: Boolean,
    val mode: String,
    val format: String,
    val colorProfile: String,
    val lutName: String,
    val iso: Int,
    val shutterNs: Long,
    val kelvin: Int,
    val evIndex: Int,
    val width: Int,
    val height: Int,
    val timestampMs: Long,
    val notes: String,
    val portraitApertureF: Float = 0f
)

data class QualityCheckResult(
    val metric: String,
    val value: String,
    val target: String,
    val status: SupportStatus
)
