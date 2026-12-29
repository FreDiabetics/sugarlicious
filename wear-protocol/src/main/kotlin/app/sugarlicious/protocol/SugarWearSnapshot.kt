package app.sugarlicious.protocol

import app.sugarlicious.model.DataSourceId
import app.sugarlicious.model.GlucoseSample
import app.sugarlicious.model.GlucoseState
import app.sugarlicious.model.GlucoseUnit
import app.sugarlicious.model.TherapyDisplayState
import app.sugarlicious.model.Trend
import app.sugarlicious.model.ValueProvenance
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

@Serializable
data class SugarWearSample(
    val measuredAt: Long,
    val receivedAt: Long,
    val mgDl: Double,
    val sequence: Long? = null,
) {
    fun isValid(now: Long): Boolean =
        measuredAt in (now - SugarWearSnapshot.HISTORY_MS)..now &&
            receivedAt in measuredAt..now &&
            mgDl in 20.0..1000.0 &&
            (sequence == null || sequence >= 0)
}

@Serializable
enum class SugarWearStatus { READY, UNAVAILABLE, INACTIVE, NO_READING }

@Serializable
data class SugarWearSnapshot(
    val subscription: String,
    val observedAt: Long,
    val status: SugarWearStatus,
    val sensor: String? = null,
    val session: String? = null,
    val latest: SugarWearSample? = null,
    val trend: Trend = Trend.UNKNOWN,
    val history: List<SugarWearSample> = emptyList(),
) {
    fun encode(): ByteArray = Json.encodeToString(this).encodeToByteArray()

    fun toInput(now: Long): TherapyDisplayState {
        require(observedAt in (now - HISTORY_MS)..now)
        val current = latest
        if (status != SugarWearStatus.READY) {
            require(current == null && history.isEmpty())
            return TherapyDisplayState(
                source = DataSourceId.SUGARWEAR,
                sourceVersion = subscription,
                receivedAtEpochMs = observedAt,
            )
        }
        require(!sensor.isNullOrBlank() && !session.isNullOrBlank())
        require(current != null && current.isValid(observedAt))
        require(history.size <= MAX_HISTORY && history.all { it.isValid(observedAt) })
        require(history.none { it.measuredAt == current.measuredAt && it != current })
        return TherapyDisplayState(
            source = DataSourceId.SUGARWEAR,
            sourceVersion = subscription,
            receivedAtEpochMs = observedAt,
            glucose =
                GlucoseState(
                    valueMgDl = current.mgDl,
                    displayUnit = GlucoseUnit.MG_DL,
                    trend = trend,
                    measuredAtEpochMs = current.measuredAt,
                    source = DataSourceId.SUGARWEAR,
                    sensorId = sensor,
                    sessionId = session,
                    sequenceNumber = current.sequence,
                    receivedAtEpochMs = current.receivedAt,
                    trendOrigin = if (trend == Trend.UNKNOWN) ValueProvenance.UNAVAILABLE else ValueProvenance.SOURCE,
                ),
            glucoseHistory =
                history.map { sample ->
                    GlucoseSample(
                        valueMgDl = sample.mgDl,
                        measuredAtEpochMs = sample.measuredAt,
                        source = DataSourceId.SUGARWEAR,
                        sensorId = sensor,
                        sessionId = session,
                        sequenceNumber = sample.sequence,
                        receivedAtEpochMs = sample.receivedAt,
                    )
                },
        )
    }

    companion object {
        const val PATH = "/aaps-display/v1/sugarwear"
        const val HISTORY_MS = 24 * 60 * 60_000L
        const val MAX_HISTORY = 300

        fun decode(bytes: ByteArray): SugarWearSnapshot {
            require(bytes.size <= WearProtocol.MAX_STATE_PAYLOAD_BYTES)
            return Json.decodeFromString(bytes.decodeToString(throwOnInvalidSequence = true))
        }
    }
}
