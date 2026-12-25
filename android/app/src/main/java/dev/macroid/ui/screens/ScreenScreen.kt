package dev.macroid.ui.screens

import android.content.pm.ActivityInfo
import android.graphics.BitmapFactory
import android.view.WindowManager
import androidx.activity.compose.BackHandler
import androidx.annotation.StringRes
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.displayCutoutPadding
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.isImeVisible
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.DesktopAccessDisabled
import androidx.compose.material.icons.outlined.Keyboard
import androidx.compose.material.icons.outlined.KeyboardHide
import androidx.compose.material.icons.outlined.TouchApp
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import dev.macroid.R
import dev.macroid.protocol.ScreenControlStatus
import dev.macroid.protocol.ScreenKey
import dev.macroid.protocol.ScreenPointer
import dev.macroid.protocol.ScreenStatus
import dev.macroid.screen.ScreenClickCounter
import dev.macroid.screen.ScreenKeyboardInput
import dev.macroid.screen.ScreenKeystroke
import dev.macroid.screen.ScreenPointerMotion
import dev.macroid.screen.ScreenPointerMoveThrottle
import dev.macroid.screen.ScreenScrollMapper
import dev.macroid.service.ConnectionStatus
import dev.macroid.ui.MacroidUiState
import dev.macroid.ui.ScreenViewPolicy
import dev.macroid.ui.ScreenViewTransform
import dev.macroid.ui.theme.MacroidSpacing
import dev.macroid.ui.theme.MacroidTheme
import dev.macroid.ui.theme.macroid
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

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
    onControlEnabledChange: (Boolean) -> Unit = {},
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
        state.screenControlStatus == ScreenControlStatus.READY
    if (!framesLive || image == null) {
        WaitingScreenBody(
            state = state,
            onBack = onBack,
            onControlEnabledChange = onControlEnabledChange,
            onRetryControl = onRetryControl
        )
        return
    }
    DarkSystemBars()
    MacroidTheme(darkTheme = true) {
        LiveScreen(
            image = image,
            state = state,
            controlReady = controlReady,
            onBack = onBack,
            onPointer = onPointer,
            onKey = onKey,
            onControlEnabledChange = onControlEnabledChange,
            onRetryControl = onRetryControl
        )
    }
}

/** What part of the Mac screen is showing, and where the pointer is on it. */
@Stable
private class Viewport {
    var view by mutableStateOf(IntSize.Zero)
    var frame by mutableStateOf(IntSize.Zero)
    var scale by mutableFloatStateOf(ScreenViewTransform.MIN_SCALE)
        private set
    var offset by mutableStateOf(Offset.Zero)
        private set
    var pointer by mutableStateOf(Offset(0.5f, 0.5f))
        private set

    /** Set while controlling: the view follows the pointer and keeps it clear of the controls. */
    var insets: ControlInsets? = null

    private val fit
        get() = ScreenViewTransform.fitSize(view.width.toFloat(), view.height.toFloat(), frame.width, frame.height)
    private val drawnWidth get() = fit.first * scale
    private val drawnHeight get() = fit.second * scale

    val pointerInView: Offset
        get() = Offset(
            ScreenViewTransform.toView(pointer.x, offset.x, drawnWidth, view.width.toFloat()),
            ScreenViewTransform.toView(pointer.y, offset.y, drawnHeight, view.height.toFloat())
        )

    fun startControl(insets: ControlInsets) {
        this.insets = insets
        scale = maxOf(scale, ScreenViewTransform.controlScale(fit.second, view.height.toFloat()))
        settle()
    }

    fun stopControl() {
        insets = null
        settle()
    }

    fun movePointer(delta: Offset) {
        pointer = Offset(
            ScreenPointerMotion.move(pointer.x, delta.x, drawnWidth),
            ScreenPointerMotion.move(pointer.y, delta.y, drawnHeight)
        )
        settle()
    }

    fun zoom(centroid: Offset, factor: Float) {
        val next = ScreenViewTransform.nextScale(scale, factor)
        val ratio = next / scale
        scale = next
        offset = Offset(
            ScreenViewTransform.zoomOffset(offset.x, centroid.x - view.width / 2f, ratio),
            ScreenViewTransform.zoomOffset(offset.y, centroid.y - view.height / 2f, ratio)
        )
        settle()
    }

    fun pan(delta: Offset) {
        offset += delta
        settle()
    }

    fun settle() {
        val width = view.width.toFloat()
        val height = view.height.toFloat()
        val insets = insets
        offset = if (insets == null) {
            Offset(
                ScreenViewTransform.clampOffset(offset.x, drawnWidth, width),
                ScreenViewTransform.clampOffset(offset.y, drawnHeight, height)
            )
        } else {
            Offset(
                ScreenViewTransform.follow(offset.x, pointer.x, drawnWidth, width, insets.side, insets.side),
                ScreenViewTransform.follow(
                    offset.y, pointer.y, drawnHeight, height, insets.top, insets.bottom
                )
            )
        }
    }
}

private data class ControlInsets(val top: Float, val bottom: Float, val side: Float)

@Composable
private fun LiveScreen(
    image: ImageBitmap,
    state: MacroidUiState,
    controlReady: Boolean,
    onBack: () -> Unit,
    onPointer: (String, Double, Double, String, Int, Double?, Double?) -> Unit,
    onKey: (String?, String?, List<String>) -> Unit,
    onControlEnabledChange: (Boolean) -> Unit,
    onRetryControl: () -> Unit
) {
    val viewport = remember { Viewport() }
    val density = LocalDensity.current
    val haptics = LocalHapticFeedback.current
    val sendPointer by rememberUpdatedState(onPointer)
    var chromeVisible by remember { mutableStateOf(true) }
    var keyboardOpen by remember { mutableStateOf(false) }
    var pressing by remember { mutableStateOf(false) }
    var showTips by rememberSaveable { mutableStateOf(true) }

    LaunchedEffect(image.width, image.height, viewport.view) {
        viewport.frame = IntSize(image.width, image.height)
        viewport.settle()
    }
    LaunchedEffect(controlReady, viewport.view == IntSize.Zero) {
        if (viewport.view == IntSize.Zero) return@LaunchedEffect
        if (controlReady) {
            chromeVisible = true
            viewport.startControl(
                with(density) { ControlInsets(top = 96.dp.toPx(), bottom = 112.dp.toPx(), side = 32.dp.toPx()) }
            )
            delay(TIPS_MS)
            showTips = false
        } else {
            keyboardOpen = false
            viewport.stopControl()
        }
    }

    val trackpad = remember(density) {
        PointerSender(
            viewport = viewport,
            density = density.density,
            send = { action, button, clicks, dx, dy ->
                val point = viewport.pointer
                sendPointer(action, point.x.toDouble(), point.y.toDouble(), button, clicks, dx, dy)
            },
            onPressingChange = { pressing = it },
            onHeld = { haptics.performHapticFeedback(HapticFeedbackType.LongPress) }
        )
    }
    val clickLabel = stringResource(R.string.mac_screen_click)
    val rightClickLabel = stringResource(R.string.mac_screen_right_click)

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black)
            .imePadding()
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .clipToBounds()
                .onSizeChanged {
                    viewport.view = it
                    viewport.settle()
                }
                .pointerInput(controlReady, trackpad) {
                    if (controlReady) {
                        detectTrackpadGestures(trackpad)
                    } else {
                        detectTransformGestures { centroid, pan, zoom, _ ->
                            viewport.zoom(centroid, zoom)
                            viewport.pan(pan)
                        }
                    }
                }
                .then(
                    if (controlReady) {
                        Modifier.semantics {
                            customActions = listOf(
                                CustomAccessibilityAction(clickLabel) { trackpad.click(); true },
                                CustomAccessibilityAction(rightClickLabel) { trackpad.onRightClick(); true }
                            )
                        }
                    } else {
                        Modifier.pointerInput(Unit) {
                            detectTapGestures { chromeVisible = !chromeVisible }
                        }
                    }
                )
        ) {
            Image(
                bitmap = image,
                contentDescription = stringResource(R.string.mac_screen_frame),
                modifier = Modifier
                    .fillMaxSize()
                    .graphicsLayer {
                        scaleX = viewport.scale
                        scaleY = viewport.scale
                        translationX = viewport.offset.x
                        translationY = viewport.offset.y
                    },
                contentScale = ContentScale.Fit
            )
            if (controlReady) PointerRing(viewport, pressing)
        }

        AnimatedVisibility(chromeVisible, enter = fadeIn(), exit = fadeOut()) {
            Box(
                Modifier
                    .statusBarsPadding()
                    .displayCutoutPadding()
                    .padding(MacroidSpacing.stack)
                    .background(ChromeFill, CircleShape)
            ) { BackButton(onBack) }
        }

        Column(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth(),
            // In landscape the middle of the bottom edge is the Dock, so stay out of its way.
            horizontalAlignment = if (viewport.view.width > viewport.view.height) {
                Alignment.End
            } else {
                Alignment.CenterHorizontally
            }
        ) {
            AnimatedVisibility(controlReady && showTips && !keyboardOpen, enter = fadeIn(), exit = fadeOut()) {
                ControlTips(onDismiss = { showTips = false })
            }
            when {
                controlReady && keyboardOpen -> KeyboardStrip(onKey = onKey, onClose = { keyboardOpen = false })
                chromeVisible -> ControlPill(
                    state = state,
                    controlReady = controlReady,
                    onStart = { onControlEnabledChange(true) },
                    onStop = { onControlEnabledChange(false) },
                    onRetry = onRetryControl,
                    onKeyboard = {
                        showTips = false
                        keyboardOpen = true
                    }
                )
            }
        }
    }
}

/** Sends what the fingers do as pointer events at the pointer's position. */
private class PointerSender(
    private val viewport: Viewport,
    private val density: Float,
    private val send: (action: String, button: String, clicks: Int, dx: Double?, dy: Double?) -> Unit,
    private val onPressingChange: (Boolean) -> Unit,
    private val onHeld: () -> Unit
) : TrackpadListener {
    private val throttle = ScreenPointerMoveThrottle()
    private val scroll = ScreenScrollMapper(pixelsPerLine = SCROLL_DP_PER_LINE * density)
    private val clicks = ScreenClickCounter(windowMs = 350)

    override fun onMove(delta: Offset, elapsedMs: Long) {
        clicks.reset()
        viewport.movePointer(delta * ScreenPointerMotion.gain(delta.getDistance() / density, elapsedMs))
        val point = viewport.pointer
        if (throttle.offer(point.x.toDouble(), point.y.toDouble()) != null) move()
    }

    override fun onMoveEnd() {
        if (throttle.flush() != null) move()
    }

    override fun onTap(uptimeMs: Long) = click(clicks.next(uptimeMs))

    fun click(count: Int = 1) = send(ScreenPointer.CLICK, ScreenPointer.LEFT, count, null, null)

    override fun onHold() {
        onPressingChange(true)
        onHeld()
    }

    override fun onRightClick() {
        clicks.reset()
        send(ScreenPointer.CLICK, ScreenPointer.RIGHT, 1, null, null)
    }

    override fun onDragStart() = send(ScreenPointer.DOWN, ScreenPointer.LEFT, 1, null, null)

    override fun onDragEnd() {
        onMoveEnd()
        send(ScreenPointer.UP, ScreenPointer.LEFT, 1, null, null)
    }

    override fun onScroll(pan: Offset) {
        scroll.offer(pan.x, pan.y)?.let { (dx, dy) ->
            send(ScreenPointer.SCROLL, ScreenPointer.LEFT, 1, dx, dy)
        }
    }

    override fun onZoom(centroid: Offset, factor: Float) = viewport.zoom(centroid, factor)

    override fun onGestureEnd() {
        throttle.reset()
        scroll.reset()
        onPressingChange(false)
    }

    private fun move() = send(ScreenPointer.MOVE, ScreenPointer.LEFT, 1, null, null)
}

/**
 * Marks where a click will land. The Mac's own cursor is in the picture but arrives a few
 * frames late; this ring keeps up with the finger.
 */
@Composable
private fun PointerRing(viewport: Viewport, pressing: Boolean) {
    val radius by animateDpAsState(if (pressing) 17.dp else 11.dp, label = "ring")
    Canvas(Modifier.fillMaxSize()) {
        val center = viewport.pointerInView
        if (pressing) drawCircle(Color.White.copy(alpha = 0.35f), radius.toPx(), center)
        drawCircle(Color.Black.copy(alpha = 0.55f), radius.toPx(), center, style = Stroke(4.5.dp.toPx()))
        drawCircle(Color.White, radius.toPx(), center, style = Stroke(2.dp.toPx()))
        drawCircle(Color.Black.copy(alpha = 0.55f), 3.dp.toPx(), center)
        drawCircle(Color.White, 2.dp.toPx(), center)
    }
}

@Composable
private fun ControlTips(onDismiss: () -> Unit) {
    Column(
        modifier = Modifier
            .padding(horizontal = MacroidSpacing.screen)
            .clip(MaterialTheme.shapes.large)
            .background(ChromeFill)
            .clickable(onClick = onDismiss)
            .padding(horizontal = MacroidSpacing.card, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        listOf(
            R.string.mac_screen_tip_move to R.string.mac_screen_tip_move_does,
            R.string.mac_screen_tip_tap to R.string.mac_screen_tip_tap_does,
            R.string.mac_screen_tip_hold to R.string.mac_screen_tip_hold_does,
            R.string.mac_screen_tip_drag to R.string.mac_screen_tip_drag_does,
            R.string.mac_screen_tip_two to R.string.mac_screen_tip_two_does
        ).forEach { (gesture, result) ->
            Row(horizontalArrangement = Arrangement.spacedBy(MacroidSpacing.stack)) {
                Text(
                    stringResource(gesture),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.width(112.dp)
                )
                Text(
                    stringResource(result),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}

/** One pill: start control, or while controlling, the keyboard and the way out. */
@Composable
private fun ControlPill(
    state: MacroidUiState,
    controlReady: Boolean,
    onStart: () -> Unit,
    onStop: () -> Unit,
    onRetry: () -> Unit,
    onKeyboard: () -> Unit
) {
    if (!state.screenControlRequested) {
        MacroidButton(
            text = stringResource(R.string.mac_screen_control_short),
            onClick = onStart,
            kind = ButtonKind.PRIMARY,
            icon = Icons.Outlined.TouchApp,
            modifier = Modifier
                .navigationBarsPadding()
                .padding(MacroidSpacing.section)
        )
        return
    }
    Column(
        modifier = Modifier
            .navigationBarsPadding()
            .padding(MacroidSpacing.section)
            .widthIn(max = 420.dp)
            .background(ChromeFill, RoundedCornerShape(20.dp))
            .padding(6.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        if (!controlReady) {
            Text(
                text = screenControlText(state),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
                modifier = Modifier.padding(horizontal = MacroidSpacing.stack, vertical = 10.dp)
            )
        }
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            if (controlReady) {
                MacroidButton(
                    text = stringResource(R.string.mac_screen_keyboard),
                    onClick = onKeyboard,
                    icon = Icons.Outlined.Keyboard
                )
            } else if (state.screenControlStatus == ScreenControlStatus.PERMISSION_REQUIRED) {
                MacroidButton(
                    text = stringResource(R.string.mac_screen_control_retry),
                    onClick = onRetry,
                    kind = ButtonKind.PRIMARY
                )
            }
            MacroidButton(
                text = stringResource(R.string.mac_screen_control_stop),
                onClick = onStop,
                kind = ButtonKind.LINK
            )
        }
    }
}

/**
 * The phone's own keyboard does the typing. This strip only adds what it lacks, and a modifier
 * lets go after one press so the next tap is never an accidental shortcut.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun KeyboardStrip(
    onKey: (String?, String?, List<String>) -> Unit,
    onClose: () -> Unit
) {
    var modifiers by remember { mutableStateOf(emptyList<String>()) }
    var field by remember { mutableStateOf(emptyField()) }
    val focus = remember { FocusRequester() }
    val keyboard = LocalSoftwareKeyboardController.current
    val imeVisible = WindowInsets.isImeVisible
    var wasVisible by remember { mutableStateOf(false) }
    val press = { stroke: ScreenKeystroke -> onKey(stroke.key, stroke.text, stroke.modifiers) }
    val named = { key: String ->
        press(ScreenKeystroke(key = key, modifiers = modifiers))
        modifiers = emptyList()
    }

    LaunchedEffect(Unit) {
        focus.requestFocus()
        keyboard?.show()
    }
    BackHandler(onBack = onClose)
    // Closing the keyboard the usual way closes the strip with it.
    LaunchedEffect(imeVisible) {
        if (wasVisible && !imeVisible) onClose()
        wasVisible = imeVisible
    }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(ChromeFill)
            .navigationBarsPadding()
            .padding(vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        val description = stringResource(R.string.mac_screen_keyboard_hint)
        BasicTextField(
            value = field,
            onValueChange = { next ->
                val strokes = ScreenKeyboardInput.strokes(field.text, next.text, modifiers)
                field = if (ScreenKeyboardInput.shouldReset(next.text)) emptyField() else next
                strokes.forEach(press)
                if (strokes.isNotEmpty()) modifiers = emptyList()
            },
            modifier = Modifier
                .size(1.dp)
                .alpha(0f)
                .focusRequester(focus)
                .semantics { contentDescription = description },
            keyboardOptions = KeyboardOptions(
                capitalization = KeyboardCapitalization.None,
                autoCorrectEnabled = false,
                imeAction = ImeAction.None
            )
        )
        Row(
            modifier = Modifier
                .weight(1f)
                .horizontalScroll(rememberScrollState())
                .padding(horizontal = MacroidSpacing.grid),
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            KeyCap("esc", R.string.mac_screen_key_escape) { named("Escape") }
            KeyCap("tab", R.string.mac_screen_key_tab) { named("Tab") }
            listOf(
                Triple("⌘", R.string.mac_screen_key_command, ScreenKey.COMMAND),
                Triple("⇧", R.string.mac_screen_key_shift, ScreenKey.SHIFT),
                Triple("⌥", R.string.mac_screen_key_option, ScreenKey.OPTION),
                Triple("⌃", R.string.mac_screen_key_control, ScreenKey.CONTROL)
            ).forEach { (symbol, label, modifier) ->
                KeyCap(symbol, label, selected = modifier in modifiers) {
                    modifiers = if (modifier in modifiers) modifiers - modifier else modifiers + modifier
                }
            }
            KeyCap("←", R.string.mac_screen_key_left) { named("ArrowLeft") }
            KeyCap("↓", R.string.mac_screen_key_down) { named("ArrowDown") }
            KeyCap("↑", R.string.mac_screen_key_up) { named("ArrowUp") }
            KeyCap("→", R.string.mac_screen_key_right) { named("ArrowRight") }
        }
        IconButton(
            onClick = {
                keyboard?.hide()
                onClose()
            }
        ) {
            Icon(
                Icons.Outlined.KeyboardHide,
                contentDescription = stringResource(R.string.mac_screen_keyboard_hide)
            )
        }
    }
}

private fun emptyField() = TextFieldValue(
    ScreenKeyboardInput.ANCHOR,
    TextRange(ScreenKeyboardInput.ANCHOR.length)
)

/** Modifiers pass [selected] and latch for one press; the rest fire straight away. */
@Composable
private fun KeyCap(
    symbol: String,
    @StringRes label: Int,
    selected: Boolean? = null,
    onClick: () -> Unit
) {
    val description = stringResource(label)
    val on = selected == true
    Box(
        modifier = Modifier
            .semantics(mergeDescendants = true) {
                contentDescription = description
                if (selected != null) this.selected = selected
            }
            .pressable(true, MaterialTheme.shapes.small, Role.Button, onClick)
            .background(if (on) MaterialTheme.colorScheme.primary else MaterialTheme.macroid.controlFill)
            .height(44.dp)
            .widthIn(min = 46.dp)
            .padding(horizontal = 10.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            symbol,
            style = MaterialTheme.typography.labelLarge,
            color = if (on) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface,
            maxLines = 1,
            modifier = Modifier.clearAndSetSemantics {}
        )
    }
}

private val ChromeFill = Color(0xE61A1A1A)
private const val TIPS_MS = 9_000L
private const val SCROLL_DP_PER_LINE = 8f

@Composable
private fun WaitingScreenBody(
    state: MacroidUiState,
    onBack: () -> Unit,
    onControlEnabledChange: (Boolean) -> Unit,
    onRetryControl: () -> Unit
) {
    val needsMac = state.screenStatus == ScreenStatus.PERMISSION_REQUIRED ||
        state.screenStatus == ScreenStatus.UNAVAILABLE ||
        state.screenStatus == ScreenStatus.ERROR
    val waiting = state.screenReconnecting ||
        (state.connection == ConnectionStatus.CONNECTED && !needsMac && state.screenStatus != ScreenStatus.STOPPED)
    MacroidPage(title = stringResource(R.string.view_mac_screen), onBack = onBack) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(16f / 10f)
                .background(MaterialTheme.colorScheme.surfaceContainerLow, MaterialTheme.shapes.large)
                .padding(MacroidSpacing.hero),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(MacroidSpacing.section, Alignment.CenterVertically)
        ) {
            if (waiting) {
                CircularProgressIndicator(
                    modifier = Modifier.size(28.dp),
                    strokeWidth = 3.dp,
                    trackColor = MaterialTheme.macroid.controlFill
                )
            } else {
                Icon(
                    imageVector = Icons.Outlined.DesktopAccessDisabled,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(32.dp)
                )
            }
            Text(
                text = screenStatusText(state),
                style = MaterialTheme.typography.bodyMedium,
                color = if (needsMac) {
                    MaterialTheme.colorScheme.onSurface
                } else {
                    MaterialTheme.colorScheme.onSurfaceVariant
                },
                textAlign = TextAlign.Center
            )
        }
        MacroidGroup {
            MacroidSwitchRow(
                title = stringResource(R.string.mac_screen_control_short),
                subtitle = screenControlText(state),
                icon = Icons.Outlined.TouchApp,
                checked = state.screenControlRequested,
                onCheckedChange = onControlEnabledChange
            )
            if (state.screenControlRequested &&
                state.screenControlStatus == ScreenControlStatus.PERMISSION_REQUIRED
            ) {
                MacroidButton(
                    text = stringResource(R.string.mac_screen_control_retry),
                    onClick = onRetryControl,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = MacroidSpacing.card)
                        .padding(bottom = MacroidSpacing.card)
                )
            }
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
