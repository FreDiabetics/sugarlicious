package app.sugarlicious.tools.maintenance.watchface

import kotlinx.serialization.json.*
import org.w3c.dom.Element
import java.nio.file.Files
import java.security.MessageDigest
import kotlin.test.*

class WatchfaceContractsTest {
    private val root = watchfaceRepositoryRoot()

    private fun face(family: String) = parseXml(root.resolve("watchfaces/sugarlicious-${if (family == "apex") "analog" else "orbit"}/src/main/res/raw/watchface.xml"))

    private fun source(family: String) = root.resolve("watchfaces/sugarlicious-${if (family == "apex") "analog" else "orbit"}/src/main")

    private fun slot(face: Element, id: String) = face.need("Scene/ComplicationSlot[@slotId='$id']")

    private fun ranged(face: Element, id: String) = slot(face, id).need("Complication[@type='RANGED_VALUE']")

    @Test fun apeXAndOrbitUseOnlySugarliciousForTheirOwnProvidersAndActions() {
        val services =
            listOf("app-wear", "complications")
                .flatMap { module -> parseXml(root.resolve("$module/src/main/AndroidManifest.xml")).all("application/service") }
                .map { it.attr("android:name") }
                .toSet()
        for (family in listOf("apex", "orbit")) {
            val face = face(family)
            val providers = face.all(".//DefaultProviderPolicy").flatMap { listOf(it.attr("primaryProvider"), it.attr("secondaryProvider")) }
            assertTrue(providers.none { it.startsWith("app.sugarwear/") })
            assertTrue(providers.filter { it.startsWith("app.sugarlicious/") }.all { it.substringAfter('/') in services })
            val launches = face.all(".//Launch").map { it.attr("target") }
            assertTrue(launches.any { it.startsWith("app://sugarlicious.watchface-graph/$family") })
            assertTrue(launches.none { it.startsWith("app.sugarwear/") || it.startsWith("app://sugarwear.") })
        }
    }

    private fun snapshot(node: Element): String =
        buildString {
            append(node.tagName)
            append(node.attrs().toSortedMap())
            append(node.children().joinToString("") { snapshot(it) })
            if (node.children().isEmpty()) append(node.textContent.trim())
        }

    @Test fun originalCatalogInventoryAndFingerprint() {
        val entries = loadPalettes()
        assertEquals(78, entries.size)
        listOf("id", "apex_id", "name").forEach { assertEquals(78, entries.map { e -> e[it] }.toSet().size) }
        val original = entries.filter { it["origin"] == "original" }.map { entry -> listOf("name", "light", "medium", "vivid").map { entry.getValue(it) } }.sortedWith(compareBy<List<String>> { it[0] }.thenBy { it[1] }.thenBy { it[2] }.thenBy { it[3] })
        assertEquals(76, original.size)
        // Python json.dumps defaults to ASCII escaping. These catalogue strings are ASCII.
        val bytes = Json.encodeToString(JsonArray.serializer(), JsonArray(original.map { JsonArray(it.map(::JsonPrimitive)) })).toByteArray()
        assertEquals("f2b58d19e5740898a398daa0f7abc2c72b9fef025a0784738959ee81740a445c", MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) })
        val byId = entries.associateBy { it.getValue("id") }
        assertEquals(listOf("FFCCB1", "FF935C", "FF5F0D"), listOf("light", "medium", "vivid").map { byId.getValue("70")[it] })
        assertEquals(listOf("D4DAB6", "A4AF73", "758544"), listOf("light", "medium", "vivid").map { byId.getValue("14")[it] })
        assertEquals("61", byId.getValue("14")["apex_id"])
        assertEquals(List(3) { "FFFFFF" }, listOf("light", "medium", "vivid").map { byId.getValue("999")[it] })
        val index = entries.indexOfFirst { it["kind"] == "combination" }
        assertEquals(11, entries.size - index)
        assertTrue(entries.drop(index).all { it["kind"] == "combination" })
        assertTrue(entries.none { "Sanft" in it.getValue("name") || "Kräftig" in it.getValue("name") })
    }

    @Test fun bothFacesShareOriginalPalettes() {
        listOf("apex", "orbit").forEach { family ->
            val face = face(family)
            val keys = if (family == "apex") listOf("materialAccent", "materialSubTheme") else listOf("primary", "secondary", "tertiary")
            keys.forEach { key ->
                val options = face.need("UserConfigurations/ColorConfiguration[@id='$key']")
                assertEquals(78, options.children().size)
                loadPalettes().forEach { entry ->
                    val identity = entry.getValue(if (family == "apex") "apex_id" else "id")
                    val tones = options.need("ColorOption[@id='$identity']").attr("colors").split(" ")
                    assertEquals(listOf("light", "medium", "vivid").map { "#FF${entry.getValue(it)}" }, tones.take(3))
                    assertEquals(if (key == "materialAccent") 4 else 3, tones.size)
                }
            }
        }
    }

    @Test fun isolatedCapturesRetainExactNativeLayersAndManifest() {
        listOf("apex", "orbit").forEach { family ->
            val destination = Files.createTempDirectory("slot-capture-test")
            try {
                prepareSlotCapture(source(family), destination, family)
                val original = face(family)
                val isolated = parseXml(destination.resolve("res/raw/watchface.xml"))
                assertNull(isolated.one("UserConfigurations/Flavors"))
                assertTrue(isolated.need("Scene").children().all { it.tagName == "ComplicationSlot" || it.attr("name") == "center-contours" })
                val slots = isolated.all("Scene/ComplicationSlot")
                assertEquals(if (family == "apex") 7 else 6, slots.size)
                slots.forEach { assertEquals(snapshot(slot(original, it.attr("slotId"))), snapshot(it)) }
                val manifest = parseXml(destination.resolve("AndroidManifest.xml"))
                assertEquals("app.sugarlicious.watchfacepush.slotcapture$family", manifest.attr("package"))
                val app = manifest.need("application")
                val android = "http://schemas.android.com/apk/res/android"
                assertEquals("Slot Capture $family", app.getAttributeNS(android, "label"))
                assertFalse(app.hasAttributeNS(android, "dataExtractionRules"))
                assertEquals("36", manifest.need("uses-sdk").getAttributeNS(android, "minSdkVersion"))
                assertEquals("37", manifest.need("uses-sdk").getAttributeNS(android, "targetSdkVersion"))
            } finally {
                destination.toFile().deleteRecursively()
            }
        }
    }

    @Test fun sixProfilesAreValidCompleteAndPreserveCapturedSelections() {
        listOf("apex", "orbit").forEach { family ->
            val face = face(family)
            val configs = face.need("UserConfigurations")
            val flavors = configs.need("Flavors")
            val expected = listOf("standard", "ultra", "military", "polar", "aurora", "solar").map { "profile_$it" }
            assertEquals(expected, flavors.children().map { it.attr("id") })
            assertEquals(expected[0], flavors.attr("defaultValue"))
            val definitions = configs.children().filter { it.tagName != "Flavors" }.associateBy { it.attr("id") }
            val selections =
                flavors.children().map { flavor ->
                    val selected = flavor.all("Configuration").associate { it.attr("id") to it.attr("optionId") }
                    selected.forEach { (key, value) ->
                        val definition = definitions.getValue(key)
                        val allowed = if (definition.tagName == "BooleanConfiguration") setOf("TRUE", "FALSE") else definition.children().map { it.attr("id") }.toSet()
                        assertTrue(value in allowed, "$family ${flavor.attr("id")} $key=$value")
                    }
                    flavor.all("ComplicationSlot").forEach { s ->
                        val policy = s.need("DefaultProviderPolicy")
                        assertTrue(policy.attr("primaryProviderType", policy.attr("defaultSystemProviderType")) in slot(face, s.attr("slotId")).attr("supportedTypes").split(" "))
                    }
                    if (family == "apex") {
                        assertFalse("arcContent" in selected)
                        assertEquals(face.all("Scene/ComplicationSlot[@isCustomizable='TRUE']").map { it.attr("slotId") }.toSet(), flavor.all("ComplicationSlot").map { it.attr("slotId") }.toSet())
                    }
                    selected
                }
            val order = definitions.keys.toList()
            val expectedStart =
                if (family == "orbit") {
                    listOf("orbitDisplayMode", "normalAccent", "apexHands", "secondSweep", "primary")
                } else {
                    listOf("handStyle", "secondStyle", "complicationColorStyle", "materialAccent", "materialSubTheme")
                }
            assertEquals(expectedStart, order.take(5))
            assertTrue(order.none { it in setOf("progressBars", "arcContent", "weatherLaunch", "glucoseColor", "batteryIndicator", "secondsMotion") })
            val defaults = definitions.values.filter { it.hasAttribute("defaultValue") }.associate { it.attr("id") to it.attr("defaultValue") }
            val inherited = if (family == "apex") setOf("indexColorAreas", "progressGradient", "outerIndexRing", "complicationColorStyle") else setOf("progressGradient")
            assertEquals(inherited, defaults.keys - selections[0].keys)
            assertEquals(defaults, defaults + selections[0])
            if (family == "apex") {
                listOf("materialAccent", "materialSubTheme").forEach { key ->
                    val id = selections[4].getValue(key)
                    assertEquals("43", configs.need("ColorConfiguration[@id='$key']/ColorOption[@id='$id']").attr("id"))
                }
            }
            for ((id, provider) in mapOf("10" to "CgmDeltaRangedComplication", "11" to "CgmValueAgeRangedComplication")) {
                val profiles = listOf(slot(face, id)) + flavors.children().map { it.need("ComplicationSlot[@slotId='$id']") }
                profiles.forEach {
                    val policy = it.need("DefaultProviderPolicy")
                    assertEquals("app.sugarlicious/app.sugarlicious.complications.$provider", policy.attr("primaryProvider"))
                    assertEquals("RANGED_VALUE", policy.attr("primaryProviderType"))
                }
            }
            listOf("0", "2").forEach { assertNull(face.one(".//ComplicationSlot[@slotId='$it']")) }
            val once = snapshot(face)
            val strings = parseXml(source(family).resolve("res/values/strings.xml"))
            replaceUserFlavors(face, strings, family)
            assertEquals(once, snapshot(face))
        }
    }

    @Test fun outerGaugesHaveIndependentStylesAndTheirOwnProgressArtwork() {
        val styles = listOf("gap", "indicator", "ticks")
        for (family in listOf("apex", "orbit")) {
            val face = face(family)
            val configs = face.need("UserConfigurations")
            val order = configs.children().map { it.attr("id") }
            assertEquals("FALSE", configs.need("BooleanConfiguration[@id='progressGradient']").attr("defaultValue"))
            assertEquals(order.indexOfLast { it.startsWith("outer_progress_") } + 1, order.indexOf("progressGradient"))
            val ids = if (family == "apex") listOf("10", "1", "11", "3") else listOf("10", "7", "11")
            val positions = listOf("upper_left", "upper_right", "lower_right", "lower_left")
            for ((id, position) in ids.zip(positions)) {
                val key = "outer_progress_$position"
                val setting = face.need("UserConfigurations/ListConfiguration[@id='$key']")
                assertEquals(styles, setting.all("ListOption").map { it.attr("id") })
                val rangedContent = ranged(face, id)
                val content = if (family == "apex") rangedContent.need(".//Group[@name='apex-user-palette']") else rangedContent
                for (style in styles) {
                    val group = content.need(".//Group[@name='outer-$position-$style']")
                    val gate =
                        group.one("Transform[@target='alpha']")?.attr("value")
                            ?: group.need("ancestor::Condition[1]/Expressions/Expression").textContent
                    assertContains(gate, "[CONFIGURATION.$key] == \"$style\"")
                }
                val indicator = content.need(".//Group[@name='outer-$position-indicator']")
                val fullBar = indicator.need("PartDraw[@name='full-progress-bar']")
                assertEquals("255", fullBar.attr("alpha"))
                assertNull(fullBar.one("Arc/Transform[@target='startAngle' or @target='endAngle']"))
                assertEquals(2, indicator.all("PartDraw[not(contains(@name, '-local-gradient'))]").size)
                assertNotNull(indicator.one("PartDraw[@name='value-indicator']/Ellipse/Transform[@target='x']"))
                val overlay = indicator.need("PartDraw[@name='full-progress-bar-local-gradient']")
                val baseStroke = fullBar.need("Arc/Stroke")
                val baseTint = baseStroke.attr("color") + baseStroke.all("Transform[@target='color']").joinToString { it.attr("value") }
                assertContains(baseTint, if (family == "apex") "materialAccent" else "orbitSecondary")
                assertEquals("#FFFFFFFF", overlay.need("Arc/Stroke").attr("color"))
                assertContains(overlay.need("Transform[@target='alpha']").attr("value"), "[CONFIGURATION.progressGradient] == \"TRUE\"")
                assertEquals(fullBar.need("Arc").attrs(), overlay.need("Arc").attrs())
                assertEquals("#00FFFFFF #00FFFFFF #B2FFFFFF #B2FFFFFF", overlay.need("Arc/Stroke/SweepGradient").attr("colors"))
                val marks = content.need(".//Group[@name='outer-$position-ticks']")
                val baseMarks = "PartDraw[not(contains(@name, '-local-gradient'))]/Line"
                assertNull(marks.one(".//Ellipse"))
                assertNull(marks.one("PartDraw[@name='progress-track-local-gradient']"))
                if (position == "upper_left" || position == "lower_right") {
                    val delta = position == "upper_left"
                    val lit = content.need(".//Group[@name='outer-$position-cgm-ticks']")
                    val tickPrefix = if (delta) "delta-tick-" else "age-tick-"
                    val ticks = lit.all("PartDraw[starts-with(@name, '$tickPrefix') and not(contains(@name, '-local-gradient'))]/Line")
                    assertEquals(if (delta) 13 else 10, ticks.size)
                    val stepExpression = if (delta) "floor([COMPLICATION.RANGED_VALUE_VALUE] + 0.5)" else "floor([COMPLICATION.RANGED_VALUE_VALUE] * 2)"
                    for (style in styles) {
                        val renderer = content.need(".//Group[@name='outer-$position-cgm-$style']")
                        assertTrue(renderer.all(".//Transform").any { stepExpression in it.attr("value") })
                    }
                } else {
                    assertEquals("77", marks.need("PartDraw[@name='progress-track']").attr("alpha"))
                    assertEquals(if (family == "apex") 10 else 12, marks.all(baseMarks).size)
                    for (tick in marks.all(baseMarks)) {
                        val alpha = (tick.parentNode as Element).need("Transform[@target='alpha']").attr("value")
                        assertContains(alpha, "[COMPLICATION.TITLE] == \"Delta\" && [COMPLICATION.RANGED_VALUE_VALUE] == 0")
                    }
                }
            }
            val excluded = if (family == "apex") listOf("4", "5", "6") else listOf("3", "4", "5")
            for (id in excluded) {
                assertNull(ranged(face, id).one("Group[starts-with(@name, 'outer-')]"))
            }
        }
    }

    @Test fun measuredApexGeometryIsIdempotentAndProtectsTracksPaletteProviders() {
        val face = face("apex")

        fun protected() =
            face.all("descendant-or-self::*").flatMap { e ->
                e
                    .attrs()
                    .filter { (key, _) -> key in setOf("color", "tintColor", "family", "primaryProvider", "primaryProviderType") || e.tagName == "Arc" && key in setOf("startAngle", "endAngle", "width", "height") }
                    .toSortedMap()
                    .map { (key, value) -> Triple(e.tagName, key, value) }
            }
        val before = protected()
        fitOuterValueText(face)
        assertEquals(before, protected())
        val once = snapshot(face)
        fitOuterValueText(face)
        assertEquals(once, snapshot(face))
        listOf(listOf("10", "337", "361", "START"), listOf("1", "66", "90", "START"), listOf("11", "181", "155", "END"), listOf("3", "282", "246", "END")).forEach { row ->
            val content = ranged(face, row[0])
            content.all(".//TextCircular").forEach { assertEquals(row.drop(1), listOf("startAngle", "endAngle", "align").map(it::attr)) }
            val images = content.all(".//PartImage")
            assertEquals(2, images.size)
            images.forEach { image ->
                assertEquals(listOf("22", "22"), listOf(image.attr("width"), image.attr("height")))
                assertNull(image.one("Transform[@target='width']"))
                assertNull(image.one("Transform[@target='height']"))
            }
            assertTrue(slot(face, row[0]).all(".//Font").all { it.attr("size") == "29.6" })
        }
        listOf("4", "5", "6").forEach { id -> slot(face, id).all(".//Font").forEach { font -> assertEquals(if (font.all(".//Parameter").any { "[COMPLICATION.TITLE]" in it.attr("expression") }) "32" else "39", font.attr("size")) } }
        ranged(face, "1").all(".//TextCircular").also { assertEquals(6, it.size) }.forEach {
            assertEquals("START", it.attr("align"))
            assertEquals("90", it.attr("endAngle"))
            assertEquals("CLOCKWISE", it.attr("direction"))
        }
    }

    @Test fun standaloneApexCommandPreservesFixedNativeGraphAndIsByteStable() {
        val destination = Files.createTempDirectory("apex-export")
        try {
            listOf("raw/watchface.xml", "values/strings.xml").forEach { relative ->
                val target = destination.resolve(relative)
                Files.createDirectories(target.parent)
                Files.copy(source("apex").resolve("res/$relative"), target)
            }
            assertEquals(0, runWatchfaceTool("configure-apex-progress", listOf("--resources", destination.toString())))
            val once = Files.readAllBytes(destination.resolve("raw/watchface.xml"))
            runWatchfaceTool("configure-apex-progress", listOf("--resources", destination.toString()))
            val twice = Files.readAllBytes(destination.resolve("raw/watchface.xml"))
            if (!once.contentEquals(twice)) {
                Files.write(root.resolve("tools/maintenance/build/apex-once.xml"), once)
                Files.write(root.resolve("tools/maintenance/build/apex-twice.xml"), twice)
            }

            fun digest(bytes: ByteArray) = MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }
            assertEquals(digest(once), digest(twice), "ApeX command must be byte-idempotent; failure artifacts are apex-once.xml/apex-twice.xml")
            val graph = slot(parseXml(destination.resolve("raw/watchface.xml")), "7")
            assertEquals("LONG_TEXT EMPTY", graph.attr("supportedTypes"))
            assertTrue(graph.need("DefaultProviderPolicy").attr("primaryProvider").endsWith("NativeApexGraphComplication"))
        } finally {
            destination.toFile().deleteRecursively()
        }
    }

    @Test fun apexGraphBoundsMasksAndProviderRemainCanonical() {
        val face = face("apex")
        val graph = slot(face, "7")
        assertTrue(graph.need("DefaultProviderPolicy").attr("primaryProvider").endsWith(".NativeApexGraphComplication"))
        assertEquals(listOf("91", "91", "330", "97"), listOf("x", "y", "width", "height").map(graph.need("BoundingBox")::attr))
        val content = graph.need("Complication[@type='LONG_TEXT']")
        assertNull(content.one(".//RoundRectangle"))
        assertNull(content.one("PartDraw"))
        val clipped = content.need(".//Group[@name='graph-clipped-content']")
        val mask = clipped.need("PartImage[@renderMode='MASK']")
        assertEquals("apex_graph_panel", mask.need("Image").attr("resource"))
        assertEquals(listOf("91", "91", "330", "97"), listOf("x", "y", "width", "height").map(mask::attr))
        val ink = clipped.need(".//Group[@name='graph-cap-ink']")
        listOf("PartDraw", "PartImage").forEach { tag -> assertEquals(listOf("91", "91", "330", "97"), listOf("x", "y", "width", "height").map(ink.need(tag)::attr)) }
        assertEquals("#FF000000", ink.need("PartDraw/Rectangle/Fill").attr("color"))
    }

    @Test fun apexGapEditorSecondsAndAmbientContracts() {
        val face = face("apex")
        val configs = face.need("UserConfigurations")
        assertNull(configs.one("ListConfiguration[@id='progressBars']"))
        listOf("progressGap", "progressMarker", "upperRightMarkers").forEach { assertNull(configs.one("BooleanConfiguration[@id='$it']")) }
        (4..6).forEach { id ->
            val content = ranged(face, "$id")
            val gap = content.need(".//Group[@name='progress-gap-$id']")
            val arc = gap.need("PartDraw/Arc")
            assertEquals("COUNTER_CLOCKWISE", arc.attr("direction"))
            assertEquals("ROUND", arc.need("Stroke").attr("cap"))
            assertTrue("clamp(" in arc.need("Transform[@target='endAngle']").attr("value"))
            val expression = gap.need("Transform[@target='alpha']").attr("value")
            assertTrue("< 1" in expression)
            assertTrue(
                (
                    if (id == 6) {
                        "\"TRUE\" == \"TRUE\""
                    } else if (id in listOf(4, 5)) {
                        "\"FALSE\" == \"TRUE\""
                    } else {
                        "progressBars"
                    }
                ) in expression,
            )
        }
        assertNull(ranged(face, "6").one("Group[@name='progress-marker-6']"))
        assertNull(ranged(face, "6").one(".//Group[@name='indicator-gradient-content']"))
        val ids =
            configs
                .children()
                .filter { it.tagName != "Flavors" }
                .map { it.attr("id") }
                .toSet()
        assertTrue(ids.intersect(setOf("nightMode", "dialTheme", "minuteMarkers", "showAmPm", "unreadIndicator", "aodStyle")).isEmpty())
        val used =
            face
                .all("descendant-or-self::*")
                .flatMap { it.attrs().values }
                .flatMap { Regex("\\[CONFIGURATION\\.([A-Za-z0-9_]+)").findAll(it).map { m -> m.groupValues[1] }.toList() }
                .toSet()
        assertTrue((used - ids).isEmpty())
        configs.all("Flavors/Flavor/Configuration").forEach { assertTrue(it.attr("id") in ids) }
        assertEquals(listOf("0", "1"), configs.need("ListConfiguration[@id='indexStyle']").children().map { it.attr("id") })
        val hands = face.all(".//SecondHand")
        assertEquals(12, hands.size)
        assertTrue(hands.all { it.attr("tintColor") == "#FFFFFFFF" })
        hands.forEach {
            assertNotNull(it.one("Sweep"))
            assertNull(it.one("Tick"))
            assertEquals("0", it.need("Variant[@mode='AMBIENT']").attr("value"))
        }
        assertEquals(listOf("#FFFFFFFF", "#FF000000"), face.all(".//Group[@name='hands-and-indicators']/Group[@name='fixed-center-hub']//Fill").map { it.attr("color") })
        assertEquals(8, face.all("Scene/ComplicationSlot").size)
        assertNull(face.one(".//ComplicationSlot[@slotId='8']"))
        assertNull(configs.one("ListConfiguration[@id='upperMode']"))
        listOf("original-weekdays-date", "date-icon-only", "weekday-arc", "graph-mode-only").forEach { assertNull(face.one(".//Group[@name='$it']")) }
        for (id in listOf("10", "1", "3", "11", "4", "5")) {
            assertEquals("0", slot(face, id).need("Variant[@mode='AMBIENT'][@target='alpha']").attr("value"))
        }
        for (layer in listOf("fixed-outer-indices", "compass-indices")) {
            assertEquals("0", face.need("Scene/Group[@name='$layer']/Variant[@mode='AMBIENT'][@target='alpha']").attr("value"))
        }
    }

    @Test fun upperRightMarkerIsOnlyInTheIndicatorStyle() {
        val content = ranged(face("apex"), "1")
        assertNotNull(content.one(".//Group[@name='outer-upper_right-indicator']/PartDraw[@name='value-indicator']/Ellipse"))
        assertEquals(2, content.all(".//PartDraw[@name='value-indicator']").size)
    }

    @Test fun trendHostCanvasUsesGlucoseOnlyGeometryAndIsIdempotent() {
        val path = Files.createTempFile("trend-host", ".xml")
        try {
            Files.writeString(path, """<WatchFace><Scene><ComplicationSlot><Complication type="RANGED_VALUE"><PartImage x="10" y="20" width="60" height="60"><Image resource="[COMPLICATION.MONOCHROMATIC_IMAGE]"/></PartImage><PartImage x="1" y="2" width="10" height="10"><Image resource="other"/></PartImage></Complication><Complication type="SHORT_TEXT"><PartImage x="0" y="0" width="60" height="60"><Image resource="[COMPLICATION.MONOCHROMATIC_IMAGE]"/></PartImage></Complication></ComplicationSlot></Scene></WatchFace>""")
            configureTrendIconGeometry(path)
            val root = parseXml(path)
            val image = root.need(".//Complication[@type='RANGED_VALUE']/PartImage")
            assertEquals(4, image.all("Transform").size)
            assertEquals("[COMPLICATION.RANGED_VALUE_MIN] == 40 && [COMPLICATION.RANGED_VALUE_MAX] == 260 ? -22.5 : 10", image.need("Transform[@target='x']").attr("value"))
            assertEquals("[COMPLICATION.RANGED_VALUE_MIN] == 40 && [COMPLICATION.RANGED_VALUE_MAX] == 260 ? 125 : 60", image.need("Transform[@target='width']").attr("value"))
            assertNull(root.one(".//Complication[@type='SHORT_TEXT']//Transform"))
            val once = Files.readString(path)
            configureTrendIconGeometry(path)
            assertEquals(once, Files.readString(path))
        } finally {
            Files.deleteIfExists(path)
        }
    }
}
