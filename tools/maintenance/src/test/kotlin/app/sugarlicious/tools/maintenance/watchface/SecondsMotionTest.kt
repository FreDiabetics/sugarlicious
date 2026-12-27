package app.sugarlicious.tools.maintenance.watchface

import java.nio.file.Path
import kotlin.test.*

class SecondsMotionTest {
    @Test fun `tick choice preserves color off ambient and all handset choices`() {
        val res = Path.of(System.getProperty("maintenance.sharedRoot")).resolve("watchfaces/sugarlicious-orbit/src/main/res")
        val face = parseXml(res.resolve("raw/watchface.xml"))
        val strings = parseXml(res.resolve("values/strings.xml"))
        configureOrbitSecondsMotion(face, strings)
        configureOrbitSecondsMotion(face, strings)
        val config = face.need("UserConfigurations/ListConfiguration[@id='secondSweep']")
        assertEquals("1", config.attr("defaultValue"))
        assertEquals(listOf("0", "0_tick", "1", "1_tick", "2", "2_tick", "3"), config.children().map { it.attr("id") })
        val hands = face.need("Scene/Group[@name='hands']")
        val ticks = hands.all(".//SecondHand[Tick]")
        val smooth = hands.all(".//SecondHand[Sweep]")
        assertEquals(30, ticks.size)
        assertEquals(32, smooth.size)
        assertEquals("0", hands.need("Variant[@mode='AMBIENT'][@target='alpha']").attr("value"))
        val balance = hands.need(".//Group[@name='balance-seconds']")
        assertContains(balance.need("Transform[@target='alpha']").attr("value"), "[CONFIGURATION.secondSweep] != \"3\"")
        assertEquals("0", balance.need("Variant[@mode='AMBIENT']").attr("value"))
        assertEquals(setOf("base_hands_sec", "base_hands_sec_shadow"), balance.all(".//SecondHand[Sweep]").map { it.attr("resource") }.toSet())
        val motionChoices = hands.all(".//Condition[Expressions/Expression[starts-with(@name,'seconds_motion_')]]")
        assertEquals(15, motionChoices.size)
        motionChoices.forEach { choice ->
            val tick = choice.need("Compare[.//SecondHand[Tick]]")
            val sweep = choice.need("Compare[.//SecondHand[Sweep]]")
            val resources = tick.all(".//SecondHand").map { it.attr("resource") }
            assertEquals(2, resources.size)
            assertEquals(resources, sweep.all(".//SecondHand").map { it.attr("resource") })
            val tickGate = choice.need("Expressions/Expression[@name='${tick.attr("expression")}']").textContent
            val sweepGate = choice.need("Expressions/Expression[@name='${sweep.attr("expression")}']").textContent
            assertEquals("!$tickGate", sweepGate)
            listOf("0_tick", "1_tick", "2_tick").forEach { option ->
                assertContains(tickGate, "[CONFIGURATION.secondSweep] == \"$option\"")
            }
            assertEquals(
                tick.need("Group/Transform[@target='tintColor']").attr("value"),
                sweep.need("Group/Transform[@target='tintColor']").attr("value"),
            )
        }
        ticks.forEach { hand ->
            assertEquals("0.1", hand.need("Tick").attr("duration"))
            assertEquals("0.2", hand.need("Tick").attr("strength"))
            assertEquals("0", hand.need("Variant[@mode='AMBIENT']").attr("value"))
            val gates =
                generateSequence(hand.parentNode) { it.parentNode }
                    .filterIsInstance<org.w3c.dom.Element>()
                    .filter { it.tagName == "Condition" }
                    .flatMap { it.all("Expressions/Expression").asSequence() }
            assertTrue(gates.any { "[CONFIGURATION.secondSweep]" in it.textContent })
        }
        val styles = face.need("UserConfigurations/ListConfiguration[@id='apexHands']").children().map { it.attr("id") }
        assertEquals(listOf("0", "15", "1", "2", "3", "ultra_progress", "ultra_analog", "balance"), styles)
        val ambient = face.need("Scene/Group[@name='ambient-native-clock']")
        assertEquals("255", ambient.need("Variant[@mode='AMBIENT'][@target='alpha']").attr("value"))
        assertNull(ambient.one(".//SecondHand"))
        val options = ambient.all("Condition/Expressions/Expression")
        val branches = ambient.all("Condition/Compare")
        assertEquals(7, branches.size)
        styles.forEach { style ->
            val gate = options.single { "[CONFIGURATION.apexHands] == \"$style\"" in it.textContent }
            val clock = branches.single { it.attr("expression") == gate.attr("name") }.need("AnalogClock")
            assertNotNull(clock.one("HourHand"))
            assertNotNull(clock.one("MinuteHand"))
        }
        assertNull(face.one("UserConfigurations/ListConfiguration[@id='secondsMotion']"))
    }
}
