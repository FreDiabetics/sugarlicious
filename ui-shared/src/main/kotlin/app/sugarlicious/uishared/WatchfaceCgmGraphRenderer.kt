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
) {
    companion object {
        val ORBIT_NORMAL = WatchfaceGraphRangeInk(Color.WHITE, Color.WHITE, Color.WHITE, guideColor = 0xFFFF5F0D.toInt())
        val ORBIT_NORMAL_MASK = ORBIT_NORMAL.copy(guideColor = Color.WHITE)
    }
}

/** Transparent, monochrome complication artwork. The receiving watchface owns color and framing. */
object WatchfaceCgmGraphRenderer {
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
    ) {
        // Native faces composite the monochrome base with a separate, tintable in-range image.
        require(inRangeCanvas == null || (layer == WatchfaceGraphLayer.ALL && semicircle && !showTimeAxis))
        if (width <= 0 || height <= 0 || !thresholds.isValid) return
        val displayWindow = GraphTimeWindow.live(window.endEpochMs, 5_400_000L)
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
        if (samples.isEmpty() && !drawMaximum) return

        // The base and tinted layers share bounds from every visible sample before color filtering.
        val yScale =
            when {
                dynamicScale -> WearCgmGraphScale.complicationAxis(samples, thresholds)
                compactLowRange -> WearCgmGraphScale.popupAxis(maximumMgDl)
                else -> WearCgmGraphScale.fixedAxis(maximumMgDl)
            }
        val unit = minOf(width / 200f, height / 70f)
        // Keep genuine samples inside the semicircle's inscribed plot rectangle. Clipping an
        // ordinary edge-to-edge rectangular plot would silently hide the oldest/newest dots.
        // Never bend equal glucose levels to follow the curved mask.
        val popupLabels = showThresholdLabels && !semicircle
        val label =
            Paint(Paint.ANTI_ALIAS_FLAG).apply {
                textSize = 12f * unit
                textAlign = Paint.Align.RIGHT
                SystemTypography.apply(this, emphasized = true)
            }

        fun labelText(value: Double) = TherapyDisplayFormatter.glucose(value, displayUnit)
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
                4.5f * unit
            }
        val left = inset
        val bottom =
            when {
                popupLabels && yScale.lowerBand != null -> graphHeight - 1.6f * labelHeight
                popupLabels -> {
                    val ordinaryBottom = height - labelHeight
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

        fun labelBaseline(value: Double, ink: Rect): Float =
            if (value == thresholds.lowMgDl) {
                minOf(y(value) + 2f * unit - ink.top, height - ink.bottom - unit)
            } else {
                y(value) - 2f * unit
            }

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
                val cornerRadius = width * .13f
                val ink = Rect()

                fun cornerInsetAt(baseline: Float): Float {
                    val edgeDistance = minOf(baseline + ink.top, height - baseline - ink.bottom)
                    val offset = (cornerRadius - edgeDistance).coerceIn(0f, cornerRadius)
                    return cornerRadius - sqrt((cornerRadius * cornerRadius - offset * offset).coerceAtLeast(0f))
                }

                val limitInset =
                    visibleThresholds.maxOfOrNull { value ->
                        val text = labelText(value)
                        label.getTextBounds(text, 0, text.length, ink)
                        cornerInsetAt(labelBaseline(value, ink))
                    } ?: 0f
                val limitWidth = visibleThresholds.maxOfOrNull { value -> label.measureText(labelText(value)) } ?: 0f
                val widest = if (drawMaximum) maxOf(limitWidth, endpointPaint.measureText(maximumLabel), endpointPaint.measureText(minimumLabel)) else limitWidth
                endpointPaint.getTextBounds(maximumLabel, 0, maximumLabel.length, ink)
                val upperInset = cornerInsetAt(maximumBaseline)
                endpointPaint.getTextBounds(minimumLabel, 0, minimumLabel.length, ink)
                val cornerInset = if (drawMaximum) maxOf(limitInset, upperInset, cornerInsetAt(minimumBaseline)) else limitInset
                width - cornerInset - widest - 2f * unit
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
                if (high) Color.WHITE else Color.LTGRAY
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
        if (samples.isEmpty()) return
        if (targetLines && layer != WatchfaceGraphLayer.IN_RANGE) {
            // Leave room beyond the outer edge of the newest sample's ring.
            val guideInset = if (semicircle) inset - 5.4f * unit else 0f
            val guideEnd = width - guideInset
            val guide =
                Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    strokeWidth = 1.4f * unit
                }
            if (layer.showsThreshold(high = true) && yScale.includes(thresholds.highMgDl)) {
                guide.color = rangeInk?.guideColor ?: rangeInk?.high ?: toneColor(184)
                canvas.drawLine(guideInset, y(thresholds.highMgDl), guideEnd, y(thresholds.highMgDl), guide)
            }
            if (layer.showsThreshold(high = false) && yScale.includes(thresholds.lowMgDl)) {
                guide.color = rangeInk?.guideColor ?: rangeInk?.low ?: toneColor(120)
                canvas.drawLine(guideInset, y(thresholds.lowMgDl), guideEnd, y(thresholds.lowMgDl), guide)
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
        if (!drawSamples) return
        val dot = Paint(Paint.ANTI_ALIAS_FLAG).apply { this.color = color }

        fun pointColor(value: Double): Int {
            if (rangeInk != null) {
                return when {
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
        val current =
            samples.lastOrNull {
                !app.sugarlicious.model.CgmGraphHistoryPresentation
                    .isRetired(it, activeIdentity)
            }

        fun drawHistoricalDot(target: Canvas, sample: GlucoseSample, color: Int, retired: Boolean) {
            dot.color = color
            dot.style = if (retired) Paint.Style.STROKE else Paint.Style.FILL
            if (retired) {
                dot.strokeWidth = app.sugarlicious.model.CgmGraphHistoryPresentation.RETIRED_OUTLINE_WIDTH_DP * unit
                dot.alpha = app.sugarlicious.model.CgmGraphHistoryPresentation.RETIRED_ALPHA
            }
            target.drawCircle(x(sample), y(sample.valueMgDl), 3.1f * unit, dot)
        }

        val currentHole = current?.let { Path().apply { addCircle(x(it), y(it.valueMgDl), 4.4f * unit, Path.Direction.CW) } }
        canvas.withSave {
            val rangeSave = inRangeCanvas?.save()
            try {
                if (currentHole != null) {
                    canvas.clipOutPath(currentHole)
                    inRangeCanvas?.clipOutPath(currentHole)
                }
                samples.forEach { sample ->
                    if (sample == current || !layer.accepts(sample.valueMgDl, thresholds)) return@forEach
                    val retired =
                        app.sugarlicious.model.CgmGraphHistoryPresentation
                            .isRetired(sample, activeIdentity)
                    drawHistoricalDot(canvas, sample, pointColor(sample.valueMgDl), retired)
                    if (inRangeCanvas != null && WatchfaceGraphLayer.IN_RANGE.accepts(sample.valueMgDl, thresholds)) {
                        drawHistoricalDot(inRangeCanvas, sample, Color.WHITE, retired)
                    }
                }
            } finally {
                if (rangeSave != null) inRangeCanvas.restoreToCount(rangeSave)
            }
        }
        if (current == null || !layer.accepts(current.valueMgDl, thresholds)) return
        val currentX = x(current)
        val currentY = y(current.valueMgDl)

        fun drawCurrent(target: Canvas, color: Int) {
            // Orbit's opaque center hides guide labels beneath the newest sample.
            if (semicircle) {
                dot.style = Paint.Style.FILL
                dot.color = Color.BLACK
                target.drawCircle(currentX, currentY, 4.4f * unit, dot)
            }
            // The ring marks the newest real sample, never the wall-clock edge.
            dot.color = color
            dot.style = Paint.Style.STROKE
            dot.strokeWidth = 1.25f * unit
            target.drawCircle(currentX, currentY, 4.4f * unit, dot)
        }
        drawCurrent(canvas, pointColor(current.valueMgDl))
        if (inRangeCanvas != null && WatchfaceGraphLayer.IN_RANGE.accepts(current.valueMgDl, thresholds)) {
            drawCurrent(inRangeCanvas, Color.WHITE)
        }
    }
}
