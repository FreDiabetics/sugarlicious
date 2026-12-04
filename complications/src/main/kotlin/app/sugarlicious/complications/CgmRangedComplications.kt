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
import app.sugarlicious.model.FreshnessPolicy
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
        val reading = DirectSensorReadingResolver.resolvePhone(this, TherapyStateStore(this).state.first(), now)?.glucose
        val delta = reading?.takeIf { it.quality == CgmQuality.VALID && now - it.measuredAtEpochMs in 0..FreshnessPolicy.CURRENT_MAX_MS }?.deltaMgDl
        return cgmDeltaProgress(this, delta)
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

internal fun cgmDeltaProgress(context: Context, deltaMgDl: Double?): ComplicationData {
    if (deltaMgDl == null || !deltaMgDl.isFinite()) return NoDataComplicationData()
    val rounded = deltaMgDl.roundToInt()
    val signed = if (rounded > 0) "+$rounded" else rounded.toString()
    return RangedValueComplicationData
        .Builder(
            deltaMgDl.coerceIn(-DELTA_LIMIT.toDouble(), DELTA_LIMIT.toDouble()).toFloat(),
            -DELTA_LIMIT,
            DELTA_LIMIT,
            PlainComplicationText.Builder("Glukose-Delta $signed mg/dL").build(),
        ).setText(PlainComplicationText.Builder(signed).build())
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
