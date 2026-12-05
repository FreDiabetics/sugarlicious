package app.sugarlicious.wear

import app.sugarlicious.model.DataSourceId
import app.sugarlicious.model.GlucoseSample
import app.sugarlicious.model.GlucoseState
import app.sugarlicious.model.GlucoseUnit
import app.sugarlicious.model.TherapyDisplayState
import app.sugarlicious.protocol.WearProtocol
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class SugarliciousSourceIsolationTest {
    @Test
    fun `phone delivery discards legacy collector glucose and preserves phone history`() {
        val collectorTime = 5000L
        val phoneSample = GlucoseSample(122.0, 1000L, source = DataSourceId.ANDROID_APS)
        val legacyState =
            TherapyDisplayState(
                source = DataSourceId.DEXCOM_G7_WATCH,
                receivedAtEpochMs = collectorTime,
                glucose = GlucoseState(150.0, GlucoseUnit.MG_DL, measuredAtEpochMs = collectorTime, source = DataSourceId.DEXCOM_G7_WATCH),
                glucoseHistory = listOf(phoneSample, GlucoseSample(150.0, collectorTime, source = DataSourceId.DEXCOM_G7_WATCH)),
            )

        val incoming = checkNotNull(PendingStateDelivery.decode(WearProtocol.encode(legacyState), "message").state)

        assertEquals(DataSourceId.ANDROID_APS, incoming.source)
        assertNull(incoming.glucose)
        assertEquals(listOf(phoneSample), incoming.glucoseHistory)
    }
}
