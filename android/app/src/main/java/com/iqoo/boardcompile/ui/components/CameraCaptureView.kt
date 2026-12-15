package com.iqoo.boardcompile.ui.components

import androidx.camera.core.Camera
import androidx.camera.core.CameraSelector
import androidx.camera.core.FocusMeteringAction
import androidx.camera.core.ImageCapture
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CameraAlt
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.iqoo.boardcompile.core.camera.ImagePreprocessor
import com.iqoo.boardcompile.ui.theme.OriginCanvas
import com.iqoo.boardcompile.ui.theme.OriginHairline
import com.iqoo.boardcompile.ui.theme.OriginNavyPrimary
import com.iqoo.boardcompile.ui.theme.OriginTealActive
import com.iqoo.boardcompile.ui.theme.OriginTextPrimary
import com.iqoo.boardcompile.ui.theme.OriginTextSecondary
import java.util.concurrent.TimeUnit
import kotlin.math.abs

@Composable
fun CameraCaptureView(
    hasCameraPermission: Boolean,
    zoomRatio: Float,
    torchEnabled: Boolean,
    isScanning: Boolean = false,
    scanPhaseLabel: String = "Trimming clutter...",
    onRequestCameraPermission: () -> Unit,
    onZoomChangeRequest: (Float) -> Unit,
    onZoomRangeReported: (minZoom: Float, maxZoom: Float, appliedZoom: Float) -> Unit,
    onFlashUnitAvailable: (Boolean) -> Unit,
    onImageCaptureReady: (ImageCapture?) -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current

    if (!hasCameraPermission) {
        Box(
            modifier = modifier
                .clip(RoundedCornerShape(16.dp))
                .background(OriginCanvas)
                .border(1.dp, OriginHairline, RoundedCornerShape(16.dp))
                .padding(20.dp),
            contentAlignment = Alignment.Center,
        ) {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center,
            ) {
                Icon(
                    imageVector = Icons.Rounded.CameraAlt,
                    contentDescription = null,
                    tint = OriginNavyPrimary,
                    modifier = Modifier.size(34.dp),
                )
                Spacer(modifier = Modifier.height(10.dp))
                Text(
                    text = "Rear Camera Permission Needed",
                    color = OriginTextPrimary,
                    fontWeight = FontWeight.SemiBold,
                    fontSize = 14.sp,
                    textAlign = TextAlign.Center,
                )
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = "Grant camera access to snap any whiteboard, or pick a photo directly from Gallery below.",
                    color = OriginTextSecondary,
                    fontSize = 12.sp,
                    textAlign = TextAlign.Center,
                )
                Spacer(modifier = Modifier.height(12.dp))
                Button(
                    onClick = onRequestCameraPermission,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = OriginNavyPrimary,
                        contentColor = Color.White,
                    ),
                ) {
                    Text("Enable Camera", fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                }
            }
        }
        return
    }

    var cameraBindingError by remember { mutableStateOf<String?>(null) }
    var boundCamera by remember { mutableStateOf<Camera?>(null) }
    var focusPoint by remember { mutableStateOf<Offset?>(null) }
    var focusTriggerId by remember { mutableIntStateOf(0) }
    val focusAlpha = remember { Animatable(0f) }
    val focusScale = remember { Animatable(1.35f) }

    val latestZoomRatio by rememberUpdatedState(zoomRatio)
    var minZoomBound by remember { mutableStateOf(1.0f) }
    var maxZoomBound by remember { mutableStateOf(3.0f) }

    val previewView = remember {
        PreviewView(context).apply {
            implementationMode = PreviewView.ImplementationMode.COMPATIBLE
            scaleType = PreviewView.ScaleType.FILL_CENTER
        }
    }

    DisposableEffect(lifecycleOwner, previewView) {
        val mainExecutor = ContextCompat.getMainExecutor(context)
        val cameraProviderFuture = ProcessCameraProvider.getInstance(context)
        var activeProvider: ProcessCameraProvider? = null

        val listener = Runnable {
            try {
                val provider = cameraProviderFuture.get()
                activeProvider = provider
                if (!provider.hasCamera(CameraSelector.DEFAULT_BACK_CAMERA)) {
                    cameraBindingError = "Back camera unavailable on this device."
                    onImageCaptureReady(null)
                    onFlashUnitAvailable(false)
                    return@Runnable
                }

                val preview = Preview.Builder().build().apply {
                    surfaceProvider = previewView.surfaceProvider
                }
                val imageCapture = ImageCapture.Builder()
                    .setCaptureMode(ImageCapture.CAPTURE_MODE_MINIMIZE_LATENCY)
                    .build()

                provider.unbindAll()
                val camera = provider.bindToLifecycle(
                    lifecycleOwner,
                    CameraSelector.DEFAULT_BACK_CAMERA,
                    preview,
                    imageCapture,
                )

                val zoomState = camera.cameraInfo.zoomState.value
                minZoomBound = zoomState?.minZoomRatio ?: 1.0f
                maxZoomBound = zoomState?.maxZoomRatio ?: 3.0f

                boundCamera = camera
                cameraBindingError = null
                onFlashUnitAvailable(camera.cameraInfo.hasFlashUnit())
                onImageCaptureReady(imageCapture)
            } catch (ex: Exception) {
                cameraBindingError = ex.message ?: "CameraX failed to initialize."
                onImageCaptureReady(null)
                onFlashUnitAvailable(false)
            }
        }

        cameraProviderFuture.addListener(listener, mainExecutor)

        onDispose {
            boundCamera = null
            onImageCaptureReady(null)
            try {
                activeProvider?.unbindAll()
            } catch (_: Exception) {
            }
        }
    }

    LaunchedEffect(boundCamera, zoomRatio) {
        val camera = boundCamera ?: return@LaunchedEffect
        val zoomState = camera.cameraInfo.zoomState.value
        val minZoom = zoomState?.minZoomRatio ?: 1.0f
        val maxZoom = zoomState?.maxZoomRatio ?: 1.0f
        minZoomBound = minZoom
        maxZoomBound = maxZoom
        val clamped = zoomRatio.coerceIn(minZoom, maxZoom)
        try {
            camera.cameraControl.setZoomRatio(clamped)
            onZoomRangeReported(minZoom, maxZoom, clamped)
        } catch (_: Exception) {
            onZoomRangeReported(minZoom, maxZoom, zoomState?.zoomRatio ?: 1.0f)
        }
    }

    LaunchedEffect(boundCamera, torchEnabled) {
        val camera = boundCamera ?: return@LaunchedEffect
        if (camera.cameraInfo.hasFlashUnit()) {
            try {
                camera.cameraControl.enableTorch(torchEnabled)
            } catch (_: Exception) {
            }
        }
    }

    LaunchedEffect(focusTriggerId) {
        if (focusTriggerId == 0) return@LaunchedEffect
        focusAlpha.snapTo(1f)
        focusScale.snapTo(1.45f)
        focusScale.animateTo(
            targetValue = 1.0f,
            animationSpec = spring(
                dampingRatio = 0.52f,
                stiffness = Spring.StiffnessMediumLow,
            ),
        )
        focusAlpha.animateTo(0f, animationSpec = tween(durationMillis = 650, delayMillis = 280))
    }

    Box(
        modifier = modifier
            .clip(RoundedCornerShape(16.dp))
            .background(OriginCanvas)
            .border(1.dp, OriginHairline, RoundedCornerShape(16.dp)),
    ) {
        if (cameraBindingError != null) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(16.dp),
                contentAlignment = Alignment.Center,
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Icon(
                        imageVector = Icons.Rounded.CameraAlt,
                        contentDescription = null,
                        tint = OriginNavyPrimary,
                        modifier = Modifier.size(30.dp),
                    )
                    Spacer(modifier = Modifier.height(8.dp))
                    Text(
                        text = cameraBindingError ?: "Camera unavailable",
                        color = OriginTextPrimary,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Medium,
                        textAlign = TextAlign.Center,
                    )
                }
            }
        } else {
            AndroidView(
                factory = { previewView },
                modifier = Modifier
                    .fillMaxSize()
                    .pointerInput(boundCamera) {
                        detectTransformGestures { _, _, zoom, _ ->
                            if (abs(zoom - 1f) > 0.01f) {
                                val nextZoom = (latestZoomRatio * zoom).coerceIn(
                                    minZoomBound,
                                    maxZoomBound,
                                )
                                onZoomChangeRequest(nextZoom)
                            }
                        }
                    }
                    .pointerInput(boundCamera) {
                        detectTapGestures { offset ->
                            val camera = boundCamera ?: return@detectTapGestures
                            focusPoint = offset
                            focusTriggerId++
                            try {
                                val point = previewView.meteringPointFactory.createPoint(
                                    offset.x,
                                    offset.y,
                                )
                                val action = FocusMeteringAction.Builder(
                                    point,
                                    FocusMeteringAction.FLAG_AF or FocusMeteringAction.FLAG_AE,
                                )
                                    .setAutoCancelDuration(3, TimeUnit.SECONDS)
                                    .build()
                                camera.cameraControl.startFocusAndMetering(action)
                            } catch (_: Exception) {
                            }
                        }
                    },
            )

            // Clean framing guide + tap-to-focus reticle ONLY (never fake AR boxes on live camera)
            Canvas(modifier = Modifier.fillMaxSize()) {
                val insetX = size.width * ImagePreprocessor.GUIDE_HORIZONTAL_INSET
                val insetY = size.height * ImagePreprocessor.GUIDE_VERTICAL_INSET
                val left = insetX
                val top = insetY
                val right = size.width - insetX
                val bottom = size.height - insetY
                val cornerLen = 22.dp.toPx()
                val strokeW = 2.dp.toPx()
                val guideColor = Color.White.copy(alpha = 0.85f)

                // Top-left bracket
                drawLine(guideColor, Offset(left, top), Offset(left + cornerLen, top), strokeW)
                drawLine(guideColor, Offset(left, top), Offset(left, top + cornerLen), strokeW)

                // Top-right bracket
                drawLine(guideColor, Offset(right - cornerLen, top), Offset(right, top), strokeW)
                drawLine(guideColor, Offset(right, top), Offset(right, top + cornerLen), strokeW)

                // Bottom-left bracket
                drawLine(guideColor, Offset(left, bottom - cornerLen), Offset(left, bottom), strokeW)
                drawLine(guideColor, Offset(left, bottom), Offset(left + cornerLen, bottom), strokeW)

                // Bottom-right bracket
                drawLine(guideColor, Offset(right - cornerLen, bottom), Offset(right, bottom), strokeW)
                drawLine(guideColor, Offset(right, bottom - cornerLen), Offset(right, bottom), strokeW)

                val pt = focusPoint
                if (pt != null && focusAlpha.value > 0.01f) {
                    val radius = 24.dp.toPx() * focusScale.value
                    drawCircle(
                        color = OriginTealActive.copy(alpha = focusAlpha.value),
                        radius = radius,
                        center = pt,
                        style = Stroke(width = 2.5.dp.toPx()),
                    )
                    drawCircle(
                        color = Color.White.copy(alpha = focusAlpha.value * 0.65f),
                        radius = radius + 6.dp.toPx(),
                        center = pt,
                        style = Stroke(width = 1.dp.toPx()),
                    )
                    drawCircle(
                        color = Color.White.copy(alpha = focusAlpha.value * 0.9f),
                        radius = 3.dp.toPx(),
                        center = pt,
                    )
                }
            }

            EmeraldScanBeamOverlay(
                visible = isScanning,
                phaseLabel = scanPhaseLabel,
                modifier = Modifier.fillMaxSize(),
            )
        }
    }
}

@Composable
fun EmeraldScanBeamOverlay(
    visible: Boolean,
    phaseLabel: String,
    modifier: Modifier = Modifier,
) {
    AnimatedVisibility(
        visible = visible,
        enter = fadeIn(animationSpec = tween(220)),
        exit = fadeOut(animationSpec = tween(220)),
        modifier = modifier,
    ) {
        val infiniteTransition = rememberInfiniteTransition(label = "scanBeam")
        val progress by infiniteTransition.animateFloat(
            initialValue = 0.06f,
            targetValue = 0.92f,
            animationSpec = infiniteRepeatable(
                animation = tween(
                    durationMillis = 1500,
                    easing = CubicBezierEasing(0.22f, 1f, 0.36f, 1f),
                ),
                repeatMode = RepeatMode.Reverse,
            ),
            label = "scanBeamY",
        )

        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color(0xFF0F172A).copy(alpha = 0.14f)),
        ) {
            Canvas(modifier = Modifier.fillMaxSize()) {
                val beamY = size.height * progress
                val bandH = (size.height * 0.14f).coerceAtLeast(24.dp.toPx())
                drawRect(
                    brush = Brush.verticalGradient(
                        colors = listOf(
                            Color.Transparent,
                            Color(0xFF10B981).copy(alpha = 0.28f),
                        ),
                        startY = (beamY - bandH).coerceAtLeast(0f),
                        endY = beamY,
                    ),
                    topLeft = Offset(0f, (beamY - bandH).coerceAtLeast(0f)),
                    size = Size(size.width, beamY - (beamY - bandH).coerceAtLeast(0f)),
                )
                drawLine(
                    color = Color(0xFF10B981),
                    start = Offset(0f, beamY),
                    end = Offset(size.width, beamY),
                    strokeWidth = 3.dp.toPx(),
                )
            }

            Row(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .padding(bottom = 12.dp)
                    .clip(CircleShape)
                    .background(OriginNavyPrimary.copy(alpha = 0.94f))
                    .padding(horizontal = 14.dp, vertical = 7.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Box(
                    modifier = Modifier
                        .size(8.dp)
                        .clip(CircleShape)
                        .background(Color(0xFF10B981)),
                )
                Text(
                    text = phaseLabel,
                    color = Color.White,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.SemiBold,
                )
            }
        }
    }
}
