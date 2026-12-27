package app.sugarlicious.mobile

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.BlurEffect
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Paint
import androidx.compose.ui.graphics.TileMode
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.layer.GraphicsLayer
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.graphics.rememberGraphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import kotlin.math.ceil

/** Samples the live content behind an edge, leaving the center and any foreground controls sharp. */
@Composable
internal fun Modifier.edgeBackdropBlur(
    topDepth: Dp = 0.dp,
    bottomDepth: Dp = 0.dp,
    topOpacity: () -> Float = { 0f },
    bottomOpacity: () -> Float = { 0f },
    bottomReveal: () -> Float = { 1f },
): Modifier {
    if (topDepth <= 0.dp && bottomDepth <= 0.dp) return this
    val radius = with(LocalDensity.current) { 10.dp.toPx() }
    val effect = remember(radius) { BlurEffect(radius, radius, TileMode.Clamp) }
    if (!effect.isSupported()) return this // The caller's edge scrim is also the fallback.

    val source = rememberGraphicsLayer()
    val topLayer = if (topDepth > 0.dp) rememberGraphicsLayer() else null
    val bottomLayer = if (bottomDepth > 0.dp) rememberGraphicsLayer() else null
    return drawWithCache {
        val paint = Paint()
        val top = topDepth.toPx().coerceIn(0f, size.height / 2f)
        val bottom = bottomDepth.toPx().coerceIn(0f, size.height / 2f)
        val topMask = Brush.verticalGradient(listOf(Color.White, Color.Transparent), endY = top.coerceAtLeast(1f))
        val samplePadding = ceil(radius * 2f).toInt()
        onDrawWithContent {
            val topStrength = if (topLayer != null && top > 0f) topOpacity().coerceIn(0f, 1f) else 0f
            val bottomVisible = bottom * bottomReveal().coerceIn(0f, 1f)
            val bottomStrength = if (bottomLayer != null && bottomVisible > 0f) bottomOpacity().coerceIn(0f, 1f) else 0f
            if (size.width < 1f || size.height < 1f || (topStrength == 0f && bottomStrength == 0f)) {
                drawContent()
                return@onDrawWithContent
            }
            source.record { this@onDrawWithContent.drawContent() }
            drawLayer(source)

            fun drawStrip(layer: GraphicsLayer, start: Float, end: Float, mask: Brush, strength: Float) {
                val sampleTop = (start.toInt() - samplePadding).coerceAtLeast(0)
                val sampleBottom = (ceil(end).toInt() + samplePadding).coerceAtMost(source.size.height)
                layer.renderEffect = effect
                layer.record(size = IntSize(source.size.width, (sampleBottom - sampleTop).coerceAtLeast(1))) {
                    translate(top = -sampleTop.toFloat()) { drawLayer(source) }
                }
                clipRect(top = start, bottom = end) {
                    val canvas = drawContext.canvas
                    canvas.saveLayer(Rect(0f, start, size.width, end), paint)
                    try {
                        translate(top = sampleTop.toFloat()) { drawLayer(layer) }
                        drawRect(mask, topLeft = Offset(0f, start), size = Size(size.width, end - start), alpha = strength, blendMode = BlendMode.DstIn)
                    } finally {
                        canvas.restore()
                    }
                }
            }

            if (topStrength > 0f && topLayer != null) drawStrip(topLayer, 0f, top, topMask, topStrength)
            if (bottomStrength > 0f && bottomLayer != null) {
                val start = size.height - bottomVisible
                val mask =
                    Brush.verticalGradient(
                        listOf(Color.Transparent, Color.White),
                        startY = start,
                        endY = size.height,
                    )
                drawStrip(bottomLayer, start, size.height, mask, bottomStrength)
            }
        }
    }
}
