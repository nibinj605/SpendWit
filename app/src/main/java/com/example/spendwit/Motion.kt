package com.example.spendwit

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.Easing
import androidx.compose.animation.core.MutableTransitionState
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.TweenSpec
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.rememberTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.interaction.InteractionSource
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonColors
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ButtonElevation
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonColors
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MenuDefaults
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupPositionProvider
import androidx.compose.ui.window.PopupProperties
import kotlinx.coroutines.delay
import kotlin.time.Duration.Companion.milliseconds

// Ease-out curve: fast start, soft stop (never linear)
val SpendWitEaseOut: Easing = CubicBezierEasing(0.0f, 0.0f, 0.2f, 1.0f)

// Short, snappy durations (200–300ms range)
const val MOTION_DURATION_SHORT = 200
const val MOTION_DURATION_MEDIUM = 250
const val MOTION_DURATION_LONG = 280
const val MOTION_EXIT_DURATION = 160
const val MOTION_STAGGER_STEP_MS = 35
const val MOTION_STAGGER_MAX_ITEMS = 6
const val PRESS_SCALE_TARGET = 0.96f

fun <T> easeOutTween(
    durationMillis: Int = MOTION_DURATION_MEDIUM,
    delayMillis: Int = 0
): TweenSpec<T> = tween(
    durationMillis = durationMillis,
    delayMillis = delayMillis,
    easing = SpendWitEaseOut
)

fun spendWitExpandEnter(durationMillis: Int = MOTION_DURATION_MEDIUM): EnterTransition =
    expandVertically(
        animationSpec = easeOutTween(durationMillis),
        expandFrom = Alignment.Top
    ) + fadeIn(animationSpec = easeOutTween(MOTION_DURATION_SHORT))

fun spendWitExpandExit(durationMillis: Int = MOTION_DURATION_SHORT): ExitTransition =
    shrinkVertically(
        animationSpec = easeOutTween(durationMillis),
        shrinkTowards = Alignment.Top
    ) + fadeOut(animationSpec = easeOutTween(MOTION_EXIT_DURATION))

@Composable
fun SpendWitAnimatedVisibility(
    visible: Boolean,
    modifier: Modifier = Modifier,
    enter: EnterTransition = spendWitExpandEnter(),
    exit: ExitTransition = spendWitExpandExit(),
    content: @Composable androidx.compose.animation.AnimatedVisibilityScope.() -> Unit
) {
    AnimatedVisibility(
        visible = visible,
        modifier = modifier,
        enter = enter,
        exit = exit,
        content = content
    )
}

// Tactile press feedback: scales down to ~0.96 on tap, then springs back
@Composable
fun Modifier.pressScale(
    interactionSource: InteractionSource,
    pressedScale: Float = PRESS_SCALE_TARGET
): Modifier {
    val isPressed by interactionSource.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (isPressed) pressedScale else 1f,
        animationSpec = if (isPressed) {
            tween(durationMillis = 80, easing = SpendWitEaseOut)
        } else {
            spring(
                dampingRatio = Spring.DampingRatioMediumBouncy,
                stiffness = Spring.StiffnessMedium
            )
        },
        label = "pressScale"
    )
    return this.graphicsLayer {
        scaleX = scale
        scaleY = scale
    }
}

// Staggered item entrance: items appear a few milliseconds apart with a subtle ease-out drift.
// Delay is limited to the first batch so scrolled-in items never feel delayed.
@Composable
fun Modifier.staggeredEntrance(
    index: Int,
    key: Any? = Unit,
    stepDelayMillis: Int = MOTION_STAGGER_STEP_MS,
    durationMillis: Int = MOTION_DURATION_MEDIUM,
    offsetY: Dp = 14.dp
): Modifier {
    val progress = remember(key) { Animatable(0f) }
    val offsetPx = with(LocalDensity.current) { offsetY.toPx() }
    LaunchedEffect(key) {
        val delayMs = if (index in 0..MOTION_STAGGER_MAX_ITEMS) {
            index * stepDelayMillis
        } else {
            0
        }
        if (delayMs > 0) delay(delayMs.milliseconds)
        progress.animateTo(
            targetValue = 1f,
            animationSpec = easeOutTween(durationMillis = durationMillis)
        )
    }
    return this.graphicsLayer {
        val p = progress.value
        alpha = p
        translationY = (1f - p) * offsetPx
    }
}

// ---- Tactile Button Wrappers ----

@Composable
fun TactileButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    shape: Shape = ButtonDefaults.shape,
    colors: ButtonColors = ButtonDefaults.buttonColors(),
    elevation: ButtonElevation? = ButtonDefaults.buttonElevation(),
    border: BorderStroke? = null,
    contentPadding: PaddingValues = ButtonDefaults.ContentPadding,
    content: @Composable RowScope.() -> Unit
) {
    val interactionSource = remember { MutableInteractionSource() }
    Button(
        onClick = onClick,
        modifier = modifier.pressScale(interactionSource),
        enabled = enabled,
        shape = shape,
        colors = colors,
        elevation = elevation,
        border = border,
        contentPadding = contentPadding,
        interactionSource = interactionSource,
        content = content
    )
}

@Composable
fun TactileOutlinedButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    shape: Shape = ButtonDefaults.outlinedShape,
    colors: ButtonColors = ButtonDefaults.outlinedButtonColors(),
    border: BorderStroke? = ButtonDefaults.outlinedButtonBorder(enabled),
    contentPadding: PaddingValues = ButtonDefaults.ContentPadding,
    content: @Composable RowScope.() -> Unit
) {
    val interactionSource = remember { MutableInteractionSource() }
    OutlinedButton(
        onClick = onClick,
        modifier = modifier.pressScale(interactionSource),
        enabled = enabled,
        shape = shape,
        colors = colors,
        border = border,
        contentPadding = contentPadding,
        interactionSource = interactionSource,
        content = content
    )
}

@Composable
fun TactileTextButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    shape: Shape = ButtonDefaults.textShape,
    colors: ButtonColors = ButtonDefaults.textButtonColors(),
    contentPadding: PaddingValues = ButtonDefaults.TextButtonContentPadding,
    content: @Composable RowScope.() -> Unit
) {
    val interactionSource = remember { MutableInteractionSource() }
    TextButton(
        onClick = onClick,
        modifier = modifier.pressScale(interactionSource),
        enabled = enabled,
        shape = shape,
        colors = colors,
        contentPadding = contentPadding,
        interactionSource = interactionSource,
        content = content
    )
}

@Composable
fun TactileFilledTonalButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    shape: Shape = ButtonDefaults.filledTonalShape,
    colors: ButtonColors = ButtonDefaults.filledTonalButtonColors(),
    contentPadding: PaddingValues = ButtonDefaults.ContentPadding,
    content: @Composable RowScope.() -> Unit
) {
    val interactionSource = remember { MutableInteractionSource() }
    FilledTonalButton(
        onClick = onClick,
        modifier = modifier.pressScale(interactionSource),
        enabled = enabled,
        shape = shape,
        colors = colors,
        contentPadding = contentPadding,
        interactionSource = interactionSource,
        content = content
    )
}

@Composable
fun TactileIconButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    colors: IconButtonColors = IconButtonDefaults.iconButtonColors(),
    content: @Composable () -> Unit
) {
    val interactionSource = remember { MutableInteractionSource() }
    IconButton(
        onClick = onClick,
        modifier = modifier.pressScale(interactionSource),
        enabled = enabled,
        colors = colors,
        interactionSource = interactionSource,
        content = content
    )
}

// ---- Origin-Anchored Dropdown Menu ----
// Opens directly from the tapped button's edge using a TransformOrigin anchored to the button.

private class AnchoredMenuPositionProvider(
    private val alignEnd: Boolean,
    private val verticalMarginPx: Int,
    private val onOriginCalculated: (TransformOrigin) -> Unit
) : PopupPositionProvider {
    override fun calculatePosition(
        anchorBounds: IntRect,
        windowSize: IntSize,
        layoutDirection: LayoutDirection,
        popupContentSize: IntSize
    ): IntOffset {
        val alignRight = (alignEnd && layoutDirection == LayoutDirection.Ltr) ||
            (!alignEnd && layoutDirection == LayoutDirection.Rtl)
        val desiredX = if (alignRight) {
            anchorBounds.right - popupContentSize.width
        } else {
            anchorBounds.left
        }
        val maxX = (windowSize.width - popupContentSize.width).coerceAtLeast(0)
        val x = desiredX.coerceIn(0, maxX)

        val belowY = anchorBounds.bottom + verticalMarginPx
        val aboveY = anchorBounds.top - popupContentSize.height - verticalMarginPx
        val fitsBelow = belowY + popupContentSize.height <= windowSize.height
        val fitsAbove = aboveY >= 0
        val openBelow = fitsBelow || !fitsAbove
        val maxY = (windowSize.height - popupContentSize.height).coerceAtLeast(0)
        val y = (if (openBelow) belowY else aboveY).coerceIn(0, maxY)

        // Anchor the scale origin right at the tapped control
        val pivotX = if (popupContentSize.width > 0) {
            ((anchorBounds.left + anchorBounds.width / 2f - x) / popupContentSize.width)
                .coerceIn(0f, 1f)
        } else {
            if (alignRight) 1f else 0f
        }
        val pivotY = if (openBelow) 0f else 1f
        onOriginCalculated(TransformOrigin(pivotX, pivotY))

        return IntOffset(x, y)
    }
}

@Composable
fun AnchoredDropdownMenu(
    expanded: Boolean,
    onDismissRequest: () -> Unit,
    modifier: Modifier = Modifier,
    alignEnd: Boolean = false,
    content: @Composable ColumnScope.() -> Unit
) {
    val expandedState = remember { MutableTransitionState(false) }
    expandedState.targetState = expanded

    if (expandedState.currentState || expandedState.targetState) {
        val transformOriginState = remember {
            mutableStateOf(TransformOrigin(if (alignEnd) 1f else 0f, 0f))
        }
        val verticalMarginPx = with(LocalDensity.current) { 4.dp.roundToPx() }
        val positionProvider = remember(alignEnd, verticalMarginPx) {
            AnchoredMenuPositionProvider(
                alignEnd = alignEnd,
                verticalMarginPx = verticalMarginPx,
                onOriginCalculated = { origin ->
                    if (transformOriginState.value != origin) {
                        transformOriginState.value = origin
                    }
                }
            )
        }

        val transition = rememberTransition(expandedState, label = "anchoredMenu")
        val scale by transition.animateFloat(
            transitionSpec = {
                if (false isTransitioningTo true) {
                    easeOutTween(durationMillis = 220)
                } else {
                    easeOutTween(durationMillis = MOTION_EXIT_DURATION)
                }
            },
            label = "anchoredMenuScale"
        ) { isExpanded ->
            if (isExpanded) 1f else 0.82f
        }
        val alpha by transition.animateFloat(
            transitionSpec = {
                if (false isTransitioningTo true) {
                    easeOutTween(durationMillis = 180)
                } else {
                    easeOutTween(durationMillis = MOTION_EXIT_DURATION)
                }
            },
            label = "anchoredMenuAlpha"
        ) { isExpanded ->
            if (isExpanded) 1f else 0f
        }

        Popup(
            popupPositionProvider = positionProvider,
            onDismissRequest = onDismissRequest,
            properties = PopupProperties(focusable = true)
        ) {
            Surface(
                modifier = modifier
                    .graphicsLayer {
                        scaleX = scale
                        scaleY = scale
                        this.alpha = alpha
                        transformOrigin = transformOriginState.value
                    }
                    .width(IntrinsicSize.Max),
                shape = MenuDefaults.shape,
                color = MenuDefaults.containerColor,
                tonalElevation = MenuDefaults.TonalElevation,
                shadowElevation = MenuDefaults.ShadowElevation
            ) {
                Column(
                    modifier = Modifier
                        .verticalScroll(rememberScrollState())
                        .padding(vertical = 8.dp),
                    content = content
                )
            }
        }
    }
}
