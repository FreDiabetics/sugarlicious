package app.sugarlicious.tools.maintenance.watchface

import org.w3c.dom.Element
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Source contracts preserved from test_native_watchface_rendering.py. */
class NativeWatchfaceRenderingTest {
    private val root = watchfaceRepositoryRoot()

    private fun face(family: String) = parseXml(root.resolve("watchfaces/sugarlicious-$family/src/main/res/raw/watchface.xml"))

    @Test fun handsRemainOutsideComplicationClipping() {
        listOf("analog" to "7", "orbit" to "18").forEach { (family, id) ->
            val xml = face(family)
            assertEquals(if (family == "analog") 8 else 7, xml.all("Scene//ComplicationSlot").size)
            val slot = xml.need("Scene/ComplicationSlot[@slotId='$id']")
            assertEquals("LONG_TEXT", slot.need("DefaultProviderPolicy").attr("primaryProviderType"))
            assertNotNull(xml.one("Scene/Group//HourHand"))
            assertNull(slot.one(".//HourHand"))
            assertEquals(listOf("91", "91", "330", if (family == "analog") "97" else "153"), listOf("x", "y", "width", "height").map { slot.need("BoundingBox").attr(it) })
            xml.all(".//Group[@name='fixed-gradient-content']").forEach { fixed ->
                assertTrue(fixed.all(".//Rectangle").isEmpty())
                assertTrue(fixed.all("PartDraw/Arc/Stroke/SweepGradient").isNotEmpty())
                fixed.all("PartDraw/Arc").forEach { assertEquals("ROUND", it.need("Stroke").attr("cap")) }
            }
        }
    }

    @Test fun originalSlotsAndMiddleGaugesStayStable() {
        val apex = face("analog")
        assertEquals(listOf("7", "10", "1", "11", "3", "4", "5", "6"), apex.all("Scene/ComplicationSlot").map { it.attr("slotId") })
        listOf("4", "5", "6").forEach { id ->
            assertFalse(apex.need("Scene/ComplicationSlot[@slotId='$id']").all(".//Group").any { it.attr("name").startsWith("progress-marker-") })
        }
        val orbit = face("orbit")
        assertEquals(listOf("10", "7", "11", "3", "4", "5", "18"), orbit.all("Scene/ComplicationSlot").map { it.attr("slotId") })
        val battery = orbit.need("Scene/ComplicationSlot[@slotId='3']")
        assertTrue(battery.all(".//Arc[Stroke]").isNotEmpty())
    }

    @Test fun roundCapsAndApexGraphOnlyPolicyRemain() {
        listOf("analog", "orbit").forEach { family ->
            val xml = face(family)
            xml.all(".//Group[@name='fixed-gradient-content']").forEach { fixed ->
                val group = fixed.parentNode as Element
                val reversed = group.attr("name") in setOf("inner-4-gradient", "inner-5-gradient")
                val sweep = fixed.need("PartDraw/Arc/Stroke/SweepGradient")
                assertEquals(if (reversed) "#99FFFFFF #00FFFFFF" else "#00FFFFFF #99FFFFFF", sweep.attr("colors"))
                listOf("start", "end").forEach { end ->
                    assertNotNull(fixed.one("PartDraw[@name='$end-rounded-cap-base']/Ellipse/Fill"))
                    val light = fixed.need("PartDraw[@name='$end-rounded-cap-light']")
                    assertEquals("#FFFFFFFF", light.need("Ellipse/Fill").attr("color"))
                    if (family == "orbit") assertEquals("[CONFIGURATION.primary.1]", light.attr("tintColor"))
                    val alpha = light.need("Transform[@target='alpha']").attr("value")
                    assertTrue(alpha.startsWith("153 * ("))
                    assertEquals(reversed, alpha.startsWith("153 * (1 - ("))
                }
            }
            if (family == "analog") {
                assertEquals("FALSE", xml.need("Scene/ComplicationSlot[@slotId='7']").attr("isCustomizable"))
                listOf("arcContent", "upperMode").forEach { assertNull(xml.one("UserConfigurations/ListConfiguration[@id='$it']")) }
            }
        }
    }

    @Test fun lowerIconAndLiveRangeGlyphPaddingRemain() {
        val xml = face("analog")
        val short = xml.need("Scene/ComplicationSlot[@slotId='3']/Complication[@type='SHORT_TEXT']//Group[@name='apex-user-palette']//PartImage")
        assertEquals("22", short.attr("width"))
        listOf("10", "1", "11", "3").forEach { id ->
            val slot = xml.need("Scene/ComplicationSlot[@slotId='$id']")
            slot.all("Complication//Group[@name='apex-user-palette']//PartImage").forEach { image ->
                assertEquals("22", image.attr("width"))
                assertEquals("22", image.attr("height"))
                assertNull(image.one("Transform[@target='width']"))
                assertNull(image.one("Transform[@target='height']"))
            }
        }
    }

    @Test fun outerProgressMarkersKeepTheirCenters() {
        val offset = Regex(""" - ([0-9.]+)(?=\)?$|\) : \()""")
        for (family in listOf("analog", "orbit")) {
            val markers = face(family).all("Scene//PartDraw[@name='value-indicator' or @name='cgm-value-indicator']/Ellipse")
            val diameter = if (family == "analog") "20.984" else "19.528"
            val stroke = if (family == "analog") "4.964" else "4.506"
            assertEquals(if (family == "analog") 14 else 6, markers.size)
            for (marker in markers) {
                assertEquals(diameter, marker.attr("width"))
                assertEquals(diameter, marker.attr("height"))
                assertEquals(stroke, marker.need("Stroke").attr("thickness"))
                for (axis in listOf("x", "y")) {
                    val expression = marker.need("Transform[@target='$axis']").attr("value")
                    val offsets = offset.findAll(expression).map { it.groupValues[1].toDouble() }.toList()
                    assertEquals(if (expression.startsWith("[COMPLICATION.TITLE]")) 2 else 1, offsets.size)
                    assertTrue(offsets.all { it == diameter.toDouble() / 2 })
                }
            }
        }
    }

    @Test fun apexInnerShortTextUsesCenteredProviderIcons() {
        val xml = face("analog")
        for (id in listOf("4", "5", "6")) {
            val slot = xml.need("Scene/ComplicationSlot[@slotId='$id']")
            val short = slot.need("Complication[@type='SHORT_TEXT']")
            val icon = short.need(".//Group[@name='apex-user-palette']//PartImage[Image/@resource='[COMPLICATION.MONOCHROMATIC_IMAGE]']")
            val size = if (id == "6") "43" else "35"
            assertEquals(size, icon.attr("width"))
            assertEquals(size, icon.attr("height"))
            assertTrue(kotlin.math.abs(icon.attr("x").toDouble() + size.toDouble() / 2 - (slot.attr("width").toDouble() - 24) / 2) <= 0.5)
            assertEquals("0", icon.need("Variant[@mode='AMBIENT'][@target='alpha']").attr("value"))
            assertNull(short.one(".//InlineImage"))
            assertNotNull(slot.one("Complication[@type='RANGED_VALUE']//PartImage[Image/@resource='[COMPLICATION.MONOCHROMATIC_IMAGE]']"))
        }
    }

    @Test fun centerTapUsesReferenceWithoutMaskingHands() {
        listOf("analog", "orbit").forEach { family ->
            val xml = face(family)
            val tap = xml.need("Scene//PartDraw[@name='native-hands-center-tap']")
            assertEquals(listOf("230", "230", "52", "52"), listOf("x", "y", "width", "height").map(tap::attr))
            assertNotNull(tap.one("Launch"))
            val reference = xml.need("Scene/ComplicationSlot/Complication//Group[@name='native-hands-opacity-state']/Reference")
            assertEquals("nativeHandsOpacity", reference.attr("name"))
            assertEquals("alpha", reference.attr("source"))
            val hands = xml.need("Scene//Group[@name='hands' or @name='hands-and-indicators']")
            assertEquals("[REFERENCE.nativeHandsOpacity]", hands.need("Transform[@target='alpha']").attr("value"))
            assertNotNull(hands.one(".//HourHand"))
            assertNull(hands.one(".//*[@renderMode='MASK']"))
        }
    }

    @Test fun nativeProvidersStayHiddenAndPublicGraphsRemainImages() {
        val manifest = parseXml(root.resolve("app-wear/src/main/AndroidManifest.xml"))
        val services = manifest.all("application/service").associateBy { it.attr("android:name") }
        listOf("Apex", "Orbit", "GlucoseGraph", "OrbitGlucoseGraph").forEach { family ->
            val native = family in setOf("Apex", "Orbit")
            val name = if (native) "Native${family}GraphComplication" else "${family}Complication"
            val metadata = services.getValue("app.sugarlicious.complications.$name").all("meta-data").associate { it.attr("android:name") to it.attr("android:value") }
            if (native) assertEquals("true", metadata["android.support.wearable.complications.HIDDEN"])
            assertEquals(if (native) "LONG_TEXT" else "SMALL_IMAGE", metadata["android.support.wearable.complications.SUPPORTED_TYPES"])
        }
    }
}
