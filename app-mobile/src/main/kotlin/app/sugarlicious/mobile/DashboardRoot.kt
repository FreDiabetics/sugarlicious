package app.sugarlicious.mobile

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RadialGradient
import android.graphics.Shader
import android.util.AttributeSet
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.widget.LinearLayout
import androidx.core.graphics.ColorUtils
import androidx.core.graphics.withTranslation
import kotlin.math.abs

/** The three pages share a single coordinate system. Only the viewport moves. */
internal class DashboardRoot(
    context: Context,
    attrs: AttributeSet,
) : LinearLayout(context, attrs) {
    private val density = resources.displayMetrics.density
    private val slop = ViewConfiguration.get(context).scaledTouchSlop
    private val lightPools = List(DashboardScreen.entries.size) { Paint() }
    private var light = false
    private var backdropColor: Int? = null
    private var position = 0f
    private var animation: ValueAnimator? = null
    private var downX = 0f
    private var downY = 0f
    private var tracking = false
    private var dragging = false
    private var page = DashboardScreen.OVERVIEW
    private var rootPage = true
    var navigate: (DashboardScreen) -> Unit = {}

    init {
        setWillNotDraw(false)
    }

    fun render(screen: DashboardScreen, isRoot: Boolean, background: Int, isLight: Boolean) {
        if (light != isLight) {
            light = isLight
            updateLights()
        }
        if (backdropColor != background) {
            backdropColor = background
            setBackgroundColor(background)
        }
        rootPage = isRoot
        if (page == screen) return
        dragging = false
        tracking = false
        val direction = screen.ordinal - page.ordinal
        page = screen
        if (width == 0) {
            position = page.ordinal.toFloat()
            return
        }
        val offset = if (direction > 0) width * .16f else -width * .16f
        settle(offset)
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        updateLights()
    }

    private fun updateLights() {
        if (width == 0 || height == 0) return
        val color = if (light) 0xFF9DC8B4.toInt() else 0xFF8FBEA5.toInt()
        val strength = if (light) 90 else 67
        val offsets = listOf(.32f, .5f, .68f)
        val center = minOf(height * .24f, 175f * density)
        lightPools.forEachIndexed { index, paint ->
            val x = width * (index + offsets[index])
            paint.shader =
                RadialGradient(
                    x,
                    center,
                    width * .95f,
                    intArrayOf(ColorUtils.setAlphaComponent(color, strength), ColorUtils.setAlphaComponent(color, strength / 2), Color.TRANSPARENT),
                    floatArrayOf(0f, .43f, 1f),
                    Shader.TileMode.CLAMP,
                )
        }
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        canvas.withTranslation(-position * width, 0f) {
            for (pool in lightPools) drawRect(0f, 0f, width * lightPools.size.toFloat(), height.toFloat(), pool)
        }
    }

    // A child owns horizontal motion for this touch. Vertical scrolling remains available.
    fun reserveHorizontalGesture() {
        tracking = false
    }

    override fun onInterceptTouchEvent(event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                downX = event.x
                downY = event.y
                tracking = rootPage && width > 0 && event.y < height - resources.dashboardNavigationClearance
                dragging = false
            }
            MotionEvent.ACTION_MOVE -> {
                if (!tracking) return false
                val dx = event.x - downX
                val dy = event.y - downY
                if (abs(dy) > slop && abs(dx) <= abs(dy) * 1.25f) tracking = false
                if (menuSwipeTarget(page, dx, dy, slop * 1.5f) != null) {
                    dragging = true
                    animation?.cancel()
                    return true
                }
            }
            MotionEvent.ACTION_POINTER_DOWN, MotionEvent.ACTION_CANCEL, MotionEvent.ACTION_UP -> tracking = false
        }
        return false
    }

    override fun performClick(): Boolean = super.performClick()

    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (!dragging) {
            if (event.actionMasked == MotionEvent.ACTION_UP && isClickable && isPressed) {
                isPressed = false
                return performClick()
            }
            return super.onTouchEvent(event)
        }
        val dx = event.x - downX
        when (event.actionMasked) {
            MotionEvent.ACTION_MOVE -> {
                position = (page.ordinal - dx / width).coerceIn(0f, lightPools.lastIndex.toFloat())
                moveContent((page.ordinal - position) * width, 1f)
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_POINTER_DOWN, MotionEvent.ACTION_CANCEL -> {
                dragging = false
                tracking = false
                val target =
                    if (event.actionMasked == MotionEvent.ACTION_UP) {
                        menuSwipeTarget(page, dx, event.y - downY, minOf(72f * density, width * .25f))
                    } else {
                        null
                    }
                if (target != null) navigate(target) else settle(content.translationX, false)
            }
        }
        return true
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

    private fun settle(offset: Float, entering: Boolean = true) {
        animation?.cancel()
        val from = position
        val goal = page.ordinal.toFloat()
        moveContent(offset, if (entering) 0f else 1f)
        animation =
            ValueAnimator.ofFloat(0f, 1f).apply {
                duration = 280L
                interpolator = android.view.animation.PathInterpolator(.22f, .25f, 0f, 1f)
                addUpdateListener {
                    val fraction = it.animatedFraction
                    position = from + (goal - from) * fraction
                    moveContent(offset * (1f - fraction), if (entering) fraction else 1f)
                }
                start()
            }
    }

    override fun onDetachedFromWindow() {
        animation?.end()
        super.onDetachedFromWindow()
    }
}
