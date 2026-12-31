package com.cameramapp.cameram.camera.ui

import android.Manifest
import android.graphics.Bitmap
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.view.PreviewView
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.BrandingWatermark
import androidx.compose.material.icons.filled.Cameraswitch
import androidx.compose.material.icons.filled.Face
import androidx.compose.material.icons.filled.FlashAuto
import androidx.compose.material.icons.filled.FlashOff
import androidx.compose.material.icons.filled.FlashOn
import androidx.compose.material.icons.filled.PhotoLibrary
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.cameramapp.cameram.camera.engine.Camera2Manager
import com.cameramapp.cameram.camera.model.CameraMode
import com.cameramapp.cameram.camera.model.FlashMode
import com.cameramapp.cameram.ui.theme.Accent
import com.cameramapp.cameram.ui.theme.Hairline
import com.cameramapp.cameram.ui.theme.Ink
import com.cameramapp.cameram.ui.theme.Panel
import com.cameramapp.cameram.ui.theme.PanelRaised
import com.cameramapp.cameram.ui.theme.RecordingRed
import com.cameramapp.cameram.ui.theme.TextTertiary
import com.cameramapp.cameram.watermark.WatermarkRenderer
import com.cameramapp.cameram.watermark.WatermarkSettings
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

@Composable
fun CameraScreen(viewModel: CameraViewModel) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val coroutineScope = rememberCoroutineScope()
    val uiState by viewModel.uiState.collectAsState()

    val previewView = remember {
        PreviewView(context).apply {
            implementationMode = PreviewView.ImplementationMode.PERFORMANCE
            scaleType = PreviewView.ScaleType.FILL_CENTER
        }
    }
    val cameraManager = remember { Camera2Manager(context.applicationContext, coroutineScope) }

    DisposableEffect(Unit) {
        viewModel.setCameraManagerInstance(cameraManager)
        cameraManager.bindCamera(lifecycleOwner, previewView)
        onDispose {
            cameraManager.stopBackgroundThread()
        }
    }

    var showSheet by remember { mutableStateOf(false) }
    val locationPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions()
    ) {
        viewModel.refreshLocationPermission()
    }

    val logoBitmap by produceState<Bitmap?>(initialValue = null, uiState.watermark.logoPath) {
        value = withContext(Dispatchers.IO) { viewModel.loadLogoBitmap() }
    }
    val liveTime by produceState(
        initialValue = WatermarkRenderer.formatTime(),
        key1 = uiState.watermark.enabled
    ) {
        while (true) {
            value = WatermarkRenderer.formatTime()
            delay(15_000)
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Ink)
    ) {
        // 1. Viewfinder
        AndroidView(
            factory = { previewView },
            modifier = Modifier.fillMaxSize()
        )

        // 2. Face detection frames
        if (uiState.faceDetectionEnabled && uiState.detectedFaces.isNotEmpty()) {
            Canvas(modifier = Modifier.fillMaxSize()) {
                uiState.detectedFaces.forEach { face ->
                    val b = face.bounds
                    drawRoundRect(
                        color = Color.White.copy(alpha = 0.9f),
                        topLeft = Offset(b.left * size.width, b.top * size.height),
                        size = Size(b.width() * size.width, b.height() * size.height),
                        cornerRadius = CornerRadius(6.dp.toPx()),
                        style = Stroke(width = 1.5.dp.toPx())
                    )
                }
            }
        }

        // 3. Live watermark preview
        if (uiState.watermark.enabled && uiState.watermark.hasContent) {
            WatermarkLayer(
                settings = uiState.watermark,
                timeText = liveTime,
                locationText = uiState.watermarkLocation,
                logo = logoBitmap,
                modifier = Modifier.fillMaxSize()
            )
        }

        // 4. Capture countdown
        uiState.timerCountdown?.let { count ->
            Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Box(
                    modifier = Modifier
                        .size(132.dp)
                        .clip(CircleShape)
                        .background(Color.Black.copy(alpha = 0.45f)),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = "$count",
                        color = Color.White,
                        fontSize = 60.sp,
                        fontWeight = FontWeight.Light
                    )
                }
            }
        }

        // 5. Top bar
        TopBar(
            viewModel = viewModel,
            uiState = uiState,
            onOpenSheet = { showSheet = true }
        )

        // 6. Bottom panel
        Column(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .background(Panel)
                .navigationBarsPadding()
        ) {
            if (uiState.cameraMode == CameraMode.VIDEO) {
                VideoControlsBar(viewModel = viewModel, uiState = uiState)
            } else {
                ManualControlsRibbon(viewModel = viewModel, uiState = uiState)
            }

            AnimatedVisibility(
                visible = uiState.activeControlTab != ActiveControlTab.NONE &&
                        uiState.cameraMode != CameraMode.VIDEO,
                enter = slideInVertically { it / 2 } + fadeIn(),
                exit = slideOutVertically { it / 2 } + fadeOut()
            ) {
                ActiveControlPanel(viewModel = viewModel, uiState = uiState)
            }

            ModeSelector(
                selected = uiState.cameraMode,
                onSelect = { viewModel.setCameraMode(it) }
            )

            ShutterRow(
                viewModel = viewModel,
                uiState = uiState,
                onSwitchCamera = { cameraManager.switchCamera(lifecycleOwner, previewView) }
            )
        }

        // 7. Transient message
        uiState.userMessage?.let { message ->
            LaunchedEffect(message) {
                delay(2600)
                viewModel.dismissUserMessage()
            }
            Box(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .padding(bottom = 200.dp, start = 24.dp, end = 24.dp)
            ) {
                Text(
                    text = message,
                    color = Color.White,
                    fontSize = 13.sp,
                    modifier = Modifier
                        .clip(RoundedCornerShape(8.dp))
                        .background(Color.Black.copy(alpha = 0.82f))
                        .padding(horizontal = 14.dp, vertical = 8.dp)
                )
            }
        }

        // 8. Watermark / hardware sheet
        if (showSheet) {
            WatermarkSheet(
                viewModel = viewModel,
                uiState = uiState,
                logoBitmap = logoBitmap,
                onDismiss = { showSheet = false },
                onRequestLocationPermission = {
                    locationPermissionLauncher.launch(
                        arrayOf(
                            Manifest.permission.ACCESS_FINE_LOCATION,
                            Manifest.permission.ACCESS_COARSE_LOCATION
                        )
                    )
                }
            )
        }
    }
}

@Composable
private fun TopIconButton(
    icon: ImageVector,
    contentDescription: String,
    tint: Color,
    onClick: () -> Unit
) {
    IconButton(onClick = onClick, modifier = Modifier.size(42.dp)) {
        Icon(
            imageVector = icon,
            contentDescription = contentDescription,
            tint = tint,
            modifier = Modifier.size(22.dp)
        )
    }
}

@Composable
private fun flashIcon(mode: FlashMode): ImageVector = when (mode) {
    FlashMode.OFF -> Icons.Default.FlashOff
    FlashMode.AUTO -> Icons.Default.FlashAuto
    FlashMode.ON -> Icons.Default.FlashOn
}

@Composable
private fun TopBar(
    viewModel: CameraViewModel,
    uiState: CameraUiState,
    onOpenSheet: () -> Unit
) {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .background(
                Brush.verticalGradient(
                    listOf(Color.Black.copy(alpha = 0.55f), Color.Transparent)
                )
            )
            .statusBarsPadding()
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 8.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            TopIconButton(
                icon = Icons.AutoMirrored.Filled.BrandingWatermark,
                contentDescription = "水印设置",
                tint = if (uiState.watermark.enabled) Accent else Color.White,
                onClick = onOpenSheet
            )
            Text(
                text = uiState.outputFormat.shortLabel,
                color = if (uiState.outputFormat.isRaw) Accent else Color.White,
                fontSize = 12.sp,
                fontWeight = FontWeight.SemiBold,
                letterSpacing = 0.5.sp,
                modifier = Modifier
                    .clip(RoundedCornerShape(4.dp))
                    .clickable { viewModel.cycleOutputFormat() }
                    .padding(horizontal = 8.dp, vertical = 8.dp)
            )
            Spacer(modifier = Modifier.weight(1f))
            TopIconButton(
                icon = flashIcon(uiState.flashMode),
                contentDescription = "闪光灯：${uiState.flashMode.displayName}",
                tint = if (uiState.flashMode == FlashMode.OFF) Color.White else Accent,
                onClick = { viewModel.cycleFlashMode() }
            )
            TopIconButton(
                icon = Icons.Default.Face,
                contentDescription = "人脸检测",
                tint = if (uiState.faceDetectionEnabled) Accent else Color.White,
                onClick = { viewModel.toggleFaceDetection() }
            )
        }
    }
}

@Composable
private fun ModeSelector(
    selected: CameraMode,
    onSelect: (CameraMode) -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 2.dp),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically
    ) {
        CameraMode.values().forEach { mode ->
            val isSelected = mode == selected
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                modifier = Modifier
                    .clip(RoundedCornerShape(6.dp))
                    .clickable { onSelect(mode) }
                    .padding(horizontal = 20.dp, vertical = 6.dp)
            ) {
                Text(
                    text = mode.title,
                    color = if (isSelected) Color.White else TextTertiary,
                    fontSize = 13.sp,
                    fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Normal,
                    letterSpacing = 1.sp
                )
                Spacer(modifier = Modifier.height(4.dp))
                Box(
                    modifier = Modifier
                        .size(4.dp)
                        .clip(CircleShape)
                        .background(if (isSelected) Accent else Color.Transparent)
                )
            }
        }
    }
}

@Composable
private fun ShutterRow(
    viewModel: CameraViewModel,
    uiState: CameraUiState,
    onSwitchCamera: () -> Unit
) {
    val context = LocalContext.current
    val lastUri = uiState.lastCapturedUri
    val thumbnail by produceState<Bitmap?>(initialValue = null, lastUri) {
        value = withContext(Dispatchers.IO) {
            loadThumbnail(context, lastUri, 256)
        }
    }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 28.dp, vertical = 14.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        // Last capture thumbnail
        Box(
            modifier = Modifier
                .size(52.dp)
                .clip(RoundedCornerShape(10.dp))
                .background(PanelRaised)
                .then(
                    if (lastUri != null) {
                        Modifier.clickable { openInGallery(context, lastUri) }
                    } else {
                        Modifier
                    }
                ),
            contentAlignment = Alignment.Center
        ) {
            val bitmap = thumbnail
            if (bitmap != null) {
                Image(
                    bitmap = bitmap.asImageBitmap(),
                    contentDescription = "最近拍摄",
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize()
                )
            } else {
                Icon(
                    imageVector = Icons.Default.PhotoLibrary,
                    contentDescription = null,
                    tint = TextTertiary,
                    modifier = Modifier.size(22.dp)
                )
            }
        }

        ShutterButton(viewModel = viewModel, uiState = uiState)

        // Switch camera
        Box(
            modifier = Modifier
                .size(52.dp)
                .clip(CircleShape)
                .background(PanelRaised)
                .border(1.dp, Hairline, CircleShape)
                .clickable { onSwitchCamera() },
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = Icons.Default.Cameraswitch,
                contentDescription = "切换摄像头",
                tint = Color.White,
                modifier = Modifier.size(22.dp)
            )
        }
    }
}

@Composable
private fun ShutterButton(
    viewModel: CameraViewModel,
    uiState: CameraUiState
) {
    val isVideo = uiState.cameraMode == CameraMode.VIDEO
    val isRecording = uiState.isRecordingVideo

    Box(
        modifier = Modifier
            .size(78.dp)
            .clip(CircleShape)
            .border(3.dp, Color.White.copy(alpha = 0.92f), CircleShape)
            .clickable { viewModel.triggerShutter() },
        contentAlignment = Alignment.Center
    ) {
        when {
            isRecording -> {
                Box(
                    modifier = Modifier
                        .size(30.dp)
                        .clip(RoundedCornerShape(6.dp))
                        .background(RecordingRed)
                )
            }
            isVideo -> {
                Box(
                    modifier = Modifier
                        .size(62.dp)
                        .clip(CircleShape)
                        .background(RecordingRed)
                )
            }
            else -> {
                Box(
                    modifier = Modifier
                        .size(62.dp)
                        .clip(CircleShape)
                        .background(if (uiState.isCapturing) Color.White.copy(alpha = 0.55f) else Color.White),
                    contentAlignment = Alignment.Center
                ) {
                    if (uiState.cameraMode == CameraMode.BURST) {
                        val progress = uiState.burstProgress
                        Text(
                            text = if (progress != null) "${progress.first}/${progress.second}" else "连拍",
                            color = Color.Black,
                            fontSize = if (progress != null) 15.sp else 11.sp,
                            fontWeight = FontWeight.Bold
                        )
                    }
                }
            }
        }
    }
}

/**
 * Renders the watermark layer at view size (capped for memory) so the
 * viewfinder preview uses the exact same drawing code as the saved photo.
 */
@Composable
fun WatermarkLayer(
    settings: WatermarkSettings,
    timeText: String,
    locationText: String?,
    logo: Bitmap?,
    modifier: Modifier = Modifier
) {
    BoxWithConstraints(modifier = modifier) {
        val widthPx = constraints.maxWidth
        val heightPx = constraints.maxHeight
        if (widthPx <= 0 || heightPx <= 0) return@BoxWithConstraints
        val layer = remember(settings, timeText, locationText, logo, widthPx, heightPx) {
            val scale = minOf(1f, 720f / widthPx)
            val w = (widthPx * scale).toInt().coerceAtLeast(1)
            val h = (heightPx * scale).toInt().coerceAtLeast(1)
            WatermarkRenderer.renderLayer(w, h, settings, timeText, locationText, logo)
        }
        if (layer != null) {
            Image(
                bitmap = layer.asImageBitmap(),
                contentDescription = null,
                contentScale = ContentScale.FillBounds,
                modifier = Modifier.fillMaxSize()
            )
        }
    }
}
