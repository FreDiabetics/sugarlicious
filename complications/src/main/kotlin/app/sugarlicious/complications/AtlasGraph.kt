package app.sugarlicious.complications

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Typeface
import androidx.wear.protolayout.expression.DynamicBuilders.DynamicInstant
import androidx.wear.protolayout.expression.DynamicBuilders.DynamicString
import androidx.wear.watchface.complications.data.ComplicationText
import androidx.wear.watchface.complications.data.DynamicComplicationText
import androidx.wear.watchface.complications.data.PlainComplicationText
import app.sugarlicious.model.CgmGraphHistoryPresentation
import app.sugarlicious.model.CgmGraphSensorIdentity
import app.sugarlicious.model.CgmQuality
import app.sugarlicious.model.CgmThresholds
import app.sugarlicious.model.GlucoseSample
import app.sugarlicious.model.GlucoseUnit
import app.sugarlicious.model.GraphTimeWindow
import app.sugarlicious.model.TherapyDisplayFormatter
import app.sugarlicious.model.Trend
import app.sugarlicious.uishared.WatchfaceGraphDots
import app.sugarlicious.uishared.WatchfaceGraphLabels
import app.sugarlicious.uishared.WatchfaceGraphTarget
import app.sugarlicious.uishared.WearCgmGraphScale
import java.time.Instant
import kotlin.math.roundToInt

// Each 306 × 112 row is a transparent mask. The WFF slot clips the selected
// row and tints it with the editor accent, including the time scale.
enum class AtlasGraphStyle { BARS, LINE, DOTS }

internal const val ATLAS_HEADER_HEIGHT = 34

private fun atlasAgeLabel(measuredAt: Long?, now: Long): String =
    if (measuredAt == null || measuredAt !in 1..now) "—" else "vor ${TherapyDisplayFormatter.ageMinutes(measuredAt, now)}"

// Wear OS advances the age independently of the cached chart bitmap.
internal fun atlasGraphAge(measuredAt: Long?, now: Long): ComplicationText {
    val label = atlasAgeLabel(measuredAt, now)
    if (measuredAt == null || measuredAt !in 1..now) return PlainComplicationText.Builder(label).build()
    val minutes =
        DynamicInstant
            .withSecondsPrecision(Instant.ofEpochMilli(measuredAt))
            .durationUntil(DynamicInstant.platformTimeWithSecondsPrecision())
            .toIntMinutes()
    val age = DynamicString.constant("vor ").concat(minutes.format()).concat(DynamicString.constant("m"))
    return DynamicComplicationText(age, label)
}

/** Keep the right edge fixed as the trend changes between single and double arrows. */
fun drawAtlasGlucoseLabel(
    context: Context,
    canvas: Canvas,
    value: String,
    trend: Trend?,
    right: Float,
    baseline: Float,
    paint: Paint,
) {
    val arrowHeight = (paint.textSize * .74f).roundToInt()
    val arrow = trend?.let { TrendComplicationIcon.render(context, it, arrowHeight) }
    val valueRight =
        if (arrow == null) {
            right
        } else {
            val left = right - arrow.width
            val top = baseline - (arrow.height + paint.textSize * .72f) / 2f
            val arrowPaint =
                Paint(Paint.FILTER_BITMAP_FLAG).apply {
                    colorFilter = android.graphics.PorterDuffColorFilter(paint.color, android.graphics.PorterDuff.Mode.SRC_IN)
                }
            canvas.drawBitmap(arrow, left, top, arrowPaint)
            left - paint.textSize * .2f
        }
    canvas.drawText(value, valueRight, baseline, paint)
}

private const val PLOT_TOP = 3f
private const val LEFT = 2f
private const val BAR_WIDTH = 3.3f
private const val LINE_WIDTH = 3.6f
private const val DOT_SCALE = 1.2f
private const val MAX_CONNECTED_GAP_MS = 10 * 60_000L

fun drawAtlasGraph(
    canvas: Canvas,
    history: List<GlucoseSample>,
    window: GraphTimeWindow,
    thresholds: CgmThresholds,
    activeIdentity: CgmGraphSensorIdentity?,
    selectedStyle: AtlasGraphStyle? = null,
    ink: Int = Color.WHITE,
    chartHeight: Float = WatchfaceGraphProfile.ATLAS.height.toFloat(),
    popupUnit: GlucoseUnit? = null,
) {
    val plotBottom = chartHeight - 28f
    val samples =
        history
            .filter {
                it.quality == CgmQuality.VALID &&
                    it.valueMgDl in 20.0..1_000.0 &&
                    it.measuredAtEpochMs in window.startEpochMs..window.liveEdgeEpochMs
            }.sortedBy(GlucoseSample::measuredAtEpochMs)
            .distinctBy { listOf(it.sensorId, it.sessionId, it.source, it.measuredAtEpochMs) }
    val scale =
        WearCgmGraphScale.complicationAxis(
            samples,
            WatchfaceGraphTarget.axisThresholds(thresholds),
        )

    fun y(value: Double) = plotBottom - (plotBottom - PLOT_TOP) * scale.ratio(value).toFloat()
    val paint =
        Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = ink
            typeface = Typeface.DEFAULT_BOLD
            textSize = 19f
        }
    val profile = WatchfaceGraphProfile.ATLAS
    if (selectedStyle == null) {
        val saved = canvas.save()
        canvas.translate(0f, (AtlasGraphStyle.entries.size * profile.height + ATLAS_HEADER_HEIGHT).toFloat())
        WatchfaceGraphTarget.draw(canvas, 0f, profile.width.toFloat(), ::y)
        canvas.restoreToCount(saved)
    }
    val current = samples.lastOrNull { !CgmGraphHistoryPresentation.isRetired(it, activeIdentity) }
    val dotUnit = (if (popupUnit == null) 2.8f / WatchfaceGraphDots.HISTORY_RADIUS else profile.width / 200f) * DOT_SCALE
    val ringRadius = WatchfaceGraphDots.CURRENT_RADIUS * dotUnit
    val ringStroke = WatchfaceGraphDots.CURRENT_STROKE * dotUnit
    for (style in selectedStyle?.let(::listOf) ?: AtlasGraphStyle.entries) {
        val saved = canvas.save()
        if (selectedStyle == null) canvas.translate(0f, (style.ordinal * profile.height).toFloat())
        canvas.clipRect(0f, 0f, profile.width.toFloat(), chartHeight)
        val plotRight =
            if (popupUnit != null) {
                WatchfaceGraphLabels(profile.width.toFloat(), chartHeight, popupUnit, thresholds).drawLimits(canvas, ink, ::y)
            } else {
                profile.width.toFloat()
            }
        val edge = if (style == AtlasGraphStyle.DOTS) ringRadius + ringStroke / 2f else LEFT
        val right = plotRight - edge

        fun sampleX(sample: GlucoseSample) = window.plotX(sample.measuredAtEpochMs, edge, right - edge)

        paint.style = Paint.Style.FILL
        if (selectedStyle != null) WatchfaceGraphTarget.draw(canvas, 0f, plotRight, ::y)
        paint.strokeCap = Paint.Cap.BUTT
        if (style != AtlasGraphStyle.BARS) {
            paint.alpha = 110
            paint.strokeWidth = 1f
            for (limit in listOf(thresholds.highMgDl, thresholds.lowMgDl)) {
                canvas.drawLine(0f, y(limit), plotRight, y(limit), paint)
            }
        }
        paint.alpha = 255
        paint.strokeWidth = 1.5f
        canvas.drawLine(0f, plotBottom, plotRight, plotBottom, paint)
        for (x in listOf(edge, right)) {
            canvas.drawLine(x, plotBottom, x, plotBottom + 5f, paint)
        }
        val period = if (window.durationMs == 90 * 60_000L) "1,5h" else "${window.durationMs / 3_600_000L}h"
        canvas.drawText(period, 0f, chartHeight - 5f, paint)
        if (selectedStyle != null) {
            paint.textAlign = Paint.Align.RIGHT
            canvas.drawText(atlasAgeLabel(current?.measuredAtEpochMs, window.liveEdgeEpochMs), plotRight, chartHeight - 5f, paint)
            paint.textAlign = Paint.Align.LEFT
        }
        paint.strokeCap = Paint.Cap.ROUND
        paint.strokeWidth = if (style == AtlasGraphStyle.LINE) LINE_WIDTH else BAR_WIDTH
        val ring = current?.takeIf { style == AtlasGraphStyle.DOTS }
        val historyLayer = canvas.save()
        if (ring != null) {
            val hole = Path().apply { addCircle(sampleX(ring), y(ring.valueMgDl), ringRadius, Path.Direction.CW) }
            canvas.clipOutPath(hole)
        }
        var previous: GlucoseSample? = null
        for (sample in samples) {
            if (sample == ring) continue
            val x = sampleX(sample)
            val y = y(sample.valueMgDl)
            val retired = CgmGraphHistoryPresentation.isRetired(sample, activeIdentity)
            paint.alpha = if (retired) CgmGraphHistoryPresentation.RETIRED_ALPHA else 255
            when (style) {
                AtlasGraphStyle.BARS -> canvas.drawLine(x, y, x, plotBottom - 1f, paint)
                AtlasGraphStyle.LINE -> {
                    val last = previous
                    if (
                        last != null &&
                        sample.measuredAtEpochMs - last.measuredAtEpochMs <= MAX_CONNECTED_GAP_MS &&
                        last.source == sample.source &&
                        last.sensorId == sample.sensorId &&
                        last.sessionId == sample.sessionId
                    ) {
                        canvas.drawLine(sampleX(last), y(last.valueMgDl), x, y, paint)
                    }
                    canvas.drawCircle(x, y, LINE_WIDTH / 2f, paint)
                }
                AtlasGraphStyle.DOTS -> canvas.drawCircle(x, y, WatchfaceGraphDots.HISTORY_RADIUS * dotUnit, paint)
            }
            previous = sample
        }
        canvas.restoreToCount(historyLayer)
        if (ring != null) {
            paint.alpha = 255
            paint.style = Paint.Style.STROKE
            paint.strokeWidth = ringStroke
            canvas.drawCircle(sampleX(ring), y(ring.valueMgDl), ringRadius, paint)
        }
        canvas.restoreToCount(saved)
    }
}
