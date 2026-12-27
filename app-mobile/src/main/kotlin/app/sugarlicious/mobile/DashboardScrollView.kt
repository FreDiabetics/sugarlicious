package app.sugarlicious.mobile

import android.content.Context
import android.util.AttributeSet
import android.view.MotionEvent
import android.view.VelocityTracker
import android.view.View
import android.view.ViewConfiguration
import android.view.ViewGroup
import android.widget.ScrollView
import androidx.core.view.isNotEmpty

internal fun View.dashboardScroller(): DashboardScrollView? =
    generateSequence(parent) { it.parent }.filterIsInstance<DashboardScrollView>().firstOrNull()

/** Retains normal vertical scrolling while child charts handle horizontal pan and pinch zoom. */
class DashboardScrollView
    @JvmOverloads
    constructor(
        context: Context,
        attrs: AttributeSet? = null,
        defStyleAttr: Int = 0,
    ) : ScrollView(context, attrs, defStyleAttr) {
        internal var menuBackground = android.graphics.Color.BLACK
        internal var footerClearance = 0
        private val density = resources.displayMetrics.density
        private val backdrop = MenuEdgeBackdrop(density)
        private var stretch = 0f
        private var rebound: android.animation.ValueAnimator? = null
        private var lastTouchY = 0f
        private val stretchLimit = 16f * density
        private var isDragging = false
        var isUserScrollEnabled: Boolean = true
            set(value) {
                if (field == value) return
                field = value
                rebound?.cancel()
                stretch = 0f
                invalidate()
            }

        override fun dispatchDraw(canvas: android.graphics.Canvas) {
            if (!isUserScrollEnabled || childCount == 0) {
                super.dispatchDraw(canvas)
                return
            }
            val remaining = (getChildAt(0).height + paddingTop + paddingBottom - height - scrollY).coerceAtLeast(0)
            backdrop.draw(canvas, width, height, scrollY, remaining, footerClearance, menuBackground) { target ->
                if (stretch == 0f || height <= 0) {
                    super.dispatchDraw(target)
                } else {
                    val save = target.save()
                    target.clipRect(0, scrollY, width, scrollY + height)
                    val scale = 1f + (kotlin.math.abs(stretch) / height).coerceAtMost(.08f)
                    target.scale(1f, scale, 0f, (scrollY + if (stretch > 0) 0 else height).toFloat())
                    super.dispatchDraw(target)
                    target.restoreToCount(save)
                }
            }
        }

        private fun releaseStretch() {
            if (stretch == 0f) return
            rebound?.cancel()
            rebound =
                android.animation.ValueAnimator.ofFloat(stretch, 0f).apply {
                    duration = 320L
                    interpolator = android.view.animation.PathInterpolator(.22f, .25f, 0f, 1f)
                    addUpdateListener {
                        stretch = it.animatedValue as Float
                        invalidate()
                    }
                    start()
                }
        }

        var sectionSnapEnabled: Boolean = false
        internal var titleStopPx = 0
        private var gestureStop: Int? = null
        private var openingTitle = false

        override fun fling(velocityY: Int) {
            val stop = gestureStop
            if (stop != null && (velocityY < 0 && scrollY <= stop || velocityY > 0 && scrollY >= stop)) return
            super.fling(velocityY)
        }

        internal fun revealSection(header: View, section: View) {
            section.post {
                if (!section.isShown || !isUserScrollEnabled) return@post
                val bounds = android.graphics.Rect()
                section.getDrawingRect(bounds)
                offsetDescendantRectToMyCoords(section, bounds)
                val sectionBottom = bounds.bottom
                header.getDrawingRect(bounds)
                offsetDescendantRectToMyCoords(header, bounds)
                revealBounds(bounds.top, sectionBottom)
            }
        }

        internal fun revealBounds(top: Int, bottom: Int) {
            val overflow = bottom - (scrollY + height - footerClearance)
            if (overflow <= 0) return
            val available = (top - scrollY).coerceAtLeast(0)
            val delta = minOf(overflow, available)
            if (delta > 0) animateHeading(scrollY + delta, 240L)
        }

        private fun animateHeading(target: Int, durationMillis: Long) {
            headingAnimator?.cancel()
            headingAnimator =
                android.animation.ValueAnimator.ofInt(scrollY, target).apply {
                    duration = durationMillis
                    interpolator = android.view.animation.PathInterpolator(.22f, .25f, 0f, 1f)
                    addUpdateListener { scrollTo(0, it.animatedValue as Int) }
                    start()
                }
        }

        var topPullEnabled: Boolean = false
        var topPullExpanded: Boolean = false
        var topPullExpansionPx: Float = Float.NaN
        var onTopPull: ((Float) -> Unit)? = null
        var onTopPullFinished: ((Float) -> Unit)? = null
        private var topPullTracking = false
        private var downX = 0f
        private var downY = 0f
        private var gestureStartX = 0f
        private var gestureStartY = 0f
        private var gestureStartScrollY = 0
        private var velocity: VelocityTracker? = null
        private var settleScrollY = 0
        private var headingAnimator: android.animation.ValueAnimator? = null
        private val headerScroller = android.widget.OverScroller(context)
        private var pullDistance = 0f
        private var flingStartDistance = 0f
        private val continueHeaderFling: Runnable =
            Runnable {
                if (headerScroller.computeScrollOffset()) {
                    consumeHeaderDistance(flingStartDistance + headerScroller.currY)
                    postOnAnimation(continueHeaderFling)
                } else {
                    onTopPullFinished?.invoke(0f)
                }
            }

        private fun consumeHeaderDistance(distance: Float) {
            val before = topPullExpansionPx
            val movement = distance - pullDistance
            onTopPull?.invoke(distance)
            if (before.isFinite() && topPullExpansionPx.isFinite()) {
                val remaining = movement - (topPullExpansionPx - before)
                if (remaining < 0f) scrollBy(0, (-remaining / .55f).toInt())
            }
            pullDistance = distance
        }

        private val settleHeading: Runnable =
            Runnable {
                if (!sectionSnapEnabled || !isUserScrollEnabled) return@Runnable
                if (scrollY != settleScrollY) {
                    settleScrollY = scrollY
                    postDelayed(settleHeading, 90L)
                    return@Runnable
                }
                val headings = mutableListOf<Int>()

                fun collect(view: View) {
                    if (view.visibility != View.VISIBLE) return
                    if (view.tag == "settings_scroll_title" || view.tag == "settings_snap_heading") {
                        val rect = android.graphics.Rect()
                        view.getDrawingRect(rect)
                        offsetDescendantRectToMyCoords(view, rect)
                        headings += rect.top + (if (view.tag == "settings_scroll_title") view.height else 0) - (56 * density).toInt()
                    }
                    if (view is ViewGroup) for (index in 0 until view.childCount) collect(view.getChildAt(index))
                }
                if (isNotEmpty()) collect(getChildAt(0))
                val limit = ((getChildAt(0)?.height ?: 0) - height + paddingTop + paddingBottom).coerceAtLeast(0)
                settingsSnapTarget(scrollY, headings, 0f, density, limit)?.let { animateHeading(it, 320L) }
            }

        override fun dispatchTouchEvent(event: MotionEvent): Boolean {
            if (event.actionMasked == MotionEvent.ACTION_DOWN) {
                if (!headerScroller.isFinished) {
                    headerScroller.forceFinished(true)
                    removeCallbacks(continueHeaderFling)
                    onTopPullFinished?.invoke(0f)
                }
                pullDistance = 0f
                removeCallbacks(settleHeading)
                headingAnimator?.cancel()
                velocity?.recycle()
                velocity = VelocityTracker.obtain()
                gestureStartX = event.x
                gestureStartY = event.y
                gestureStartScrollY = scrollY
                gestureStop = null
                openingTitle = false
            }
            velocity?.addMovement(event)
            val before = scrollY
            if (sectionSnapEnabled && event.actionMasked == MotionEvent.ACTION_MOVE && event.pointerCount == 1 && gestureStop == null) {
                val dy = event.y - gestureStartY
                if (kotlin.math.abs(dy) > ViewConfiguration.get(context).scaledTouchSlop && kotlin.math.abs(dy) > kotlin.math.abs(event.x - gestureStartX)) {
                    gestureStop = settingsTitleStop(gestureStartScrollY, titleStopPx, dy, (2f * density).toInt())
                    openingTitle = dy > 0 && gestureStartScrollY <= titleStopPx
                }
            }
            val handled = super.dispatchTouchEvent(event)
            val stop = gestureStop
            if (stop != null && event.actionMasked == MotionEvent.ACTION_MOVE && (gestureStartScrollY < stop && scrollY > stop || gestureStartScrollY > stop && scrollY < stop)) {
                scrollTo(0, stop)
            }
            if (event.actionMasked == MotionEvent.ACTION_DOWN) {
                rebound?.cancel()
                stretch = 0f
                isDragging = false
            }
            if (isUserScrollEnabled &&
                isDragging &&
                gestureStop == null &&
                !topPullTracking &&
                event.actionMasked == MotionEvent.ACTION_MOVE &&
                event.pointerCount == 1 &&
                (canScrollVertically(-1) || canScrollVertically(1))
            ) {
                val leftover = event.y - lastTouchY + scrollY - before
                val atEdge = if (leftover > 0f) !canScrollVertically(-1) else !canScrollVertically(1)
                stretch = if (atEdge) (stretch + leftover * .24f).coerceIn(-stretchLimit, stretchLimit) else 0f
                invalidate()
            }
            lastTouchY = event.y
            if (event.actionMasked == MotionEvent.ACTION_UP || event.actionMasked == MotionEvent.ACTION_CANCEL) {
                releaseStretch()
                isDragging = false
                velocity?.computeCurrentVelocity(1000)
                val speed = (velocity?.yVelocity ?: 0f) / resources.displayMetrics.density
                val dx = kotlin.math.abs(event.x - gestureStartX)
                val dy = kotlin.math.abs(event.y - gestureStartY)
                if (event.actionMasked == MotionEvent.ACTION_UP && sectionSnapEnabled && titleStopPx > 0 && scrollY in 1 until titleStopPx && scrollY != gestureStartScrollY) {
                    animateHeading(if (openingTitle) 0 else titleStopPx, 320L)
                } else if (event.actionMasked == MotionEvent.ACTION_UP && sectionSnapEnabled && scrollY != gestureStartScrollY && dy > ViewConfiguration.get(context).scaledTouchSlop && dy > dx && kotlin.math.abs(speed) <= 600f) {
                    settleScrollY = scrollY
                    postDelayed(settleHeading, 90L)
                }
                gestureStop = null
                velocity?.recycle()
                velocity = null
            }
            return handled
        }

        override fun onDetachedFromWindow() {
            rebound?.cancel()
            stretch = 0f
            headerScroller.forceFinished(true)
            removeCallbacks(continueHeaderFling)
            removeCallbacks(settleHeading)
            headingAnimator?.cancel()
            velocity?.recycle()
            velocity = null
            super.onDetachedFromWindow()
        }

        override fun onInterceptTouchEvent(event: MotionEvent): Boolean {
            if (!isUserScrollEnabled) return false
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    downX = event.x
                    downY = event.y
                    topPullTracking = false
                }
                MotionEvent.ACTION_POINTER_DOWN -> return false
                MotionEvent.ACTION_MOVE -> {
                    if (event.pointerCount > 1) return false
                    val dx = kotlin.math.abs(event.x - downX)
                    val dy = event.y - downY
                    if (gestureStop == null && topPullEnabled && scrollY == 0 && kotlin.math.abs(dy) > ViewConfiguration.get(context).scaledTouchSlop && kotlin.math.abs(dy) > dx && (dy > 0f || topPullExpanded)) {
                        topPullTracking = true
                        return true
                    }
                    if (dx > kotlin.math.abs(dy)) return false
                }
            }
            return super.onInterceptTouchEvent(event).also { isDragging = it }
        }

        override fun onTouchEvent(event: MotionEvent): Boolean {
            if (!isUserScrollEnabled) return false
            if (!topPullTracking && gestureStop == null && topPullEnabled && scrollY == 0 && event.actionMasked == MotionEvent.ACTION_MOVE && event.pointerCount == 1) {
                val dy = event.y - downY
                val dx = kotlin.math.abs(event.x - downX)
                if (kotlin.math.abs(dy) > ViewConfiguration.get(context).scaledTouchSlop && kotlin.math.abs(dy) > dx && (dy > 0f || topPullExpanded)) topPullTracking = true
            }
            if (topPullTracking) {
                when (event.actionMasked) {
                    MotionEvent.ACTION_MOVE -> consumeHeaderDistance((event.y - downY) * .55f)
                    MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                        topPullTracking = false
                        velocity?.computeCurrentVelocity(1000)
                        val speed = if (event.actionMasked == MotionEvent.ACTION_UP) velocity?.yVelocity ?: 0f else 0f
                        if (topPullExpansionPx.isFinite() && kotlin.math.abs(speed) >= ViewConfiguration.get(context).scaledMinimumFlingVelocity) {
                            flingStartDistance = pullDistance
                            headerScroller.fling(0, 0, 0, (speed * .55f).toInt(), 0, 0, -1_000_000, 1_000_000)
                            postOnAnimation(continueHeaderFling)
                        } else {
                            onTopPullFinished?.invoke(0f)
                        }
                    }
                }
                return true
            }
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    downX = event.x
                    downY = event.y
                }
                MotionEvent.ACTION_UP -> {
                    val touchSlop = ViewConfiguration.get(context).scaledTouchSlop
                    if (
                        kotlin.math.abs(event.x - downX) <= touchSlop &&
                        kotlin.math.abs(event.y - downY) <= touchSlop
                    ) {
                        performClick()
                    }
                }
            }
            return super.onTouchEvent(event)
        }

        override fun performClick(): Boolean = super.performClick()
    }
