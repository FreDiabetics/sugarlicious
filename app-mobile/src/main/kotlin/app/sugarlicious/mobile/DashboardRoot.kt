package app.sugarlicious.mobile

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RadialGradient
import android.graphics.Shader
import android.util.AttributeSet
import android.view.View
import android.widget.LinearLayout
import androidx.core.graphics.ColorUtils
import androidx.core.graphics.withTranslation

/** The three pages share a single coordinate system. Only the viewport moves. */
internal class DashboardRoot(
    context: Context,
    attrs: AttributeSet?,
) : LinearLayout(context, attrs) {
    private val glow = Paint()
    private var light = false
    private var accentColor = Color.TRANSPARENT
    private var backdropColor: Int? = null
    private var position = DashboardScreen.OVERVIEW.ordinal.toFloat()
    private var animation: ValueAnimator? = null
    private var page = DashboardScreen.OVERVIEW

    init {
        setWillNotDraw(false)
    }

    fun render(screen: DashboardScreen, background: Int, isLight: Boolean, accent: Int) {
        if (light != isLight || accentColor != accent) {
            light = isLight
            accentColor = accent
            updateGlow()
        }
        if (backdropColor != background) {
            backdropColor = background
            setBackgroundColor(background)
        }
        if (page == screen) return
        val direction = screen.ordinal - page.ordinal
        page = screen
        if (width == 0) {
            position = page.ordinal.toFloat()
            return
        }
        val offset = if (direction > 0) width * .16f else -width * .16f
        animatePageChange(offset)
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        updateGlow()
    }

    private fun updateGlow() {
        if (width == 0 || height == 0) return
        val strength = if (light) 90 else 67
        // One light source in the middle of the three-page canvas.
        val centerX = (DashboardScreen.OVERVIEW.ordinal + .5f) * width
        glow.shader =
            RadialGradient(
                centerX,
                height * .5f,
                width * .98f,
                intArrayOf(ColorUtils.setAlphaComponent(accentColor, strength), ColorUtils.setAlphaComponent(accentColor, strength / 2), Color.TRANSPARENT),
                floatArrayOf(0f, .43f, 1f),
                Shader.TileMode.CLAMP,
            )
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        canvas.withTranslation(-position * width, 0f) {
            drawRect(0f, 0f, width * DashboardScreen.entries.size.toFloat(), height.toFloat(), glow)
        }
    }

    private val content by lazy { findViewById<View>(R.id.dashboard_scroll) }
    private val topBar by lazy { findViewById<View>(R.id.top_app_bar) }

    private fun moveContent(offset: Float, opacity: Float) {
        content.apply {
            translationX = offset
            alpha = opacity
        }
        topBar.apply {
            translationX = offset
            alpha = opacity
        }
        invalidate()
    }

    private fun animatePageChange(offset: Float) {
        animation?.cancel()
        val from = position
        val goal = page.ordinal.toFloat()
        moveContent(offset, 0f)
        animation =
            ValueAnimator.ofFloat(0f, 1f).apply {
                duration = 280L
                interpolator = android.view.animation.PathInterpolator(.22f, .25f, 0f, 1f)
                addUpdateListener {
                    val fraction = it.animatedFraction
                    position = from + (goal - from) * fraction
                    moveContent(offset * (1f - fraction), fraction)
                }
                start()
            }
    }

    override fun onDetachedFromWindow() {
        animation?.end()
        super.onDetachedFromWindow()
    }
}
