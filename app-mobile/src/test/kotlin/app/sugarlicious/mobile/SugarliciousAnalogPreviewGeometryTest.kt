package app.sugarlicious.mobile

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.w3c.dom.Element
import java.io.File
import javax.xml.parsers.DocumentBuilderFactory

/** Expectations measured independently from the pinned original 450px WFS. */
class SugarliciousAnalogPreviewGeometryTest {
    private val outerPositions = listOf("upper_left", "upper_right", "lower_right", "lower_left")
    private val outerSlotIds = listOf("10", "1", "11", "3")

    @Test fun `selected Apex graph remains available in ambient without a frozen empty frame`() {
        val graph = slot("7")
        val ambient = graph.getElementsByTagName("Variant").item(0) as Element
        assertTrue(ambient.getAttribute("value").toInt() > 0)
        val small =
            (0 until graph.getElementsByTagName("Complication").length)
                .map { graph.getElementsByTagName("Complication").item(it) as Element }
                .single { it.getAttribute("type") == "LONG_TEXT" }
        val graphArtwork = small.nodes("Group").filter { it.getAttribute("name") in setOf("graph-cap-ink", "graph-range-ink") }
        assertEquals(2, graphArtwork.size)
        assertTrue(graphArtwork.flatMap { it.nodes("Variant") }.all { it.getAttribute("value").toInt() > 0 })
        val tap = small.nodes("Group").single { it.getAttribute("name") == "native-graph-popup-tap" }
        val tapAmbient = tap.nodes("Variant").single()
        assertEquals("AMBIENT", tapAmbient.getAttribute("mode"))
        assertEquals("0", tapAmbient.getAttribute("value"))
    }

    @Test fun `default configuration matches the captured Apex template`() {
        val root = document()
        val configs = root.documentElement.nodes("UserConfigurations").single()
        val expected =
            mapOf("materialAccent" to "37", "materialSubTheme" to "61", "handStyle" to "1", "secondStyle" to "1", "progressGradient" to "FALSE") +
                outerPositions.associate { "outer_progress_$it" to "indicator" }
        val definitions = configs.children().filter { it.hasAttribute("id") }
        expected.forEach { (id, value) ->
            assertEquals(id, value, definitions.single { it.getAttribute("id") == id }.getAttribute("defaultValue"))
        }
    }

    @Test
    fun `only glucose ranged value text consumes the provider color hint`() {
        val root = document().documentElement
        val colored = root.nodes("Font").filter { it.getAttribute("color") == "[COMPLICATION.RANGED_VALUE_COLORS]" }
        assertTrue("number must consume the Wear color hint", colored.isNotEmpty())
        colored.forEach { font ->
            val parameter = font.nodes("Parameter").single().getAttribute("expression")
            assertTrue(parameter == "[COMPLICATION.TEXT]" || parameter.contains("Signalverlust"))
            val branches = generateSequence(font.parentNode) { it.parentNode }.filterIsInstance<Element>().filter { it.tagName == "Compare" }
            val expression =
                branches.joinToString(" ") { branch ->
                    val condition = branch.parentNode as Element
                    condition.nodes("Expression").single { it.getAttribute("name") == branch.getAttribute("expression") }.textContent
                }
            assertTrue(expression.contains("[COMPLICATION.RANGED_VALUE_MIN] == 40"))
            assertTrue(expression.contains("[COMPLICATION.RANGED_VALUE_MAX] == 260"))
        }
        (root.nodes("Stroke") + root.nodes("PartImage")).forEach { artwork ->
            assertFalse(artwork.getAttribute("color").contains("RANGED_VALUE_COLORS"))
            assertFalse(artwork.getAttribute("tintColor").contains("RANGED_VALUE_COLORS"))
        }
    }

    @Test
    fun `center progress switches between gradient and solid and outer gradients have their own overlay`() {
        (4..6).forEach { id ->
            val groups = ranged(id.toString()).nodes("Group")
            listOf("gradient" to "255 : 0", "solid" to "0 : 255").forEach { (mode, alpha) ->
                val group = groups.single { it.getAttribute("name") == "progress-$mode-$id" }
                val visibility = group.children().first().getAttribute("value")
                assertTrue(visibility.contains("[CONFIGURATION.progressGradient]"))
                assertTrue(visibility.endsWith(alpha))
                assertEquals(if (mode == "gradient") 1 else 0, group.nodes("SweepGradient").size)
            }
        }
        outerPositions.forEachIndexed { index, position ->
            val gap = progressGroup(index, "gap")
            val layer = gap.nodes("PartDraw").single { it.getAttribute("name") == "filled-progress-local-gradient" }
            assertTrue(layer.nodes("Transform").any { it.getAttribute("target") == "alpha" && it.getAttribute("value").contains("CONFIGURATION.progressGradient") })
            assertTrue(
                gap
                    .children()
                    .first()
                    .getAttribute("value")
                    .contains("CONFIGURATION.outer_progress_$position"),
            )
        }
    }

    @Test
    fun `hand switching never registers nested configuration listeners in DeviceVendor editor`() {
        val groups = document().getElementsByTagName("Group")
        val hands = (0 until groups.length).map { groups.item(it) as Element }.single { it.getAttribute("name") == "hands-and-indicators" }
        assertEquals("switch visibility without rebuilding the editor listener map", 0, hands.getElementsByTagName("ListConfiguration").length)
        assertEquals(18, hands.getElementsByTagName("HourHand").length)
        assertEquals(18, hands.getElementsByTagName("MinuteHand").length)
        assertEquals(32, hands.getElementsByTagName("SecondHand").length)
    }

    @Test
    fun `smooth seconds follow the device refresh rate for all hand sets`() {
        val sweeps = document().getElementsByTagName("Sweep")
        assertEquals(32, sweeps.length)
        (0 until sweeps.length).forEach { assertEquals("SYNC_TO_DEVICE", (sweeps.item(it) as Element).getAttribute("frequency")) }
    }

    @Test
    fun `point mode shows the full bar under a hollow black contour`() {
        outerPositions.indices.forEach { index ->
            val indicator = progressGroup(index, "indicator")
            val bar =
                indicator
                    .nodes("PartDraw")
                    .single { it.getAttribute("name") == "full-progress-bar" }
                    .nodes("Arc")
                    .single()
            assertEquals(48.0, bar.getAttribute("endAngle").toDouble() - bar.getAttribute("startAngle").toDouble(), .01)
            assertTrue(bar.nodes("Transform").none { it.getAttribute("target") in setOf("startAngle", "endAngle") })
            val marker = indicator.nodes("Ellipse").single()
            assertTrue(marker.nodes("Fill").isEmpty())
            assertEquals("#FF000000", marker.nodes("Stroke").single().getAttribute("color"))
            assertEquals(setOf("x", "y", "color"), marker.nodes("Transform").map { it.getAttribute("target") }.toSet())
        }
        (4..6).forEach { id -> assertTrue(ranged(id.toString()).nodes("PartDraw").none { it.getAttribute("name") == "value-indicator" }) }
    }

    @Test
    fun `point indicator inner diameter stays close to the track thickness in every outer slot`() {
        outerPositions.indices.forEach { index ->
            val circle = progressGroup(index, "indicator").nodes("Ellipse").single()
            val stroke = circle.nodes("Stroke").single()
            val thickness =
                sourceArcs(index.toString())
                    .first()
                    .nodes("Stroke")
                    .single()
                    .getAttribute("thickness")
                    .toDouble()
            assertEquals(4.964, stroke.getAttribute("thickness").toDouble(), .0001)
            assertEquals(20.984, circle.getAttribute("width").toDouble(), .0001)
            assertEquals(circle.getAttribute("width"), circle.getAttribute("height"))
            val inside = circle.getAttribute("width").toDouble() - stroke.getAttribute("thickness").toDouble()
            assertEquals(thickness, inside, 1.1)
            assertEquals("#FF000000", stroke.getAttribute("color"))
        }
    }

    @Test
    fun `only image graph receives a pattern knockout behind its transparent artwork`() {
        val content = slot("7").nodes("Complication").single { it.getAttribute("type") == "LONG_TEXT" }
        val group = content.nodes("Group").single { it.getAttribute("name") == "graph-clipped-content" }
        val mask = group.nodes("PartImage").single { it.getAttribute("renderMode") == "MASK" }
        assertEquals("apex_graph_panel", mask.nodes("Image").single().getAttribute("resource"))
        val capInk = group.nodes("Group").single { it.getAttribute("name") == "graph-cap-ink" }
        assertTrue(capInk.nodes("PartImage").isNotEmpty())
        assertEquals("[COMPLICATION.MONOCHROMATIC_IMAGE]", capInk.nodes("Image").single().getAttribute("resource"))
        val rangeInk = group.nodes("Group").single { it.getAttribute("name") == "graph-range-ink" }
        assertEquals("[COMPLICATION.SMALL_IMAGE]", rangeInk.nodes("Image").single().getAttribute("resource"))
        (0..6).forEach { id -> assertTrue(slot(id.toString()).nodes("Image").none { it.getAttribute("resource") == "apex_graph_panel" }) }
    }

    @Test
    fun `lower left text matches the opposite outer complication in each supported text format`() {
        listOf("SHORT_TEXT", "RANGED_VALUE").forEach { type ->
            fun fonts(id: String): Set<String> {
                val variants = slot(id).getElementsByTagName("Complication")
                val variant = (0 until variants.length).map { variants.item(it) as Element }.single { it.getAttribute("type") == type }
                val fonts = variant.getElementsByTagName("Font")
                return (0 until fonts.length).map { (fonts.item(it) as Element).getAttribute("size") }.toSet()
            }
            assertEquals("outer lower left must not use a smaller font", fonts("2"), fonts("3"))
        }
    }

    @Test
    fun `outer therapy labels also retain signed values with one decimal and generic fallback`() {
        (0..3).forEach { id ->
            val parameters = slot(id.toString()).getElementsByTagName("Parameter")
            val expressions = (0 until parameters.length).map { (parameters.item(it) as Element).getAttribute("expression") }
            assertTrue("slot $id needs the same IOB precision as the center", expressions.any { it.contains("numberFormat(\"#.#\"") })
            assertTrue(expressions.contains("[COMPLICATION.TEXT]"))
        }
    }

    @Test
    fun `Apex upper content is a fixed graph without Arc alternatives`() {
        val graph = slot("7")
        assertEquals("FALSE", graph.getAttribute("isCustomizable"))
        assertEquals("LONG_TEXT EMPTY", graph.getAttribute("supportedTypes"))
        val groups = document().getElementsByTagName("Group")
        val names = (0 until groups.length).map { (groups.item(it) as Element).getAttribute("name") }
        assertTrue(names.none { it.startsWith("weekday-") || it in setOf("original-weekdays-date", "date-icon-only") })
        assertEquals(8, document().getElementsByTagName("Scene").item(0).let { (it as Element).nodes("ComplicationSlot").size })
    }

    @Test
    fun `upper alternative renders provider title text image and real ranged progress`() {
        val graph = slot("7")
        assertEquals(setOf("LONG_TEXT", "EMPTY"), graph.nodes("Complication").map { it.getAttribute("type") }.toSet())
        assertEquals("app.sugarlicious/app.sugarlicious.complications.NativeApexGraphComplication", graph.nodes("DefaultProviderPolicy").single().getAttribute("primaryProvider"))
        val configs = document().getElementsByTagName("UserConfigurations").item(0) as Element
        val ids = (0 until configs.childNodes.length).mapNotNull { configs.childNodes.item(it) as? Element }.map { it.getAttribute("id") }
        assertFalse(ids.any { it in setOf("upperMode", "arcContent", "weatherLaunch") })
        assertTrue(graph.nodes("Reference").any { it.getAttribute("name") == "nativeHandsOpacity" })
    }

    @Test
    fun `both native color menus expose every measured reference palette within platform limit`() {
        val configs = document().getElementsByTagName("ColorConfiguration")
        listOf("materialAccent", "materialSubTheme").forEach { id ->
            val config = (0 until configs.length).map { configs.item(it) as Element }.single { it.getAttribute("id") == id }
            val options = config.nodes("ColorOption")
            assertEquals(if (id == "materialAccent") 80 else 78, options.size)
            assertEquals(options.size, options.map { it.getAttribute("id") }.toSet().size)
            assertTrue(options.all { it.getAttribute("colors").split(" ").size == 3 })
            val white =
                options
                    .single { it.getAttribute("id") == "999" }
                    .getAttribute("colors")
                    .split(" ")
                    .take(3)
            assertEquals(listOf("#FFFFFFFF", "#FFFFFFFF", "#FFFFFFFF"), white)
            val orange =
                options
                    .single { it.getAttribute("id") == "37" }
                    .getAttribute("colors")
                    .split(" ")
                    .take(3)
            assertEquals(listOf("#FFFFCCB1", "#FFFF935C", "#FFFF5F0D"), orange)
            assertFalse(options.any { it.getAttribute("id") == "537" })
        }
    }

    @Test
    fun `minute markers reuse measured dial gaps rather than drawing over wide hour numerals`() {
        val groups = document().getElementsByTagName("Group")
        val dots = (0 until groups.length).map { groups.item(it) as Element }.single { it.getAttribute("name") == "minute-dots" }
        assertEquals(48, dots.getElementsByTagName("Ellipse").length)
    }

    @Test
    fun `short text uses vivid theme tone while bottom trend uses title accent`() {
        (0..3).forEach { id ->
            val variants = slot(id.toString()).getElementsByTagName("Complication")
            val short = (0 until variants.length).map { variants.item(it) as Element }.single { it.getAttribute("type") == "SHORT_TEXT" }.userPalette()
            assertEquals("[REFERENCE.apexComplicationInk2]", (short.getElementsByTagName("Font").item(0) as Element).getAttribute("color"))
        }
        assertEquals("[REFERENCE.apexAmoledDetailInk1]", (ranged("6").getElementsByTagName("PartImage").item(0) as Element).getAttribute("tintColor"))
    }

    @Test
    fun `ambient retains only lower glucose and fixed graph`() {
        (0..6).forEach { id ->
            val node = slot(id.toString())
            assertEquals("#FFFFFFFF", node.getAttribute("tintColor"))
            val ambient = node.nodes("Variant").first { it.getAttribute("mode") == "AMBIENT" && it.getAttribute("target") == "alpha" }
            assertEquals(if (id == 6) "160" else "0", ambient.getAttribute("value"))
        }
        val source = repoFile("watchfaces/sugarlicious-analog/src/main/res/raw/watchface.xml").readText()
        assertFalse(source.contains("CONFIGURATION.nightMode"))
        assertFalse(source.contains("CONFIGURATION.aodStyle"))
    }

    @Test
    fun `opaque decoration cleanup follows graph and precedes clinical ink`() {
        val root = document()
        val cleanup = root.getElementsByTagName("PartDraw").let { nodes -> (0 until nodes.length).map { nodes.item(it) as Element }.single { it.getAttribute("name") == "erase-baked-circles" } }
        assertTrue(generateSequence(cleanup.parentNode) { it.parentNode }.any { it.nodeName == "Scene" })
        assertEquals(3, cleanup.nodes("Ellipse").size)
        assertTrue(cleanup.nodes("Variant").any { it.getAttribute("mode") == "AMBIENT" && it.getAttribute("value") == "0" })
        val graph = root.getElementsByTagName("ComplicationSlot").let { nodes -> (0 until nodes.length).map { nodes.item(it) as Element }.single { it.getAttribute("slotId") == "7" && it.parentNode.nodeName == "Scene" } }
        assertTrue(graph.compareDocumentPosition(cleanup).toInt() and 4 != 0)
        val clinical = root.getElementsByTagName("ComplicationSlot").let { nodes -> (0 until nodes.length).map { nodes.item(it) as Element }.single { it.getAttribute("slotId") == "4" && it.parentNode.nodeName == "Scene" } }
        assertTrue(cleanup.compareDocumentPosition(clinical).toInt() and 4 != 0)
    }

    @Test
    fun `reference decoration exposes native options without creating new complication slots`() {
        val root = document()
        val user = root.getElementsByTagName("UserConfigurations").item(0) as Element
        val ids = (0 until user.childNodes.length).mapNotNull { user.childNodes.item(it) as? Element }.map { it.getAttribute("id") }.filter(String::isNotEmpty)
        assertEquals(
            setOf("indexStyle", "handStyle", "secondStyle", "materialAccent", "materialSubTheme", "backgroundPattern", "indexInk", "progressGradient", "complicationColorStyle", "outerIndexBrightness", "outerIndexRing", "hourMinuteColor", "solidAccent", "blackAccent", "metallicAccent") +
                outerPositions.map { "outer_progress_$it" },
            ids.toSet(),
        )
        assertEquals(8, (root.getElementsByTagName("Scene").item(0) as Element).nodes("ComplicationSlot").size)
        val source = repoFile("watchfaces/sugarlicious-analog/src/main/res/raw/watchface.xml").readText()
        listOf("nightMode", "aodStyle", "minuteMarkers", "showAmPm", "unreadIndicator", "dialTheme").forEach { assertFalse(source.contains("CONFIGURATION.$it")) }
    }

    @Test
    fun `outer short text uses native provider images instead of unsupported inline resources`() {
        listOf("0", "1", "2", "3").forEach { id ->
            val variants = slot(id).getElementsByTagName("Complication")
            val short = (0 until variants.length).map { variants.item(it) as Element }.single { it.getAttribute("type") == "SHORT_TEXT" }
            assertEquals(0, short.getElementsByTagName("InlineImage").length)
            assertEquals("[COMPLICATION.MONOCHROMATIC_IMAGE]", (short.getElementsByTagName("Image").item(0) as Element).getAttribute("resource"))
        }
    }

    @Test
    fun `reference orange has distinct value title track and vivid end colors`() {
        val configs = document().getElementsByTagName("ColorConfiguration")
        listOf("materialAccent", "materialSubTheme").forEach { id ->
            val config = (0 until configs.length).map { configs.item(it) as Element }.single { it.getAttribute("id") == id }
            val options = config.getElementsByTagName("ColorOption")
            val orange = (0 until options.length).map { options.item(it) as Element }.singleOrNull { it.getAttribute("id") == "37" }
            assertTrue("measured reference palette missing", orange != null)
            assertEquals(
                "#FFFFCCB1 #FFFF935C #FFFF5F0D",
                orange!!
                    .getAttribute("colors")
                    .split(" ")
                    .take(3)
                    .joinToString(" "),
            )
        }
    }

    @Test
    fun `unit spacing uses a thin space instead of a full word space`() {
        val templates = slot("4").getElementsByTagName("Template")
        val units = (0 until templates.length).map { templates.item(it) as Element }.filter { it.getElementsByTagName("Parameter").length == 2 }
        assertTrue(units.isNotEmpty())
        units.forEach { assertTrue(it.textContent.startsWith("%s\u2009%s")) }
    }

    @Test
    fun `bottom icon grows while all three contours use the dark subtheme track`() {
        val images = ranged("6").getElementsByTagName("PartImage")
        val icon = images.item(0) as Element
        near(26.0, icon, "width")
        near(26.0, icon, "height")
        near(117.0, icon, "y")
        val draws = document().getElementsByTagName("PartDraw")
        (0 until draws.length).map { draws.item(it) as Element }.filter { it.getAttribute("name").endsWith("-contour") }.forEach {
            assertEquals("55", it.getAttribute("alpha"))
            assertEquals("[REFERENCE.apexAmoledDetailInk1]", (it.getElementsByTagName("Stroke").item(0) as Element).getAttribute("color"))
        }
    }

    @Test
    fun `marker endpoint is longer and lower left text grows away from progress`() {
        val lines = progressGroup(1, "ticks").nodes("Line")
        val first = lines.first { it.nodes("Stroke").isNotEmpty() }

        fun length(line: Element): Double =
            kotlin.math.hypot(
                line.getAttribute("endX").toDouble() - line.getAttribute("startX").toDouble(),
                line.getAttribute("endY").toDouble() - line.getAttribute("startY").toDouble(),
            )
        assertTrue(lines.maxOf(::length) > lines.minOf(::length))
        assertTrue(
            first
                .nodes("Stroke")
                .single()
                .getAttribute("thickness")
                .toFloat() >= 5f,
        )
        val types = slot("3").getElementsByTagName("Complication")
        val range = (0 until types.length).map { types.item(it) as Element }.single { it.getAttribute("type") == "RANGED_VALUE" }
        val text = range.getElementsByTagName("TextCircular").item(0) as Element
        assertEquals("END", text.getAttribute("align"))
        near(253.0, text, "endAngle")
    }

    @Test
    fun `each outer slot has independent gap indicator and tick settings`() {
        val user = document().documentElement.nodes("UserConfigurations").single()
        outerPositions.forEachIndexed { index, position ->
            val id = "outer_progress_$position"
            val config = user.children().single { it.getAttribute("id") == id }
            val options = listOf("gap", "indicator", "ticks")
            assertEquals(options, config.nodes("ListOption").map { it.getAttribute("id") })
            for (option in options) {
                val alpha = progressGroup(index, option).children().first().getAttribute("value")
                assertTrue("$position $option must use its own setting", alpha.contains("[CONFIGURATION.$id] == \"$option\""))
            }
            assertEquals(listOf(28, 20, 20, 20)[index], progressGroup(index, "ticks").nodes("Line").size)
        }
    }

    @Test
    fun `progress gradients stay within their measured sweeps and retain round caps`() {
        val root = document().documentElement
        val gradients = root.nodes("SweepGradient")
        assertEquals(53, gradients.size)
        gradients.forEach { shader ->
            val span = shader.getAttribute("endAngle").toDouble() - shader.getAttribute("startAngle").toDouble()
            assertTrue(span in setOf(48.0, 56.0, 292.0, 294.0, 360.0))
            val positions = shader.getAttribute("positions").split(" ").map(String::toDouble)
            assertEquals(0.0, positions.first(), 0.0)
            assertEquals(1.0, positions.last(), 0.0)
            assertTrue(positions.zipWithNext().all { (left, right) -> left < right })
            assertTrue(shader.nodes("Transform").isEmpty())
        }
        val centerGradients = gradients.filter { it.getAttribute("endAngle").toDouble() - it.getAttribute("startAngle").toDouble() in 290.0..300.0 }
        assertEquals(9, centerGradients.size)
        centerGradients.forEach { assertEquals("ROUND", (it.parentNode as Element).getAttribute("cap")) }
        for (index in outerPositions.indices) {
            for (mode in listOf("gap", "indicator")) {
                assertTrue(progressGroup(index, mode).nodes("Arc").flatMap { it.nodes("Stroke") }.all { it.getAttribute("cap") == "ROUND" })
            }
        }
    }

    @Test
    fun `lower left range places icon toward bottom but short text keeps it on left`() {
        val variants = slot("3").getElementsByTagName("Complication")
        val ranged = (0 until variants.length).map { variants.item(it) as Element }.single { it.getAttribute("type") == "RANGED_VALUE" }
        val image = ranged.getElementsByTagName("PartImage").item(0) as Element
        assertTrue(image.getAttribute("y").toFloat() > 400)
        val text = ranged.getElementsByTagName("TextCircular").item(0) as Element
        assertTrue(text.getAttribute("startAngle").toFloat() > 250)
        val short = (0 until variants.length).map { variants.item(it) as Element }.single { it.getAttribute("type") == "SHORT_TEXT" }
        val shortIcon = short.getElementsByTagName("PartImage").item(0) as Element
        assertTrue(shortIcon.getAttribute("x").toFloat() in 180f..210f)
    }

    @Test
    fun `center contour strokes follow the selected theme`() {
        val groups = document().documentElement.nodes("Group").filter { it.getAttribute("name") == "apex-user-palette" }
        val outlines = groups.flatMap { it.nodes("Stroke") }.filter { it.getAttribute("color") == "[REFERENCE.apexAmoledDetailInk1]" }
        assertTrue(outlines.isNotEmpty())
        assertTrue(outlines.all { it.getAttribute("thickness").toDouble() > 0 })
    }

    @Test
    fun `center fields style recognized therapy units without changing generic text`() {
        listOf("4", "5", "6").forEach { id ->
            val node = slot(id)
            val fonts = node.getElementsByTagName("Font")
            assertTrue((0 until fonts.length).any { (fonts.item(it) as Element).getElementsByTagName("Parameter").length == 2 })
            val parameters = node.getElementsByTagName("Parameter")
            val expressions = (0 until parameters.length).map { (parameters.item(it) as Element).getAttribute("expression") }
            assertTrue(expressions.any { it.contains("numberFormat(\"#.#\"") })
            assertTrue(expressions.contains("[COMPLICATION.TEXT]"))
            assertTrue(expressions.contains("[COMPLICATION.TITLE]"))
        }
    }

    @Test
    fun `editor outlines isolate quadrants and contain only the visible graph`() {
        val sectors = listOf(270 to 360, 0 to 90, 90 to 180, 180 to 270)
        sectors.forEachIndexed { id, (start, end) ->
            val arc = slot(id.toString()).getElementsByTagName("BoundingArc").item(0) as Element
            near(start.toDouble(), arc, "startAngle")
            near(end.toDouble(), arc, "endAngle")
        }
        val graph = slot("7").getElementsByTagName("BoundingBox").item(0) as Element
        near(85.0, graph, "x")
        near(77.0, graph, "y")
        near(342.0, graph, "width")
        near(108.0, graph, "height")
        val configs = slot("6").ownerDocument.getElementsByTagName("BooleanConfiguration")
        assertTrue((0 until configs.length).none { (configs.item(it) as Element).getAttribute("id") in setOf("bottomIcon", "centerLeftIcon", "centerRightIcon") })
    }

    @Test
    fun `picker has exactly eight slots and excludes unsupported standalone icons and long text`() {
        val nodes = (slot("0").ownerDocument.getElementsByTagName("Scene").item(0) as Element).getElementsByTagName("ComplicationSlot")
        assertEquals(8, nodes.length)
        assertEquals((outerSlotIds + listOf("4", "5", "6", "7")).toSet(), (0 until nodes.length).map { (nodes.item(it) as Element).getAttribute("slotId") }.toSet())
        (0..6).forEach { id ->
            val types = if (id == 1) "RANGED_VALUE GOAL_PROGRESS SHORT_TEXT EMPTY" else "RANGED_VALUE SHORT_TEXT EMPTY"
            assertEquals(types, slot(id.toString()).getAttribute("supportedTypes"))
        }
        assertEquals("LONG_TEXT EMPTY", slot("7").getAttribute("supportedTypes"))
    }

    @Test
    fun `center short text places the native icon above centered text`() {
        listOf("4", "5", "6").forEach { id ->
            val variants = slot(id).getElementsByTagName("Complication")
            val short = (0 until variants.length).map { variants.item(it) as Element }.single { it.getAttribute("type") == "SHORT_TEXT" }.userPalette()
            val image = short.nodes("PartImage").single()
            assertEquals("[COMPLICATION.MONOCHROMATIC_IMAGE]", image.nodes("Image").single().getAttribute("resource"))
            assertEquals((slot(id).getAttribute("width").toFloat() - 24f) / 2, image.getAttribute("x").toFloat() + image.getAttribute("width").toFloat() / 2, .5f)
            assertTrue(image.getAttribute("y").toFloat() < 30f)
            assertEquals(0, short.getElementsByTagName("InlineImage").length)
            val parts = short.getElementsByTagName("PartText")
            (0 until parts.length).forEach { index ->
                val part = parts.item(index) as Element
                assertEquals((slot(id).getAttribute("width").toFloat() - 24f) / 2, part.getAttribute("x").toFloat() + part.getAttribute("width").toFloat() / 2, .01f)
            }
        }
    }

    @Test
    fun `outer short text keeps provider image and centered text within the same slot`() {
        (0..3).forEach { id ->
            val variants = slot(id.toString()).getElementsByTagName("Complication")
            val short = (0 until variants.length).map { variants.item(it) as Element }.single { it.getAttribute("type") == "SHORT_TEXT" }.userPalette()
            assertEquals(1, short.getElementsByTagName("PartImage").length)
            val circular = short.getElementsByTagName("TextCircular").item(0) as Element
            assertEquals("CENTER", circular.getAttribute("align"))
            assertTrue(kotlin.math.abs(circular.getAttribute("endAngle").toFloat() - circular.getAttribute("startAngle").toFloat()) >= 70f)
        }
    }

    @Test
    fun `transparent hand pair keeps the new source black translucent center`() {
        listOf("hour", "minute").forEach { kind ->
            val image = javax.imageio.ImageIO.read(repoFile("watchfaces/sugarlicious-analog/src/main/res/drawable-nodpi/${kind}_hand_transparent.png"))
            val pixel = image.getRGB(image.width / 2, image.height * 140 / 512)
            assertTrue("new $kind center has 70 percent black fill", pixel ushr 24 in 177..180)
            assertEquals(0, pixel and 0xFFFFFF)
        }
    }

    @Test
    fun `all monochromatic complication icons follow their selected theme`() {
        (0..6).forEach { id ->
            slot(id.toString())
                .nodes("Complication")
                .filter { it.getAttribute("type") in setOf("SHORT_TEXT", "RANGED_VALUE") }
                .flatMap { it.userPalette().nodes("PartImage") }
                .filter {
                    it
                        .getElementsByTagName("Image")
                        .item(0)
                        ?.attributes
                        ?.getNamedItem("resource")
                        ?.nodeValue == "[COMPLICATION.MONOCHROMATIC_IMAGE]"
                }.forEach { assertTrue("slot $id icon needs palette tint", it.getAttribute("tintColor").startsWith("[REFERENCE.apex")) }
        }
    }

    @Test
    fun `measured complication typography retains system font and bold weight`() {
        (0..6).forEach { id ->
            slot(id.toString()).nodes("Font").forEach { font ->
                val title = font.nodes("Parameter").any { it.getAttribute("expression").contains("[COMPLICATION.TITLE]") }
                val expected =
                    if (id < 4) {
                        22.0
                    } else if (title && font.getAttribute("color") != "[REFERENCE.apexComplicationInk0]" && !(id == 5 && font.getAttribute("size") == "39")) {
                        32.0
                    } else {
                        39.0
                    }
                assertEquals(expected, font.getAttribute("size").toDouble(), .01)
                assertEquals("BOLD", font.getAttribute("weight"))
                assertEquals("SYNC_TO_DEVICE", font.getAttribute("family"))
            }
        }
    }

    @Test
    fun `titles and values use different tones even with identical theme selections`() {
        listOf("4", "5", "6").forEach { id ->
            val fonts = slot(id).nodes("Complication").filter { it.getAttribute("type") in setOf("SHORT_TEXT", "RANGED_VALUE") }.flatMap { it.userPalette().nodes("Font") }
            fonts.forEach { font ->
                val parameter = font.getElementsByTagName("Parameter").item(0) as Element
                val title = parameter.getAttribute("expression").contains("[COMPLICATION.TITLE]")
                if (font.getAttribute("color") == "[COMPLICATION.RANGED_VALUE_COLORS]") {
                    assertTrue("provider color must not affect the title", !title)
                } else if (font.getAttribute("color").startsWith("[REFERENCE.") && !(id == "5" && title && font.getAttribute("size") == "39")) {
                    assertTrue("slot $id needs distinct semantic palette tones", font.getAttribute("color").endsWith(if (title) "Ink1]" else "Ink0]"))
                }
            }
        }
    }

    @Test
    fun `theme palettes are actually bound to text and progress colors`() {
        val root = document()
        val configs = root.getElementsByTagName("ColorConfiguration")
        listOf("materialAccent", "materialSubTheme").forEach { id ->
            val config = (0 until configs.length).map { configs.item(it) as Element }.single { it.getAttribute("id") == id }
            val options = config.getElementsByTagName("ColorOption")
            assertTrue(options.length >= 37)
            (0 until options.length).forEach {
                assertEquals(3, (options.item(it) as Element).getAttribute("colors").split(" ").size)
            }
            val references = root.documentElement.nodes("Reference")
            val names = if (id == "materialAccent") listOf("apexComplicationInk0", "apexComplicationInk1", "apexComplicationInk2") else listOf("apexAmoledDetailInk0", "apexAmoledDetailInk1")
            names.forEachIndexed { index, name ->
                val owner = references.single { it.getAttribute("name") == name }.parentNode as Element
                assertTrue(owner.nodes("Transform").any { it.getAttribute("value").contains("[CONFIGURATION.$id.$index]") })
                val artwork = root.documentElement.nodes("Font") + root.documentElement.nodes("Stroke")
                assertTrue(artwork.any { it.getAttribute("color") == "[REFERENCE.$name]" })
            }
        }
    }

    @Test
    fun `neutral graph stays in the cap above middle complications`() {
        val graph = slot("7")
        val image = graph.nodes("PartImage").first { it.getAttribute("renderMode") == "MASK" }
        val bounds = graph.nodes("BoundingBox").single()
        for (attr in listOf("x", "y", "width", "height")) {
            assertEquals(bounds.getAttribute(attr), image.getAttribute(attr))
        }
        assertEquals(85, image.getAttribute("x").toInt())
        assertEquals(77, image.getAttribute("y").toInt())
        assertEquals(342, image.getAttribute("width").toInt())
        assertEquals(108, image.getAttribute("height").toInt())
        val bottom = image.getAttribute("y").toInt() + image.getAttribute("height").toInt()
        for (id in listOf("4", "5")) {
            val center = slot(id)
            val oval = center.nodes("BoundingOval").single()
            val top = center.getAttribute("y").toInt() + oval.getAttribute("y").toInt()
            assertTrue(bottom <= top)
        }
    }

    @Test
    fun `all outer slots offer ranged arc text and icon including lower left`() {
        listOf("0", "1", "2", "3").forEach { id ->
            val variants = slot(id).getElementsByTagName("Complication")
            listOf("SHORT_TEXT", "RANGED_VALUE").forEach { type ->
                val variant = (0 until variants.length).map { variants.item(it) as Element }.single { it.getAttribute("type") == type }.userPalette()
                assertTrue("slot $id $type needs an icon", variant.getElementsByTagName("PartImage").length + variant.getElementsByTagName("InlineImage").length > 0)
                assertEquals("slot $id $type needs exclusive formatted, generic and optional glucose-color paths", if (type == "RANGED_VALUE") 5 else 3, variant.getElementsByTagName("TextCircular").length)
                if (type == "RANGED_VALUE") {
                    val position = outerPositions[id.toInt()]
                    val expected =
                        when (id) {
                            "0" -> mapOf("gap" to 4, "indicator" to 2, "ticks" to 0)
                            "2" -> mapOf("gap" to 3, "indicator" to 2, "ticks" to 0)
                            else -> mapOf("gap" to 3, "indicator" to 2, "ticks" to 1)
                        }
                    expected.forEach { (mode, arcs) ->
                        assertEquals(
                            arcs,
                            variant
                                .nodes("Group")
                                .single { it.getAttribute("name") == "outer-$position-$mode" }
                                .nodes("Arc")
                                .size,
                        )
                    }
                }
            }
        }
    }

    @Test
    fun `center ranged slots contain curved progress title value and open segment icon`() {
        listOf("4", "5", "6").forEach { id ->
            val variants = slot(id).getElementsByTagName("Complication")
            val ranged = (0 until variants.length).map { variants.item(it) as Element }.single { it.getAttribute("type") == "RANGED_VALUE" }.userPalette()
            assertEquals("slot $id needs circular rather than linear progress with a separate remainder", 6, ranged.getElementsByTagName("Arc").length)
            assertEquals(0, ranged.getElementsByTagName("Line").length)
            val parameters = ranged.getElementsByTagName("Parameter")
            assertEquals(id != "6", (0 until parameters.length).any { (parameters.item(it) as Element).getAttribute("expression") == "[COMPLICATION.TITLE]" })
            val fonts = ranged.getElementsByTagName("Font")
            (0 until fonts.length).forEach {
                val font = fonts.item(it) as Element
                assertTrue(font.getAttribute("size").toInt() >= 22)
            }
            if (id == "6") {
                val image = ranged.getElementsByTagName("PartImage").item(0) as Element
                assertTrue("icon below text in open segment", image.getAttribute("y").toFloat() > 110f)
            } else {
                assertEquals(
                    "[COMPLICATION.MONOCHROMATIC_IMAGE]",
                    ranged
                        .nodes("PartImage")
                        .single()
                        .nodes("Image")
                        .single()
                        .getAttribute("resource"),
                )
            }
        }
    }

    @Test
    fun `source typography and provider bindings remain intact`() {
        listOf("4", "5").forEach { id ->
            val variants = slot(id).getElementsByTagName("Complication")
            val short = (0 until variants.length).map { variants.item(it) as Element }.single { it.getAttribute("type") == "SHORT_TEXT" }.userPalette()
            val fonts = short.getElementsByTagName("Font")
            assertEquals("BOLD", (fonts.item(0) as Element).getAttribute("weight"))
            assertEquals("BOLD", (fonts.item(1) as Element).getAttribute("weight"))
            val title =
                (0 until fonts.length).map { fonts.item(it) as Element }.filter { font ->
                    (font.getElementsByTagName("Parameter").item(0) as Element).getAttribute("expression") == "[COMPLICATION.TITLE]"
                }
            assertTrue(title.isNotEmpty())
            assertTrue(title.any { it.getAttribute("color") == "[REFERENCE.apexAmoledDetailInk1]" })
            assertTrue(title.all { it.getAttribute("color") == "[REFERENCE.apexAmoledDetailInk1]" || id == "5" && it.getAttribute("color") == "[REFERENCE.apexComplicationInk0]" })
        }
        val graphPolicy = slot("7").getElementsByTagName("DefaultProviderPolicy").item(0) as Element
        assertEquals("app.sugarlicious/app.sugarlicious.complications.NativeApexGraphComplication", graphPolicy.getAttribute("primaryProvider"))
        assertEquals("LONG_TEXT", graphPolicy.getAttribute("primaryProviderType"))
        val bottomPolicy = slot("6").getElementsByTagName("DefaultProviderPolicy").item(0) as Element
        assertEquals("app.sugarlicious/app.sugarlicious.complications.ApexGlucoseRangeComplication", bottomPolicy.getAttribute("primaryProvider"))
    }

    @Test
    fun `all hand resources and AOD behavior remain packaged`() {
        val root = document().documentElement
        val groups = root.nodes("Group")
        val interactive = groups.single { it.getAttribute("name") == "hands-and-indicators" }
        val ambient = groups.single { it.getAttribute("name") == "ambient-native-clock" }
        assertEquals("0", ambient.getAttribute("alpha"))
        val interactiveLayer = interactive.parentNode as Element
        for ((group, visibility) in listOf(interactiveLayer to "0", ambient to "255")) {
            val variant = group.children().single { it.tagName == "Variant" && it.getAttribute("mode") == "AMBIENT" }
            assertEquals("alpha", variant.getAttribute("target"))
            assertEquals(visibility, variant.getAttribute("value"))
        }
        val ambientOptions = ambient.nodes("Compare").associateBy { it.getAttribute("expression") }
        assertEquals(7, ambientOptions.size)
        assertTrue(ambient.nodes("SecondHand").isEmpty())
        for (tag in listOf("HourHand", "MinuteHand")) {
            val foreground = interactive.nodes(tag).map { it.getAttribute("resource") }.toSet()
            assertTrue(ambient.nodes(tag).all { it.getAttribute("resource") in foreground })
            assertEquals(8, ambient.nodes(tag).size)
        }
        listOf("HourHand", "MinuteHand", "SecondHand").forEach { tag ->
            val nodes = root.getElementsByTagName(tag)
            assertEquals(if (tag == "SecondHand") 32 else 26, nodes.length)
            (0 until nodes.length).forEach { index ->
                val hand = nodes.item(index) as Element
                val resource = hand.getAttribute("resource")
                assertTrue(repoFile("watchfaces/sugarlicious-analog/src/main/res/drawable-nodpi/$resource.png").isFile)
                if (tag == "SecondHand") {
                    val ambient =
                        generateSequence(hand) { it.parentNode as? Element }
                            .flatMap { it.children() }
                            .first { it.tagName == "Variant" && it.getAttribute("mode") == "AMBIENT" }
                    assertEquals("AMBIENT", ambient.getAttribute("mode"))
                    assertEquals("alpha", ambient.getAttribute("target"))
                    assertEquals("0", ambient.getAttribute("value"))
                }
            }
        }
    }

    @Test
    fun `original dial template keeps transparent graph cutout`() {
        val image = javax.imageio.ImageIO.read(repoFile("design-assets/watchface-templates/apex-original-dial.png"))
        assertEquals(450, image.width)
        assertEquals(450, image.height)
        assertEquals(0, image.getRGB(225, 100) ushr 24)
        assertEquals(255, image.getRGB(225, 225) ushr 24)
        assertEquals(0x4C4C4C, image.getRGB(291, 26) and 0xFFFFFF)
    }

    @Test
    fun `outer progress uses source outside diameter minus stroke`() {
        listOf("0" to 285.0, "1" to 15.0, "2" to 103.0, "3" to 195.0).forEach { (id, start) ->
            val arcs = sourceArcs(id)
            assertEquals(2, arcs.size)
            arcs.forEach { arc ->
                near(403.3956, arc, "width")
                near(if (arc.getAttribute("direction") == "COUNTER_CLOCKWISE") start + 48.0 else start, arc, "startAngle")
                near(17.0667, arc.nodes("Stroke").single(), "thickness")
            }
            val fill = arcs.last()
            assertTrue(
                fill
                    .nodes("Transform")
                    .first()
                    .getAttribute("value")
                    .contains("48 *"),
            )
        }
    }

    @Test
    fun `outer icons stay on measured reference circle while keeping accepted tracks`() {
        listOf(58.0 to 219.0, 300.0 to 59.0, 455.0 to 288.0, 211.0 to 453.0).forEachIndexed { index, (x, y) ->
            val image =
                slot(index.toString())
                    .nodes("Complication")
                    .single { it.getAttribute("type") == "RANGED_VALUE" }
                    .nodes("PartImage")
                    .first()
            assertEquals(x, image.getAttribute("x").toDouble() + image.getAttribute("width").toDouble() / 2, 2.0)
            assertEquals(y, image.getAttribute("y").toDouble() + image.getAttribute("height").toDouble() / 2, 2.0)
        }
    }

    @Test
    fun `curved text paths are independent of progress sweeps`() {
        listOf(340.0, 71.0, 180.0, 271.0).forEachIndexed { index, start ->
            val variants = slot(index.toString()).getElementsByTagName("Complication")
            val ranged = (0 until variants.length).map { variants.item(it) as Element }.single { it.getAttribute("type") == "RANGED_VALUE" }.userPalette()
            val texts = ranged.getElementsByTagName("TextCircular")
            (0 until texts.length).forEach { n ->
                val text = texts.item(n) as Element
                near(start, text, "startAngle")
                near(if (index == 3) 403.3956 else 402.2578, text, "width")
                assertEquals(if (index < 2) "CLOCKWISE" else "COUNTER_CLOCKWISE", text.getAttribute("direction"))
                assertEquals(if (index < 2) "START" else "END", text.getAttribute("align"))
                if (index == 1) assertTrue(text.getAttribute("endAngle") in setOf("90", "101"))
            }
        }
    }

    @Test
    fun `middle editor outlines follow the circular complication areas`() {
        listOf("4", "5", "6").forEach { id ->
            assertEquals(1, slot(id).getElementsByTagName("BoundingOval").length)
            assertEquals(0, slot(id).getElementsByTagName("BoundingBox").length)
        }
        val value = slot("4").getElementsByTagName("PartText").item(0) as Element
        near(3.0, value, "x")
        near(60.0, value, "y")
        near(117.0, value, "width")
        near(48.0, value, "height")
    }

    @Test
    fun `bottom ring retains WFS center stroke and open segment icon`() {
        val arcs = ranged("6").nodes("Arc").filter { it.getAttribute("centerX") == "75" }
        assertEquals(5, arcs.size)
        arcs.forEach { arc ->
            near(75.0, arc, "centerX")
            near(76.2622, arc, "centerY")
            near(125.1556, arc, "width")
            if (arc.getAttribute("startAngle") != arc.getAttribute("endAngle")) {
                near(if (arc.getAttribute("direction") == "COUNTER_CLOCKWISE") 500.0 else 220.0, arc, "startAngle")
            }
            near(11.3778, arc.nodes("Stroke").single(), "thickness")
        }
        val ranged = slot("6").nodes("Complication").single { it.getAttribute("type") == "RANGED_VALUE" }
        val image = ranged.nodes("PartImage").first()
        near(64.0, image, "x")
        near(117.0, image, "y")
        near(26.0, image, "width")
        near(26.0, image, "height")
    }

    @Test
    fun `four hand packages retain stable style IDs`() {
        val groups = document().documentElement.nodes("Group")
        listOf("hour_hand", "hour_hand_transparent", "hour_hand_tblack", "orbit_custom_hour_4").forEachIndexed { index, resource ->
            val hands = groups.single { it.getAttribute("name") == "hand-style-$index" }
            assertTrue(hands.nodes("HourHand").any { it.getAttribute("resource") == resource })
            val compare = hands.parentNode as Element
            assertEquals("Compare", compare.tagName)
            assertTrue((compare.parentNode as Element).nodes("Expression").any { it.getAttribute("name") == compare.getAttribute("expression") && it.textContent.contains("[CONFIGURATION.handStyle] == \"$index\"") })
        }
    }

    @Test
    fun `mobile reuses native template without a duplicate hand renderer`() {
        val source = repoFile("app-mobile/src/main/kotlin/app/sugarlicious/mobile/OverviewWatchFaceTile.kt").readText()
        assertEquals(R.drawable.apex_catalog_preview, sugarliciousWatchFaceCards.getValue(0).preview)
        assertEquals(R.drawable.face_apex2_preview, sugarliciousWatchFaceCards.getValue(20).preview)
        assertTrue(source.contains("ContentScale.Fit"))
        assertFalse(source.contains("AnalogPreviewHand("))
        val preview = DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(repoFile("watchfaces/sugarlicious-analog/src/main/res/xml/watch_face_info.xml"))
        val previewValue = preview.documentElement.nodes("Preview").single()
        assertEquals("@drawable/apex_catalog_preview", previewValue.getAttribute("value"))
        val mobile = repoFile("app-mobile/build/generated/sugarliciousAnalogPreviewRes/drawable-nodpi/apex_catalog_preview.png")
        val native = repoFile("watchfaces/sugarlicious-analog/src/main/res/drawable-nodpi/apex_catalog_preview.png")
        assertTrue(mobile.readBytes().contentEquals(native.readBytes()))
    }

    private fun Element.nodes(tag: String): List<Element> = getElementsByTagName(tag).let { nodes -> (0 until nodes.length).map { nodes.item(it) as Element } }

    private fun Element.children(): List<Element> = (0 until childNodes.length).mapNotNull { childNodes.item(it) as? Element }

    private fun Element.userPalette(): Element = nodes("Group").single { it.getAttribute("name") == "apex-user-palette" }

    private fun ranged(id: String): Element = slot(id).children().single { it.tagName == "Complication" && it.getAttribute("type") == "RANGED_VALUE" }.userPalette()

    private fun progressGroup(index: Int, mode: String): Element =
        ranged(index.toString()).nodes("Group").single { it.getAttribute("name") == "outer-${outerPositions[index]}-$mode" }

    private fun sourceArcs(id: String): List<Element> =
        progressGroup(id.toInt(), "gap").children().filter { it.getAttribute("name") in setOf("remainder-after-progress", "filled-progress") }.flatMap { it.nodes("Arc") }

    private fun near(expected: Double, element: Element, attribute: String) =
        assertEquals("${element.tagName} $attribute", expected, element.getAttribute(attribute).toDouble(), 0.51)

    private val watchfaceDocument by lazy {
        DocumentBuilderFactory
            .newInstance()
            .newDocumentBuilder()
            .parse(repoFile("watchfaces/sugarlicious-analog/src/main/res/raw/watchface.xml"))
    }

    private fun document() = watchfaceDocument

    private fun slot(id: String): Element {
        val nodes = (document().getElementsByTagName("Scene").item(0) as Element).getElementsByTagName("ComplicationSlot")
        val slotId = id.toIntOrNull()?.let(outerSlotIds::getOrNull) ?: id
        return (0 until nodes.length).map { nodes.item(it) as Element }.single { it.getAttribute("slotId") == slotId }
    }

    private fun repoFile(path: String): File {
        val cwd = File(requireNotNull(System.getProperty("user.dir")))
        return listOf(File(cwd, path), File(cwd.parentFile, path)).firstOrNull(File::isFile)
            ?: error("Repository file not found: $path")
    }
}
