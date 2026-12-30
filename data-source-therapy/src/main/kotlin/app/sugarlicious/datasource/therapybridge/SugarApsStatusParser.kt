package app.sugarlicious.datasource.therapybridge

import app.sugarlicious.model.*
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json

internal object SugarApsStatusParser {
    private val json = Json { ignoreUnknownKeys = true }
    private const val MAX_HISTORY_CHARS = 200_000
    private const val DAY_MS = 86_400_000L

    fun parse(values: Map<String, Any?>, received: Long): SugarApsStatus? {
        fun number(key: String) = (values[key] as? Number)?.toDouble()?.takeIf { it.isFinite() }

        fun time(key: String) = number(key)?.toLong()?.takeIf { it in 1..received + FreshnessPolicy.FUTURE_TOLERANCE_MS }

        fun text(key: String) = (values[key] as? String)?.takeIf { it.isNotBlank() }
        if (number("sugarliciousVersion") != 1.0) return null
        val timestamp = time("statusTimestamp") ?: return null
        return SugarApsStatus(
            timestamp = timestamp,
            targetLowMgdl = number("targetLowMgdl"),
            targetHighMgdl = number("targetHighMgdl"),
            isfMgdl = number("isfMgdl"),
            ic = number("ic"),
            tempTargetLow = number("tempTargetLow"),
            tempTargetHigh = number("tempTargetHigh"),
            tempTargetReason = text("tempTargetReason"),
            loopEnabled = values["loopEnabled"] as? Boolean,
            lastSmbEnact = time("lastSMBEnact"),
            lastTbrEnact = time("lastTBREnact"),
            constrained = text("constrained"),
            algorithm = text("algorithm"),
            reason = text("reason"),
            carbsRequired = number("carbsReq")?.toInt(),
            carbsRequiredWithinMinutes = number("carbsReqWithin")?.toInt(),
            requestedSmbUnits = number("smb"),
            longAvgDeltaMgdl = number("longAvgDeltaMgdl"),
            basalTimestamp = time("basalTimeStamp"),
            pumpTimestamp = time("pumpTimeStamp"),
            progressPercent = number("progressPercent")?.toInt()?.takeIf { it in 0..100 },
            progressStatus = text("progressStatus"),
            history = time("historyStart")?.let { history(values, it, timestamp) },
        )
    }

    private fun history(values: Map<String, Any?>, start: Long, now: Long): SugarApsHistory? {
        if (start !in (now - DAY_MS)..now) return null
        val history =
            try {
                SugarApsHistory(
                    start = start,
                    carbs = rows(values, "carbsHistory", 256),
                    boluses = rows(values, "bolusHistory", 512),
                    extendedBoluses = rows(values, "extendedBolusHistory", 128),
                    targets = rows(values, "targetHistory", 128),
                    basals = rows(values, "basalHistory", 512),
                    events = rows(values, "eventHistory", 128),
                    glucose = rows(values, "glucoseHistory", 1440),
                )
            } catch (_: SerializationException) {
                return null
            }
        return history.copy(
            carbs = history.carbs.filter { it.time > 0 && it.durationMs >= 0 && it.time + it.durationMs >= start },
            boluses = history.boluses.filter { it.time in start..now && it.units >= 0 },
            extendedBoluses = history.extendedBoluses.filter { it.time in start..now && it.durationMs >= 0 && it.units >= 0 },
            targets = history.targets.filter { it.time in start..now && it.durationMs >= 0 && it.low > 0 && it.high >= it.low },
            basals = history.basals.filter { it.time in start..now && it.durationMs >= 0 && it.rate >= 0 },
            events = history.events.filter { it.time in start..now && it.durationMs >= 0 },
            glucose = history.glucose.filter { it.time in start..now && it.mgdl in 20.0..1000.0 }.sortedBy { it.time },
        )
    }

    private inline fun <reified T> rows(values: Map<String, Any?>, key: String, limit: Int): List<T> {
        val payload = values[key] as? String ?: throw SerializationException("Missing $key")
        if (payload.length > MAX_HISTORY_CHARS) throw SerializationException("Oversized $key")
        return json.decodeFromString<List<T>>(payload).take(limit)
    }
}
