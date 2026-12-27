package app.sugarlicious.mobile

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.ColorFilter
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.drawable.Drawable
import android.view.ContextThemeWrapper
import android.view.View
import android.view.animation.LinearInterpolator
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.IndicationNodeFactory
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.FocusInteraction
import androidx.compose.foundation.interaction.HoverInteraction
import androidx.compose.foundation.interaction.InteractionSource
import androidx.compose.foundation.interaction.PressInteraction
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.drawscope.ContentDrawScope
import androidx.compose.ui.node.DelegatableNode
import androidx.compose.ui.node.DrawModifierNode
import androidx.compose.ui.node.invalidateDraw
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import app.sugarlicious.mobile.ui.theme.SugarliciousColors
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

private const val PRESS_MS = 100
private const val RELEASE_MS = 200
private const val CANCEL_MS = 100

private fun highlight(context: Context, dark: Boolean): Int {
    val theme = if (dark) android.R.style.Theme_DeviceDefault else android.R.style.Theme_DeviceDefault_Light
    val attributes = ContextThemeWrapper(context, theme).obtainStyledAttributes(intArrayOf(android.R.attr.colorControlHighlight))
    val colors =
        try {
            attributes.getColorStateList(0)
        } finally {
            attributes.recycle()
        }
    val pressed = colors?.getColorForState(intArrayOf(android.R.attr.state_enabled, android.R.attr.state_pressed), colors.defaultColor)
    return pressed?.takeIf { it ushr 24 != 0 } ?: if (dark) 0x21ffffff else 0x21000000
}

@Composable
internal fun OneUiPressFeedback(dark: Boolean, content: @Composable () -> Unit) {
    val context = LocalContext.current
    val indication = remember(context, dark) { MenuIndication(Color(highlight(context, dark))) }
    CompositionLocalProvider(LocalIndication provides indication, content = content)
}

@Composable
internal fun Modifier.oneUiPress(
    shape: Shape,
    enabled: Boolean = true,
    role: Role? = null,
    onLongClick: (() -> Unit)? = null,
    onClickLabel: String? = null,
    onLongClickLabel: String? = null,
    onClick: () -> Unit,
): Modifier {
    val context = LocalContext.current
    val dark = !SugarliciousColors.palette.isLight
    val indication = remember(context, dark) { MenuIndication(Color(highlight(context, dark))) }
    return clip(shape).combinedClickable(
        interactionSource = null,
        indication = indication,
        enabled = enabled,
        role = role,
        onLongClick = onLongClick,
        onClickLabel = onClickLabel,
        onLongClickLabel = onLongClickLabel,
        onClick = onClick,
    )
}

private data class MenuIndication(
    val color: Color,
) : IndicationNodeFactory {
    override fun create(interactionSource: InteractionSource): DelegatableNode = MenuPressNode(interactionSource, color)
}

private class MenuPressNode(
    private val source: InteractionSource,
    private val color: Color,
) : Modifier.Node(),
    DrawModifierNode {
    private val opacity = Animatable(0f)
    private var focused = false
    private var hovered = false

    override fun onAttach() {
        focused = false
        hovered = false
        coroutineScope.launch {
            opacity.snapTo(0f)
            var press: Job? = null
            var fade: Job? = null
            val active = mutableSetOf<PressInteraction.Press>()
            source.interactions.collect { event ->
                when (event) {
                    is PressInteraction.Press -> {
                        active.add(event)
                        fade?.cancel()
                        press?.cancel()
                        press = launch { opacity.animateTo(color.alpha, tween(PRESS_MS, easing = LinearEasing)) }
                    }
                    is PressInteraction.Release -> {
                        if (!active.remove(event.press) || active.isNotEmpty()) return@collect
                        fade?.cancel()
                        fade =
                            launch {
                                press?.join()
                                opacity.animateTo(0f, tween(RELEASE_MS, easing = LinearEasing))
                            }
                    }
                    is PressInteraction.Cancel -> {
                        if (!active.remove(event.press) || active.isNotEmpty()) return@collect
                        press?.cancel()
                        fade?.cancel()
                        fade = launch { opacity.animateTo(0f, tween(CANCEL_MS, easing = LinearEasing)) }
                    }
                    is FocusInteraction.Focus -> focused = true
                    is FocusInteraction.Unfocus -> focused = false
                    is HoverInteraction.Enter -> hovered = true
                    is HoverInteraction.Exit -> hovered = false
                }
                invalidateDraw()
            }
        }
    }

    override fun ContentDrawScope.draw() {
        drawContent()
        val alpha =
            maxOf(
                opacity.value,
                if (focused) {
                    0.12f
                } else if (hovered) {
                    0.04f
                } else {
                    0f
                },
            )
        if (alpha > 0f) drawRect(color.copy(alpha = alpha))
    }
}

internal fun View.oneUiPressFeedback(radiusDp: Float) {
    val color = highlight(context, !SugarliciousColors.palette.isLight)
    val radius = radiusDp * resources.displayMetrics.density
    val current = foreground as? MenuHighlight
    if (current == null || current.color != color || current.radius != radius) foreground = MenuHighlight(color, radius)
}

internal fun View.cancelOneUiPress() {
    (foreground as? MenuHighlight)?.cancelPress()
}

private class MenuHighlight(
    val color: Int,
    val radius: Float,
) : Drawable() {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { this.color = color }
    private val pressedAlpha = paint.alpha
    private var targetAlpha = 0
    private var animation: ValueAnimator? = null
    private var pressed = false

    init {
        paint.alpha = 0
    }

    override fun isStateful() = true

    override fun onStateChange(state: IntArray): Boolean {
        val enabled = android.R.attr.state_enabled in state
        val down = enabled && android.R.attr.state_pressed in state
        val target =
            when {
                down -> pressedAlpha
                enabled && android.R.attr.state_focused in state -> 31
                enabled && android.R.attr.state_hovered in state -> 10
                else -> 0
            }
        if (pressed == down && target == targetAlpha) return false
        val quickRelease = pressed && !down && enabled && paint.alpha < pressedAlpha
        pressed = down
        animate(target, if (down) PRESS_MS else RELEASE_MS, quickRelease)
        return true
    }

    fun cancelPress() {
        pressed = false
        animate(0, CANCEL_MS)
    }

    private fun animate(target: Int, durationMs: Int, finishPress: Boolean = false) {
        targetAlpha = target
        animation?.cancel()
        animation =
            ValueAnimator.ofInt(paint.alpha, target).apply {
                val remaining = if (finishPress) (PRESS_MS * (pressedAlpha - paint.alpha) / pressedAlpha) else 0
                duration = (durationMs + remaining).toLong()
                if (remaining > 0) {
                    setValues(
                        android.animation.PropertyValuesHolder.ofKeyframe(
                            "alpha",
                            android.animation.Keyframe.ofInt(0f, paint.alpha),
                            android.animation.Keyframe.ofInt(remaining.toFloat() / duration, pressedAlpha),
                            android.animation.Keyframe.ofInt(1f, target),
                        ),
                    )
                }
                interpolator = LinearInterpolator()
                addUpdateListener { setAlpha(it.animatedValue as Int) }
                start()
            }
    }

    override fun jumpToCurrentState() {
        animation?.end()
    }

    override fun draw(canvas: Canvas) {
        val rect = bounds
        canvas.drawRoundRect(rect.left.toFloat(), rect.top.toFloat(), rect.right.toFloat(), rect.bottom.toFloat(), radius, radius, paint)
    }

    override fun setAlpha(alpha: Int) {
        paint.alpha = alpha
        invalidateSelf()
    }

    override fun setColorFilter(filter: ColorFilter?) {
        paint.colorFilter = filter
    }

    @Deprecated("Android Drawable API")
    override fun getOpacity() = PixelFormat.TRANSLUCENT
}
