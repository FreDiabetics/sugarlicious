package app.sugarlicious.wear

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.net.Uri
import android.view.View
import android.view.WindowManager
import androidx.test.core.app.ApplicationProvider
import androidx.wear.watchface.complications.datasource.ComplicationDataSourceUpdateRequester
import app.sugarlicious.complications.ActiveProviderUpdates
import app.sugarlicious.complications.NativeApexGraphComplication
import app.sugarlicious.complications.NativeOrbitGraphComplication
import app.sugarlicious.complications.WatchfaceGraphProfile
import app.sugarlicious.model.CgmThresholds
import app.sugarlicious.model.GlucoseSample
import app.sugarlicious.model.TherapyDisplayState
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class WatchfaceGraphPopupTest {
    @Test fun `closing either popup requests one refresh from its own graph provider`() {
        val app = ApplicationProvider.getApplicationContext<android.app.Application>()
        val shadow = org.robolectric.Shadows.shadowOf(app)
        val providers =
            mapOf(
                "apex" to NativeApexGraphComplication::class.java,
                "orbit" to NativeOrbitGraphComplication::class.java,
            )
        providers.forEach { (face, provider) ->
            ActiveProviderUpdates.activate(app, provider, 47)
            val intent = android.content.Intent(app, WatchfaceGraphActivity::class.java).setData(Uri.parse("app://sugarlicious.watchface-graph/$face?color=FFFFCCB1"))
            val controller =
                org.robolectric.Robolectric
                    .buildActivity(WatchfaceGraphActivity::class.java, intent)
                    .setup()
                    .visible()
            val before = shadow.broadcastIntents.size
            controller.get().onBackPressedDispatcher.onBackPressed()
            advancePopupAnimation()
            controller.pause().stop().destroy()
            val requests = shadow.broadcastIntents.drop(before).filter { it.action == ComplicationDataSourceUpdateRequester.ACTION_REQUEST_UPDATE }
            assertEquals(1, requests.size)
            assertEquals(
                android.content.ComponentName(app, provider),
                requests.single().getParcelableExtra(ComplicationDataSourceUpdateRequester.EXTRA_PROVIDER_COMPONENT, android.content.ComponentName::class.java),
            )
        }
    }

    @Test fun `apex outline uses the passed middle dial color`() {
        val target = GraphPopupTarget.parse(Uri.parse("app://sugarlicious.watchface-graph/apex?color=FFFFCCB1&inRange=FFEFF0E4&outline=FFFF935C"))!!
        assertEquals(0xFFFF935C.toInt(), target.outlineArgb)
        assertEquals(Color.BLACK, target.backgroundArgb)
        val background = GraphPopupTarget.parse(Uri.parse("app://sugarlicious.watchface-graph/apex?color=FFFFCCB1&background=FF252525"))!!
        assertEquals(0xFF252525.toInt(), background.backgroundArgb)
        val orbit = GraphPopupTarget.parse(Uri.parse("app://sugarlicious.watchface-graph/orbit?style=normal"))!!
        val bounds = graphPopupComplicationBounds(orbit, 512f, 512f)
        assertEquals(91f, bounds.left, .01f)
        assertEquals(91f, bounds.top, .01f)
        assertEquals(421f, bounds.right, .01f)
        assertEquals(234f, bounds.bottom, .01f)
    }

    @Test fun `ApeX popup follows dial background ink and inset geometry`() {
        val uri = Uri.parse("app://sugarlicious.watchface-graph/apex?color=FFFFFFFF&low=FFF7EBF4&high=FFF7EBF4&outline=FFE5B6E7&background=FF252525&inset=1")
        val target = requireNotNull(GraphPopupTarget.parse(uri))
        assertEquals(0xFF252525.toInt(), target.backgroundArgb)
        assertEquals(0xFFE5B6E7.toInt(), target.outlineArgb)
        assertTrue(target.inset)
        val bounds = graphPopupComplicationBounds(target, 512f, 512f)
        assertEquals(102.21f, bounds.left, .01f)
        assertEquals(94.93f, bounds.top, .01f)
        assertEquals(409.79f, bounds.right, .01f)
        assertEquals(189.57f, bounds.bottom, .01f)
        assertNull(GraphPopupTarget.parse(uri.buildUpon().appendQueryParameter("background", "FF000000").build()))
    }

    @Test fun `tapping popup card dismisses it and a later launch opens again`() {
        val context = ApplicationProvider.getApplicationContext<android.content.Context>()
        val intent = android.content.Intent(context, WatchfaceGraphActivity::class.java).setData(Uri.parse("app://sugarlicious.watchface-graph/apex?color=FFFFCCB1"))
        repeat(2) {
            val controller =
                org.robolectric.Robolectric
                    .buildActivity(WatchfaceGraphActivity::class.java, intent)
                    .setup()
                    .visible()
            try {
                val activity = controller.get()
                org.robolectric.Shadows
                    .shadowOf(android.os.Looper.getMainLooper())
                    .idleFor(java.time.Duration.ofMillis(50))
                assertFalse(activity.isFinishing)
                val card = findGraphCard(activity.window.decorView)
                assertNotNull(card)
                assertTrue(card!!.performClick())
                advancePopupAnimation()
                assertTrue(activity.isFinishing)
            } finally {
                controller.pause().stop().destroy()
            }
        }
    }

    private fun advancePopupAnimation() {
        val looper = org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper())
        repeat(64) { looper.idleFor(java.time.Duration.ofMillis(16)) }
    }

    private fun findGraphCard(view: View): WatchfaceGraphPopupView? {
        if (view is WatchfaceGraphPopupView) return view
        if (view is android.view.ViewGroup) {
            for (index in 0 until view.childCount) findGraphCard(view.getChildAt(index))?.let { return it }
        }
        return null
    }

    @Test fun `popup keeps the watchface visible with blur and dim behind its window`() {
        val context = ApplicationProvider.getApplicationContext<android.content.Context>()
        val intent = android.content.Intent(context, WatchfaceGraphActivity::class.java).setData(Uri.parse("app://sugarlicious.watchface-graph/orbit?color=FFFFCCB1"))
        val controller =
            org.robolectric.Robolectric
                .buildActivity(WatchfaceGraphActivity::class.java, intent)
                .setup()
                .visible()
        try {
            val activity = controller.get()
            val flags = activity.window.attributes.flags
            assertTrue(flags and android.view.WindowManager.LayoutParams.FLAG_BLUR_BEHIND != 0)
            assertTrue(flags and android.view.WindowManager.LayoutParams.FLAG_DIM_BEHIND != 0)
            val blurEnabled = activity.getSystemService(WindowManager::class.java).isCrossWindowBlurEnabled
            val strength = activity.window.configureGraphPopupBackdrop()
            val blur = if (blurEnabled) (16 * activity.resources.displayMetrics.density + 0.5f).toInt() else 0
            val dim = if (blurEnabled) 0.32f else 0.55f
            strength(1f)
            assertEquals(blur, activity.window.attributes.blurBehindRadius)
            assertEquals(dim, activity.window.attributes.dimAmount, 0.001f)
            strength(0.5f)
            assertEquals(dim / 2f, activity.window.attributes.dimAmount, 0.001f)
            strength(0f)
            assertEquals(0, activity.window.attributes.blurBehindRadius)
            assertEquals(0f, activity.window.attributes.dimAmount, 0f)
            val value = android.util.TypedValue()
            activity.theme.resolveAttribute(android.R.attr.windowIsTranslucent, value, true)
            assertTrue(value.data != 0)
        } finally {
            controller.pause().stop().destroy()
        }
    }

    @Test fun `invalid popup launches close safely and valid popup back closes only its activity`() {
        val context = ApplicationProvider.getApplicationContext<android.content.Context>()
        for ((uri, valid) in listOf("app://sugarlicious.watchface-graph/orbit?color=FFFFCCB1" to true, "app://sugarlicious.watchface-graph/orbit?color=bad" to false)) {
            val intent = android.content.Intent(context, WatchfaceGraphActivity::class.java).setData(Uri.parse(uri))
            val controller =
                org.robolectric.Robolectric
                    .buildActivity(WatchfaceGraphActivity::class.java, intent)
                    .setup()
                    .visible()
            try {
                val activity = controller.get()
                org.robolectric.Shadows
                    .shadowOf(android.os.Looper.getMainLooper())
                    .idleFor(java.time.Duration.ofMillis(50))
                assertEquals(!valid, activity.isFinishing)
                if (valid) {
                    activity.onBackPressedDispatcher.onBackPressed()
                    advancePopupAnimation()
                    assertTrue(activity.isFinishing)
                }
            } finally {
                controller.pause().stop().destroy()
            }
        }
    }

    @Test fun `popup accepts only an explicit editor color and known watchface`() {
        val target = GraphPopupTarget.parse(Uri.parse("app://sugarlicious.watchface-graph/orbit?color=FFFFCCB1"))!!
        assertEquals(WatchfaceGraphProfile.ORBIT, target.profile)
        assertEquals(0xFFFFCCB1.toInt(), target.argb)
        for (uri in listOf("app://sugarlicious.watchface-graph/orbit", "app://sugarlicious.watchface-graph/other?color=FFFFFFFF", "https://watchface-graph/orbit?color=FFFFFFFF", "app://sugarlicious.watchface-graph/apex?color=bad", "app://sugarlicious.watchface-graph/apex?color=FFFFFFFF&color=FF000000")) {
            assertNull(uri, GraphPopupTarget.parse(Uri.parse(uri)))
        }
    }

    @Test fun `popup geometry matches the SugarWear graph tile on either orientation`() {
        val geometry = graphPopupGeometry(200, 240)
        assertEquals(152f, geometry.widthDp, 0.001f)
        assertEquals(131f, geometry.heightDp, 0.001f)
        assertEquals(19.76f, geometry.cornerRadiusDp, 0.001f)
        assertEquals(geometry, graphPopupGeometry(240, 200))
    }

    @Test fun `ApeX and Orbit compress 40 to 80 and leave all plot bands black`() {
        val context = ApplicationProvider.getApplicationContext<android.content.Context>()
        val now = 50_000_000L
        val history =
            listOf(
                GlucoseSample(40.0, now - 76 * 60_000L),
                GlucoseSample(80.0, now - 52 * 60_000L),
                GlucoseSample(120.0, now - 25 * 60_000L),
                GlucoseSample(200.0, now),
            )
        val snapshot =
            WearOverviewSnapshot(
                therapy = TherapyDisplayState(receivedAtEpochMs = now, glucoseHistory = history),
                preferences = WearDisplayPreferences(cgmThresholds = CgmThresholds(lowMgDl = 80.0, highMgDl = 160.0)),
            )
        for (profile in listOf("apex", "orbit")) {
            val uri = Uri.parse("app://sugarlicious.watchface-graph/$profile?color=FF00FFFF&inRange=FF00FFFF&outline=FFFFFFFF")
            val view =
                WatchfaceGraphPopupView(context, requireNotNull(GraphPopupTarget.parse(uri))).apply {
                    layout(0, 0, 320, 220)
                    update(WearOverviewUiState(snapshot, now))
                }
            val image = Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888)
            view.draw(Canvas(image))
            val centers =
                listOf(35..68, 105..153, 183..247).map { columns ->
                    val rows = (25 until image.height).filter { y -> columns.any { x -> image.getPixel(x, y) == Color.CYAN } }
                    assertTrue("$profile: sample visible", rows.isNotEmpty())
                    rows.average()
                }
            val lower = centers[0] - centers[1]
            val upper = centers[1] - centers[2]
            assertTrue("$profile: 40 and 80 have separate positions", lower > 0)
            assertEquals("$profile: compact interval", upper * (0.03 * 320.0 / (0.97 * 40.0)), lower, 1.0)
            val guideRows = (25..200).count { image.getPixel(96, it) != Color.BLACK }
            assertTrue("$profile: visible guides and unfilled bands", guideRows in 2..12)
            image.recycle()
        }
    }

    @Test fun `both empty popups show aligned endpoints in the selected graph color, scale and unit`() {
        val context = ApplicationProvider.getApplicationContext<android.content.Context>()
        val now = 50_000_000L
        for (profile in listOf(WatchfaceGraphProfile.APEX, WatchfaceGraphProfile.ORBIT)) {
            fun image(maximum: Int, unit: app.sugarlicious.protocol.WatchGlucoseUnit): Bitmap {
                val snapshot = WearOverviewSnapshot(preferences = WearDisplayPreferences(glucoseUnit = unit, graphPopupMaximumMgDl = maximum))
                val view =
                    WatchfaceGraphPopupView(context, GraphPopupTarget(profile, Color.CYAN)).apply {
                        layout(0, 0, 320, 220)
                        update(WearOverviewUiState(snapshot, now))
                    }
                return Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888).also { view.draw(Canvas(it)) }
            }
            val default = image(400, app.sugarlicious.protocol.WatchGlucoseUnit.MG_DL)
            val selected = image(250, app.sugarlicious.protocol.WatchGlucoseUnit.MG_DL)
            val mmol = image(250, app.sugarlicious.protocol.WatchGlucoseUnit.MMOL_L)
            assertFalse(default.sameAs(selected))
            assertFalse(selected.sameAs(mmol))
            for (bitmap in listOf(default, selected, mmol)) {
                fun inkColumns(rows: IntRange) =
                    (250 until bitmap.width - 6).filter { x ->
                        rows.any { y ->
                            val pixel = bitmap.getPixel(x, y)
                            Color.red(pixel) == 0 && Color.green(pixel) >= 70 && Color.green(pixel) == Color.blue(pixel)
                        }
                    }

                val top = inkColumns(17..80)
                val bottom = inkColumns(140..211)
                assertTrue("$profile: both endpoints are visible", top.isNotEmpty() && bottom.isNotEmpty())
                assertEquals("$profile: endpoints share a column", top.last().toDouble(), bottom.last().toDouble(), 4.0)
                bitmap.recycle()
            }
        }
    }

    @Test fun `large graph uses the passed editor ink instead of application graph colors`() {
        val context = ApplicationProvider.getApplicationContext<android.content.Context>()
        context
            .getSharedPreferences("watch_display", 0)
            .edit()
            .putInt("graph_color_cgm_in", 0xFF00FF00.toInt())
            .commit()
        val now = 1_000_000_000L
        val history = (0..18).map { GlucoseSample(40.0 + it * 10, now - (18 - it) * 300_000L) }
        val state = WearOverviewUiState(WearOverviewSnapshot(therapy = TherapyDisplayState(receivedAtEpochMs = now, glucoseHistory = history)), nowEpochMs = now)
        for ((profile, ink) in listOf(WatchfaceGraphProfile.ORBIT to 0xFFFFCCB1.toInt(), WatchfaceGraphProfile.APEX to 0xFFD4DAB6.toInt())) {
            val view = WatchfaceGraphPopupView(context, GraphPopupTarget(profile, ink, 0xFF22EB60.toInt()))
            view.update(state)
            view.measure(View.MeasureSpec.makeMeasureSpec(364, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(330, View.MeasureSpec.EXACTLY))
            view.layout(0, 0, 364, 330)
            val bitmap = Bitmap.createBitmap(364, 330, Bitmap.Config.ARGB_8888)
            view.draw(Canvas(bitmap))
            var inkPixels = 0
            var wrongGreen = 0
            var rangePixels = 0
            for (y in 0 until bitmap.height) {
                for (x in 0 until bitmap.width) {
                    if (bitmap.getPixel(x, y) == ink) inkPixels++
                    if (bitmap.getPixel(x, y) == 0xFF22EB60.toInt()) rangePixels++
                    if (bitmap.getPixel(x, y) == 0xFF00FF00.toInt()) wrongGreen++
                }
            }
            assertTrue(inkPixels > 30)
            assertEquals(0, wrongGreen)
            assertTrue(rangePixels > 30)
            val directory = java.io.File("build/reports/watchface-graph-popup").apply { mkdirs() }
            java.io
                .File(directory, "${profile.name.lowercase()}.png")
                .outputStream()
                .use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
            bitmap.recycle()
        }
    }
}
