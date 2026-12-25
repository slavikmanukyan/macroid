package dev.macroid.ui.screens

import android.util.Size
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageProxy
import androidx.camera.core.Preview
import androidx.camera.core.resolutionselector.ResolutionSelector
import androidx.camera.core.resolutionselector.ResolutionStrategy
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LocalLifecycleOwner
import dev.macroid.R
import dev.macroid.ui.PairingScreenPolicy
import dev.macroid.ui.QrImageDecoder
import dev.macroid.ui.theme.MacroidSpacing
import dev.macroid.ui.theme.MacroidTheme
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean

@Composable
fun PairingQrScanner(
    onPayload: (String) -> Unit,
    onCancel: () -> Unit,
    scanHint: String? = null
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val mainExecutor = remember { ContextCompat.getMainExecutor(context) }
    val cameraExecutor = remember { Executors.newSingleThreadExecutor() }
    val consumed = remember { AtomicBoolean(false) }
    var cameraError by remember { mutableStateOf(false) }
    val previewView = remember {
        PreviewView(context).apply {
            scaleType = PreviewView.ScaleType.FILL_CENTER
            implementationMode = PreviewView.ImplementationMode.COMPATIBLE
        }
    }

    DisposableEffect(lifecycleOwner, previewView) {
        val cameraProviderFuture = ProcessCameraProvider.getInstance(context)
        val listener = Runnable {
            try {
                val cameraProvider = cameraProviderFuture.get()
                val preview = Preview.Builder().build().also { previewUseCase ->
                    previewUseCase.surfaceProvider = previewView.surfaceProvider
                }
                val analysis = ImageAnalysis.Builder()
                    .setResolutionSelector(
                        ResolutionSelector.Builder()
                            .setResolutionStrategy(
                                ResolutionStrategy(
                                    Size(1280, 720),
                                    ResolutionStrategy.FALLBACK_RULE_CLOSEST_HIGHER_THEN_LOWER
                                )
                            )
                            .build()
                    )
                    .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                    .build()
                analysis.setAnalyzer(cameraExecutor) { image ->
                    decodeFrame(image, consumed) { payload ->
                        mainExecutor.execute { onPayload(payload) }
                    }
                }
                val selector = when {
                    cameraProvider.hasCamera(CameraSelector.DEFAULT_BACK_CAMERA) ->
                        CameraSelector.DEFAULT_BACK_CAMERA
                    cameraProvider.hasCamera(CameraSelector.DEFAULT_FRONT_CAMERA) ->
                        CameraSelector.DEFAULT_FRONT_CAMERA
                    else -> throw IllegalStateException("no camera")
                }
                cameraProvider.unbindAll()
                cameraProvider.bindToLifecycle(
                    lifecycleOwner,
                    selector,
                    preview,
                    analysis
                )
                cameraError = false
            } catch (_: Exception) {
                cameraError = true
            }
        }
        cameraProviderFuture.addListener(listener, mainExecutor)
        onDispose {
            consumed.set(true)
            runCatching { cameraProviderFuture.get().unbindAll() }
            cameraExecutor.shutdown()
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black)
    ) {
        AndroidView(
            modifier = Modifier.fillMaxSize(),
            factory = { previewView }
        )

        if (!cameraError) {
            Viewfinder()
        }

        DarkSystemBars()
        MacroidTheme(darkTheme = true) {
            Column(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .widthIn(max = MacroidSpacing.maxContentWidth)
                    .fillMaxWidth()
                    .navigationBarsPadding()
                    .padding(MacroidSpacing.hero),
                verticalArrangement = Arrangement.spacedBy(MacroidSpacing.hero),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Text(
                    text = if (cameraError) {
                        stringResource(R.string.pairing_scan_camera_unavailable)
                    } else {
                        scanHint ?: stringResource(R.string.pairing_scan_hint)
                    },
                    color = Color.White,
                    style = MaterialTheme.typography.bodyLarge,
                    textAlign = TextAlign.Center
                )
                MacroidButton(
                    text = stringResource(R.string.cancel),
                    onClick = onCancel,
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(Color.Black.copy(alpha = 0.5f), MaterialTheme.shapes.medium)
                )
            }
        }
    }
}

/** Dims everything but a rounded window, marked with four corner brackets. */
@Composable
private fun Viewfinder() {
    Canvas(
        Modifier
            .fillMaxSize()
            .graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }
    ) {
        val side = minOf(size.width, size.height) * 0.68f
        val radius = 32.dp.toPx()
        val left = (size.width - side) / 2
        val top = (size.height - side) / 2 - size.height * 0.05f
        drawRect(Color.Black.copy(alpha = 0.6f))
        drawRoundRect(
            color = Color.Transparent,
            topLeft = Offset(left, top),
            size = androidx.compose.ui.geometry.Size(side, side),
            cornerRadius = CornerRadius(radius),
            blendMode = BlendMode.Clear
        )
        val arm = 28.dp.toPx()
        val corner = Path().apply {
            moveTo(left, top + radius + arm)
            lineTo(left, top + radius)
            quadraticTo(left, top, left + radius, top)
            lineTo(left + radius + arm, top)
        }
        val center = Offset(left + side / 2, top + side / 2)
        repeat(4) { quarter ->
            rotate(quarter * 90f, center) {
                drawPath(corner, Color.White, style = Stroke(4.dp.toPx(), cap = StrokeCap.Round))
            }
        }
    }
}

private fun decodeFrame(
    image: ImageProxy,
    consumed: AtomicBoolean,
    onPayload: (String) -> Unit
) {
    try {
        if (consumed.get()) return
        val plane = image.planes.firstOrNull() ?: return
        val buffer = plane.buffer
        val bytes = ByteArray(buffer.remaining())
        buffer.get(bytes)
        val luminance = QrImageDecoder.copyLuminancePlane(
            width = image.width,
            height = image.height,
            rowStride = plane.rowStride,
            plane = bytes
        ) ?: return
        val text = QrImageDecoder.decode(
            width = image.width,
            height = image.height,
            luminance = luminance,
            rotationDegrees = image.imageInfo.rotationDegrees
        ) ?: return
        if (!PairingScreenPolicy.looksLikeMacroidPairingPayload(text)) return
        if (consumed.compareAndSet(false, true)) {
            onPayload(text)
        }
    } finally {
        image.close()
    }
}
