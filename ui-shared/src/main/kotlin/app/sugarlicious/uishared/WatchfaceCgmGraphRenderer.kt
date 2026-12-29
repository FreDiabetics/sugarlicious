package app.sugarlicious.uishared

import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Rect
import androidx.core.graphics.withSave
import app.sugarlicious.model.CgmQuality
import app.sugarlicious.model.CgmThresholds
import app.sugarlicious.model.GlucoseSample
import app.sugarlicious.model.GlucoseUnit
import app.sugarlicious.model.GraphTimeWindow
import app.sugarlicious.model.RelativeGraphTimeAxis
import app.sugarlicious.model.TherapyDisplayFormatter
import kotlin.math.roundToInt
import kotlin.math.sqrt

enum class WatchfaceGraphLayer {
    ALL,
    OUTSIDE_RANGE,
    BELOW_RANGE,
    IN_RANGE,
    ABOVE_RANGE,
    ;

    internal fun accepts(value: Double, thresholds: CgmThresholds): Boolean =
        when (this) {
            ALL -> true
            OUTSIDE_RANGE -> value < thresholds.lowMgDl || value > thresholds.highMgDl
            BELOW_RANGE -> value < thresholds.lowMgDl
            IN_RANGE -> value >= thresholds.lowMgDl && value <= thresholds.highMgDl
            ABOVE_RANGE -> value > thresholds.highMgDl
        }

    internal fun showsThreshold(high: Boolean): Boolean =
        when (this) {
            ALL, OUTSIDE_RANGE -> true
            BELOW_RANGE -> !high
            IN_RANGE -> false
            ABOVE_RANGE -> high
        }
}

data class WatchfaceGraphRangeInk(
    val low: Int,
    val target: Int,
    val high: Int,
    val guideColor: Int? = null,
    val includeAlarmLimits: Boolean = false,
) {
    companion object {
        fun compact(low: Int, high: Int) =
            WatchfaceGraphRangeInk(low, Color.WHITE, high, 0x80FFFFFF.toInt(), includeAlarmLimits = true)

        val ORBIT_NORMAL = WatchfaceGraphRangeInk(Color.WHITE, Color.WHITE, Color.WHITE, guideColor = 0xFFFF5F0D.toInt())
        val ORBIT_NORMAL_MASK = ORBIT_NORMAL.copy(guideColor = Color.WHITE)
    }
}

/** Transparent, monochrome complication artwork. The receiving watchface owns color and framing. */
object WatchfaceGraphTarget {
    const val DEFAULT_SHADE = 0x1AFFFFFF
    const val LOW = 70.0
    const val HIGH = 180.0

    fun axisThresholds(thresholds: CgmThresholds) =
        thresholds.copy(
            lowMgDl = minOf(thresholds.lowMgDl, LOW),
            highMgDl = maxOf(thresholds.highMgDl, HIGH),
        )

    fun draw(canvas: Canvas, left: Float, right: Float, y: (Double) -> Float, shadeColor: Int = DEFAULT_SHADE) {
        val shade = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = shadeColor }
        canvas.drawRect(left, y(HIGH), right, y(LOW), shade)
    }
}

object WatchfaceCgmGraphRenderer {
    const val HISTORY_MS = 90 * 60_000L

    fun render(
        canvas: Canvas,
        width: Int,
        height: Int,
        history: List<GlucoseSample>,
        window: GraphTimeWindow,
        thresholds: CgmThresholds,
        color: Int = Color.WHITE,
        targetLines: Boolean = true,
        semicircle: Boolean = false,
        showThresholdLabels: Boolean = semicircle,
        activeIdentity: app.sugarlicious.model.CgmGraphSensorIdentity? =
            app.sugarlicious.model.CgmGraphHistoryPresentation
                .latestIdentity(history),
        inRangeColor: Int? = null,
        layer: WatchfaceGraphLayer = WatchfaceGraphLayer.ALL,
        maximumMgDl: Int = WearCgmGraphScale.MAXIMUM_MG_DL.toInt(),
        displayUnit: GlucoseUnit = GlucoseUnit.MG_DL,
        showMaximum: Boolean = false,
        pointColorThresholds: CgmThresholds = thresholds,
        dynamicScale: Boolean = false,
        compactLowRange: Boolean = false,
        showTimeAxis: Boolean = false,
        inRangeCanvas: Canvas? = null,
        rangeInk: WatchfaceGraphRangeInk? = null,
        drawSamples: Boolean = true,
        alwaysShowThresholdGuides: Boolean = false,
        usePopupWindow: Boolean = false,
        showFixedTarget: Boolean = false,
        fixedTargetCanvas: Canvas? = null,
        fixedTargetColor: Int = WatchfaceGraphTarget.DEFAULT_SHADE,
    ) {
        // Native faces composite the monochrome base with a separate, tintable in-range image.
        require(inRangeCanvas == null || (layer == WatchfaceGraphLayer.ALL && semicircle && !showTimeAxis))
        if (width <= 0 || height <= 0 || !thresholds.isValid) return
        val displayWindow = if (usePopupWindow) window else GraphTimeWindow.live(window.endEpochMs, HISTORY_MS)
        val samples =
            history
                .filter {
                    it.quality == CgmQuality.VALID &&
                        it.valueMgDl.isFinite() &&
                        it.valueMgDl in 20.0..1_000.0 &&
                        it.measuredAtEpochMs in displayWindow.startEpochMs..displayWindow.endEpochMs
                }.sortedBy(GlucoseSample::measuredAtEpochMs)
                .distinctBy { listOf(it.sensorId, it.sessionId, it.source, it.measuredAtEpochMs) }
        val drawMaximum = showMaximum && !dynamicScale && !semicircle && layer != WatchfaceGraphLayer.IN_RANGE
        val drawGuides = targetLines && layer != WatchfaceGraphLayer.IN_RANGE && (alwaysShowThresholdGuides || samples.isNotEmpty())
        if (samples.isEmpty() && !drawMaximum && !drawGuides && !showFixedTarget) return

        // The base and tinted layers share bounds from every visible sample before color filtering.
        val axisThresholds = if (showFixedTarget) WatchfaceGraphTarget.axisThresholds(thresholds) else thresholds
        val yScale =
            when {
                dynamicScale -> WearCgmGraphScale.complicationAxis(samples, axisThresholds)
                compactLowRange -> WearCgmGraphScale.popupAxis(maximumMgDl)
                else -> WearCgmGraphScale.fixedAxis(maximumMgDl)
            }
        val unit = minOf(width / 200f, height / 70f)
        // Keep genuine samples inside the semicircle's inscribed plot rectangle. Clipping an
        // ordinary edge-to-edge rectangular plot would silently hide the oldest/newest dots.
        // Never bend equal glucose levels to follow the curved mask.
        val popupLabels = showThresholdLabels && !semicircle
        val labels = WatchfaceGraphLabels(width.toFloat(), height.toFloat(), displayUnit, thresholds)
        val label = labels.paint

        fun labelText(value: Double) = labels.text(value)

        val scaleMinimum = yScale.bounds.minimum
        val scaleMaximum = yScale.bounds.maximum
        val maximumLabel = labelText(scaleMaximum)
        val minimumLabel = labelText(scaleMinimum)
        val endpointPaint =
            Paint(label).apply {
                SystemTypography.apply(this, emphasized = false)
                textAlign = Paint.Align.LEFT
            }
        val labelHeight = label.descent() - label.ascent() + 4f * unit
        val endpointBaselineOffset = -(endpointPaint.ascent() + endpointPaint.descent()) / 2f
        val maximumBaseline = labelHeight + 3f * unit + endpointBaselineOffset
        val timeAxisReserve = if (showTimeAxis) labelHeight else 0f
        val graphHeight = height - timeAxisReserve
        val preferredMinimumBaseline = graphHeight - labelHeight + endpointBaselineOffset
        val packedApex =
            semicircle &&
                alwaysShowThresholdGuides &&
                layer in
                setOf(
                    WatchfaceGraphLayer.BELOW_RANGE,
                    WatchfaceGraphLayer.IN_RANGE,
                    WatchfaceGraphLayer.ABOVE_RANGE,
                )
        val top =
            if (semicircle) {
                height * .36f
            } else if (popupLabels) {
                if (drawMaximum) 2.5f * labelHeight else labelHeight
            } else {
                0f
            }
        val inset =
            if (semicircle) {
                val radius = width / 2f
                val safeTop = (top - 4.4f * unit).coerceAtLeast(0f)
                maxOf(width * .16f, radius - sqrt((radius * radius - (radius - safeTop) * (radius - safeTop)).coerceAtLeast(0f)) + 4.4f * unit)
            } else {
                WatchfaceGraphDots.EDGE_INSET * unit
            }
        val left = inset
        val bottom =
            when {
                popupLabels && yScale.lowerBand != null -> graphHeight - 1.6f * labelHeight
                popupLabels -> {
                    val ordinaryBottom = graphHeight - labelHeight
                    val lowRatio = yScale.ratio(thresholds.lowMgDl).toFloat()
                    val lowY = ordinaryBottom - lowRatio * (ordinaryBottom - top)
                    if (drawMaximum && lowY + labelHeight > height - 1.5f * labelHeight) height - 2.5f * labelHeight else ordinaryBottom
                }
                semicircle -> {
                    val usualBottom = height * .92f
                    val lowY = usualBottom - yScale.ratio(thresholds.lowMgDl).toFloat() * (usualBottom - top)
                    val lowText = labelText(thresholds.lowMgDl)
                    val ink = Rect()
                    label.getTextBounds(lowText, 0, lowText.length, ink)
                    val reserve = ink.height() + 3f * unit
                    if (showThresholdLabels && lowY + reserve > height) minOf(usualBottom, height - reserve) else usualBottom
                }
                else -> height.toFloat()
            }
        if (bottom <= top) return

        fun y(value: Double) = bottom - yScale.ratio(value).toFloat() * (bottom - top)

        // Match the horizontal span of the guide lines, even with no readings.
        val guideInset = if (semicircle) inset - 5.4f * unit else 0f
        val guideEnd = width - guideInset
        if (showFixedTarget && drawSamples && (layer == WatchfaceGraphLayer.IN_RANGE || layer == WatchfaceGraphLayer.ALL)) {
            WatchfaceGraphTarget.draw(fixedTargetCanvas ?: canvas, guideInset, guideEnd, ::y, fixedTargetColor)
        }

        fun labelBaseline(value: Double, ink: Rect) = labels.baseline(value, y(value), ink)

        val visibleThresholds =
            listOf(thresholds.highMgDl, thresholds.lowMgDl)
                .filter { layer.showsThreshold(high = it == thresholds.highMgDl) }
                .filter(yScale::includes)
                .filterNot { drawMaximum && (it == scaleMinimum || it == scaleMaximum) }
        val minimumBaseline =
            if (compactLowRange && popupLabels && drawMaximum) {
                val lowLabelBottom =
                    if (thresholds.lowMgDl in visibleThresholds) {
                        val ink = label.graphLabelInk(labelText(thresholds.lowMgDl))
                        labelBaseline(thresholds.lowMgDl, ink) + ink.bottom
                    } else {
                        bottom
                    }
                val ink = endpointPaint.graphLabelInk(minimumLabel)
                minOf(graphHeight - 4f * unit - ink.bottom, maxOf(bottom, lowLabelBottom) + unit - ink.top)
            } else {
                preferredMinimumBaseline
            }
        val popupColumnLeft =
            if (popupLabels) {
                val endpoints =
                    if (drawMaximum) {
                        listOf(maximumLabel to maximumBaseline, minimumLabel to minimumBaseline)
                    } else {
                        emptyList()
                    }
                labels.columnLeft(visibleThresholds, ::y, endpointPaint, endpoints)
            } else {
                width.toFloat()
            }
        val right = popupColumnLeft - inset
        if (right <= left) return

        fun x(sample: GlucoseSample) = displayWindow.plotX(sample.measuredAtEpochMs, left, right - left)

        fun toneColor(level: Int): Int {
            if (layer == WatchfaceGraphLayer.BELOW_RANGE || layer == WatchfaceGraphLayer.ABOVE_RANGE) return color
            val tone = level / 255f
            return Color.argb(Color.alpha(color), (Color.red(color) * tone).roundToInt(), (Color.green(color) * tone).roundToInt(), (Color.blue(color) * tone).roundToInt())
        }

        fun scaleInk(high: Boolean): Int =
            if (rangeInk != null) {
                labels.ink(high)
            } else {
                toneColor(if (high) 184 else 120)
            }
        if (drawMaximum) {
            endpointPaint.color = if (rangeInk == null) graphScaleEndpointColor(scaleInk(high = true)) else scaleInk(high = true)
            canvas.drawText(maximumLabel, popupColumnLeft, maximumBaseline, endpointPaint)
            endpointPaint.color = if (rangeInk == null) graphScaleEndpointColor(scaleInk(high = false)) else scaleInk(high = false)
            canvas.drawText(minimumLabel, popupColumnLeft, minimumBaseline, endpointPaint)
        }
        if (showTimeAxis) {
            val axisPaint =
                Paint(endpointPaint).apply {
                    this.color = if (rangeInk == null) toneColor(184) else scaleInk(high = false)
                    strokeWidth = unit
                }
            val baseline = height - 4f * unit - axisPaint.descent()
            val tickBottom = baseline + axisPaint.ascent() - 2f * unit
            if (usePopupWindow) {
                val period = if (window.durationMs == HISTORY_MS) "1,5h" else "${window.durationMs / 3_600_000L}h"
                axisPaint.textAlign = Paint.Align.LEFT
                canvas.drawText(period, left, baseline, axisPaint)
            }
            RelativeGraphTimeAxis
                .ticks(displayWindow.startEpochMs, displayWindow.endEpochMs, window.endEpochMs)
                .forEach { tick ->
                    if (tick.timestampEpochMs == displayWindow.startEpochMs) return@forEach
                    val tickX = displayWindow.plotX(tick.timestampEpochMs, left, right - left)
                    axisPaint.textAlign = if (tick.hoursBack == 0) Paint.Align.RIGHT else Paint.Align.CENTER
                    canvas.drawLine(tickX, tickBottom - 3f * unit, tickX, tickBottom, axisPaint)
                    canvas.drawText(tick.label, tickX, baseline, axisPaint)
                }
        }
        val current =
            samples.lastOrNull {
                !app.sugarlicious.model.CgmGraphHistoryPresentation
                    .isRetired(it, activeIdentity)
            }

        val historicalRadius = WatchfaceGraphDots.HISTORY_RADIUS * unit
        val currentRadius = WatchfaceGraphDots.CURRENT_RADIUS * unit
        val currentStroke = WatchfaceGraphDots.CURRENT_STROKE * unit
        // ApeX composites three color bands and Orbit can tint guides separately.
        // Reserve every point in each guide layer, including the hollow current ring.
        val pointMask =
            if (semicircle && drawGuides && samples.isNotEmpty()) {
                Path().apply {
                    for (sample in samples) {
                        val radius = if (sample == current) currentRadius + currentStroke / 2 else historicalRadius
                        addCircle(x(sample), y(sample.valueMgDl), radius, Path.Direction.CW)
                    }
                }
            } else {
                null
            }

        if (drawGuides) {
            val guide =
                Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    strokeWidth = (if (alwaysShowThresholdGuides) 2.4f else 1.4f) * unit
                }

            // The ApeX bands are downscaled independently by WFF. Give both guides a
            // pixel-aligned, opaque core so sampling cannot make one look faint.
            fun drawGuide(value: Double, ink: Int) =
                canvas.withSave {
                    if (pointMask != null) canvas.clipOutPath(pointMask)
                    guide.color = ink
                    val position = y(value)
                    if (packedApex) {
                        val heightPx = (3.2f * unit).roundToInt().coerceAtLeast(2)
                        val topPx = (position - heightPx / 2f).roundToInt().toFloat()
                        canvas.drawRect(guideInset, topPx, guideEnd, topPx + heightPx, guide)
                    } else {
                        canvas.drawLine(guideInset, position, guideEnd, position, guide)
                    }
                }
            if (layer.showsThreshold(high = true) && yScale.includes(thresholds.highMgDl)) {
                drawGuide(thresholds.highMgDl, rangeInk?.guideColor ?: rangeInk?.high ?: toneColor(184))
            }
            if (layer.showsThreshold(high = false) && yScale.includes(thresholds.lowMgDl)) {
                drawGuide(thresholds.lowMgDl, rangeInk?.guideColor ?: rangeInk?.low ?: toneColor(120))
            }
            if (showThresholdLabels) {
                label.textAlign = if (popupLabels) Paint.Align.LEFT else Paint.Align.RIGHT
                visibleThresholds.forEach { value ->
                    label.color = scaleInk(high = value == thresholds.highMgDl)
                    val text = labelText(value)
                    val ink = Rect()
                    label.getTextBounds(text, 0, text.length, ink)
                    val baseline = labelBaseline(value, ink)
                    val labelX =
                        if (popupLabels) {
                            popupColumnLeft
                        } else {
                            val outerY = (baseline + ink.top).coerceAtLeast(0f)
                            val radius = width / 2f
                            val edge = radius + sqrt((radius * radius - (radius - outerY) * (radius - outerY)).coerceAtLeast(0f))
                            val rightBearing = label.measureText(text) - ink.right
                            edge + rightBearing - unit
                        }
                    canvas.drawText(text, labelX, baseline, label)
                }
            }
        }
        if (!drawSamples || samples.isEmpty()) return
        val dot = Paint(Paint.ANTI_ALIAS_FLAG).apply { this.color = color }

        fun accepts(value: Double): Boolean {
            if (rangeInk?.includeAlarmLimits == true) {
                if (value == pointColorThresholds.lowMgDl) return layer == WatchfaceGraphLayer.ALL || layer == WatchfaceGraphLayer.BELOW_RANGE
                if (value == pointColorThresholds.highMgDl) return layer == WatchfaceGraphLayer.ALL || layer == WatchfaceGraphLayer.ABOVE_RANGE
            }
            return layer.accepts(value, pointColorThresholds)
        }

        fun pointColor(value: Double): Int {
            if (rangeInk != null) {
                return when {
                    rangeInk.includeAlarmLimits && value == pointColorThresholds.lowMgDl -> rangeInk.low
                    rangeInk.includeAlarmLimits && value == pointColorThresholds.highMgDl -> rangeInk.high
                    value < pointColorThresholds.lowMgDl -> rangeInk.low
                    value > pointColorThresholds.highMgDl -> rangeInk.high
                    else -> rangeInk.target
                }
            }
            if (inRangeColor != null) return if (WatchfaceGraphLayer.IN_RANGE.accepts(value, pointColorThresholds)) inRangeColor else color
            val tone =
                when {
                    value < pointColorThresholds.lowMgDl -> 120
                    value > pointColorThresholds.highMgDl -> 184
                    else -> 255
                }
            return toneColor(tone)
        }

        fun drawHistoricalDot(target: Canvas, sample: GlucoseSample, color: Int, retired: Boolean) {
            dot.color = color
            dot.style = if (retired) Paint.Style.STROKE else Paint.Style.FILL
            if (retired) {
                dot.strokeWidth = app.sugarlicious.model.CgmGraphHistoryPresentation.RETIRED_OUTLINE_WIDTH_DP * unit
                dot.alpha = app.sugarlicious.model.CgmGraphHistoryPresentation.RETIRED_ALPHA
            }
            target.drawCircle(x(sample), y(sample.valueMgDl), historicalRadius, dot)
        }

        val currentHole =
            current?.takeUnless { packedApex }?.let {
                Path().apply { addCircle(x(it), y(it.valueMgDl), currentRadius, Path.Direction.CW) }
            }
        canvas.withSave {
            val rangeSave = inRangeCanvas?.save()
            try {
                if (currentHole != null) {
                    canvas.clipOutPath(currentHole)
                    inRangeCanvas?.clipOutPath(currentHole)
                }
                samples.forEach { sample ->
                    if (sample == current || !accepts(sample.valueMgDl)) return@forEach
                    val retired =
                        app.sugarlicious.model.CgmGraphHistoryPresentation
                            .isRetired(sample, activeIdentity)
                    drawHistoricalDot(canvas, sample, pointColor(sample.valueMgDl), retired)
                    if (inRangeCanvas != null && WatchfaceGraphLayer.IN_RANGE.accepts(sample.valueMgDl, pointColorThresholds)) {
                        drawHistoricalDot(inRangeCanvas, sample, Color.WHITE, retired)
                    }
                }
            } finally {
                if (rangeSave != null) inRangeCanvas.restoreToCount(rangeSave)
            }
        }
        if (current == null || !accepts(current.valueMgDl)) return
        val currentX = x(current)
        val currentY = y(current.valueMgDl)

        fun drawCurrent(target: Canvas, color: Int) {
            // Orbit's opaque center hides guide labels beneath the newest sample.
            if (semicircle && !packedApex) {
                dot.style = Paint.Style.FILL
                dot.color = Color.BLACK
                target.drawCircle(currentX, currentY, currentRadius, dot)
            }
            // The ring marks the newest real sample, never the wall-clock edge.
            dot.color = color
            dot.style = Paint.Style.STROKE
            dot.strokeWidth = currentStroke
            target.drawCircle(currentX, currentY, currentRadius, dot)
        }
        drawCurrent(canvas, pointColor(current.valueMgDl))
        if (inRangeCanvas != null && WatchfaceGraphLayer.IN_RANGE.accepts(current.valueMgDl, pointColorThresholds)) {
            drawCurrent(inRangeCanvas, Color.WHITE)
        }
    }
}

object WatchfaceGraphDots {
    const val HISTORY_RADIUS = 3.1f
    const val CURRENT_RADIUS = 4.4f
    const val CURRENT_STROKE = 1.25f
    const val EDGE_INSET = 4.5f
}

/** The popup uses a single right-hand column, outside the plot, even for long mmol/L labels. */
class WatchfaceGraphLabels(
    private val width: Float,
    private val height: Float,
    private val displayUnit: GlucoseUnit,
    private val thresholds: CgmThresholds,
) {
    private val unit = minOf(width / 200f, height / 70f)
    internal val paint =
        Paint(Paint.ANTI_ALIAS_FLAG).apply {
            textSize = 12f * unit
            textAlign = Paint.Align.RIGHT
            SystemTypography.apply(this, emphasized = true)
        }

    internal fun text(value: Double) = TherapyDisplayFormatter.glucose(value, displayUnit)

    internal fun ink(high: Boolean) = if (high) Color.WHITE else Color.LTGRAY

    internal fun baseline(value: Double, y: Float, bounds: Rect): Float =
        if (value == thresholds.lowMgDl) {
            minOf(y + 2f * unit - bounds.top, height - bounds.bottom - unit)
        } else {
            y - 2f * unit
        }

    internal fun columnLeft(
        values: List<Double>,
        y: (Double) -> Float,
        endpointPaint: Paint = paint,
        endpoints: List<Pair<String, Float>> = emptyList(),
    ): Float {
        val cornerRadius = width * .13f
        var widest = 0f
        var cornerInset = 0f

        fun reserve(text: String, baseline: Float, bounds: Rect, font: Paint) {
            val edgeDistance = minOf(baseline + bounds.top, height - baseline - bounds.bottom)
            val offset = (cornerRadius - edgeDistance).coerceIn(0f, cornerRadius)
            val inset = cornerRadius - sqrt((cornerRadius * cornerRadius - offset * offset).coerceAtLeast(0f))
            widest = maxOf(widest, font.measureText(text))
            cornerInset = maxOf(cornerInset, inset)
        }

        for (value in values) {
            val text = text(value)
            val bounds = paint.graphLabelInk(text)
            reserve(text, baseline(value, y(value), bounds), bounds, paint)
        }
        for ((text, baseline) in endpoints) {
            reserve(text, baseline, endpointPaint.graphLabelInk(text), endpointPaint)
        }
        return width - cornerInset - widest - 2f * unit
    }

    /** Draw only the two alarm labels and return the right edge available to the plot. */
    fun drawLimits(canvas: Canvas, color: Int, y: (Double) -> Float): Float {
        val values = listOf(thresholds.highMgDl, thresholds.lowMgDl)
        val column = columnLeft(values, y)
        paint.textAlign = Paint.Align.LEFT
        for (value in values) {
            val text = text(value)
            paint.color = color
            canvas.drawText(text, column, baseline(value, y(value), paint.graphLabelInk(text)), paint)
        }
        return column - WatchfaceGraphDots.EDGE_INSET * unit
    }
}
