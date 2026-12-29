package app.sugarlicious.mobile

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import androidx.core.content.edit
import app.sugarlicious.model.CgmQuality
import app.sugarlicious.model.CgmSourcePolicy
import app.sugarlicious.model.DataSourceId
import app.sugarlicious.model.DiagnosticSeverity
import app.sugarlicious.model.GlucoseState
import app.sugarlicious.protocol.SugarWearSnapshot
import app.sugarlicious.protocol.SugarWearStatus
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

private val importMutex = Mutex()

internal suspend fun acceptSugarWearSnapshot(context: Context, bytes: ByteArray) {
    importMutex.withLock {
        val configuration = MobileSourceConfigurationStore.read(context)
        if (MobileGlucoseSource.SUGARWEAR !in configuration.enabledGlucoseSources) return
        val now = System.currentTimeMillis()
        try {
            val snapshot = SugarWearSnapshot.decode(bytes)
            if (snapshot.subscription != configuration.sugarWearSubscription) return
            val input = snapshot.toInput(now)
            MobileCanonicalStateCoordinator.savePhoneInput(context, input, now)
            val stored = MobileSourceInputStore(context).read()[DataSourceId.SUGARWEAR] ?: return
            if (stored.receivedAtEpochMs != snapshot.observedAt || stored.sourceVersion != snapshot.subscription) return
            val latest = input.glucose
            val message =
                when (snapshot.status) {
                    SugarWearStatus.UNAVAILABLE -> "SugarWear auf der Uhr nicht verfügbar. Installation und Signatur prüfen."
                    SugarWearStatus.INACTIVE -> "Kein aktiver Sensor auf der Uhr."
                    SugarWearStatus.NO_READING -> "Warte auf einen gültigen Messwert."
                    SugarWearStatus.READY ->
                        "Letzter Messwert von der Uhr: " +
                            android.text.format.DateFormat
                                .getTimeFormat(context)
                                .format(requireNotNull(latest).measuredAtEpochMs)
                }
            val diagnostics = context.getSharedPreferences("source_diagnostics", Context.MODE_PRIVATE)
            diagnostics.edit { putString("sugarwear", message) }
        } catch (failure: CancellationException) {
            throw failure
        } catch (failure: Exception) {
            context.recordMobileDiagnostic("SYNC", "SUGARWEAR-IMPORT-401", "SugarWear snapshot rejected", DiagnosticSeverity.WARNING, mapOf("error" to failure.javaClass.simpleName))
        }
    }
}

internal object AndroidApsGlucoseBroadcast {
    const val ACTION = "app.sugarlicious.action.GLUCOSE_V1"
    const val PERMISSION = "app.sugarlicious.permission.GLUCOSE"
    private const val PACKAGE = "info.nightscout.androidaps"
    private val receiver = ComponentName(PACKAGE, "app.aaps.receivers.SugarliciousGlucoseReceiver")
    private val maxAge = CgmSourcePolicy().watchFreshAfterMs

    internal fun intent(glucose: GlucoseState, now: Long): Intent? {
        val received = glucose.receivedAtEpochMs ?: return null
        if (glucose.source != DataSourceId.SUGARWEAR ||
            glucose.quality != CgmQuality.VALID ||
            glucose.measuredAtEpochMs !in (now - maxAge)..now ||
            received !in glucose.measuredAtEpochMs..now ||
            glucose.valueMgDl !in 20.0..1000.0 ||
            glucose.sensorId.isNullOrBlank() ||
            glucose.sessionId.isNullOrBlank()
        ) {
            return null
        }
        return Intent(ACTION).setComponent(receiver).apply {
            putExtra("source", glucose.source.name)
            putExtra("glucoseMgDl", glucose.valueMgDl)
            putExtra("measuredAtEpochMs", glucose.measuredAtEpochMs)
            putExtra("receivedAtEpochMs", received)
            putExtra("sensorId", glucose.sensorId)
            putExtra("sessionId", glucose.sessionId)
            glucose.sequenceNumber?.let { putExtra("sequenceNumber", it) }
            putExtra("trend", glucose.trend.name)
            glucose.deltaMgDl?.takeIf { it.isFinite() }?.let { putExtra("deltaMgDl", it) }
        }
    }

    private val sendMutex = Mutex()

    @Suppress("DEPRECATION")
    suspend fun send(context: Context, state: app.sugarlicious.model.TherapyDisplayState) =
        sendMutex.withLock {
            val glucose = state.glucose ?: return@withLock
            val configuration = MobileSourceConfigurationStore.read(context)
            if (!configuration.sendSugarWearToAndroidAps ||
                MobileGlucoseSource.SUGARWEAR !in configuration.enabledGlucoseSources ||
                configuration.sugarWearSubscription == null ||
                state.sourceVersion != configuration.sugarWearSubscription
            ) {
                return@withLock
            }
            val intent = intent(glucose, System.currentTimeMillis()) ?: return@withLock
            val preferences = context.getSharedPreferences("sugarwear_export", Context.MODE_PRIVATE)
            if (glucose.measuredAtEpochMs <= preferences.getLong("last", 0L)) return@withLock
            val packages = context.packageManager
            try {
                val current =
                    app.sugarlicious.storage
                        .CanonicalStateStore(context)
                        .reconcile() ?: return@withLock
                if (current.canonicalRevision != state.canonicalRevision || current.glucose != glucose) return@withLock
                val target = packages.getReceiverInfo(receiver, 0)
                if (!target.enabled ||
                    !target.exported ||
                    target.permission != PERMISSION ||
                    packages.checkSignatures(context.packageName, PACKAGE) != PackageManager.SIGNATURE_MATCH ||
                    packages.checkPermission(PERMISSION, PACKAGE) != PackageManager.PERMISSION_GRANTED
                ) {
                    return@withLock
                }
                context.sendBroadcast(intent, PERMISSION)
                preferences.edit(commit = true) { putLong("last", glucose.measuredAtEpochMs) }
            } catch (failure: PackageManager.NameNotFoundException) {
                context.recordMobileDiagnostic("SYNC", "SUGARWEAR-AAPS-404", "AndroidAPS receiver unavailable", DiagnosticSeverity.WARNING, mapOf("error" to failure.javaClass.simpleName))
            } catch (failure: SecurityException) {
                context.recordMobileDiagnostic("SYNC", "SUGARWEAR-AAPS-403", "AndroidAPS permission denied", DiagnosticSeverity.WARNING, mapOf("error" to failure.javaClass.simpleName))
            } catch (failure: CancellationException) {
                throw failure
            } catch (failure: Exception) {
                context.recordMobileDiagnostic("SYNC", "SUGARWEAR-AAPS-503", "AndroidAPS export failed", DiagnosticSeverity.WARNING, mapOf("error" to failure.javaClass.simpleName))
            }
        }
}
