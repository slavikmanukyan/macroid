package dev.macroid.ui.screens

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.MediumTopAppBar
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.core.view.WindowCompat
import dev.macroid.R
import dev.macroid.service.ConnectionStatus
import dev.macroid.ui.ConnectionTone
import dev.macroid.ui.MacroidUiState
import dev.macroid.ui.connectionTone
import dev.macroid.ui.theme.MacroidSpacing
import dev.macroid.ui.theme.macroid

private const val DISABLED_ALPHA = 0.42f

enum class Emphasis { STANDARD, SUCCESS, WARNING, ERROR }

@Composable
private fun Emphasis.tint(): Color? = when (this) {
    Emphasis.STANDARD -> null
    Emphasis.SUCCESS -> MaterialTheme.macroid.success
    Emphasis.WARNING -> MaterialTheme.macroid.warning
    Emphasis.ERROR -> MaterialTheme.colorScheme.error
}

// region Screens

/** Pushed screens: a title that collapses on scroll over one readable column. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MacroidPage(
    title: String,
    onBack: () -> Unit,
    snackbarHostState: SnackbarHostState = remember { SnackbarHostState() },
    content: @Composable ColumnScope.() -> Unit
) {
    val scrollBehavior = TopAppBarDefaults.exitUntilCollapsedScrollBehavior()
    Scaffold(
        modifier = Modifier.nestedScroll(scrollBehavior.nestedScrollConnection),
        containerColor = MaterialTheme.colorScheme.background,
        snackbarHost = { SnackbarHost(snackbarHostState) },
        topBar = {
            MediumTopAppBar(
                title = { Text(title) },
                navigationIcon = { BackButton(onBack) },
                scrollBehavior = scrollBehavior,
                colors = TopAppBarDefaults.mediumTopAppBarColors(
                    containerColor = MaterialTheme.colorScheme.background,
                    scrolledContainerColor = MaterialTheme.colorScheme.background
                )
            )
        }
    ) { padding ->
        MacroidColumn(padding, content = content)
    }
}

/** Scrolls under the navigation bar instead of being cut off above it. */
@Composable
fun MacroidColumn(
    padding: PaddingValues,
    spacing: Dp = MacroidSpacing.hero,
    content: @Composable ColumnScope.() -> Unit
) {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .padding(top = padding.calculateTopPadding())
            .imePadding()
            .verticalScroll(rememberScrollState()),
        contentAlignment = Alignment.TopCenter
    ) {
        Column(
            modifier = Modifier
                .widthIn(max = MacroidSpacing.maxContentWidth)
                .fillMaxWidth()
                .padding(horizontal = MacroidSpacing.screen)
                .padding(
                    top = MacroidSpacing.grid,
                    bottom = padding.calculateBottomPadding() + MacroidSpacing.hero
                ),
            verticalArrangement = Arrangement.spacedBy(spacing),
            content = content
        )
    }
}

@Composable
fun BackButton(onBack: () -> Unit, tint: Color = MaterialTheme.colorScheme.onSurface) {
    IconButton(onClick = onBack) {
        Icon(
            imageVector = Icons.AutoMirrored.Outlined.ArrowBack,
            contentDescription = stringResource(R.string.back),
            tint = tint
        )
    }
}

// endregion

/** Light status bar icons for screens that stay dark in both themes. */
@Composable
fun DarkSystemBars() {
    val view = LocalView.current
    DisposableEffect(view) {
        val window = view.context.findActivity()?.window ?: return@DisposableEffect onDispose {}
        val controller = WindowCompat.getInsetsController(window, view)
        val lightStatus = controller.isAppearanceLightStatusBars
        val lightNavigation = controller.isAppearanceLightNavigationBars
        controller.isAppearanceLightStatusBars = false
        controller.isAppearanceLightNavigationBars = false
        onDispose {
            controller.isAppearanceLightStatusBars = lightStatus
            controller.isAppearanceLightNavigationBars = lightNavigation
        }
    }
}

internal tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}

// region Surfaces

@Composable
fun MacroidCard(
    modifier: Modifier = Modifier,
    emphasis: Emphasis = Emphasis.STANDARD,
    contentPadding: PaddingValues = PaddingValues(MacroidSpacing.card),
    spacing: Dp = MacroidSpacing.stack,
    content: @Composable ColumnScope.() -> Unit
) {
    val tint = emphasis.tint()
    val card = MaterialTheme.colorScheme.surfaceContainerLow
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.large,
        color = tint?.copy(alpha = 0.10f)?.compositeOver(card) ?: card,
        contentColor = MaterialTheme.colorScheme.onSurface,
        border = BorderStroke(1.dp, MaterialTheme.macroid.cardBorder)
    ) {
        Column(
            modifier = Modifier.padding(contentPadding),
            verticalArrangement = Arrangement.spacedBy(spacing),
            content = content
        )
    }
}

/** The card fill for shapes that are not a [MacroidCard]: tiles and round buttons. */
@Composable
fun Modifier.cardSurface(shape: Shape): Modifier = this
    .background(MaterialTheme.colorScheme.surfaceContainerLow, shape)
    .border(1.dp, MaterialTheme.macroid.cardBorder, shape)

/** A titled card whose rows run edge to edge, separated by [RowDivider]. */
@Composable
fun MacroidGroup(
    modifier: Modifier = Modifier,
    title: String? = null,
    footer: String? = null,
    content: @Composable ColumnScope.() -> Unit
) {
    Column(modifier = modifier, verticalArrangement = Arrangement.spacedBy(MacroidSpacing.grid)) {
        if (title != null) {
            Text(
                text = title,
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier
                    .padding(horizontal = MacroidSpacing.tight)
                    .semantics { heading() }
            )
        }
        MacroidCard(contentPadding = PaddingValues(0.dp), spacing = 0.dp, content = content)
        if (footer != null) {
            Text(
                text = footer,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = MacroidSpacing.tight)
            )
        }
    }
}

@Composable
fun RowDivider() {
    HorizontalDivider(
        modifier = Modifier.padding(horizontal = MacroidSpacing.card),
        color = MaterialTheme.macroid.divider
    )
}

/** Title and description on the left, a control on the right. */
@Composable
fun MacroidRow(
    title: String,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
    icon: ImageVector? = null,
    iconTint: Color = MaterialTheme.colorScheme.onSurfaceVariant,
    iconDescription: String? = null,
    titleColor: Color = MaterialTheme.colorScheme.onSurface,
    titleOverflow: TextOverflow = TextOverflow.Clip,
    titleMaxLines: Int = Int.MAX_VALUE,
    onClick: (() -> Unit)? = null,
    onClickLabel: String? = null,
    trailing: @Composable (RowScope.() -> Unit)? = null
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .then(
                if (onClick != null) {
                    Modifier.clickable(onClickLabel = onClickLabel, role = Role.Button, onClick = onClick)
                } else {
                    Modifier
                }
            )
            .heightIn(min = 56.dp)
            .padding(horizontal = MacroidSpacing.card, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        if (icon != null) {
            Icon(
                imageVector = icon,
                contentDescription = iconDescription,
                tint = iconTint,
                modifier = Modifier.size(22.dp)
            )
        }
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleSmall,
                color = titleColor,
                maxLines = titleMaxLines,
                overflow = titleOverflow
            )
            if (subtitle != null) {
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
        trailing?.invoke(this)
    }
}

@Composable
fun MacroidSwitchRow(
    title: String,
    subtitle: String?,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    icon: ImageVector? = null
) {
    MacroidRow(
        title = title,
        subtitle = subtitle,
        icon = icon,
        modifier = Modifier.toggleable(
            value = checked,
            role = Role.Switch,
            onValueChange = onCheckedChange
        ),
        trailing = { SwitchTrack(checked) }
    )
}

/** The Mac app's capsule switch. Purely visual; the row owns the toggle semantics. */
@Composable
fun SwitchTrack(checked: Boolean) {
    val track by animateColorAsState(
        if (checked) MaterialTheme.colorScheme.primary else MaterialTheme.macroid.switchOff,
        label = "switchTrack"
    )
    val thumbOffset by animateDpAsState(
        if (checked) 21.dp else 5.dp,
        spring(dampingRatio = 0.8f, stiffness = 700f),
        label = "switchThumb"
    )
    // Off is smaller and dimmer as well as moved: there is no brand color to tell them apart.
    val thumbSize by animateDpAsState(if (checked) 24.dp else 20.dp, label = "switchThumbSize")
    val thumb by animateColorAsState(
        if (checked) MaterialTheme.colorScheme.onPrimary else MaterialTheme.macroid.switchOffThumb,
        label = "switchThumbColor"
    )
    Box(
        modifier = Modifier
            .size(width = 48.dp, height = 30.dp)
            .background(track, CircleShape),
        contentAlignment = Alignment.CenterStart
    ) {
        Box(
            Modifier
                .offset(x = thumbOffset)
                .size(thumbSize)
                .shadow(1.dp, CircleShape)
                .background(thumb, CircleShape)
        )
    }
}

/** A tinted card for things that need attention, with its actions underneath. */
@Composable
fun MacroidNotice(
    emphasis: Emphasis,
    icon: ImageVector,
    title: String,
    message: String? = null,
    actions: @Composable (RowScope.() -> Unit)? = null
) {
    MacroidCard(emphasis = if (emphasis == Emphasis.ERROR) emphasis else Emphasis.STANDARD) {
        Row(
            horizontalArrangement = Arrangement.spacedBy(14.dp),
            verticalAlignment = if (message == null && actions == null) Alignment.CenterVertically else Alignment.Top
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = emphasis.tint() ?: MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(22.dp)
            )
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(MacroidSpacing.tight)
            ) {
                Text(title, style = MaterialTheme.typography.titleSmall)
                if (message != null) {
                    Text(
                        message,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                if (actions != null) {
                    Row(
                        modifier = Modifier.padding(top = MacroidSpacing.grid),
                        horizontalArrangement = Arrangement.spacedBy(MacroidSpacing.grid),
                        content = actions
                    )
                }
            }
        }
    }
}

// endregion

// region Controls

enum class ButtonKind { PRIMARY, SECONDARY, DANGER, LINK }

@Composable
fun MacroidButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    kind: ButtonKind = ButtonKind.SECONDARY,
    icon: ImageVector? = null,
    enabled: Boolean = true,
    compact: Boolean = false
) {
    val content = when (kind) {
        ButtonKind.PRIMARY -> MaterialTheme.colorScheme.onPrimary
        ButtonKind.SECONDARY -> MaterialTheme.colorScheme.onSurface
        ButtonKind.DANGER -> MaterialTheme.colorScheme.error
        ButtonKind.LINK -> MaterialTheme.colorScheme.onSurfaceVariant
    }
    val fill = when (kind) {
        ButtonKind.PRIMARY -> MaterialTheme.colorScheme.primary
        ButtonKind.LINK -> Color.Transparent
        else -> MaterialTheme.macroid.controlFill
    }
    val shape = if (compact) MaterialTheme.shapes.small else MaterialTheme.shapes.medium
    Row(
        modifier = modifier
            .pressable(enabled, shape, Role.Button, onClick)
            .background(fill, shape)
            .then(
                if (enabled || kind == ButtonKind.LINK) {
                    Modifier
                } else {
                    Modifier.border(1.dp, MaterialTheme.colorScheme.outline, shape)
                }
            )
            .heightIn(min = if (compact) 40.dp else 50.dp)
            .padding(horizontal = if (compact) 14.dp else 18.dp, vertical = MacroidSpacing.grid),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(MacroidSpacing.grid, Alignment.CenterHorizontally)
    ) {
        if (icon != null) {
            Icon(icon, contentDescription = null, tint = content, modifier = Modifier.size(20.dp))
        }
        Text(
            text = text,
            style = if (compact) MaterialTheme.typography.labelMedium else MaterialTheme.typography.labelLarge,
            color = content,
            textAlign = TextAlign.Center
        )
    }
}

/** One key of the strip above the phone keyboard. Keys that latch pass [selected]. */
@Composable
internal fun KeyCap(
    symbol: String,
    description: String,
    selected: Boolean? = null,
    minWidth: Dp = 46.dp,
    onClick: () -> Unit
) {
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
            .widthIn(min = minWidth)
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

/** Clickable that also shrinks a touch while pressed, and fades when disabled. */
@Composable
fun Modifier.pressable(
    enabled: Boolean,
    shape: Shape,
    role: Role,
    onClick: () -> Unit
): Modifier {
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val scale by animateFloatAsState(
        if (pressed) 0.97f else 1f,
        spring(dampingRatio = 0.7f, stiffness = 900f),
        label = "press"
    )
    return this
        .graphicsLayer {
            scaleX = scale
            scaleY = scale
        }
        .alpha(if (enabled) 1f else DISABLED_ALPHA)
        .clip(shape)
        .clickable(
            interactionSource = interaction,
            indication = ripple(),
            enabled = enabled,
            role = role,
            onClick = onClick
        )
}

@Composable
fun <T> MacroidSegmented(
    options: List<T>,
    selected: T,
    onSelect: (T) -> Unit,
    label: @Composable (T) -> String,
    modifier: Modifier = Modifier
) {
    val index = options.indexOf(selected).coerceAtLeast(0)
    BoxWithConstraints(
        modifier = modifier
            .background(MaterialTheme.macroid.controlFill, MaterialTheme.shapes.small)
            .padding(3.dp)
    ) {
        val segment = maxWidth / options.size
        val thumb by animateDpAsState(
            segment * index,
            spring(dampingRatio = 0.85f, stiffness = 600f),
            label = "segment"
        )
        Box(
            Modifier
                .offset(x = thumb)
                .size(width = segment, height = 34.dp)
                .background(MaterialTheme.macroid.selectedFill, RoundedCornerShape(9.dp))
        )
        Row(Modifier.selectableGroup()) {
            options.forEach { option ->
                val isSelected = option == selected
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 34.dp)
                        .clip(RoundedCornerShape(9.dp))
                        .selectable(isSelected, role = Role.Tab) { onSelect(option) },
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = label(option),
                        style = MaterialTheme.typography.labelMedium,
                        color = if (isSelected) {
                            MaterialTheme.colorScheme.onSurface
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        },
                        maxLines = 1
                    )
                }
            }
        }
    }
}

@Composable
fun MacroidTextField(
    value: String,
    onValueChange: (String) -> Unit,
    label: String,
    modifier: Modifier = Modifier,
    placeholder: String? = null,
    singleLine: Boolean = true,
    minLines: Int = 1,
    maxLines: Int = if (singleLine) 1 else 4,
    enabled: Boolean = true,
    keyboardOptions: KeyboardOptions = KeyboardOptions.Default,
    keyboardActions: KeyboardActions = KeyboardActions.Default
) {
    OutlinedTextField(
        value = value,
        onValueChange = onValueChange,
        modifier = modifier.fillMaxWidth(),
        label = { Text(label) },
        placeholder = placeholder?.let { { Text(it) } },
        singleLine = singleLine,
        minLines = minLines,
        maxLines = maxLines,
        enabled = enabled,
        shape = MaterialTheme.shapes.medium,
        keyboardOptions = keyboardOptions,
        keyboardActions = keyboardActions,
        colors = OutlinedTextFieldDefaults.colors(
            unfocusedBorderColor = MaterialTheme.colorScheme.outlineVariant,
            unfocusedPlaceholderColor = MaterialTheme.colorScheme.onSurfaceVariant,
            focusedPlaceholderColor = MaterialTheme.colorScheme.onSurfaceVariant
        )
    )
}

// endregion

// region Status

@Composable
fun StatusLine(state: MacroidUiState, modifier: Modifier = Modifier) {
    val tone = connectionTone(state.connection, state.syncEnabled, state.paused)
    val color = connectionToneColor(tone)
    val dotAlpha = if (tone == ConnectionTone.CONNECTING) {
        val pulse = rememberInfiniteTransition(label = "pulse")
        pulse.animateFloat(
            initialValue = 1f,
            targetValue = 0.25f,
            animationSpec = infiniteRepeatable(tween(700), RepeatMode.Reverse),
            label = "pulseAlpha"
        ).value
    } else {
        1f
    }
    Row(
        modifier = modifier,
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(7.dp)
    ) {
        Box(
            Modifier
                .size(8.dp)
                .alpha(dotAlpha)
                .background(color, CircleShape)
        )
        Text(
            text = connectionLabel(state),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
private fun connectionToneColor(tone: ConnectionTone): Color = when (tone) {
    ConnectionTone.CONNECTED -> MaterialTheme.macroid.success
    ConnectionTone.CONNECTING -> MaterialTheme.macroid.warning
    ConnectionTone.ERROR -> MaterialTheme.colorScheme.error
    ConnectionTone.DISCONNECTED -> MaterialTheme.colorScheme.onSurfaceVariant
}

@Composable
fun connectionLabel(state: MacroidUiState): String {
    if (state.isPaired && !state.syncEnabled) return stringResource(R.string.status_sync_off)
    if (state.isPaired && state.paused) return stringResource(R.string.status_paused)
    return when (state.connection) {
        ConnectionStatus.CONNECTED -> stringResource(R.string.status_connected)
        ConnectionStatus.CONNECTING -> stringResource(R.string.status_connecting)
        ConnectionStatus.UNREACHABLE -> stringResource(R.string.status_unreachable)
        ConnectionStatus.PAUSED -> stringResource(R.string.status_paused)
        ConnectionStatus.DISCONNECTED -> stringResource(R.string.status_disconnected)
        ConnectionStatus.UNPAIRED -> stringResource(R.string.status_unpaired)
    }
}

@Composable
fun EmptyRow(text: String) {
    Text(
        text = text,
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        textAlign = TextAlign.Center,
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = MacroidSpacing.hero, vertical = 28.dp)
    )
}

// endregion
