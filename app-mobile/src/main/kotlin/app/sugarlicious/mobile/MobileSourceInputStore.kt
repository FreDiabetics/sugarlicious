package app.sugarlicious.mobile

import android.content.Context
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import app.sugarlicious.model.DataSourceId
import app.sugarlicious.model.TherapyDisplayState
import kotlinx.coroutines.flow.first
import kotlinx.serialization.json.Json

private val Context.mobileSourceInputs by preferencesDataStore("mobile_source_inputs")

/** Raw source snapshots are distinct from the single canonical display state. */
internal class MobileSourceInputStore(
    context: Context,
) {
    private val app = context.applicationContext
    private val json =
        Json {
            ignoreUnknownKeys = true
            explicitNulls = false
        }

    private fun stateKey(source: DataSourceId) = stringPreferencesKey("state.${source.name}")

    private fun retiredKey(source: DataSourceId) = stringPreferencesKey("retired.${source.name}")

    private fun decode(values: Preferences): Map<DataSourceId, TherapyDisplayState> =
        buildMap {
            MOBILE_INPUT_SOURCES.forEach { source ->
                values[stateKey(source)]?.let { raw ->
                    runCatching { json.decodeFromString<TherapyDisplayState>(raw) }
                        .getOrNull()
                        ?.takeIf { it.source == source }
                        ?.let { put(source, it) }
                }
            }
        }

    suspend fun read(): Map<DataSourceId, TherapyDisplayState> = decode(app.mobileSourceInputs.data.first())

    suspend fun merge(incoming: TherapyDisplayState, now: Long): Map<DataSourceId, TherapyDisplayState> {
        require(incoming.source in MOBILE_INPUT_SOURCES)
        val updated =
            app.mobileSourceInputs.edit { values ->
                val source = incoming.source
                if (source in setOf(DataSourceId.DEXCOM_SHARE, DataSourceId.NIGHTSCOUT)) {
                    val activeIdentity = values[stringPreferencesKey("identity.${source.name}")]
                    if (activeIdentity != null && incoming.sourceVersion != activeIdentity) return@edit
                }
                val previous = decode(values)[source]
                if (source == DataSourceId.SUGARWEAR) {
                    val configuration = MobileSourceConfigurationStore.read(app)
                    if (MobileGlucoseSource.SUGARWEAR !in configuration.enabledGlucoseSources ||
                        configuration.sugarWearSubscription == null ||
                        incoming.sourceVersion != configuration.sugarWearSubscription
                    ) {
                        return@edit
                    }
                    if (previous != null && previous.sourceVersion == incoming.sourceVersion && incoming.receivedAtEpochMs <= previous.receivedAtEpochMs) return@edit
                    val live = incoming.glucose
                    val old = previous?.glucose
                    val lastMeasured = longPreferencesKey("latest.${source.name}")
                    if (live != null && live.measuredAtEpochMs < (values[lastMeasured] ?: 0L)) return@edit
                    if (live != null && live.measuredAtEpochMs == values[lastMeasured] && old == null) return@edit
                    if (live == null) {
                        values[stateKey(source)] = json.encodeToString(incoming.copy(glucoseHistory = previous?.glucoseHistory.orEmpty()))
                        return@edit
                    }
                    if (old != null &&
                        live.measuredAtEpochMs <= old.measuredAtEpochMs &&
                        (
                            live.measuredAtEpochMs != old.measuredAtEpochMs ||
                                live.valueMgDl != old.valueMgDl ||
                                live.sensorId != old.sensorId ||
                                live.sessionId != old.sessionId ||
                                live.sequenceNumber != old.sequenceNumber
                        )
                    ) {
                        return@edit
                    }
                }
                val retired = values[retiredKey(source)]?.let { runCatching { json.decodeFromString<List<String>>(it) }.getOrNull() }.orEmpty()
                val session = incoming.glucose?.sessionId
                if (session != null && session in retired) return@edit
                val oldSession =
                    previous?.glucose?.sessionId
                        ?: values[stringPreferencesKey("latest.session.${source.name}")]
                val changesSession = session != null && oldSession != null && session != oldSession
                if (changesSession &&
                    previous?.glucose != null &&
                    incoming.glucose!!.measuredAtEpochMs < requireNotNull(previous.glucose).measuredAtEpochMs
                ) {
                    return@edit
                }
                if (changesSession) values[retiredKey(source)] = json.encodeToString((retired + oldSession).distinct().takeLast(64))
                val merged = mergeMobileSourceInput(previous, incoming, now)
                if (source == DataSourceId.SUGARWEAR && incoming.glucose != null) {
                    values[longPreferencesKey("latest.${source.name}")] = requireNotNull(incoming.glucose).measuredAtEpochMs
                    if (session != null) values[stringPreferencesKey("latest.session.${source.name}")] = session
                }
                values[stateKey(source)] = json.encodeToString(merged)
            }
        return decode(updated)
    }

    /** Account-scoped archives preserve history without mixing two Share accounts. */
    suspend fun activateShareIdentity(identity: String): Boolean = activateRemoteIdentity(DataSourceId.DEXCOM_SHARE, identity)

    suspend fun completeShareIdentity(identity: String) = completeRemoteIdentity(DataSourceId.DEXCOM_SHARE, identity)

    suspend fun activateRemoteIdentity(source: DataSourceId, identity: String): Boolean {
        require(source in setOf(DataSourceId.DEXCOM_SHARE, DataSourceId.NIGHTSCOUT))
        val archivePrefix = if (source == DataSourceId.DEXCOM_SHARE) "share" else source.name.lowercase()
        var changed = false
        app.mobileSourceInputs.edit { values ->
            val identityKey = stringPreferencesKey("identity.${source.name}")
            val old = values[identityKey]
            val pendingKey = stringPreferencesKey("pending.${source.name}")
            if (old == identity) {
                changed = values[pendingKey] == identity
                return@edit
            }
            val archiveIdentity = old ?: "legacy-unscoped"
            values[stateKey(source)]?.let { values[stringPreferencesKey("archive.$archivePrefix.$archiveIdentity")] = it }
            values[retiredKey(source)]?.let { values[stringPreferencesKey("archive.retired.$archivePrefix.$archiveIdentity")] = it }
            val restored = values[stringPreferencesKey("archive.$archivePrefix.$identity")]
            if (restored == null) values.remove(stateKey(source)) else values[stateKey(source)] = restored
            val retired = values[stringPreferencesKey("archive.retired.$archivePrefix.$identity")]
            if (retired == null) values.remove(retiredKey(source)) else values[retiredKey(source)] = retired
            changed = true
            values[pendingKey] = identity
            values[identityKey] = identity
        }
        return changed
    }

    suspend fun completeRemoteIdentity(source: DataSourceId, identity: String) {
        app.mobileSourceInputs.edit { values ->
            val pendingKey = stringPreferencesKey("pending.${source.name}")
            if (values[pendingKey] == identity) values.remove(pendingKey)
        }
    }

    suspend fun clear(source: DataSourceId) {
        require(source in MOBILE_INPUT_SOURCES)
        app.mobileSourceInputs.edit { values ->
            values.remove(stateKey(source))
            values.remove(retiredKey(source))
            values.remove(longPreferencesKey("latest.${source.name}"))
            values.remove(stringPreferencesKey("latest.session.${source.name}"))
        }
    }
}
