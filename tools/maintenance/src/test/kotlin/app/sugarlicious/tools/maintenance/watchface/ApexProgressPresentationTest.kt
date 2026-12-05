package app.sugarlicious.tools.maintenance.watchface

import org.w3c.dom.Element
import java.nio.file.Files
import javax.imageio.ImageIO
import kotlin.math.hypot
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class ApexProgressPresentationTest {
    private val resources = watchfaceRepositoryRoot().resolve("watchfaces/sugarlicious-analog/src/main/res")
    private val face get() = parseXml(resources.resolve("raw/watchface.xml"))

    @Test fun `normal weather icons use the provider pixels in every short text slot`() {
        val face = face
        val palettes = face.all("Scene/ComplicationSlot/Complication[@type='SHORT_TEXT']//Group[@name='apex-normal-palette']")
        assertEquals(7, palettes.size)
        for (palette in palettes) {
            val weather = palette.need("Condition[Expressions/Expression[@name='apex_weather_provider_icon']]")
            val gate = weather.need("Expressions/Expression").textContent
            for (label in listOf("Wetter", "Weather", "°", "°C", "°F")) {
                assertContains(gate, "\"$label\"")
            }
            val weatherIcon = weather.need("Compare/PartImage")
            val regularIcon = weather.need("Default/PartImage")
            for (icon in listOf(weatherIcon, regularIcon)) {
                assertEquals("[COMPLICATION.MONOCHROMATIC_IMAGE]", icon.need("Image").attr("resource"))
            }
            assertEquals(
                regularIcon.all("Variant[@mode='AMBIENT']").map { it.attr("value") },
                weatherIcon.all("Variant[@mode='AMBIENT']").map { it.attr("value") },
            )
            assertTrue(weatherIcon.attr("tintColor").isEmpty())
            assertTrue(weatherIcon.all("Transform[@target='tintColor']").isEmpty())
            assertTrue("WEATHER.CONDITION" !in regularIcon.need("Transform[@target='tintColor']").attr("value"))
        }
        val custom = face.all("Scene/ComplicationSlot/Complication[@type='SHORT_TEXT']//Group[@name='apex-user-palette']")
        assertEquals(7, custom.size)
        for (palette in custom) {
            assertTrue(palette.all(".//Expression[@name='apex_weather_provider_icon']").isEmpty())
        }
    }

    @Test fun `both side outlines fit their clipping oval in every dial layout`() {
        val face = face
        val pivot = face.attr("width").toDouble() / 2
        val slots = face.all("Scene/ComplicationSlot[@slotId='4' or @slotId='5']")
        assertEquals(2, slots.size)
        for (slot in slots) {
            val oval = slot.need("BoundingOval")
            val clipRadius = oval.attr("width").toDouble() / 2
            assertEquals(oval.attr("width"), oval.attr("height"))
            val clipX = slot.attr("x").toDouble() + oval.attr("x").toDouble() + clipRadius
            val clipY = slot.attr("y").toDouble() + oval.attr("y").toDouble() + clipRadius
            val outlines = slot.all(".//PartDraw[@name='apex-inner-outline']/Arc")
            assertEquals(4, outlines.size)
            for (outline in outlines) {
                val origin = outline.need("ancestor::Group[@name='complication-origin']")
                val inset = outline.need("ancestor::Group[@name='inset-complication']/Transform[@target='scaleX']").attr("value")
                val scales = inset.substringAfter("? ").split(" : ").map(String::toDouble)
                val x = origin.attr("x").toDouble() + outline.attr("centerX").toDouble()
                val y = origin.attr("y").toDouble() + outline.attr("centerY").toDouble()
                val outlineRadius = (outline.attr("width").toDouble() + outline.need("Stroke").attr("thickness").toDouble()) / 2
                for (scale in scales) {
                    val dx = pivot + (x - pivot) * scale - clipX
                    val dy = pivot + (y - pivot) * scale - clipY
                    assertTrue(hypot(dx, dy) + outlineRadius * scale < clipRadius, "slot ${slot.attr("slotId")}, scale $scale")
                }
            }
        }
    }

    @Test fun `the graph mask rounds both lower corners inside the circular cap`() {
        val mask = face.need("Scene/ComplicationSlot[@slotId='7']//Group[@name='graph-clipped-content']/PartImage[@renderMode='MASK']")
        val asset = mask.need("Image").attr("resource")
        val image = ImageIO.read(resources.resolve("drawable-nodpi/$asset.png").toFile())
        assertEquals(2 * mask.attr("width").toInt(), image.width)
        assertEquals(2 * mask.attr("height").toInt(), image.height)
        for (x in listOf(58, image.width - 1 - 58)) {
            assertEquals(255, image.getRGB(x, 171) ushr 24)
            assertEquals(0, image.getRGB(x, image.height - 1) ushr 24)
        }
    }

    @Test fun `delta ticks extend evenly from a short center and highlight signed zero`() {
        val inactive = face.need("Scene//Group[@name='outer-upper_left-delta-scale']")
        val inactiveMarkers = inactive.all("PartDraw[Line]")
        assertEquals(13, inactiveMarkers.size)
        inactiveMarkers.forEach { assertEquals(10.24, length(it), 0.001) }
        val groups = face.all("Scene/ComplicationSlot[@slotId='10']//Group[starts-with(@name,'outer-upper_left') and PartDraw/Line]")
        assertEquals(4, groups.size)
        for (group in groups) {
            val markers = (0..12).map { group.need("PartDraw[@name='delta-tick-$it']") }
            val lengths = markers.map(::length)
            assertEquals(11.74, lengths[6], 0.001)
            assertEquals(lengths[6], lengths[7], 0.001)
            assertEquals(18.396, lengths.last(), 0.001)
            val increment = (lengths.last() - lengths[7]) / 5
            for (step in 1..6) {
                assertEquals(lengths[6 - step], lengths[6 + step], 0.001)
                assertEquals(lengths[7] + (step - 1) * increment, lengths[6 + step], 0.001)
            }
            val zero = group.need("PartDraw[@name='delta-zero-highlight']")
            assertEquals(10.24, length(zero), 0.001)
            assertTrue(zero.need("Transform[@target='alpha']").attr("value").endsWith("== 0 ? 255 : 0"))
            assertTrue(markers[6].need("Transform[@target='alpha']").attr("value").endsWith("!= 0 ? 255 : 0"))
            (markers + zero).forEach { marker ->
                group.all("PartDraw[@name='${marker.attr("name")}-local-gradient']").forEach { overlay ->
                    assertEquals(length(marker), length(overlay), 0.001)
                }
            }
        }
    }

    @Test fun `battery and steps use a short run followed by medium and long ticks`() {
        val groups = face.all("Scene/ComplicationSlot[@slotId='1']/Complication//Group[@name='outer-upper_right-ticks']")
        assertEquals(4, groups.size)
        for (group in groups) {
            val lengths = (0..9).map { length(group.need("PartDraw[@name='tick-$it']")) }
            for (length in lengths.take(8)) assertEquals(10.24, length, 0.001)
            assertEquals(17.696, lengths.last(), 0.001)
            assertEquals((lengths.first() + lengths.last()) / 2, lengths[8], 0.001)
        }
    }

    @Test fun `ApeX settings with list options have individual previews`() {
        for (config in face.all("UserConfigurations/ListConfiguration")) {
            val icons = config.all("ListOption").map { it.attr("icon") }
            assertEquals(icons.size, icons.toSet().size, config.attr("id"))
            for (icon in icons) {
                assertTrue(icon.isNotBlank(), config.attr("id"))
                assertTrue(Files.newDirectoryStream(resources.resolve("drawable-nodpi"), "$icon.*").use { it.any() }, icon)
            }
        }
    }

    @Test fun `ApeX normal style reads glucose state without changing the existing slot`() {
        val face = face
        val style = face.need("UserConfigurations/ListConfiguration[@id='complicationColorStyle']")
        assertEquals("custom", style.attr("defaultValue"))
        assertEquals(listOf("custom", "normal"), style.all("ListOption").map { it.attr("id") })
        val slot = face.need("Scene/ComplicationSlot[@slotId='6']")
        assertTrue(slot.need("DefaultProviderPolicy").attr("primaryProvider").endsWith(".ApexGlucoseRangeComplication"))
        val ranged = slot.need("Complication[@type='RANGED_VALUE']")
        val curve = ranged.need(".//Group[@name='progress-solid-6']//Stroke/Transform[@target='color']").attr("value")
        assertTrue("ApexGlucoseLow\") ? #FFFF4137" in curve)
        assertTrue("ApexGlucoseTarget\") ? #FF14DC6F" in curve)
        assertTrue("ApexGlucoseHigh\") ? #FFFEBA18" in curve)
        assertTrue("ApexGlucoseUnavailable\") ? #FF9E9E9E" in curve)
        val normal = ranged.need(".//Compare/Group[@name='apex-normal-palette']")
        val normalOutline = normal.need("PartDraw[@name='apex-inner-outline']/Arc/Stroke/Transform")
        assertEquals(curve, normalOutline.attr("value"))
        val valueFonts = ".//PartText//Font[.//Parameter[contains(@expression,'[COMPLICATION.TEXT]')]]"
        val normalValueFonts = normal.all(valueFonts)
        assertTrue(normalValueFonts.isNotEmpty())
        for (font in normalValueFonts) {
            val color = font.need("Transform[@target='color']").attr("value")
            assertEquals(curve.replace("ApexGlucoseTarget\") ? #FF14DC6F", "ApexGlucoseTarget\") ? #FFFFFFFF"), color)
        }
        val customValueFonts = ranged.need(".//Group[@name='apex-user-palette']").all(valueFonts)
        assertEquals(
            listOf("[CONFIGURATION.materialSubTheme.0]", "[COMPLICATION.RANGED_VALUE_COLORS]", "[CONFIGURATION.materialSubTheme.0]"),
            customValueFonts.map { it.attr("color") },
        )
        assertTrue(customValueFonts.all { it.all("Transform[@target='color']").isEmpty() })
    }

    @Test fun `the German weekday is red only in the normal date title`() {
        val date = face.need("Scene/ComplicationSlot[@slotId='4']/Complication[@type='SHORT_TEXT']")
        val mode = date.need(".//Condition[Expressions/Expression[@name='apex_normal_palette']]")
        val titleFonts = ".//PartText//Font[.//Parameter[contains(@expression,'[COMPLICATION.TITLE]')]]"
        val normal = mode.need("Compare/Group")
        val normalTitles = normal.all(titleFonts)
        assertTrue(normalTitles.isNotEmpty())
        for (font in normalTitles) {
            assertEquals("32", font.attr("size"))
            assertEquals("BOLD", font.attr("weight"))
            val color = font.need("Transform[@target='color']").attr("value")
            for (day in listOf("MON", "DIE", "MIT", "DON", "FRE", "SAM", "SON")) {
                assertTrue("[COMPLICATION.TITLE] == \"$day\"" in color)
            }
            assertTrue("? #FFFF4137" in color)
        }
        val weekdayTransforms = normal.all(".//Transform[@target='color' and contains(@value, 'FRE')]")
        assertEquals(normalTitles.size, weekdayTransforms.size)
        for (font in mode.need("Default/Group").all(titleFonts)) {
            assertEquals("[CONFIGURATION.materialSubTheme.1]", font.attr("color"))
            assertTrue(font.all("Transform[@target='color']").isEmpty())
        }
    }

    @Test fun `bottom ranged value shows only its value and trend in both palettes`() {
        val slot = face.need("Scene/ComplicationSlot[@slotId='6']/Complication[@type='RANGED_VALUE']")
        val palettes = slot.all(".//Group[@name='apex-normal-palette' or @name='apex-user-palette']")
        assertEquals(2, palettes.size)
        for (palette in palettes) {
            assertTrue(palette.all(".//PartText//Parameter[contains(@expression,'[COMPLICATION.TITLE]')]").isEmpty())
            val valueParts = palette.all(".//PartText[.//Parameter[contains(@expression,'[COMPLICATION.TEXT]')]]")
            assertTrue(valueParts.isNotEmpty())
            palette.need(".//PartImage[Image[@resource='[COMPLICATION.MONOCHROMATIC_IMAGE]']]")
            palette.need(".//Group[@name='progress-solid-6']")
        }
    }

    @Test fun `each Apex complication type chooses a complete palette before reading provider data`() {
        val face = face
        for (content in face.all("Scene/ComplicationSlot[@isCustomizable='TRUE']/Complication[@type='SHORT_TEXT' or @type='RANGED_VALUE' or @type='GOAL_PROGRESS']")) {
            val mode = content.need("Group[@name='inset-complication']/Group[@name='complication-origin']/Condition[Expressions/Expression[@name='apex_normal_palette']]")
            assertEquals("[CONFIGURATION.complicationColorStyle] == \"normal\"", mode.need("Expressions/Expression").textContent)
            val normal = mode.need("Compare/Group[@name='apex-normal-palette']")
            val custom = mode.need("Default/Group[@name='apex-user-palette']")
            assertTrue(
                normal.all(".//*[@color or @tintColor or @value]").none { node ->
                    listOf("materialAccent", "materialSubTheme", "indexInk").any { id ->
                        listOf("color", "tintColor", "value").any { node.attr(it).contains("[CONFIGURATION.$id") }
                    }
                },
            )
            assertTrue(custom.all(".//Transform[contains(@value, 'ApexGlucoseHigh') and @target='color']").isEmpty())
        }
    }

    @Test fun `Apex background patterns are white inside their original footprint`() {
        for (name in listOf("background-web", "background-target")) {
            val pattern = face.need(".//Group[@name='$name']")
            val extent = pattern.need("PartDraw/Ellipse[@width='340' and @height='340']")
            assertEquals("86", extent.attr("x"))
            assertEquals("86", extent.attr("y"))
            assertTrue(pattern.all(".//Stroke").all { it.attr("color") == "#FFFFFFFF" })
        }
    }

    @Test fun `UV marks use their own scale and leave the stepped battery profile available`() {
        val face = face
        val content = face.need("Scene/ComplicationSlot[@slotId='1']/Complication[@type='RANGED_VALUE']//Group[@name='apex-user-palette']")
        val uv = content.need(".//Group[@name='apex-uv-ticks']")
        val markers = uv.all("PartDraw[Line]")
        assertEquals(10, markers.size)
        assertEquals(2, markers.map { Math.round(length(it) * 100) }.toSet().size)
        val uvVisibility = uv.need("Transform[@target='alpha']").attr("value")
        assertTrue("UV-Index" in uvVisibility)
        assertTrue("[COMPLICATION.RANGED_VALUE_MAX] == 10 && [COMPLICATION.TITLE] == \"\"" in uvVisibility)
        assertTrue("!= \"U\"" in uvVisibility)
        assertTrue(uv.all("PartDraw/Arc").isEmpty())
        assertEquals(10, content.all(".//Group[@name='outer-upper_right-ticks']/PartDraw[Line and not(contains(@name,'local-gradient'))]").size)
    }

    @Test fun `graph uses three fixed range inks in both watchface modes`() {
        val graph = face.need("Scene/ComplicationSlot[@slotId='7']//Compare[@expression='apex_graph_bands']")
        val slices = graph.all("Group/PartImage")
        assertEquals(listOf("#FFFF4137", "#FFFFFFFF", "#FFFEBA18"), slices.map { it.attr("tintColor") })
        assertEquals(listOf("0", "-97", "-194"), slices.map { it.attr("y") })
    }

    @Test fun `ApeX popup opens with the same range colors as the small graph`() {
        val tap = face.need("Scene/ComplicationSlot[@slotId='7']//Group[@name='native-graph-popup-tap']")
        val url = "app://sugarlicious.watchface-graph/apex?color=FFFFFFFF&low=FFFF4137&high=FFFEBA18"
        val insetScale = face.need("Scene/ComplicationSlot[@slotId='7']//Group[@name='inset-complication']/Transform[@target='scaleX']").attr("value")
        assertEquals("($insetScale) != 1", tap.need("Condition/Expressions/Expression[@name='apex_graph_popup_inset']").textContent)
        assertEquals("$url&inset=1", tap.need("Condition/Compare[@expression='apex_graph_popup_inset']/PartDraw/Launch").attr("target"))
        assertEquals(url, tap.need("Condition/Default/PartDraw/Launch").attr("target"))
    }

    private fun length(tick: Element): Double {
        val line = tick.need("Line")
        return hypot(
            line.attr("endX").toDouble() - line.attr("startX").toDouble(),
            line.attr("endY").toDouble() - line.attr("startY").toDouble(),
        )
    }
}
