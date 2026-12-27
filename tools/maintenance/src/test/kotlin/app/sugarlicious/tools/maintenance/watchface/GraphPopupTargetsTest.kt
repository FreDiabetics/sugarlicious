package app.sugarlicious.tools.maintenance.watchface

import org.w3c.dom.Element
import java.io.StringWriter
import java.net.URI
import javax.xml.transform.TransformerFactory
import javax.xml.transform.dom.DOMSource
import javax.xml.transform.stream.StreamResult
import kotlin.test.*

class GraphPopupTargetsTest {
    @Test fun ambientClockGenerationPreservesAuthoredHandsets() {
        for ((family, module) in listOf("orbit" to "orbit", "apex" to "analog")) {
            val root = parseXml(watchfaceRepositoryRoot().resolve("watchfaces/sugarlicious-$module/src/main/res/raw/watchface.xml"))
            val original = root.serialized()
            installAmbientNativeClock(root, family)
            assertEquals(original, root.serialized())
        }
    }

    @Test fun repeatedNativeHandGenerationPreservesIndependentGraphImages() {
        val root = parseXml(watchfaceRepositoryRoot().resolve("watchfaces/sugarlicious-analog/src/main/res/raw/watchface.xml"))
        repeat(2) {
            restoreNativeHands(root, "apex")
            configureWatchfaceGraphPopup(root, "apex")
            assertEquals("[COMPLICATION.MONOCHROMATIC_IMAGE]", root.need(".//Group[@name='graph-cap-ink']/PartImage/Image").attr("resource"))
            assertEquals("[COMPLICATION.SMALL_IMAGE]", root.need(".//Group[@name='graph-range-ink']/PartImage/Image").attr("resource"))
        }
    }

    private fun Element.serialized(): String = StringWriter().also { TransformerFactory.newInstance().newTransformer().transform(DOMSource(this), StreamResult(it)) }.toString()

    @Test fun everyEditorGraphColorHasOneExactReadOnlyLaunchTarget() {
        for ((family, module) in listOf("orbit" to "orbit", "apex" to "analog")) {
            val root = parseXml(watchfaceRepositoryRoot().resolve("watchfaces/sugarlicious-$module/src/main/res/raw/watchface.xml"))
            val popup = root.need("Scene//Group[@name='native-graph-popup-tap']")
            val targets = popup.all(".//Launch").map { URI(it.attr("target")) }
            assertTrue(targets.isNotEmpty())
            val panel = root.need("Scene//PartImage[@name='graph-panel-mask']")
            val left = panel.attr("x").toInt()
            val top = panel.attr("y").toInt()
            val right = left + panel.attr("width").toInt()
            val bottom = top + panel.attr("height").toInt()
            assertTrue(targets.all { it.scheme == "app" && it.host == "sugarlicious.watchface-graph" && it.path == "/$family" })
            assertEquals("0", popup.need("Variant[@mode='AMBIENT']").attr("value"))
            popup.all(".//PartDraw[Launch]").forEach { part ->
                val x = part.attr("x").toInt()
                val y = part.attr("y").toInt()
                val width = part.attr("width").toInt()
                val height = part.attr("height").toInt()
                assertTrue(width > 0 && height > 0)
                assertTrue(x >= left && y >= top && x + width <= right && y + height <= bottom)
                assertEquals(512, 2 * x + width)
                assertEquals(0, part.need("Rectangle").attr("x").toInt())
                assertEquals(0, part.need("Rectangle").attr("y").toInt())
                assertEquals(width, part.need("Rectangle").attr("width").toInt())
                assertEquals(height, part.need("Rectangle").attr("height").toInt())
            }
            if (family == "orbit") {
                assertEquals(targets.toSet().size, targets.size)
                val expected = root.all("UserConfigurations/ColorConfiguration[@id='normalAccent']/ColorOption").map { it.attr("colors").removePrefix("#") }.toSet()
                val metallic = targets.mapNotNull { it.rawQuery.takeIf { q -> q.startsWith("style=normal&accent=") }?.substringAfter("accent=") }.toSet()
                assertEquals(expected, metallic)
                assertTrue(targets.any { "outline=" in it.rawQuery && "inRange=" in it.rawQuery })
            } else {
                val required = listOf("color", "low", "high", "outline", "background")
                for (target in targets) {
                    val parameters = target.rawQuery.split("&").associate { it.substringBefore("=") to it.substringAfter("=") }
                    assertTrue(required.all { parameters[it]?.matches(Regex("FF[0-9A-Fa-f]{6}")) == true })
                    assertEquals("FF252525", parameters["background"])
                }
                val inset = targets.filter { "inset=1" in it.rawQuery }
                assertTrue(inset.isNotEmpty())
                assertEquals(inset.map { it.rawQuery.removeSuffix("&inset=1") }.sorted(), targets.filterNot { it in inset }.map { it.rawQuery }.sorted())
            }
            val once = root.serialized()
            configureWatchfaceGraphPopup(root, family)
            assertEquals(once, root.serialized())
        }
    }
}
