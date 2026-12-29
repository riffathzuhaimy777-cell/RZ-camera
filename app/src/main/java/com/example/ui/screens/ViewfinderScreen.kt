package com.example.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CameraAlt
import androidx.compose.material.icons.outlined.Cameraswitch
import androidx.compose.material.icons.outlined.ColorLens
import androidx.compose.material.icons.outlined.DeveloperBoard
import androidx.compose.material.icons.outlined.PhotoLibrary
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import com.example.R
import com.example.core.model.AperturePreset
import com.example.core.model.CameraFormatters
import com.example.core.model.CameraMode
import com.example.core.model.CaptureFormat
import com.example.core.model.StabilizationLevel
import com.example.engine.gl.RanzorrGLSurfaceView
import com.example.engine.rcse.Lut3D
import com.example.ui.components.AudioMeterBars
import com.example.ui.components.FocusReticle
import com.example.ui.components.GridAndSafeAreaOverlay
import com.example.ui.components.LiveScopeOverlay
import com.example.ui.components.ProControlsDock
import com.example.ui.theme.CinemaCrimson
import com.example.ui.theme.GlassPanel
import com.example.ui.theme.GraphiteElevated
import com.example.ui.theme.ObsidianBlack
import com.example.ui.theme.OpticalCyan
import com.example.ui.theme.OpticalWhite
import com.example.ui.theme.SignalEmerald
import com.example.ui.theme.SlateBorder
import com.example.ui.theme.TitaniumMuted
import com.example.ui.theme.TungstenAmber
import com.example.ui.theme.ViewfinderScrimBottom
import com.example.ui.theme.ViewfinderScrimTop
import com.example.viewmodel.AppScreen
import com.example.viewmodel.CameraUiState
import com.example.viewmodel.CameraViewModel
import kotlin.math.roundToInt

@Composable
fun ViewfinderScreen(
    state: CameraUiState,
    activeLut: Lut3D?,
    hasCameraPermission: Boolean,
    hasAudioPermission: Boolean,
    cameraError: String?,
    onRequestCameraPermission: () -> Unit,
    onRequestAudioPermission: () -> Unit,
    viewModel: CameraViewModel
) {
    var containerSize by remember { mutableStateOf(IntSize.Zero) }
    var glViewRef by remember { mutableStateOf<RanzorrGLSurfaceView?>(null) }

    // Push live shader uniform state whenever controls change
    LaunchedEffect(
        state.lutEnabled,
        state.lutIntensity,
        state.format,
        state.overlays,
        state.stabilizationLevel,
        state.preLutEvStops,
        state.preLutWarmth,
        activeLut
    ) {
        glViewRef?.setActiveLut(activeLut)
        glViewRef?.updateShaderState(viewModel.buildShaderState())
    }

    LaunchedEffect(containerSize, state.previewSize, state.isFrontCamera) {
        if (containerSize.width > 0 && containerSize.height > 0) {
            glViewRef?.setAspectTransform(
                containerSize.width,
                containerSize.height,
                state.previewSize.height, // portrait-swapped
                state.previewSize.width,
                state.isFrontCamera
            )
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(ObsidianBlack)
    ) {
        if (hasCameraPermission) {
            // Full-bleed OpenGL ES Viewfinder
            AndroidView(
                modifier = Modifier
                    .fillMaxSize()
                    .onSizeChanged { containerSize = it }
                    .pointerInput(Unit) {
                        detectTapGestures { offset ->
                            if (containerSize.width > 0 && containerSize.height > 0) {
                                viewModel.onTapToFocus(
                                    (offset.x / containerSize.width).coerceIn(0f, 1f),
                                    (offset.y / containerSize.height).coerceIn(0f, 1f)
                                )
                            }
                        }
                    },
                factory = { ctx ->
                    RanzorrGLSurfaceView(
                        context = ctx,
                        onSurfaceReady = { st ->
                            viewModel.onPreviewSurfaceReady(st, hasCameraPermission)
                        },
                        onScopeUpdated = { data ->
                            viewModel.updateScopeTelemetry(data)
                        }
                    ).also { view ->
                        view.renderer.attachView(view)
                        glViewRef = view
                    }
                }
            )
        } else {
            PermissionOnboardingView(
                onGrantCamera = onRequestCameraPermission,
                onOpenHardwareReport = { viewModel.navigateTo(AppScreen.HARDWARE_REPORT) }
            )
        }

        // Grid, Safe Area, EIS Crop Window & Electronic Level
        if (hasCameraPermission) {
            GridAndSafeAreaOverlay(
                grid = state.overlays.gridOverlay,
                stabilization = state.stabilizationLevel,
                isVideo = state.mode.isVideo,
                showLevel = state.overlays.showLevelIndicator,
                rollDegrees = state.telemetry.rollDegrees
            )
        }

        // Tap-to-Focus optical reticle
        AnimatedVisibility(
            visible = state.showFocusReticle && containerSize.width > 0,
            enter = fadeIn(),
            exit = fadeOut()
        ) {
            val pxX = (state.focusPointX * containerSize.width - 32f).roundToInt()
            val pxY = (state.focusPointY * containerSize.height - 32f).roundToInt()
            FocusReticle(
                modifier = Modifier.offset { IntOffset(pxX, pxY) }
            )
        }

        // Top ambient gradient scrim + Telemetry & Quick Actions Bar
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .align(Alignment.TopCenter)
                .background(Brush.verticalGradient(listOf(ViewfinderScrimTop, Color.Transparent)))
                .windowInsetsPadding(WindowInsets.statusBars)
                .padding(horizontal = 12.dp, vertical = 6.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                // Brand + Processing Tier pill
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        text = "RANZORR",
                        style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                        color = OpticalWhite
                    )
                    val tierLabel = state.hardwareReport?.processingTier?.label ?: "..."
                    Box(
                        modifier = Modifier
                            .background(TungstenAmber.copy(alpha = 0.16f), RoundedCornerShape(4.dp))
                            .border(0.7.dp, TungstenAmber.copy(alpha = 0.6f), RoundedCornerShape(4.dp))
                            .padding(horizontal = 6.dp, vertical = 2.dp)
                    ) {
                        Text(tierLabel, style = MaterialTheme.typography.labelSmall, color = TungstenAmber)
                    }
                    if (state.isRecording) {
                        RecordingTimerBadge(state.recordingElapsedSec)
                    }
                }

                // Quick tools icons
                Row(verticalAlignment = Alignment.CenterVertically) {
                    IconButton(
                        onClick = { viewModel.navigateTo(AppScreen.LUT_STUDIO) },
                        modifier = Modifier.testTag("open_lut_studio_button")
                    ) {
                        Icon(
                            Icons.Outlined.ColorLens,
                            contentDescription = stringResource(R.string.action_lut_studio),
                            tint = if (state.lutEnabled) TungstenAmber else OpticalWhite
                        )
                    }
                    IconButton(
                        onClick = { viewModel.navigateTo(AppScreen.HARDWARE_REPORT) },
                        modifier = Modifier.testTag("open_hardware_button")
                    ) {
                        Icon(
                            Icons.Outlined.DeveloperBoard,
                            contentDescription = stringResource(R.string.action_hardware),
                            tint = OpticalCyan
                        )
                    }
                    IconButton(
                        onClick = { viewModel.navigateTo(AppScreen.SETTINGS) },
                        modifier = Modifier.testTag("open_settings_button")
                    ) {
                        Icon(
                            Icons.Outlined.Tune,
                            contentDescription = stringResource(R.string.action_settings),
                            tint = OpticalWhite
                        )
                    }
                }
            }

            // Live format selector pills (context-aware photo/video formats)
            val formatOptions = if (state.mode.isVideo) {
                listOf(CaptureFormat.REC709, CaptureFormat.R_LOG_1, CaptureFormat.R_LOG_2, CaptureFormat.HLG, CaptureFormat.HDR10)
            } else {
                listOf(CaptureFormat.STANDARD, CaptureFormat.RAW1, CaptureFormat.RAW2, CaptureFormat.ULTRA_HDR)
            }
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                formatOptions.forEach { fmt ->
                    val selected = state.format == fmt
                    val cam = viewModel.currentCameraCapability()
                    val isNative = when (fmt) {
                        CaptureFormat.RAW1 -> cam?.supportsRawSensor == true
                        CaptureFormat.HLG -> cam?.supportsHlg10 == true
                        CaptureFormat.HDR10 -> cam?.supportsHdr10 == true
                        else -> true
                    }
                    Box(
                        modifier = Modifier
                            .heightIn(min = 32.dp)
                            .background(
                                if (selected) TungstenAmber else GlassPanel,
                                RoundedCornerShape(16.dp)
                            )
                            .border(
                                0.8.dp,
                                if (selected) TungstenAmber else SlateBorder,
                                RoundedCornerShape(16.dp)
                            )
                            .clickable { viewModel.selectFormat(fmt) }
                            .padding(horizontal = 10.dp, vertical = 5.dp)
                            .testTag("format_pill_${fmt.shortLabel.lowercase()}"),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = if (isNative) fmt.shortLabel else "${fmt.shortLabel}*",
                            style = MaterialTheme.typography.labelSmall,
                            color = if (selected) ObsidianBlack else OpticalWhite
                        )
                    }
                }

                // Live LUT status toggle chip
                Box(
                    modifier = Modifier
                        .heightIn(min = 32.dp)
                        .background(
                            if (state.lutEnabled) OpticalCyan.copy(alpha = 0.22f) else GlassPanel,
                            RoundedCornerShape(16.dp)
                        )
                        .border(0.8.dp, if (state.lutEnabled) OpticalCyan else SlateBorder, RoundedCornerShape(16.dp))
                        .clickable { viewModel.toggleLutEnabled(!state.lutEnabled) }
                        .padding(horizontal = 10.dp, vertical = 5.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = if (state.lutEnabled) "LUT ON" else "LUT OFF",
                        style = MaterialTheme.typography.labelSmall,
                        color = if (state.lutEnabled) OpticalCyan else TitaniumMuted
                    )
                }
            }

            // Telemetry readout + Live Scope + Audio Meter row
            if (hasCameraPermission) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.Top
                ) {
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        val liveIso = if (state.telemetry.currentIso > 0) "ISO ${state.telemetry.currentIso}" else "ISO --"
                        val liveSS = CameraFormatters.formatShutter(state.telemetry.currentExposureTimeNs)
                        val wbStr = if (state.manualSettings.isManualWhiteBalance) "${state.manualSettings.kelvin}K" else "AWB"
                        Box(
                            modifier = Modifier
                                .background(GlassPanel, RoundedCornerShape(6.dp))
                                .border(0.7.dp, SlateBorder, RoundedCornerShape(6.dp))
                                .padding(horizontal = 8.dp, vertical = 4.dp)
                        ) {
                            Text(
                                text = "$liveIso · $liveSS · $wbStr · ${state.colorProfile.label.uppercase()}",
                                style = MaterialTheme.typography.labelSmall,
                                color = OpticalWhite
                            )
                        }
                        if (state.mode.isVideo && state.overlays.showAudioMeters) {
                            if (hasAudioPermission) {
                                AudioMeterBars(state.telemetry.audioLeftDb, state.telemetry.audioRightDb)
                            } else {
                                Text(
                                    text = "Tap to enable Audio Meter",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = TungstenAmber,
                                    modifier = Modifier
                                        .background(GlassPanel, RoundedCornerShape(6.dp))
                                        .clickable { onRequestAudioPermission() }
                                        .padding(horizontal = 8.dp, vertical = 4.dp)
                                )
                            }
                        }
                    }
                    LiveScopeOverlay(
                        scopeMode = state.overlays.scopeMode,
                        telemetry = state.telemetry
                    )
                }
            }

            // Error or status banner
            val bannerText = state.statusBanner ?: cameraError
            AnimatedVisibility(visible = bannerText != null) {
                bannerText?.let { msg ->
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(GlassPanel, RoundedCornerShape(8.dp))
                            .border(0.8.dp, TungstenAmber.copy(alpha = 0.7f), RoundedCornerShape(8.dp))
                            .padding(horizontal = 12.dp, vertical = 6.dp)
                    ) {
                        Text(msg, style = MaterialTheme.typography.labelMedium, color = OpticalWhite)
                    }
                }
            }
        }

        // Bottom Controls Stack: Portrait Aperture / Lens Selector / Pro Dock / Mode Strip / Shutter
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .align(Alignment.BottomCenter)
                .background(Brush.verticalGradient(listOf(Color.Transparent, ViewfinderScrimBottom, ObsidianBlack)))
                .windowInsetsPadding(WindowInsets.navigationBars)
                .padding(bottom = 12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            // Portrait simulated aperture selector
            if (state.mode == CameraMode.PORTRAIT) {
                Row(
                    modifier = Modifier
                        .horizontalScroll(rememberScrollState())
                        .padding(horizontal = 16.dp),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    AperturePreset.entries.forEach { ap ->
                        val sel = state.portraitAperture == ap
                        Box(
                            modifier = Modifier
                                .heightIn(min = 36.dp)
                                .background(if (sel) TungstenAmber else GlassPanel, RoundedCornerShape(18.dp))
                                .border(0.8.dp, if (sel) TungstenAmber else SlateBorder, RoundedCornerShape(18.dp))
                                .clickable { viewModel.selectPortraitAperture(ap) }
                                .padding(horizontal = 12.dp, vertical = 6.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(ap.label, style = MaterialTheme.typography.labelMedium, color = if (sel) ObsidianBlack else OpticalWhite)
                        }
                    }
                }
            }

            // Lens selector pills (built dynamically from real Camera2 physical/zoom capabilities)
            if (state.lensOptions.isNotEmpty() && !state.mode.isPro) {
                Row(
                    modifier = Modifier
                        .background(GlassPanel, RoundedCornerShape(22.dp))
                        .border(0.8.dp, SlateBorder, RoundedCornerShape(22.dp))
                        .padding(horizontal = 4.dp, vertical = 2.dp),
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    state.lensOptions.forEach { lens ->
                        val sel = !state.isFrontCamera &&
                            state.activeCameraId == lens.cameraId &&
                            kotlin.math.abs(state.manualSettings.zoomRatio - lens.zoomFactor) < 0.15f
                        Box(
                            modifier = Modifier
                                .size(48.dp)
                                .clip(CircleShape)
                                .background(if (sel) TungstenAmber else Color.Transparent)
                                .clickable { viewModel.selectLens(lens) },
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = lens.label,
                                style = MaterialTheme.typography.labelMedium,
                                color = if (sel) ObsidianBlack else OpticalWhite
                            )
                        }
                    }
                }
            }

            // Pro Controls Dock in Pro Photo / Pro Video modes
            if (state.mode.isPro) {
                ProControlsDock(
                    activeCategory = state.activeProDial,
                    settings = state.manualSettings,
                    videoConfig = state.videoConfig,
                    capability = viewModel.currentCameraCapability(),
                    isVideoMode = state.mode.isVideo,
                    showFocusPeaking = state.overlays.showFocusPeaking,
                    onSelectCategory = viewModel::toggleProDial,
                    onUpdateSettings = viewModel::updateManualSettings,
                    onUpdateVideoConfig = viewModel::updateVideoConfig,
                    onTogglePeaking = {
                        viewModel.updateOverlays { it.copy(showFocusPeaking = !it.showFocusPeaking) }
                    }
                )
            }

            // Main Camera Mode Strip
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState())
                    .padding(horizontal = 16.dp),
                horizontalArrangement = Arrangement.spacedBy(16.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                CameraMode.entries.forEach { m ->
                    val sel = state.mode == m
                    Text(
                        text = m.label,
                        style = MaterialTheme.typography.titleSmall.copy(
                            fontWeight = if (sel) FontWeight.Bold else FontWeight.Medium
                        ),
                        color = if (sel) TungstenAmber else TitaniumMuted,
                        modifier = Modifier
                            .clickable(enabled = !state.isRecording) { viewModel.selectMode(m) }
                            .padding(vertical = 8.dp, horizontal = 4.dp)
                            .testTag("mode_${m.name.lowercase()}")
                    )
                }
            }

            // Primary Shutter / Record / Gallery / Switch Row
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 28.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                // Gallery button
                Box(
                    modifier = Modifier
                        .size(54.dp)
                        .clip(RoundedCornerShape(14.dp))
                        .background(GraphiteElevated)
                        .border(1.dp, SlateBorder, RoundedCornerShape(14.dp))
                        .clickable { viewModel.navigateTo(AppScreen.GALLERY) }
                        .testTag("gallery_button"),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        Icons.Outlined.PhotoLibrary,
                        contentDescription = stringResource(R.string.action_gallery),
                        tint = OpticalWhite
                    )
                }

                // Shutter / Record Trigger
                val isVideo = state.mode.isVideo
                Box(
                    modifier = Modifier
                        .size(78.dp)
                        .clip(CircleShape)
                        .border(
                            width = 3.5.dp,
                            color = if (isVideo) CinemaCrimson else OpticalWhite,
                            shape = CircleShape
                        )
                        .padding(6.dp)
                        .clickable(enabled = !state.isCapturing && hasCameraPermission) {
                            viewModel.triggerShutter(hasAudioPermission)
                        }
                        .testTag("shutter_button"),
                    contentAlignment = Alignment.Center
                ) {
                    if (state.isCapturing) {
                        CircularProgressIndicator(color = TungstenAmber, strokeWidth = 3.dp, modifier = Modifier.size(34.dp))
                    } else if (state.isRecording) {
                        Box(
                            modifier = Modifier
                                .size(28.dp)
                                .background(CinemaCrimson, RoundedCornerShape(6.dp))
                        )
                    } else {
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .background(if (isVideo) CinemaCrimson else OpticalWhite, CircleShape)
                        )
                    }
                }

                // Camera Switch button
                Box(
                    modifier = Modifier
                        .size(54.dp)
                        .clip(CircleShape)
                        .background(GraphiteElevated)
                        .border(1.dp, SlateBorder, CircleShape)
                        .clickable(enabled = !state.isRecording) { viewModel.switchFrontBack() }
                        .testTag("switch_camera_button"),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        Icons.Outlined.Cameraswitch,
                        contentDescription = stringResource(R.string.action_switch_camera),
                        tint = OpticalWhite
                    )
                }
            }
        }
    }
}

@Composable
private fun RecordingTimerBadge(seconds: Long) {
    val mins = seconds / 60
    val secs = seconds % 60
    Row(
        modifier = Modifier
            .background(CinemaCrimson.copy(alpha = 0.9f), RoundedCornerShape(10.dp))
            .padding(horizontal = 8.dp, vertical = 3.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(5.dp)
    ) {
        Box(modifier = Modifier.size(6.dp).background(OpticalWhite, CircleShape))
        Text(
            text = String.format("%02d:%02d", mins, secs),
            style = MaterialTheme.typography.labelSmall,
            color = OpticalWhite
        )
    }
}

@Composable
private fun PermissionOnboardingView(
    onGrantCamera: () -> Unit,
    onOpenHardwareReport: () -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(32.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Box(
            modifier = Modifier
                .size(84.dp)
                .background(TungstenAmber.copy(alpha = 0.14f), CircleShape)
                .border(1.5.dp, TungstenAmber, CircleShape),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                Icons.Outlined.CameraAlt,
                contentDescription = null,
                tint = TungstenAmber,
                modifier = Modifier.size(38.dp)
            )
        }
        Spacer(Modifier.height(24.dp))
        Text(
            text = stringResource(R.string.permission_camera_title),
            style = MaterialTheme.typography.headlineMedium,
            color = OpticalWhite,
            textAlign = TextAlign.Center
        )
        Spacer(Modifier.height(10.dp))
        Text(
            text = stringResource(R.string.permission_camera_body),
            style = MaterialTheme.typography.bodyMedium,
            color = TitaniumMuted,
            textAlign = TextAlign.Center
        )
        Spacer(Modifier.height(28.dp))
        Button(
            onClick = onGrantCamera,
            colors = ButtonDefaults.buttonColors(containerColor = TungstenAmber, contentColor = ObsidianBlack),
            modifier = Modifier.fillMaxWidth().height(52.dp).testTag("grant_camera_button")
        ) {
            Text(stringResource(R.string.action_grant_camera), style = MaterialTheme.typography.titleMedium)
        }
        Spacer(Modifier.height(12.dp))
        OutlinedButton(
            onClick = onOpenHardwareReport,
            modifier = Modifier.fillMaxWidth().height(48.dp)
        ) {
            Text(stringResource(R.string.action_open_hw_report), color = OpticalCyan)
        }
    }
}
