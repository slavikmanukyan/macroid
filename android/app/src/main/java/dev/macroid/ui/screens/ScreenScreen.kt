package dev.macroid.ui.screens

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.pm.ActivityInfo
import android.graphics.BitmapFactory
import android.view.WindowManager
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.Card
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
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
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerInputChange
import androidx.compose.ui.input.pointer.PointerInputScope
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChanged
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.IntSize
import dev.macroid.R
import dev.macroid.protocol.ScreenControlStatus
import dev.macroid.protocol.ScreenKey
import dev.macroid.protocol.ScreenPointer
import dev.macroid.protocol.ScreenStatus
import dev.macroid.screen.ScreenPointerMapper
import dev.macroid.screen.ScreenPointerMoveThrottle
import dev.macroid.screen.ScreenScrollMapper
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
    onPointer: (
        action: String,
        x: Double,
        y: Double,
        button: String,
        clickCount: Int,
        deltaX: Double?,
        deltaY: Double?
    ) -> Unit = { _, _, _, _, _, _, _ -> },
    onKey: (String?, String?, List<String>) -> Unit = { _, _, _ -> },
    onKeyboardDraftChange: (String, List<String>) -> Unit = { _, _ -> },
    onControlEnabledChange: (Boolean) -> Unit = {},
    onPauseControl: () -> Unit = {},
    onResumeControl: () -> Unit = {},
    onRetryControl: () -> Unit = {}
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
    val controlReady = state.screenControlRequested &&
        !state.screenControlPaused &&
        state.screenControlStatus == ScreenControlStatus.READY
    var scale by remember { mutableFloatStateOf(ScreenViewTransform.MIN_SCALE) }
    var offsetX by remember { mutableFloatStateOf(0f) }
    var offsetY by remember { mutableFloatStateOf(0f) }
    var viewSize by remember { mutableStateOf(IntSize.Zero) }
    var chromeVisible by remember { mutableStateOf(true) }
    var lastPoint by remember { mutableStateOf<Pair<Double, Double>?>(null) }
    var shiftOn by remember { mutableStateOf(false) }
    var controlOn by remember { mutableStateOf(false) }
    var optionOn by remember { mutableStateOf(false) }
    var commandOn by remember { mutableStateOf(false) }
    val moveThrottle = remember { ScreenPointerMoveThrottle() }
    val modifiers = buildList {
        if (shiftOn) add(ScreenKey.SHIFT)
        if (controlOn) add(ScreenKey.CONTROL)
        if (optionOn) add(ScreenKey.OPTION)
        if (commandOn) add(ScreenKey.COMMAND)
    }
    val currentControlReady by rememberUpdatedState(controlReady)
    val currentScale by rememberUpdatedState(scale)
    val currentOffsetX by rememberUpdatedState(offsetX)
    val currentOffsetY by rememberUpdatedState(offsetY)
    val currentViewSize by rememberUpdatedState(viewSize)
    val currentState by rememberUpdatedState(state)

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
                    .pointerInput(Unit) {
                        detectTransformGestures { centroid, pan, zoom, _ ->
                            val pinching = ScreenScrollMapper.isPinch(zoom)
                            val zoomed = currentScale > ScreenViewTransform.MIN_SCALE + 0.01f
                            if (currentControlReady && !pinching && !zoomed) {
                                mapTouch(
                                    centroid,
                                    currentViewSize,
                                    currentState,
                                    currentScale,
                                    currentOffsetX,
                                    currentOffsetY
                                )?.let { (x, y) ->
                                    lastPoint = x to y
                                    ScreenScrollMapper.deltas(pan.x, pan.y)?.let { (dx, dy) ->
                                        onPointer(ScreenPointer.SCROLL, x, y, ScreenPointer.LEFT, 1, dx, dy)
                                    }
                                }
                            } else {
                                val nextScale = ScreenViewTransform.nextScale(currentScale, zoom)
                                scale = nextScale
                                offsetX = ScreenViewTransform.nextOffset(
                                    nextScale,
                                    currentOffsetX,
                                    pan.x,
                                    currentViewSize.width.toFloat(),
                                )
                                offsetY = ScreenViewTransform.nextOffset(
                                    nextScale,
                                    currentOffsetY,
                                    pan.y,
                                    currentViewSize.height.toFloat(),
                                )
                            }
                        }
                    }
                    .pointerInput(Unit) {
                        detectTapGestures(
                            onTap = { offset ->
                                if (currentControlReady) {
                                    mapTouch(
                                        offset,
                                        currentViewSize,
                                        currentState,
                                        currentScale,
                                        currentOffsetX,
                                        currentOffsetY
                                    )?.let { (x, y) ->
                                        lastPoint = x to y
                                        onPointer(ScreenPointer.CLICK, x, y, ScreenPointer.LEFT, 1, null, null)
                                    }
                                } else {
                                    chromeVisible = !chromeVisible
                                }
                            },
                            onDoubleTap = { offset ->
                                if (!currentControlReady) return@detectTapGestures
                                mapTouch(
                                    offset,
                                    currentViewSize,
                                    currentState,
                                    currentScale,
                                    currentOffsetX,
                                    currentOffsetY
                                )?.let { (x, y) ->
                                    lastPoint = x to y
                                    onPointer(ScreenPointer.CLICK, x, y, ScreenPointer.LEFT, 2, null, null)
                                }
                            },
                            onLongPress = { offset ->
                                if (!currentControlReady) return@detectTapGestures
                                mapTouch(
                                    offset,
                                    currentViewSize,
                                    currentState,
                                    currentScale,
                                    currentOffsetX,
                                    currentOffsetY
                                )?.let { (x, y) ->
                                    lastPoint = x to y
                                    onPointer(ScreenPointer.CLICK, x, y, ScreenPointer.RIGHT, 1, null, null)
                                }
                            }
                        )
                    }
                    .pointerInput(Unit) {
                        detectSingleFingerDragGestures(
                            onDragStart = { offset ->
                                if (!currentControlReady) return@detectSingleFingerDragGestures
                                moveThrottle.reset()
                                mapTouch(
                                    offset,
                                    currentViewSize,
                                    currentState,
                                    currentScale,
                                    currentOffsetX,
                                    currentOffsetY
                                )?.let { (x, y) ->
                                    lastPoint = x to y
                                    onPointer(ScreenPointer.DOWN, x, y, ScreenPointer.LEFT, 1, null, null)
                                }
                            },
                            onDrag = { change ->
                                if (!currentControlReady) return@detectSingleFingerDragGestures
                                mapTouch(
                                    change.position,
                                    currentViewSize,
                                    currentState,
                                    currentScale,
                                    currentOffsetX,
                                    currentOffsetY
                                )?.let { (x, y) ->
                                    lastPoint = x to y
                                    moveThrottle.offer(x, y)?.let { (mx, my) ->
                                        onPointer(ScreenPointer.MOVE, mx, my, ScreenPointer.LEFT, 1, null, null)
                                    }
                                }
                            },
                            onDragEnd = {
                                if (!currentControlReady) return@detectSingleFingerDragGestures
                                moveThrottle.flush()?.let { (x, y) ->
                                    lastPoint = x to y
                                    onPointer(ScreenPointer.MOVE, x, y, ScreenPointer.LEFT, 1, null, null)
                                }
                                lastPoint?.let { (x, y) ->
                                    onPointer(ScreenPointer.UP, x, y, ScreenPointer.LEFT, 1, null, null)
                                }
                                moveThrottle.reset()
                            },
                            onDragCancel = {
                                if (!currentControlReady) return@detectSingleFingerDragGestures
                                moveThrottle.flush()?.let { (x, y) ->
                                    lastPoint = x to y
                                    onPointer(ScreenPointer.MOVE, x, y, ScreenPointer.LEFT, 1, null, null)
                                }
                                lastPoint?.let { (x, y) ->
                                    onPointer(ScreenPointer.UP, x, y, ScreenPointer.LEFT, 1, null, null)
                                }
                                moveThrottle.reset()
                            }
                        )
                    },
                contentScale = ContentScale.Fit
            )
        } else {
            WaitingScreenBody(
                state = state,
                onBack = onBack,
                onControlEnabledChange = onControlEnabledChange,
                onPauseControl = onPauseControl,
                onResumeControl = onResumeControl,
                onRetryControl = onRetryControl
            )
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

        if (framesLive) {
            Box(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .background(Color.Black.copy(alpha = 0.82f))
                    .padding(MacroidSpacing.grid)
            ) {
                ScreenControlBar(
                    state = state,
                    controlReady = controlReady,
                    draft = state.screenKeyboardDraft,
                    shiftOn = shiftOn,
                    controlOn = controlOn,
                    optionOn = optionOn,
                    commandOn = commandOn,
                    onShiftChange = { shiftOn = it },
                    onControlChange = { controlOn = it },
                    onOptionChange = { optionOn = it },
                    onCommandChange = { commandOn = it },
                    onControlEnabledChange = onControlEnabledChange,
                    onPauseControl = onPauseControl,
                    onResumeControl = onResumeControl,
                    onRetryControl = onRetryControl,
                    onDraftChange = { onKeyboardDraftChange(it, modifiers) },
                    onKey = { key, text -> onKey(key, text, modifiers) },
                    onRightClick = {
                        lastPoint?.let { (x, y) ->
                            onPointer(ScreenPointer.CLICK, x, y, ScreenPointer.RIGHT, 1, null, null)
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
    onBack: () -> Unit,
    onControlEnabledChange: (Boolean) -> Unit,
    onPauseControl: () -> Unit,
    onResumeControl: () -> Unit,
    onRetryControl: () -> Unit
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
            ScreenControlCard(
                state = state,
                onControlEnabledChange = onControlEnabledChange,
                onPauseControl = onPauseControl,
                onResumeControl = onResumeControl,
                onRetryControl = onRetryControl
            )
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

private suspend fun PointerInputScope.detectSingleFingerDragGestures(
    onDragStart: (Offset) -> Unit,
    onDrag: (PointerInputChange) -> Unit,
    onDragEnd: () -> Unit,
    onDragCancel: () -> Unit
) {
    awaitEachGesture {
        val down = awaitFirstDown(requireUnconsumed = false)
        var dragging = false
        var cancelled = false
        var accumulated = Offset.Zero
        val touchSlop = viewConfiguration.touchSlop
        while (true) {
            val event = awaitPointerEvent()
            if (event.changes.count { it.pressed } > 1) {
                cancelled = true
                break
            }
            val change = event.changes.firstOrNull { it.id == down.id }
            if (change == null) {
                cancelled = true
                break
            }
            if (!change.pressed) {
                break
            }
            val delta = change.position - change.previousPosition
            if (!dragging) {
                accumulated += delta
                if (accumulated.getDistance() > touchSlop) {
                    dragging = true
                    onDragStart(down.position)
                    onDrag(change)
                    change.consume()
                }
            } else if (change.positionChanged()) {
                onDrag(change)
                change.consume()
            }
        }
        if (dragging) {
            if (cancelled) onDragCancel() else onDragEnd()
        }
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
private fun ScreenControlCard(
    state: MacroidUiState,
    onControlEnabledChange: (Boolean) -> Unit,
    onPauseControl: () -> Unit,
    onResumeControl: () -> Unit,
    onRetryControl: () -> Unit
) {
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
            ScreenControlActions(
                state = state,
                onControlEnabledChange = onControlEnabledChange,
                onPauseControl = onPauseControl,
                onResumeControl = onResumeControl,
                onRetryControl = onRetryControl
            )
        }
    }
}

@Composable
private fun ScreenControlBar(
    state: MacroidUiState,
    controlReady: Boolean,
    draft: String,
    shiftOn: Boolean,
    controlOn: Boolean,
    optionOn: Boolean,
    commandOn: Boolean,
    onShiftChange: (Boolean) -> Unit,
    onControlChange: (Boolean) -> Unit,
    onOptionChange: (Boolean) -> Unit,
    onCommandChange: (Boolean) -> Unit,
    onControlEnabledChange: (Boolean) -> Unit,
    onPauseControl: () -> Unit,
    onResumeControl: () -> Unit,
    onRetryControl: () -> Unit,
    onDraftChange: (String) -> Unit,
    onKey: (String?, String?) -> Unit,
    onRightClick: () -> Unit
) {
    Column(
        modifier = Modifier.verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(MacroidSpacing.grid)
    ) {
        ScreenControlActions(
            state = state,
            onControlEnabledChange = onControlEnabledChange,
            onPauseControl = onPauseControl,
            onResumeControl = onResumeControl,
            onRetryControl = onRetryControl,
            lightText = true
        )
        if (state.screenControlRequested) {
            Text(
                text = screenControlText(state),
                color = Color.White,
                style = MaterialTheme.typography.bodySmall
            )
        }
        if (controlReady) {
            ScreenKeyboardBar(
                draft = draft,
                shiftOn = shiftOn,
                controlOn = controlOn,
                optionOn = optionOn,
                commandOn = commandOn,
                onShiftChange = onShiftChange,
                onControlChange = onControlChange,
                onOptionChange = onOptionChange,
                onCommandChange = onCommandChange,
                onDraftChange = onDraftChange,
                onKey = onKey,
                onRightClick = onRightClick
            )
        }
    }
}

@Composable
private fun ScreenControlActions(
    state: MacroidUiState,
    onControlEnabledChange: (Boolean) -> Unit,
    onPauseControl: () -> Unit,
    onResumeControl: () -> Unit,
    onRetryControl: () -> Unit,
    lightText: Boolean = false
) {
    val labelColor = if (lightText) Color.White else MaterialTheme.colorScheme.onSurface
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(MacroidSpacing.grid)
    ) {
        Text(
            text = stringResource(R.string.mac_screen_control_switch),
            color = labelColor,
            modifier = Modifier.weight(1f)
        )
        Switch(
            checked = state.screenControlRequested,
            onCheckedChange = onControlEnabledChange
        )
    }
    if (state.screenControlRequested && !state.screenControlPaused) {
        OutlinedButton(onClick = onPauseControl, modifier = Modifier.fillMaxWidth()) {
            Text(stringResource(R.string.mac_screen_control_pause))
        }
    }
    if (state.screenControlRequested && state.screenControlPaused) {
        OutlinedButton(onClick = onResumeControl, modifier = Modifier.fillMaxWidth()) {
            Text(stringResource(R.string.mac_screen_control_resume))
        }
    }
    if (
        state.screenControlRequested &&
        !state.screenControlPaused &&
        state.screenControlStatus == ScreenControlStatus.PERMISSION_REQUIRED
    ) {
        OutlinedButton(onClick = onRetryControl, modifier = Modifier.fillMaxWidth()) {
            Text(stringResource(R.string.mac_screen_control_retry))
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ScreenKeyboardBar(
    draft: String,
    shiftOn: Boolean,
    controlOn: Boolean,
    optionOn: Boolean,
    commandOn: Boolean,
    onShiftChange: (Boolean) -> Unit,
    onControlChange: (Boolean) -> Unit,
    onOptionChange: (Boolean) -> Unit,
    onCommandChange: (Boolean) -> Unit,
    onDraftChange: (String) -> Unit,
    onKey: (String?, String?) -> Unit,
    onRightClick: () -> Unit
) {
    Column(verticalArrangement = Arrangement.spacedBy(MacroidSpacing.grid)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(MacroidSpacing.grid)
        ) {
            FilterChip(
                selected = commandOn,
                onClick = { onCommandChange(!commandOn) },
                label = { Text(stringResource(R.string.mac_screen_key_command)) }
            )
            FilterChip(
                selected = optionOn,
                onClick = { onOptionChange(!optionOn) },
                label = { Text(stringResource(R.string.mac_screen_key_option)) }
            )
            FilterChip(
                selected = controlOn,
                onClick = { onControlChange(!controlOn) },
                label = { Text(stringResource(R.string.mac_screen_key_control)) }
            )
            FilterChip(
                selected = shiftOn,
                onClick = { onShiftChange(!shiftOn) },
                label = { Text(stringResource(R.string.mac_screen_key_shift)) }
            )
        }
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
    if (!state.screenControlRequested) {
        return stringResource(R.string.mac_screen_control_look_only)
    }
    if (state.screenControlPaused) {
        return stringResource(R.string.mac_screen_control_paused)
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
