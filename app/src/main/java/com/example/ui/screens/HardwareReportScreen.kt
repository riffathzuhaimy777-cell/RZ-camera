package com.example.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.FileDownload
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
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
import com.example.core.model.CameraFormatters
import com.example.core.model.SupportStatus
import com.example.ui.theme.CinemaCrimson
import com.example.ui.theme.GraphiteElevated
import com.example.ui.theme.ObsidianBlack
import com.example.ui.theme.OpticalCyan
import com.example.ui.theme.OpticalWhite
import com.example.ui.theme.SignalEmerald
import com.example.ui.theme.SlateBorder
import com.example.ui.theme.TitaniumMuted
import com.example.ui.theme.TungstenAmber
import com.example.viewmodel.CameraUiState
import com.example.viewmodel.CameraViewModel

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HardwareReportScreen(
    state: CameraUiState,
    viewModel: CameraViewModel,
    onBack: () -> Unit
) {
    BackHandler { onBack() }
    val report = state.hardwareReport

    Scaffold(
        containerColor = ObsidianBlack,
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        stringResource(R.string.label_hw_report_title),
                        style = MaterialTheme.typography.titleMedium,
                        color = OpticalWhite
                    )
                },
                navigationIcon = {
                    IconButton(onClick = onBack, modifier = Modifier.testTag("hw_back_button")) {
                        Icon(Icons.AutoMirrored.Outlined.ArrowBack, contentDescription = stringResource(R.string.action_back), tint = OpticalWhite)
                    }
                },
                actions = {
                    IconButton(onClick = { viewModel.runHardwareAnalysis() }) {
                        Icon(Icons.Outlined.Refresh, contentDescription = "Rescan Hardware", tint = OpticalWhite)
                    }
                    IconButton(
                        onClick = { viewModel.exportHardwareReportJson() },
                        modifier = Modifier.testTag("export_hw_json_button")
                    ) {
                        Icon(Icons.Outlined.FileDownload, contentDescription = stringResource(R.string.action_export_json), tint = TungstenAmber)
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = ObsidianBlack)
            )
        }
    ) { innerPadding ->
        if (report == null) {
            Box(Modifier.fillMaxSize().padding(innerPadding), contentAlignment = Alignment.Center) {
                Text("Inspecting Camera2 HAL capabilities...", color = TitaniumMuted)
            }
            return@Scaffold
        }

        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .padding(horizontal = 16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            // Device Summary & Processing Tier
            item {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(GraphiteElevated, RoundedCornerShape(14.dp))
                        .border(0.8.dp, SlateBorder, RoundedCornerShape(14.dp))
                        .padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                        Text("${report.manufacturer} ${report.model}", style = MaterialTheme.typography.titleMedium, color = OpticalWhite)
                        StatusChip(report.processingTier.label, SupportStatus.NATIVE)
                    }
                    Text(report.processingTier.summary, style = MaterialTheme.typography.bodySmall, color = TungstenAmber)
                    Text(
                        "Android ${report.androidVersion} (API ${report.sdkInt}) · ${report.cpuCores} cores · ${report.totalRamMb} MB RAM · GLES ${report.openGlEsVersion}",
                        style = MaterialTheme.typography.labelSmall,
                        color = TitaniumMuted
                    )
                    Text(
                        "Gyro: ${if (report.hasGyroscope) "YES" else "NO"} · Accel: ${if (report.hasAccelerometer) "YES" else "NO"} · 48kHz Stereo: ${if (report.supports48kHzStereoAudio) "YES" else "NO"} · ISP Bench: ${String.format("%.1f", report.benchmarkScoreMs)} ms",
                        style = MaterialTheme.typography.labelSmall,
                        color = OpticalCyan
                    )
                }
            }

            // Feature Capability Matrix
            item { Text("FEATURE CAPABILITY MATRIX", style = MaterialTheme.typography.labelMedium, color = TungstenAmber) }
            items(report.featureMatrix) { feat ->
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(GraphiteElevated, RoundedCornerShape(10.dp))
                        .border(0.7.dp, SlateBorder, RoundedCornerShape(10.dp))
                        .padding(12.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(Modifier.weight(1f)) {
                        Text(feat.name, style = MaterialTheme.typography.bodyMedium, color = OpticalWhite)
                        Text(feat.detail, style = MaterialTheme.typography.bodySmall, color = TitaniumMuted)
                    }
                    Spacer(Modifier.padding(4.dp))
                    StatusChip(feat.status.label, feat.status)
                }
            }

            // Camera2 Logical & Physical Sensors
            item { Text("CAMERA2 SENSORS (${report.cameras.size})", style = MaterialTheme.typography.labelMedium, color = TungstenAmber) }
            items(report.cameras) { cam ->
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(GraphiteElevated, RoundedCornerShape(12.dp))
                        .border(0.7.dp, SlateBorder, RoundedCornerShape(12.dp))
                        .padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text("Camera ${cam.cameraId} (${cam.facing})", style = MaterialTheme.typography.titleMedium, color = OpticalWhite)
                        Text(cam.hardwareLevel, style = MaterialTheme.typography.labelSmall, color = OpticalCyan)
                    }
                    Text(
                        "${String.format("%.1f", cam.megapixels)} MP (${cam.sensorWidthPx}×${cam.sensorHeightPx}) · Active: ${cam.activeArrayRect}",
                        style = MaterialTheme.typography.labelSmall,
                        color = TitaniumMuted
                    )
                    Text(
                        "ISO ${cam.isoMin}–${cam.isoMax} · Shutter ${CameraFormatters.formatShutter(cam.exposureTimeMinNs)} to ${CameraFormatters.formatShutter(cam.exposureTimeMaxNs)} · Zoom ${String.format("%.1f", cam.minZoomRatio)}–${String.format("%.1f", cam.maxZoomRatio)}×",
                        style = MaterialTheme.typography.labelSmall,
                        color = OpticalWhite.copy(alpha = 0.85f)
                    )
                    Text(
                        "RAW: ${cam.supportsRawSensor} (10b:${cam.supportsRaw10}, 12b:${cam.supportsRaw12}) · OIS: ${cam.supportsOis} · EIS: ${cam.supportsEis} · HLG10: ${cam.supportsHlg10} · HDR10: ${cam.supportsHdr10}",
                        style = MaterialTheme.typography.labelSmall,
                        color = if (cam.supportsRawSensor || cam.supportsHlg10) SignalEmerald else TitaniumMuted
                    )
                    if (cam.physicalCameraIds.isNotEmpty()) {
                        Text("Physical IDs: ${cam.physicalCameraIds.joinToString(", ")}", style = MaterialTheme.typography.labelSmall, color = OpticalCyan)
                    }
                    Text("Formats: ${cam.availableOutputFormats.joinToString(", ")}", style = MaterialTheme.typography.labelSmall, color = TitaniumMuted)
                }
            }

            // Encoders
            item { Text("HARDWARE VIDEO ENCODERS (${report.codecs.size})", style = MaterialTheme.typography.labelMedium, color = TungstenAmber) }
            items(report.codecs) { c ->
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(GraphiteElevated, RoundedCornerShape(10.dp))
                        .padding(10.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(Modifier.weight(1f)) {
                        Text(c.name, style = MaterialTheme.typography.labelMedium, color = OpticalWhite)
                        Text("${c.mimeType} · Max ${c.maxBitrateMbps} Mbps · Main10: ${c.supportsMain10}", style = MaterialTheme.typography.labelSmall, color = TitaniumMuted)
                    }
                    StatusChip(if (c.isHardwareAccelerated) "HW" else "SW", if (c.isHardwareAccelerated) SupportStatus.NATIVE else SupportStatus.LIMITED)
                }
            }

            // QA Testing Matrix Summary
            item { Text("QUALITY ASSURANCE BASELINE", style = MaterialTheme.typography.labelMedium, color = TungstenAmber) }
            items(state.qualityChecks) { qc ->
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(GraphiteElevated, RoundedCornerShape(10.dp))
                        .padding(10.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column {
                        Text(qc.metric, style = MaterialTheme.typography.bodySmall, color = OpticalWhite)
                        Text("Target: ${qc.target}", style = MaterialTheme.typography.labelSmall, color = TitaniumMuted)
                    }
                    Text(qc.value, style = MaterialTheme.typography.labelMedium, color = OpticalCyan)
                }
            }

            item { Spacer(Modifier.height(24.dp)) }
        }
    }
}

@Composable
fun StatusChip(text: String, status: SupportStatus) {
    val color = when (status) {
        SupportStatus.NATIVE -> SignalEmerald
        SupportStatus.SOFTWARE -> OpticalCyan
        SupportStatus.LIMITED -> TungstenAmber
        SupportStatus.UNSUPPORTED -> CinemaCrimson
    }
    Box(
        modifier = Modifier
            .background(color.copy(alpha = 0.16f), RoundedCornerShape(6.dp))
            .border(0.7.dp, color.copy(alpha = 0.6f), RoundedCornerShape(6.dp))
            .padding(horizontal = 7.dp, vertical = 3.dp)
    ) {
        Text(text, style = MaterialTheme.typography.labelSmall, color = color)
    }
}
