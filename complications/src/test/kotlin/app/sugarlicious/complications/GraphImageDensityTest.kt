package app.sugarlicious.complications

import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.drawable.BitmapDrawable
import androidx.wear.watchface.complications.data.ComplicationType
import androidx.wear.watchface.complications.data.LongTextComplicationData
import androidx.wear.watchface.complications.data.SmallImageComplicationData
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import kotlin.math.abs

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "mdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class GraphImageDensityTest {
    @Test
    fun `Orbit and existing Apex provider render canonical semicircle dimensions`() {
        val orbit = Robolectric.buildService(OrbitGlucoseGraphComplication::class.java).create().get()
        val data = orbit.getPreviewData(ComplicationType.SMALL_IMAGE) as SmallImageComplicationData
        val bitmap = (data.smallImage.image.loadDrawable(orbit) as BitmapDrawable).bitmap
        org.junit.Assert.assertEquals(660, bitmap.width)
        org.junit.Assert.assertEquals(330, bitmap.height)
        org.junit.Assert.assertEquals(660 to 194, complicationImageSize(ProviderKind.GRAPH))
        val apex = preview("mdpi")
        org.junit.Assert.assertEquals(660, apex.width)
        org.junit.Assert.assertEquals(194, apex.height)
        assertTrue("existing Apex provider must retain real chart ink", whitePixels(apex) > 0)
        assertTrue(whitePixels(bitmap) > 0)
        assertTrue(ComplicationUpdatePlanner.allManagedProviders.contains(OrbitGlucoseGraphComplication::class.java))
    }

    @Test
    fun `only the native Orbit graph omits its threshold labels`() {
        val native = Robolectric.buildService(NativeOrbitGraphComplication::class.java).create().get()
        val nativeData = native.getPreviewData(ComplicationType.LONG_TEXT) as LongTextComplicationData
        val nativeGraph = (requireNotNull(nativeData.monochromaticImage).image.loadDrawable(native) as BitmapDrawable).bitmap
        val orbit = Robolectric.buildService(OrbitGlucoseGraphComplication::class.java).create().get()
        val standaloneData = orbit.getPreviewData(ComplicationType.SMALL_IMAGE) as SmallImageComplicationData
        val standaloneGraph = (standaloneData.smallImage.image.loadDrawable(orbit) as BitmapDrawable).bitmap

        fun hasLabelInk(bitmap: Bitmap): Boolean =
            (0 until bitmap.height).any { y ->
                (bitmap.width * 9 / 10 until bitmap.width - 1).any { x -> Color.alpha(bitmap.getPixel(x, y)) > 0 }
            }

        assertTrue("The standalone Orbit complication retains its labels", hasLabelInk(standaloneGraph))
        assertTrue("The built-in Orbit complication omits its labels", !hasLabelInk(nativeGraph))
        assertTrue(
            "The built-in Orbit complication retains its guides",
            (0 until nativeGraph.height).any { y -> (nativeGraph.width / 4..nativeGraph.width * 3 / 4).all { x -> Color.alpha(nativeGraph.getPixel(x, y)) > 0 } },
        )
        assertTrue("The built-in Orbit complication retains its data points", whitePixels(nativeGraph) > 0)
    }

    @Test
    fun `native Orbit keeps separate rows for custom ink white dots and tintable guides`() {
        val service = Robolectric.buildService(NativeOrbitGraphComplication::class.java).create().get()
        val data = service.getPreviewData(ComplicationType.LONG_TEXT) as LongTextComplicationData
        assertEquals("OrbitGraphAccent", data.title?.getTextAt(service.resources, java.time.Instant.EPOCH).toString())
        val bitmap = (requireNotNull(data.smallImage).image.loadDrawable(service) as BitmapDrawable).bitmap
        val profile = WatchfaceGraphProfile.ORBIT
        assertEquals(profile.width, bitmap.width)
        assertEquals(profile.height * 3, bitmap.height)
        val normalDots = profile.height until 2 * profile.height
        val normalGuides = 2 * profile.height until bitmap.height
        assertTrue(normalDots.all { y -> Color.alpha(bitmap.getPixel(0, y)) == 0 })
        assertTrue(normalDots.any { y -> (100..500).any { x -> bitmap.getPixel(x, y) == Color.WHITE } })
        val guides = normalGuides.filter { y -> bitmap.getPixel(bitmap.width / 2, y) == Color.WHITE }
        assertTrue(guides.isNotEmpty())
        assertEquals(1, guides.zipWithNext().count { (a, b) -> b - a > 1 })
        assertTrue(normalGuides.all { y -> Color.alpha(bitmap.getPixel(0, y)) == 0 && Color.alpha(bitmap.getPixel(bitmap.width - 1, y)) == 0 })
    }

    @Test
    fun `native Orbit keeps its graph when only the persistent monochromatic image is restored`() {
        val service = Robolectric.buildService(NativeOrbitLayeredGraphComplication::class.java).create().get()
        val data = service.getPreviewData(ComplicationType.LONG_TEXT) as LongTextComplicationData
        assertEquals("OrbitGraphLayers", data.title?.getTextAt(service.resources, java.time.Instant.EPOCH).toString())
        assertNull(data.smallImage)
        val image = requireNotNull(data.monochromaticImage)
        val bitmap = (image.image.loadDrawable(service) as BitmapDrawable).bitmap
        val ambient = (requireNotNull(image.ambientImage).loadDrawable(service) as BitmapDrawable).bitmap
        val profile = WatchfaceGraphProfile.ORBIT
        assertEquals(profile.width, bitmap.width)
        assertEquals(profile.height * 4, bitmap.height)
        assertTrue(bitmap.sameAs(ambient))
        val dots = 2 * profile.height until 3 * profile.height
        val guides = 3 * profile.height until bitmap.height
        assertTrue(dots.all { y -> Color.alpha(bitmap.getPixel(0, y)) == 0 })
        assertTrue(dots.any { y -> (100..500).any { x -> bitmap.getPixel(x, y) == Color.WHITE } })
        val whiteGuides = guides.filter { y -> bitmap.getPixel(bitmap.width / 2, y) == Color.WHITE }
        assertTrue(whiteGuides.isNotEmpty())
        assertEquals(1, whiteGuides.zipWithNext().count { (a, b) -> b - a > 1 })
        assertTrue(guides.all { y -> Color.alpha(bitmap.getPixel(0, y)) == 0 && Color.alpha(bitmap.getPixel(bitmap.width - 1, y)) == 0 })
    }

    @Test
    fun `new Orbit keeps its target range separate from classic graph layers`() {
        val service = Robolectric.buildService(NativeOrbitTargetGraphComplication::class.java).create().get()
        val data = service.getPreviewData(ComplicationType.LONG_TEXT) as LongTextComplicationData
        val image = requireNotNull(data.monochromaticImage)
        val bitmap = (image.image.loadDrawable(service) as BitmapDrawable).bitmap
        val profile = WatchfaceGraphProfile.ORBIT
        assertEquals(profile.width, bitmap.width)
        assertEquals(profile.height * 5, bitmap.height)
        assertTrue((profile.height * 4 until bitmap.height).any { y -> Color.alpha(bitmap.getPixel(bitmap.width / 2, y)) > 0 })
    }

    @Test
    fun `fixed size graph bitmap does not magnify dots when device density increases`() {
        try {
            val normal = whitePixels(preview("mdpi"))
            val dense = whitePixels(preview("xhdpi"))
            assertTrue("preview must contain visible glucose dots", normal > 0)
            assertTrue("fixed pixel image changed with physical DPI: $normal to $dense", abs(normal - dense) <= normal * .05)
        } finally {
            RuntimeEnvironment.setQualifiers("mdpi")
        }
    }

    private fun preview(qualifiers: String): Bitmap {
        RuntimeEnvironment.setQualifiers(qualifiers)
        val service = Robolectric.buildService(GlucoseGraphComplication::class.java).create().get()
        service
            .getSharedPreferences("watch_display", android.content.Context.MODE_PRIVATE)
            .edit()
            .putInt("graph_color_cgm_in", Color.WHITE)
            .putInt("graph_color_cgm_low", Color.WHITE)
            .putInt("graph_color_cgm_high", Color.WHITE)
            .commit()
        val data = service.getPreviewData(ComplicationType.SMALL_IMAGE) as SmallImageComplicationData
        return (data.smallImage.image.loadDrawable(service) as BitmapDrawable).bitmap
    }

    private fun whitePixels(bitmap: Bitmap): Int {
        var count = 0
        for (y in 0 until bitmap.height) {
            for (x in 0 until bitmap.width) {
                if (bitmap.getPixel(x, y) == Color.WHITE) count++
            }
        }
        return count
    }
}
