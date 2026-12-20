package dev.macroid.ui.screens

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.pm.ActivityInfo
import android.graphics.BitmapFactory
import android.view.WindowManager
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.Card
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.IntSize
import dev.macroid.R
import dev.macroid.protocol.ScreenControlStatus
import dev.macroid.protocol.ScreenPointer
import dev.macroid.protocol.ScreenStatus
import dev.macroid.screen.ScreenPointerMapper
import dev.macroid.screen.ScreenPointerMoveThrottle
import dev.macroid.service.ConnectionStatus
import dev.macroid.ui.MacroidUiState
import dev.macroid.ui.ScreenViewPolicy
import dev.macroid.ui.ScreenViewTransform
import dev.macroid.ui.theme.MacroidSpacing
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ScreenScreen(
    state: MacroidUiState,
    frameBytes: ByteArray?,
    onBack: () -> Unit,
    onPointer: (String, Double, Double, String) -> Unit = { _, _, _, _ -> },
    onKey: (String?, String?) -> Unit = { _, _ -> },
    onKeyboardDraftChange: (String) -> Unit = {}
) {
    val view = LocalView.current
    DisposableEffect(view) {
        val activity = view.context.findActivity()
        val window = activity?.window
        val previousOrientation = activity?.requestedOrientation
        window?.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        activity?.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_FULL_USER
        onDispose {
            window?.clearFlags(WindowManager.LayoutParams.FLAG_SECURE)
            if (previousOrientation != null) {
                activity.requestedOrientation = previousOrientation
            }
        }
    }

    val bitmap by produceState<ImageBitmap?>(null, state.screenFrameNonce, frameBytes) {
        value = withContext(Dispatchers.Default) {
            frameBytes?.let { bytes ->
                BitmapFactory.decodeByteArray(bytes, 0, bytes.size)?.asImageBitmap()
            }
        }
    }
    val image = bitmap
    val framesLive = ScreenViewPolicy.framesLive(
        hasDecodedFrame = image != null,
        streaming = state.screenStatus == ScreenStatus.STREAMING,
        reconnecting = state.screenReconnecting,
    )
    val controlReady = state.screenControlStatus == ScreenControlStatus.READY
    var scale by remember { mutableFloatStateOf(ScreenViewTransform.MIN_SCALE) }
    var offsetX by remember { mutableFloatStateOf(0f) }
    var offsetY by remember { mutableFloatStateOf(0f) }
    var viewSize by remember { mutableStateOf(IntSize.Zero) }
    var chromeVisible by remember { mutableStateOf(true) }
    var viewSize by remember { mutableStateOf(IntSize.Zero) }
    var lastPoint by remember { mutableStateOf<Pair<Double, Double>?>(null) }
    val moveThrottle = remember { ScreenPointerMoveThrottle() }

    LaunchedEffect(framesLive) {
        if (framesLive) {
            chromeVisible = false
        } else {
            chromeVisible = true
            scale = ScreenViewTransform.MIN_SCALE
            offsetX = 0f
            offsetY = 0f
        }
    }

    LaunchedEffect(viewSize, scale) {
        offsetX = ScreenViewTransform.clampOffset(scale, offsetX, viewSize.width.toFloat())
        offsetY = ScreenViewTransform.clampOffset(scale, offsetY, viewSize.height.toFloat())
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black)
            .onSizeChanged { viewSize = it }
    ) {
        if (framesLive && image != null) {
            Image(
                bitmap = image,
                contentDescription = stringResource(R.string.mac_screen_frame),
                modifier = Modifier
                    .fillMaxSize()
                    .onSizeChanged { viewSize = it }
                    .graphicsLayer {
                        scaleX = scale
                        scaleY = scale
                        translationX = offsetX
                        translationY = offsetY
                    }
                    .pointerInput(viewSize) {
                        detectTransformGestures { _, pan, zoom, _ ->
                            val nextScale = ScreenViewTransform.nextScale(scale, zoom)
                            scale = nextScale
                            offsetX = ScreenViewTransform.nextOffset(
                                nextScale,
                                offsetX,
                                pan.x,
                                viewSize.width.toFloat(),
                            )
                            offsetY = ScreenViewTransform.nextOffset(
                                nextScale,
                                offsetY,
                                pan.y,
                                viewSize.height.toFloat(),
                            )
                        }
                    }
                    .pointerInput(controlReady, state.screenFrameWidth, state.screenFrameHeight, viewSize, scale, offsetX, offsetY) {
                        detectTapGestures { offset ->
                            if (controlReady) {
                                mapTouch(offset, viewSize, state, scale, offsetX, offsetY)?.let { (x, y) ->
                                    lastPoint = x to y
                                    onPointer(ScreenPointer.CLICK, x, y, ScreenPointer.LEFT)
                                }
                            } else {
                                chromeVisible = !chromeVisible
                            }
                        }
                    }
                    .pointerInput(controlReady, state.screenFrameWidth, state.screenFrameHeight, viewSize, scale, offsetX, offsetY) {
                        if (!controlReady) return@pointerInput
                        detectDragGestures(
                            onDragStart = { offset ->
                                moveThrottle.reset()
                                mapTouch(offset, viewSize, state, scale, offsetX, offsetY)?.let { (x, y) ->
                                    lastPoint = x to y
                                    onPointer(ScreenPointer.DOWN, x, y, ScreenPointer.LEFT)
                                }
                            },
                            onDrag = { change, _ ->
                                mapTouch(change.position, viewSize, state, scale, offsetX, offsetY)?.let { (x, y) ->
                                    lastPoint = x to y
                                    moveThrottle.offer(x, y)?.let { (mx, my) ->
                                        onPointer(ScreenPointer.MOVE, mx, my, ScreenPointer.LEFT)
                                    }
                                }
                            },
                            onDragEnd = {
                                moveThrottle.flush()?.let { (x, y) ->
                                    lastPoint = x to y
                                    onPointer(ScreenPointer.MOVE, x, y, ScreenPointer.LEFT)
                                }
                                lastPoint?.let { (x, y) ->
                                    onPointer(ScreenPointer.UP, x, y, ScreenPointer.LEFT)
                                }
                                moveThrottle.reset()
                            },
                            onDragCancel = {
                                moveThrottle.flush()?.let { (x, y) ->
                                    lastPoint = x to y
                                    onPointer(ScreenPointer.MOVE, x, y, ScreenPointer.LEFT)
                                }
                                lastPoint?.let { (x, y) ->
                                    onPointer(ScreenPointer.UP, x, y, ScreenPointer.LEFT)
                                }
                                moveThrottle.reset()
                            }
                        )
                    },
                contentScale = ContentScale.Fit
            )
        } else {
            WaitingScreenBody(state = state, onBack = onBack)
        }

        if (framesLive && chromeVisible) {
            LiveChromeBar(
                onBack = onBack,
                status = if (controlReady) screenControlText(state) else screenStatusText(state)
            )
        } else if (framesLive) {
            IconButton(
                onClick = onBack,
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .statusBarsPadding()
                    .padding(MacroidSpacing.grid)
            ) {
                Icon(
                    imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                    contentDescription = stringResource(R.string.back),
                    tint = Color.White
                )
            }
        }

        if (framesLive && controlReady) {
            Box(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .background(Color.Black.copy(alpha = 0.82f))
                    .padding(MacroidSpacing.grid)
            ) {
                ScreenKeyboardBar(
                    draft = state.screenKeyboardDraft,
                    onDraftChange = onKeyboardDraftChange,
                    onKey = onKey,
                    onRightClick = {
                        lastPoint?.let { (x, y) ->
                            onPointer(ScreenPointer.CLICK, x, y, ScreenPointer.RIGHT)
                        }
                    }
                )
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun WaitingScreenBody(
    state: MacroidUiState,
    onBack: () -> Unit
) {
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.view_mac_screen)) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = stringResource(R.string.back)
                        )
                    }
                }
            )
        }
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .padding(MacroidSpacing.screen),
            verticalArrangement = Arrangement.spacedBy(MacroidSpacing.section)
        ) {
            ScreenStatusCard(state)
            ScreenControlCard(state)
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f)
                    .background(Color.Black),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = screenPlaceholder(state),
                    color = Color.White,
                    style = MaterialTheme.typography.bodyLarge,
                    modifier = Modifier.padding(MacroidSpacing.card)
                )
            }
        }
    }
}

@Composable
private fun LiveChromeBar(
    onBack: () -> Unit,
    status: String
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(Color.Black.copy(alpha = 0.72f))
            .statusBarsPadding()
            .padding(horizontal = MacroidSpacing.grid, vertical = MacroidSpacing.grid),
        verticalAlignment = Alignment.CenterVertically
    ) {
        IconButton(onClick = onBack) {
            Icon(
                imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                contentDescription = stringResource(R.string.back),
                tint = Color.White
            )
        }
        Text(
            text = status,
            color = Color.White,
            style = MaterialTheme.typography.bodyMedium,
            modifier = Modifier.padding(start = MacroidSpacing.grid)
        )
    }
}

private fun mapTouch(
    offset: Offset,
    viewSize: IntSize,
    state: MacroidUiState,
    scale: Float,
    translationX: Float,
    translationY: Float
): Pair<Double, Double>? {
    val width = state.screenFrameWidth ?: return null
    val height = state.screenFrameHeight ?: return null
    val (touchX, touchY) = ScreenPointerMapper.unapplyViewerTransform(
        touchX = offset.x,
        touchY = offset.y,
        viewWidth = viewSize.width.toFloat(),
        viewHeight = viewSize.height.toFloat(),
        scale = scale,
        translationX = translationX,
        translationY = translationY
    )
    return ScreenPointerMapper.mapFit(
        touchX = touchX,
        touchY = touchY,
        viewWidth = viewSize.width.toFloat(),
        viewHeight = viewSize.height.toFloat(),
        imageWidth = width,
        imageHeight = height
    )
}

private tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}

@Composable
private fun ScreenStatusCard(state: MacroidUiState) {
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(
            Modifier.padding(MacroidSpacing.card),
            verticalArrangement = Arrangement.spacedBy(MacroidSpacing.grid)
        ) {
            Text(stringResource(R.string.mac_screen_status), style = MaterialTheme.typography.titleMedium)
            Text(
                text = screenStatusText(state),
                style = MaterialTheme.typography.bodyMedium,
                color = if (state.screenStatus == ScreenStatus.PERMISSION_REQUIRED) {
                    MaterialTheme.colorScheme.error
                } else {
                    MaterialTheme.colorScheme.onSurfaceVariant
                }
            )
        }
    }
}

@Composable
private fun ScreenControlCard(state: MacroidUiState) {
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(
            Modifier.padding(MacroidSpacing.card),
            verticalArrangement = Arrangement.spacedBy(MacroidSpacing.grid)
        ) {
            Text(stringResource(R.string.mac_screen_control_status), style = MaterialTheme.typography.titleMedium)
            Text(
                text = screenControlText(state),
                style = MaterialTheme.typography.bodyMedium,
                color = if (
                    state.screenControlStatus == ScreenControlStatus.PERMISSION_REQUIRED ||
                    state.screenControlReason == "disabled_on_host"
                ) {
                    MaterialTheme.colorScheme.error
                } else {
                    MaterialTheme.colorScheme.onSurfaceVariant
                }
            )
        }
    }
}

@Composable
private fun ScreenKeyboardBar(
    draft: String,
    onDraftChange: (String) -> Unit,
    onKey: (String?, String?) -> Unit,
    onRightClick: () -> Unit
) {
    Column(verticalArrangement = Arrangement.spacedBy(MacroidSpacing.grid)) {
        OutlinedTextField(
            value = draft,
            onValueChange = onDraftChange,
            modifier = Modifier.fillMaxWidth(),
            label = { Text(stringResource(R.string.mac_screen_keyboard_hint)) },
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
            keyboardActions = KeyboardActions(onDone = { onKey("Enter", null) }),
            singleLine = true
        )
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(MacroidSpacing.grid)
        ) {
            OutlinedButton(onClick = { onKey("Escape", null) }) {
                Text(stringResource(R.string.mac_screen_key_escape))
            }
            OutlinedButton(onClick = { onKey("Tab", null) }) {
                Text(stringResource(R.string.mac_screen_key_tab))
            }
            OutlinedButton(onClick = { onKey("Backspace", null) }) {
                Text(stringResource(R.string.mac_screen_key_backspace))
            }
            OutlinedButton(onClick = { onKey("Enter", null) }) {
                Text(stringResource(R.string.mac_screen_key_enter))
            }
        }
        OutlinedButton(onClick = onRightClick, modifier = Modifier.fillMaxWidth()) {
            Text(stringResource(R.string.mac_screen_right_click))
        }
    }
}

@Composable
private fun screenStatusText(state: MacroidUiState): String {
    if (state.screenReconnecting) {
        return stringResource(R.string.mac_screen_reconnecting)
    }
    if (state.connection != ConnectionStatus.CONNECTED) {
        return stringResource(R.string.mac_screen_disconnected)
    }
    return when (state.screenStatus) {
        ScreenStatus.STREAMING -> stringResource(R.string.mac_screen_streaming)
        ScreenStatus.PERMISSION_REQUIRED -> stringResource(R.string.mac_screen_permission_required)
        ScreenStatus.UNAVAILABLE -> unavailableText(state.screenReason)
        ScreenStatus.ERROR -> stringResource(R.string.mac_screen_error)
        ScreenStatus.STOPPED -> stringResource(R.string.mac_screen_stopped)
        else -> stringResource(R.string.mac_screen_connecting)
    }
}

@Composable
private fun screenControlText(state: MacroidUiState): String {
    if (state.connection != ConnectionStatus.CONNECTED) {
        return stringResource(R.string.mac_screen_disconnected)
    }
    return when (state.screenControlStatus) {
        ScreenControlStatus.READY -> stringResource(R.string.mac_screen_control_ready)
        ScreenControlStatus.PERMISSION_REQUIRED -> stringResource(R.string.mac_screen_control_permission_required)
        ScreenControlStatus.UNAVAILABLE -> controlUnavailableText(state.screenControlReason)
        ScreenControlStatus.STOPPED -> stringResource(R.string.mac_screen_control_stopped)
        ScreenControlStatus.ERROR -> stringResource(R.string.mac_screen_control_unavailable)
        else -> stringResource(R.string.mac_screen_connecting)
    }
}

@Composable
private fun unavailableText(reason: String?): String {
    return if (reason == "disabled_on_host") {
        stringResource(R.string.mac_screen_disabled_on_host)
    } else {
        stringResource(R.string.mac_screen_unavailable)
    }
}

@Composable
private fun controlUnavailableText(reason: String?): String {
    return if (reason == "disabled_on_host") {
        stringResource(R.string.mac_screen_control_disabled_on_host)
    } else {
        stringResource(R.string.mac_screen_control_unavailable)
    }
}

@Composable
private fun screenPlaceholder(state: MacroidUiState): String = screenStatusText(state)
