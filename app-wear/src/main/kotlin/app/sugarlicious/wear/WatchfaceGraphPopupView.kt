package app.sugarlicious.wear

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.net.Uri
import android.view.View
import androidx.compose.ui.geometry.Rect
import app.sugarlicious.complications.WatchfaceGraphProfile
import app.sugarlicious.model.CgmGraphHistoryPresentation
import app.sugarlicious.model.GlucoseSample
import app.sugarlicious.model.GraphTimeWindow
import app.sugarlicious.uishared.SystemTypography
import app.sugarlicious.uishared.WatchfaceCgmGraphRenderer
import app.sugarlicious.uishared.WatchfaceGraphRangeInk

internal data class GraphPopupTarget(
    val profile: WatchfaceGraphProfile,
    val argb: Int,
    val inRangeArgb: Int? = null,
    val outlineArgb: Int? = null,
    val rangeInk: WatchfaceGraphRangeInk? = null,
    val inset: Boolean = false,
    val backgroundArgb: Int = Color.BLACK,
) {
    companion object {
        private val opaqueArgb = Regex("FF[0-9A-Fa-f]{6}")

        fun parse(uri: Uri?): GraphPopupTarget? {
            if (uri == null || !uri.isHierarchical || uri.scheme != "app" || uri.host != "sugarlicious.watchface-graph" || uri.port != -1 || uri.userInfo != null || uri.fragment != null) return null
            val profile =
                when (uri.path) {
                    "/orbit" -> WatchfaceGraphProfile.ORBIT
                    "/apex" -> WatchfaceGraphProfile.APEX
                    else -> return null
                }
            if (profile == WatchfaceGraphProfile.ORBIT && uri.getQueryParameters("style") == listOf("normal")) {
                val ink = WatchfaceGraphRangeInk.ORBIT_NORMAL
                val normalInk =
                    when (uri.queryParameterNames) {
                        setOf("style") -> ink
                        setOf("style", "accent") -> {
                            val accent = uri.getQueryParameters("accent").singleOrNull() ?: return null
                            if (!opaqueArgb.matches(accent)) return null
                            ink.copy(guideColor = accent.toLong(16).toInt())
                        }
                        else -> return null
                    }
                return GraphPopupTarget(profile, Color.WHITE, outlineArgb = Color.WHITE, rangeInk = normalInk)
            }
            val baseKeys = setOf("color", "inRange", "outline")
            val keys = if (profile == WatchfaceGraphProfile.APEX) baseKeys + setOf("low", "high", "background") else baseKeys
            val parameters = mutableMapOf<String, Int>()
            var inset = false
            for (name in uri.queryParameterNames) {
                val value = uri.getQueryParameters(name).singleOrNull() ?: return null
                if (profile == WatchfaceGraphProfile.APEX && name == "inset" && value == "1") {
                    inset = true
                    continue
                }
                if (name !in keys || !opaqueArgb.matches(value)) return null
                parameters[name] = value.toLong(16).toInt()
            }
            val color = parameters["color"] ?: return null
            if (profile == WatchfaceGraphProfile.ORBIT) return GraphPopupTarget(profile, color, parameters["inRange"], parameters["outline"])

            val low = parameters["low"]
            val high = parameters["high"]
            if ((low == null) != (high == null)) return null
            val background = parameters["background"] ?: Color.BLACK
            if (low == null || high == null) {
                return GraphPopupTarget(profile, color, parameters["inRange"], parameters["outline"], inset = inset, backgroundArgb = background)
            }
            val ink = WatchfaceGraphRangeInk(low, Color.WHITE, high)
            return GraphPopupTarget(
                profile,
                Color.WHITE,
                outlineArgb = parameters["outline"] ?: Color.LTGRAY,
                rangeInk = ink,
                inset = inset,
                backgroundArgb = background,
            )
        }
    }
}

internal data class GraphPopupGeometry(
    val widthDp: Float,
    val heightDp: Float,
    val cornerRadiusDp: Float,
)

/** Same physical geometry as SugarWear's cgmGraphTileContentSpec, including its 21-dp header. */
internal fun graphPopupGeometry(screenWidthDp: Int, screenHeightDp: Int): GraphPopupGeometry {
    val shortest = minOf(screenWidthDp.takeIf { it > 0 } ?: 192, screenHeightDp.takeIf { it > 0 } ?: 192)
    val side = shortest * 0.76f
    return GraphPopupGeometry(side, (side - 21f).coerceAtLeast(1f), side * 0.13f)
}

private const val WATCHFACE_SIDE = 512f
private const val GRAPH_START = 91f
private const val GRAPH_WIDTH = 330f
private const val APEX_GRAPH_LEFT = 87f
private const val APEX_GRAPH_TOP = 79f
private const val APEX_GRAPH_WIDTH = 338f
private const val APEX_GRAPH_HEIGHT = 104f
private const val ORBIT_GRAPH_HEIGHT = 143f
private const val APEX_INSET_SCALE = 0.91f

/** Projects the WFF graph panel into the translucent popup window's coordinates. */
internal fun graphPopupComplicationBounds(target: GraphPopupTarget, width: Float, height: Float): Rect {
    val scale = if (target.inset) APEX_INSET_SCALE else 1f
    val inset = WATCHFACE_SIDE * (1f - scale) / 2f
    val apex = target.profile == WatchfaceGraphProfile.APEX
    val graphHeight = if (apex) APEX_GRAPH_HEIGHT else ORBIT_GRAPH_HEIGHT
    val left = if (apex) APEX_GRAPH_LEFT else GRAPH_START
    val top = if (apex) APEX_GRAPH_TOP else GRAPH_START
    val graphWidth = if (apex) APEX_GRAPH_WIDTH else GRAPH_WIDTH
    return Rect(
        left = (left * scale + inset) * (width / WATCHFACE_SIDE),
        top = (top * scale + inset) * (height / WATCHFACE_SIDE),
        right = ((left + graphWidth) * scale + inset) * (width / WATCHFACE_SIDE),
        bottom = ((top + graphHeight) * scale + inset) * (height / WATCHFACE_SIDE),
    )
}

/** Rendering only; the existing overview ViewModel owns source selection and lifecycle. */
@SuppressLint("ViewConstructor") // Created by the activity with a validated, required watchface target.
internal class WatchfaceGraphPopupView(
    context: Context,
    private val target: GraphPopupTarget,
) : View(context) {
    private var state = WearOverviewUiState()
    private var samples: List<GlucoseSample> = emptyList()
    private val border =
        Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = target.outlineArgb ?: target.argb
            style = Paint.Style.STROKE
        }
    private val messagePaint =
        Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = target.argb
            textAlign = Paint.Align.CENTER
            SystemTypography.apply(this, false)
        }

    init {
        contentDescription = "Glukoseverlauf · ${if (target.profile == WatchfaceGraphProfile.ORBIT) "Orbit" else "ApeX"}"
    }

    fun update(value: WearOverviewUiState) {
        state = value
        val therapy = value.displayTherapy
        samples =
            buildList {
                addAll(therapy?.glucoseHistory.orEmpty())
                therapy?.glucose?.let {
                    add(GlucoseSample(it.valueMgDl, it.measuredAtEpochMs, it.source, it.sensorId, it.sessionId, it.sequenceNumber, it.receivedAtEpochMs, it.quality))
                }
            }
        invalidate()
    }

    override fun draw(canvas: Canvas) {
        super.draw(canvas)
        val stroke = android.util.TypedValue.applyDimension(android.util.TypedValue.COMPLEX_UNIT_PT, OUTLINE_WIDTH_PT, resources.displayMetrics)
        border.strokeWidth = stroke
        val inset = stroke / 2f
        val radius = (width * .13f - inset).coerceAtLeast(0f)
        canvas.drawRoundRect(inset, inset, width - inset, height - inset, radius, radius, border)
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        canvas.drawColor(target.backgroundArgb)
        val message =
            when {
                state.error != null || state.snapshot.error != null -> "Graph konnte nicht geladen werden"
                state.nowEpochMs <= 0 -> "Graph wird geladen"
                samples.none { it.measuredAtEpochMs in (state.nowEpochMs - HISTORY_MS)..state.nowEpochMs } -> "Keine Messwerte"
                else -> null
            }
        val preferences = state.snapshot.preferences
        WatchfaceCgmGraphRenderer.render(
            canvas,
            width,
            height,
            if (message == null) samples else emptyList(),
            GraphTimeWindow.live(state.nowEpochMs, HISTORY_MS),
            preferences.cgmThresholds,
            color = target.argb,
            inRangeColor = target.inRangeArgb,
            showThresholdLabels = true,
            activeIdentity = CgmGraphHistoryPresentation.identity(state.displayTherapy?.glucose) ?: CgmGraphHistoryPresentation.latestIdentity(samples),
            maximumMgDl = preferences.graphPopupMaximumMgDl,
            showMaximum = true,
            compactLowRange = true,
            showTimeAxis = true,
            rangeInk = target.rangeInk,
            displayUnit = resolveWearGlucoseUnit(state.displayTherapy?.glucose?.displayUnit, preferences.glucoseUnit),
        )
        if (message != null) {
            messagePaint.textSize = android.util.TypedValue.applyDimension(android.util.TypedValue.COMPLEX_UNIT_SP, 12f, resources.displayMetrics)
            canvas.drawText(message, width / 2f, height / 2f - (messagePaint.ascent() + messagePaint.descent()) / 2f, messagePaint)
        }
    }

    private companion object {
        const val HISTORY_MS = 90 * 60_000L
        const val OUTLINE_WIDTH_PT = 0.25f
    }
}
