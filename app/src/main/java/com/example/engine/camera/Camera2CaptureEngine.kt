package com.example.engine.camera

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.ImageFormat
import android.graphics.Matrix
import android.graphics.Rect
import android.graphics.SurfaceTexture
import android.hardware.camera2.CameraCaptureSession
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraDevice
import android.hardware.camera2.CameraManager
import android.hardware.camera2.CameraMetadata
import android.hardware.camera2.CaptureRequest
import android.hardware.camera2.CaptureResult
import android.hardware.camera2.DngCreator
import android.hardware.camera2.TotalCaptureResult
import android.hardware.camera2.params.DynamicRangeProfiles
import android.hardware.camera2.params.MeteringRectangle
import android.hardware.camera2.params.OutputConfiguration
import android.hardware.camera2.params.SessionConfiguration
import android.media.ImageReader
import android.media.MediaRecorder
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.HandlerThread
import android.os.ParcelFileDescriptor
import android.util.Range
import android.util.Size
import android.view.Surface
import com.example.core.model.AntiBandingMode
import com.example.core.model.AperturePreset
import com.example.core.model.AudioCodecOption
import com.example.core.model.CameraMode
import com.example.core.model.CaptureFormat
import com.example.core.model.ColorProfile
import com.example.core.model.FocusModeSetting
import com.example.core.model.HdrStrength
import com.example.core.model.ManualCameraSettings
import com.example.core.model.StabilizationLevel
import com.example.core.model.VideoCodecOption
import com.example.core.model.VideoRecordingConfig
import com.example.core.model.ZoomMode
import com.example.data.MediaExportRepository
import com.example.engine.computational.RanzorrAdaptiveFusionEngine
import com.example.engine.computational.RanzorrDynamicRangeEngine
import com.example.engine.computational.RanzorrPortraitEngine
import com.example.engine.computational.RanzorrTemporalNoiseEngine
import com.example.engine.computational.RanzorrZoomEngine
import com.example.engine.rcse.Lut3D
import com.example.engine.rcse.RanzorrColorScience
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import java.io.ByteArrayOutputStream
import java.util.concurrent.Executors
import kotlin.math.abs

data class CameraSensorTelemetry(
    val iso: Int = 0,
    val exposureTimeNs: Long = 0L,
    val focusDistanceDiopters: Float = 0f,
    val isAfFocused: Boolean = false
)

data class CaptureOutcome(
    val uri: Uri,
    val displayName: String,
    val mimeType: String,
    val isVideo: Boolean,
    val width: Int,
    val height: Int,
    val iso: Int,
    val shutterNs: Long,
    val notes: String
)

/**
 * Primary Camera2 capture & video engine.
 * Handles real camera lifecycle, manual sensor controls, tap-to-focus metering,
 * RAW1 DNG export via DngCreator, RAW2/HDR/Night computational bursts, Portrait bokeh,
 * and H.264/HEVC/HLG10 video recording via MediaRecorder.
 */
class Camera2CaptureEngine(
    private val context: Context,
    private val scope: CoroutineScope
) {
    private val cameraManager = context.getSystemService(Context.CAMERA_SERVICE) as CameraManager
    private var bgThread: HandlerThread? = null
    private var bgHandler: Handler? = null
    private val sessionExecutor = Executors.newSingleThreadExecutor()

    private var cameraDevice: CameraDevice? = null
    private var captureSession: CameraCaptureSession? = null
    private var previewSurfaceTexture: SurfaceTexture? = null
    private var previewSurface: Surface? = null
    private var jpegReader: ImageReader? = null
    private var rawReader: ImageReader? = null
    private var mediaRecorder: MediaRecorder? = null
    private var videoPfd: ParcelFileDescriptor? = null
    private var activeVideoUri: Uri? = null
    private var activeVideoName: String? = null

    private var currentCameraId: String? = null
    private var currentCharacteristics: CameraCharacteristics? = null
    private var currentPreviewSize: Size = Size(1920, 1080)
    private var currentJpegSize: Size = Size(1920, 1080)
    private var isRecordingVideo = false
    private var lastTotalResult: TotalCaptureResult? = null

    private val _isOpened = MutableStateFlow(false)
    val isOpened: StateFlow<Boolean> = _isOpened.asStateFlow()

    private val _errorMessage = MutableStateFlow<String?>(null)
    val errorMessage: StateFlow<String?> = _errorMessage.asStateFlow()

    private val _sensorTelemetry = MutableStateFlow(CameraSensorTelemetry())
    val sensorTelemetry: StateFlow<CameraSensorTelemetry> = _sensorTelemetry.asStateFlow()

    private val _previewSize = MutableStateFlow(Size(1920, 1080))
    val previewSize: StateFlow<Size> = _previewSize.asStateFlow()

    private var pendingBurstFrames = mutableListOf<Bitmap>()
    private var targetBurstCount = 1
    private var pendingCaptureConfig: PendingCaptureConfig? = null

    private data class PendingCaptureConfig(
        val mode: CameraMode,
        val format: CaptureFormat,
        val colorProfile: ColorProfile,
        val hdrStrength: HdrStrength,
        val zoomMode: ZoomMode,
        val aperture: AperturePreset,
        val activeLut: Lut3D?,
        val lutEnabled: Boolean,
        val lutIntensity: Float,
        val focusXNorm: Float,
        val focusYNorm: Float,
        val onResult: (CaptureOutcome?) -> Unit
    )

    private fun ensureThread() {
        if (bgThread == null || bgThread?.isAlive == false) {
            bgThread = HandlerThread("RanzorrCamera2").also { it.start() }
            bgHandler = Handler(bgThread!!.looper)
        }
    }

    @SuppressLint("MissingPermission")
    fun openCamera(
        cameraId: String,
        surfaceTexture: SurfaceTexture,
        settings: ManualCameraSettings,
        stabilization: StabilizationLevel,
        activeFormat: CaptureFormat,
        onOpened: (() -> Unit)? = null
    ) {
        ensureThread()
        previewSurfaceTexture = surfaceTexture
        if (cameraDevice != null && currentCameraId == cameraId) {
            startPreviewSession(settings, stabilization, activeFormat)
            onOpened?.invoke()
            return
        }
        closeCameraOnly()
        currentCameraId = cameraId
        val chars = runCatching { cameraManager.getCameraCharacteristics(cameraId) }.getOrNull()
        if (chars == null) {
            _errorMessage.value = "Camera $cameraId unavailable"
            return
        }
        currentCharacteristics = chars
        selectStreamSizes(chars)

        runCatching {
            cameraManager.openCamera(
                cameraId,
                object : CameraDevice.StateCallback() {
                    override fun onOpened(camera: CameraDevice) {
                        cameraDevice = camera
                        _isOpened.value = true
                        _errorMessage.value = null
                        startPreviewSession(settings, stabilization, activeFormat)
                        onOpened?.invoke()
                    }

                    override fun onDisconnected(camera: CameraDevice) {
                        camera.close()
                        cameraDevice = null
                        _isOpened.value = false
                    }

                    override fun onError(camera: CameraDevice, error: Int) {
                        camera.close()
                        cameraDevice = null
                        _isOpened.value = false
                        _errorMessage.value = "Camera2 error code $error"
                    }
                },
                bgHandler
            )
        }.onFailure { ex ->
            _errorMessage.value = "Unable to open camera: ${ex.message}"
        }
    }

    private fun selectStreamSizes(chars: CameraCharacteristics) {
        val map = chars.get(CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP) ?: return
        val previewChoices = map.getOutputSizes(SurfaceTexture::class.java)?.toList().orEmpty()
        currentPreviewSize = previewChoices
            .filter { it.width <= 1920 && it.height <= 1440 }
            .maxByOrNull { it.width.toLong() * it.height.toLong() }
            ?: previewChoices.firstOrNull()
            ?: Size(1280, 720)
        _previewSize.value = currentPreviewSize

        val jpegChoices = map.getOutputSizes(ImageFormat.JPEG)?.toList().orEmpty()
        currentJpegSize = jpegChoices
            .filter { it.width <= 4096 }
            .maxByOrNull { it.width.toLong() * it.height.toLong() }
            ?: jpegChoices.firstOrNull()
            ?: Size(1920, 1080)
    }

    private fun startPreviewSession(
        settings: ManualCameraSettings,
        stabilization: StabilizationLevel,
        activeFormat: CaptureFormat
    ) {
        val device = cameraDevice ?: return
        val chars = currentCharacteristics ?: return
        val st = previewSurfaceTexture ?: return
        val handler = bgHandler ?: return

        closeSessionOnly()
        st.setDefaultBufferSize(currentPreviewSize.width, currentPreviewSize.height)
        previewSurface = Surface(st)

        jpegReader = ImageReader.newInstance(currentJpegSize.width, currentJpegSize.height, ImageFormat.JPEG, 4).apply {
            setOnImageAvailableListener({ reader ->
                val img = reader.acquireLatestImage() ?: return@setOnImageAvailableListener
                val buf = img.planes[0].buffer
                val bytes = ByteArray(buf.remaining())
                buf.get(bytes)
                img.close()
                handleJpegCaptured(bytes)
            }, handler)
        }

        val map = chars.get(CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP)
        val rawSizes = map?.getOutputSizes(ImageFormat.RAW_SENSOR)
        val supportsRaw = rawSizes != null && rawSizes.isNotEmpty()
        if (supportsRaw) {
            val rs = rawSizes!!.maxByOrNull { it.width.toLong() * it.height.toLong() }!!
            rawReader = ImageReader.newInstance(rs.width, rs.height, ImageFormat.RAW_SENSOR, 2).apply {
                setOnImageAvailableListener({ reader ->
                    val img = reader.acquireLatestImage() ?: return@setOnImageAvailableListener
                    handleRawCaptured(img)
                }, handler)
            }
        }

        val targets = buildList {
            previewSurface?.let { add(it) }
            jpegReader?.surface?.let { add(it) }
            rawReader?.surface?.let { add(it) }
        }

        val stateCallback = object : CameraCaptureSession.StateCallback() {
            override fun onConfigured(session: CameraCaptureSession) {
                captureSession = session
                updateRepeatingRequest(settings, stabilization, isVideoMode = activeFormat.isVideoFormat)
            }

            override fun onConfigureFailed(session: CameraCaptureSession) {
                _errorMessage.value = "Capture session configuration failed"
            }
        }

        runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && supportsHlg10(chars) && activeFormat == CaptureFormat.HLG) {
                val configs = targets.map { surface ->
                    OutputConfiguration(surface).apply {
                        dynamicRangeProfile = DynamicRangeProfiles.HLG10
                    }
                }
                val sessionConfig = SessionConfiguration(
                    SessionConfiguration.SESSION_REGULAR,
                    configs,
                    sessionExecutor,
                    stateCallback
                )
                device.createCaptureSession(sessionConfig)
            } else {
                @Suppress("DEPRECATION")
                device.createCaptureSession(targets, stateCallback, handler)
            }
        }.onFailure {
            _errorMessage.value = "Session create failed: ${it.message}"
        }
    }

    fun updateRepeatingRequest(
        settings: ManualCameraSettings,
        stabilization: StabilizationLevel,
        isVideoMode: Boolean = false,
        videoFps: Int = 30
    ) {
        val device = cameraDevice ?: return
        val session = captureSession ?: return
        val pv = previewSurface ?: return
        val handler = bgHandler ?: return

        runCatching {
            val template = if (isVideoMode) CameraDevice.TEMPLATE_RECORD else CameraDevice.TEMPLATE_PREVIEW
            val builder = device.createCaptureRequest(template)
            builder.addTarget(pv)
            if (isVideoMode) {
                mediaRecorder?.surface?.let { builder.addTarget(it) }
                builder.set(CaptureRequest.CONTROL_AE_TARGET_FPS_RANGE, Range(videoFps, videoFps))
            }
            applySettingsToRequest(builder, settings, stabilization, isVideoMode)
            session.setRepeatingRequest(builder.build(), telemetryCallback, handler)
        }
    }

    fun triggerTapToFocus(
        xNorm: Float,
        yNorm: Float,
        settings: ManualCameraSettings,
        stabilization: StabilizationLevel
    ) {
        val device = cameraDevice ?: return
        val session = captureSession ?: return
        val chars = currentCharacteristics ?: return
        val pv = previewSurface ?: return
        val handler = bgHandler ?: return

        val activeArray = chars.get(CameraCharacteristics.SENSOR_INFO_ACTIVE_ARRAY_SIZE) ?: return
        val halfW = (activeArray.width() * 0.08f).toInt().coerceAtLeast(32)
        val halfH = (activeArray.height() * 0.08f).toInt().coerceAtLeast(32)
        val cx = (activeArray.left + xNorm.coerceIn(0.05f, 0.95f) * activeArray.width()).toInt()
        val cy = (activeArray.top + yNorm.coerceIn(0.05f, 0.95f) * activeArray.height()).toInt()
        val rect = Rect(
            (cx - halfW).coerceAtLeast(activeArray.left),
            (cy - halfH).coerceAtLeast(activeArray.top),
            (cx + halfW).coerceAtMost(activeArray.right),
            (cy + halfH).coerceAtMost(activeArray.bottom)
        )
        val meteringRect = MeteringRectangle(rect, MeteringRectangle.METERING_WEIGHT_MAX - 1)

        runCatching {
            val builder = device.createCaptureRequest(CameraDevice.TEMPLATE_PREVIEW)
            builder.addTarget(pv)
            applySettingsToRequest(builder, settings, stabilization, false)
            builder.set(CaptureRequest.CONTROL_AF_REGIONS, arrayOf(meteringRect))
            builder.set(CaptureRequest.CONTROL_AE_REGIONS, arrayOf(meteringRect))
            builder.set(CaptureRequest.CONTROL_AF_MODE, CameraMetadata.CONTROL_AF_MODE_AUTO)
            builder.set(CaptureRequest.CONTROL_AF_TRIGGER, CameraMetadata.CONTROL_AF_TRIGGER_START)
            session.capture(builder.build(), telemetryCallback, handler)
        }
    }

    fun capturePhoto(
        mode: CameraMode,
        format: CaptureFormat,
        colorProfile: ColorProfile,
        hdrStrength: HdrStrength,
        zoomMode: ZoomMode,
        aperture: AperturePreset,
        activeLut: Lut3D?,
        lutEnabled: Boolean,
        lutIntensity: Float,
        focusXNorm: Float,
        focusYNorm: Float,
        settings: ManualCameraSettings,
        stabilization: StabilizationLevel,
        maxBurstFrames: Int,
        onResult: (CaptureOutcome?) -> Unit
    ) {
        val device = cameraDevice ?: run {
            onResult(null)
            return
        }
        val session = captureSession ?: run {
            onResult(null)
            return
        }
        val handler = bgHandler ?: return

        pendingCaptureConfig = PendingCaptureConfig(
            mode, format, colorProfile, hdrStrength, zoomMode, aperture,
            activeLut, lutEnabled, lutIntensity, focusXNorm, focusYNorm, onResult
        )

        // True RAW1 single-frame DNG path
        if (format == CaptureFormat.RAW1 && rawReader != null) {
            runCatching {
                val builder = device.createCaptureRequest(CameraDevice.TEMPLATE_STILL_CAPTURE)
                builder.addTarget(rawReader!!.surface)
                applySettingsToRequest(builder, settings, StabilizationLevel.OFF, false)
                // Disable noise reduction & edge sharpening for cleanest sensor RAW
                builder.set(CaptureRequest.NOISE_REDUCTION_MODE, CameraMetadata.NOISE_REDUCTION_MODE_OFF)
                builder.set(CaptureRequest.EDGE_MODE, CameraMetadata.EDGE_MODE_OFF)
                session.capture(builder.build(), telemetryCallback, handler)
            }.onFailure {
                onResult(null)
            }
            return
        }

        // Computational multi-frame burst for RAW2 / Night / Ultra HDR
        val burstTarget = when {
            format == CaptureFormat.RAW2 -> maxBurstFrames.coerceIn(3, 5)
            mode == CameraMode.NIGHT -> maxBurstFrames.coerceIn(3, 5)
            format == CaptureFormat.ULTRA_HDR -> 3
            else -> 1
        }
        pendingBurstFrames.clear()
        targetBurstCount = burstTarget

        val jpegSurface = jpegReader?.surface ?: run {
            onResult(null)
            return
        }

        runCatching {
            if (burstTarget > 1) {
                val requests = mutableListOf<CaptureRequest>()
                val evOffsets = if (format == CaptureFormat.ULTRA_HDR) listOf(-2, 0, 1) else List(burstTarget) { 0 }
                val chars = currentCharacteristics
                val aeRange = chars?.get(CameraCharacteristics.CONTROL_AE_COMPENSATION_RANGE)
                for (i in 0 until burstTarget) {
                    val b = device.createCaptureRequest(CameraDevice.TEMPLATE_STILL_CAPTURE)
                    b.addTarget(jpegSurface)
                    applySettingsToRequest(b, settings, stabilization, false)
                    if (!settings.isManualExposure && aeRange != null && i < evOffsets.size) {
                        val evTarget = (settings.evIndex + evOffsets[i]).coerceIn(aeRange.lower, aeRange.upper)
                        b.set(CaptureRequest.CONTROL_AE_EXPOSURE_COMPENSATION, evTarget)
                    }
                    requests.add(b.build())
                }
                session.captureBurst(requests, telemetryCallback, handler)
            } else {
                val builder = device.createCaptureRequest(CameraDevice.TEMPLATE_STILL_CAPTURE)
                builder.addTarget(jpegSurface)
                applySettingsToRequest(builder, settings, stabilization, false)
                session.capture(builder.build(), telemetryCallback, handler)
            }
        }.onFailure {
            onResult(null)
        }
    }

    private fun handleRawCaptured(image: android.media.Image) {
        val cfg = pendingCaptureConfig
        val chars = currentCharacteristics
        val result = lastTotalResult
        if (cfg == null || chars == null || result == null) {
            image.close()
            cfg?.onResult?.invoke(null)
            return
        }
        scope.launch(Dispatchers.IO) {
            val saved = runCatching {
                val creator = DngCreator(chars, result)
                val pair = MediaExportRepository.saveDng(context, "RANZORR_RAW1") { out ->
                    creator.writeImage(out, image)
                }
                creator.close()
                pair
            }.getOrNull()
            image.close()
            if (saved != null) {
                cfg.onResult(
                    CaptureOutcome(
                        uri = saved.first,
                        displayName = saved.second,
                        mimeType = "image/x-adobe-dng",
                        isVideo = false,
                        width = image.width,
                        height = image.height,
                        iso = _sensorTelemetry.value.iso,
                        shutterNs = _sensorTelemetry.value.exposureTimeNs,
                        notes = "RAW1 Single-Frame Sensor DNG (no multi-frame stack, no sharpening)"
                    )
                )
            } else {
                cfg.onResult(null)
            }
        }
    }

    private fun handleJpegCaptured(bytes: ByteArray) {
        val cfg = pendingCaptureConfig ?: return
        val rawBmp = BitmapFactory.decodeByteArray(bytes, 0, bytes.size) ?: return
        val oriented = rotateIfNeeded(rawBmp, getSensorOrientation())
        if (oriented != rawBmp) rawBmp.recycle()

        if (targetBurstCount > 1) {
            pendingBurstFrames.add(oriented)
            if (pendingBurstFrames.size < targetBurstCount) return
            val batch = pendingBurstFrames.toList()
            pendingBurstFrames.clear()
            processAndSavePhoto(batch, cfg)
        } else {
            processAndSavePhoto(listOf(oriented), cfg)
        }
    }

    private fun processAndSavePhoto(frames: List<Bitmap>, cfg: PendingCaptureConfig) {
        scope.launch(Dispatchers.Default) {
            val notes = mutableListOf<String>()
            var working = if (frames.size > 1) {
                val res = RanzorrAdaptiveFusionEngine.fuseFramesLinear(frames)
                notes.add("RAFE ${res.framesUsed}f (ghost rej ${String.format("%.1f", res.ghostRejectedPercent)}%)")
                frames.drop(1).forEach { it.recycle() }
                res.bitmap
            } else {
                frames.first()
            }

            // RTNE denoising for Night or RAW2 computational
            if (cfg.mode == CameraMode.NIGHT || cfg.format == CaptureFormat.RAW2) {
                val sigma = RanzorrTemporalNoiseEngine.estimateNoiseSigma(working)
                val denoiseStr = if (cfg.mode == CameraMode.NIGHT) (sigma * 9f).coerceIn(0.2f, 0.72f) else 0.18f
                val denoised = RanzorrTemporalNoiseEngine.applyEdgePreservingDenoise(working, denoiseStr)
                if (denoised != working) working.recycle()
                working = denoised
                notes.add("RTNE σ=${String.format("%.3f", sigma)}")
            }

            // RDRE tone mapping (skip creative tone-map for pure RAW1/RAW2)
            if (cfg.format != CaptureFormat.RAW1 && cfg.format != CaptureFormat.RAW2) {
                val tm = RanzorrDynamicRangeEngine.applyToneMapping(working, cfg.hdrStrength, cfg.colorProfile)
                if (tm != working) working.recycle()
                working = tm
                notes.add("RCSE ${cfg.colorProfile.label}")
            } else if (cfg.format == CaptureFormat.RAW2) {
                notes.add("Linear computational stack (no creative profile)")
            }

            // Ultra HDR companion gain map metadata log
            if (cfg.format == CaptureFormat.ULTRA_HDR) {
                val gainMap = RanzorrDynamicRangeEngine.computeGainMap(working)
                gainMap.recycle()
                notes.add("UltraHDR GainMap ready")
            }

            // RPIE portrait bokeh
            if (cfg.mode == CameraMode.PORTRAIT) {
                val bokeh = RanzorrPortraitEngine.applyBokeh(
                    working,
                    cfg.focusXNorm,
                    cfg.focusYNorm,
                    cfg.aperture.blurRadiusNorm
                )
                if (bokeh != working) working.recycle()
                working = bokeh
                notes.add("RPIE ${cfg.aperture.label}")
            }

            // RCZE zoom enhancement
            if (cfg.zoomMode != ZoomMode.NATURAL) {
                val zoomed = RanzorrZoomEngine.processDigitalZoom(working, cfg.zoomMode)
                if (zoomed != working) working.recycle()
                working = zoomed
                notes.add("RCZE AI Zoom")
            }

            // Apply 3D LUT if enabled & compatible (skip on RAW2)
            if (cfg.lutEnabled && cfg.activeLut != null && cfg.format != CaptureFormat.RAW2) {
                val graded = cfg.activeLut.applyToBitmap(working, cfg.lutIntensity)
                if (graded != working) working.recycle()
                working = graded
                notes.add("LUT ${cfg.activeLut.metadata.name} (${(cfg.lutIntensity * 100).toInt()}%)")
            }

            val baos = ByteArrayOutputStream()
            working.compress(Bitmap.CompressFormat.JPEG, 95, baos)
            val w = working.width
            val h = working.height
            working.recycle()

            val saved = MediaExportRepository.saveJpeg(context, baos.toByteArray(), "RANZORR_${cfg.format.shortLabel}")
            if (saved != null) {
                cfg.onResult(
                    CaptureOutcome(
                        uri = saved.first,
                        displayName = saved.second,
                        mimeType = "image/jpeg",
                        isVideo = false,
                        width = w,
                        height = h,
                        iso = _sensorTelemetry.value.iso,
                        shutterNs = _sensorTelemetry.value.exposureTimeNs,
                        notes = notes.joinToString(" · ")
                    )
                )
            } else {
                cfg.onResult(null)
            }
        }
    }

    fun startVideoRecording(
        config: VideoRecordingConfig,
        format: CaptureFormat,
        settings: ManualCameraSettings,
        stabilization: StabilizationLevel,
        hasAudioPermission: Boolean,
        onStarted: () -> Unit,
        onError: (String) -> Unit
    ) {
        val device = cameraDevice ?: return onError("Camera not ready")
        val pv = previewSurface ?: return onError("Preview surface missing")
        val handler = bgHandler ?: return onError("Handler missing")

        val outPair = MediaExportRepository.createVideoOutputUri(context, "RANZORR_${format.shortLabel}")
            ?: return onError("Unable to create video MediaStore entry")
        val (uri, name) = outPair
        val pfd = runCatching { context.contentResolver.openFileDescriptor(uri, "rw") }.getOrNull()
            ?: return onError("Unable to open video descriptor")

        activeVideoUri = uri
        activeVideoName = name
        videoPfd = pfd

        val recorder = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            MediaRecorder(context)
        } else {
            @Suppress("DEPRECATION")
            MediaRecorder()
        }

        val prepareOk = runCatching {
            val useAudio = config.audioEnabled && hasAudioPermission
            if (useAudio) recorder.setAudioSource(MediaRecorder.AudioSource.CAMCORDER)
            recorder.setVideoSource(MediaRecorder.VideoSource.SURFACE)
            recorder.setOutputFormat(MediaRecorder.OutputFormat.MPEG_4)
            recorder.setOutputFile(pfd.fileDescriptor)
            recorder.setVideoEncodingBitRate(config.bitrateMbps * 1_000_000)
            recorder.setVideoFrameRate(config.fps)
            recorder.setVideoSize(config.width, config.height)
            recorder.setVideoEncoder(
                if (config.codec == VideoCodecOption.HEVC) MediaRecorder.VideoEncoder.HEVC
                else MediaRecorder.VideoEncoder.H264
            )
            if (useAudio) {
                recorder.setAudioEncodingBitRate(if (config.audioCodec == AudioCodecOption.PCM_WAV) 320_000 else 256_000)
                recorder.setAudioSamplingRate(48000)
                recorder.setAudioChannels(2)
                recorder.setAudioEncoder(MediaRecorder.AudioEncoder.AAC)
            }
            recorder.setOrientationHint(getSensorOrientation())
            recorder.prepare()
        }

        if (prepareOk.isFailure) {
            runCatching { recorder.release() }
            runCatching { pfd.close() }
            videoPfd = null
            onError("Video encoder setup failed: ${prepareOk.exceptionOrNull()?.message}")
            return
        }

        mediaRecorder = recorder
        closeSessionOnly()

        val targets = listOf(pv, recorder.surface)
        runCatching {
            @Suppress("DEPRECATION")
            device.createCaptureSession(
                targets,
                object : CameraCaptureSession.StateCallback() {
                    override fun onConfigured(session: CameraCaptureSession) {
                        captureSession = session
                        runCatching {
                            val req = device.createCaptureRequest(CameraDevice.TEMPLATE_RECORD)
                            req.addTarget(pv)
                            req.addTarget(recorder.surface)
                            req.set(CaptureRequest.CONTROL_AE_TARGET_FPS_RANGE, Range(config.fps, config.fps))
                            applySettingsToRequest(req, settings, stabilization, true)
                            session.setRepeatingRequest(req.build(), telemetryCallback, handler)
                            recorder.start()
                            isRecordingVideo = true
                            onStarted()
                        }.onFailure { ex ->
                            isRecordingVideo = false
                            onError("Video start failed: ${ex.message}")
                        }
                    }

                    override fun onConfigureFailed(session: CameraCaptureSession) {
                        onError("Video capture session failed")
                    }
                },
                handler
            )
        }.onFailure { ex ->
            onError("Video session error: ${ex.message}")
        }
    }

    fun stopVideoRecording(
        config: VideoRecordingConfig,
        format: CaptureFormat,
        settings: ManualCameraSettings,
        stabilization: StabilizationLevel,
        onSaved: (CaptureOutcome?) -> Unit
    ) {
        if (!isRecordingVideo) {
            onSaved(null)
            return
        }
        isRecordingVideo = false
        val rec = mediaRecorder
        mediaRecorder = null
        val uri = activeVideoUri
        val name = activeVideoName ?: "RANZORR_VIDEO.mp4"
        val pfd = videoPfd
        videoPfd = null

        val ok = runCatching {
            rec?.stop()
            rec?.reset()
            rec?.release()
            pfd?.close()
            if (uri != null) {
                MediaExportRepository.finalizeVideoUri(context, uri)
            }
            true
        }.getOrDefault(false)

        if (ok && uri != null) {
            onSaved(
                CaptureOutcome(
                    uri = uri,
                    displayName = name,
                    mimeType = "video/mp4",
                    isVideo = true,
                    width = config.width,
                    height = config.height,
                    iso = _sensorTelemetry.value.iso,
                    shutterNs = _sensorTelemetry.value.exposureTimeNs,
                    notes = "${format.label} · ${config.codec.label} ${config.bitrateMbps}Mbps @ ${config.fps}fps"
                )
            )
        } else {
            onSaved(null)
        }

        // Restore preview session
        startPreviewSession(settings, stabilization, format)
    }

    private fun applySettingsToRequest(
        builder: CaptureRequest.Builder,
        settings: ManualCameraSettings,
        stabilization: StabilizationLevel,
        isVideoMode: Boolean
    ) {
        val chars = currentCharacteristics ?: return

        // Anti-banding
        val abMode = when (settings.antiBandingMode) {
            AntiBandingMode.AUTO -> CameraMetadata.CONTROL_AE_ANTIBANDING_MODE_AUTO
            AntiBandingMode.HZ_50 -> CameraMetadata.CONTROL_AE_ANTIBANDING_MODE_50HZ
            AntiBandingMode.HZ_60 -> CameraMetadata.CONTROL_AE_ANTIBANDING_MODE_60HZ
            AntiBandingMode.OFF -> CameraMetadata.CONTROL_AE_ANTIBANDING_MODE_OFF
        }
        builder.set(CaptureRequest.CONTROL_AE_ANTIBANDING_MODE, abMode)

        // Exposure
        if (settings.isManualExposure) {
            builder.set(CaptureRequest.CONTROL_AE_MODE, CameraMetadata.CONTROL_AE_MODE_OFF)
            val isoRange = chars.get(CameraCharacteristics.SENSOR_INFO_SENSITIVITY_RANGE)
            val expRange = chars.get(CameraCharacteristics.SENSOR_INFO_EXPOSURE_TIME_RANGE)
            val clampedIso = isoRange?.let { settings.iso.coerceIn(it.lower, it.upper) } ?: settings.iso
            val clampedExp = expRange?.let { settings.exposureTimeNs.coerceIn(it.lower, it.upper) } ?: settings.exposureTimeNs
            builder.set(CaptureRequest.SENSOR_SENSITIVITY, clampedIso)
            builder.set(CaptureRequest.SENSOR_EXPOSURE_TIME, clampedExp)
        } else {
            builder.set(CaptureRequest.CONTROL_AE_MODE, CameraMetadata.CONTROL_AE_MODE_ON)
            builder.set(CaptureRequest.CONTROL_AE_LOCK, settings.aeLocked)
            val evRange = chars.get(CameraCharacteristics.CONTROL_AE_COMPENSATION_RANGE)
            if (evRange != null) {
                builder.set(
                    CaptureRequest.CONTROL_AE_EXPOSURE_COMPENSATION,
                    settings.evIndex.coerceIn(evRange.lower, evRange.upper)
                )
            }
        }

        // Focus
        val minFocusDist = chars.get(CameraCharacteristics.LENS_INFO_MINIMUM_FOCUS_DISTANCE) ?: 0f
        when (settings.focusMode) {
            FocusModeSetting.MANUAL -> {
                builder.set(CaptureRequest.CONTROL_AF_MODE, CameraMetadata.CONTROL_AF_MODE_OFF)
                builder.set(
                    CaptureRequest.LENS_FOCUS_DISTANCE,
                    settings.manualFocusDistance.coerceIn(0f, minFocusDist)
                )
            }
            FocusModeSetting.AUTO_SINGLE -> {
                builder.set(CaptureRequest.CONTROL_AF_MODE, CameraMetadata.CONTROL_AF_MODE_AUTO)
            }
            FocusModeSetting.AUTO_CONTINUOUS -> {
                builder.set(
                    CaptureRequest.CONTROL_AF_MODE,
                    if (isVideoMode) CameraMetadata.CONTROL_AF_MODE_CONTINUOUS_VIDEO
                    else CameraMetadata.CONTROL_AF_MODE_CONTINUOUS_PICTURE
                )
            }
        }

        // White Balance
        if (settings.isManualWhiteBalance) {
            builder.set(CaptureRequest.CONTROL_AWB_MODE, CameraMetadata.CONTROL_AWB_MODE_OFF)
            builder.set(CaptureRequest.COLOR_CORRECTION_MODE, CameraMetadata.COLOR_CORRECTION_MODE_TRANSFORM_MATRIX)
            builder.set(
                CaptureRequest.COLOR_CORRECTION_GAINS,
                RanzorrColorScience.kelvinToRggbGains(settings.kelvin, settings.tint)
            )
        } else {
            builder.set(CaptureRequest.CONTROL_AWB_MODE, CameraMetadata.CONTROL_AWB_MODE_AUTO)
            builder.set(CaptureRequest.CONTROL_AWB_LOCK, settings.awbLocked)
        }

        // Zoom
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            val zRange = chars.get(CameraCharacteristics.CONTROL_ZOOM_RATIO_RANGE)
            if (zRange != null) {
                builder.set(
                    CaptureRequest.CONTROL_ZOOM_RATIO,
                    settings.zoomRatio.coerceIn(zRange.lower, zRange.upper)
                )
            }
        } else {
            val active = chars.get(CameraCharacteristics.SENSOR_INFO_ACTIVE_ARRAY_SIZE)
            if (active != null && settings.zoomRatio > 1.01f) {
                val factor = settings.zoomRatio.coerceIn(1f, 8f)
                val nw = (active.width() / factor).toInt()
                val nh = (active.height() / factor).toInt()
                val left = (active.width() - nw) / 2
                val top = (active.height() - nh) / 2
                builder.set(CaptureRequest.SCALER_CROP_REGION, Rect(left, top, left + nw, top + nh))
            }
        }

        // Hardware OIS & Video EIS
        val oisModes = chars.get(CameraCharacteristics.LENS_INFO_AVAILABLE_OPTICAL_STABILIZATION) ?: IntArray(0)
        if (oisModes.contains(CameraMetadata.LENS_OPTICAL_STABILIZATION_MODE_ON)) {
            builder.set(
                CaptureRequest.LENS_OPTICAL_STABILIZATION_MODE,
                if (stabilization != StabilizationLevel.OFF) CameraMetadata.LENS_OPTICAL_STABILIZATION_MODE_ON
                else CameraMetadata.LENS_OPTICAL_STABILIZATION_MODE_OFF
            )
        }
        val eisModes = chars.get(CameraCharacteristics.CONTROL_AVAILABLE_VIDEO_STABILIZATION_MODES) ?: IntArray(0)
        if (isVideoMode && eisModes.contains(CameraMetadata.CONTROL_VIDEO_STABILIZATION_MODE_ON)) {
            builder.set(
                CaptureRequest.CONTROL_VIDEO_STABILIZATION_MODE,
                if (stabilization != StabilizationLevel.OFF) CameraMetadata.CONTROL_VIDEO_STABILIZATION_MODE_ON
                else CameraMetadata.CONTROL_VIDEO_STABILIZATION_MODE_OFF
            )
        }
    }

    private val telemetryCallback = object : CameraCaptureSession.CaptureCallback() {
        override fun onCaptureCompleted(
            session: CameraCaptureSession,
            request: CaptureRequest,
            result: TotalCaptureResult
        ) {
            lastTotalResult = result
            val iso = result.get(CaptureResult.SENSOR_SENSITIVITY) ?: 0
            val exp = result.get(CaptureResult.SENSOR_EXPOSURE_TIME) ?: 0L
            val fd = result.get(CaptureResult.LENS_FOCUS_DISTANCE) ?: 0f
            val afState = result.get(CaptureResult.CONTROL_AF_STATE)
            val focused = afState == CaptureResult.CONTROL_AF_STATE_FOCUSED_LOCKED ||
                afState == CaptureResult.CONTROL_AF_STATE_PASSIVE_FOCUSED
            if (abs(iso - _sensorTelemetry.value.iso) > 0 || abs(exp - _sensorTelemetry.value.exposureTimeNs) > 1000L) {
                _sensorTelemetry.value = CameraSensorTelemetry(iso, exp, fd, focused)
            }
        }
    }

    private fun supportsHlg10(chars: CameraCharacteristics): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            chars.get(CameraCharacteristics.REQUEST_AVAILABLE_DYNAMIC_RANGE_PROFILES)
                ?.supportedProfiles?.contains(DynamicRangeProfiles.HLG10) == true
        } else false
    }

    private fun getSensorOrientation(): Int =
        currentCharacteristics?.get(CameraCharacteristics.SENSOR_ORIENTATION) ?: 90

    private fun rotateIfNeeded(bitmap: Bitmap, degrees: Int): Bitmap {
        if (degrees == 0) return bitmap
        val m = Matrix().apply { postRotate(degrees.toFloat()) }
        return Bitmap.createBitmap(bitmap, 0, 0, bitmap.width, bitmap.height, m, true)
    }

    private fun closeSessionOnly() {
        runCatching { captureSession?.close() }
        captureSession = null
        runCatching { jpegReader?.close() }
        jpegReader = null
        runCatching { rawReader?.close() }
        rawReader = null
        runCatching { previewSurface?.release() }
        previewSurface = null
    }

    private fun closeCameraOnly() {
        closeSessionOnly()
        runCatching { cameraDevice?.close() }
        cameraDevice = null
        _isOpened.value = false
    }

    fun release() {
        if (isRecordingVideo) {
            runCatching { mediaRecorder?.stop() }
            runCatching { mediaRecorder?.release() }
            mediaRecorder = null
            isRecordingVideo = false
        }
        closeCameraOnly()
        runCatching { bgThread?.quitSafely() }
        bgThread = null
        bgHandler = null
        sessionExecutor.shutdown()
    }
}
