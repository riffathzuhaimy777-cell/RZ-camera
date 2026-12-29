package com.example

import android.Manifest
import android.content.pm.PackageManager
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.viewmodel.compose.viewModel
import com.example.ui.screens.GalleryScreen
import com.example.ui.screens.HardwareReportScreen
import com.example.ui.screens.LutStudioScreen
import com.example.ui.screens.SettingsScreen
import com.example.ui.screens.ViewfinderScreen
import com.example.ui.theme.RanzorrCameraTheme
import com.example.viewmodel.AppScreen
import com.example.viewmodel.CameraViewModel

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            RanzorrCameraTheme {
                val vm: CameraViewModel = viewModel()
                val context = LocalContext.current
                val lifecycleOwner = LocalLifecycleOwner.current

                val state by vm.uiState.collectAsStateWithLifecycle()
                val activeLut by vm.activeLut.collectAsStateWithLifecycle()
                val captures by vm.captures.collectAsStateWithLifecycle()
                val cameraError by vm.cameraEngine.errorMessage.collectAsStateWithLifecycle()

                var hasCameraPermission by remember {
                    mutableStateOf(
                        ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) ==
                            PackageManager.PERMISSION_GRANTED
                    )
                }
                var hasAudioPermission by remember {
                    mutableStateOf(
                        ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) ==
                            PackageManager.PERMISSION_GRANTED
                    )
                }

                val cameraPermissionLauncher = rememberLauncherForActivityResult(
                    ActivityResultContracts.RequestPermission()
                ) { granted ->
                    hasCameraPermission = granted
                    if (granted) {
                        vm.runHardwareAnalysis()
                        vm.openActiveCamera()
                    }
                }

                val audioPermissionLauncher = rememberLauncherForActivityResult(
                    ActivityResultContracts.RequestPermission()
                ) { granted ->
                    hasAudioPermission = granted
                }

                // Manage real hardware motion sensors & audio level monitoring lifecycle
                DisposableEffect(lifecycleOwner, hasAudioPermission, state.mode) {
                    val observer = LifecycleEventObserver { _, event ->
                        when (event) {
                            Lifecycle.Event.ON_RESUME -> {
                                vm.motionEngine.start()
                                if (hasAudioPermission && state.mode.isVideo) {
                                    vm.audioMonitor.start(lifecycleOwner.lifecycleScope, true)
                                }
                            }
                            Lifecycle.Event.ON_PAUSE -> {
                                vm.motionEngine.stop()
                                vm.audioMonitor.stop()
                            }
                            else -> Unit
                        }
                    }
                    lifecycleOwner.lifecycle.addObserver(observer)
                    onDispose {
                        lifecycleOwner.lifecycle.removeObserver(observer)
                        vm.motionEngine.stop()
                        vm.audioMonitor.stop()
                    }
                }

                LaunchedEffect(hasAudioPermission, state.mode.isVideo) {
                    if (hasAudioPermission && state.mode.isVideo) {
                        vm.audioMonitor.start(lifecycleOwner.lifecycleScope, true)
                    } else {
                        vm.audioMonitor.stop()
                    }
                }

                when (state.activeScreen) {
                    AppScreen.VIEWFINDER -> ViewfinderScreen(
                        state = state,
                        activeLut = activeLut,
                        hasCameraPermission = hasCameraPermission,
                        hasAudioPermission = hasAudioPermission,
                        cameraError = cameraError,
                        onRequestCameraPermission = { cameraPermissionLauncher.launch(Manifest.permission.CAMERA) },
                        onRequestAudioPermission = { audioPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO) },
                        viewModel = vm
                    )
                    AppScreen.LUT_STUDIO -> LutStudioScreen(
                        state = state,
                        viewModel = vm,
                        onBack = { vm.navigateTo(AppScreen.VIEWFINDER) }
                    )
                    AppScreen.HARDWARE_REPORT -> HardwareReportScreen(
                        state = state,
                        viewModel = vm,
                        onBack = { vm.navigateTo(AppScreen.VIEWFINDER) }
                    )
                    AppScreen.GALLERY -> GalleryScreen(
                        captures = captures,
                        activeLutId = state.activeLutId,
                        lutIntensity = state.lutIntensity,
                        viewModel = vm,
                        onBack = { vm.navigateTo(AppScreen.VIEWFINDER) }
                    )
                    AppScreen.SETTINGS -> SettingsScreen(
                        state = state,
                        viewModel = vm,
                        onBack = { vm.navigateTo(AppScreen.VIEWFINDER) }
                    )
                }
            }
        }
    }
}
