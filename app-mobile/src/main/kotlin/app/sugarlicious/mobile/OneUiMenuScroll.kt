package app.sugarlicious.mobile

import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

internal val menuDeceleration =
    androidx.compose.animation.core
        .CubicBezierEasing(.22f, .25f, 0f, 1f)
internal val MenuEdgeDepth = 48.dp
internal val MenuEdgeRamp = 20.dp

@Composable
internal fun Modifier.menuScroll(
    state: ScrollState,
    background: Color = OneUiWidgetStyle.page,
    bottomDepth: Dp = MenuEdgeDepth,
    topDepth: Dp = MenuEdgeDepth,
    revealTopBackdrop: Boolean = false,
): Modifier {
    val stretch =
        rememberMenuOverscroll { direction ->
            state.maxValue in 1 until Int.MAX_VALUE && if (direction > 0f) !state.canScrollBackward else !state.canScrollForward
        }
    val viewport =
        menuScrollFade(
            background,
            topDepth,
            bottomDepth,
            topDistance = { state.value.toFloat() },
            bottomDistance = { (state.maxValue - state.value).toFloat() },
            revealTopBackdrop = revealTopBackdrop,
        )
    return with(stretch) { viewport.stretchAtEdge() }.verticalScroll(state, overscrollEffect = null)
}

@Composable
internal fun MenuList(
    modifier: Modifier,
    state: LazyListState,
    contentPadding: PaddingValues,
    verticalArrangement: Arrangement.Vertical,
    bottomDepth: Dp = MenuEdgeDepth,
    revealTopBackdrop: Boolean = false,
    content: LazyListScope.() -> Unit,
) {
    val stretch =
        rememberMenuOverscroll { direction ->
            (state.canScrollBackward || state.canScrollForward) &&
                if (direction > 0f) !state.canScrollBackward else !state.canScrollForward
        }
    val viewport =
        modifier.menuScrollFade(
            MaterialTheme.colorScheme.background,
            MenuEdgeDepth,
            bottomDepth,
            topDistance = { state.scrollEdgeDepth(forward = false) },
            bottomDistance = { state.scrollEdgeDepth(forward = true) },
            revealTopBackdrop = revealTopBackdrop,
        )
    LazyColumn(
        modifier = with(stretch) { viewport.stretchAtEdge() },
        overscrollEffect = null,
        state = state,
        contentPadding = contentPadding,
        verticalArrangement = verticalArrangement,
        content = content,
    )
}

private fun LazyListState.scrollEdgeDepth(forward: Boolean): Float {
    if (!forward) {
        if (!canScrollBackward) return 0f
        return if (firstVisibleItemIndex == 0) firstVisibleItemScrollOffset.toFloat() else Float.POSITIVE_INFINITY
    }
    if (!canScrollForward) return 0f
    val info = layoutInfo
    val last = info.visibleItemsInfo.lastOrNull() ?: return 0f
    if (last.index != info.totalItemsCount - 1) return Float.POSITIVE_INFINITY
    return (last.offset + last.size + info.afterContentPadding - info.viewportEndOffset).coerceAtLeast(0).toFloat()
}

@Composable
private fun Modifier.menuScrollFade(
    background: Color,
    topFadeDepth: Dp,
    bottomFadeDepth: Dp,
    topDistance: () -> Float,
    bottomDistance: () -> Float,
    revealTopBackdrop: Boolean = false,
): Modifier {
    val activationDistance = with(LocalDensity.current) { MenuEdgeRamp.toPx().coerceAtLeast(1f) }
    val maxBottomFade = with(LocalDensity.current) { bottomFadeDepth.toPx().coerceAtLeast(1f) }
    // Only the range that can still scroll past the bottom edge needs a backdrop.
    val bottomReveal = { (bottomDistance() / maxBottomFade).coerceIn(0f, 1f) }
    // Isolate the list so the fade removes blurred content while preserving the moving dashboard glow.
    val viewport =
        if (revealTopBackdrop) {
            graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }
        } else {
            this
        }
    val fade =
        viewport.drawWithCache {
            val ramp = MenuEdgeRamp.toPx().coerceAtMost(size.height / 2)
            val topFade = topFadeDepth.toPx().coerceAtMost(size.height / 2)
            val bottomFade = bottomFadeDepth.toPx().coerceAtMost(size.height / 2)
            val clear = background.copy(alpha = 0f)
            val topBlend = if (revealTopBackdrop) BlendMode.DstOut else BlendMode.SrcOver
            val top =
                Brush.verticalGradient(
                    0f to background,
                    0.46f to background.copy(alpha = 0.55f),
                    1f to clear,
                    endY = topFade,
                )
            onDrawWithContent {
                drawContent()
                if (ramp > 0f) {
                    val topAlpha = (topDistance() / ramp).coerceIn(0f, 1f)
                    val bottomAlpha = (bottomDistance() / ramp).coerceIn(0f, 1f)
                    if (topAlpha > 0f && topFade > 0f) {
                        drawRect(top, size = Size(size.width, topFade), alpha = topAlpha, blendMode = topBlend)
                    }
                    val bottomHeight = bottomFade * bottomReveal()
                    if (bottomAlpha > 0f && bottomHeight > 0f) {
                        val start = size.height - bottomHeight
                        val bottom = menuBottomScrim(background, start, size.height)
                        drawRect(bottom, topLeft = Offset(0f, start), size = Size(size.width, bottomHeight), alpha = bottomAlpha)
                    }
                }
            }
        }
    return fade.edgeBackdropBlur(
        topDepth = topFadeDepth,
        bottomDepth = bottomFadeDepth,
        topOpacity = { topDistance() / activationDistance },
        bottomOpacity = { bottomDistance() / activationDistance },
        bottomReveal = bottomReveal,
    )
}

internal fun menuBottomScrim(color: Color, startY: Float, endY: Float): Brush =
    Brush.verticalGradient(
        0f to color.copy(alpha = 0f),
        0.62f to color.copy(alpha = 0.67f),
        1f to color,
        startY = startY,
        endY = endY,
    )
