package app.sugarlicious.complications

import android.annotation.SuppressLint
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import android.graphics.drawable.Icon
import androidx.wear.watchface.complications.data.ColorRamp
import androidx.wear.watchface.complications.data.ComplicationData
import androidx.wear.watchface.complications.data.ComplicationType
import androidx.wear.watchface.complications.data.GoalProgressComplicationData
import androidx.wear.watchface.complications.data.LongTextComplicationData
import androidx.wear.watchface.complications.data.MonochromaticImage
import androidx.wear.watchface.complications.data.MonochromaticImageComplicationData
import androidx.wear.watchface.complications.data.PhotoImageComplicationData
import androidx.wear.watchface.complications.data.PlainComplicationText
import androidx.wear.watchface.complications.data.RangedValueComplicationData
import androidx.wear.watchface.complications.data.ShortTextComplicationData
import androidx.wear.watchface.complications.data.SmallImage
import androidx.wear.watchface.complications.data.SmallImageComplicationData
import androidx.wear.watchface.complications.data.SmallImageType
import androidx.wear.watchface.complications.data.WeightedElementsComplicationData
import androidx.wear.watchface.complications.datasource.ComplicationRequest
import app.sugarlicious.model.BasalState
import app.sugarlicious.model.CarbState
import app.sugarlicious.model.CgmRangeClass
import app.sugarlicious.model.CgmThresholds
import app.sugarlicious.model.ComplicationPresentationFormatter
import app.sugarlicious.model.DataCapability
import app.sugarlicious.model.DataSourceId
import app.sugarlicious.model.DeviceState
import app.sugarlicious.model.Freshness
import app.sugarlicious.model.GlucoseSample
import app.sugarlicious.model.GlucoseState
import app.sugarlicious.model.GlucoseUnit
import app.sugarlicious.model.GraphTimeWindow
import app.sugarlicious.model.InsulinState
import app.sugarlicious.model.LoopState
import app.sugarlicious.model.LoopVisualState
import app.sugarlicious.model.ProfileState
import app.sugarlicious.model.PumpState
import app.sugarlicious.model.SugarliciousComplicationIds
import app.sugarlicious.model.TargetState
import app.sugarlicious.model.TherapyBridgeDisplayField
import app.sugarlicious.model.TherapyDisplayFormatter
import app.sugarlicious.model.TherapyDisplayState
import app.sugarlicious.model.Trend
import app.sugarlicious.model.loopPresentation
import app.sugarlicious.protocol.WatchGraphColors
import app.sugarlicious.protocol.WatchGraphStyle
import app.sugarlicious.storage.TherapyStateStore
import app.sugarlicious.uishared.SharedWearCgmGraphInput
import app.sugarlicious.uishared.SharedWearCgmGraphPalette
import app.sugarlicious.uishared.SharedWearCgmGraphRenderer
import app.sugarlicious.uishared.SharedWearCgmGraphStyle
import app.sugarlicious.uishared.WatchfaceCgmGraphRenderer
import app.sugarlicious.uishared.WatchfaceGraphLayer
import app.sugarlicious.uishared.WatchfaceGraphRangeInk
import kotlinx.coroutines.flow.first

enum class ProviderKind {
    GLUCOSE,
    TREND_ONLY,
    DELTA_ONLY,
    GLUCOSE_PLUS_DELTA,
    GLUCOSE_TREND_DELTA_AGE,
    GLUCOSE_TREND_AGE,
    SENSOR_AGE,
    TIR,
    GLUCOSE_TREND,
    GLUCOSE_DELTA,
    GLUCOSE_TREND_DELTA,
    GLUCOSE_AGE,
    GLUCOSE_IMAGE,
    GLUCOSE_RANGE,
    GLUCOSE_RANGED,
    GRAPH,
    GRAPH_LARGE,
    IOB,
    BOLUS_IOB,
    BASAL_IOB,
    COB,
    IOB_COB,
    IOB_COB_BASAL,
    BASAL,
    TEMP_BASAL,
    TEMP_TARGET,
    LOOP,
    LOOP_LAST,
    PROFILE,
    RESERVOIR,
    PUMP_BATTERY,
    PHONE_BATTERY,
    SOURCE,
    AAPS_STATUS,
    LONG_STATUS,
    DATE,
}

internal fun standardWearGraphWindow(
    nowEpochMs: Long,
    windowMs: Long,
): GraphTimeWindow = GraphTimeWindow.live(nowEpochMs, windowMs)

enum class WatchfaceGraphProfile(
    val width: Int,
    val height: Int,
) {
    APEX(660, 194),
    ORBIT(660, 330),
    ATLAS(306, 112),
    AXIS(212, 74),
    PULSE(172, 56),
    SIMPLEULTRA(432, 120),
    ;

    val isCompactGraph: Boolean get() = this == AXIS || this == PULSE
    val isDialGraph: Boolean get() = this == ATLAS || isCompactGraph
}

internal fun complicationImageSize(kind: ProviderKind, profile: WatchfaceGraphProfile = WatchfaceGraphProfile.APEX): Pair<Int, Int> =
    when (kind) {
        // Every WFF consumer presents this as a wide chart. Rendering the bitmap in that native
        // aspect ratio prevents WFF from stretching circular dots and horizontal range bands.
        ProviderKind.GRAPH -> profile.width to profile.height
        ProviderKind.GRAPH_LARGE -> 400 to 240
        ProviderKind.GLUCOSE_IMAGE -> 400 to 200
        else -> 400 to 240
    }

abstract class TherapyComplicationService(
    private val kind: ProviderKind,
    private val declaredType: ComplicationType? = null,
    private val declaredCatalogId: Int? = null,
    private val graphProfile: WatchfaceGraphProfile = WatchfaceGraphProfile.APEX,
    private val exposeApexGlucoseRange: Boolean = false,
    private val packOrbitGraphInPrimaryImage: Boolean = false,
    private val includeOrbitTargetLayer: Boolean = false,
) : TrackedComplicationService() {
    private val catalogId: Int?
        get() =
            declaredCatalogId ?: when (kind) {
                ProviderKind.GLUCOSE -> SugarliciousComplicationIds.GLUCOSE
                ProviderKind.TREND_ONLY -> SugarliciousComplicationIds.TREND_ONLY
                ProviderKind.DELTA_ONLY -> SugarliciousComplicationIds.DELTA_ONLY
                ProviderKind.GLUCOSE_AGE -> SugarliciousComplicationIds.GLUCOSE_AGE
                ProviderKind.BASAL -> SugarliciousComplicationIds.BASAL
                ProviderKind.IOB -> SugarliciousComplicationIds.IOB
                ProviderKind.COB -> SugarliciousComplicationIds.COB
                ProviderKind.IOB_COB -> SugarliciousComplicationIds.IOB_COB
                ProviderKind.GLUCOSE_TREND -> SugarliciousComplicationIds.GLUCOSE_TREND
                ProviderKind.GLUCOSE_PLUS_DELTA -> SugarliciousComplicationIds.GLUCOSE_PLUS_DELTA
                ProviderKind.GLUCOSE_DELTA -> SugarliciousComplicationIds.TIME_DELTA
                ProviderKind.GLUCOSE_TREND_AGE -> SugarliciousComplicationIds.GLUCOSE_TREND_AGE
                ProviderKind.GLUCOSE_TREND_DELTA -> SugarliciousComplicationIds.GLUCOSE_TREND_DELTA
                ProviderKind.GLUCOSE_TREND_DELTA_AGE -> SugarliciousComplicationIds.GLUCOSE_TREND_DELTA_AGE
                ProviderKind.IOB_COB_BASAL -> SugarliciousComplicationIds.IOB_COB_BASAL
                ProviderKind.LOOP -> SugarliciousComplicationIds.LOOP
                ProviderKind.RESERVOIR -> SugarliciousComplicationIds.RESERVOIR
                ProviderKind.SENSOR_AGE -> SugarliciousComplicationIds.SENSOR_AGE
                ProviderKind.TIR -> SugarliciousComplicationIds.TIR
                ProviderKind.GRAPH -> SugarliciousComplicationIds.GRAPH
                ProviderKind.DATE -> SugarliciousComplicationIds.DATE
                else -> null
            }

    private val appearanceCatalogId: Int?
        get() = catalogId?.let(SugarliciousComplicationIds::baseId)

    override fun onComplicationActivated(
        complicationInstanceId: Int,
        type: ComplicationType,
    ) {
        super.onComplicationActivated(complicationInstanceId, type)
        ActiveComplicationRegistry.activate(this, complicationInstanceId, catalogId)
    }

    override fun onComplicationDeactivated(complicationInstanceId: Int) {
        ActiveComplicationRegistry.deactivate(this, complicationInstanceId)
        super.onComplicationDeactivated(complicationInstanceId)
    }

    override fun getPreviewData(type: ComplicationType): ComplicationData {
        // One instant for both fixture samples and viewport boundaries, including the oldest dot.
        val now = System.currentTimeMillis()
        return build(if (kind == ProviderKind.GRAPH && type == ComplicationType.LONG_TEXT) type else declaredType ?: type, preview(now), now, previewMode = true)
    }

    override suspend fun onComplicationRequest(request: ComplicationRequest): ComplicationData {
        ActiveProviderUpdates.activate(this, javaClass, request.complicationInstanceId)
        ActiveComplicationRegistry.activate(this, request.complicationInstanceId, catalogId)
        val resolved = DirectSensorReadingResolver.resolvePhone(this, TherapyStateStore(this).state.first())
        return build(if (kind == ProviderKind.GRAPH && request.complicationType == ComplicationType.LONG_TEXT) request.complicationType else declaredType ?: request.complicationType, resolved)
    }

    private fun build(
        type: ComplicationType,
        state: TherapyDisplayState?,
        now: Long = System.currentTimeMillis(),
        previewMode: Boolean = false,
    ): ComplicationData {
        val thresholds = readCgmThresholds()
        val glucose = state?.glucose
        val freshness = TherapyDisplayFormatter.freshness(state, now)
        val fresh = freshness in setOf(Freshness.CURRENT, Freshness.DELAYED, Freshness.STALE, Freshness.SIGNAL_LOSS)
        val displayable = TherapyDisplayFormatter.isGlucoseKnown(state)
        val therapyState = state

        val boundary = app.sugarlicious.model.cgmBoundaryDisplay(glucose?.valueMgDl.takeIf { displayable })
        val boundaryTrendIcon =
            if (boundary != null &&
                kind in
                setOf(
                    ProviderKind.GLUCOSE_TREND,
                    ProviderKind.GLUCOSE_RANGED,
                    ProviderKind.GLUCOSE_TREND_AGE,
                    ProviderKind.GLUCOSE_TREND_DELTA,
                    ProviderKind.GLUCOSE_TREND_DELTA_AGE,
                )
            ) {
                MonochromaticImage.Builder(Icon.createWithResource(this, R.drawable.ic_glucose_extreme_trend)).build()
            } else {
                null
            }
        val glucoseText =
            if (displayable && glucose != null) {
                val value = boundary?.label ?: glucose(glucose)
                value
            } else {
                DASH
            }
        val trendText =
            if (boundary != null) {
                "!!"
            } else if (fresh && glucose != null) {
                arrow(glucose.trend)
            } else {
                ""
            }
        val deltaText =
            if (fresh && glucose != null) {
                signed(glucose.deltaMgDl, glucose.displayUnit)
            } else {
                ""
            }
        val ageText =
            glucose
                ?.measuredAtEpochMs
                ?.let { timeAgo(it, now) }
                ?: DASH

        val presentationId =
            when (kind) {
                ProviderKind.GLUCOSE -> SugarliciousComplicationIds.GLUCOSE
                ProviderKind.TREND_ONLY -> SugarliciousComplicationIds.TREND_ONLY
                ProviderKind.DELTA_ONLY -> SugarliciousComplicationIds.DELTA_ONLY
                ProviderKind.GLUCOSE_PLUS_DELTA -> SugarliciousComplicationIds.GLUCOSE_PLUS_DELTA
                ProviderKind.GLUCOSE_TREND_DELTA_AGE -> SugarliciousComplicationIds.GLUCOSE_TREND_DELTA_AGE
                ProviderKind.GLUCOSE_TREND_AGE -> SugarliciousComplicationIds.GLUCOSE_TREND_AGE
                ProviderKind.SENSOR_AGE -> SugarliciousComplicationIds.SENSOR_AGE
                ProviderKind.TIR -> SugarliciousComplicationIds.TIR
                ProviderKind.GLUCOSE_TREND -> SugarliciousComplicationIds.GLUCOSE_TREND
                ProviderKind.GLUCOSE_DELTA -> SugarliciousComplicationIds.TIME_DELTA
                ProviderKind.GLUCOSE_TREND_DELTA -> SugarliciousComplicationIds.GLUCOSE_TREND_DELTA
                ProviderKind.GLUCOSE_AGE -> SugarliciousComplicationIds.GLUCOSE_AGE
                ProviderKind.IOB -> SugarliciousComplicationIds.IOB
                ProviderKind.COB -> SugarliciousComplicationIds.COB
                ProviderKind.IOB_COB -> SugarliciousComplicationIds.IOB_COB
                ProviderKind.IOB_COB_BASAL -> SugarliciousComplicationIds.IOB_COB_BASAL
                ProviderKind.BASAL -> SugarliciousComplicationIds.BASAL
                ProviderKind.LOOP -> SugarliciousComplicationIds.LOOP
                ProviderKind.RESERVOIR -> SugarliciousComplicationIds.RESERVOIR
                ProviderKind.DATE -> SugarliciousComplicationIds.DATE
                else -> null
            }
        val presentation =
            presentationId?.let {
                ComplicationPresentationFormatter.format(it, state, now, thresholds)
            }

        val pair: Pair<String, String> =
            presentation?.let {
                it.text to (it.title ?: it.contentDescription)
            } ?: when (kind) {
                ProviderKind.BOLUS_IOB -> TherapyDisplayFormatter.therapyBridge(TherapyBridgeDisplayField.BOLUS_IOB, therapyState?.insulin?.bolusIob, therapyState) to "Bolus IOB"
                ProviderKind.BASAL_IOB -> TherapyDisplayFormatter.therapyBridge(TherapyBridgeDisplayField.BASAL_IOB, therapyState?.insulin?.basalIob, therapyState) to "Basal IOB"
                ProviderKind.IOB_COB ->
                    "${TherapyDisplayFormatter.therapyBridge(TherapyBridgeDisplayField.IOB, therapyState?.insulin?.totalIob, therapyState)} ${TherapyDisplayFormatter.therapyBridge(TherapyBridgeDisplayField.COB, therapyState?.carbs?.cobGrams, therapyState)}" to
                        "IOB · COB"
                ProviderKind.TEMP_BASAL ->
                    (
                        therapyState?.basal?.displayText ?: therapyState?.basal?.tempPercent?.let { "$it%" }
                            ?: TherapyDisplayFormatter.therapyBridge(TherapyBridgeDisplayField.TEMP_BASAL, therapyState?.basal?.tempAbsoluteUnitsPerHour, therapyState)
                    ) to
                        "Temp basal"
                ProviderKind.TEMP_TARGET -> target(therapyState?.target, glucose?.displayUnit ?: GlucoseUnit.MG_DL) to "Target"
                ProviderKind.LOOP_LAST -> timeAgo(therapyState?.loop?.lastRunAtEpochMs, now) to "Last loop"
                ProviderKind.PROFILE -> (therapyState?.profile?.name ?: DASH) to "Profile"
                ProviderKind.PUMP_BATTERY -> percent(therapyState?.pump?.batteryPercent) to "Pump battery"
                ProviderKind.PHONE_BATTERY -> percent(therapyState?.device?.phoneBatteryPercent) to "Phone battery"
                ProviderKind.SOURCE ->
                    when (state?.source) {
                        DataSourceId.ANDROID_APS -> "AndroidAPS"
                        DataSourceId.DEXCOM_G7_APP -> "Dexcom G7 App"
                        DataSourceId.DEXCOM_SHARE -> "Dexcom Share"
                        DataSourceId.NIGHTSCOUT -> "Nightscout"
                        DataSourceId.XDRIP_PLUS -> "xDrip+"
                        DataSourceId.LIBRE_PATCHED -> "Libre patched app"
                        DataSourceId.SUGARWEAR -> "SugarWear"
                        DataSourceId.OTHER -> "Other"
                        DataSourceId.DEXCOM_G7_WATCH, null -> "No data"
                    } to freshnessLabel(freshness)
                ProviderKind.AAPS_STATUS -> "$glucoseText$trendText" to compactTherapyStatus(therapyState)
                ProviderKind.LONG_STATUS ->
                    longStatus(glucoseText, trendText, deltaText, ageText, therapyState, freshness) to
                        "Sugarlicious"
                ProviderKind.GLUCOSE_RANGE -> glucoseText to displayRange(glucose, displayable)
                ProviderKind.GLUCOSE_RANGED,
                ProviderKind.GLUCOSE_IMAGE,
                ProviderKind.GRAPH,
                ProviderKind.GRAPH_LARGE,
                -> glucoseText to "Glucose"
                ProviderKind.DATE -> DASH to "Date"
                else -> DASH to "Sugarlicious"
            }

        fun clinicalText(text: String): CharSequence {
            if (freshness != Freshness.SIGNAL_LOSS || glucoseText == DASH) return text
            val start = text.indexOf(glucoseText)
            if (start < 0) return text
            return android.text.SpannableString(text).apply {
                setSpan(android.text.style.ForegroundColorSpan(0xFF9E9E9E.toInt()), start, start + glucoseText.length, android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            }
        }

        val description = PlainComplicationText.Builder(presentation?.contentDescription ?: pair.second).build()
        val tap =
            if (kind == ProviderKind.DATE) {
                calendarComplicationAction(this, now)
            } else {
                PendingIntent.getActivity(
                    this,
                    kind.ordinal,
                    packageManager.getLaunchIntentForPackage(packageName) ?: Intent(),
                    PendingIntent.FLAG_IMMUTABLE,
                )
            }

        if (kind == ProviderKind.LOOP && type == ComplicationType.MONOCHROMATIC_IMAGE) {
            val image = loopComplicationIcon(therapyState)
            return MonochromaticImageComplicationData
                .Builder(image, description)
                .setTapAction(tap)
                .build()
        }

        if (kind == ProviderKind.TIR && type != ComplicationType.SHORT_TEXT) {
            val stats = tirStats(state, now, thresholds)
            val tirData =
                when (type) {
                    ComplicationType.LONG_TEXT -> {
                        fun format(range: CgmThresholds): String {
                            val percent = if (range == thresholds) stats.text else tirStats(state, now, range).text
                            return "${range.lowMgDl.toInt()}-${range.highMgDl.toInt()}: $percent"
                        }
                        val standard = format(CgmThresholds.DEFAULT)
                        val configured = format(thresholds)
                        LongTextComplicationData
                            .Builder(PlainComplicationText.Builder(configured).build(), description)
                            .setTitle(PlainComplicationText.Builder(standard).build())
                            .setTapAction(tap)
                            .build()
                    }

                    ComplicationType.RANGED_VALUE -> {
                        val builder =
                            RangedValueComplicationData
                                .Builder(stats.inRangePercent, 0f, 100f, description)
                                .setText(PlainComplicationText.Builder(stats.text).build())
                                .setTitle(PlainComplicationText.Builder(pair.second).build())
                                .setTapAction(tap)
                        complicationIcon(kind, therapyState)?.let(builder::setMonochromaticImage)
                        builder.build()
                    }

                    ComplicationType.GOAL_PROGRESS -> {
                        GoalProgressComplicationData
                            .Builder(
                                stats.inRangePercent,
                                TIR_GOAL_PERCENT,
                                description,
                            ).setText(PlainComplicationText.Builder(stats.text).build())
                            .setTapAction(tap)
                            .build()
                    }

                    ComplicationType.WEIGHTED_ELEMENTS -> {
                        val graphColors = readGraphColors()
                        val elements =
                            buildList {
                                if (stats.lowPercent > 0f) add(WeightedElementsComplicationData.Element(stats.lowPercent, graphColors.cgmLow))
                                if (stats.inRangePercent >
                                    0f
                                ) {
                                    add(WeightedElementsComplicationData.Element(stats.inRangePercent, graphColors.cgmInRange))
                                }
                                if (stats.highPercent > 0f) add(WeightedElementsComplicationData.Element(stats.highPercent, graphColors.cgmHigh))
                                if (isEmpty()) add(WeightedElementsComplicationData.Element(1f, graphColors.axisLabel))
                            }
                        WeightedElementsComplicationData
                            .Builder(elements, description)
                            .setText(PlainComplicationText.Builder(stats.text).build())
                            .setTapAction(tap)
                            .build()
                    }

                    else -> null
                }
            if (tirData != null) return tirData
        }

        if (
            kind == ProviderKind.GLUCOSE_IMAGE ||
            kind == ProviderKind.GRAPH ||
            kind == ProviderKind.GRAPH_LARGE
        ) {
            val nativeGraph = kind == ProviderKind.GRAPH && type == ComplicationType.LONG_TEXT
            val apexBands = nativeGraph && (graphProfile == WatchfaceGraphProfile.APEX || graphProfile == WatchfaceGraphProfile.SIMPLEULTRA)
            // Keep all dots in the primary image. Some WFF transitions restore this image
            // without the small-image layer that provides the in-range tint.
            val packedOrbit = nativeGraph && packOrbitGraphInPrimaryImage
            val dialGraph = nativeGraph && graphProfile.isDialGraph
            val rangeBitmap =
                if (graphProfile == WatchfaceGraphProfile.PULSE) {
                    createGraphBitmap(graphProfile.width, graphProfile.height * 4)
                } else if (nativeGraph && !apexBands && !packedOrbit && !dialGraph) {
                    createGraphBitmap(graphProfile.width, graphProfile.height * ORBIT_GRAPH_STYLES)
                } else {
                    null
                }
            val bitmap = renderImage(state = therapyState, kind = kind, now = now, rangeBitmap = rangeBitmap, apexBands = apexBands, packedOrbit = packedOrbit)
            if (graphProfile == WatchfaceGraphProfile.ATLAS) {
                val header =
                    Paint(Paint.ANTI_ALIAS_FLAG).apply {
                        typeface = Typeface.DEFAULT_BOLD
                        color = Color.WHITE
                        textAlign = Paint.Align.RIGHT
                        textSize = 23f
                    }
                drawAtlasGlucoseLabel(
                    this,
                    Canvas(bitmap),
                    glucoseText,
                    glucose?.trend?.takeIf { freshness in setOf(Freshness.CURRENT, Freshness.DELAYED) && boundary == null },
                    bitmap.width.toFloat(),
                    AtlasGraphStyle.entries.size * graphProfile.height + ATLAS_HEADER_HEIGHT - 9f,
                    header,
                )
            }
            // The WFF runtime persists bitmap icons across visibility changes; TYPE_DATA icons
            // render initially but cannot be serialized by the watchface image cache.
            val icon = Icon.createWithBitmap(bitmap)
            return when {
                dialGraph -> {
                    val pulse = graphProfile == WatchfaceGraphProfile.PULSE
                    val (text, title) =
                        if (pulse) {
                            PlainComplicationText.Builder(deltaText.ifBlank { DASH }).build() to PlainComplicationText.Builder(ageText).build()
                        } else {
                            PlainComplicationText.Builder(glucoseText).build() to PlainComplicationText.Builder("Glukose").build()
                        }
                    val monochrome =
                        if (pulse) {
                            val trend = glucose?.trend?.takeIf { freshness in setOf(Freshness.CURRENT, Freshness.DELAYED) && boundary == null && displayable }
                            val delta = text.getTextAt(resources, java.time.Instant.ofEpochMilli(now)).toString()
                            Icon.createWithBitmap(renderPulsePanel(trend, delta, bitmap))
                        } else {
                            icon
                        }
                    val value =
                        when {
                            graphProfile == WatchfaceGraphProfile.ATLAS -> atlasGraphAge(glucose?.measuredAtEpochMs.takeIf { displayable }, now)
                            pulse && !displayable -> PlainComplicationText.Builder("-").build()
                            else -> PlainComplicationText.Builder(glucoseText).build()
                        }
                    LongTextComplicationData
                        .Builder(value, description)
                        .setTitle(title)
                        .setMonochromaticImage(MonochromaticImage.Builder(monochrome).setAmbientImage(monochrome).build())
                        .apply {
                            val graphIcon =
                                when {
                                    pulse -> Icon.createWithBitmap(requireNotNull(rangeBitmap))
                                    graphProfile == WatchfaceGraphProfile.AXIS -> icon
                                    else -> null
                                }
                            if (graphIcon != null) {
                                setSmallImage(SmallImage.Builder(graphIcon, SmallImageType.PHOTO).setAmbientImage(graphIcon).build())
                            }
                        }.setTapAction(tap)
                        .build()
                }
                apexBands ->
                    LongTextComplicationData
                        .Builder(PlainComplicationText.Builder(if (previewMode) "full" else WatchfaceHandsOpacity.text(this, graphProfile)).build(), description)
                        .setTitle(PlainComplicationText.Builder("ApexGraphBands").build())
                        .setMonochromaticImage(MonochromaticImage.Builder(icon).setAmbientImage(icon).build())
                        .build()
                packedOrbit ->
                    LongTextComplicationData
                        .Builder(PlainComplicationText.Builder(if (previewMode) "full" else WatchfaceHandsOpacity.text(this, graphProfile)).build(), description)
                        .setTitle(PlainComplicationText.Builder("OrbitGraphLayers").build())
                        .setMonochromaticImage(MonochromaticImage.Builder(icon).setAmbientImage(icon).build())
                        .build()
                rangeBitmap != null ->
                    LongTextComplicationData
                        .Builder(PlainComplicationText.Builder(if (previewMode) "full" else WatchfaceHandsOpacity.text(this, graphProfile)).build(), description)
                        .setTitle(PlainComplicationText.Builder("OrbitGraphAccent").build())
                        .setMonochromaticImage(MonochromaticImage.Builder(icon).setAmbientImage(icon).build())
                        .setSmallImage(
                            rangeBitmap.let { range ->
                                val rangeIcon = Icon.createWithBitmap(range)
                                SmallImage.Builder(rangeIcon, SmallImageType.PHOTO).setAmbientImage(rangeIcon).build()
                            },
                        ).build()
                type == ComplicationType.PHOTO_IMAGE ->
                    PhotoImageComplicationData
                        .Builder(icon, description)
                        .setTapAction(tap)
                        .build()
                else ->
                    SmallImageComplicationData
                        .Builder(SmallImage.Builder(icon, SmallImageType.PHOTO).build(), description)
                        .setTapAction(tap)
                        .build()
            }
        }

        if (type == ComplicationType.RANGED_VALUE) {
            when (kind) {
                ProviderKind.GLUCOSE,
                ProviderKind.GLUCOSE_TREND,
                ProviderKind.GLUCOSE_RANGED,
                -> {
                    val value =
                        if (displayable && glucose != null) {
                            glucose.valueMgDl
                                .toFloat()
                                .coerceIn(
                                    GLUCOSE_GAUGE_MIN,
                                    GLUCOSE_GAUGE_MAX,
                                )
                        } else {
                            GLUCOSE_GAUGE_MIN
                        }

                    val trendValue =
                        trendText.ifBlank { "→" }

                    val exposesTrend =
                        kind == ProviderKind.GLUCOSE_TREND ||
                            kind == ProviderKind.GLUCOSE_RANGED

                    val rangedDescription =
                        PlainComplicationText
                            .Builder(
                                if (exposesTrend) "$glucoseText $trendValue" else glucoseText,
                            ).build()

                    val builder =
                        RangedValueComplicationData
                            .Builder(
                                value,
                                GLUCOSE_GAUGE_MIN,
                                GLUCOSE_GAUGE_MAX,
                                rangedDescription,
                            ).setText(
                                PlainComplicationText
                                    .Builder(
                                        if (exposeApexGlucoseRange) glucoseText else clinicalText(glucoseText),
                                    ).build(),
                            ).setTapAction(tap)

                    val title =
                        if (exposeApexGlucoseRange) {
                            val currentReading = freshness == Freshness.CURRENT || freshness == Freshness.DELAYED
                            val range = glucose?.valueMgDl?.takeIf { displayable && currentReading }?.let(thresholds::classify)
                            when (range) {
                                CgmRangeClass.VERY_LOW, CgmRangeClass.LOW -> "ApexGlucoseLow"
                                CgmRangeClass.IN_RANGE -> "ApexGlucoseTarget"
                                CgmRangeClass.HIGH, CgmRangeClass.VERY_HIGH -> "ApexGlucoseHigh"
                                null -> "ApexGlucoseUnavailable"
                            }
                        } else {
                            presentation?.title
                        }
                    title?.let { title ->
                        builder.setTitle(
                            PlainComplicationText.Builder(title).build(),
                        )
                    }
                    presentation?.trend?.let { trend ->
                        TrendComplicationIcon
                            .monochromaticImage(
                                this,
                                trend,
                                catalogId = appearanceCatalogId,
                            )?.let(builder::setMonochromaticImage)
                    }
                    complicationIcon(kind, therapyState, glucoseRanged = true)?.let(builder::setMonochromaticImage)
                    boundaryTrendIcon?.let(builder::setMonochromaticImage)

                    if (!exposeApexGlucoseRange) {
                        if (freshness == Freshness.SIGNAL_LOSS) {
                            builder.setColorRamp(ColorRamp(intArrayOf(0xFF9E9E9E.toInt()), false))
                        } else if (displayable && glucose != null) {
                            (applicationContext as? ComplicationGlucoseColorSource)
                                ?.outOfRangeGlucoseColor(glucose.valueMgDl)
                                ?.let { builder.setColorRamp(ColorRamp(intArrayOf(it), false)) }
                        }
                    }
                    return builder.build()
                }

                ProviderKind.IOB,
                ProviderKind.COB,
                ProviderKind.SENSOR_AGE,
                -> {
                    val triple =
                        when (kind) {
                            ProviderKind.IOB ->
                                Triple(
                                    therapyState
                                        ?.insulin
                                        ?.totalIob
                                        ?.toFloat()
                                        ?.coerceIn(0f, IOB_GAUGE_MAX) ?: 0f,
                                    0f,
                                    IOB_GAUGE_MAX,
                                )
                            ProviderKind.COB ->
                                Triple(
                                    therapyState
                                        ?.carbs
                                        ?.cobGrams
                                        ?.toFloat()
                                        ?.coerceIn(0f, COB_GAUGE_MAX) ?: 0f,
                                    0f,
                                    COB_GAUGE_MAX,
                                )
                            else -> Triple(0f, 0f, SENSOR_AGE_GAUGE_MAX_DAYS)
                        }
                    val builder =
                        RangedValueComplicationData
                            .Builder(triple.first, triple.second, triple.third, description)
                            .setText(PlainComplicationText.Builder(pair.first).build())
                            .setTapAction(tap)
                    complicationIcon(kind, therapyState)?.let(builder::setMonochromaticImage)
                    return builder.build()
                }

                ProviderKind.RESERVOIR -> {
                    val value =
                        therapyState
                            ?.pump
                            ?.reservoirUnits
                            ?.toFloat()
                            ?.coerceIn(0f, 300f)
                            ?: 0f

                    return RangedValueComplicationData
                        .Builder(
                            value,
                            0f,
                            300f,
                            description,
                        ).setText(
                            PlainComplicationText
                                .Builder(
                                    pair.first,
                                ).build(),
                        ).setTapAction(tap)
                        .apply { complicationIcon(kind, therapyState)?.let(::setMonochromaticImage) }
                        .build()
                }

                ProviderKind.PUMP_BATTERY -> {
                    val value =
                        therapyState
                            ?.pump
                            ?.batteryPercent
                            ?.toFloat()
                            ?.coerceIn(0f, 100f)
                            ?: 0f

                    return RangedValueComplicationData
                        .Builder(
                            value,
                            0f,
                            100f,
                            description,
                        ).setText(
                            PlainComplicationText
                                .Builder(
                                    pair.first,
                                ).build(),
                        ).setTapAction(tap)
                        .build()
                }

                ProviderKind.PHONE_BATTERY -> {
                    val value =
                        therapyState
                            ?.device
                            ?.phoneBatteryPercent
                            ?.toFloat()
                            ?.coerceIn(0f, 100f)
                            ?: 0f

                    return RangedValueComplicationData
                        .Builder(
                            value,
                            0f,
                            100f,
                            description,
                        ).setText(
                            PlainComplicationText
                                .Builder(
                                    pair.first,
                                ).build(),
                        ).setTapAction(tap)
                        .build()
                }

                else -> Unit
            }
        }

        if (
            kind == ProviderKind.LONG_STATUS ||
            type == ComplicationType.LONG_TEXT
        ) {
            val longText = presentation?.text ?: pair.first
            val longTitle = presentation?.title ?: pair.second.takeIf { presentation == null }
            val builder =
                LongTextComplicationData
                    .Builder(
                        PlainComplicationText.Builder(clinicalText(longText)).build(),
                        description,
                    ).setTapAction(tap)
            longTitle?.let {
                builder.setTitle(PlainComplicationText.Builder(it).build())
            }
            presentation?.trend?.let { trend ->
                TrendComplicationIcon.monochromaticImage(this, trend, catalogId = appearanceCatalogId)?.let(builder::setMonochromaticImage)
            }
            complicationIcon(kind, therapyState)?.let(builder::setMonochromaticImage)
            boundaryTrendIcon?.let(builder::setMonochromaticImage)
            return builder.build()
        }

        val shortText = presentation?.text ?: pair.first
        val shortBuilder =
            ShortTextComplicationData
                .Builder(
                    PlainComplicationText
                        .Builder(
                            clinicalText(if (kind == ProviderKind.IOB_COB_BASAL) shortText else shortText.take(16)),
                        ).build(),
                    description,
                ).setTapAction(tap)
        (
            presentation?.title
                ?: pair.second.takeIf { presentation == null && (kind == ProviderKind.IOB_COB_BASAL || kind == ProviderKind.RESERVOIR) }
        )?.let {
            shortBuilder.setTitle(PlainComplicationText.Builder(if (kind == ProviderKind.IOB_COB_BASAL) it else it.take(16)).build())
        }
        presentation?.trend?.let { trend ->
            TrendComplicationIcon.monochromaticImage(this, trend, catalogId = appearanceCatalogId)?.let(shortBuilder::setMonochromaticImage)
        }
        complicationIcon(kind, therapyState)?.let(shortBuilder::setMonochromaticImage)
        boundaryTrendIcon?.let(shortBuilder::setMonochromaticImage)
        return shortBuilder.build()
    }

    internal fun renderPulsePanel(trend: Trend?, delta: String, graph: Bitmap): Bitmap {
        val bitmap = createGraphBitmap(175, 72 + graph.height)
        val canvas = Canvas(bitmap)
        canvas.drawBitmap(graph, 0f, 72f, null)
        val glyph = trend?.let { TrendComplicationIcon.render(this, it, 19) }
        if (glyph != null) {
            canvas.drawBitmap(glyph, 40f - glyph.width / 2f, 56f - glyph.height / 2f, null)
        } else {
            val missing =
                Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    color = Color.WHITE
                    textSize = 19f
                    textAlign = Paint.Align.CENTER
                }
            canvas.drawText(DASH, 40f, 62f, missing)
        }
        val paint =
            Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.WHITE
                typeface = Typeface.DEFAULT_BOLD
                textSize = 23f
                textAlign = Paint.Align.CENTER
            }
        val width = paint.measureText(delta)
        if (width > 70f) paint.textSize *= 70f / width
        canvas.drawText(delta, 135f, 24f - (paint.ascent() + paint.descent()) / 2f, paint)
        return bitmap
    }

    @SuppressLint("UseKtx")
    private fun createGraphBitmap(width: Int, height: Int): Bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)

    private fun renderImage(
        state: TherapyDisplayState?,
        kind: ProviderKind,
        now: Long,
        rangeBitmap: Bitmap?,
        apexBands: Boolean = false,
        packedOrbit: Boolean = false,
    ): Bitmap {
        val valueOnly = kind == ProviderKind.GLUCOSE_IMAGE
        val (width, height) = complicationImageSize(kind, graphProfile)
        val rows =
            when {
                apexBands -> if (graphProfile == WatchfaceGraphProfile.SIMPLEULTRA) 4 else 3
                graphProfile == WatchfaceGraphProfile.ATLAS -> AtlasGraphStyle.entries.size + 1
                graphProfile == WatchfaceGraphProfile.AXIS -> 2
                packedOrbit -> 1 + ORBIT_GRAPH_STYLES + if (includeOrbitTargetLayer) 1 else 0
                else -> 1
            }
        val headerHeight = if (graphProfile == WatchfaceGraphProfile.ATLAS) ATLAS_HEADER_HEIGHT else 0
        val bitmap = createGraphBitmap(width, height * rows + headerHeight)
        val canvas = Canvas(bitmap)
        // The WFF cache retains the monochrome image across wake and wallpaper recreation.
        // Row zero is the Custom base, followed by Custom range, Normal dots and Normal guides.
        val rangeCanvas =
            if (packedOrbit) {
                Canvas(bitmap).apply { translate(0f, height.toFloat()) }
            } else {
                rangeBitmap?.let(::Canvas)
            }

        val glucose = state?.glucose
        if (valueOnly) {
            drawValueImage(canvas, glucose, TherapyDisplayFormatter.freshness(state, now), height, now)
            return bitmap
        }

        val windowMs =
            if (kind == ProviderKind.GRAPH_LARGE) {
                GRAPH_LARGE_WINDOW_MS
            } else if (graphProfile.isDialGraph) {
                WatchfaceCgmGraphRenderer.HISTORY_MS
            } else {
                readComplicationGraphHours() * 60L * 60_000L
            }

        drawGraphImage(
            canvas = canvas,
            state = state,
            height = height,
            now = now,
            windowMs = windowMs,
            watchface = kind == ProviderKind.GRAPH,
            inRangeCanvas = rangeCanvas,
            apexBands = apexBands,
            fixedTargetCanvas =
                when {
                    packedOrbit && includeOrbitTargetLayer -> Canvas(bitmap).apply { translate(0f, (height * (1 + ORBIT_GRAPH_STYLES)).toFloat()) }
                    apexBands && graphProfile == WatchfaceGraphProfile.SIMPLEULTRA -> Canvas(bitmap).apply { translate(0f, (height * 3).toFloat()) }
                    else -> null
                },
        )
        return bitmap
    }

    private fun drawValueImage(
        canvas: Canvas,
        glucose: GlucoseState?,
        freshness: Freshness,
        height: Int,
        now: Long,
    ) {
        val width = canvas.width
        val valuePaint =
            Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = if (freshness == Freshness.SIGNAL_LOSS) 0xFF9E9E9E.toInt() else glucoseColor(glucose)
                textAlign = Paint.Align.CENTER
                app.sugarlicious.uishared.SystemTypography
                    .apply(this, true)
                textSize = 88f
            }
        val metaPaint =
            Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.LTGRAY
                textAlign = Paint.Align.CENTER
                typeface = Typeface.DEFAULT
                textSize = 28f
            }

        val glucoseValue = glucose?.let(::glucose) ?: DASH
        val arrowValue = glucose?.let { arrow(it.trend) }.orEmpty()
        val boundary = app.sugarlicious.model.cgmBoundaryDisplay(glucose?.valueMgDl)
        val value = boundary?.let { "${it.label} !!" } ?: (glucoseValue + arrowValue)
        val widthPx = valuePaint.measureText(value)
        if (widthPx > width * 0.9f) valuePaint.textSize *= width * 0.9f / widthPx
        canvas.drawText(value, width / 2f, height * 0.58f, valuePaint)

        val meta =
            glucose?.let {
                val delta = signed(it.deltaMgDl, it.displayUnit).ifBlank { DASH }
                "$delta · ${timeAgo(it.measuredAtEpochMs, now)}"
            } ?: "No data"
        canvas.drawText(meta, width / 2f, height * 0.82f, metaPaint)
    }

    private fun drawGraphImage(
        canvas: Canvas,
        state: TherapyDisplayState?,
        height: Int,
        now: Long,
        windowMs: Long,
        watchface: Boolean,
        inRangeCanvas: Canvas?,
        apexBands: Boolean,
        fixedTargetCanvas: Canvas?,
    ) {
        val width = canvas.width
        val thresholds = readCgmThresholds()
        val timeWindow = standardWearGraphWindow(now, windowMs)
        val samples =
            buildList {
                addAll(state?.glucoseHistory.orEmpty())
                state?.glucose?.let { glucose ->
                    add(
                        GlucoseSample(
                            valueMgDl = glucose.valueMgDl,
                            measuredAtEpochMs = glucose.measuredAtEpochMs,
                            source = glucose.source,
                            sensorId = glucose.sensorId,
                            sessionId = glucose.sessionId,
                            sequenceNumber = glucose.sequenceNumber,
                            receivedAtEpochMs = glucose.receivedAtEpochMs,
                            quality = glucose.quality,
                        ),
                    )
                }
            }
        if (watchface) {
            val displayUnit = state?.glucose?.displayUnit ?: GlucoseUnit.MG_DL
            val identity =
                app.sugarlicious.model.CgmGraphHistoryPresentation
                    .identity(state?.glucose)
                    ?: app.sugarlicious.model.CgmGraphHistoryPresentation
                        .latestIdentity(samples)
            if (graphProfile == WatchfaceGraphProfile.ATLAS) {
                drawAtlasGraph(canvas, samples, timeWindow, thresholds, identity)
                return
            }
            if (graphProfile.isCompactGraph) {
                val axis = graphProfile == WatchfaceGraphProfile.AXIS
                val ink = WatchfaceGraphRangeInk.compact(0xFFFF5555.toInt(), 0xFFFFAD42.toInt())
                WatchfaceCgmGraphRenderer.render(
                    canvas,
                    width,
                    height,
                    samples,
                    timeWindow,
                    thresholds,
                    activeIdentity = identity,
                    dynamicScale = true,
                    alwaysShowThresholdGuides = true,
                    targetLines = !axis,
                    showFixedTarget = true,
                    rangeInk = ink,
                )
                if (!axis && inRangeCanvas != null) {
                    val unavailable = TherapyDisplayFormatter.freshness(state, now) in setOf(Freshness.NO_DATA, Freshness.ERROR, Freshness.SIGNAL_LOSS)
                    val mask = WatchfaceGraphRangeInk(Color.WHITE, Color.WHITE, Color.WHITE, includeAlarmLimits = true)
                    // Pulse tints each row independently. The final row carries unavailable guides only.
                    for ((row, layer) in listOf(WatchfaceGraphLayer.BELOW_RANGE, WatchfaceGraphLayer.IN_RANGE, WatchfaceGraphLayer.ABOVE_RANGE, WatchfaceGraphLayer.ALL).withIndex()) {
                        val missingGuides = row == 3
                        if (missingGuides && !unavailable) continue
                        val saved = inRangeCanvas.save()
                        inRangeCanvas.translate(0f, (height * row).toFloat())
                        WatchfaceCgmGraphRenderer.render(
                            inRangeCanvas,
                            width,
                            height,
                            samples,
                            timeWindow,
                            thresholds,
                            activeIdentity = identity,
                            dynamicScale = true,
                            alwaysShowThresholdGuides = true,
                            targetLines = !unavailable || missingGuides,
                            drawSamples = !missingGuides,
                            layer = layer,
                            rangeInk = mask,
                            showFixedTarget = !missingGuides,
                        )
                        inRangeCanvas.restoreToCount(saved)
                    }
                }
                if (axis) {
                    // The second row is the editor-tinted guide mask, independent of the sample colors.
                    val saved = canvas.save()
                    canvas.translate(0f, height.toFloat())
                    WatchfaceCgmGraphRenderer.render(
                        canvas,
                        width,
                        height,
                        samples,
                        timeWindow,
                        thresholds,
                        activeIdentity = identity,
                        dynamicScale = true,
                        alwaysShowThresholdGuides = true,
                        rangeInk = ink.copy(guideColor = Color.WHITE),
                        showFixedTarget = true,
                        drawSamples = false,
                    )
                    canvas.restoreToCount(saved)
                }
                return
            }
            val layers =
                if (apexBands) {
                    listOf(WatchfaceGraphLayer.BELOW_RANGE, WatchfaceGraphLayer.IN_RANGE, WatchfaceGraphLayer.ABOVE_RANGE)
                } else {
                    listOf(WatchfaceGraphLayer.ALL)
                }

            fun renderLayer(
                target: Canvas,
                index: Int,
                layer: WatchfaceGraphLayer,
                customRange: Canvas? = null,
                rangeInk: WatchfaceGraphRangeInk? = null,
                targetLines: Boolean = true,
                drawSamples: Boolean = true,
            ) {
                val saved = target.save()
                try {
                    target.translate(0f, index * height.toFloat())
                    target.clipRect(0, 0, width, height)
                    WatchfaceCgmGraphRenderer.render(
                        target,
                        width,
                        height,
                        samples,
                        timeWindow,
                        thresholds,
                        targetLines = targetLines,
                        semicircle = true,
                        dynamicScale = true,
                        displayUnit = displayUnit,
                        inRangeCanvas = customRange,
                        activeIdentity = identity,
                        layer = layer,
                        showThresholdLabels = !apexBands && inRangeCanvas == null,
                        rangeInk = rangeInk,
                        drawSamples = drawSamples,
                        showFixedTarget = fixedTargetCanvas != null,
                        fixedTargetCanvas = fixedTargetCanvas,
                    )
                } finally {
                    target.restoreToCount(saved)
                }
            }

            val savedRange = inRangeCanvas?.save()
            try {
                inRangeCanvas?.clipRect(0, 0, width, height)
                layers.forEachIndexed { index, layer -> renderLayer(canvas, index, layer, customRange = inRangeCanvas) }
            } finally {
                if (savedRange != null) inRangeCanvas.restoreToCount(savedRange)
            }
            // After the custom tint row, keep Normal's white dots and tintable guides on separate rows.
            inRangeCanvas?.let {
                renderLayer(it, 1, WatchfaceGraphLayer.ALL, rangeInk = WatchfaceGraphRangeInk.ORBIT_NORMAL_MASK, targetLines = false)
                renderLayer(it, 2, WatchfaceGraphLayer.ALL, rangeInk = WatchfaceGraphRangeInk.ORBIT_NORMAL_MASK, drawSamples = false)
            }
            return
        }
        val colors = readGraphColors()
        val graphStyle = readGraphStyle()
        // Fixed-pixel bitmaps use chart scale rather than the physical watch View density.
        val density = width / 200f
        SharedWearCgmGraphRenderer.render(
            canvas = canvas,
            widthPx = width,
            heightPx = height,
            density = density,
            scaledDensity = density * resources.configuration.fontScale,
            input =
                SharedWearCgmGraphInput(
                    history = samples,
                    activeIdentity =
                        app.sugarlicious.model.CgmGraphHistoryPresentation
                            .identity(state?.glucose) ?: app.sugarlicious.model.CgmGraphHistoryPresentation
                            .latestIdentity(samples),
                    timeWindow = timeWindow,
                    nowEpochMs = now,
                    thresholds = thresholds,
                    palette =
                        SharedWearCgmGraphPalette(
                            background = colors.graphBackground,
                            targetArea = colors.rangeInRange,
                            highArea = colors.rangeHigh,
                            lowArea = colors.rangeLow,
                            highLine = colors.highLine,
                            lowLine = colors.lowLine,
                            dotHigh = colors.cgmHigh,
                            dotInRange = colors.cgmInRange,
                            dotLow = colors.cgmLow,
                            dotVeryHigh = colors.cgmVeryHigh,
                            dotVeryLow = colors.cgmVeryLow,
                            dotOutline = colors.outline,
                            axisText = colors.axisLabel,
                            axisTick = colors.axisTick,
                            nowLine = colors.nowLine,
                            border = colors.border,
                            predictionIob = colors.predictionIob,
                            predictionCob = colors.predictionCob,
                            predictionUam = colors.predictionUam,
                            predictionZeroTemp = colors.predictionZeroTemp,
                            targetText = colors.targetValue,
                            emptyText = colors.signalLoss,
                        ),
                    style =
                        SharedWearCgmGraphStyle(
                            maximumScaleEnabled = false,
                            dotRadiusDp = graphStyle.cgmDotRadiusDp,
                            dotOutlineWidthDp = graphStyle.cgmDotOutlineWidthDp,
                            dotOutlineEnabled = graphStyle.cgmDotOutlineEnabled,
                            historicalDotOutlineEnabled = graphStyle.cgmHistoricalDotOutlineEnabled,
                            currentDotOutlineEnabled = true,
                            historicalDotOutlineWidthDp = graphStyle.cgmHistoricalDotOutlineWidthDp,
                            currentDotOutlineWidthDp = graphStyle.cgmCurrentDotOutlineWidthDp,
                            scaleLaneOpacityPercent = graphStyle.scaleLaneOpacityPercent,
                        ),
                    dynamicScale = true,
                    emptyLabel = "No history",
                ),
        )
    }

    private fun readComplicationGraphHours(): Int =
        getSharedPreferences("watch_display", Context.MODE_PRIVATE)
            .getInt("complication_graph_hours", 3)
            .takeIf { it in listOf(1, 2, 6, 12, 24) }
            ?: 3

    private fun readGraphColors(): WatchGraphColors {
        val defaults = WatchGraphColors()
        val preferences = getSharedPreferences("watch_display", Context.MODE_PRIVATE)
        return WatchGraphColors(
            graphBackground = preferences.getInt("graph_color_background", defaults.graphBackground),
            rangeLow = preferences.getInt("graph_color_range_low", defaults.rangeLow),
            rangeInRange = preferences.getInt("graph_color_range_in", defaults.rangeInRange),
            rangeHigh = preferences.getInt("graph_color_range_high", defaults.rangeHigh),
            cgmLow = preferences.getInt("graph_color_cgm_low", defaults.cgmLow),
            cgmInRange = preferences.getInt("graph_color_cgm_in", defaults.cgmInRange),
            cgmHigh = preferences.getInt("graph_color_cgm_high", defaults.cgmHigh),
            divider = preferences.getInt("graph_color_divider", defaults.divider),
            border = preferences.getInt("graph_color_border", defaults.border),
            highLine = preferences.getInt("graph_color_high_line", defaults.highLine),
            lowLine = preferences.getInt("graph_color_low_line", defaults.lowLine),
            axisLabel = preferences.getInt("graph_color_axis_label", defaults.axisLabel),
            axisTick = preferences.getInt("graph_color_axis_tick", defaults.axisTick),
            nowLine = preferences.getInt("graph_color_now_line", defaults.nowLine),
            outline = preferences.getInt("graph_color_outline", defaults.outline),
        )
    }

    private fun readGraphStyle(): WatchGraphStyle {
        val defaults = WatchGraphStyle()
        val preferences =
            getSharedPreferences(
                "watch_display",
                Context.MODE_PRIVATE,
            )

        return WatchGraphStyle(
            cgmDotRadiusDp =
                preferences
                    .getFloat(
                        "cgm_dot_radius_dp",
                        defaults.cgmDotRadiusDp,
                    ).coerceIn(1.5f, 6.0f),
            cgmDotOutlineEnabled =
                preferences.getBoolean(
                    "cgm_dot_outline_enabled",
                    defaults.cgmDotOutlineEnabled,
                ),
            cgmDotOutlineWidthDp =
                preferences
                    .getFloat(
                        "cgm_dot_outline_width_dp",
                        defaults.cgmDotOutlineWidthDp,
                    ).coerceIn(0.25f, 3.0f),
        )
    }

    private fun readCgmThresholds(): CgmThresholds = complicationCgmThresholds()

    private fun complicationIcon(
        kind: ProviderKind,
        state: TherapyDisplayState?,
        glucoseRanged: Boolean = false,
    ): MonochromaticImage? {
        if (kind == ProviderKind.GLUCOSE && glucoseRanged) return TrendComplicationIcon.glucoseValueImage(this)
        val resource =
            when (kind) {
                ProviderKind.GLUCOSE -> R.drawable.ic_complication_glucose
                ProviderKind.BASAL -> basalIconResource(state?.basal)
                ProviderKind.IOB -> app.sugarlicious.uishared.R.drawable.ic_iob
                ProviderKind.IOB_COB,
                ProviderKind.IOB_COB_BASAL,
                -> app.sugarlicious.uishared.R.drawable.ic_iob
                ProviderKind.COB -> app.sugarlicious.uishared.R.drawable.ic_cob
                ProviderKind.TIR -> app.sugarlicious.uishared.R.drawable.ic_tir
                ProviderKind.RESERVOIR -> app.sugarlicious.uishared.R.drawable.ic_reservoir
                ProviderKind.LOOP -> return loopComplicationIcon(state)
                else -> return null
            }
        return MonochromaticImage.Builder(Icon.createWithResource(this, resource)).build()
    }

    private fun basalIconResource(basal: BasalState?): Int {
        val absolute = basal?.tempAbsoluteUnitsPerHour
        val base = basal?.currentUnitsPerHour
        val percent = basal?.tempPercent
        return when {
            absolute != null && base != null && absolute > base + BASAL_COMPARE_EPSILON ->
                R.drawable.ic_complication_basal_more
            absolute != null && base != null && absolute < base - BASAL_COMPARE_EPSILON ->
                R.drawable.ic_complication_basal_less
            percent != null && percent > 100 ->
                R.drawable.ic_complication_basal_more
            percent != null && percent < 100 ->
                R.drawable.ic_complication_basal_less
            else -> R.drawable.ic_complication_basal
        }
    }

    private fun loopComplicationIcon(state: TherapyDisplayState?): MonochromaticImage {
        val resource =
            when (loopPresentation(state).visualState) {
                LoopVisualState.CLOSED -> R.drawable.ic_complication_loop_closed
                LoopVisualState.SUSPENDED -> R.drawable.ic_complication_loop_suspended
                LoopVisualState.DEACTIVATED,
                LoopVisualState.UNKNOWN,
                -> R.drawable.ic_complication_loop_open
                LoopVisualState.PUMP_SUSPENDED -> R.drawable.ic_complication_pump_suspended
            }
        return MonochromaticImage.Builder(Icon.createWithResource(this, resource)).build()
    }

    private fun glucoseColor(glucose: GlucoseState?): Int =
        when {
            glucose == null -> Color.GRAY
            glucose.valueMgDl in DISPLAY_LOW_MGDL..DISPLAY_HIGH_MGDL ->
                Color.WHITE

            else -> Color.rgb(255, 92, 105)
        }

    private data class TirStats(
        val lowPercent: Float,
        val inRangePercent: Float,
        val highPercent: Float,
        val hasData: Boolean,
    ) {
        val text: String get() = if (hasData) "${inRangePercent.toInt()}%" else DASH
    }

    private fun tirStats(
        state: TherapyDisplayState?,
        now: Long,
        thresholds: CgmThresholds,
    ): TirStats {
        val samples =
            state?.glucoseHistory.orEmpty().filter {
                it.quality == app.sugarlicious.model.CgmQuality.VALID &&
                    it.valueMgDl.isFinite() &&
                    it.measuredAtEpochMs in (now - TIR_WINDOW_MS)..now
            }
        if (samples.isEmpty()) return TirStats(0f, 0f, 0f, false)
        val total = samples.size.toFloat()
        val low = samples.count { it.valueMgDl < thresholds.lowMgDl } * 100f / total
        val high = samples.count { it.valueMgDl > thresholds.highMgDl } * 100f / total
        return TirStats(low, (100f - low - high).coerceIn(0f, 100f), high, true)
    }

    private fun compactTherapyStatus(state: TherapyDisplayState?): String =
        "${TherapyDisplayFormatter.therapyBridge(TherapyBridgeDisplayField.IOB, state?.insulin?.totalIob, state)} · " +
            TherapyDisplayFormatter.therapyBridge(TherapyBridgeDisplayField.COB, state?.carbs?.cobGrams, state)

    private fun longStatus(
        glucoseText: String,
        trendText: String,
        deltaText: String,
        ageText: String,
        state: TherapyDisplayState?,
        freshness: Freshness,
    ): String =
        buildString {
            append(glucoseText)
            append(trendText)
            append(" · Δ ")
            append(deltaText.ifBlank { DASH })
            append(" · ")
            append(ageText)
            append(" · IOB ")
            append(TherapyDisplayFormatter.therapyBridge(TherapyBridgeDisplayField.IOB, state?.insulin?.totalIob, state))
            append(" · COB ")
            append(TherapyDisplayFormatter.therapyBridge(TherapyBridgeDisplayField.COB, state?.carbs?.cobGrams, state))
            append(" · Basal ")
            append(TherapyDisplayFormatter.therapyBridge(TherapyBridgeDisplayField.BASAL, state?.basal?.currentUnitsPerHour, state))
            append(" · ")
            append(loopLabel(state?.loop?.status))
            append(" · ")
            append(freshnessLabel(freshness))
        }

    private fun displayRange(
        glucose: GlucoseState?,
        displayable: Boolean,
    ): String =
        when {
            !displayable || glucose == null -> "no data"
            glucose.valueMgDl < DISPLAY_LOW_MGDL -> "low"
            glucose.valueMgDl > DISPLAY_HIGH_MGDL -> "high"
            else -> "in range"
        }

    private fun freshnessLabel(freshness: Freshness): String =
        when (freshness) {
            Freshness.CURRENT -> "live"
            Freshness.DELAYED -> "delayed"
            Freshness.STALE -> "stale"
            Freshness.SIGNAL_LOSS -> "signal_loss"
            Freshness.ERROR -> "sensor error"
            Freshness.NO_DATA -> "no data"
        }

    private fun loopLabel(status: String?): String =
        when (status?.lowercase()) {
            "enacted" -> "Loop active"
            "suggested" -> "Loop suggested"
            null -> DASH
            else -> status
        }

    private fun glucose(g: GlucoseState) = TherapyDisplayFormatter.glucose(g)

    private fun signed(
        v: Double?,
        u: GlucoseUnit,
    ) = TherapyDisplayFormatter.signedDelta(v, u)

    private fun arrow(t: Trend) = TherapyDisplayFormatter.trendArrow(t)

    private fun percent(v: Int?) = TherapyDisplayFormatter.percent(v)

    private fun timeAgo(
        t: Long?,
        now: Long,
    ) = TherapyDisplayFormatter.ageMinutes(t, now)

    private fun target(
        t: TargetState?,
        u: GlucoseUnit,
    ) = TherapyDisplayFormatter.target(t, u)

    private fun preview(now: Long): TherapyDisplayState {
        val history =
            (0..36).map { index ->
                val minutesAgo = (36 - index) * 5L
                val wave =
                    when {
                        index < 10 -> 108.0 + index * 2.0
                        index < 22 -> 128.0 - (index - 10) * 1.3
                        else -> 112.0 + (index - 22) * 0.8
                    }
                GlucoseSample(
                    valueMgDl = wave,
                    measuredAtEpochMs = now - minutesAgo * 60_000L,
                )
            }

        return TherapyDisplayState(
            receivedAtEpochMs = now,
            sourceVersion = "Lokale Quelle",
            glucose =
                GlucoseState(
                    valueMgDl = 123.0,
                    displayUnit = GlucoseUnit.MG_DL,
                    trend = Trend.FORTY_FIVE_UP,
                    measuredAtEpochMs = now - 2 * 60_000L,
                    deltaMgDl = 5.0,
                    averageDeltaMgDl = 3.0,
                ),
            glucoseHistory = history,
            insulin = InsulinState(1.2, 0.8, 0.4),
            carbs = CarbState(15.0, 0.0),
            basal =
                BasalState(
                    currentUnitsPerHour = 0.8,
                    tempPercent = 120,
                    displayText = "120%",
                ),
            target = TargetState(80.0, 160.0),
            loop = LoopState("enacted", now),
            pump = PumpState("OK", 120.0, 80),
            device = DeviceState(85, 90),
            profile = ProfileState("Default"),
            capabilities = DataCapability.entries.toSet(),
        )
    }

    companion object {
        private const val ORBIT_GRAPH_STYLES = 3
        private const val DASH = "—"

        private const val DISPLAY_LOW_MGDL = 80.0
        private const val DISPLAY_HIGH_MGDL = 160.0

        private const val GLUCOSE_GAUGE_MIN = 40f
        private const val GLUCOSE_GAUGE_MAX = 260f
        private const val IOB_GAUGE_MAX = 5f
        private const val COB_GAUGE_MAX = 60f
        private const val SENSOR_AGE_GAUGE_MAX_DAYS = 14f
        private const val TIR_GOAL_PERCENT = 70f
        private const val TIR_WINDOW_MS = 24 * 60 * 60_000L

        private const val GRAPH_LARGE_WINDOW_MS = 6 * 60 * 60_000L
        private const val FUTURE_TOLERANCE_MS = 5 * 60_000L
        private const val BASAL_COMPARE_EPSILON = 0.001
    }
}

class GlucoseComplication : TherapyComplicationService(ProviderKind.GLUCOSE, ComplicationType.SHORT_TEXT)

class GlucoseLongTextComplication :
    TherapyComplicationService(
        ProviderKind.GLUCOSE,
        ComplicationType.LONG_TEXT,
        SugarliciousComplicationIds.GLUCOSE_LONG,
    )

class GlucoseRangedValueComplication :
    TherapyComplicationService(
        ProviderKind.GLUCOSE,
        ComplicationType.RANGED_VALUE,
        SugarliciousComplicationIds.GLUCOSE_RANGED,
    )

class TrendOnlyComplication : TherapyComplicationService(ProviderKind.TREND_ONLY)

class DeltaOnlyComplication : TherapyComplicationService(ProviderKind.DELTA_ONLY)

class GlucosePlusDeltaComplication : TherapyComplicationService(ProviderKind.GLUCOSE_PLUS_DELTA, ComplicationType.SHORT_TEXT)

class GlucosePlusDeltaLongTextComplication :
    TherapyComplicationService(
        ProviderKind.GLUCOSE_PLUS_DELTA,
        ComplicationType.LONG_TEXT,
        SugarliciousComplicationIds.GLUCOSE_PLUS_DELTA_LONG,
    )

class GlucoseTrendDeltaAgeComplication : TherapyComplicationService(ProviderKind.GLUCOSE_TREND_DELTA_AGE, ComplicationType.SHORT_TEXT)

class GlucoseTrendDeltaAgeLongTextComplication :
    TherapyComplicationService(
        ProviderKind.GLUCOSE_TREND_DELTA_AGE,
        ComplicationType.LONG_TEXT,
        SugarliciousComplicationIds.GLUCOSE_TREND_DELTA_AGE_LONG,
    )

class GlucoseTrendAgeComplication : TherapyComplicationService(ProviderKind.GLUCOSE_TREND_AGE, ComplicationType.SHORT_TEXT)

class GlucoseTrendAgeLongTextComplication :
    TherapyComplicationService(
        ProviderKind.GLUCOSE_TREND_AGE,
        ComplicationType.LONG_TEXT,
        SugarliciousComplicationIds.GLUCOSE_TREND_AGE_LONG,
    )

class SensorAgeComplication : TherapyComplicationService(ProviderKind.SENSOR_AGE, ComplicationType.SHORT_TEXT)

class SensorAgeRangedValueComplication :
    TherapyComplicationService(
        ProviderKind.SENSOR_AGE,
        ComplicationType.RANGED_VALUE,
        SugarliciousComplicationIds.SENSOR_AGE_RANGED,
    )

class TirComplication : TherapyComplicationService(ProviderKind.TIR, ComplicationType.SHORT_TEXT)

class TirRangedValueComplication : TherapyComplicationService(ProviderKind.TIR, ComplicationType.RANGED_VALUE, SugarliciousComplicationIds.TIR_RANGED)

class TirGoalProgressComplication :
    TherapyComplicationService(
        ProviderKind.TIR,
        ComplicationType.GOAL_PROGRESS,
        SugarliciousComplicationIds.TIR_GOAL,
    )

class TirWeightedElementsComplication :
    TherapyComplicationService(
        ProviderKind.TIR,
        ComplicationType.WEIGHTED_ELEMENTS,
        SugarliciousComplicationIds.TIR_WEIGHTED,
    )

class GlucoseTrendComplication : TherapyComplicationService(ProviderKind.GLUCOSE_TREND, ComplicationType.SHORT_TEXT)

class GlucoseTrendLongTextComplication :
    TherapyComplicationService(
        ProviderKind.GLUCOSE_TREND,
        ComplicationType.LONG_TEXT,
        SugarliciousComplicationIds.GLUCOSE_TREND_LONG,
    )

class GlucoseTrendRangedValueComplication :
    TherapyComplicationService(
        ProviderKind.GLUCOSE_TREND,
        ComplicationType.RANGED_VALUE,
        SugarliciousComplicationIds.GLUCOSE_TREND_RANGED,
    )

class ApexGlucoseRangeComplication :
    TherapyComplicationService(
        ProviderKind.GLUCOSE_TREND,
        ComplicationType.RANGED_VALUE,
        SugarliciousComplicationIds.GLUCOSE_TREND_RANGED,
        exposeApexGlucoseRange = true,
    )

class GlucoseTrendTextComplication : TherapyComplicationService(ProviderKind.GLUCOSE_TREND, ComplicationType.SHORT_TEXT)

class GlucoseDeltaComplication : TherapyComplicationService(ProviderKind.GLUCOSE_DELTA)

class GlucoseTrendDeltaComplication : TherapyComplicationService(ProviderKind.GLUCOSE_TREND_DELTA)

class GlucoseAgeComplication : TherapyComplicationService(ProviderKind.GLUCOSE_AGE)

class GlucoseImageComplication : TherapyComplicationService(ProviderKind.GLUCOSE_IMAGE)

class GlucoseRangeComplication : TherapyComplicationService(ProviderKind.GLUCOSE_RANGE)

class GlucoseRangedComplication : TherapyComplicationService(ProviderKind.GLUCOSE_RANGED)

class GlucoseGraphComplication : TherapyComplicationService(ProviderKind.GRAPH, ComplicationType.SMALL_IMAGE)

class OrbitGlucoseGraphComplication :
    TherapyComplicationService(
        ProviderKind.GRAPH,
        ComplicationType.SMALL_IMAGE,
        SugarliciousComplicationIds.GRAPH_ORBIT,
        WatchfaceGraphProfile.ORBIT,
    )

/** Internal WFF graph envelopes; hidden from the user's complication picker. */
class NativeApexGraphComplication : TherapyComplicationService(ProviderKind.GRAPH, ComplicationType.LONG_TEXT)

class NativeSimpleUltraGraphComplication : TherapyComplicationService(ProviderKind.GRAPH, ComplicationType.LONG_TEXT, graphProfile = WatchfaceGraphProfile.SIMPLEULTRA)

class NativeAtlasGraphComplication : TherapyComplicationService(ProviderKind.GRAPH, ComplicationType.LONG_TEXT, graphProfile = WatchfaceGraphProfile.ATLAS)

class NativeAxisGraphComplication : TherapyComplicationService(ProviderKind.GRAPH, ComplicationType.LONG_TEXT, graphProfile = WatchfaceGraphProfile.AXIS)

class NativePulseGraphComplication : TherapyComplicationService(ProviderKind.GRAPH, ComplicationType.LONG_TEXT, graphProfile = WatchfaceGraphProfile.PULSE)

class TirPairTextComplication : TherapyComplicationService(ProviderKind.TIR, ComplicationType.LONG_TEXT)

class NativeOrbitGraphComplication :
    TherapyComplicationService(
        ProviderKind.GRAPH,
        ComplicationType.LONG_TEXT,
        SugarliciousComplicationIds.GRAPH_ORBIT,
        WatchfaceGraphProfile.ORBIT,
    )

class NativeOrbitLayeredGraphComplication :
    TherapyComplicationService(
        ProviderKind.GRAPH,
        ComplicationType.LONG_TEXT,
        SugarliciousComplicationIds.GRAPH_ORBIT,
        WatchfaceGraphProfile.ORBIT,
        packOrbitGraphInPrimaryImage = true,
    )

class NativeOrbitTargetGraphComplication :
    TherapyComplicationService(
        ProviderKind.GRAPH,
        ComplicationType.LONG_TEXT,
        SugarliciousComplicationIds.GRAPH_ORBIT,
        WatchfaceGraphProfile.ORBIT,
        packOrbitGraphInPrimaryImage = true,
        includeOrbitTargetLayer = true,
    )

class GlucoseGraphLargeComplication :
    TherapyComplicationService(
        ProviderKind.GRAPH_LARGE,
        ComplicationType.PHOTO_IMAGE,
        SugarliciousComplicationIds.GRAPH_LARGE,
    )

class IobComplication : TherapyComplicationService(ProviderKind.IOB, ComplicationType.SHORT_TEXT)

class IobRangedValueComplication :
    TherapyComplicationService(
        ProviderKind.IOB,
        ComplicationType.RANGED_VALUE,
        SugarliciousComplicationIds.IOB_RANGED,
    )

class BolusIobComplication : TherapyComplicationService(ProviderKind.BOLUS_IOB)

class BasalIobComplication : TherapyComplicationService(ProviderKind.BASAL_IOB)

class CobComplication : TherapyComplicationService(ProviderKind.COB, ComplicationType.SHORT_TEXT)

class CobRangedValueComplication :
    TherapyComplicationService(
        ProviderKind.COB,
        ComplicationType.RANGED_VALUE,
        SugarliciousComplicationIds.COB_RANGED,
    )

class IobCobComplication : TherapyComplicationService(ProviderKind.IOB_COB, ComplicationType.SHORT_TEXT)

class IobCobLongTextComplication :
    TherapyComplicationService(
        ProviderKind.IOB_COB,
        ComplicationType.LONG_TEXT,
        SugarliciousComplicationIds.IOB_COB_LONG,
    )

class IobCobBasalComplication : TherapyComplicationService(ProviderKind.IOB_COB_BASAL, ComplicationType.SHORT_TEXT)

class IobCobBasalLongTextComplication :
    TherapyComplicationService(
        ProviderKind.IOB_COB_BASAL,
        ComplicationType.LONG_TEXT,
        SugarliciousComplicationIds.IOB_COB_BASAL_LONG,
    )

class BasalComplication : TherapyComplicationService(ProviderKind.BASAL)

class TempBasalComplication : TherapyComplicationService(ProviderKind.TEMP_BASAL)

class TempTargetComplication : TherapyComplicationService(ProviderKind.TEMP_TARGET)

class LoopComplication : TherapyComplicationService(ProviderKind.LOOP, ComplicationType.SHORT_TEXT)

class LoopIconComplication :
    TherapyComplicationService(
        ProviderKind.LOOP,
        ComplicationType.MONOCHROMATIC_IMAGE,
        SugarliciousComplicationIds.LOOP_ICON,
    )

class LastLoopComplication : TherapyComplicationService(ProviderKind.LOOP_LAST)

class ProfileComplication : TherapyComplicationService(ProviderKind.PROFILE)

class ReservoirComplication : TherapyComplicationService(ProviderKind.RESERVOIR, ComplicationType.SHORT_TEXT)

class ReservoirRangedValueComplication :
    TherapyComplicationService(
        ProviderKind.RESERVOIR,
        ComplicationType.RANGED_VALUE,
        SugarliciousComplicationIds.RESERVOIR_RANGED,
    )

class PumpBatteryComplication : TherapyComplicationService(ProviderKind.PUMP_BATTERY)

class PhoneBatteryComplication : TherapyComplicationService(ProviderKind.PHONE_BATTERY)

class SourceComplication : TherapyComplicationService(ProviderKind.SOURCE)

class TherapyStatusComplication : TherapyComplicationService(ProviderKind.AAPS_STATUS)

class LongStatusComplication : TherapyComplicationService(ProviderKind.LONG_STATUS)

class DateComplication : TherapyComplicationService(ProviderKind.DATE, ComplicationType.SHORT_TEXT)

object AllProviders {
    val classes =
        listOf(
            GlucoseComplication::class.java,
            GlucoseLongTextComplication::class.java,
            GlucoseRangedValueComplication::class.java,
            GlucoseTrendComplication::class.java,
            GlucoseTrendLongTextComplication::class.java,
            GlucoseTrendRangedValueComplication::class.java,
            ApexGlucoseRangeComplication::class.java,
            GlucosePlusDeltaComplication::class.java,
            GlucosePlusDeltaLongTextComplication::class.java,
            GlucoseTrendAgeComplication::class.java,
            GlucoseTrendAgeLongTextComplication::class.java,
            GlucoseTrendDeltaComplication::class.java,
            GlucoseTrendDeltaAgeComplication::class.java,
            GlucoseTrendDeltaAgeLongTextComplication::class.java,
            GlucoseGraphComplication::class.java,
            OrbitGlucoseGraphComplication::class.java,
            NativeApexGraphComplication::class.java,
            NativeSimpleUltraGraphComplication::class.java,
            NativeAtlasGraphComplication::class.java,
            NativeAxisGraphComplication::class.java,
            NativePulseGraphComplication::class.java,
            TirPairTextComplication::class.java,
            NativeOrbitGraphComplication::class.java,
            NativeOrbitLayeredGraphComplication::class.java,
            NativeOrbitTargetGraphComplication::class.java,
            OrbitDailyTirComplication::class.java,
            GlucoseGraphLargeComplication::class.java,
            TrendOnlyComplication::class.java,
            DeltaOnlyComplication::class.java,
            GlucoseAgeComplication::class.java,
            GlucoseDeltaComplication::class.java,
            CgmDeltaRangedComplication::class.java,
            CgmValueAgeRangedComplication::class.java,
            SensorAgeComplication::class.java,
            SensorAgeRangedValueComplication::class.java,
            BasalComplication::class.java,
            IobComplication::class.java,
            IobRangedValueComplication::class.java,
            CobComplication::class.java,
            CobRangedValueComplication::class.java,
            IobCobComplication::class.java,
            IobCobLongTextComplication::class.java,
            IobCobBasalComplication::class.java,
            IobCobBasalLongTextComplication::class.java,
            LoopComplication::class.java,
            LoopIconComplication::class.java,
            ReservoirComplication::class.java,
            ReservoirRangedValueComplication::class.java,
            TirComplication::class.java,
            TirGoalProgressComplication::class.java,
            TirWeightedElementsComplication::class.java,
            TirRangedValueComplication::class.java,
            DateComplication::class.java,
            PumpBatteryComplication::class.java,
            PhoneBatteryComplication::class.java,
            TherapyStatusComplication::class.java,
        )
}
