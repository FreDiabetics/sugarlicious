package app.sugarlicious.mobile

import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.graphics.RenderEffect
import android.graphics.RenderNode
import android.graphics.Shader
import android.os.Build
import androidx.annotation.RequiresApi
import androidx.core.graphics.ColorUtils
import kotlin.math.ceil
import kotlin.math.min

/** The native settings viewport shares the Compose edge geometry. Capture the live view
 * hierarchy once per frame, then blur only the visible strips. The toolbar and navigation
 * are sibling views, so their text and touch targets stay sharp. */
internal class MenuEdgeBackdrop(
    private val density: Float,
) {
    private val paint = Paint()
    private val fadeOut = PorterDuffXfermode(PorterDuff.Mode.DST_OUT)
    private val ramp = MenuEdgeRamp.value * density
    private val depth = MenuEdgeDepth.value * density
    private val blur = if (Build.VERSION.SDK_INT >= 31) EdgeBlur(10f * density) else null

    fun draw(
        canvas: Canvas,
        width: Int,
        height: Int,
        scroll: Int,
        remaining: Int,
        footer: Int,
        background: Int,
        content: (Canvas) -> Unit,
    ) {
        val top = min(depth, height / 2f)
        val bottom = min(remaining.toFloat(), min(depth + footer, height / 2f))
        val topAlpha = (scroll / ramp).coerceIn(0f, 1f)
        val bottomAlpha = (remaining / ramp).coerceIn(0f, 1f)
        if (width <= 0 || height <= 0 || topAlpha == 0f && bottomAlpha == 0f) {
            content(canvas)
            return
        }
        val save = canvas.save()
        canvas.translate(0f, scroll.toFloat())
        // Keep the dashboard glow behind the scrolling settings visible through the top blur.
        if (topAlpha > 0f) canvas.saveLayer(0f, 0f, width.toFloat(), height.toFloat(), null)
        val effect = blur?.takeIf { canvas.isHardwareAccelerated }
        if (Build.VERSION.SDK_INT < 31 || effect == null) {
            canvas.translate(0f, -scroll.toFloat())
            content(canvas)
            canvas.translate(0f, scroll.toFloat())
        } else {
            effect.record(canvas, width, height, scroll, content)
        }
        if (topAlpha > 0f) {
            if (Build.VERSION.SDK_INT >= 31) effect?.strip(canvas, 0f, top, topAlpha, true)
            scrim(canvas, width, 0f, top, background, topAlpha, true)
        }
        if (bottomAlpha > 0f) {
            val start = height - bottom
            if (Build.VERSION.SDK_INT >= 31) effect?.strip(canvas, start, height.toFloat(), bottomAlpha, false)
            scrim(canvas, width, start, height.toFloat(), background, bottomAlpha, false)
        }
        canvas.restoreToCount(save)
    }

    private fun scrim(canvas: Canvas, width: Int, start: Float, end: Float, color: Int, alpha: Float, top: Boolean) {
        val clear = ColorUtils.setAlphaComponent(color, 0)
        val middle = ColorUtils.setAlphaComponent(color, if (top) 140 else 171)
        val stops = if (top) intArrayOf(color, middle, clear) else intArrayOf(clear, middle, color)
        paint.shader = LinearGradient(0f, start, 0f, end, stops, floatArrayOf(0f, if (top) .46f else .62f, 1f), Shader.TileMode.CLAMP)
        paint.alpha = (alpha * 255).toInt()
        paint.xfermode = if (top) fadeOut else null
        canvas.drawRect(0f, start, width.toFloat(), end, paint)
    }

    @RequiresApi(31)
    private class EdgeBlur(
        radius: Float,
    ) {
        private val source = RenderNode("Settings viewport")
        private val padding = ceil(radius * 2f).toInt()
        private val effect = RenderEffect.createBlurEffect(radius, radius, Shader.TileMode.CLAMP)
        private val topStrip = RenderNode("Settings top").apply { setRenderEffect(effect) }
        private val bottomStrip = RenderNode("Settings bottom").apply { setRenderEffect(effect) }
        private val mask = Paint().apply { xfermode = PorterDuffXfermode(PorterDuff.Mode.DST_IN) }

        fun record(canvas: Canvas, width: Int, height: Int, scroll: Int, content: (Canvas) -> Unit) {
            source.setPosition(0, 0, width, height)
            val recording = source.beginRecording()
            try {
                recording.translate(0f, -scroll.toFloat())
                content(recording)
            } finally {
                source.endRecording()
            }
            canvas.drawRenderNode(source)
        }

        fun strip(canvas: Canvas, start: Float, end: Float, strength: Float, top: Boolean) {
            val strip = if (top) topStrip else bottomStrip
            val sampleTop = (start.toInt() - padding).coerceAtLeast(0)
            val sampleBottom = (ceil(end).toInt() + padding).coerceAtMost(source.height)
            strip.setPosition(0, sampleTop, source.width, sampleBottom)
            val recording = strip.beginRecording()
            try {
                recording.translate(0f, -sampleTop.toFloat())
                recording.drawRenderNode(source)
            } finally {
                strip.endRecording()
            }
            val width = source.width.toFloat()
            val layer = canvas.saveLayer(0f, start, width, end, null)
            canvas.drawRenderNode(strip)
            val first = if (top) Color.WHITE else Color.TRANSPARENT
            val last = if (top) Color.TRANSPARENT else Color.WHITE
            mask.shader = LinearGradient(0f, start, 0f, end, first, last, Shader.TileMode.CLAMP)
            mask.alpha = (strength * 255).toInt()
            canvas.drawRect(0f, start, width, end, mask)
            canvas.restoreToCount(layer)
        }
    }
}
