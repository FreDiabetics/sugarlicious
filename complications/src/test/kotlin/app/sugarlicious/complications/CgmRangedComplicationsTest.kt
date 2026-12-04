package app.sugarlicious.complications

import androidx.wear.watchface.complications.data.NoDataComplicationData
import androidx.wear.watchface.complications.data.RangedValueComplicationData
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
        assertTrue(cgmDeltaProgress(context, null) is NoDataComplicationData)
        assertTrue(cgmDeltaProgress(context, Double.NaN) is NoDataComplicationData)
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
