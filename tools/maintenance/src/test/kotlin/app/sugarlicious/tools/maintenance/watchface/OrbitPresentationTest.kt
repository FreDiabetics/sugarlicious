package app.sugarlicious.tools.maintenance.watchface

import javax.imageio.ImageIO
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class OrbitPresentationTest {
    private val resources = watchfaceRepositoryRoot().resolve("watchfaces/sugarlicious-orbit/src/main/res")
    private val face = parseXml(resources.resolve("raw/watchface.xml"))
    private val metallicMode = "[CONFIGURATION.orbitDisplayMode] == \"normal\""
    private val accentColor = "[CONFIGURATION.normalAccent.0]"
    private val metallicRemainder = "#FF191919"
    private val customMode = "[CONFIGURATION.orbitDisplayMode] != \"normal\""
    private val customGradient = "$customMode && [CONFIGURATION.progressGradient] == \"TRUE\""

    @Test fun graphAndItsTapAreaEndAboveTheCurvedSlots() {
        val scene = face.need("Scene")
        val graph = scene.need("ComplicationSlot[Complication/Group[@name='graph-mode-only']]")
        val policy = graph.need("DefaultProviderPolicy")
        assertTrue(policy.attr("primaryProvider").endsWith(".NativeOrbitLayeredGraphComplication"))
        assertTrue(policy.attr("secondaryProvider").endsWith(".NativeOrbitGraphComplication"))
        val bounds = graph.need("BoundingBox")
        val bottom = bounds.attr("y").toInt() + bounds.attr("height").toInt()
        for (arc in scene.all("ComplicationSlot[@slotId='4' or @slotId='5']/BoundingArc")) {
            assertTrue(
                arc.attr("centerY").toInt() - bottom >= 8,
                "The graph must leave a visible gap above each lower complication",
            )
        }
        val panel = scene.need("Group[@name='dial']/Group[@name='upper-graph']/PartImage[@name='graph-panel']")
        assertEquals("$metallicMode ? #FF000000 : #FF101010", panel.need("Transform[@target='tintColor']").attr("value"))
        val mask = graph.need(".//PartImage[@renderMode='MASK']")
        val asset = panel.need("Image").attr("resource")
        assertEquals(asset, mask.need("Image").attr("resource"))
        val image = ImageIO.read(resources.resolve("drawable-nodpi/$asset.png").toFile())
        val bottomRow = image.height - 1
        val shoulder = image.width / 40

        fun alpha(x: Int, y: Int) = image.getRGB(x, y) ushr 24

        assertEquals(255, alpha(image.width / 2, bottomRow))
        for (x in listOf(shoulder, image.width - 1 - shoulder)) {
            assertEquals(0, alpha(x, bottomRow), "The bottom corners round inwards")
            assertEquals(255, alpha(x, bottomRow - shoulder), "The graph keeps its width above the rounded corners")
        }
        val tapTargets = scene.all("Group[@name='native-graph-popup-tap']//PartDraw[Launch]")
        assertTrue(tapTargets.isNotEmpty())
        val chartImages = graph.all(".//PartImage[Image[starts-with(@resource,'[COMPLICATION.')]]")
        val layouts =
            mapOf(
                "normal-graph-image" to (2 to 1),
                "custom-range-image" to (2 to 0),
                "normal-accent-guides" to (3 to 2),
                "normal-accent-dots" to (3 to 1),
                "custom-accent-range-image" to (3 to 0),
                "normal-layered-guides" to (4 to 3),
                "normal-layered-dots" to (4 to 2),
                "custom-layered-base" to (4 to 0),
                "custom-layered-range" to (4 to 1),
            )
        val packedImages = chartImages.filter { it.attr("name") in layouts }
        assertEquals(layouts.size, packedImages.size)
        val packedHeight = bounds.attr("height").toInt()
        for (image in packedImages) {
            assertEquals(bounds.attr("x"), image.attr("x"))
            assertEquals(bounds.attr("width"), image.attr("width"))
            val (rows, selectedRow) = layouts.getValue(image.attr("name"))
            assertEquals(packedHeight * rows, image.attr("height").toInt())
            assertEquals(bounds.attr("y").toInt() - selectedRow * packedHeight, image.attr("y").toInt())
        }
        val layered = graph.need(".//Compare[@expression='orbit_layered_normal']")
        val guideInk = layered.need("Group[@name='normal-graph-guide-ink']")
        assertEquals(accentColor, guideInk.need("Transform[@target='tintColor']").attr("value"))
        assertEquals("normal-layered-guides", guideInk.need("PartImage").attr("name"))
        assertEquals("", layered.need("PartImage[@name='normal-layered-dots']").attr("tintColor"))
        for (image in packedImages.filter { "layered" in it.attr("name") }) {
            assertEquals("[COMPLICATION.MONOCHROMATIC_IMAGE]", image.need("Image").attr("resource"))
        }
        for (part in tapTargets + listOf(panel, mask) + (chartImages - packedImages.toSet())) {
            for (dimension in listOf("x", "y", "width", "height")) {
                assertEquals(bounds.attr(dimension), part.attr(dimension))
            }
        }
        val cornerMasks = scene.all(".//PartDraw[@name='graph-rounded-corners']")
        assertEquals(2, cornerMasks.size)
        for (cornerMask in cornerMasks) {
            assertEquals("MASK", cornerMask.attr("renderMode"))
            assertEquals("19", cornerMask.need("RoundRectangle").attr("cornerRadiusX"))
            assertEquals("19", cornerMask.need("RoundRectangle").attr("cornerRadiusY"))
        }
    }

    @Test fun centerBatteryBackingFollowsTheProgressArc() {
        val dial = face.need("Scene/Group[@name='dial']")
        val backing = dial.need("Group[@name='center-disc']//PartDraw/Arc")
        val track = dial.need("Group[@name='battery']//PartDraw[1]/Arc")
        for (coordinate in listOf("centerX", "centerY", "width", "height", "startAngle", "endAngle", "direction")) {
            assertEquals(track.attr(coordinate), backing.attr(coordinate), coordinate)
        }
        val backingStroke = backing.need("Stroke")
        val trackStroke = track.need("Stroke")
        assertEquals("ROUND", backingStroke.attr("cap"))
        assertEquals(8.0, backingStroke.attr("thickness").toDouble() - trackStroke.attr("thickness").toDouble(), 0.001)
    }

    @Test fun editorOffersOnlyMetallicAndNormalWithoutABackgroundSetting() {
        val settings = face.need("UserConfigurations")
        val mode = settings.need("ListConfiguration[@id='orbitDisplayMode']")
        assertEquals("normal", mode.attr("defaultValue"))
        val options = mode.all("ListOption")
        assertEquals(listOf("normal", "custom"), options.map { it.attr("id") })
        val strings = parseXml(resources.resolve("values/outer_progress.xml"))
        assertEquals(
            listOf("Metallic", "Normal"),
            options.map { option -> strings.need("string[@name='${option.attr("displayName")}']").textContent },
        )
        assertTrue(settings.all("*[@id='originalMetalBackground']").isEmpty())
        val background = face.need("Scene/Group[@name='original-metal-background']/Condition")
        assertEquals(listOf("orbit_metal_10"), background.all("Compare/PartImage/Image").map { it.attr("resource") })
        assertEquals(metallicMode, background.need("Expressions/Expression").textContent)
        val custom = face.need("Scene/PartDraw[@name='custom-color-background']")
        assertEquals("$customMode ? 24 : 0", custom.need("Transform[@target='alpha']").attr("value"))
        for (id in listOf("primary", "secondary", "tertiary")) {
            val color = settings.need("ColorConfiguration[@id='$id']")
            assertEquals("70", color.attr("defaultValue"))
            assertTrue("#FFFF5F0D" in color.need("ColorOption[@id='70']").attr("colors"))
        }
    }

    @Test fun metallicUsesTheFourthHandsAndOneStrongSwatchPerPalette() {
        val settings = face.need("UserConfigurations")
        val hands = settings.need("ListConfiguration[@id='apexHands']")
        val fourth = hands.all("ListOption")[3].attr("id")
        assertEquals(fourth, hands.attr("defaultValue"))
        for (flavor in settings.all("Flavors/Flavor")) {
            assertEquals(fourth, flavor.need("Configuration[@id='apexHands']").attr("optionId"))
            assertTrue(flavor.all("Configuration[@id='originalMetalBackground']").isEmpty())
        }
        val primary = settings.need("ColorConfiguration[@id='primary']")
        val accent = settings.need("ColorConfiguration[@id='normalAccent']")
        assertEquals(primary.attr("defaultValue"), accent.attr("defaultValue"))
        val strongColors = primary.all("ColorOption").associate { it.attr("id") to it.attr("colors").split(" ").last() }
        assertEquals(strongColors, accent.all("ColorOption").associate { it.attr("id") to it.attr("colors") })
        val seconds = face.all("Scene/Group[@name='hands']//Group[AnalogClock/SecondHand]")
        assertEquals(24, seconds.size)
        for (hand in seconds) {
            assertTrue(hand.need("Transform[@target='tintColor']").attr("value").startsWith("$metallicMode ? $accentColor :"))
        }
    }

    @Test fun removedBackgroundAndDarkAccentAreAbsentFromTheScene() {
        assertTrue(face.all(".//Transform[contains(@value,'originalMetalBackground')]").isEmpty())
        assertTrue(face.all(".//Expression[contains(text(),'originalMetalBackground')]").isEmpty())
        assertTrue(face.all(".//Reference[@name='orbitNormalDarkAccent']").isEmpty())
    }

    @Test fun curvedComplicationBackingsAreContinuousInEveryMode() {
        val backings = face.all("Scene/ComplicationSlot[@slotId='4' or @slotId='5']//Group[contains(@name,'-background')]")
        assertEquals(4, backings.size)
        for (backing in backings) {
            assertEquals(1, backing.all("PartDraw/Arc").size)
            assertTrue(backing.all(".//Line").isEmpty(), backing.attr("name"))
            assertContains(backing.need("Transform[@target='tintColor']").attr("value"), "#FF000000")
        }
    }

    @Test fun metallicProgressUsesOpaqueBlackTracksAndOneSolidAccent() {
        val scene = face.need("Scene")
        val track = scene.need("Group[@name='outer-upper_left-available-track']/PartDraw[@name='progress-track']")
        assertContains(track.need("Transform[@target='alpha']").attr("value"), "? 255 : 77")
        assertContains(track.need("Arc/Stroke/Transform[@target='color']").attr("value"), "#FF000000")
        val gap = scene.need("ComplicationSlot[@slotId='7']/Complication[@type='RANGED_VALUE']//Group[@name='outer-upper_right-gap']")
        assertContains(gap.need("PartDraw[@name='filled-progress']/Arc/Stroke/Transform[@target='color']").attr("value"), accentColor)
        assertContains(gap.need("PartDraw[@name='filled-progress-local-gradient']/Transform[@target='alpha']").attr("value"), customGradient)
        val steps = gap.need("ancestor::Complication")
        assertEquals("#FF000000", scene.need("PartDraw[@name='metallic-outer-progress-frames']/Arc[@startAngle='19']/Stroke").attr("color"))
        assertEquals("[REFERENCE.orbitOuterTextInk]", steps.need("PartText//Font").attr("color"))
        assertEquals("$metallicMode ? #FFFFFFFF : [REFERENCE.orbitSecondary0]", scene.need("PartDraw[@name='orbitOuterTextInk']/Transform[@target='tintColor']").attr("value"))
        assertEquals(
            "$metallicMode ? $accentColor : [REFERENCE.orbitSecondary0]",
            steps.need("Group[@name='step-icon-theme-ink']//Fill/Transform[@target='color']").attr("value"),
        )
    }

    @Test fun grayMetallicUsesBrightOrangeWhiteTextAndAGrayLowerLeftTrack() {
        val scene = face.need("Scene")

        fun assertGrayValue(path: String, value: String) {
            assertTrue(scene.need(path).attr("value").startsWith("$metallicMode ? $value :"), path)
        }

        assertEquals("$metallicMode ? $accentColor : [REFERENCE.orbitSecondary0]", scene.need("PartDraw[@name='orbitMetalInk']/Transform[@target='tintColor']").attr("value"))
        for (reference in listOf("orbitMinuteInk", "orbitOuterTextInk")) {
            assertTrue(scene.need("PartDraw[@name='$reference']/Transform[@target='tintColor']").attr("value").startsWith("$metallicMode ? #FFFFFFFF :"))
        }
        val battery = "Group[@name='dial']/Group[@name='battery']//Group[@name='battery-progress-fill']/PartDraw[1]"
        assertTrue(scene.need("$battery/Arc/Stroke/Transform[@target='color']").attr("value").startsWith("$metallicMode ? $accentColor : [REFERENCE.orbitSecondary2]"))
        val steps = "ComplicationSlot[@slotId='7']/Complication[@type='RANGED_VALUE']"
        assertGrayValue("$steps/Group[@name='step-icon-theme-ink']//Fill/Transform[@target='color']", accentColor)
        assertGrayValue("$steps//Group[@name='outer-upper_right-ticks']/PartDraw[@name='tick-0']//Stroke/Transform[@target='color']", accentColor)
        val dial = scene.need("Group[@name='dial']")
        assertTrue(dial.all("Group[@name='minute-markers']//Stroke").all { it.attr("color") == "[REFERENCE.orbitMinuteInk]" })
        for (index in dial.all("Group[@name='indices']//PartImage[@name='hour-indices']")) {
            assertTrue(index.need("Transform[@target='tintColor']").attr("value").startsWith("$metallicMode ? #FFFFFFFF :"))
        }
        for (font in scene.all(".//Font[not(ancestor::Group[@name='date-capsule'])]")) {
            if (font.attr("color") != "[REFERENCE.orbitOuterTextInk]") {
                assertTrue(font.need("Transform[@target='color']").attr("value").startsWith("$metallicMode ? #FFFFFFFF :"))
            }
        }
        for ((slotId, textCount) in mapOf("3" to 7, "4" to 4, "5" to 4)) {
            val texts = scene.need("ComplicationSlot[@slotId='$slotId']").all("Complication//PartText//Font")
            assertEquals(textCount, texts.size)
            for (text in texts) {
                assertTrue(text.need("Transform[@target='color']").attr("value").startsWith("$metallicMode ? #FFFFFFFF :"))
            }
        }
        for (track in listOf("round-track", "round-goal-track")) {
            val base = "ComplicationSlot[@slotId='3']/Complication/Group[@name='$track']"
            assertEquals("$metallicMode ? #FFFFFFFF : [REFERENCE.orbitPrimary1]", scene.need("$base/Transform[@target='tintColor']").attr("value"))
            assertEquals(
                "$metallicMode ? $metallicRemainder : #FF505050",
                scene.need("$base/PartDraw/Arc/Stroke/Transform[@target='color']").attr("value"),
            )
        }
    }

    @Test fun outerCaptionsUseTheSameRadiusAndTextPalette() {
        val allOuterCaptions = face.all("Scene/ComplicationSlot[@slotId='10' or @slotId='7' or @slotId='11']/Complication/PartText/TextCircular")
        val diameter = face.need("Scene/ComplicationSlot[@slotId='10']/Complication/PartText/TextCircular").attr("width")
        assertEquals(7, allOuterCaptions.size)
        for (caption in allOuterCaptions) {
            assertEquals(diameter, caption.attr("width"))
            assertEquals(diameter, caption.attr("height"))
            assertEquals("[REFERENCE.orbitOuterTextInk]", caption.need("Font").attr("color"))
        }
    }

    @Test fun outerProgressStylesUseTheSameFrameAndContrastingNormalColors() {
        val scene = face.need("Scene")
        val tickRails =
            scene.all("Group[contains(@name,'-available-track')]/PartDraw[@name='progress-track']") +
                scene.all("ComplicationSlot[@slotId='7']//Group[contains(@name,'-ticks')]/PartDraw[@name='progress-track']")
        assertEquals(4, tickRails.size)
        for (rail in tickRails) {
            assertTrue(rail.need("Arc/Stroke/Transform[@target='color']").attr("value").startsWith("$metallicMode ? #FF000000 :"))
        }
        val frames = scene.need("PartDraw[@name='metallic-outer-progress-frames']")
        assertEquals("$metallicMode ? 255 : 0", frames.need("Transform[@target='alpha']").attr("value"))
        assertEquals("0", frames.need("Variant[@mode='AMBIENT']").attr("value"))
        val arcs = frames.all("Arc")
        assertEquals(3, arcs.size)
        val positions = mapOf("10" to "upper_left", "7" to "upper_right", "11" to "lower_right")
        for ((index, entry) in positions.entries.withIndex()) {
            val (id, position) = entry
            val slot = scene.need("ComplicationSlot[@slotId='$id']")
            val track = arcs[index]
            assertTrue(frames in slot.all("preceding-sibling::PartDraw"))
            for (art in slot.all("Complication[@type='RANGED_VALUE' or @type='GOAL_PROGRESS']")) {
                val styles = art.all("Condition/Compare/Group[starts-with(@name,'outer-')]")
                assertTrue(styles.size >= 3)
                for (style in styles) {
                    assertTrue(style.all("Transform[@target='alpha']").isEmpty())
                    val kind = style.attr("name").substringAfterLast('-')
                    val gate = style.need("ancestor::Condition[1]/Expressions/Expression").textContent
                    assertContains(gate, "[CONFIGURATION.outer_progress_$position] == \"$kind\"")
                }
                val indicator = art.need(".//Group[contains(@name,'-indicator')]/PartDraw[contains(@name,'value-indicator')]/Ellipse")
                val stroke = track.need("Stroke")
                assertEquals("#FF000000", stroke.attr("color"))
                assertEquals(indicator.attr("width").toDouble() + indicator.need("Stroke").attr("thickness").toDouble(), stroke.attr("thickness").toDouble(), 0.001)
                for (paint in art.all(".//Group[contains(@name,'-gap') or contains(@name,'-indicator')]/PartDraw[@name='filled-progress' or @name='full-progress-bar']/Arc")) {
                    assertEquals(track.attrs(), paint.attrs())
                    val barStroke = paint.need("Stroke")
                    assertEquals(stroke.attr("cap"), barStroke.attr("cap"))
                    assertEquals(3.482, (stroke.attr("thickness").toDouble() - barStroke.attr("thickness").toDouble()) / 2, 0.001)
                    val color = barStroke.need("Transform[@target='color']").attr("value")
                    assertContains(color, accentColor)
                    assertContains(color, "[REFERENCE.orbitSecondary2]")
                }
                val remainders = art.all(".//Group[contains(@name,'-gap')]/PartDraw[starts-with(@name,'remain') or @name='zero-track']/Arc/Stroke")
                assertTrue(remainders.isNotEmpty())
                for (paint in remainders) {
                    assertEquals("$metallicMode ? $metallicRemainder : [REFERENCE.orbitSecondary1]", paint.need("Transform[@target='color']").attr("value"))
                    assertContains(paint.need("ancestor::PartDraw/Transform[@target='alpha']").attr("value"), "$metallicMode ? 255 : 77")
                }
                if (id != "7") {
                    val availableTrack = scene.need("Group[@name='outer-$position-available-track']")
                    val rail = availableTrack.need("PartDraw[@name='progress-track']")
                    assertTrue(frames in availableTrack.all("preceding-sibling::PartDraw"))
                    assertEquals(rail.need("Arc").attrs(), track.attrs())
                }
                for (overlay in art.all(".//Group[contains(@name,'-gap') or contains(@name,'-indicator') or contains(@name,'-ticks')]/PartDraw[contains(@name,'-gradient')]")) {
                    assertContains(overlay.need("Transform[@target='alpha']").attr("value"), customGradient)
                }
            }
        }
    }

    @Test fun metallicAccentChangesOnlyInkAndTheGraphPopupTarget() {
        val scene = face.need("Scene")
        val references = scene.all(".//*[@*[contains(.,'$accentColor')]]")
        assertTrue(references.isNotEmpty())
        for (reference in references) {
            assertTrue(reference.tagName == "Transform" && reference.attr("target") in setOf("color", "tintColor"))
        }
        val selectors = scene.all(".//Expression[contains(text(),'$accentColor')]")
        assertTrue(selectors.isNotEmpty())
        for (selector in selectors) {
            val comparison = selector.need("../../Compare[@expression='${selector.attr("name")}']")
            val hitArea = comparison.all("*").single()
            hitArea.need("Launch")
            assertEquals("#01000000", hitArea.need("Rectangle/Fill").attr("color"))
        }
    }

    @Test fun metallicUsesGrayBatteryTrackAndNormalUsesStrongBatteryFill() {
        val scene = face.need("Scene")
        val dial = scene.need("Group[@name='dial']")
        val batteryTrack = dial.need("Group[@name='battery']/Group[@name='battery-graph']/PartDraw[1]")
        assertEquals("$metallicMode ? 255 : 60", batteryTrack.need("Transform[@target='alpha']").attr("value"))
        assertEquals("$metallicMode ? $metallicRemainder : [REFERENCE.orbitSecondary0]", batteryTrack.need("Arc/Stroke/Transform[@target='color']").attr("value"))
        val batteryFill = dial.need("Group[@name='battery']//Group[@name='battery-progress-fill']")
        assertEquals("255", batteryFill.attr("alpha"))
        val date = dial.need("Group[@name='indices']/Group[@name='date-capsule']")
        assertEquals("$metallicMode ? 255 : 55", date.need("PartDraw/Transform[@target='alpha']").attr("value"))
        assertEquals("$metallicMode ? #FF000000 : [REFERENCE.orbitSecondary1]", date.need("PartDraw/RoundRectangle/Fill/Transform[@target='color']").attr("value"))
        assertEquals("$metallicMode ? #FFFFFFFF : [REFERENCE.orbitTertiary0]", date.need("PartText//Font/Transform[@target='color']").attr("value"))
        assertEquals("#FF000000", date.need("PartDraw/RoundRectangle/Fill").attr("color"))
        assertEquals("#FFFFFFFF", date.need("PartText//Font").attr("color"))
        assertTrue(date.all("PartDraw/RoundRectangle/Stroke").isEmpty())
    }

    @Test fun bothModesUseTheSameReadableInactiveTicksAndFullLengthActiveTicks() {
        val scene = face.need("Scene")
        val ticks = scene.all("ComplicationSlot/Complication//Group[contains(@name,'-ticks')]/PartDraw[Line and not(contains(@name,'-gradient'))]")
        assertEquals(70, ticks.size)
        for (tick in ticks) {
            val alpha = tick.need("Transform[@target='alpha']").attr("value")
            assertContains(alpha, "255 : 77")
            assertTrue("[CONFIGURATION.orbitDisplayMode]" !in alpha)
            val line = tick.need("Line")
            val paint = line.need("Stroke/Transform[@target='color']").attr("value")
            assertEquals("$metallicMode ? $accentColor : (($alpha) == 255 ? [REFERENCE.orbitSecondary2] : [REFERENCE.orbitSecondary0])", paint)

            fun startWhenInactive(axis: String): Double {
                val value = line.all("Transform[@target='start$axis']").single().attr("value")
                assertTrue(value.startsWith("($alpha) == 77 ?"))
                assertEquals(line.attr("start$axis"), value.substringAfterLast(" : ").trimEnd(')'))
                return value.substringAfter(") == 77 ? ").substringBefore(" : ").toDouble()
            }

            val dx = line.attr("endX").toDouble() - startWhenInactive("X")
            val dy = line.attr("endY").toDouble() - startWhenInactive("Y")
            val inactiveLength = kotlin.math.hypot(dx, dy)
            val activeDx = line.attr("endX").toDouble() - line.attr("startX").toDouble()
            val activeDy = line.attr("endY").toDouble() - line.attr("startY").toDouble()
            assertEquals(10.0, inactiveLength, 0.001)
            assertTrue(inactiveLength < kotlin.math.hypot(activeDx, activeDy))
        }
        assertTrue(scene.all("Group[@name='outer-upper_left-delta-scale' or @name='outer-lower_right-age-scale']").isEmpty())
    }
}
