package app.sugarlicious.mobile

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import app.sugarlicious.protocol.WatchRuntimeStatus
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class SugarliciousWatchFaceSelectionStoreTest {
    @Test fun `Mobile watch menu only exposes Sugarlicious faces`() {
        org.junit.Assert.assertEquals(listOf(0, 2) + (20..29), watchFaceMenuSections.flatMap { it.second })
        org.junit.Assert.assertFalse(watchFaceMenuSections.any { it.first.contains("SugarWear") })
    }

    @Test
    fun `reading a legacy face during composition never writes preferences`() {
        val preferences = context.getSharedPreferences("dashboard_ui", Context.MODE_PRIVATE)
        preferences.edit().putInt("watchFaceIndex", 6).commit()
        val before = preferences.all.toMap()
        assertEquals(0, SugarliciousWatchFaceSelectionStore.read(context))
        assertEquals(before, preferences.all)
        SugarliciousWatchFaceSelectionStore.migrate(context)
        assertEquals(3, preferences.getInt("watchFaceCatalogVersion", 0))
        assertEquals(0, SugarliciousWatchFaceSelectionStore.read(context))
    }

    private lateinit var context: Context

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        context
            .getSharedPreferences("dashboard_ui", Context.MODE_PRIVATE)
            .edit()
            .clear()
            .commit()
    }

    @Test
    fun `persisted Digital selection falls back to ApeX`() {
        val preferences = context.getSharedPreferences("dashboard_ui", Context.MODE_PRIVATE)
        preferences
            .edit()
            .putInt("watchFaceCatalogVersion", 2)
            .putInt("watchFaceIndex", 1)
            .commit()
        assertEquals(0, SugarliciousWatchFaceSelectionStore.read(context))
        SugarliciousWatchFaceSelectionStore.migrate(context)
        assertEquals(0, preferences.getInt("watchFaceIndex", -1))
    }

    @Test
    fun `Orbit appends without moving existing faces and persists independently`() {
        assertEquals(listOf("ApeX Classic", "Orbit Classic", "ApeX", "Orbit", "Vigil", "Axis", "Pulse", "Atlas", "Aktiv", "Tinte", "Einfach Ultra", "AAPS V4"), sugarliciousWatchFaceCards.values.map { it.name })
        val preferences = context.getSharedPreferences("dashboard_ui", Context.MODE_PRIVATE)
        preferences
            .edit()
            .putInt("watchFaceCatalogVersion", 2)
            .putInt("watchFaceIndex", 2)
            .commit()
        SugarliciousWatchFaceSelectionStore.migrate(context)
        assertEquals(2, SugarliciousWatchFaceSelectionStore.read(context))
        assertEquals(2, reduceWatchFaceSelection(2, 0, WatchFaceSelectionEvent.CGM_REFRESH))
    }

    @Test
    fun `old runtime status for Digital is not shown as an active retained face`() {
        WatchRuntimeStatusStore.save(context, WatchRuntimeStatus(activeSugarliciousFaceIndex = 1, activeComplicationIds = emptyList(), sentAtEpochMs = 1L))
        assertEquals(null, WatchRuntimeStatusStore.read(context).activeSugarliciousFaceIndex)
        WatchRuntimeStatusStore.save(context, WatchRuntimeStatus(activeSugarliciousFaceIndex = 2, activeComplicationIds = emptyList(), sentAtEpochMs = 2L))
        assertEquals(2, WatchRuntimeStatusStore.read(context).activeSugarliciousFaceIndex)
    }

    @Test
    fun `one hundred cgm collector and data layer refreshes cannot change selected face`() {
        val selectedFace = 0
        SugarliciousWatchFaceSelectionStore.write(context, selectedFace)
        var reduced = selectedFace

        repeat(100) { update ->
            val event =
                when (update % 3) {
                    0 -> WatchFaceSelectionEvent.CGM_REFRESH
                    1 -> WatchFaceSelectionEvent.COLLECTOR_REFRESH
                    else -> WatchFaceSelectionEvent.DATA_LAYER_REFRESH
                }
            reduced = reduceWatchFaceSelection(reduced, update % sugarliciousWatchFaceCards.size, event)
            WatchRuntimeStatusStore.save(
                context,
                WatchRuntimeStatus(
                    activeSugarliciousFaceIndex = update % sugarliciousWatchFaceCards.size,
                    activeComplicationIds = listOf(update),
                    sentAtEpochMs = update.toLong(),
                ),
            )
        }

        assertEquals(selectedFace, reduced)
        assertEquals(selectedFace, SugarliciousWatchFaceSelectionStore.read(context))
    }
}
