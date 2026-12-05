package app.sugarlicious.complications

import android.content.Context
import android.graphics.drawable.Icon
import androidx.wear.watchface.complications.data.ComplicationData
import androidx.wear.watchface.complications.data.ComplicationType
import androidx.wear.watchface.complications.data.MonochromaticImage
import androidx.wear.watchface.complications.data.NoDataComplicationData
import androidx.wear.watchface.complications.data.PlainComplicationText
import androidx.wear.watchface.complications.data.RangedValueComplicationData
import androidx.wear.watchface.complications.datasource.ComplicationDataTimeline
import androidx.wear.watchface.complications.datasource.ComplicationRequest
import androidx.wear.watchface.complications.datasource.SuspendingTimelineComplicationDataSourceService
import androidx.wear.watchface.complications.datasource.TimeInterval
import androidx.wear.watchface.complications.datasource.TimelineEntry
import app.sugarlicious.model.CgmQuality
import app.sugarlicious.model.Freshness
import app.sugarlicious.model.TherapyDisplayFormatter
import app.sugarlicious.model.TherapyDisplayState
import app.sugarlicious.storage.TherapyStateStore
import kotlinx.coroutines.flow.first
import java.time.Instant
import kotlin.math.roundToInt

private const val DELTA_LIMIT = 10f
private const val MINUTE_MS = 60_000L
private const val AGE_TICK_MS = MINUTE_MS / 2
private const val AGE_PROGRESS_INTERVAL_MS = 5 * MINUTE_MS
private const val AGE_LIMIT_MINUTES = AGE_PROGRESS_INTERVAL_MS / MINUTE_MS.toFloat()

class CgmDeltaRangedComplication : TrackedComplicationService() {
    override fun getPreviewData(type: ComplicationType): ComplicationData = cgmDeltaProgress(this, 5.0)

    override suspend fun onComplicationRequest(request: ComplicationRequest): ComplicationData {
        ActiveProviderUpdates.activate(this, javaClass, request.complicationInstanceId)
        val now = System.currentTimeMillis()
        val state = DirectSensorReadingResolver.resolvePhone(this, TherapyStateStore(this).state.first(), now)
        return cgmDeltaForState(this, state, now)
    }
}

class CgmValueAgeRangedComplication : SuspendingTimelineComplicationDataSourceService() {
    override fun getPreviewData(type: ComplicationType): ComplicationData = cgmAgeProgress(this, 2 * MINUTE_MS)

    override fun onComplicationActivated(complicationInstanceId: Int, type: ComplicationType) {
        super.onComplicationActivated(complicationInstanceId, type)
        ActiveProviderUpdates.activate(this, javaClass, complicationInstanceId)
    }

    override fun onComplicationDeactivated(complicationInstanceId: Int) {
        ActiveProviderUpdates.deactivate(this, javaClass, complicationInstanceId)
        super.onComplicationDeactivated(complicationInstanceId)
    }

    override suspend fun onComplicationRequest(request: ComplicationRequest): ComplicationDataTimeline {
        ActiveProviderUpdates.activate(this, javaClass, request.complicationInstanceId)
        val now = System.currentTimeMillis()
        val reading = DirectSensorReadingResolver.resolvePhone(this, TherapyStateStore(this).state.first(), now)?.glucose
        val measuredAt = reading?.takeIf { it.quality == CgmQuality.VALID }?.measuredAtEpochMs
        return cgmAgeTimeline(this, measuredAt, now)
    }
}

internal fun cgmAgeTimeline(context: Context, measuredAtMs: Long?, nowMs: Long): ComplicationDataTimeline {
    if (measuredAtMs == null || measuredAtMs !in 1..nowMs) {
        return ComplicationDataTimeline(NoDataComplicationData(), emptyList())
    }
    val interval = AGE_PROGRESS_INTERVAL_MS
    val age = nowMs - measuredAtMs
    val current = cgmAgeProgress(context, age)
    if (age >= interval) return ComplicationDataTimeline(current, emptyList())

    // Wear OS selects the appropriate half-minute entry when the face is drawn.
    val measuredAt = Instant.ofEpochMilli(measuredAtMs)
    val entries =
        (0L until interval step AGE_TICK_MS).map { offset ->
            TimelineEntry(
                TimeInterval(measuredAt.plusMillis(offset), measuredAt.plusMillis(offset + AGE_TICK_MS)),
                cgmAgeProgress(context, offset),
            )
        }
    val completed =
        TimelineEntry(
            TimeInterval(measuredAt.plusMillis(interval), Instant.ofEpochMilli(Long.MAX_VALUE)),
            cgmAgeProgress(context, interval, minimumAge = true),
        )
    return ComplicationDataTimeline(current, entries + completed)
}

internal fun cgmDeltaForState(context: Context, state: TherapyDisplayState?, nowMs: Long): ComplicationData {
    val reading = state?.glucose
    if (reading == null || reading.measuredAtEpochMs !in 1..nowMs || !TherapyDisplayFormatter.isGlucoseDisplayable(state, nowMs)) {
        return cgmDeltaProgress(context, null)
    }
    return cgmDeltaProgress(context, reading.deltaMgDl, TherapyDisplayFormatter.freshness(state, nowMs))
}

internal fun cgmDeltaProgress(
    context: Context,
    deltaMgDl: Double?,
    freshness: Freshness = Freshness.CURRENT,
): ComplicationData {
    val rounded = deltaMgDl?.takeIf(Double::isFinite)?.roundToInt()
    val signed = rounded?.let { if (it > 0) "+$it" else it.toString() }
    val text =
        when {
            signed == null -> "—"
            freshness == Freshness.CURRENT -> signed
            else -> "$signed*"
        }
    val status = TherapyDisplayFormatter.freshnessLabel(freshness)
    val description = if (signed == null) "Glukose-Delta nicht verfügbar" else "Glukose-Delta $signed mg/dL – $status"
    return RangedValueComplicationData
        .Builder(
            rounded?.toFloat()?.coerceIn(-DELTA_LIMIT, DELTA_LIMIT) ?: 0f,
            -DELTA_LIMIT,
            DELTA_LIMIT,
            PlainComplicationText.Builder(description).build(),
        ).setText(PlainComplicationText.Builder(text).build())
        .setTitle(PlainComplicationText.Builder("Delta").build())
        .setMonochromaticImage(metadataIcon(context, R.drawable.ic_delta))
        .build()
}

internal fun cgmAgeProgress(context: Context, ageMs: Long?, minimumAge: Boolean = false): ComplicationData {
    if (ageMs == null || ageMs < 0L) return NoDataComplicationData()
    val minutes = ageMs / MINUTE_MS
    val description = if (minimumAge) "Glukosewert vor mindestens $minutes Minuten" else "Glukosewert vor $minutes Minuten"
    val text = if (minimumAge) "${minutes}m+" else "${minutes}m"
    return RangedValueComplicationData
        .Builder(
            (ageMs / MINUTE_MS.toFloat()).coerceAtMost(AGE_LIMIT_MINUTES),
            0f,
            AGE_LIMIT_MINUTES,
            PlainComplicationText.Builder(description).build(),
        ).setText(PlainComplicationText.Builder(text).build())
        .setTitle(PlainComplicationText.Builder("Alter").build())
        .setMonochromaticImage(metadataIcon(context, R.drawable.ic_clock))
        .build()
}

private fun metadataIcon(context: Context, drawable: Int): MonochromaticImage {
    val icon = Icon.createWithResource(context, drawable)
    return MonochromaticImage.Builder(icon).setAmbientImage(icon).build()
}
