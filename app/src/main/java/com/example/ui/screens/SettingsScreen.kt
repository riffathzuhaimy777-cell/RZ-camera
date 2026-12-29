package com.example.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.core.model.AiEnhancementLevel
import com.example.core.model.AntiBandingMode
import com.example.core.model.ColorProfile
import com.example.core.model.GridOverlay
import com.example.core.model.HdrStrength
import com.example.core.model.PeakingColor
import com.example.core.model.ScopeMode
import com.example.core.model.StabilizationLevel
import com.example.core.model.ZoomMode
import com.example.engine.rme.RanzorrMotionEngine
import com.example.ui.theme.GraphiteElevated
import com.example.ui.theme.ObsidianBlack
import com.example.ui.theme.OpticalCyan
import com.example.ui.theme.OpticalWhite
import com.example.ui.theme.SlateBorder
import com.example.ui.theme.TitaniumMuted
import com.example.ui.theme.TungstenAmber
import com.example.viewmodel.CameraUiState
import com.example.viewmodel.CameraViewModel

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(
    state: CameraUiState,
    viewModel: CameraViewModel,
    onBack: () -> Unit
) {
    BackHandler { onBack() }

    Scaffold(
        containerColor = ObsidianBlack,
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        stringResource(R.string.label_settings_title),
                        style = MaterialTheme.typography.titleMedium,
                        color = OpticalWhite
                    )
                },
                navigationIcon = {
                    IconButton(onClick = onBack, modifier = Modifier.testTag("settings_back_button")) {
                        Icon(Icons.AutoMirrored.Outlined.ArrowBack, contentDescription = stringResource(R.string.action_back), tint = OpticalWhite)
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = ObsidianBlack)
            )
        }
    ) { innerPadding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .padding(horizontal = 16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            item {
                SettingCard("RCSE Colour Science Profile", state.colorProfile.description) {
                    ColorProfile.entries.forEach { cp ->
                        ChipOption(cp.label, state.colorProfile == cp) { viewModel.selectColorProfile(cp) }
                    }
                }
            }
            item {
                SettingCard("RDRE HDR Strength", "Adaptive multi-frame highlight-first tone mapping") {
                    HdrStrength.entries.forEach { h ->
                        ChipOption(h.label, state.hdrStrength == h) { viewModel.selectHdrStrength(h) }
                    }
                }
            }
            item {
                val cropPct = RanzorrMotionEngine.recommendedCropWindowPercent(state.stabilizationLevel)
                SettingCard("STEADY Stabilisation (OIS + Gyro EIS)", "Active video crop window: $cropPct%") {
                    StabilizationLevel.entries.forEach { st ->
                        ChipOption(st.label, state.stabilizationLevel == st) { viewModel.selectStabilization(st) }
                    }
                }
            }
            item {
                SettingCard("AI Enhancement & Zoom", "On-device adaptive processing without fabricating detail") {
                    AiEnhancementLevel.entries.forEach { a ->
                        ChipOption(a.label, state.aiEnhancement == a) { viewModel.selectAiEnhancement(a) }
                    }
                    ZoomMode.entries.forEach { z ->
                        ChipOption(z.label, state.zoomMode == z) { viewModel.selectZoomMode(z) }
                    }
                }
            }
            item {
                SettingCard("Live Viewfinder Scopes", "Real-time histograms and waveform monitor") {
                    ScopeMode.entries.forEach { sm ->
                        ChipOption(sm.label, state.overlays.scopeMode == sm) {
                            viewModel.updateOverlays { it.copy(scopeMode = sm) }
                        }
                    }
                }
            }
            item {
                SettingCard("Grid & Cinema Safe Guides", "Composition overlays and aspect masks") {
                    GridOverlay.entries.forEach { g ->
                        ChipOption(g.label, state.overlays.gridOverlay == g) {
                            viewModel.updateOverlays { it.copy(gridOverlay = g) }
                        }
                    }
                }
            }
            item {
                SettingCard("Focus Peaking Colour", "Sobel edge highlight tint") {
                    PeakingColor.entries.forEach { pc ->
                        ChipOption(pc.label, state.overlays.peakingColor == pc) {
                            viewModel.updateOverlays { it.copy(peakingColor = pc, showFocusPeaking = true) }
                        }
                    }
                }
            }
            item {
                SettingCard("Anti-Flicker (50Hz / 60Hz)", "Prevents banding under AC artificial lights") {
                    AntiBandingMode.entries.forEach { ab ->
                        ChipOption(ab.label, state.manualSettings.antiBandingMode == ab) {
                            viewModel.updateManualSettings { it.copy(antiBandingMode = ab) }
                        }
                    }
                }
            }
            item {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(GraphiteElevated, RoundedCornerShape(14.dp))
                        .border(0.8.dp, SlateBorder, RoundedCornerShape(14.dp))
                        .padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    ToggleRow("Highlight Zebras (92% IRE)", state.overlays.showZebras) { on ->
                        viewModel.updateOverlays { it.copy(showZebras = on) }
                    }
                    ToggleRow("Shadow Clipping Warning", state.overlays.showShadowClipping) { on ->
                        viewModel.updateOverlays { it.copy(showShadowClipping = on) }
                    }
                    ToggleRow("False Colour Exposure Monitor", state.overlays.showFalseColor) { on ->
                        viewModel.updateOverlays { it.copy(showFalseColor = on) }
                    }
                    ToggleRow("Electronic Horizon Level", state.overlays.showLevelIndicator) { on ->
                        viewModel.updateOverlays { it.copy(showLevelIndicator = on) }
                    }
                    ToggleRow("Focus Peaking Overlay", state.overlays.showFocusPeaking) { on ->
                        viewModel.updateOverlays { it.copy(showFocusPeaking = on) }
                    }
                    ToggleRow("180° Shutter Guideline", state.manualSettings.shutterRule180Enabled) { on ->
                        viewModel.updateManualSettings { it.copy(shutterRule180Enabled = on) }
                    }
                    ToggleRow("Stereo Audio Meters (Pro Video)", state.overlays.showAudioMeters) { on ->
                        viewModel.updateOverlays { it.copy(showAudioMeters = on) }
                    }
                }
            }
            item { Spacer(Modifier.height(24.dp)) }
        }
    }
}

@Composable
private fun SettingCard(
    title: String,
    subtitle: String,
    chips: @Composable () -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(GraphiteElevated, RoundedCornerShape(14.dp))
            .border(0.8.dp, SlateBorder, RoundedCornerShape(14.dp))
            .padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Text(title, style = MaterialTheme.typography.titleSmall, color = OpticalWhite)
        Text(subtitle, style = MaterialTheme.typography.bodySmall, color = TitaniumMuted)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            chips()
        }
    }
}

@Composable
private fun ChipOption(label: String, selected: Boolean, onClick: () -> Unit) {
    FilterChip(
        selected = selected,
        onClick = onClick,
        label = { Text(label, style = MaterialTheme.typography.labelSmall) },
        colors = FilterChipDefaults.filterChipColors(
            selectedContainerColor = TungstenAmber,
            selectedLabelColor = ObsidianBlack
        )
    )
}

@Composable
private fun ToggleRow(label: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(label, style = MaterialTheme.typography.bodyMedium, color = OpticalWhite)
        Switch(
            checked = checked,
            onCheckedChange = onChange,
            colors = SwitchDefaults.colors(checkedTrackColor = OpticalCyan, checkedThumbColor = ObsidianBlack)
        )
    }
}
