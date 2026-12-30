package app.sugarlicious.model

import kotlinx.serialization.Serializable

/** Source values not represented by the common display fields. Times and durations are milliseconds. */
@Serializable
data class SugarApsStatus(
    val timestamp: Long,
    val targetLowMgdl: Double? = null,
    val targetHighMgdl: Double? = null,
    val isfMgdl: Double? = null,
    val ic: Double? = null,
    val tempTargetLow: Double? = null,
    val tempTargetHigh: Double? = null,
    val tempTargetReason: String? = null,
    val loopEnabled: Boolean? = null,
    val lastSmbEnact: Long? = null,
    val lastTbrEnact: Long? = null,
    val constrained: String? = null,
    val algorithm: String? = null,
    val reason: String? = null,
    val carbsRequired: Int? = null,
    val carbsRequiredWithinMinutes: Int? = null,
    val requestedSmbUnits: Double? = null,
    val longAvgDeltaMgdl: Double? = null,
    val basalTimestamp: Long? = null,
    val pumpTimestamp: Long? = null,
    val progressPercent: Int? = null,
    val progressStatus: String? = null,
    val history: SugarApsHistory? = null,
)

@Serializable
data class SugarApsHistory(
    val start: Long,
    val carbs: List<SugarApsCarbs>,
    val boluses: List<SugarApsBolus>,
    val extendedBoluses: List<SugarApsExtendedBolus>,
    val targets: List<SugarApsTarget>,
    val basals: List<SugarApsBasal>,
    val events: List<SugarApsEvent>,
    val glucose: List<SugarApsGlucose>,
)

@Serializable data class SugarApsCarbs(
    val time: Long,
    val grams: Double,
    val durationMs: Long,
)

@Serializable data class SugarApsBolus(
    val time: Long,
    val units: Double,
    val type: String,
)

@Serializable data class SugarApsExtendedBolus(
    val time: Long,
    val units: Double,
    val durationMs: Long,
)

@Serializable data class SugarApsTarget(
    val time: Long,
    val durationMs: Long,
    val low: Double,
    val high: Double,
    val reason: String,
)

@Serializable data class SugarApsBasal(
    val time: Long,
    val durationMs: Long,
    val rate: Double,
    val absolute: Boolean,
    val type: String,
)

@Serializable data class SugarApsEvent(
    val time: Long,
    val type: String,
    val durationMs: Long,
)

@Serializable data class SugarApsGlucose(
    val time: Long,
    val mgdl: Double,
    val trend: String,
)
