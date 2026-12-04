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
import app.sugarlicious.model.GraphAxisScale
import app.sugarlicious.model.GraphTimeWindow
import app.sugarlicious.model.TherapyDisplayFormatter
import kotlin.math.roundToInt
import kotlin.math.sqrt

enum class WatchfaceGraphLayer {
    ALL,
    OUTSIDE_RANGE,
    IN_RANGE,
    ;

    internal fun accepts(value: Double, thresholds: CgmThresholds): Boolean =
        when (this) {
            ALL -> true
            OUTSIDE_RANGE -> value < thresholds.lowMgDl || value > thresholds.highMgDl
            IN_RANGE -> value >= thresholds.lowMgDl && value <= thresholds.highMgDl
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
        popupMaximumMgDl: Int? = null,
        displayUnit: GlucoseUnit = GlucoseUnit.MG_DL,
    ) {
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
        val popupAxis = popupMaximumMgDl?.takeUnless { semicircle }?.let(WearCgmGraphScale::popupAxis)
        if (samples.isEmpty() && popupAxis == null) return

        // The base and tinted complication layers share bounds from every visible sample.
        val yScale = popupAxis ?: WearCgmGraphScale.complicationAxis(samples, thresholds)
        val unit = minOf(width / 200f, height / 70f)
        val popup = popupAxis?.let { popupLayout(width, height, unit, it, thresholds, displayUnit, showThresholdLabels) }
        // Keep genuine samples inside the semicircle's inscribed plot rectangle. Clipping an
        // ordinary edge-to-edge rectangular plot would silently hide the oldest/newest dots.
        val top = popup?.top ?: if (semicircle) height * .36f else 0f
        val inset =
            if (semicircle) {
                val radius = width / 2f
                val safeTop = (top - 4.4f * unit).coerceAtLeast(0f)
                maxOf(width * .16f, radius - sqrt((radius * radius - (radius - safeTop) * (radius - safeTop)).coerceAtLeast(0f)) + 4.4f * unit)
            } else {
                4.5f * unit
            }
        val left = inset
        val right = (popup?.columnLeft ?: width.toFloat()) - inset
        val bottom = popup?.bottom ?: if (semicircle) height * .92f else height.toFloat()
        if (right <= left || bottom <= top) return

        fun x(sample: GlucoseSample) = displayWindow.plotX(sample.measuredAtEpochMs, left, right - left)

        fun y(value: Double) = graphY(yScale, top, bottom, value)

        fun toneColor(level: Int): Int {
            val tone = level / 255f
            return Color.argb(Color.alpha(color), (Color.red(color) * tone).roundToInt(), (Color.green(color) * tone).roundToInt(), (Color.blue(color) * tone).roundToInt())
        }
        popup?.drawEndpoints(canvas)
        if (samples.isEmpty()) return
        if (targetLines && layer != WatchfaceGraphLayer.IN_RANGE) {
            val guide =
                Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    strokeWidth = 1.4f * unit
                }
            thresholdTones(thresholds).forEach { (value, tone) ->
                if (yScale.contains(value)) {
                    guide.color = toneColor(tone)
                    canvas.drawLine(0f, y(value), width.toFloat(), y(value), guide)
                    popup?.drawThreshold(canvas, value, guide.color)
                }
            }
            if (semicircle && showThresholdLabels) {
                val label =
                    Paint(Paint.ANTI_ALIAS_FLAG).apply {
                        textSize = 12f * unit
                        textAlign = Paint.Align.RIGHT
                        SystemTypography.apply(this, emphasized = true)
                    }
                thresholdTones(thresholds).forEach { (value, tone) ->
                    label.color = toneColor(tone)
                    val text = value.roundToInt().toString()
                    val ink = Rect()
                    label.getTextBounds(text, 0, text.length, ink)
                    val baseline =
                        if (value == thresholds.lowMgDl) {
                            minOf(y(value) + 2f * unit - label.fontMetrics.ascent, height - label.fontMetrics.descent - unit)
                        } else {
                            y(value) - 2f * unit
                        }
                    val outerY = (baseline + ink.top).coerceAtLeast(0f)
                    val edge =
                        if (semicircle) {
                            val radius = width / 2f
                            radius + sqrt((radius * radius - (radius - outerY) * (radius - outerY)).coerceAtLeast(0f))
                        } else {
                            width.toFloat()
                        }
                    val rightBearing = label.measureText(text) - ink.right
                    canvas.drawText(text, edge + rightBearing - unit, baseline, label)
                }
            }
        }
        val dot = Paint(Paint.ANTI_ALIAS_FLAG).apply { this.color = color }

        fun pointColor(value: Double): Int {
            if (inRangeColor != null) return if (WatchfaceGraphLayer.IN_RANGE.accepts(value, thresholds)) inRangeColor else color
            val tone =
                when {
                    value < thresholds.lowMgDl -> 120
                    value > thresholds.highMgDl -> 184
                    else -> 255
                }
            return toneColor(tone)
        }
        val current =
            samples.lastOrNull {
                !app.sugarlicious.model.CgmGraphHistoryPresentation
                    .isRetired(it, activeIdentity)
            }
        canvas.withSave {
            if (current != null) canvas.clipOutPath(Path().apply { addCircle(x(current), y(current.valueMgDl), 4.4f * unit, Path.Direction.CW) })
            samples.forEach { sample ->
                if (sample != current && layer.accepts(sample.valueMgDl, thresholds)) {
                    dot.color = pointColor(sample.valueMgDl)
                    val retired =
                        app.sugarlicious.model.CgmGraphHistoryPresentation
                            .isRetired(sample, activeIdentity)
                    dot.style = if (retired) Paint.Style.STROKE else Paint.Style.FILL
                    if (retired) {
                        dot.strokeWidth = app.sugarlicious.model.CgmGraphHistoryPresentation.RETIRED_OUTLINE_WIDTH_DP * unit
                        dot.color =
                            androidx.core.graphics.ColorUtils
                                .setAlphaComponent(dot.color, app.sugarlicious.model.CgmGraphHistoryPresentation.RETIRED_ALPHA)
                    }
                    canvas.drawCircle(x(sample), y(sample.valueMgDl), 3.1f * unit, dot)
                }
            }
        }
        dot.style = Paint.Style.FILL
        if (current == null || !layer.accepts(current.valueMgDl, thresholds)) return
        // Orbit's opaque center hides guide labels beneath the newest sample; preserve its ring.
        if (semicircle) {
            dot.color = Color.BLACK
            canvas.drawCircle(x(current), y(current.valueMgDl), 4.4f * unit, dot)
        }
        // The ring marks the newest real sample, never the wall-clock edge.
        val stroke =
            Paint(dot).apply {
                this.color = pointColor(current.valueMgDl)
                style = Paint.Style.STROKE
                strokeWidth = 1.25f * unit
            }
        canvas.drawCircle(x(current), y(current.valueMgDl), 4.4f * unit, stroke)
    }
}

private fun GraphAxisScale.contains(value: Double): Boolean = value in bounds.minimum..bounds.maximum

private fun graphY(scale: GraphAxisScale, top: Float, bottom: Float, value: Double): Float =
    bottom - scale.ratio(value).toFloat() * (bottom - top)

private fun thresholdTones(thresholds: CgmThresholds) = listOf(thresholds.highMgDl to 184, thresholds.lowMgDl to 120)

private data class PopupLabel(
    val text: String,
    val baseline: Float,
)

private data class PopupGraphLayout(
    val top: Float,
    val bottom: Float,
    val columnLeft: Float,
    val endpoints: List<PopupLabel>,
    val endpointPaint: Paint,
    val thresholdLabels: Map<Double, PopupLabel>,
    val thresholdPaint: Paint,
) {
    fun drawEndpoints(canvas: Canvas) {
        endpoints.forEach { canvas.drawText(it.text, columnLeft, it.baseline, endpointPaint) }
    }

    fun drawThreshold(canvas: Canvas, value: Double, color: Int) {
        val label = thresholdLabels[value] ?: return
        thresholdPaint.color = color
        canvas.drawText(label.text, columnLeft, label.baseline, thresholdPaint)
    }
}

private fun popupLayout(
    width: Int,
    height: Int,
    unit: Float,
    scale: GraphAxisScale,
    thresholds: CgmThresholds,
    displayUnit: GlucoseUnit,
    showThresholdLabels: Boolean,
): PopupGraphLayout {
    val thresholdPaint =
        Paint(Paint.ANTI_ALIAS_FLAG).apply {
            textSize = 12f * unit
            textAlign = Paint.Align.LEFT
            SystemTypography.apply(this, emphasized = true)
        }
    val endpointPaint =
        Paint(thresholdPaint).apply {
            SystemTypography.apply(this, emphasized = false)
            color = 0xFFA0A0A0.toInt()
        }
    val labelHeight = thresholdPaint.descent() - thresholdPaint.ascent() + 4f * unit
    val endpointBaselineOffset = -(endpointPaint.ascent() + endpointPaint.descent()) / 2f
    val minimum = scale.bounds.minimum
    val maximum = scale.bounds.maximum
    val top = 2.5f * labelHeight
    val bottom = height - 1.6f * labelHeight
    val thresholdLabels =
        listOf(thresholds.highMgDl, thresholds.lowMgDl)
            .filter { showThresholdLabels && it > minimum && it < maximum }
            .associateWith { value ->
                val text = TherapyDisplayFormatter.glucose(value, displayUnit)
                val y = graphY(scale, top, bottom, value)
                val ink = Rect().apply { thresholdPaint.getTextBounds(text, 0, text.length, this) }
                val baseline =
                    if (value == thresholds.lowMgDl) minOf(y + 2f * unit - ink.top, height - ink.bottom - unit) else y - 2f * unit
                PopupLabel(text, baseline)
            }
    val minimumText = TherapyDisplayFormatter.glucose(minimum, displayUnit)
    val minimumInk = Rect().apply { endpointPaint.getTextBounds(minimumText, 0, minimumText.length, this) }
    val lowLabelBottom =
        thresholdLabels[thresholds.lowMgDl]?.let { label ->
            val ink = Rect().apply { thresholdPaint.getTextBounds(label.text, 0, label.text.length, this) }
            label.baseline + ink.bottom
        } ?: bottom
    val minimumBaseline = minOf(height - 4f * unit - minimumInk.bottom, maxOf(bottom, lowLabelBottom) + unit - minimumInk.top)
    val endpoints =
        listOf(
            PopupLabel(TherapyDisplayFormatter.glucose(maximum, displayUnit), labelHeight + 3f * unit + endpointBaselineOffset),
            PopupLabel(minimumText, minimumBaseline),
        )
    val labels = endpoints.map { it to endpointPaint } + thresholdLabels.values.map { it to thresholdPaint }
    val cornerRadius = width * .13f
    val cornerInset =
        labels.maxOf { (label, paint) ->
            val ink = Rect().apply { paint.getTextBounds(label.text, 0, label.text.length, this) }
            val edgeDistance = minOf(label.baseline + ink.top, height - label.baseline - ink.bottom)
            val offset = (cornerRadius - edgeDistance).coerceIn(0f, cornerRadius)
            cornerRadius - sqrt((cornerRadius * cornerRadius - offset * offset).coerceAtLeast(0f))
        }
    val widest = labels.maxOf { (label, paint) -> paint.measureText(label.text) }
    return PopupGraphLayout(top, bottom, width - cornerInset - widest - 2f * unit, endpoints, endpointPaint, thresholdLabels, thresholdPaint)
}
