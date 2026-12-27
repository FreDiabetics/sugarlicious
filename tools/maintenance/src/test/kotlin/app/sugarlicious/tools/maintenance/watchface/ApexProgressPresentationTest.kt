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

    @Test fun `weather icons follow the selected accent and preserve untinted provider pixels`() {
        val face = face
        for (name in listOf("apex-normal-palette", "apex-provider-palette")) {
            val palettes = face.all("Scene/ComplicationSlot/Complication[@type='SHORT_TEXT']//Group[@name='$name']")
            assertEquals(7, palettes.size)
            for (palette in palettes) {
                val weather = palette.need("Condition[Expressions/Expression[@name='apex_weather_provider_icon']]")
                val gate = weather.need("Expressions/Expression").textContent
                for (label in listOf("Wetter", "Weather", "°", "°C", "°F")) {
                    assertContains(gate, "\"$label\"")
                }
                val accent = weather.need("Compare/Condition")
                assertEquals("[REFERENCE.apexEditorAccent] != #FF000000", accent.need("Expressions/Expression").textContent)
                val regular = weather.need("Default/PartImage")
                val tinted = accent.need("Compare/PartImage")
                val fallback = accent.need("Default/PartImage")
                for (icon in listOf(tinted, fallback, regular)) {
                    assertEquals("[COMPLICATION.MONOCHROMATIC_IMAGE]", icon.need("Image").attr("resource"))
                    assertEquals(regular.all("Variant[@mode='AMBIENT']").map { it.attr("value") }, icon.all("Variant[@mode='AMBIENT']").map { it.attr("value") })
                }
                if (name == "apex-provider-palette") {
                    for (icon in listOf(tinted, fallback)) {
                        assertTrue(icon.attr("tintColor").isEmpty())
                        assertTrue(icon.all("Transform[@target='tintColor']").isEmpty())
                    }
                } else {
                    assertEquals("[REFERENCE.apexEditorAccent]", tinted.attr("tintColor"))
                    val fallbackInk = fallback.need("Transform[@target='tintColor']").attr("value")
                    assertContains(fallbackInk, "[REFERENCE.apexReferencePaintMode]")
                    assertContains(fallbackInk, "#FFFFFFFF")
                }
                assertTrue("WEATHER.CONDITION" !in regular.need("Transform[@target='tintColor']").attr("value"))
            }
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
            assertEquals(6, outlines.size)
            for (type in listOf("SHORT_TEXT", "RANGED_VALUE")) {
                assertEquals(3, slot.all("Complication[@type='$type']//PartDraw[@name='apex-inner-outline']/Arc").size)
            }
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

    @Test fun `signed delta ticks share a center and extend dynamically around the active reading`() {
        val inactive = face.need("Scene//Group[@name='outer-upper_left-delta-scale']")
        val inactiveMarkers = inactive.all("PartDraw[Line]")
        assertEquals(13, inactiveMarkers.size)
        inactiveMarkers.forEach { assertEquals(10.24, length(it), 0.001) }
        val groups = face.all("Scene/ComplicationSlot[@slotId='10']//Group[starts-with(@name,'outer-upper_left') and PartDraw/Line]")
        assertEquals(6, groups.size)
        for (group in groups) {
            val markers = (0..12).map { group.need(".//PartDraw[@name='delta-tick-$it']") }
            val zero = group.need(".//PartDraw[@name='delta-zero-highlight']")
            assertTrue(zero.need("Transform[@target='alpha']").attr("value").endsWith("== 0 ? 255 : 0"))
            assertTrue(markers[6].need("Transform[@target='alpha']").attr("value").endsWith("!= 0 ? 255 : 0"))
            for (axis in listOf("startX", "startY", "endX", "endY")) {
                assertEquals(markers[6].need("Line").attr(axis).toDouble(), zero.need("Line").attr(axis).toDouble(), 0.001)
            }
            for (marker in markers + zero) {
                assertEquals(10.24, length(marker), 0.001)
                val overlay = group.need("PartDraw[@name='${marker.attr("name")}-local-gradient']")
                assertEquals(length(marker), length(overlay), 0.001)
                if (group.attr("name").endsWith("-cgm-ticks")) {
                    assertDynamicTickLength(marker)
                    assertDynamicTickLength(overlay)
                }
            }
            for (step in 1..6) {
                assertContains(markers[6 - step].need("Transform[@target='alpha']").attr("value"), "<=")
                assertContains(markers[6 + step].need("Transform[@target='alpha']").attr("value"), ">=")
            }
        }
    }

    @Test fun `battery and steps use ten ticks with a long active mark and shorter neighbors`() {
        val groups = face.all("Scene/ComplicationSlot[@slotId='1']/Complication//Group[@name='outer-upper_right-ticks']")
        assertEquals(6, groups.size)
        for (group in groups) {
            for (index in 0..9) {
                val tick = group.need(".//PartDraw[@name='tick-$index']")
                assertDynamicTickLength(tick)
                val expression = tick.need("Line/Transform[@target='startX']").attr("value")
                assertContains(expression, "== ${index + 1})")
                assertContains(expression, "- ${index + 1}) <= 1")
                assertDynamicTickLength(group.need("PartDraw[@name='tick-$index-local-gradient']"))
            }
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

    @Test fun `ApeX provider colors track the glucose state while editor palettes retain their own outlines`() {
        val face = face
        val style = face.need("UserConfigurations/ListConfiguration[@id='complicationColorStyle']")
        assertEquals("custom", style.attr("defaultValue"))
        assertEquals(listOf("black", "normal", "metallic", "custom"), style.all("ListOption").map { it.attr("id") })
        val slot = face.need("Scene/ComplicationSlot[@slotId='6']")
        assertTrue(slot.need("DefaultProviderPolicy").attr("primaryProvider").endsWith(".ApexGlucoseRangeComplication"))
        val ranged = slot.need("Complication[@type='RANGED_VALUE']")
        val provider = ranged.need(".//Compare/Group[@name='apex-provider-palette']")
        val curve = paintExpression(face, provider.need(".//Group[@name='progress-solid-6']//Stroke"))
        for ((state, color) in mapOf("Low" to "#FFFF3931", "Target" to "#FF26DF66", "High" to "#FFFFB901", "Unavailable" to "#FF9E9E9E")) {
            assertContains(curve, "ApexGlucose$state\") ? $color")
        }
        assertEquals("#FFFFFFFF", provider.need("PartDraw[@name='apex-inner-outline']/Arc/Stroke").attr("color"))
        val valueFonts = ".//PartText//Font[.//Parameter[contains(@expression,'[COMPLICATION.TEXT]')]]"
        val providerFonts = provider.all(valueFonts)
        assertEquals(3, providerFonts.size)
        for (font in providerFonts) {
            assertContains(paintExpression(face, font), "subText([COMPLICATION.TITLE], 0, 11) == \"ApexGlucose\") ? (#FFFFFFFF)")
        }
        for (name in listOf("apex-normal-palette", "apex-user-palette")) {
            val palette = ranged.need(".//Group[@name='$name']")
            val outline = palette.need("PartDraw[@name='apex-inner-outline']/Arc/Stroke/Transform").attr("value")
            assertContains(outline, "[REFERENCE.apexGraphOutline]")
            assertContains(outline, "[REFERENCE.apexEditorAccent]")
            val accent = paintExpression(face, palette.need(".//Group[@name='progress-solid-6']//Stroke"))
            assertContains(accent, "ApexGlucose")
            assertContains(accent, "[REFERENCE.apexAmoledDetailInk1]")
            assertContains(accent, "[REFERENCE.apexInnerReferenceIcon]")
            assertEquals(3, palette.all(valueFonts).size)
        }
        val customValueFonts = ranged.need(".//Group[@name='apex-user-palette']").all(valueFonts)
        assertEquals(
            listOf("[REFERENCE.apexAmoledDetailInk0]", "[COMPLICATION.RANGED_VALUE_COLORS]", "[REFERENCE.apexAmoledDetailInk0]"),
            customValueFonts.map { it.attr("color") },
        )
        for (font in customValueFonts) {
            assertContains(font.need("Transform[@target='color']").attr("value"), "[REFERENCE.apexEditorAccent]")
        }
    }

    @Test fun `weekday titles use the provider red or editor theme in each palette`() {
        val face = face
        val date = face.need("Scene/ComplicationSlot[@slotId='4']/Complication[@type='SHORT_TEXT']")
        val titleFonts = ".//PartText//Font[.//Parameter[contains(@expression,'[COMPLICATION.TITLE]')]]"
        val days = listOf("MON", "DIE", "MIT", "DON", "FRE", "SAM", "SON", "TUE", "WED", "THU", "FRI", "SAT", "SUN")
        for (name in listOf("apex-provider-palette", "apex-normal-palette", "apex-user-palette")) {
            val fonts = date.need(".//Group[@name='$name']").all(titleFonts)
            assertEquals(2, fonts.size)
            for (font in fonts) {
                assertEquals("32", font.attr("size"))
                assertEquals("BOLD", font.attr("weight"))
                if (name == "apex-user-palette") {
                    assertEquals("[REFERENCE.apexAmoledDetailInk1]", font.attr("color"))
                    assertContains(font.need("Transform[@target='color']").attr("value"), "[REFERENCE.apexAmoledDetailInk1]")
                } else {
                    val color = paintExpression(face, font)
                    for (day in days) assertContains(color, "[COMPLICATION.TITLE] == \"$day\"")
                    if (name == "apex-provider-palette") {
                        assertContains(color, "? #FFFF4137")
                    } else {
                        assertContains(color, "[REFERENCE.apexAmoledDetailAccent]")
                    }
                }
            }
        }
    }

    @Test fun `bottom ranged value shows only its value and trend in all palettes`() {
        val slot = face.need("Scene/ComplicationSlot[@slotId='6']/Complication[@type='RANGED_VALUE']")
        val palettes = slot.all(".//Group[@name='apex-normal-palette' or @name='apex-user-palette' or @name='apex-provider-palette']")
        assertEquals(3, palettes.size)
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
        val contents = face.all("Scene/ComplicationSlot[@isCustomizable='TRUE']/Complication[@type='SHORT_TEXT' or @type='RANGED_VALUE' or @type='GOAL_PROGRESS']")
        assertEquals(15, contents.size)
        for (content in contents) {
            val mode = content.need("Group[@name='inset-complication']/Group[@name='complication-origin']/Condition[Expressions/Expression[@name='apex_normal_palette']]")
            assertEquals(listOf("apex_provider_palette", "apex_normal_palette"), mode.all("Compare").map { it.attr("expression") })
            assertEquals("!([CONFIGURATION.complicationColorStyle] == \"metallic\")", mode.need("Expressions/Expression[@name='apex_normal_palette']").textContent)
            val gate = mode.need("Expressions/Expression[@name='apex_provider_palette']").textContent
            for (option in listOf("normal", "metallic", "custom")) assertContains(gate, "[CONFIGURATION.complicationColorStyle] == \"$option\"")
            for (color in listOf("#FF46DF7A", "#FFB6C620", "#FF000000", "#FFFF4137")) assertContains(gate, color)
            val provider = mode.need("Compare[@expression='apex_provider_palette']/Group[@name='apex-provider-palette']")
            val normal = mode.need("Compare[@expression='apex_normal_palette']/Group[@name='apex-normal-palette']")
            val custom = mode.need("Default/Group[@name='apex-user-palette']")
            for (palette in listOf(provider, normal, custom)) {
                assertTrue(palette.all(".//PartText//Parameter[contains(@expression,'[COMPLICATION.TEXT]')]").isNotEmpty())
                assertTrue(palette.all(".//PartImage[Image/@resource='[COMPLICATION.MONOCHROMATIC_IMAGE]']").isNotEmpty())
            }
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
        markers.forEachIndexed { index, tick ->
            assertDynamicTickLength(tick)
            assertContains(tick.need("Transform[@target='alpha']").attr("value"), "== ${9 - index} ? 255 : 152")
        }
        val uvVisibility = uv.need("Transform[@target='alpha']").attr("value")
        assertTrue("UV-Index" in uvVisibility)
        assertTrue("[COMPLICATION.RANGED_VALUE_MAX] == 10 && [COMPLICATION.TITLE] == \"\"" in uvVisibility)
        assertTrue("!= \"U\"" in uvVisibility)
        assertTrue(uv.all("PartDraw/Arc").isEmpty())
        assertEquals(10, content.all(".//Group[@name='outer-upper_right-ticks']/PartDraw[Line and not(contains(@name,'local-gradient'))]").size)
    }

    @Test fun `graph slices keep the three provider colors and accept the selected range ink`() {
        val face = face
        val graph = face.need("Scene/ComplicationSlot[@slotId='7']//Compare[@expression='apex_graph_bands']")
        val slices = graph.all("Group/PartImage")
        assertEquals(listOf("#FFFF4137", "#FFFFFFFF", "#FFFEBA18"), slices.map { it.attr("tintColor") })
        assertEquals(listOf("0", "-89", "-178"), slices.map { it.attr("y") })
        assertEquals(listOf("267", "267", "267"), slices.map { it.attr("height") })
        assertTrue(slices[1].all("Transform[@target='tintColor']").isEmpty())
        for (slice in listOf(slices.first(), slices.last())) {
            assertEquals("[REFERENCE.apexGraphRangeInk] == #00000000 ? ${slice.attr("tintColor")} : [REFERENCE.apexGraphRangeInk]", slice.need("Transform[@target='tintColor']").attr("value"))
        }
        assertEquals(1, face.all("Scene//Reference[@name='apexGraphRangeInk']").size)
    }

    @Test fun `ApeX popup opens with the same range colors as the small graph`() {
        val face = face
        val tap = face.need("Scene/ComplicationSlot[@slotId='7']//Group[@name='native-graph-popup-tap']")
        val url = "app://sugarlicious.watchface-graph/apex?color=FFFFFFFF&low=FFFF4137&high=FFFEBA18&outline=FFFFFFFF&background=FF252525"
        val insetScale = face.need("Scene/ComplicationSlot[@slotId='7']//Group[@name='inset-complication']/Transform[@target='scaleX']").attr("value")
        assertEquals("($insetScale) != 1", tap.need("Condition/Expressions/Expression[@name='apex_graph_popup_inset']").textContent)
        val inset = tap.need("Condition/Compare[@expression='apex_graph_popup_inset']/Condition")
        val regular = tap.need("Condition/Default/Condition")
        assertEquals("$url&inset=1", inset.need("Default/PartDraw/Launch").attr("target"))
        assertEquals(url, regular.need("Default/PartDraw/Launch").attr("target"))
        val choices = regular.all("Compare")
        assertEquals(147, choices.size)
        assertEquals(choices.map { it.attr("expression") }, inset.all("Compare").map { it.attr("expression") })
        val rangeInk = graphInkExpression(face, "apexGraphRangeInk")
        val outlineInk = graphInkExpression(face, "apexGraphOutline")
        for ((choice, insetChoice) in choices.zip(inset.all("Compare"))) {
            val key = choice.attr("expression")
            val condition = regular.need("Expressions/Expression[@name='$key']").textContent
            assertEquals(condition, inset.need("Expressions/Expression[@name='$key']").textContent)
            val target = choice.need("PartDraw/Launch").attr("target")
            assertEquals("$target&inset=1", insetChoice.need("PartDraw/Launch").attr("target"))
            val range = graphInkFor(rangeInk, condition, "00000000")
            val outline = graphInkFor(outlineInk, condition, "FFFFFFFF")
            val low = if (range == "00000000") "FFFF4137" else range
            val high = if (range == "00000000") "FFFEBA18" else range
            assertEquals(
                "app://sugarlicious.watchface-graph/apex?color=FFFFFFFF&low=$low&high=$high&outline=$outline&background=FF252525",
                target,
                key,
            )
        }
    }

    private fun graphInkExpression(face: Element, name: String): String =
        face.need("Scene//Reference[@name='$name']/../Transform[@target='tintColor']").attr("value")

    private fun graphInkFor(expression: String, condition: String, fallback: String): String {
        // Several preset conditions can share a single color branch.
        val branch = "($condition)"
        if (branch !in expression) {
            assertContains(expression, ": (#$fallback)")
            return fallback
        }
        val value = expression.substringAfter(branch).substringAfter("? #").take(8)
        assertTrue(value.matches(Regex("[A-F0-9]{8}")), condition)
        return value
    }

    private fun paintExpression(face: Element, element: Element): String {
        val reference =
            element
                .need("Transform[@target='color']")
                .attr("value")
                .removePrefix("[REFERENCE.")
                .removeSuffix("]")
        val paint = face.need("Scene//Reference[@name='$reference']")
        return paint.need("../Transform[@target='${paint.attr("source")}']").attr("value")
    }

    private fun assertDynamicTickLength(tick: Element) {
        val line = tick.need("Line")
        val coordinates =
            listOf("startX", "startY").map { axis ->
                val expression = line.need("Transform[@target='$axis']").attr("value")
                val positions = Regex("""(?:\? |: )(-?\d+\.\d+)""").findAll(expression).map { it.groupValues[1].toDouble() }.toList()
                assertEquals(3, positions.size)
                positions
            }
        val lengths =
            coordinates[0].zip(coordinates[1]).map { (x, y) ->
                hypot(line.attr("endX").toDouble() - x, line.attr("endY").toDouble() - y)
            }
        assertEquals(18.396, lengths[0], 0.001)
        assertEquals((lengths.first() + lengths.last()) / 2, lengths[1], 0.001)
        assertEquals(10.24, lengths[2], 0.001)
        assertEquals(length(tick), lengths[2], 0.001)
    }

    private fun length(tick: Element): Double {
        val line = tick.need("Line")
        return hypot(
            line.attr("endX").toDouble() - line.attr("startX").toDouble(),
            line.attr("endY").toDouble() - line.attr("startY").toDouble(),
        )
    }
}
