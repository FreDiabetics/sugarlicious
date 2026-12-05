package app.sugarlicious.tools.maintenance.watchface

import org.w3c.dom.Element
import java.io.StringWriter
import java.net.URI
import javax.xml.transform.TransformerFactory
import javax.xml.transform.dom.DOMSource
import javax.xml.transform.stream.StreamResult
import kotlin.test.*

class GraphPopupTargetsTest {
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
            assertEquals(targets.toSet().size, targets.size)
            assertTrue(targets.all { it.scheme == "app" && it.host == "sugarlicious.watchface-graph" && it.path == "/$family" })
            assertEquals("0", popup.need("Variant[@mode='AMBIENT']").attr("value"))
            popup.all(".//PartDraw[Launch]").forEach { part ->
                assertEquals(listOf("91", "91", "330", if (family == "orbit") "153" else "97"), listOf("x", "y", "width", "height").map(part::attr))
            }
            if (family == "orbit") {
                val expected = root.all("UserConfigurations/ColorConfiguration[@id='normalAccent']/ColorOption").map { it.attr("colors").removePrefix("#") }.toSet()
                val metallic = targets.mapNotNull { it.rawQuery.takeIf { q -> q.startsWith("style=normal&accent=") }?.substringAfter("accent=") }.toSet()
                assertEquals(expected, metallic)
                assertTrue(targets.any { "outline=" in it.rawQuery && "inRange=" in it.rawQuery })
            } else {
                assertTrue(targets.all { listOf("color=", "low=", "high=").all(it.rawQuery::contains) })
            }
            val once = root.serialized()
            configureWatchfaceGraphPopup(root, family)
            assertEquals(once, root.serialized())
        }
    }
}
