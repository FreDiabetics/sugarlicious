package app.sugarlicious.mobile

import androidx.test.core.app.ApplicationProvider
import app.sugarlicious.model.CgmResolverMemory
import app.sugarlicious.model.DataSourceId
import app.sugarlicious.model.GlucoseState
import app.sugarlicious.model.GlucoseUnit
import app.sugarlicious.model.TherapyDisplayState
import app.sugarlicious.model.Trend
import app.sugarlicious.protocol.SugarWearSample
import app.sugarlicious.protocol.SugarWearSnapshot
import app.sugarlicious.protocol.SugarWearStatus
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
@org.robolectric.annotation.Config(sdk = [35])
class SugarWearBridgeTest {
    private val now = 1_800_000_000_000L
    private val sample = SugarWearSample(now - 60_000L, now - 59_000L, 121.0, 12L)
    private val snapshot =
        SugarWearSnapshot(
            "subscription",
            now,
            SugarWearStatus.READY,
            "sensor",
            "session",
            sample,
            Trend.FLAT,
        )
    private val watch = snapshot.toInput(now)

    @Test
    fun signedSourceTransportPreservesIdentityAndSeparatesBackfill() {
        val history = sample.copy(measuredAt = now - 360_000L, sequence = 11L)
        val restored = SugarWearSnapshot.decode(snapshot.copy(history = listOf(history)).encode()).toInput(now)
        assertEquals(watch.glucose, restored.glucose)
        assertEquals(history.measuredAt, restored.glucoseHistory.single().measuredAtEpochMs)
        assertEquals("session", restored.glucoseHistory.single().sessionId)
        assertThrows(IllegalArgumentException::class.java) {
            snapshot.copy(latest = sample.copy(measuredAt = now + 1)).toInput(now)
        }
        assertThrows(IllegalArgumentException::class.java) {
            snapshot.copy(latest = sample.copy(mgDl = Double.NaN)).toInput(now)
        }
        assertThrows(IllegalArgumentException::class.java) {
            snapshot.copy(session = "").toInput(now)
        }
        assertThrows(IllegalArgumentException::class.java) {
            snapshot.copy(latest = null, history = listOf(history)).toInput(now)
        }
        assertThrows(IllegalArgumentException::class.java) {
            snapshot.copy(status = SugarWearStatus.INACTIVE).toInput(now)
        }
        assertThrows(IllegalArgumentException::class.java) {
            snapshot.copy(history = listOf(sample.copy(mgDl = 110.0))).toInput(now)
        }
    }

    @Test
    fun sourceRequiresCurrentSubscriptionAndTwoFreshMobileReadingsForRecovery() {
        val config =
            MobileSourceConfiguration(
                enabledGlucoseSources = setOf(MobileGlucoseSource.SUGARWEAR, MobileGlucoseSource.ANDROID_APS),
                sugarWearSubscription = snapshot.subscription,
            )
        var memory = CgmResolverMemory()

        fun resolve(age: Long): DataSourceId? {
            val mobile =
                TherapyDisplayState(
                    receivedAtEpochMs = now - age,
                    glucose = GlucoseState(112.0, GlucoseUnit.MG_DL, measuredAtEpochMs = now - age),
                )
            val state =
                MobileSourceComposition.compose(mapOf(mobile.source to mobile, watch.source to watch), config, now, memory) {
                    memory = it
                }
            return state.glucose?.source
        }
        assertEquals(DataSourceId.ANDROID_APS, resolve(900_000L))
        assertEquals(DataSourceId.SUGARWEAR, resolve(900_001L))
        assertEquals(DataSourceId.SUGARWEAR, resolve(300_000L))
        assertEquals(DataSourceId.SUGARWEAR, resolve(300_000L))
        assertEquals(DataSourceId.ANDROID_APS, resolve(30_000L))
        assertNull(MobileSourceComposition.compose(mapOf(watch.source to watch), config.copy(sugarWearSubscription = "old"), now).glucose)
        assertNull(MobileSourceComposition.compose(mapOf(watch.source to watch), config, now + 900_000L).glucose)
    }

    @Test
    fun restartAndReorderedDeliveryCannotReviveAnInactiveSensor() =
        runBlocking {
            val context = ApplicationProvider.getApplicationContext<android.content.Context>()
            MobileSourceConfigurationStore.setGlucoseEnabled(context, MobileGlucoseSource.SUGARWEAR, true)
            val token = requireNotNull(MobileSourceConfigurationStore.read(context).sugarWearSubscription)
            val active = watch.copy(sourceVersion = token)
            val source = DataSourceId.SUGARWEAR
            val store = MobileSourceInputStore(context)
            store.merge(active, now)
            store.merge(active, now)
            assertEquals(
                1,
                store
                    .read()
                    .getValue(source)
                    .glucoseHistory.size,
            )
            val inactive = SugarWearSnapshot(token, now + 1, SugarWearStatus.INACTIVE).toInput(now + 1)
            store.merge(inactive, now + 1)
            val restarted = MobileSourceInputStore(context)
            restarted.merge(active, now + 2)
            assertNull(restarted.read().getValue(source).glucose)
            val switched =
                snapshot
                    .copy(
                        subscription = token,
                        observedAt = now + 3,
                        sensor = "replacement",
                        session = "replacement-session",
                        latest = sample.copy(measuredAt = now, receivedAt = now + 1, sequence = 1L),
                    ).toInput(now + 3)
            restarted.merge(switched, now + 3)
            assertEquals(
                "replacement-session",
                restarted
                    .read()
                    .getValue(source)
                    .glucose
                    ?.sessionId,
            )
            val late =
                active.copy(
                    receivedAtEpochMs = now + 5,
                    glucose = active.glucose?.copy(measuredAtEpochMs = now + 4, receivedAtEpochMs = now + 5),
                )
            restarted.merge(late, now + 5)
            assertEquals(
                "replacement-session",
                restarted
                    .read()
                    .getValue(source)
                    .glucose
                    ?.sessionId,
            )
            restarted.merge(inactive.copy(receivedAtEpochMs = now + 6), now + 6)
            assertNull(restarted.read().getValue(source).glucose)
            MobileSourceConfigurationStore.setSugarWearExport(context, true)
            MobileSourceConfigurationStore.setGlucoseEnabled(context, MobileGlucoseSource.SUGARWEAR, false)
            assertFalse(MobileSourceConfigurationStore.read(context).sendSugarWearToAndroidAps)
            MobileSourceConfigurationStore.setGlucoseEnabled(context, MobileGlucoseSource.SUGARWEAR, true)
            restarted.merge(late.copy(receivedAtEpochMs = now + 7), now + 7)
            assertNull(restarted.read().getValue(source).glucose)
        }

    @Test
    fun explicitBroadcastCarriesOnlyFreshWatchData() {
        val glucose = requireNotNull(watch.glucose)
        val intent = requireNotNull(AndroidApsGlucoseBroadcast.intent(glucose, now))
        assertEquals("app.aaps.receivers.SugarliciousGlucoseReceiver", intent.component?.className)
        assertEquals("app.sugarlicious.action.GLUCOSE_V1", intent.action)
        assertEquals("SUGARWEAR", intent.getStringExtra("source"))
        assertEquals(sample.mgDl, intent.getDoubleExtra("glucoseMgDl", -1.0), 0.0)
        assertEquals(sample.measuredAt, intent.getLongExtra("measuredAtEpochMs", -1L))
        assertEquals(sample.receivedAt, intent.getLongExtra("receivedAtEpochMs", -1L))
        assertEquals("session", intent.getStringExtra("sessionId"))
        assertEquals(12L, intent.getLongExtra("sequenceNumber", -1L))
        assertNotNull(AndroidApsGlucoseBroadcast.intent(glucose.copy(sequenceNumber = null), now))
        assertNull(AndroidApsGlucoseBroadcast.intent(glucose, now + 900_000L))
        assertNull(AndroidApsGlucoseBroadcast.intent(glucose.copy(source = DataSourceId.ANDROID_APS), now))
    }
}
