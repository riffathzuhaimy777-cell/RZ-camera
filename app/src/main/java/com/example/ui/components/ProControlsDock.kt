package com.example.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.LockOpen
import androidx.compose.material.icons.outlined.Warning
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.example.core.model.AudioCodecOption
import com.example.core.model.CameraFormatters
import com.example.core.model.CameraLensCapability
import com.example.core.model.FocusModeSetting
import com.example.core.model.ManualCameraSettings
import com.example.core.model.NightVideoMode
import com.example.core.model.RLog2SubMode
import com.example.core.model.VideoCodecOption
import com.example.core.model.VideoRecordingConfig
import com.example.core.model.WhiteBalancePreset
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
import com.example.viewmodel.ProDialCategory
import kotlin.math.roundToInt

@Composable
fun ProControlsDock(
    activeCategory: ProDialCategory,
    settings: ManualCameraSettings,
    videoConfig: VideoRecordingConfig,
    capability: CameraLensCapability?,
    isVideoMode: Boolean,
    showFocusPeaking: Boolean,
    onSelectCategory: (ProDialCategory) -> Unit,
    onUpdateSettings: ((ManualCameraSettings) -> ManualCameraSettings) -> Unit,
    onUpdateVideoConfig: ((VideoRecordingConfig) -> VideoRecordingConfig) -> Unit,
    onTogglePeaking: () -> Unit,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .background(GlassPanel, RoundedCornerShape(topStart = 18.dp, topEnd = 18.dp))
            .border(0.8.dp, SlateBorder, RoundedCornerShape(topStart = 18.dp, topEnd = 18.dp))
            .padding(horizontal = 12.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        // Active control slider panel
        when (activeCategory) {
            ProDialCategory.SHUTTER -> ShutterControlPanel(settings, videoConfig, capability, isVideoMode, onUpdateSettings)
            ProDialCategory.ISO -> IsoControlPanel(settings, capability, onUpdateSettings)
            ProDialCategory.EV -> EvControlPanel(settings, onUpdateSettings)
            ProDialCategory.FOCUS -> FocusControlPanel(settings, capability, showFocusPeaking, onUpdateSettings, onTogglePeaking)
            ProDialCategory.WB -> WhiteBalanceControlPanel(settings, onUpdateSettings)
            ProDialCategory.VIDEO -> VideoSpecControlPanel(videoConfig, capability, onUpdateVideoConfig)
            ProDialCategory.NONE -> Unit
        }

        // Bottom selector chips row
        val categories = if (isVideoMode) {
            listOf(ProDialCategory.SHUTTER, ProDialCategory.ISO, ProDialCategory.EV, ProDialCategory.FOCUS, ProDialCategory.WB, ProDialCategory.VIDEO)
        } else {
            listOf(ProDialCategory.SHUTTER, ProDialCategory.ISO, ProDialCategory.EV, ProDialCategory.FOCUS, ProDialCategory.WB)
        }
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            categories.forEach { cat ->
                val selected = activeCategory == cat
                val readout = when (cat) {
                    ProDialCategory.SHUTTER -> if (settings.isManualExposure) CameraFormatters.formatShutter(settings.exposureTimeNs) else "AUTO"
                    ProDialCategory.ISO -> if (settings.isManualExposure) "${settings.iso}" else "AUTO"
                    ProDialCategory.EV -> CameraFormatters.formatEv(settings.evIndex / 3f)
                    ProDialCategory.FOCUS -> settings.focusMode.label
                    ProDialCategory.WB -> if (settings.isManualWhiteBalance) "${settings.kelvin}K" else "AWB"
                    ProDialCategory.VIDEO -> "${if (videoConfig.width >= 3840) "4K" else "1080p"}·${videoConfig.fps}"
                    ProDialCategory.NONE -> ""
                }
                Box(
                    modifier = Modifier
                        .heightIn(min = 48.dp)
                        .background(
                            if (selected) TungstenAmber.copy(alpha = 0.18f) else GraphiteElevated,
                            RoundedCornerShape(10.dp)
                        )
                        .border(
                            width = 1.dp,
                            color = if (selected) TungstenAmber else SlateBorder,
                            shape = RoundedCornerShape(10.dp)
                        )
                        .clickable { onSelectCategory(cat) }
                        .padding(horizontal = 12.dp, vertical = 6.dp)
                        .testTag("pro_dial_${cat.name.lowercase()}"),
                    contentAlignment = Alignment.Center
                ) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Text(cat.label, style = MaterialTheme.typography.labelSmall, color = if (selected) TungstenAmber else TitaniumMuted)
                        Text(readout, style = MaterialTheme.typography.labelMedium, color = OpticalWhite)
                    }
                }
            }
        }
    }
}

@Composable
private fun ShutterControlPanel(
    settings: ManualCameraSettings,
    videoConfig: VideoRecordingConfig,
    capability: CameraLensCapability?,
    isVideoMode: Boolean,
    onUpdateSettings: ((ManualCameraSettings) -> ManualCameraSettings) -> Unit
) {
    val minNs = capability?.exposureTimeMinNs ?: 125_000L
    val maxNs = capability?.exposureTimeMaxNs ?: 1_000_000_000L
    val shutters = CameraFormatters.supportedShutters(minNs, maxNs)
    val near180 = CameraFormatters.isNear180Shutter(settings.exposureTimeNs, videoConfig.fps)

    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = if (isVideoMode) {
                    "SHUTTER ${CameraFormatters.formatShutter(settings.exposureTimeNs)} (${CameraFormatters.formatShutterAngle(settings.exposureTimeNs, videoConfig.fps)})"
                } else {
                    "SHUTTER ${if (settings.isManualExposure) CameraFormatters.formatShutter(settings.exposureTimeNs) else "AUTO"}"
                },
                style = MaterialTheme.typography.labelMedium,
                color = TungstenAmber
            )
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                if (isVideoMode && settings.shutterRule180Enabled && !near180 && settings.isManualExposure) {
                    Icon(Icons.Outlined.Warning, contentDescription = "Off 180-degree shutter rule", tint = CinemaCrimson, modifier = Modifier.padding(2.dp))
                }
                Text("MAN", style = MaterialTheme.typography.labelSmall, color = TitaniumMuted)
                Switch(
                    checked = settings.isManualExposure,
                    onCheckedChange = { manual -> onUpdateSettings { it.copy(isManualExposure = manual) } },
                    colors = SwitchDefaults.colors(checkedTrackColor = TungstenAmber, checkedThumbColor = ObsidianBlack)
                )
            }
        }
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            if (isVideoMode) {
                val target180 = CameraFormatters.target180ShutterNs(videoConfig.fps)
                FilterChip(
                    selected = near180 && settings.isManualExposure,
                    onClick = { onUpdateSettings { it.copy(isManualExposure = true, exposureTimeNs = target180) } },
                    label = { Text("180°", style = MaterialTheme.typography.labelSmall) },
                    colors = FilterChipDefaults.filterChipColors(selectedContainerColor = OpticalCyan.copy(alpha = 0.25f), selectedLabelColor = OpticalCyan)
                )
            }
            shutters.forEach { ns ->
                val selected = settings.isManualExposure && settings.exposureTimeNs == ns
                FilterChip(
                    selected = selected,
                    onClick = { onUpdateSettings { it.copy(isManualExposure = true, exposureTimeNs = ns) } },
                    label = { Text(CameraFormatters.formatShutter(ns), style = MaterialTheme.typography.labelSmall) },
                    colors = FilterChipDefaults.filterChipColors(selectedContainerColor = TungstenAmber, selectedLabelColor = ObsidianBlack)
                )
            }
        }
    }
}

@Composable
private fun IsoControlPanel(
    settings: ManualCameraSettings,
    capability: CameraLensCapability?,
    onUpdateSettings: ((ManualCameraSettings) -> ManualCameraSettings) -> Unit
) {
    val isos = CameraFormatters.supportedIsos(capability?.isoMin ?: 50, capability?.isoMax ?: 3200)
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            Text("ISO ${if (settings.isManualExposure) settings.iso else "AUTO (${settings.autoIsoMin}-${settings.autoIsoMax})"}", style = MaterialTheme.typography.labelMedium, color = TungstenAmber)
            FilterChip(
                selected = !settings.isManualExposure,
                onClick = { onUpdateSettings { it.copy(isManualExposure = !it.isManualExposure) } },
                label = { Text("AUTO ISO", style = MaterialTheme.typography.labelSmall) },
                colors = FilterChipDefaults.filterChipColors(selectedContainerColor = TungstenAmber, selectedLabelColor = ObsidianBlack)
            )
        }
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            isos.forEach { iso ->
                val selected = settings.isManualExposure && settings.iso == iso
                FilterChip(
                    selected = selected,
                    onClick = { onUpdateSettings { it.copy(isManualExposure = true, iso = iso) } },
                    label = { Text("$iso", style = MaterialTheme.typography.labelSmall) },
                    colors = FilterChipDefaults.filterChipColors(selectedContainerColor = TungstenAmber, selectedLabelColor = ObsidianBlack)
                )
            }
        }
    }
}

@Composable
private fun EvControlPanel(
    settings: ManualCameraSettings,
    onUpdateSettings: ((ManualCameraSettings) -> ManualCameraSettings) -> Unit
) {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            Text("EXPOSURE ${CameraFormatters.formatEv(settings.evIndex / 3f)} EV", style = MaterialTheme.typography.labelMedium, color = TungstenAmber)
            Row(verticalAlignment = Alignment.CenterVertically) {
                FilterChip(
                    selected = settings.bracketingEnabled,
                    onClick = { onUpdateSettings { it.copy(bracketingEnabled = !it.bracketingEnabled) } },
                    label = { Text("AEB", style = MaterialTheme.typography.labelSmall) },
                    colors = FilterChipDefaults.filterChipColors(selectedContainerColor = OpticalCyan, selectedLabelColor = ObsidianBlack)
                )
                IconButton(onClick = { onUpdateSettings { it.copy(aeLocked = !it.aeLocked) } }) {
                    Icon(
                        if (settings.aeLocked) Icons.Outlined.Lock else Icons.Outlined.LockOpen,
                        contentDescription = "AE Lock",
                        tint = if (settings.aeLocked) TungstenAmber else OpticalWhite
                    )
                }
            }
        }
        Slider(
            value = settings.evIndex.toFloat(),
            onValueChange = { v -> onUpdateSettings { it.copy(isManualExposure = false, evIndex = v.roundToInt()) } },
            valueRange = -9f..9f,
            steps = 17,
            colors = SliderDefaults.colors(thumbColor = TungstenAmber, activeTrackColor = TungstenAmber)
        )
    }
}

@Composable
private fun FocusControlPanel(
    settings: ManualCameraSettings,
    capability: CameraLensCapability?,
    showFocusPeaking: Boolean,
    onUpdateSettings: ((ManualCameraSettings) -> ManualCameraSettings) -> Unit,
    onTogglePeaking: () -> Unit
) {
    val maxDiopters = (capability?.minFocusDistanceDiopters ?: 10f).coerceAtLeast(1f)
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            val distText = if (settings.manualFocusDistance < 0.05f) "∞" else "${String.format("%.2f", 1f / settings.manualFocusDistance)} m"
            Text("FOCUS ${settings.focusMode.label} · $distText", style = MaterialTheme.typography.labelMedium, color = TungstenAmber)
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                FocusModeSetting.entries.forEach { mode ->
                    FilterChip(
                        selected = settings.focusMode == mode,
                        onClick = { onUpdateSettings { it.copy(focusMode = mode) } },
                        label = { Text(mode.label, style = MaterialTheme.typography.labelSmall) },
                        colors = FilterChipDefaults.filterChipColors(selectedContainerColor = TungstenAmber, selectedLabelColor = ObsidianBlack)
                    )
                }
                FilterChip(
                    selected = showFocusPeaking,
                    onClick = onTogglePeaking,
                    label = { Text("PEAK", style = MaterialTheme.typography.labelSmall) },
                    colors = FilterChipDefaults.filterChipColors(selectedContainerColor = SignalEmerald, selectedLabelColor = ObsidianBlack)
                )
            }
        }
        if (settings.focusMode == FocusModeSetting.MANUAL) {
            Slider(
                value = settings.manualFocusDistance.coerceIn(0f, maxDiopters),
                onValueChange = { d -> onUpdateSettings { it.copy(manualFocusDistance = d) } },
                valueRange = 0f..maxDiopters,
                colors = SliderDefaults.colors(thumbColor = TungstenAmber, activeTrackColor = TungstenAmber)
            )
        }
    }
}

@Composable
private fun WhiteBalanceControlPanel(
    settings: ManualCameraSettings,
    onUpdateSettings: ((ManualCameraSettings) -> ManualCameraSettings) -> Unit
) {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            Text(
                "WB ${if (settings.isManualWhiteBalance) "${settings.kelvin}K  T:${settings.tint.roundToInt()}" else "AUTO"}",
                style = MaterialTheme.typography.labelMedium,
                color = TungstenAmber
            )
            Row(verticalAlignment = Alignment.CenterVertically) {
                FilterChip(
                    selected = !settings.isManualWhiteBalance,
                    onClick = { onUpdateSettings { it.copy(isManualWhiteBalance = !it.isManualWhiteBalance) } },
                    label = { Text("AWB", style = MaterialTheme.typography.labelSmall) },
                    colors = FilterChipDefaults.filterChipColors(selectedContainerColor = TungstenAmber, selectedLabelColor = ObsidianBlack)
                )
                IconButton(onClick = { onUpdateSettings { it.copy(awbLocked = !it.awbLocked) } }) {
                    Icon(
                        if (settings.awbLocked) Icons.Outlined.Lock else Icons.Outlined.LockOpen,
                        contentDescription = "AWB Lock",
                        tint = if (settings.awbLocked) TungstenAmber else OpticalWhite
                    )
                }
            }
        }
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            WhiteBalancePreset.entries.forEach { preset ->
                val selected = settings.isManualWhiteBalance && settings.kelvin == preset.kelvin
                FilterChip(
                    selected = selected,
                    onClick = { onUpdateSettings { it.copy(isManualWhiteBalance = true, kelvin = preset.kelvin, tint = preset.tint) } },
                    label = { Text("${preset.label} ${preset.kelvin}K", style = MaterialTheme.typography.labelSmall) },
                    colors = FilterChipDefaults.filterChipColors(selectedContainerColor = TungstenAmber, selectedLabelColor = ObsidianBlack)
                )
            }
        }
        if (settings.isManualWhiteBalance) {
            Slider(
                value = settings.kelvin.toFloat(),
                onValueChange = { k -> onUpdateSettings { it.copy(kelvin = k.roundToInt()) } },
                valueRange = 2500f..8500f,
                colors = SliderDefaults.colors(thumbColor = TungstenAmber, activeTrackColor = TungstenAmber)
            )
        }
    }
}

@Composable
private fun VideoSpecControlPanel(
    config: VideoRecordingConfig,
    capability: CameraLensCapability?,
    onUpdateVideoConfig: ((VideoRecordingConfig) -> VideoRecordingConfig) -> Unit
) {
    val resOptions = capability?.videoOptions.orEmpty()
    val estMbMin = CameraFormatters.formatStorageEstimateMbPerMin(
        config.bitrateMbps,
        config.audioCodec == AudioCodecOption.PCM_WAV
    )
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(
                "${if (config.width >= 3840) "4K UHD" else "${config.height}p"} · ${config.fps} FPS · ${config.codec.label}",
                style = MaterialTheme.typography.labelMedium,
                color = TungstenAmber
            )
            Text("~${String.format("%.0f", estMbMin)} MB/min", style = MaterialTheme.typography.labelSmall, color = OpticalCyan)
        }
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            resOptions.forEach { opt ->
                val sel = opt.width == config.width && opt.height == config.height
                FilterChip(
                    selected = sel,
                    onClick = {
                        val fps = if (opt.supportedFps.contains(config.fps)) config.fps else opt.supportedFps.first()
                        onUpdateVideoConfig { it.copy(width = opt.width, height = opt.height, fps = fps) }
                    },
                    label = { Text(opt.label, style = MaterialTheme.typography.labelSmall) },
                    colors = FilterChipDefaults.filterChipColors(selectedContainerColor = TungstenAmber, selectedLabelColor = ObsidianBlack)
                )
            }
            val currentFpsList = resOptions.firstOrNull { it.width == config.width }?.supportedFps ?: listOf(24, 30, 60)
            currentFpsList.forEach { fps ->
                FilterChip(
                    selected = config.fps == fps,
                    onClick = { onUpdateVideoConfig { it.copy(fps = fps) } },
                    label = { Text("${fps}fps", style = MaterialTheme.typography.labelSmall) },
                    colors = FilterChipDefaults.filterChipColors(selectedContainerColor = OpticalCyan, selectedLabelColor = ObsidianBlack)
                )
            }
        }
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            VideoCodecOption.entries.forEach { codec ->
                FilterChip(
                    selected = config.codec == codec,
                    onClick = { onUpdateVideoConfig { it.copy(codec = codec) } },
                    label = { Text(codec.label, style = MaterialTheme.typography.labelSmall) },
                    colors = FilterChipDefaults.filterChipColors(selectedContainerColor = TungstenAmber, selectedLabelColor = ObsidianBlack)
                )
            }
            listOf(25, 50, 80, 120).forEach { mbps ->
                FilterChip(
                    selected = config.bitrateMbps == mbps,
                    onClick = { onUpdateVideoConfig { it.copy(bitrateMbps = mbps) } },
                    label = { Text("${mbps}M", style = MaterialTheme.typography.labelSmall) },
                    colors = FilterChipDefaults.filterChipColors(selectedContainerColor = SignalEmerald, selectedLabelColor = ObsidianBlack)
                )
            }
            RLog2SubMode.entries.forEach { sm ->
                FilterChip(
                    selected = config.rLog2SubMode == sm,
                    onClick = { onUpdateVideoConfig { it.copy(rLog2SubMode = sm) } },
                    label = { Text("RL2:${sm.label}", style = MaterialTheme.typography.labelSmall) }
                )
            }
            NightVideoMode.entries.forEach { nm ->
                FilterChip(
                    selected = config.nightVideoMode == nm,
                    onClick = { onUpdateVideoConfig { it.copy(nightVideoMode = nm) } },
                    label = { Text("NV:${nm.label}", style = MaterialTheme.typography.labelSmall) }
                )
            }
        }
    }
}
