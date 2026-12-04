package app.sugarlicious.wear

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import app.sugarlicious.model.AppearanceMode
import app.sugarlicious.model.GlucoseUnit
import app.sugarlicious.protocol.WatchConfig
import app.sugarlicious.protocol.WatchDataSource
import app.sugarlicious.protocol.WatchGlucoseUnit
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class WearDisplaySystemDefaultsTest {
    @Test
    fun `fresh wear settings reproduce approved system baseline`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        context
            .getSharedPreferences(WearDisplayPreferences.PREFS, Context.MODE_PRIVATE)
            .edit()
            .clear()
            .commit()

        val defaults = WearDisplayPreferences.read(context)
        assertEquals(android.graphics.Color.WHITE, defaults.trendArrowStyle.fillColor)

        assertEquals(6, defaults.graphHours)
        assertEquals(400, defaults.graphPopupMaximumMgDl)
        assertFalse(defaults.showPredictions)
        assertEquals(WatchGlucoseUnit.AAPS, defaults.glucoseUnit)
        assertEquals(WatchDataSource.PHONE, defaults.dataSource)
        assertTrue(defaults.showTherapyStats)
        assertEquals(2.4f, defaults.graphStyle.cgmDotRadiusDp, 0.001f)
        assertFalse(defaults.graphStyle.cgmHistoricalDotOutlineEnabled)
        assertEquals(0.95f, defaults.graphStyle.cgmHistoricalDotOutlineWidthDp, 0.001f)
    }

    @Test
    fun `popup ceiling persists locally across themes and phone config updates`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val preferences = WearDisplayPreferences.read(context)
        for (maximum in listOf(200, 250, 300, 350, 400)) {
            WearDisplayPreferences.saveLocal(context, AppearanceMode.LIGHT, preferences.copy(graphPopupMaximumMgDl = maximum))
            WearDisplayPreferences.save(context, WatchConfig(glucoseUnit = WatchGlucoseUnit.MMOL_L))
            assertEquals(maximum, WearDisplayPreferences.read(context, AppearanceMode.DARK).graphPopupMaximumMgDl)
        }
        WearDisplayPreferences.saveLocal(context, preferences.copy(graphPopupMaximumMgDl = 240))
        assertEquals(400, WearDisplayPreferences.read(context).graphPopupMaximumMgDl)
    }

    @Test
    fun `popup scale labels respect the selected glucose unit and the automatic source unit`() {
        assertEquals(GlucoseUnit.MMOL_L, resolveWearGlucoseUnit(GlucoseUnit.MMOL_L, WatchGlucoseUnit.AAPS))
        assertEquals(GlucoseUnit.MG_DL, resolveWearGlucoseUnit(null, WatchGlucoseUnit.AAPS))
        assertEquals(GlucoseUnit.MMOL_L, resolveWearGlucoseUnit(GlucoseUnit.MG_DL, WatchGlucoseUnit.MMOL_L))
        assertEquals(GlucoseUnit.MG_DL, resolveWearGlucoseUnit(GlucoseUnit.MMOL_L, WatchGlucoseUnit.MG_DL))
    }
}
