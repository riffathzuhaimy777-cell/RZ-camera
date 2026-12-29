package com.example.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.PhotoLibrary
import androidx.compose.material.icons.outlined.Videocam
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import com.example.R
import com.example.core.model.AperturePreset
import com.example.core.model.CameraFormatters
import com.example.core.model.CaptureSummary
import com.example.ui.theme.CinemaCrimson
import com.example.ui.theme.GraphiteElevated
import com.example.ui.theme.ObsidianBlack
import com.example.ui.theme.OpticalCyan
import com.example.ui.theme.OpticalWhite
import com.example.ui.theme.SlateBorder
import com.example.ui.theme.TitaniumMuted
import com.example.ui.theme.TungstenAmber
import com.example.viewmodel.CameraViewModel

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun GalleryScreen(
    captures: List<CaptureSummary>,
    activeLutId: String,
    lutIntensity: Float,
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
                        stringResource(R.string.label_gallery_title),
                        style = MaterialTheme.typography.titleMedium,
                        color = OpticalWhite
                    )
                },
                navigationIcon = {
                    IconButton(onClick = onBack, modifier = Modifier.testTag("gallery_back_button")) {
                        Icon(Icons.AutoMirrored.Outlined.ArrowBack, contentDescription = stringResource(R.string.action_back), tint = OpticalWhite)
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = ObsidianBlack)
            )
        }
    ) { innerPadding ->
        if (captures.isEmpty()) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding)
                    .padding(32.dp),
                verticalArrangement = Arrangement.Center,
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Icon(Icons.Outlined.PhotoLibrary, contentDescription = null, tint = TitaniumMuted, modifier = Modifier.size(48.dp))
                Spacer(Modifier.height(12.dp))
                Text("No captures yet", style = MaterialTheme.typography.titleMedium, color = OpticalWhite)
                Text(
                    "Photos, DNG RAW1 files, and videos recorded with Ranzorr Camera appear here with full ISP metadata.",
                    style = MaterialTheme.typography.bodySmall,
                    color = TitaniumMuted
                )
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
            items(captures, key = { it.id }) { item ->
                CaptureMetadataCard(
                    capture = item,
                    onExportGraded = {
                        val lutId = if (activeLutId == "none") "filmic" else activeLutId
                        viewModel.exportGradedCopy(item, lutId, lutIntensity)
                    },
                    onAdjustAperture = { ap -> viewModel.adjustPortraitAperturePostCapture(item, ap) },
                    onDelete = { viewModel.deleteCapture(item) }
                )
            }
            item { Spacer(Modifier.height(24.dp)) }
        }
    }
}

@Composable
private fun CaptureMetadataCard(
    capture: CaptureSummary,
    onExportGraded: () -> Unit,
    onAdjustAperture: (AperturePreset) -> Unit,
    onDelete: () -> Unit
) {
    var showApertureBar by remember { mutableStateOf(false) }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(GraphiteElevated, RoundedCornerShape(14.dp))
            .border(0.8.dp, SlateBorder, RoundedCornerShape(14.dp))
            .padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(
                modifier = Modifier
                    .size(72.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(ObsidianBlack),
                contentAlignment = Alignment.Center
            ) {
                if (capture.isVideo) {
                    Icon(Icons.Outlined.Videocam, contentDescription = "Video", tint = TungstenAmber)
                } else {
                    AsyncImage(
                        model = capture.uriString,
                        contentDescription = capture.displayName,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize()
                    )
                }
            }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Text(capture.displayName, style = MaterialTheme.typography.titleSmall, color = OpticalWhite)
                Text("${capture.mode} · ${capture.format} · ${capture.colorProfile}", style = MaterialTheme.typography.labelSmall, color = TungstenAmber)
                Text(
                    "${capture.width}×${capture.height} · ISO ${capture.iso} · ${CameraFormatters.formatShutter(capture.shutterNs)} · ${capture.kelvin}K",
                    style = MaterialTheme.typography.labelSmall,
                    color = OpticalCyan
                )
                if (capture.notes.isNotBlank()) {
                    Text(capture.notes, style = MaterialTheme.typography.labelSmall, color = TitaniumMuted)
                }
            }
        }

        if (showApertureBar && capture.portraitApertureF > 0f && !capture.isVideo) {
            Row(
                modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                AperturePreset.entries.forEach { ap ->
                    FilterChip(
                        selected = ap.fNumber == capture.portraitApertureF,
                        onClick = { onAdjustAperture(ap) },
                        label = { Text(ap.label, style = MaterialTheme.typography.labelSmall) }
                    )
                }
            }
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                TextButton(onClick = onExportGraded) {
                    Text(if (capture.isVideo) "Export .cube" else "Export LUT Copy", style = MaterialTheme.typography.labelMedium, color = OpticalCyan)
                }
                if (capture.portraitApertureF > 0f && !capture.isVideo) {
                    TextButton(onClick = { showApertureBar = !showApertureBar }) {
                        Text("Refocus", style = MaterialTheme.typography.labelMedium, color = TungstenAmber)
                    }
                }
            }
            IconButton(onClick = onDelete) {
                Icon(Icons.Outlined.DeleteOutline, contentDescription = "Remove record", tint = CinemaCrimson)
            }
        }
    }
}
