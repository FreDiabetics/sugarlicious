package app.sugarlicious.mobile

import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.spring
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Velocity
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.abs

@Composable
internal fun rememberMenuOverscroll(atEdge: (Float) -> Boolean): MenuOverscroll {
    val scope = rememberCoroutineScope()
    val limit = with(LocalDensity.current) { 16.dp.toPx() }
    val currentEdge by rememberUpdatedState(atEdge)
    return remember(scope, limit) { MenuOverscroll(scope, limit) { currentEdge(it) } }
}

/** Observes leftover motion without taking it from an enclosing sheet or collapsible header. */
internal class MenuOverscroll(
    private val scope: CoroutineScope,
    private val limit: Float,
    private val atEdge: (Float) -> Boolean,
) : NestedScrollConnection {
    private var distance by mutableFloatStateOf(0f)
    private var rebound: Job? = null

    override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource): Offset {
        if (source == NestedScrollSource.UserInput && available.y != 0f && atEdge(available.y)) {
            distance = (distance + available.y * 0.24f).coerceIn(-limit, limit)
            // Some devices dispatch scroll deltas without a fling callback, e.g. a mouse wheel.
            release(delayMillis = 72)
        } else if (consumed.y * distance < 0f && !atEdge(distance)) {
            rebound?.cancel()
            distance = 0f
        }
        return Offset.Zero
    }

    override suspend fun onPostFling(consumed: Velocity, available: Velocity): Velocity {
        if (available.y != 0f && atEdge(available.y)) {
            val impact = (available.y * 0.011f).coerceIn(-limit, limit)
            if (impact * distance <= 0f || abs(impact) > abs(distance)) distance = impact
        }
        release()
        return Velocity.Zero
    }

    private fun release(delayMillis: Long = 0) {
        rebound?.cancel()
        if (distance == 0f) return
        rebound =
            scope.launch {
                delay(delayMillis)
                animate(
                    initialValue = distance,
                    targetValue = 0f,
                    animationSpec = spring(dampingRatio = Spring.DampingRatioNoBouncy, stiffness = Spring.StiffnessMediumLow, visibilityThreshold = 0.1f),
                ) { value, _ -> distance = value }
                distance = 0f
            }
    }

    fun Modifier.stretchAtEdge(): Modifier =
        nestedScroll(this@MenuOverscroll).drawWithContent {
            if (distance == 0f || size.height <= 0f) {
                drawContent()
            } else {
                // Drawing only: input bounds, the selected row and scroll position stay fixed.
                clipRect {
                    val scaleY = 1f + (abs(distance) / size.height).coerceAtMost(0.08f)
                    scale(1f, scaleY, pivot = Offset(center.x, if (distance > 0f) 0f else size.height)) {
                        this@drawWithContent.drawContent()
                    }
                }
            }
        }
}
