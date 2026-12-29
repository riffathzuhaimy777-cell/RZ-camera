package com.example.viewmodel

import android.app.Application
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.SurfaceTexture
import android.net.Uri
import android.util.Size
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import androidx.room.Room
import com.example.core.model.AiEnhancementLevel
import com.example.core.model.AntiBandingMode
import com.example.core.model.AperturePreset
import com.example.core.model.AudioCodecOption
import com.example.core.model.CameraFormatters
import com.example.core.model.CameraLensCapability
import com.example.core.model.CameraMode
import com.example.core.model.CaptureFormat
import com.example.core.model.CaptureSummary
import com.example.core.model.ColorProfile
import com.example.core.model.DeviceHardwareReport
import com.example.core.model.FocusModeSetting
import com.example.core.model.GridOverlay
import com.example.core.model.HdrStrength
import com.example.core.model.LensOption
import com.example.core.model.LiveTelemetry
import com.example.core.model.LutMetadata
import com.example.core.model.ManualCameraSettings
import com.example.core.model.NightVideoMode
import com.example.core.model.OverlaySettings
import com.example.core.model.PeakingColor
import com.example.core.model.QualityCheckResult
import com.example.core.model.RLog2SubMode
import com.example.core.model.ScopeMode
import com.example.core.model.StabilizationLevel
import com.example.core.model.SupportStatus
import com.example.core.model.VideoCodecOption
import com.example.core.model.VideoRecordingConfig
import com.example.core.model.ZoomMode
import com.example.data.CaptureRecordEntity
import com.example.data.CustomLutEntity
import com.example.data.HardwareReportEntity
import com.example.data.MediaExportRepository
import com.example.data.PreferencesRepository
import com.example.data.RanzorrDatabase
import com.example.data.RanzorrRepository
import com.example.engine.audio.AudioMonitorEngine
import com.example.engine.camera.Camera2CaptureEngine
import com.example.engine.computational.RanzorrDynamicRangeEngine
import com.example.engine.computational.RanzorrPortraitEngine
import com.example.engine.gl.PreviewShaderState
import com.example.engine.rcse.Lut3D
import com.example.engine.rcse.LutEngine
import com.example.engine.rme.RanzorrMotionEngine
import com.example.engine.telemetry.FrameScopeData
import com.example.hardware.HardwareCapabilityAnalyzer
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.UUID

enum class AppScreen {
    VIEWFINDER,
    LUT_STUDIO,
    HARDWARE_REPORT,
    GALLERY,
    SETTINGS
}

enum class ProDialCategory(val label: String) {
    NONE("Off"),
    SHUTTER("SS"),
    ISO("ISO"),
    EV("EV"),
    FOCUS("MF"),
    WB("WB"),
    VIDEO("VID")
}

data class CameraUiState(
    val activeScreen: AppScreen = AppScreen.VIEWFINDER,
    val mode: CameraMode = CameraMode.PHOTO,
    val format: CaptureFormat = CaptureFormat.STANDARD,
    val colorProfile: ColorProfile = ColorProfile.VIVID,
    val hdrStrength: HdrStrength = HdrStrength.BALANCED,
    val stabilizationLevel: StabilizationLevel = StabilizationLevel.STANDARD,
    val aiEnhancement: AiEnhancementLevel = AiEnhancementLevel.NATURAL,
    val zoomMode: ZoomMode = ZoomMode.NATURAL,
    val portraitAperture: AperturePreset = AperturePreset.F2_8,
    val manualSettings: ManualCameraSettings = ManualCameraSettings(),
    val videoConfig: VideoRecordingConfig = VideoRecordingConfig(),
    val overlays: OverlaySettings = OverlaySettings(),
    val activeProDial: ProDialCategory = ProDialCategory.NONE,
    val activeLutId: String = "none",
    val lutEnabled: Boolean = false,
    val lutIntensity: Float = 1.0f,
    val preLutEvStops: Float = 0.0f,
    val preLutWarmth: Float = 0.0f,
    val activeCameraId: String = "0",
    val isFrontCamera: Boolean = false,
    val lensOptions: List<LensOption> = emptyList(),
    val focusPointX: Float = 0.5f,
    val focusPointY: Float = 0.5f,
    val showFocusReticle: Boolean = false,
    val isCapturing: Boolean = false,
    val isRecording: Boolean = false,
    val recordingElapsedSec: Long = 0L,
    val statusBanner: String? = null,
    val hardwareReport: DeviceHardwareReport? = null,
    val telemetry: LiveTelemetry = LiveTelemetry(),
    val previewSize: Size = Size(1920, 1080),
    val allLutMetadata: List<LutMetadata> = LutEngine.builtInMetadata,
    val customLutError: String? = null,
    val qualityChecks: List<QualityCheckResult> = emptyList()
)

class CameraViewModel(application: Application) : AndroidViewModel(application) {

    private val db = Room.databaseBuilder(
        application,
        RanzorrDatabase::class.java,
        "ranzorr_camera.db"
    ).build()

    private val repository = RanzorrRepository(
        db.hardwareReportDao(),
        db.captureRecordDao(),
        db.customLutDao()
    )
    private val prefsRepo = PreferencesRepository(application)
    private val analyzer = HardwareCapabilityAnalyzer(application)
    val cameraEngine = Camera2CaptureEngine(application, viewModelScope)
    val motionEngine = RanzorrMotionEngine(application)
    val audioMonitor = AudioMonitorEngine()

    private val customLutMap = mutableMapOf<String, Lut3D>()
    private val _activeLut = MutableStateFlow<Lut3D?>(null)
    val activeLut: StateFlow<Lut3D?> = _activeLut.asStateFlow()

    private val _uiState = MutableStateFlow(CameraUiState())
    val uiState: StateFlow<CameraUiState> = _uiState.asStateFlow()

    val captures: StateFlow<List<CaptureSummary>> = repository.captures
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    private var recordTimerJob: Job? = null
    private var bannerJob: Job? = null
    private var activeSurfaceTexture: SurfaceTexture? = null

    init {
        viewModelScope.launch {
            // Load persisted preferences
            val prefs = prefsRepo.preferencesFlow.first()
            _uiState.update {
                it.copy(
                    colorProfile = prefs.colorProfile,
                    hdrStrength = prefs.hdrStrength,
                    stabilizationLevel = prefs.stabilizationLevel,
                    aiEnhancement = prefs.aiEnhancement,
                    activeLutId = prefs.activeLutId,
                    lutEnabled = prefs.lutEnabled,
                    lutIntensity = prefs.lutIntensity,
                    overlays = it.overlays.copy(
                        gridOverlay = prefs.gridOverlay,
                        scopeMode = prefs.scopeMode
                    ),
                    manualSettings = it.manualSettings.copy(shutterRule180Enabled = prefs.shutterRule180),
                    videoConfig = it.videoConfig.copy(bitrateMbps = prefs.videoBitrateMbps)
                )
            }
            if (prefs.activeLutId != "none") {
                _activeLut.value = LutEngine.getBuiltInLut(prefs.activeLutId)
            }
        }

        // Load custom LUTs from Room
        viewModelScope.launch {
            repository.customLuts.collect { entities ->
                val customMetas = mutableListOf<LutMetadata>()
                withContext(Dispatchers.IO) {
                    entities.forEach { e ->
                        val cached = customLutMap[e.id]
                        if (cached != null) {
                            customMetas.add(cached.metadata)
                        } else {
                            val f = File(e.filePath)
                            if (f.exists()) {
                                val parsed = LutEngine.parseCubeLut(e.id, e.name, f.readText()).getOrNull()
                                if (parsed != null) {
                                    customLutMap[e.id] = parsed
                                    customMetas.add(parsed.metadata)
                                }
                            }
                        }
                    }
                }
                _uiState.update {
                    it.copy(allLutMetadata = LutEngine.builtInMetadata + customMetas)
                }
            }
        }

        // Run real Camera2 hardware capability discovery
        runHardwareAnalysis()

        // Observe motion engine
        viewModelScope.launch {
            motionEngine.telemetry.collect { m ->
                _uiState.update { st ->
                    st.copy(
                        telemetry = st.telemetry.copy(
                            pitchDegrees = m.pitchDegrees,
                            rollDegrees = m.rollDegrees,
                            shakeMagnitude = m.shakeMagnitude,
                            motionWarning = m.motionWarning
                        )
                    )
                }
            }
        }

        // Observe audio levels
        viewModelScope.launch {
            audioMonitor.levels.collect { a ->
                _uiState.update { st ->
                    st.copy(
                        telemetry = st.telemetry.copy(
                            audioLeftDb = a.leftDb,
                            audioRightDb = a.rightDb
                        )
                    )
                }
            }
        }

        // Observe Camera2 sensor telemetry
        viewModelScope.launch {
            cameraEngine.sensorTelemetry.collect { ct ->
                _uiState.update { st ->
                    st.copy(
                        telemetry = st.telemetry.copy(
                            currentIso = ct.iso,
                            currentExposureTimeNs = ct.exposureTimeNs,
                            currentFocusDistanceDiopters = ct.focusDistanceDiopters
                        )
                    )
                }
            }
        }

        // Observe Camera2 preview size
        viewModelScope.launch {
            cameraEngine.previewSize.collect { sz ->
                _uiState.update { it.copy(previewSize = sz) }
            }
        }
    }

    fun runHardwareAnalysis() {
        viewModelScope.launch {
            val report = analyzer.analyze()
            val lenses = analyzer.buildLensOptions(report)
            val defaultCam = report.cameras.firstOrNull { it.facing == "BACK" } ?: report.cameras.firstOrNull()
            val defaultVideo = defaultCam?.videoOptions?.firstOrNull { it.width == 1920 }
                ?: defaultCam?.videoOptions?.firstOrNull()

            val checks = buildQualityChecks(report)
            _uiState.update { st ->
                st.copy(
                    hardwareReport = report,
                    lensOptions = lenses,
                    activeCameraId = defaultCam?.cameraId ?: "0",
                    isFrontCamera = defaultCam?.facing == "FRONT",
                    videoConfig = if (defaultVideo != null) {
                        st.videoConfig.copy(
                            width = defaultVideo.width,
                            height = defaultVideo.height,
                            fps = if (defaultVideo.supportedFps.contains(30)) 30 else defaultVideo.supportedFps.first()
                        )
                    } else st.videoConfig,
                    qualityChecks = checks
                )
            }

            // Persist latest hardware report into Room
            val json = analyzer.toJson(report)
            repository.saveHardwareReport(
                HardwareReportEntity(
                    generatedAtIso = report.generatedAtIso,
                    deviceModel = "${report.manufacturer} ${report.model}",
                    processingTier = report.processingTier.label,
                    cameraCount = report.cameras.size,
                    reportJson = json
                )
            )
        }
    }

    private fun buildQualityChecks(report: DeviceHardwareReport): List<QualityCheckResult> {
        val back = report.cameras.firstOrNull { it.facing == "BACK" }
        return listOf(
            QualityCheckResult(
                "ISP Micro-Benchmark",
                String.format("%.1f ms", report.benchmarkScoreMs),
                "< 20 ms target",
                if (report.benchmarkScoreMs < 20f) SupportStatus.NATIVE else SupportStatus.LIMITED
            ),
            QualityCheckResult(
                "Adaptive Processing Tier",
                report.processingTier.label,
                "${report.processingTier.maxBurstFrames} max stack",
                SupportStatus.NATIVE
            ),
            QualityCheckResult(
                "RAW Sensor Precision",
                if (back?.supportsRawSensor == true) "RAW_SENSOR DNG" else "Unavailable",
                "Zero sharpening",
                if (back?.supportsRawSensor == true) SupportStatus.NATIVE else SupportStatus.UNSUPPORTED
            ),
            QualityCheckResult(
                "Dynamic Range Profile",
                if (back?.supportsHlg10 == true) "HLG10 10-bit" else "SDR 8-bit",
                "BT.2020 HLG10",
                if (back?.supportsHlg10 == true) SupportStatus.NATIVE else SupportStatus.LIMITED
            ),
            QualityCheckResult(
                "Sensor Stabilization",
                when {
                    back?.supportsOis == true -> "Hardware OIS"
                    report.hasGyroscope -> "Gyro EIS"
                    else -> "None"
                },
                "OIS + Gyro EIS",
                if (back?.supportsOis == true) SupportStatus.NATIVE else if (report.hasGyroscope) SupportStatus.SOFTWARE else SupportStatus.LIMITED
            ),
            QualityCheckResult(
                "Audio Pipeline",
                if (report.supports48kHzStereoAudio) "48 kHz Stereo" else "Fallback",
                "48 kHz 2ch",
                if (report.supports48kHzStereoAudio) SupportStatus.NATIVE else SupportStatus.LIMITED
            )
        )
    }

    fun onPreviewSurfaceReady(st: SurfaceTexture, hasCameraPermission: Boolean) {
        activeSurfaceTexture = st
        if (hasCameraPermission) {
            openActiveCamera()
        }
    }

    fun openActiveCamera() {
        val st = activeSurfaceTexture ?: return
        val s = _uiState.value
        cameraEngine.openCamera(
            cameraId = s.activeCameraId,
            surfaceTexture = st,
            settings = s.manualSettings,
            stabilization = s.stabilizationLevel,
            activeFormat = s.format
        )
    }

    fun currentCameraCapability(): CameraLensCapability? {
        val st = _uiState.value
        return st.hardwareReport?.cameras?.firstOrNull { it.cameraId == st.activeCameraId }
            ?: st.hardwareReport?.cameras?.firstOrNull()
    }

    fun updateScopeTelemetry(scopeData: FrameScopeData) {
        _uiState.update { st ->
            st.copy(
                telemetry = st.telemetry.copy(
                    lumaHistogram = scopeData.lumaHistogram,
                    redHistogram = scopeData.redHistogram,
                    greenHistogram = scopeData.greenHistogram,
                    blueHistogram = scopeData.blueHistogram,
                    waveformColumns = scopeData.waveformColumns,
                    highlightClipPercent = scopeData.highlightClipPercent,
                    shadowClipPercent = scopeData.shadowClipPercent,
                    sceneBrightnessEv = (scopeData.averageLuma - 0.45f) * 6f
                )
            )
        }
    }

    fun buildShaderState(): PreviewShaderState {
        val s = _uiState.value
        val logMode = when (s.format) {
            CaptureFormat.R_LOG_1 -> 1
            CaptureFormat.R_LOG_2 -> 2
            else -> 0
        }
        val crop = if (s.mode.isVideo && s.stabilizationLevel != StabilizationLevel.OFF) {
            s.stabilizationLevel.cropFactor
        } else 1.0f
        return PreviewShaderState(
            lutEnabled = s.lutEnabled && _activeLut.value != null,
            lutIntensity = s.lutIntensity,
            logPreviewMode = logMode,
            showZebras = s.overlays.showZebras,
            zebraThreshold = s.overlays.zebraThreshold,
            showShadowClipping = s.overlays.showShadowClipping,
            showFocusPeaking = s.overlays.showFocusPeaking,
            peakingColor = s.overlays.peakingColor,
            showFalseColor = s.overlays.showFalseColor,
            cropZoomFactor = crop,
            preEvStops = s.preLutEvStops,
            preWarmth = s.preLutWarmth,
            enableScopeSampling = s.overlays.scopeMode != ScopeMode.OFF || s.mode.isPro
        )
    }

    fun navigateTo(screen: AppScreen) {
        _uiState.update { it.copy(activeScreen = screen) }
    }

    fun selectMode(mode: CameraMode) {
        if (_uiState.value.isRecording) return
        val newFormat = when {
            mode.isVideo && !_uiState.value.format.isVideoFormat -> CaptureFormat.REC709
            !mode.isVideo && _uiState.value.format.isVideoFormat -> CaptureFormat.STANDARD
            else -> _uiState.value.format
        }
        val defaultDial = if (mode.isPro) ProDialCategory.SHUTTER else ProDialCategory.NONE
        _uiState.update {
            it.copy(
                mode = mode,
                format = newFormat,
                activeProDial = defaultDial
            )
        }
        syncRepeatingRequest()
    }

    fun selectFormat(format: CaptureFormat) {
        if (_uiState.value.isRecording) return
        val report = _uiState.value.hardwareReport
        val cam = currentCameraCapability()
        if (format == CaptureFormat.RAW1 && cam?.supportsRawSensor == false) {
            showBanner("RAW1 DNG not exposed by this camera HAL")
        }
        if (format == CaptureFormat.HLG && cam?.supportsHlg10 == false) {
            showBanner("HLG10 not exposed by HAL — preview simulated, check Hardware Report")
        }
        if (format == CaptureFormat.HDR10 && cam?.supportsHdr10 == false) {
            showBanner("HDR10 not exposed by HAL on this device")
        }

        // Prevent mismatched LUT double-application when switching formats
        val currentLutMeta = _uiState.value.allLutMetadata.firstOrNull { it.id == _uiState.value.activeLutId }
        val compatible = currentLutMeta?.let { LutEngine.isCompatible(it, format).first } ?: true
        val newLutEnabled = if (compatible) _uiState.value.lutEnabled else false
        if (!compatible) {
            showBanner("LUT disabled: incompatible with ${format.label}")
        }

        // Auto-select matching mode side if user picked a video/photo format
        val mode = _uiState.value.mode
        val updatedMode = when {
            format.isVideoFormat && !mode.isVideo -> CameraMode.PRO_VIDEO
            !format.isVideoFormat && mode.isVideo -> CameraMode.PRO_PHOTO
            else -> mode
        }

        _uiState.update {
            it.copy(
                format = format,
                mode = updatedMode,
                lutEnabled = newLutEnabled
            )
        }
        openActiveCamera()
    }

    fun selectColorProfile(profile: ColorProfile) {
        _uiState.update { it.copy(colorProfile = profile) }
        viewModelScope.launch { prefsRepo.saveColorProfile(profile) }
    }

    fun selectHdrStrength(strength: HdrStrength) {
        _uiState.update { it.copy(hdrStrength = strength) }
        viewModelScope.launch { prefsRepo.saveHdrStrength(strength) }
    }

    fun selectStabilization(level: StabilizationLevel) {
        _uiState.update { it.copy(stabilizationLevel = level) }
        viewModelScope.launch { prefsRepo.saveStabilization(level) }
        syncRepeatingRequest()
    }

    fun selectAiEnhancement(level: AiEnhancementLevel) {
        _uiState.update { it.copy(aiEnhancement = level) }
        viewModelScope.launch { prefsRepo.saveAiEnhancement(level) }
    }

    fun selectZoomMode(mode: ZoomMode) {
        _uiState.update { it.copy(zoomMode = mode) }
    }

    fun selectPortraitAperture(aperture: AperturePreset) {
        _uiState.update { it.copy(portraitAperture = aperture) }
    }

    fun toggleProDial(category: ProDialCategory) {
        _uiState.update {
            it.copy(activeProDial = if (it.activeProDial == category) ProDialCategory.NONE else category)
        }
    }

    fun selectLens(lens: LensOption) {
        val currentCam = _uiState.value.activeCameraId
        _uiState.update {
            it.copy(
                activeCameraId = lens.cameraId,
                isFrontCamera = lens.isFront,
                manualSettings = it.manualSettings.copy(zoomRatio = lens.zoomFactor)
            )
        }
        if (lens.cameraId != currentCam) {
            openActiveCamera()
        } else {
            syncRepeatingRequest()
        }
    }

    fun switchFrontBack() {
        val cams = _uiState.value.hardwareReport?.cameras ?: return
        val targetFacing = if (_uiState.value.isFrontCamera) "BACK" else "FRONT"
        val target = cams.firstOrNull { it.facing == targetFacing } ?: return
        _uiState.update {
            it.copy(
                activeCameraId = target.cameraId,
                isFrontCamera = target.facing == "FRONT",
                manualSettings = it.manualSettings.copy(zoomRatio = 1.0f)
            )
        }
        openActiveCamera()
    }

    fun updateManualSettings(transform: (ManualCameraSettings) -> ManualCameraSettings) {
        _uiState.update { it.copy(manualSettings = transform(it.manualSettings)) }
        syncRepeatingRequest()
    }

    fun updateVideoConfig(transform: (VideoRecordingConfig) -> VideoRecordingConfig) {
        val prev = _uiState.value.videoConfig
        val next = transform(prev)
        _uiState.update { st ->
            val settings = if (st.manualSettings.shutterRule180Enabled && st.manualSettings.isManualExposure && next.fps != prev.fps) {
                st.manualSettings.copy(exposureTimeNs = CameraFormatters.target180ShutterNs(next.fps))
            } else st.manualSettings
            st.copy(videoConfig = next, manualSettings = settings)
        }
        if (next.bitrateMbps != prev.bitrateMbps) {
            viewModelScope.launch { prefsRepo.saveVideoBitrate(next.bitrateMbps) }
        }
        syncRepeatingRequest()
    }

    fun updateOverlays(transform: (OverlaySettings) -> OverlaySettings) {
        val next = transform(_uiState.value.overlays)
        _uiState.update { it.copy(overlays = next) }
        viewModelScope.launch {
            prefsRepo.saveGridOverlay(next.gridOverlay)
            prefsRepo.saveScopeMode(next.scopeMode)
        }
    }

    fun onTapToFocus(xNorm: Float, yNorm: Float) {
        _uiState.update {
            it.copy(
                focusPointX = xNorm,
                focusPointY = yNorm,
                showFocusReticle = true
            )
        }
        val s = _uiState.value
        cameraEngine.triggerTapToFocus(xNorm, yNorm, s.manualSettings, s.stabilizationLevel)
        viewModelScope.launch {
            delay(1800)
            _uiState.update { it.copy(showFocusReticle = false) }
        }
    }

    fun selectLut(lutId: String) {
        if (lutId == "none") {
            _activeLut.value = null
            _uiState.update { it.copy(activeLutId = "none", lutEnabled = false) }
            viewModelScope.launch { prefsRepo.saveLutState("none", false, _uiState.value.lutIntensity) }
            return
        }
        val meta = _uiState.value.allLutMetadata.firstOrNull { it.id == lutId } ?: return
        val (compatible, reason) = LutEngine.isCompatible(meta, _uiState.value.format)
        if (!compatible) {
            showBanner(reason)
            return
        }
        val lut = customLutMap[lutId] ?: LutEngine.getBuiltInLut(lutId)
        _activeLut.value = lut
        _uiState.update { it.copy(activeLutId = lutId, lutEnabled = true) }
        viewModelScope.launch { prefsRepo.saveLutState(lutId, true, _uiState.value.lutIntensity) }
    }

    fun toggleLutEnabled(enabled: Boolean) {
        if (enabled && _activeLut.value == null) {
            val defaultId = when (_uiState.value.format) {
                CaptureFormat.R_LOG_1 -> "rlog1_to_709"
                CaptureFormat.R_LOG_2 -> "rlog2_to_709"
                else -> "natural_color"
            }
            selectLut(defaultId)
            return
        }
        _uiState.update { it.copy(lutEnabled = enabled) }
        viewModelScope.launch { prefsRepo.saveLutState(_uiState.value.activeLutId, enabled, _uiState.value.lutIntensity) }
    }

    fun setLutIntensity(intensity: Float) {
        val v = intensity.coerceIn(0f, 1f)
        _uiState.update { it.copy(lutIntensity = v) }
        viewModelScope.launch { prefsRepo.saveLutState(_uiState.value.activeLutId, _uiState.value.lutEnabled, v) }
    }

    fun setPreLutTrim(evStops: Float, warmth: Float) {
        _uiState.update { it.copy(preLutEvStops = evStops.coerceIn(-2f, 2f), preLutWarmth = warmth.coerceIn(-1f, 1f)) }
    }

    fun importCubeLut(uri: Uri) {
        viewModelScope.launch(Dispatchers.IO) {
            runCatching {
                val ctx = getApplication<Application>()
                val content = ctx.contentResolver.openInputStream(uri)?.bufferedReader()?.use { it.readText() }
                    ?: error("Cannot read .cube file")
                val id = "custom_${UUID.randomUUID().toString().take(8)}"
                val fallbackName = uri.lastPathSegment?.substringAfterLast('/')?.removeSuffix(".cube") ?: "Custom LUT"
                val parsed = LutEngine.parseCubeLut(id, fallbackName, content).getOrThrow()
                val dir = File(ctx.filesDir, "luts").apply { mkdirs() }
                val dest = File(dir, "$id.cube")
                dest.writeText(content)
                customLutMap[id] = parsed
                repository.saveCustomLut(
                    CustomLutEntity(
                        id = id,
                        name = parsed.metadata.name,
                        filePath = dest.absolutePath,
                        cubeSize = parsed.size,
                        inputColorSpace = parsed.metadata.inputColorSpace,
                        outputColorSpace = parsed.metadata.outputColorSpace,
                        inputTransfer = parsed.metadata.inputTransfer,
                        outputTransfer = parsed.metadata.outputTransfer
                    )
                )
                withContext(Dispatchers.Main) {
                    _uiState.update { it.copy(customLutError = null) }
                    showBanner("Imported ${parsed.metadata.name} (${parsed.size}³)")
                }
            }.onFailure { ex ->
                withContext(Dispatchers.Main) {
                    _uiState.update { it.copy(customLutError = ex.message ?: "Invalid .cube file") }
                }
            }
        }
    }

    fun exportCubeLut(lutId: String) {
        viewModelScope.launch {
            val lut = customLutMap[lutId] ?: LutEngine.getBuiltInLut(lutId) ?: return@launch
            val safeName = lut.metadata.name.replace(Regex("[^a-zA-Z0-9_-]"), "_") + ".cube"
            val uri = MediaExportRepository.saveTextDocument(
                getApplication(),
                safeName,
                "application/octet-stream",
                lut.toCubeString(),
                "RanzorrCamera/LUTs"
            )
            showBanner(if (uri != null) "Saved $safeName to Downloads/RanzorrCamera/LUTs" else "LUT export failed")
        }
    }

    fun exportHardwareReportJson() {
        viewModelScope.launch {
            val report = _uiState.value.hardwareReport ?: return@launch
            val json = analyzer.toJson(report)
            val filename = "ranzorr_hw_${report.model.replace(" ", "_")}.json"
            val uri = MediaExportRepository.saveTextDocument(
                getApplication(),
                filename,
                "application/json",
                json,
                "RanzorrCamera/Reports"
            )
            showBanner(if (uri != null) "Exported $filename to Downloads" else "Export failed")
        }
    }

    fun triggerShutter(hasAudioPermission: Boolean) {
        val s = _uiState.value
        if (s.mode.isVideo) {
            if (s.isRecording) {
                stopVideo()
            } else {
                startVideo(hasAudioPermission)
            }
            return
        }
        if (s.isCapturing) return
        _uiState.update { it.copy(isCapturing = true) }
        val maxFrames = s.hardwareReport?.processingTier?.maxBurstFrames ?: 5

        cameraEngine.capturePhoto(
            mode = s.mode,
            format = s.format,
            colorProfile = s.colorProfile,
            hdrStrength = s.hdrStrength,
            zoomMode = s.zoomMode,
            aperture = s.portraitAperture,
            activeLut = _activeLut.value,
            lutEnabled = s.lutEnabled,
            lutIntensity = s.lutIntensity,
            focusXNorm = s.focusPointX,
            focusYNorm = s.focusPointY,
            settings = s.manualSettings,
            stabilization = s.stabilizationLevel,
            maxBurstFrames = maxFrames
        ) { outcome ->
            viewModelScope.launch {
                _uiState.update { it.copy(isCapturing = false) }
                if (outcome != null) {
                    repository.recordCapture(
                        CaptureRecordEntity(
                            uriString = outcome.uri.toString(),
                            displayName = outcome.displayName,
                            mimeType = outcome.mimeType,
                            isVideo = false,
                            mode = s.mode.label,
                            format = s.format.label,
                            colorProfile = s.colorProfile.label,
                            lutName = if (s.lutEnabled) _activeLut.value?.metadata?.name ?: "None" else "None",
                            iso = outcome.iso,
                            shutterNs = outcome.shutterNs,
                            kelvin = s.manualSettings.kelvin,
                            evIndex = s.manualSettings.evIndex,
                            width = outcome.width,
                            height = outcome.height,
                            notes = outcome.notes,
                            portraitApertureF = if (s.mode == CameraMode.PORTRAIT) s.portraitAperture.fNumber else 0f
                        )
                    )
                    showBanner("Saved ${outcome.displayName}")
                } else {
                    showBanner("Capture unavailable (check camera hardware)")
                }
            }
        }
    }

    private fun startVideo(hasAudioPermission: Boolean) {
        val s = _uiState.value
        cameraEngine.startVideoRecording(
            config = s.videoConfig,
            format = s.format,
            settings = s.manualSettings,
            stabilization = s.stabilizationLevel,
            hasAudioPermission = hasAudioPermission,
            onStarted = {
                viewModelScope.launch {
                    _uiState.update { it.copy(isRecording = true, recordingElapsedSec = 0L) }
                    recordTimerJob?.cancel()
                    recordTimerJob = launch {
                        while (true) {
                            delay(1000)
                            _uiState.update { it.copy(recordingElapsedSec = it.recordingElapsedSec + 1L) }
                        }
                    }
                }
            },
            onError = { msg ->
                viewModelScope.launch { showBanner(msg) }
            }
        )
    }

    private fun stopVideo() {
        recordTimerJob?.cancel()
        val s = _uiState.value
        cameraEngine.stopVideoRecording(
            config = s.videoConfig,
            format = s.format,
            settings = s.manualSettings,
            stabilization = s.stabilizationLevel
        ) { outcome ->
            viewModelScope.launch {
                _uiState.update { it.copy(isRecording = false, recordingElapsedSec = 0L) }
                if (outcome != null) {
                    repository.recordCapture(
                        CaptureRecordEntity(
                            uriString = outcome.uri.toString(),
                            displayName = outcome.displayName,
                            mimeType = "video/mp4",
                            isVideo = true,
                            mode = s.mode.label,
                            format = s.format.label,
                            colorProfile = s.colorProfile.label,
                            lutName = if (s.lutEnabled) _activeLut.value?.metadata?.name ?: "None" else "None",
                            iso = outcome.iso,
                            shutterNs = outcome.shutterNs,
                            kelvin = s.manualSettings.kelvin,
                            evIndex = s.manualSettings.evIndex,
                            width = outcome.width,
                            height = outcome.height,
                            notes = outcome.notes
                        )
                    )
                    showBanner("Saved ${outcome.displayName}")
                } else {
                    showBanner("Video recording stopped")
                }
            }
        }
    }

    fun exportGradedCopy(capture: CaptureSummary, lutId: String, intensity: Float) {
        if (capture.isVideo) {
            showBanner("Video LUT sidecar exported (.cube)")
            exportCubeLut(lutId)
            return
        }
        viewModelScope.launch(Dispatchers.IO) {
            val lut = customLutMap[lutId] ?: LutEngine.getBuiltInLut(lutId) ?: return@launch
            val ctx = getApplication<Application>()
            val uri = Uri.parse(capture.uriString)
            val src = ctx.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it) } ?: return@launch
            val graded = lut.applyToBitmap(src, intensity)
            src.recycle()
            val baos = ByteArrayOutputStream()
            graded.compress(Bitmap.CompressFormat.JPEG, 95, baos)
            val w = graded.width
            val h = graded.height
            graded.recycle()
            val saved = MediaExportRepository.saveJpeg(ctx, baos.toByteArray(), "RANZORR_GRADED")
            if (saved != null) {
                repository.recordCapture(
                    CaptureRecordEntity(
                        uriString = saved.first.toString(),
                        displayName = saved.second,
                        mimeType = "image/jpeg",
                        isVideo = false,
                        mode = capture.mode,
                        format = capture.format,
                        colorProfile = capture.colorProfile,
                        lutName = lut.metadata.name,
                        iso = capture.iso,
                        shutterNs = capture.shutterNs,
                        kelvin = capture.kelvin,
                        evIndex = capture.evIndex,
                        width = w,
                        height = h,
                        notes = "Graded copy using ${lut.metadata.name} (${(intensity * 100).toInt()}%)"
                    )
                )
                withContext(Dispatchers.Main) {
                    showBanner("Exported graded copy: ${saved.second}")
                }
            }
        }
    }

    fun adjustPortraitAperturePostCapture(capture: CaptureSummary, aperture: AperturePreset) {
        viewModelScope.launch(Dispatchers.IO) {
            val ctx = getApplication<Application>()
            val uri = Uri.parse(capture.uriString)
            val src = ctx.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it) } ?: return@launch
            val rendered = RanzorrPortraitEngine.applyBokeh(src, 0.5f, 0.42f, aperture.blurRadiusNorm)
            src.recycle()
            val baos = ByteArrayOutputStream()
            rendered.compress(Bitmap.CompressFormat.JPEG, 94, baos)
            rendered.recycle()
            val saved = MediaExportRepository.saveJpeg(ctx, baos.toByteArray(), "RANZORR_PORTRAIT_${aperture.label.replace("/", "")}")
            if (saved != null) {
                repository.updatePortraitAperture(capture.id, aperture.fNumber)
                withContext(Dispatchers.Main) {
                    showBanner("Saved re-focused copy (${aperture.label})")
                }
            }
        }
    }

    fun deleteCapture(capture: CaptureSummary) {
        viewModelScope.launch {
            repository.deleteCapture(capture.id)
        }
    }

    private fun syncRepeatingRequest() {
        val s = _uiState.value
        cameraEngine.updateRepeatingRequest(
            settings = s.manualSettings,
            stabilization = s.stabilizationLevel,
            isVideoMode = s.mode.isVideo,
            videoFps = s.videoConfig.fps
        )
    }

    fun showBanner(message: String) {
        bannerJob?.cancel()
        _uiState.update { it.copy(statusBanner = message) }
        bannerJob = viewModelScope.launch {
            delay(2800)
            _uiState.update { it.copy(statusBanner = null) }
        }
    }

    override fun onCleared() {
        super.onCleared()
        motionEngine.stop()
        audioMonitor.stop()
        cameraEngine.release()
    }
}
