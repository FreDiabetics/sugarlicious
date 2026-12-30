package app.sugarlicious.mobile

import android.content.Context
import androidx.core.content.edit
import app.sugarlicious.model.DataSourceId
import app.sugarlicious.model.GlucoseState
import app.sugarlicious.model.GlucoseUnit
import app.sugarlicious.model.TherapyDisplayState
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class MobileCanonicalCgmTest {
    @Test
    fun `migration clears obsolete resolver preferences once`() =
        runBlocking {
            val context = RuntimeEnvironment.getApplication()
            val legacy = context.getSharedPreferences("mobile_canonical_cgm_resolver", Context.MODE_PRIVATE)
            legacy.edit { putLong("lastReading", 123L) }

            assertTrue(MobileWatchCgmMigration.runOnce(context))
            assertTrue(legacy.all.isEmpty())
            assertFalse(MobileWatchCgmMigration.runOnce(context))
        }

    @Test
    fun `legacy watch snapshot sanitizes to AndroidAPS source rather than Other`() {
        val now = System.currentTimeMillis()
        val legacy =
            TherapyDisplayState(
                source = DataSourceId.DEXCOM_G7_WATCH,
                receivedAtEpochMs = now,
                glucose =
                    GlucoseState(
                        valueMgDl = 123.0,
                        displayUnit = GlucoseUnit.MG_DL,
                        measuredAtEpochMs = now - 60_000L,
                        source = DataSourceId.DEXCOM_G7_WATCH,
                    ),
            )

        val sanitized = legacy.withoutDirectWatchCgm()

        assertEquals(DataSourceId.ANDROID_APS, sanitized.source)
        assertEquals(null, sanitized.glucose)
        assertEquals("MOBILE_PHONE_ONLY:NO_WATCH_CGM", sanitized.sourceContract)
    }
}
