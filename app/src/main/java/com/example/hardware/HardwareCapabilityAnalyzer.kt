package com.example.hardware

import android.app.ActivityManager
import android.content.Context
import android.graphics.ImageFormat
import android.hardware.Sensor
import android.hardware.SensorManager
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import android.hardware.camera2.CameraMetadata
import android.hardware.camera2.params.DynamicRangeProfiles
import android.media.AudioDeviceInfo
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioRecord
import android.media.CamcorderProfile
import android.media.MediaCodecInfo
import android.media.MediaCodecList
import android.media.MediaRecorder
import android.os.Build
import android.util.Range
import android.util.Size
import com.example.core.model.AudioInputDeviceInfo
import com.example.core.model.CameraLensCapability
import com.example.core.model.CodecCapability
import com.example.core.model.DeviceHardwareReport
import com.example.core.model.FeatureCapability
import com.example.core.model.LensOption
import com.example.core.model.ProcessingTier
import com.example.core.model.ResolutionFpsOption
import com.example.core.model.SupportStatus
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import kotlin.math.roundToInt
import kotlin.system.measureNanoTime

class HardwareCapabilityAnalyzer(private val context: Context) {

    suspend fun analyze(): DeviceHardwareReport = withContext(Dispatchers.Default) {
        val cameraManager = context.getSystemService(Context.CAMERA_SERVICE) as? CameraManager
        val sensorManager = context.getSystemService(Context.SENSOR_SERVICE) as? SensorManager
        val activityManager = context.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager
        val audioManager = context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager

        val memInfo = ActivityManager.MemoryInfo()
        activityManager?.getMemoryInfo(memInfo)
        val totalRamMb = if (memInfo.totalMem > 0L) memInfo.totalMem / (1024L * 1024L) else 4096L
        val cpuCores = Runtime.getRuntime().availableProcessors().coerceAtLeast(1)

        val hasGyro = sensorManager?.getDefaultSensor(Sensor.TYPE_GYROSCOPE) != null
        val hasAccel = sensorManager?.getDefaultSensor(Sensor.TYPE_ACCELEROMETER) != null

        val glesVersion = activityManager?.deviceConfigurationInfo?.glEsVersion ?: "2.0"

        val cameras = mutableListOf<CameraLensCapability>()
        if (cameraManager != null) {
            val ids = runCatching { cameraManager.cameraIdList }.getOrDefault(emptyArray())
            for (id in ids) {
                runCatching {
                    val chars = cameraManager.getCameraCharacteristics(id)
                    cameras.add(inspectCamera(id, chars))
                }
            }
        }

        val codecs = inspectEncoders()
        val audioInputs = inspectAudioInputs(audioManager)
        val supports48kStereo = check48kStereoAudio()
        val benchmarkMs = runIspBenchmark()

        val has4k = cameras.any { cam -> cam.videoOptions.any { it.width >= 3840 } }
        val hasHlgOr10Bit = cameras.any { it.supportsHlg10 || it.supports10BitOutput }
        val hasRaw = cameras.any { it.supportsRawSensor }

        val tier = when {
            totalRamMb >= 7500 && cpuCores >= 8 && benchmarkMs < 18f && (has4k || hasHlgOr10Bit) ->
                ProcessingTier.MAXIMUM
            totalRamMb >= 4000 && cpuCores >= 6 && benchmarkMs < 40f ->
                ProcessingTier.STANDARD
            else -> ProcessingTier.LITE
        }

        val featureMatrix = buildFeatureMatrix(cameras, codecs, hasGyro, hasAccel, supports48kStereo, tier, hasRaw)

        val isoFmt = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss'Z'", Locale.US).apply {
            timeZone = TimeZone.getTimeZone("UTC")
        }

        DeviceHardwareReport(
            generatedAtIso = isoFmt.format(Date()),
            manufacturer = Build.MANUFACTURER ?: "Unknown",
            model = Build.MODEL ?: "Unknown",
            device = Build.DEVICE ?: "Unknown",
            androidVersion = Build.VERSION.RELEASE ?: "Unknown",
            sdkInt = Build.VERSION.SDK_INT,
            cpuCores = cpuCores,
            totalRamMb = totalRamMb,
            processingTier = tier,
            hasGyroscope = hasGyro,
            hasAccelerometer = hasAccel,
            openGlEsVersion = glesVersion,
            supports48kHzStereoAudio = supports48kStereo,
            cameras = cameras,
            codecs = codecs,
            audioInputs = audioInputs,
            featureMatrix = featureMatrix,
            benchmarkScoreMs = benchmarkMs
        )
    }

    private fun inspectCamera(id: String, chars: CameraCharacteristics): CameraLensCapability {
        val facing = when (chars.get(CameraCharacteristics.LENS_FACING)) {
            CameraCharacteristics.LENS_FACING_BACK -> "BACK"
            CameraCharacteristics.LENS_FACING_FRONT -> "FRONT"
            CameraCharacteristics.LENS_FACING_EXTERNAL -> "EXTERNAL"
            else -> "UNKNOWN"
        }

        val hwLevel = when (chars.get(CameraCharacteristics.INFO_SUPPORTED_HARDWARE_LEVEL)) {
            CameraCharacteristics.INFO_SUPPORTED_HARDWARE_LEVEL_FULL -> "FULL"
            CameraCharacteristics.INFO_SUPPORTED_HARDWARE_LEVEL_3 -> "LEVEL_3"
            CameraCharacteristics.INFO_SUPPORTED_HARDWARE_LEVEL_LIMITED -> "LIMITED"
            CameraCharacteristics.INFO_SUPPORTED_HARDWARE_LEVEL_LEGACY -> "LEGACY"
            CameraCharacteristics.INFO_SUPPORTED_HARDWARE_LEVEL_EXTERNAL -> "EXTERNAL"
            else -> "UNKNOWN"
        }

        val capabilities = chars.get(CameraCharacteristics.REQUEST_AVAILABLE_CAPABILITIES) ?: IntArray(0)
        val isLogicalMulti = capabilities.contains(CameraCharacteristics.REQUEST_AVAILABLE_CAPABILITIES_LOGICAL_MULTI_CAMERA)
        val supportsRawCap = capabilities.contains(CameraCharacteristics.REQUEST_AVAILABLE_CAPABILITIES_RAW)
        val supportsManualSensor = capabilities.contains(CameraCharacteristics.REQUEST_AVAILABLE_CAPABILITIES_MANUAL_SENSOR)
        val supportsManualPost = capabilities.contains(CameraCharacteristics.REQUEST_AVAILABLE_CAPABILITIES_MANUAL_POST_PROCESSING)
        val supportsReadSettings = capabilities.contains(CameraCharacteristics.REQUEST_AVAILABLE_CAPABILITIES_READ_SENSOR_SETTINGS)
        val supports10BitCap = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            capabilities.contains(CameraCharacteristics.REQUEST_AVAILABLE_CAPABILITIES_DYNAMIC_RANGE_TEN_BIT)
        } else false

        val physicalIds = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            runCatching { chars.physicalCameraIds.toList() }.getOrDefault(emptyList())
        } else emptyList()

        val pixelArray = chars.get(CameraCharacteristics.SENSOR_INFO_PIXEL_ARRAY_SIZE) ?: Size(0, 0)
        val activeArray = chars.get(CameraCharacteristics.SENSOR_INFO_ACTIVE_ARRAY_SIZE)
        val activeRectStr = activeArray?.let { "${it.left},${it.top} -> ${it.width()}×${it.height()}" } ?: "Unknown"
        val megapixels = ((pixelArray.width.toLong() * pixelArray.height.toLong()) / 1_000_000f)

        val focalLengths = chars.get(CameraCharacteristics.LENS_INFO_AVAILABLE_FOCAL_LENGTHS)?.toList() ?: emptyList()
        val apertures = chars.get(CameraCharacteristics.LENS_INFO_AVAILABLE_APERTURES)?.toList() ?: emptyList()
        val isoRange: Range<Int>? = chars.get(CameraCharacteristics.SENSOR_INFO_SENSITIVITY_RANGE)
        val expRange: Range<Long>? = chars.get(CameraCharacteristics.SENSOR_INFO_EXPOSURE_TIME_RANGE)
        val minFocusDist = chars.get(CameraCharacteristics.LENS_INFO_MINIMUM_FOCUS_DISTANCE) ?: 0f

        val zoomRange = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            chars.get(CameraCharacteristics.CONTROL_ZOOM_RATIO_RANGE)
        } else null
        val minZoom = zoomRange?.lower ?: 1.0f
        val maxZoom = zoomRange?.upper ?: (chars.get(CameraCharacteristics.SCALER_AVAILABLE_MAX_DIGITAL_ZOOM) ?: 1.0f)

        val map = chars.get(CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP)
        val outputFormatsInt = map?.outputFormats ?: IntArray(0)
        val outputFormatNames = outputFormatsInt.map { formatName(it) }.distinct().sorted()

        val rawSensorSupported = supportsRawCap || outputFormatsInt.contains(ImageFormat.RAW_SENSOR)
        val raw10Supported = outputFormatsInt.contains(ImageFormat.RAW10)
        val raw12Supported = outputFormatsInt.contains(ImageFormat.RAW12)

        val oisModes = chars.get(CameraCharacteristics.LENS_INFO_AVAILABLE_OPTICAL_STABILIZATION) ?: IntArray(0)
        val supportsOis = oisModes.contains(CameraMetadata.LENS_OPTICAL_STABILIZATION_MODE_ON)

        val eisModes = chars.get(CameraCharacteristics.CONTROL_AVAILABLE_VIDEO_STABILIZATION_MODES) ?: IntArray(0)
        val supportsEis = eisModes.contains(CameraMetadata.CONTROL_VIDEO_STABILIZATION_MODE_ON)
        val supportsPreviewStab = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            eisModes.contains(CameraMetadata.CONTROL_VIDEO_STABILIZATION_MODE_PREVIEW_STABILIZATION)
        } else false

        var supportsHlg10 = false
        var supportsHdr10 = false
        var supportsHdr10Plus = false
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val drp = chars.get(CameraCharacteristics.REQUEST_AVAILABLE_DYNAMIC_RANGE_PROFILES)
            val supportedProfiles = drp?.supportedProfiles ?: emptySet()
            supportsHlg10 = supportedProfiles.contains(DynamicRangeProfiles.HLG10)
            supportsHdr10 = supportedProfiles.contains(DynamicRangeProfiles.HDR10)
            supportsHdr10Plus = supportedProfiles.contains(DynamicRangeProfiles.HDR10_PLUS)
        }

        val jpegSizes = map?.getOutputSizes(ImageFormat.JPEG)?.toList().orEmpty()
        val maxJpeg = jpegSizes.maxByOrNull { it.width.toLong() * it.height.toLong() } ?: Size(0, 0)

        val videoSizes = map?.getOutputSizes(MediaRecorder::class.java)?.toList().orEmpty()
        val fpsRanges = chars.get(CameraCharacteristics.CONTROL_AE_AVAILABLE_TARGET_FPS_RANGES)?.toList().orEmpty()
        val baseFpsList = fpsRanges.flatMap { listOf(it.upper) }.distinct().filter { it in 15..120 }.sorted()
        val defaultFps = if (baseFpsList.isNotEmpty()) baseFpsList else listOf(30)

        val candidateTargets = listOf(
            Triple(3840, 2160, "4K UHD"),
            Triple(2560, 1440, "1440p QHD"),
            Triple(1920, 1080, "1080p FHD"),
            Triple(1280, 720, "720p HD")
        )
        val videoOptions = candidateTargets.mapNotNull { (w, h, label) ->
            val match = videoSizes.firstOrNull { it.width == w && it.height == h }
            if (match != null) {
                val fpsForSize = mutableListOf<Int>()
                for (target in listOf(24, 25, 30, 50, 60)) {
                    val minDurNs = runCatching { map?.getOutputMinFrameDuration(MediaRecorder::class.java, match) ?: 0L }.getOrDefault(0L)
                    val maxFpsFromDur = if (minDurNs > 0L) (1_000_000_000.0 / minDurNs).toInt() else 60
                    if (target <= maxFpsFromDur && (defaultFps.any { it >= target } || target <= 30)) {
                        fpsForSize.add(target)
                    }
                }
                if (fpsForSize.isEmpty()) fpsForSize.add(30)
                ResolutionFpsOption(w, h, label, fpsForSize)
            } else null
        }

        val hsOptions = if (map != null) {
            runCatching {
                map.highSpeedVideoSizes.flatMap { sz ->
                    map.getHighSpeedVideoFpsRangesFor(sz).map { rng ->
                        "${sz.width}×${sz.height} @ ${rng.upper}fps"
                    }
                }.distinct().take(6)
            }.getOrDefault(emptyList())
        } else emptyList()

        return CameraLensCapability(
            cameraId = id,
            physicalCameraIds = physicalIds,
            isLogicalMultiCamera = isLogicalMulti,
            facing = facing,
            hardwareLevel = hwLevel,
            sensorWidthPx = pixelArray.width,
            sensorHeightPx = pixelArray.height,
            megapixels = megapixels,
            activeArrayRect = activeRectStr,
            focalLengthsMm = focalLengths,
            apertures = apertures,
            isoMin = isoRange?.lower ?: 100,
            isoMax = isoRange?.upper ?: 3200,
            exposureTimeMinNs = expRange?.lower ?: 125_000L,
            exposureTimeMaxNs = expRange?.upper ?: 1_000_000_000L,
            minFocusDistanceDiopters = minFocusDist,
            minZoomRatio = minZoom,
            maxZoomRatio = maxZoom,
            supportsRawSensor = rawSensorSupported,
            supportsRaw10 = raw10Supported,
            supportsRaw12 = raw12Supported,
            supportsManualSensor = supportsManualSensor,
            supportsManualPostProcessing = supportsManualPost,
            supportsReadSensorSettings = supportsReadSettings,
            supportsOis = supportsOis,
            supportsEis = supportsEis,
            supportsPreviewStabilization = supportsPreviewStab,
            supportsHlg10 = supportsHlg10,
            supportsHdr10 = supportsHdr10,
            supportsHdr10Plus = supportsHdr10Plus,
            supports10BitOutput = supports10BitCap || supportsHlg10 || supportsHdr10,
            videoOptions = if (videoOptions.isNotEmpty()) videoOptions else listOf(ResolutionFpsOption(1280, 720, "720p HD", listOf(30))),
            highSpeedFpsOptions = hsOptions,
            availableOutputFormats = outputFormatNames,
            maxJpegWidth = maxJpeg.width,
            maxJpegHeight = maxJpeg.height
        )
    }

    private fun inspectEncoders(): List<CodecCapability> {
        val list = mutableListOf<CodecCapability>()
        runCatching {
            val codecList = MediaCodecList(MediaCodecList.ALL_CODECS)
            for (info in codecList.codecInfos) {
                if (!info.isEncoder) continue
                for (mime in info.supportedTypes) {
                    if (mime != "video/avc" && mime != "video/hevc" && mime != "video/av01") continue
                    val caps = runCatching { info.getCapabilitiesForType(mime) }.getOrNull() ?: continue
                    val videoCaps = caps.videoCapabilities ?: continue
                    val isHw = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                        info.isHardwareAccelerated
                    } else {
                        !info.name.contains("OMX.google", ignoreCase = true) && !info.name.contains("c2.android", ignoreCase = true)
                    }
                    val main10 = if (mime == "video/hevc") {
                        caps.profileLevels.any {
                            it.profile == MediaCodecInfo.CodecProfileLevel.HEVCProfileMain10 ||
                                it.profile == MediaCodecInfo.CodecProfileLevel.HEVCProfileMain10HDR10
                        }
                    } else false
                    val maxMbps = (videoCaps.bitrateRange.upper / 1_000_000).coerceAtLeast(1)
                    list.add(CodecCapability(info.name, mime, isHw, main10, maxMbps))
                }
            }
        }
        return list.distinctBy { "${it.name}:${it.mimeType}" }.sortedByDescending { it.isHardwareAccelerated }.take(10)
    }

    private fun inspectAudioInputs(audioManager: AudioManager?): List<AudioInputDeviceInfo> {
        if (audioManager == null) return emptyList()
        return runCatching {
            audioManager.getDevices(AudioManager.GET_DEVICES_INPUTS).map { dev ->
                val typeLabel = when (dev.type) {
                    AudioDeviceInfo.TYPE_BUILTIN_MIC -> "Built-in Mic"
                    AudioDeviceInfo.TYPE_WIRED_HEADSET -> "Wired Headset"
                    AudioDeviceInfo.TYPE_USB_DEVICE -> "USB Audio"
                    AudioDeviceInfo.TYPE_BLUETOOTH_SCO -> "Bluetooth Mic"
                    AudioDeviceInfo.TYPE_TELEPHONY -> "Telephony"
                    else -> "Audio Input #${dev.type}"
                }
                AudioInputDeviceInfo(
                    id = dev.id,
                    name = dev.productName?.toString()?.takeIf { it.isNotBlank() } ?: typeLabel,
                    typeLabel = typeLabel
                )
            }
        }.getOrDefault(emptyList())
    }

    private fun check48kStereoAudio(): Boolean {
        return runCatching {
            val minBuf = AudioRecord.getMinBufferSize(
                48000,
                AudioFormat.CHANNEL_IN_STEREO,
                AudioFormat.ENCODING_PCM_16BIT
            )
            minBuf > 0
        }.getOrDefault(false)
    }

    private fun runIspBenchmark(): Float {
        // Lightweight FP32 linear-light matrix + tone curve micro-benchmark (128×128 pixels)
        val n = 128 * 128
        val r = FloatArray(n) { (it % 256) / 255f }
        val g = FloatArray(n) { ((it * 3) % 256) / 255f }
        val b = FloatArray(n) { ((it * 7) % 256) / 255f }
        val nanos = measureNanoTime {
            for (i in 0 until n) {
                val rl = r[i] * r[i]
                val gl = g[i] * g[i]
                val bl = b[i] * b[i]
                val y = 0.2126f * rl + 0.7152f * gl + 0.0722f * bl
                val tm = y / (1f + y)
                r[i] = tm * 1.05f
                g[i] = tm * 1.00f
                b[i] = tm * 0.96f
            }
        }
        return (nanos / 1_000_000f)
    }

    private fun buildFeatureMatrix(
        cameras: List<CameraLensCapability>,
        codecs: List<CodecCapability>,
        hasGyro: Boolean,
        hasAccel: Boolean,
        has48kStereo: Boolean,
        tier: ProcessingTier,
        hasRaw: Boolean
    ): List<FeatureCapability> {
        val back = cameras.firstOrNull { it.facing == "BACK" } ?: cameras.firstOrNull()
        val hasHevcMain10 = codecs.any { it.mimeType == "video/hevc" && it.supportsMain10 }
        val hasHlg10 = cameras.any { it.supportsHlg10 }
        val hasHdr10 = cameras.any { it.supportsHdr10 }
        val hasOis = cameras.any { it.supportsOis }
        val hasEis = cameras.any { it.supportsEis }
        val hasManual = cameras.any { it.supportsManualSensor }

        return listOf(
            FeatureCapability(
                "RAW1 Single-Frame DNG",
                if (hasRaw) SupportStatus.NATIVE else SupportStatus.UNSUPPORTED,
                if (hasRaw) "True RAW_SENSOR via DngCreator" else "HAL does not expose RAW_SENSOR"
            ),
            FeatureCapability(
                "RAW2 Computational Multi-Frame",
                if (hasRaw) SupportStatus.NATIVE else SupportStatus.SOFTWARE,
                if (hasRaw) "Linear-light aligned RAW stack (${tier.maxBurstFrames} max)" else "Linear-light YUV burst stack fallback"
            ),
            FeatureCapability(
                "R-LOG 1 Transfer Curve",
                if (hasHlg10 || hasRaw) SupportStatus.NATIVE else SupportStatus.SOFTWARE,
                if (hasHlg10) "10-bit container capable + RCSE log curve" else "8-bit sensor stream encoded w/ R-LOG1 curve"
            ),
            FeatureCapability(
                "R-LOG 2 Computational Log",
                if (hasRaw || hasHlg10) SupportStatus.LIMITED else SupportStatus.SOFTWARE,
                "Temporal-denoised log pipeline + calibrated .cube LUT"
            ),
            FeatureCapability(
                "HLG10 HDR Video",
                if (hasHlg10 && hasHevcMain10) SupportStatus.NATIVE else SupportStatus.UNSUPPORTED,
                if (hasHlg10) "DynamicRangeProfiles.HLG10 + HEVC Main10" else "HLG10 not exposed by Camera2 HAL"
            ),
            FeatureCapability(
                "HDR10 Video",
                if (hasHdr10 && hasHevcMain10) SupportStatus.NATIVE else SupportStatus.UNSUPPORTED,
                if (hasHdr10) "DynamicRangeProfiles.HDR10 exposed" else "HDR10 not exposed by Camera2 HAL"
            ),
            FeatureCapability(
                "Manual ISO / Shutter / Focus",
                if (hasManual) SupportStatus.NATIVE else SupportStatus.LIMITED,
                back?.let { "ISO ${it.isoMin}–${it.isoMax}, min focus ${it.minFocusDistanceDiopters}d" } ?: "No camera detected"
            ),
            FeatureCapability(
                "Hardware OIS",
                if (hasOis) SupportStatus.NATIVE else SupportStatus.UNSUPPORTED,
                if (hasOis) "Controlled via LENS_OPTICAL_STABILIZATION_MODE" else "No optical stabilizer exposed"
            ),
            FeatureCapability(
                "STEADY Gyro-EIS",
                if (hasGyro && hasAccel) SupportStatus.SOFTWARE else if (hasEis) SupportStatus.NATIVE else SupportStatus.LIMITED,
                if (hasGyro) "Gyro + accel motion vectors & crop window" else "Using Camera2 EIS where available"
            ),
            FeatureCapability(
                "48 kHz Stereo Audio",
                if (has48kStereo) SupportStatus.NATIVE else SupportStatus.LIMITED,
                if (has48kStereo) "AudioRecord stereo PCM & AAC high bitrate" else "Mono / fallback sample rate"
            ),
            FeatureCapability(
                "3D LUT GPU Preview",
                SupportStatus.NATIVE,
                "OpenGL ES 2D LUT atlas shader (0–100% blend)"
            ),
            FeatureCapability(
                "Ultra HDR Gain Map",
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) SupportStatus.NATIVE else SupportStatus.SOFTWARE,
                "SDR base + calibrated luminance gain map metadata"
            )
        )
    }

    fun buildLensOptions(report: DeviceHardwareReport): List<LensOption> {
        val options = mutableListOf<LensOption>()
        val backCameras = report.cameras.filter { it.facing == "BACK" }
        val primaryBack = backCameras.firstOrNull { it.isLogicalMultiCamera } ?: backCameras.firstOrNull()

        if (primaryBack != null) {
            val baseFocal = primaryBack.focalLengthsMm.firstOrNull() ?: 4.5f
            if (primaryBack.minZoomRatio < 0.8f) {
                options.add(
                    LensOption(
                        cameraId = primaryBack.cameraId,
                        label = "0.5×",
                        focalLengthMm = baseFocal * 0.5f,
                        equivalentFocalMm = 13,
                        aperture = primaryBack.apertures.firstOrNull() ?: 2.2f,
                        zoomFactor = primaryBack.minZoomRatio.coerceAtLeast(0.5f),
                        isFront = false
                    )
                )
            }
            options.add(
                LensOption(
                    cameraId = primaryBack.cameraId,
                    label = "1×",
                    focalLengthMm = baseFocal,
                    equivalentFocalMm = 24,
                    aperture = primaryBack.apertures.firstOrNull() ?: 1.8f,
                    zoomFactor = 1.0f,
                    isFront = false
                )
            )
            if (primaryBack.maxZoomRatio >= 2.0f) {
                options.add(
                    LensOption(
                        cameraId = primaryBack.cameraId,
                        label = "2×",
                        focalLengthMm = baseFocal * 2f,
                        equivalentFocalMm = 48,
                        aperture = primaryBack.apertures.firstOrNull() ?: 1.8f,
                        zoomFactor = 2.0f,
                        isFront = false
                    )
                )
            }
            if (primaryBack.maxZoomRatio >= 3.0f) {
                options.add(
                    LensOption(
                        cameraId = primaryBack.cameraId,
                        label = "3×",
                        focalLengthMm = baseFocal * 3f,
                        equivalentFocalMm = 72,
                        aperture = primaryBack.apertures.firstOrNull() ?: 2.4f,
                        zoomFactor = 3.0f,
                        isFront = false
                    )
                )
            }
            if (primaryBack.maxZoomRatio >= 5.0f) {
                options.add(
                    LensOption(
                        cameraId = primaryBack.cameraId,
                        label = "5×",
                        focalLengthMm = baseFocal * 5f,
                        equivalentFocalMm = 120,
                        aperture = primaryBack.apertures.firstOrNull() ?: 3.4f,
                        zoomFactor = 5.0f,
                        isFront = false
                    )
                )
            }
            // Add discrete back lenses if distinct IDs exist
            backCameras.filter { it.cameraId != primaryBack.cameraId }.forEachIndexed { idx, extra ->
                val f = extra.focalLengthsMm.firstOrNull() ?: baseFocal
                val factor = (f / baseFocal).coerceIn(0.5f, 10f)
                val rounded = ((factor * 10f).roundToInt() / 10f)
                if (options.none { kotlin.math.abs(it.zoomFactor - rounded) < 0.18f }) {
                    options.add(
                        LensOption(
                            cameraId = extra.cameraId,
                            label = "${rounded}×",
                            focalLengthMm = f,
                            equivalentFocalMm = (24 * factor).roundToInt(),
                            aperture = extra.apertures.firstOrNull() ?: 2.0f,
                            zoomFactor = 1.0f,
                            isFront = false
                        )
                    )
                }
            }
        }
        return options.sortedBy { it.zoomFactor }
    }

    fun toJson(report: DeviceHardwareReport): String {
        val root = JSONObject()
        root.put("app", "Ranzorr Camera")
        root.put("generatedAtIso", report.generatedAtIso)
        root.put("manufacturer", report.manufacturer)
        root.put("model", report.model)
        root.put("device", report.device)
        root.put("androidVersion", report.androidVersion)
        root.put("sdkInt", report.sdkInt)
        root.put("cpuCores", report.cpuCores)
        root.put("totalRamMb", report.totalRamMb)
        root.put("processingTier", report.processingTier.label)
        root.put("benchmarkScoreMs", report.benchmarkScoreMs.toDouble())
        root.put("hasGyroscope", report.hasGyroscope)
        root.put("hasAccelerometer", report.hasAccelerometer)
        root.put("openGlEsVersion", report.openGlEsVersion)
        root.put("supports48kHzStereoAudio", report.supports48kHzStereoAudio)

        val camArr = JSONArray()
        report.cameras.forEach { c ->
            camArr.put(JSONObject().apply {
                put("cameraId", c.cameraId)
                put("facing", c.facing)
                put("hardwareLevel", c.hardwareLevel)
                put("isLogicalMultiCamera", c.isLogicalMultiCamera)
                put("physicalCameraIds", JSONArray(c.physicalCameraIds))
                put("sensorResolution", "${c.sensorWidthPx}x${c.sensorHeightPx}")
                put("megapixels", c.megapixels.toDouble())
                put("activeArray", c.activeArrayRect)
                put("focalLengthsMm", JSONArray(c.focalLengthsMm))
                put("apertures", JSONArray(c.apertures))
                put("isoRange", "${c.isoMin}-${c.isoMax}")
                put("exposureRangeNs", "${c.exposureTimeMinNs}-${c.exposureTimeMaxNs}")
                put("minFocusDistanceDiopters", c.minFocusDistanceDiopters.toDouble())
                put("zoomRange", "${c.minZoomRatio}-${c.maxZoomRatio}")
                put("supportsRawSensor", c.supportsRawSensor)
                put("supportsRaw10", c.supportsRaw10)
                put("supportsRaw12", c.supportsRaw12)
                put("supportsOis", c.supportsOis)
                put("supportsEis", c.supportsEis)
                put("supportsPreviewStabilization", c.supportsPreviewStabilization)
                put("supportsHlg10", c.supportsHlg10)
                put("supportsHdr10", c.supportsHdr10)
                put("supports10BitOutput", c.supports10BitOutput)
                put("outputFormats", JSONArray(c.availableOutputFormats))
                put("highSpeedVideo", JSONArray(c.highSpeedFpsOptions))
            })
        }
        root.put("cameras", camArr)

        val codecArr = JSONArray()
        report.codecs.forEach {
            codecArr.put(JSONObject().apply {
                put("name", it.name)
                put("mimeType", it.mimeType)
                put("hardwareAccelerated", it.isHardwareAccelerated)
                put("hevcMain10", it.supportsMain10)
                put("maxBitrateMbps", it.maxBitrateMbps)
            })
        }
        root.put("encoders", codecArr)

        val featArr = JSONArray()
        report.featureMatrix.forEach {
            featArr.put(JSONObject().apply {
                put("feature", it.name)
                put("status", it.status.label)
                put("detail", it.detail)
            })
        }
        root.put("featureMatrix", featArr)
        return root.toString(2)
    }

    private fun formatName(format: Int): String = when (format) {
        ImageFormat.JPEG -> "JPEG"
        ImageFormat.RAW_SENSOR -> "RAW_SENSOR"
        ImageFormat.RAW10 -> "RAW10"
        ImageFormat.RAW12 -> "RAW12"
        ImageFormat.RAW_PRIVATE -> "RAW_PRIVATE"
        ImageFormat.YUV_420_888 -> "YUV_420_888"
        ImageFormat.PRIVATE -> "PRIVATE"
        ImageFormat.DEPTH16 -> "DEPTH16"
        ImageFormat.Y8 -> "Y8"
        ImageFormat.HEIC -> "HEIC"
        else -> "FMT_$format"
    }
}
