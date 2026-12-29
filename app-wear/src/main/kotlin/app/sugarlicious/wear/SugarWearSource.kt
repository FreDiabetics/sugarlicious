package app.sugarlicious.wear

import android.content.Context
import android.content.pm.PackageManager
import android.database.ContentObserver
import android.database.Cursor
import androidx.core.content.edit
import androidx.core.net.toUri
import app.sugarlicious.model.DiagnosticSeverity
import app.sugarlicious.model.Trend
import app.sugarlicious.protocol.SugarWearSample
import app.sugarlicious.protocol.SugarWearSnapshot
import app.sugarlicious.protocol.SugarWearStatus
import com.google.android.gms.wearable.PutDataRequest
import com.google.android.gms.wearable.Wearable
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.launch
import kotlinx.coroutines.tasks.await

/** Read-only adapter for the existing signature-protected SugarWear provider. */
internal class SugarWearSource(
    private val context: Context,
    scope: CoroutineScope,
) {
    private val preferences = context.getSharedPreferences("sugarwear_source", Context.MODE_PRIVATE)
    private val changes = Channel<Unit>(Channel.CONFLATED)
    private val observer =
        object : ContentObserver(null) {
            override fun onChange(selfChange: Boolean) = refresh()
        }

    @Volatile private var closed = false
    private var observing = false

    @Volatile private var previous: SugarWearSnapshot? = null

    init {
        scope.launch {
            for (event in changes) publishSnapshot()
        }
        if (preferences.contains(SUBSCRIPTION) || preferences.getBoolean(PUBLISHED, false)) refresh()
    }

    private suspend fun publishSnapshot() {
        val subscription = preferences.getString(SUBSCRIPTION, null)
        if (subscription == null) {
            if (previous == null && !preferences.getBoolean(PUBLISHED, false)) return
            stopObserving()
            previous = null
            try {
                val node = Wearable.getNodeClient(context).localNode.await()
                Wearable.getDataClient(context).deleteDataItems("wear://${node.id}${SugarWearSnapshot.PATH}".toUri()).await()
                preferences.edit { remove(PUBLISHED) }
            } catch (failure: CancellationException) {
                throw failure
            } catch (failure: Exception) {
                context.recordWatchDiagnostic("SYNC", "SUGARWEAR-DELETE-503", "SugarWear cleanup pending", DiagnosticSeverity.WARNING, mapOf("error" to failure.javaClass.simpleName))
            }
            return
        }
        val next = read(subscription)
        if (preferences.getString(SUBSCRIPTION, null) != subscription) return
        val last = previous
        if (last != null && next.copy(observedAt = last.observedAt) == last) return
        try {
            val request = PutDataRequest.create(SugarWearSnapshot.PATH).setData(next.encode()).setUrgent()
            Wearable.getDataClient(context).putDataItem(request).await()
            previous = next
            if (!preferences.getBoolean(PUBLISHED, false)) preferences.edit { putBoolean(PUBLISHED, true) }
        } catch (failure: CancellationException) {
            throw failure
        } catch (failure: Exception) {
            context.recordWatchDiagnostic("SYNC", "SUGARWEAR-503", "SugarWear transfer failed", DiagnosticSeverity.WARNING, mapOf("error" to failure.javaClass.simpleName))
        }
    }

    fun configure(subscription: String?, sentAt: Long) {
        if (sentAt < preferences.getLong(CONFIG_TIME, 0L)) return
        val changed = subscription != preferences.getString(SUBSCRIPTION, null)
        preferences.edit {
            putString(SUBSCRIPTION, subscription)
            putLong(CONFIG_TIME, sentAt)
        }
        if (!changed && previous?.status == SugarWearStatus.READY) return
        refresh()
    }

    fun refresh() {
        changes.trySend(Unit)
    }

    fun close() {
        closed = true
        changes.close()
        stopObserving()
    }

    @Synchronized private fun stopObserving() {
        if (observing) context.contentResolver.unregisterContentObserver(observer)
        observing = false
    }

    private suspend fun read(subscription: String): SugarWearSnapshot {
        val now = System.currentTimeMillis()
        val unavailable = SugarWearSnapshot(subscription, now, SugarWearStatus.UNAVAILABLE)
        return try {
            val packages = context.packageManager
            val provider = packages.resolveContentProvider(AUTHORITY, 0)
            if (provider?.packageName != PACKAGE ||
                provider.readPermission != PERMISSION ||
                packages.checkSignatures(context.packageName, PACKAGE) != PackageManager.SIGNATURE_MATCH ||
                context.checkSelfPermission(PERMISSION) != PackageManager.PERMISSION_GRANTED
            ) {
                stopObserving()
                return unavailable
            }
            synchronized(this) {
                if (closed) return unavailable
                if (!observing) {
                    context.contentResolver.registerContentObserver(ROOT, true, observer)
                    observing = true
                }
            }
            val identity = activeIdentity() ?: return unavailable.copy(status = SugarWearStatus.INACTIVE)
            val snapshot = readActive(subscription, identity, now)
            if (identity == activeIdentity()) snapshot else unavailable.copy(status = SugarWearStatus.INACTIVE)
        } catch (failure: RuntimeException) {
            context.recordWatchDiagnostic("SOURCE", "SUGARWEAR-READ-503", "SugarWear provider unavailable", DiagnosticSeverity.WARNING, mapOf("error" to failure.javaClass.simpleName))
            unavailable
        }
    }

    private fun activeIdentity(): Pair<String, String>? =
        context.contentResolver.query(ROOT.buildUpon().appendPath("state").build(), null, null, null, null)?.use { cursor ->
            if (!cursor.moveToFirst() ||
                cursor.getInt(cursor.getColumnIndexOrThrow("collector_enabled")) != 1 ||
                cursor.string("sensor_state") !in setOf("ACTIVE", "GRACE_PERIOD")
            ) {
                return@use null
            }
            val sensor = cursor.string("sensor_id")?.takeIf { it.isNotBlank() } ?: return@use null
            val session = cursor.string("session_id")?.takeIf { it.isNotBlank() } ?: return@use null
            sensor to session
        }

    private fun readActive(subscription: String, identity: Pair<String, String>, now: Long): SugarWearSnapshot {
        val empty = SugarWearSnapshot(subscription, now, SugarWearStatus.NO_READING)
        val readings = context.contentResolver.query(ROOT.buildUpon().appendPath("readings").build(), null, null, null, null)
        return readings?.use { cursor ->
            val samples = mutableListOf<SugarWearSample>()
            var current: SugarWearSample? = null
            var trend = Trend.UNKNOWN
            while (cursor.moveToNext() && samples.size < SugarWearSnapshot.MAX_HISTORY) {
                if (cursor.string("sensor_id") != identity.first || cursor.string("session_id") != identity.second) continue
                val live = cursor.string("origin") == "LIVE"
                val sample = cursor.sample(now)
                if (current == null && live) {
                    current = sample ?: return@use empty
                    trend = Trend.entries.firstOrNull { it.name == cursor.string("trend") } ?: Trend.UNKNOWN
                }
                if (sample != null) samples += sample
            }
            if (current == null) return@use empty
            SugarWearSnapshot(
                subscription,
                now,
                SugarWearStatus.READY,
                identity.first,
                identity.second,
                current,
                trend,
                samples,
            )
        } ?: empty
    }

    private fun Cursor.sample(now: Long): SugarWearSample? {
        if (string("status") != "VALID" ||
            string("origin") !in setOf("LIVE", "BACKFILL") ||
            getInt(getColumnIndexOrThrow("display_only")) != 0 ||
            getInt(getColumnIndexOrThrow("collector_enabled")) != 1
        ) {
            return null
        }
        val sequence = getColumnIndexOrThrow("sequence_number")
        val glucose = getColumnIndexOrThrow("glucose")
        if (isNull(glucose)) return null
        return SugarWearSample(
            getLong(getColumnIndexOrThrow("measured_at")),
            getLong(getColumnIndexOrThrow("received_at")),
            getDouble(glucose),
            if (isNull(sequence)) null else getLong(sequence),
        ).takeIf { it.isValid(now) }
    }

    private fun Cursor.string(column: String): String? = getString(getColumnIndexOrThrow(column))

    companion object {
        private const val SUBSCRIPTION = "subscription"
        private const val CONFIG_TIME = "config_time"
        private const val PUBLISHED = "published"
        private const val PACKAGE = "app.sugarwear"
        private const val AUTHORITY = "app.sugarwear.readings"
        private const val PERMISSION = "app.sugarwear.permission.READ_G7_DATA"
        private val ROOT = "content://$AUTHORITY".toUri()
    }
}
