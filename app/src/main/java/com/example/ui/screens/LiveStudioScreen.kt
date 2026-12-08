package com.example.ui.screens

import android.Manifest
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.Matrix
import android.util.Log
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.Camera
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Cameraswitch
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.FlashOff
import androidx.compose.material.icons.rounded.FlashOn
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.NoiseControlOff
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PhotoCamera
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.StopCircle
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.example.data.settings.UserSettings
import com.example.ui.AuraStrings
import com.example.ui.AuraUiState
import com.example.ui.components.LiveVoiceWaveform
import com.example.ui.components.NeuralAuroraOrb
import com.example.ui.theme.AmberGlow
import com.example.ui.theme.BioluminescentEmerald
import com.example.ui.theme.CoralPulse
import com.example.ui.theme.ElectricCyan
import java.util.concurrent.Executors

private const val TAG = "LiveStudioScreen"

@Composable
fun LiveStudioScreen(
    uiState: AuraUiState,
    settings: UserSettings,
    strings: AuraStrings,
    isSpeaking: Boolean,
    isListening: Boolean,
    micLevel: Float,
    onBack: () -> Unit,
    onUpdateCameraFrame: (Bitmap) -> Unit,
    onUpdateFlashSupport: (Boolean) -> Unit,
    onToggleFlash: () -> Unit,
    onFlipCamera: () -> Unit,
    onToggleAutoVision: (Boolean) -> Unit,
    onToggleVoicePause: () -> Unit,
    onStopVoiceAi: () -> Unit,
    onStartLiveVoiceTurn: () -> Unit,
    onFinishLiveVoiceTurn: () -> Unit,
    onAskLiveView: () -> Unit,
    onSnapToChat: () -> Unit
) {
    BackHandler(onBack = onBack)

    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current

    var hasCameraPermission by remember {
        mutableStateOf(
            ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) ==
                PackageManager.PERMISSION_GRANTED
        )
    }
    var hasMicPermission by remember {
        mutableStateOf(
            ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) ==
                PackageManager.PERMISSION_GRANTED
        )
    }

    val permissionsLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions()
    ) { result ->
        hasCameraPermission = result[Manifest.permission.CAMERA] == true || hasCameraPermission
        hasMicPermission = result[Manifest.permission.RECORD_AUDIO] == true || hasMicPermission
    }

    LaunchedEffect(Unit) {
        val missing = buildList {
            if (!hasCameraPermission) add(Manifest.permission.CAMERA)
            if (!hasMicPermission) add(Manifest.permission.RECORD_AUDIO)
        }
        if (missing.isNotEmpty()) {
            permissionsLauncher.launch(missing.toTypedArray())
        }
    }

    val analysisExecutor = remember { Executors.newSingleThreadExecutor() }
    var previewViewRef by remember { mutableStateOf<PreviewView?>(null) }
    var boundCamera by remember { mutableStateOf<Camera?>(null) }

    DisposableEffect(Unit) {
        onDispose {
            runCatching {
                val provider = ProcessCameraProvider.getInstance(context).get()
                provider.unbindAll()
            }
            analysisExecutor.shutdown()
        }
    }

    // Bind / Rebind CameraX whenever camera permission or Front/Back lens changes
    LaunchedEffect(hasCameraPermission, uiState.isBackCamera, previewViewRef) {
        val pv = previewViewRef ?: return@LaunchedEffect
        if (!hasCameraPermission) return@LaunchedEffect

        val cameraProviderFuture = ProcessCameraProvider.getInstance(context)
        cameraProviderFuture.addListener({
            try {
                val cameraProvider = cameraProviderFuture.get()
                val preview = Preview.Builder().build().also {
                    it.surfaceProvider = pv.surfaceProvider
                }

                var lastFrameMs = 0L
                val imageAnalysis = ImageAnalysis.Builder()
                    .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                    .build()
                    .also { analysis ->
                        analysis.setAnalyzer(analysisExecutor) { imageProxy ->
                            try {
                                val now = System.currentTimeMillis()
                                if (now - lastFrameMs >= 700L) {
                                    lastFrameMs = now
                                    val raw = imageProxy.toBitmap()
                                    val deg = imageProxy.imageInfo.rotationDegrees
                                    val rotated = if (deg != 0) {
                                        val m = Matrix().apply { postRotate(deg.toFloat()) }
                                        Bitmap.createBitmap(raw, 0, 0, raw.width, raw.height, m, true)
                                    } else {
                                        raw
                                    }
                                    onUpdateCameraFrame(rotated)
                                }
                            } catch (e: Exception) {
                                Log.w(TAG, "Frame capture skipped", e)
                            } finally {
                                imageProxy.close()
                            }
                        }
                    }

                val selector = if (uiState.isBackCamera) {
                    CameraSelector.DEFAULT_BACK_CAMERA
                } else {
                    CameraSelector.DEFAULT_FRONT_CAMERA
                }

                cameraProvider.unbindAll()
                val camera = cameraProvider.bindToLifecycle(
                    lifecycleOwner,
                    selector,
                    preview,
                    imageAnalysis
                )
                boundCamera = camera
                onUpdateFlashSupport(camera.cameraInfo.hasFlashUnit())
            } catch (e: Exception) {
                Log.e(TAG, "CameraX binding failed", e)
                onUpdateFlashSupport(false)
            }
        }, ContextCompat.getMainExecutor(context))
    }

    // Apply Flash / Torch state reactively
    LaunchedEffect(uiState.isFlashOn, boundCamera) {
        try {
            val cam = boundCamera ?: return@LaunchedEffect
            if (cam.cameraInfo.hasFlashUnit()) {
                cam.cameraControl.enableTorch(uiState.isFlashOn)
            }
        } catch (e: Exception) {
            Log.w(TAG, "Failed to update torch state", e)
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color(0xFF050811))
    ) {
        if (hasCameraPermission) {
            AndroidView(
                factory = { ctx ->
                    PreviewView(ctx).apply {
                        scaleType = PreviewView.ScaleType.FILL_CENTER
                        implementationMode = PreviewView.ImplementationMode.COMPATIBLE
                        previewViewRef = this
                    }
                },
                modifier = Modifier.fillMaxSize()
            )
        } else {
            // Permission Request Card
            Column(
                modifier = Modifier
                    .align(Alignment.Center)
                    .padding(24.dp)
                    .widthIn(max = 420.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Surface(
                    shape = RoundedCornerShape(26.dp),
                    color = Color(0xCC0D1426),
                    border = BorderStroke(1.dp, ElectricCyan.copy(alpha = 0.5f))
                ) {
                    Column(
                        modifier = Modifier.padding(24.dp),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.PhotoCamera,
                            contentDescription = null,
                            tint = ElectricCyan,
                            modifier = Modifier.size(44.dp)
                        )
                        Spacer(Modifier.height(12.dp))
                        Text(
                            text = strings.cameraPermissionTitle,
                            style = MaterialTheme.typography.titleLarge,
                            color = Color.White,
                            textAlign = TextAlign.Center
                        )
                        Spacer(Modifier.height(8.dp))
                        Text(
                            text = strings.cameraPermissionDesc,
                            style = MaterialTheme.typography.bodyMedium,
                            color = Color(0xFFBBD0F7),
                            textAlign = TextAlign.Center
                        )
                        Spacer(Modifier.height(18.dp))
                        Button(
                            onClick = {
                                permissionsLauncher.launch(
                                    arrayOf(Manifest.permission.CAMERA, Manifest.permission.RECORD_AUDIO)
                                )
                            },
                            shape = RoundedCornerShape(16.dp)
                        ) {
                            Text(strings.grantPermission)
                        }
                    }
                }
            }
        }

        // Top & Bottom Dark Scrims for HUD readability
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(140.dp)
                .align(Alignment.TopCenter)
                .background(
                    Brush.verticalGradient(
                        colors = listOf(Color(0xB3050811), Color.Transparent)
                    )
                )
        )
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(340.dp)
                .align(Alignment.BottomCenter)
                .background(
                    Brush.verticalGradient(
                        colors = listOf(Color.Transparent, Color(0xE6050811))
                    )
                )
        )

        // TOP FLOATING CONTROLS: Back, Flash On/Off, Flip Camera (Back <-> Front), Auto-Vision
        Column(
            modifier = Modifier
                .align(Alignment.TopCenter)
                .fillMaxWidth()
                .statusBarsPadding()
                .padding(horizontal = 14.dp, vertical = 10.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Surface(
                    onClick = onBack,
                    modifier = Modifier
                        .size(48.dp)
                        .testTag("live_back_button"),
                    shape = CircleShape,
                    color = Color(0x990A0F1F),
                    border = BorderStroke(1.dp, Color.White.copy(alpha = 0.22f))
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                            contentDescription = "Back",
                            tint = Color.White
                        )
                    }
                }

                // Lens Status + Auto Vision Chip
                Surface(
                    onClick = { onToggleAutoVision(!settings.liveAutoAttachCamera) },
                    modifier = Modifier.testTag("live_auto_vision_button"),
                    shape = RoundedCornerShape(50),
                    color = Color(0xAA0A0F1F),
                    border = BorderStroke(
                        1.dp,
                        if (settings.liveAutoAttachCamera) ElectricCyan else Color.White.copy(alpha = 0.2f)
                    )
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            imageVector = if (settings.liveAutoAttachCamera) {
                                Icons.Rounded.Visibility
                            } else {
                                Icons.Rounded.VisibilityOff
                            },
                            contentDescription = null,
                            tint = if (settings.liveAutoAttachCamera) ElectricCyan else Color.LightGray,
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(Modifier.width(6.dp))
                        Text(
                            text = if (settings.liveAutoAttachCamera) strings.autoVisionOn else strings.autoVisionOff,
                            style = MaterialTheme.typography.labelMedium,
                            color = Color.White
                        )
                    }
                }

                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    // FLASH ON / OFF BUTTON
                    Surface(
                        onClick = onToggleFlash,
                        enabled = uiState.hasFlashUnit,
                        modifier = Modifier
                            .size(48.dp)
                            .testTag("live_flash_button"),
                        shape = CircleShape,
                        color = when {
                            !uiState.hasFlashUnit -> Color(0x660A0F1F)
                            uiState.isFlashOn -> AmberGlow
                            else -> Color(0x990A0F1F)
                        },
                        border = BorderStroke(
                            1.dp,
                            if (uiState.isFlashOn) AmberGlow else Color.White.copy(alpha = 0.25f)
                        )
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                imageVector = if (uiState.isFlashOn) Icons.Rounded.FlashOn else Icons.Rounded.FlashOff,
                                contentDescription = if (uiState.isFlashOn) strings.flashOn else strings.flashOff,
                                tint = when {
                                    !uiState.hasFlashUnit -> Color.White.copy(alpha = 0.4f)
                                    uiState.isFlashOn -> Color(0xFF1D1300)
                                    else -> Color.White
                                }
                            )
                        }
                    }

                    // CAMERA FLIP / ROTATE BUTTON (Back <-> Front)
                    Surface(
                        onClick = onFlipCamera,
                        modifier = Modifier
                            .size(48.dp)
                            .testTag("live_flip_camera_button"),
                        shape = CircleShape,
                        color = Color(0x990A0F1F),
                        border = BorderStroke(1.dp, ElectricCyan.copy(alpha = 0.6f))
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                imageVector = Icons.Rounded.Cameraswitch,
                                contentDescription = strings.flipCamera,
                                tint = ElectricCyan
                            )
                        }
                    }
                }
            }

            Spacer(Modifier.height(8.dp))

            // Camera Lens & Flash Indicator Strip
            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Surface(
                    shape = RoundedCornerShape(50),
                    color = Color(0x880A0F1F)
                ) {
                    Text(
                        text = if (uiState.isBackCamera) strings.backCamera else strings.frontCamera,
                        style = MaterialTheme.typography.labelSmall,
                        color = ElectricCyan,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                    )
                }
                if (!uiState.isBackCamera && !uiState.hasFlashUnit) {
                    Surface(
                        shape = RoundedCornerShape(50),
                        color = Color(0x880A0F1F)
                    ) {
                        Text(
                            text = strings.flashUnavailableFront,
                            style = MaterialTheme.typography.labelSmall,
                            color = Color.LightGray,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                        )
                    }
                }
                if (settings.noiseShieldEnabled) {
                    Surface(
                        shape = RoundedCornerShape(50),
                        color = Color(0x88002E20)
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(
                                Icons.Rounded.NoiseControlOff,
                                contentDescription = null,
                                tint = BioluminescentEmerald,
                                modifier = Modifier.size(12.dp)
                            )
                            Spacer(Modifier.width(4.dp))
                            Text(
                                text = strings.noiseShieldActive,
                                style = MaterialTheme.typography.labelSmall,
                                color = BioluminescentEmerald
                            )
                        }
                    }
                }
            }
        }

        // BOTTOM LIVE VOICE & TRANSCRIPT HUD
        Column(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .widthIn(max = 640.dp)
                .navigationBarsPadding()
                .padding(horizontal = 16.dp, vertical = 14.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            // Live Transcript Glass Card
            AnimatedVisibility(
                visible = uiState.liveUserTranscript.isNotBlank() ||
                    uiState.liveAiTranscript.isNotBlank() ||
                    uiState.liveStatusNotice != null ||
                    uiState.isTranscribingAudio
            ) {
                Surface(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(bottom = 12.dp),
                    shape = RoundedCornerShape(22.dp),
                    color = Color(0xCC0C1326),
                    border = BorderStroke(1.dp, ElectricCyan.copy(alpha = 0.4f))
                ) {
                    Column(modifier = Modifier.padding(14.dp)) {
                        if (uiState.liveUserTranscript.isNotBlank()) {
                            Text(
                                text = "আপনি: ${uiState.liveUserTranscript}",
                                style = MaterialTheme.typography.bodySmall,
                                color = BioluminescentEmerald,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        if (uiState.isTranscribingAudio) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier.padding(top = 6.dp)
                            ) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(16.dp),
                                    strokeWidth = 2.dp,
                                    color = ElectricCyan
                                )
                                Spacer(Modifier.width(8.dp))
                                Text(
                                    text = strings.focusProcessingHint,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = Color.White
                                )
                            }
                        }
                        if (uiState.liveAiTranscript.isNotBlank()) {
                            Spacer(Modifier.height(6.dp))
                            Text(
                                text = uiState.liveAiTranscript,
                                style = MaterialTheme.typography.bodyMedium,
                                color = Color.White,
                                maxLines = 6,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        if (uiState.liveStatusNotice != null) {
                            Spacer(Modifier.height(4.dp))
                            Text(
                                text = uiState.liveStatusNotice,
                                style = MaterialTheme.typography.labelMedium,
                                color = AmberGlow
                            )
                        }
                    }
                }
            }

            // Neural Orb + Live Waveform
            Box(contentAlignment = Alignment.Center) {
                NeuralAuroraOrb(
                    isListening = isListening,
                    isThinking = uiState.isGenerating,
                    isSpeaking = isSpeaking,
                    micLevel = micLevel,
                    orbSize = 104.dp
                )
            }

            if (isListening) {
                LiveVoiceWaveform(
                    isActive = true,
                    micLevel = micLevel,
                    barCount = 16,
                    activeColor = BioluminescentEmerald
                )
                Spacer(Modifier.height(6.dp))
            }

            // STOP VOICE AI / PAUSE / SPEAK / VISION ACTION ROW
            AnimatedVisibility(visible = isSpeaking || uiState.isGenerating) {
                Button(
                    onClick = onStopVoiceAi,
                    modifier = Modifier
                        .padding(bottom = 10.dp)
                        .testTag("live_stop_ai_button"),
                    shape = RoundedCornerShape(50),
                    colors = ButtonDefaults.buttonColors(containerColor = CoralPulse),
                    contentPadding = PaddingValues(horizontal = 22.dp, vertical = 12.dp)
                ) {
                    Icon(Icons.Rounded.StopCircle, contentDescription = null, tint = Color.White)
                    Spacer(Modifier.width(8.dp))
                    Text(
                        text = strings.stopVoiceAi,
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.Bold,
                        color = Color.White
                    )
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceEvenly,
                verticalAlignment = Alignment.CenterVertically
            ) {
                // Pause / Resume Voice AI
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Surface(
                        onClick = onToggleVoicePause,
                        modifier = Modifier
                            .size(52.dp)
                            .testTag("live_pause_resume_button"),
                        shape = CircleShape,
                        color = if (uiState.isLiveVoicePaused) AmberGlow else Color(0xAA16203A),
                        border = BorderStroke(1.dp, Color.White.copy(alpha = 0.25f))
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                imageVector = if (uiState.isLiveVoicePaused) {
                                    Icons.Rounded.PlayArrow
                                } else {
                                    Icons.Rounded.Pause
                                },
                                contentDescription = if (uiState.isLiveVoicePaused) {
                                    strings.resumeVoiceAi
                                } else {
                                    strings.pauseVoiceAi
                                },
                                tint = if (uiState.isLiveVoicePaused) Color.Black else Color.White
                            )
                        }
                    }
                    Spacer(Modifier.height(4.dp))
                    Text(
                        text = if (uiState.isLiveVoicePaused) strings.resumeVoiceAi else strings.pauseVoiceAi,
                        style = MaterialTheme.typography.labelSmall,
                        color = Color.White
                    )
                }

                // Main Speak / Power Voice Turn Button
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    val usingFocusCapture = isListening && settings.ultraNoiseFocusMic
                    Surface(
                        onClick = {
                            if (!hasMicPermission) {
                                permissionsLauncher.launch(arrayOf(Manifest.permission.RECORD_AUDIO))
                            } else if (isListening) {
                                onFinishLiveVoiceTurn()
                            } else {
                                onStartLiveVoiceTurn()
                            }
                        },
                        modifier = Modifier
                            .size(72.dp)
                            .testTag("live_speak_button"),
                        shape = CircleShape,
                        color = when {
                            isListening -> BioluminescentEmerald
                            else -> ElectricCyan
                        },
                        shadowElevation = 10.dp
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                imageVector = if (usingFocusCapture || isListening) {
                                    Icons.Rounded.Check
                                } else {
                                    Icons.Rounded.Mic
                                },
                                contentDescription = strings.powerVoiceType,
                                tint = Color(0xFF04141F),
                                modifier = Modifier.size(32.dp)
                            )
                        }
                    }
                    Spacer(Modifier.height(4.dp))
                    Text(
                        text = if (isListening) "সম্পন্ন" else "কথা বলুন",
                        style = MaterialTheme.typography.labelSmall,
                        color = Color.White,
                        fontWeight = FontWeight.SemiBold
                    )
                }

                // Ask Live View
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Surface(
                        onClick = onAskLiveView,
                        modifier = Modifier
                            .size(52.dp)
                            .testTag("live_ask_view_button"),
                        shape = CircleShape,
                        color = Color(0xAA16203A),
                        border = BorderStroke(1.dp, ElectricCyan.copy(alpha = 0.55f))
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                imageVector = Icons.Rounded.AutoAwesome,
                                contentDescription = strings.askAboutView,
                                tint = ElectricCyan
                            )
                        }
                    }
                    Spacer(Modifier.height(4.dp))
                    Text(
                        text = "দৃশ্য দেখান",
                        style = MaterialTheme.typography.labelSmall,
                        color = Color.White
                    )
                }
            }

            Spacer(Modifier.height(10.dp))

            OutlinedButton(
                onClick = onSnapToChat,
                modifier = Modifier.testTag("live_snap_chat_button"),
                shape = RoundedCornerShape(50),
                border = BorderStroke(1.dp, Color.White.copy(alpha = 0.35f)),
                colors = ButtonDefaults.outlinedButtonColors(contentColor = Color.White)
            ) {
                Icon(
                    imageVector = Icons.Rounded.PhotoCamera,
                    contentDescription = null,
                    modifier = Modifier.size(16.dp)
                )
                Spacer(Modifier.width(6.dp))
                Text(strings.sendSnapshotToChat, style = MaterialTheme.typography.labelMedium)
            }
        }
    }
}
