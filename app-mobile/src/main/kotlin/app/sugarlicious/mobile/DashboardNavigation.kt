package app.sugarlicious.mobile

import android.animation.ValueAnimator
import android.content.Context
import android.content.res.ColorStateList
import android.content.res.Resources
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.drawable.GradientDrawable
import android.util.AttributeSet
import android.view.View
import android.widget.ImageButton
import android.widget.LinearLayout
import androidx.compose.ui.graphics.toArgb
import androidx.core.view.children
import androidx.core.view.isVisible
import app.sugarlicious.mobile.ui.theme.SugarliciousColors
import app.sugarlicious.mobile.ui.theme.systemAccentEnabled
import kotlin.math.roundToInt

internal val Resources.dashboardNavigationClearance: Int
    get() =
        getDimensionPixelSize(R.dimen.dashboard_navigation_height) +
            getDimensionPixelSize(R.dimen.dashboard_navigation_margin) +
            2 * getDimensionPixelSize(R.dimen.dashboard_navigation_padding)

internal class DashboardNavigation(
    context: Context,
    attrs: AttributeSet,
) : LinearLayout(context, attrs) {
    private val density = resources.displayMetrics.density
    private val surface = GradientDrawable().apply { cornerRadius = resources.getDimension(R.dimen.dashboard_navigation_height) / 2f }
    private val highlightRadius = surface.cornerRadius - resources.getDimension(R.dimen.dashboard_navigation_padding)
    private val highlight = Paint(Paint.ANTI_ALIAS_FLAG)
    private var indicatorLeft = 0f
    private var slide: ValueAnimator? = null
    private var selectedButton: View? = null
    private val destinations =
        mapOf(
            R.id.nav_overview to DashboardScreen.OVERVIEW,
            R.id.nav_watch to DashboardScreen.WATCH,
            R.id.nav_settings to DashboardScreen.SETTINGS,
        )

    init {
        background = surface
    }

    fun bind(navigate: (DashboardScreen) -> Unit) {
        for ((id, destination) in destinations) {
            findViewById<ImageButton>(id).apply {
                tooltipText = contentDescription
                setOnClickListener { navigate(destination) }
            }
        }
    }

    fun render(screen: DashboardScreen, settingsIsRoot: Boolean) {
        isVisible = screen != DashboardScreen.SETTINGS || settingsIsRoot
        if (!isVisible) return
        val light = SugarliciousColors.palette.isLight
        val backgroundColor = if (light) Color.WHITE else 0xFF353535.toInt()
        val scheme =
            app.sugarlicious.mobile.ui.theme
                .mobileMenuScheme(context, !light)
        val system = context.systemAccentEnabled()
        val accent = if (system) scheme.secondaryContainer else scheme.primary
        val selectedTint = if (system) scheme.onSecondaryContainer else scheme.onPrimary
        val button = children.first { destinations[it.id] == screen }
        val themeChanged = surface.color?.defaultColor != backgroundColor || highlight.color != accent.toArgb()
        if (themeChanged) {
            surface.setColor(backgroundColor)
            surface.setStroke((FloatingSurfaceOutline.WIDTH_DP * density).roundToInt().coerceAtLeast(1), FloatingSurfaceOutline.color(backgroundColor))
            highlight.color = accent.toArgb()
            for (child in children) {
                child.oneUiPressFeedback(highlightRadius / density)
            }
        }
        val unselectedTint = if (system) scheme.primary.toArgb() else scheme.onSurfaceVariant.toArgb()
        if (button === selectedButton && !themeChanged && children.filterIsInstance<ImageButton>().all { it.isSelected || it.imageTintList?.defaultColor == unselectedTint }) return
        for (child in children) {
            val icon = child as ImageButton
            icon.isSelected = icon === button
            icon.imageTintList = ColorStateList.valueOf(if (icon.isSelected) selectedTint.toArgb() else unselectedTint)
        }
        selectedButton = button
        slide?.cancel()
        if (isLaidOut) {
            slide =
                ValueAnimator.ofFloat(indicatorLeft, button.left.toFloat()).apply {
                    duration = 240L
                    interpolator = android.animation.TimeInterpolator { menuDeceleration.transform(it) }
                    addUpdateListener {
                        indicatorLeft = it.animatedValue as Float
                        invalidate()
                    }
                    start()
                }
        }
        invalidate()
    }

    override fun onLayout(changed: Boolean, left: Int, top: Int, right: Int, bottom: Int) {
        super.onLayout(changed, left, top, right, bottom)
        if (changed || slide?.isRunning != true) {
            slide?.cancel()
            indicatorLeft = selectedButton?.left?.toFloat() ?: 0f
        }
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val button = selectedButton ?: return
        canvas.drawRoundRect(indicatorLeft, button.top.toFloat(), indicatorLeft + button.width, button.bottom.toFloat(), highlightRadius, highlightRadius, highlight)
    }

    override fun onDetachedFromWindow() {
        slide?.cancel()
        super.onDetachedFromWindow()
    }
}
