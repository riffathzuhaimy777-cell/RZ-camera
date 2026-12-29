package com.example.ui.screens

import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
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
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.FileDownload
import androidx.compose.material.icons.outlined.FileUpload
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.core.model.LutMetadata
import com.example.engine.rcse.LutEngine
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
fun LutStudioScreen(
    state: CameraUiState,
    viewModel: CameraViewModel,
    onBack: () -> Unit
) {
    BackHandler { onBack() }

    val cubePicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            viewModel.importCubeLut(uri)
        }
    }

    Scaffold(
        containerColor = ObsidianBlack,
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        stringResource(R.string.label_lut_studio_title),
                        style = MaterialTheme.typography.titleMedium,
                        color = OpticalWhite
                    )
                },
                navigationIcon = {
                    IconButton(onClick = onBack, modifier = Modifier.testTag("lut_back_button")) {
                        Icon(Icons.AutoMirrored.Outlined.ArrowBack, contentDescription = stringResource(R.string.action_back), tint = OpticalWhite)
                    }
                },
                actions = {
                    IconButton(
                        onClick = { cubePicker.launch(arrayOf("*/*")) },
                        modifier = Modifier.testTag("import_cube_button")
                    ) {
                        Icon(Icons.Outlined.FileUpload, contentDescription = stringResource(R.string.action_import_cube), tint = TungstenAmber)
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
            // Live LUT blend & pre-LUT exposure/WB correction card
            item {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(GraphiteElevated, RoundedCornerShape(14.dp))
                        .border(0.8.dp, SlateBorder, RoundedCornerShape(14.dp))
                        .padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column {
                            Text("ACTIVE FORMAT: ${state.format.label.uppercase()}", style = MaterialTheme.typography.labelMedium, color = OpticalCyan)
                            Text("LUT Preview (Non-Destructive)", style = MaterialTheme.typography.bodySmall, color = TitaniumMuted)
                        }
                        Switch(
                            checked = state.lutEnabled,
                            onCheckedChange = viewModel::toggleLutEnabled,
                            colors = SwitchDefaults.colors(checkedTrackColor = TungstenAmber, checkedThumbColor = ObsidianBlack)
                        )
                    }

                    Text("LUT Intensity: ${(state.lutIntensity * 100).toInt()}%", style = MaterialTheme.typography.labelMedium, color = OpticalWhite)
                    Slider(
                        value = state.lutIntensity,
                        onValueChange = viewModel::setLutIntensity,
                        valueRange = 0f..1f,
                        colors = SliderDefaults.colors(thumbColor = TungstenAmber, activeTrackColor = TungstenAmber)
                    )

                    Text("Pre-LUT Exposure Trim: ${String.format("%+.1f", state.preLutEvStops)} EV", style = MaterialTheme.typography.labelMedium, color = OpticalWhite)
                    Slider(
                        value = state.preLutEvStops,
                        onValueChange = { viewModel.setPreLutTrim(it, state.preLutWarmth) },
                        valueRange = -2f..2f,
                        colors = SliderDefaults.colors(thumbColor = OpticalCyan, activeTrackColor = OpticalCyan)
                    )

                    Text("Pre-LUT White Balance Trim: ${String.format("%+.2f", state.preLutWarmth)}", style = MaterialTheme.typography.labelMedium, color = OpticalWhite)
                    Slider(
                        value = state.preLutWarmth,
                        onValueChange = { viewModel.setPreLutTrim(state.preLutEvStops, it) },
                        valueRange = -1f..1f,
                        colors = SliderDefaults.colors(thumbColor = OpticalCyan, activeTrackColor = OpticalCyan)
                    )

                    state.customLutError?.let { err ->
                        Text("Import error: $err", style = MaterialTheme.typography.bodySmall, color = CinemaCrimson)
                    }
                }
            }

            item {
                Text(
                    "R-LOG & 3D LUT LIBRARY (${state.allLutMetadata.size})",
                    style = MaterialTheme.typography.labelMedium,
                    color = TungstenAmber
                )
            }

            items(state.allLutMetadata, key = { it.id }) { meta ->
                val isSelected = state.activeLutId == meta.id && state.lutEnabled
                val (compat, reason) = LutEngine.isCompatible(meta, state.format)
                LutCard(
                    meta = meta,
                    isSelected = isSelected,
                    isCompatible = compat,
                    compatReason = reason,
                    onSelect = { viewModel.selectLut(meta.id) },
                    onExport = { viewModel.exportCubeLut(meta.id) }
                )
            }

            item { Spacer(Modifier.height(24.dp)) }
        }
    }
}

@Composable
private fun LutCard(
    meta: LutMetadata,
    isSelected: Boolean,
    isCompatible: Boolean,
    compatReason: String,
    onSelect: () -> Unit,
    onExport: () -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(
                if (isSelected) TungstenAmber.copy(alpha = 0.14f) else GraphiteElevated,
                RoundedCornerShape(12.dp)
            )
            .border(
                width = if (isSelected) 1.4.dp else 0.8.dp,
                color = if (isSelected) TungstenAmber else SlateBorder,
                shape = RoundedCornerShape(12.dp)
            )
            .clickable { onSelect() }
            .padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(meta.name, style = MaterialTheme.typography.titleMedium, color = OpticalWhite)
                if (isSelected) {
                    Icon(Icons.Outlined.CheckCircle, contentDescription = "Active", tint = TungstenAmber)
                }
            }
            Box(
                modifier = Modifier
                    .background(
                        if (meta.isTechnical) OpticalCyan.copy(alpha = 0.2f) else TungstenAmber.copy(alpha = 0.16f),
                        RoundedCornerShape(6.dp)
                    )
                    .padding(horizontal = 6.dp, vertical = 2.dp)
            ) {
                Text(
                    meta.category.uppercase(),
                    style = MaterialTheme.typography.labelSmall,
                    color = if (meta.isTechnical) OpticalCyan else TungstenAmber
                )
            }
        }
        Text(meta.description, style = MaterialTheme.typography.bodySmall, color = TitaniumMuted)
        Text(
            "${meta.inputColorSpace} (${meta.inputTransfer}) → ${meta.outputColorSpace} (${meta.outputTransfer})",
            style = MaterialTheme.typography.labelSmall,
            color = OpticalWhite.copy(alpha = 0.85f)
        )
        Text("Exposure: ${meta.recommendedEvRange} · ${meta.cubeSize}³", style = MaterialTheme.typography.labelSmall, color = TitaniumMuted)

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                compatReason,
                style = MaterialTheme.typography.labelSmall,
                color = if (isCompatible) SignalEmerald else CinemaCrimson,
                modifier = Modifier.weight(1f)
            )
            TextButton(onClick = onExport) {
                Icon(Icons.Outlined.FileDownload, contentDescription = null, tint = OpticalCyan)
                Spacer(Modifier.padding(2.dp))
                Text(".cube", style = MaterialTheme.typography.labelMedium, color = OpticalCyan)
            }
        }
    }
}
