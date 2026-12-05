package app.sugarlicious.complications

import app.sugarlicious.model.CgmQuality
import app.sugarlicious.model.Trend

internal data class DirectReading(
    val sensorId: String,
    val sessionId: String,
    val sequenceNumber: Long?,
    val value: Double,
    val measuredAt: Long,
    val receivedAt: Long,
    val delta: Double?,
    val trend: Trend,
    val quality: CgmQuality,
    val trendRateMgDlPerMinute: Double? = null,
)

internal data class DirectStatus(
    val sensorState: String,
    val sessionState: String,
    val collectorEnabled: Boolean = true,
    val sensorId: String? = null,
    val sessionId: String? = null,
)

internal data class DirectSnapshot(
    val readings: List<DirectReading>,
    val status: DirectStatus?,
)

internal enum class ProviderFailureKind { UNAVAILABLE, DENIED, MALFORMED }

internal sealed interface DirectProviderOutcome {
    data class Success(
        val snapshot: DirectSnapshot,
    ) : DirectProviderOutcome

    data object Empty : DirectProviderOutcome

    data class Failure(
        val kind: ProviderFailureKind,
    ) : DirectProviderOutcome
}

internal fun interface DirectCgmProvider {
    fun read(): DirectProviderOutcome
}
