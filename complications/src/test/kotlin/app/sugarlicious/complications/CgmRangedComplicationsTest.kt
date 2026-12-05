package app.sugarlicious.complications

import androidx.wear.watchface.complications.data.ComplicationData
import androidx.wear.watchface.complications.data.NoDataComplicationData
import androidx.wear.watchface.complications.data.RangedValueComplicationData
import app.sugarlicious.model.CgmQuality
import app.sugarlicious.model.GlucoseState
import app.sugarlicious.model.GlucoseUnit
import app.sugarlicious.model.TherapyDisplayState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment

@RunWith(RobolectricTestRunner::class)
class CgmRangedComplicationsTest {
    private val context = RuntimeEnvironment.getApplication()

    @Test fun `delta is signed and saturates without shifting zero`() {
        for ((delta, expected) in listOf(-12.0 to -10f, -5.0 to -5f, 0.0 to 0f, 5.0 to 5f, 12.0 to 10f)) {
            val data = cgmDeltaProgress(context, delta) as RangedValueComplicationData
            assertEquals(-10f, data.min)
            assertEquals(10f, data.max)
            assertEquals(expected, data.value)
            assertEquals(R.drawable.ic_delta, data.monochromaticImage?.image?.resId)
        }
        assertUnavailableDelta(cgmDeltaProgress(context, null))
        assertUnavailableDelta(cgmDeltaProgress(context, Double.NaN))
    }

    @Test fun `last validated delta remains visible and is marked when not current`() {
        val now = 2_000_000L
        val reading = GlucoseState(120.0, GlucoseUnit.MG_DL, measuredAtEpochMs = now, deltaMgDl = -1.0)
        val state = TherapyDisplayState(receivedAtEpochMs = now, glucose = reading)
        val current = cgmDeltaForState(context, state, now) as RangedValueComplicationData
        assertEquals(-1f, current.value)
        assertEquals("-1", current.text?.getTextAt(context.resources, java.time.Instant.ofEpochMilli(now)).toString())
        for (age in listOf(360_001L, 720_001L, 960_000L)) {
            val later = now + age
            val last = cgmDeltaForState(context, state, later) as RangedValueComplicationData
            assertEquals(-1f, last.value)
            assertEquals("-1*", last.text?.getTextAt(context.resources, java.time.Instant.ofEpochMilli(later)).toString())
        }
        val next = state.copy(glucose = reading.copy(measuredAtEpochMs = now + 300_000L, deltaMgDl = 1.0))
        assertEquals(1f, (cgmDeltaForState(context, next, now + 300_000L) as RangedValueComplicationData).value)
        assertUnavailableDelta(cgmDeltaForState(context, state, now - 1L))
        assertUnavailableDelta(cgmDeltaForState(context, null, now))
        assertUnavailableDelta(cgmDeltaForState(context, state.copy(glucose = reading.copy(deltaMgDl = null)), now))
        assertUnavailableDelta(cgmDeltaForState(context, state.copy(glucose = reading.copy(quality = CgmQuality.SENSOR_ERROR)), now))
    }

    private fun assertUnavailableDelta(data: ComplicationData) {
        val delta = data as RangedValueComplicationData
        assertEquals(-10f, delta.min)
        assertEquals(10f, delta.max)
        assertEquals(0f, delta.value)
        assertEquals(R.drawable.ic_delta, delta.monochromaticImage?.image?.resId)
        assertEquals("—", delta.text?.getTextAt(context.resources, java.time.Instant.EPOCH).toString())
    }

    @Test fun `age fills for one measurement cycle and resets on a new reading`() {
        assertEquals(0f, (cgmAgeProgress(context, 0) as RangedValueComplicationData).value)
        assertEquals(2.5f, (cgmAgeProgress(context, 150_000) as RangedValueComplicationData).value)
        val expired = cgmAgeProgress(context, 1_200_000) as RangedValueComplicationData
        assertEquals(5f, expired.max)
        assertEquals(expired.max, expired.value)
        assertEquals(R.drawable.ic_clock, expired.monochromaticImage?.image?.resId)
        assertEquals(0f, (cgmAgeProgress(context, 0) as RangedValueComplicationData).value)
        assertTrue(cgmAgeProgress(context, null) is NoDataComplicationData)
        assertTrue(cgmAgeProgress(context, -1) is NoDataComplicationData)
    }

    @Test fun `age timeline offers half-minute values and stops at five minutes`() {
        val measuredAt = 900_000L
        val timeline = cgmAgeTimeline(context, measuredAt, measuredAt + 120_000)
        val values = timeline.timelineEntries.map { (it.complicationData as RangedValueComplicationData).value }
        assertEquals((0..10).map { it / 2f }, values)
        assertEquals(2f, (timeline.defaultComplicationData as RangedValueComplicationData).value)
        val fresh = cgmAgeTimeline(context, measuredAt + 120_000, measuredAt + 120_000)
        assertEquals(0f, (fresh.defaultComplicationData as RangedValueComplicationData).value)
        assertTrue(cgmAgeTimeline(context, measuredAt, measuredAt + 300_000).timelineEntries.isEmpty())
    }
}
