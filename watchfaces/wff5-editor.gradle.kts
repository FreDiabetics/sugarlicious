import java.awt.Color
import java.awt.RenderingHints
import java.awt.image.BufferedImage
import javax.imageio.ImageIO

// Samsung's WFF 5 editor crashes on a nested ColorConfiguration. A nested
// ListConfiguration supports the same option IDs and an explicit swatch per option.
object Wff5Editor {
    fun writeSwatch(file: File, palette: List<String>) {
        val image = BufferedImage(96, 96, BufferedImage.TYPE_INT_ARGB)
        val canvas = image.createGraphics()
        try {
            canvas.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON)
            palette.forEachIndexed { index, color ->
                canvas.color = Color(color.drop(1).toLong(16).toInt(), true)
                val start = index * 360 / palette.size
                val end = (index + 1) * 360 / palette.size
                canvas.fillArc(2, 2, 92, 92, 90 - start, start - end)
            }
        } finally {
            canvas.dispose()
        }
        ImageIO.write(image, "png", file)
    }

    fun labelNestedColors(resources: File) {
        val file = resources.resolve("values/outer_progress.xml")
        val labels = mapOf(
            "apex_solidaccent" to "Farbton",
            "apex_blackaccent" to "Farbton",
            "apex_metallicaccent" to "Farbton",
            "orbit_normal_accent" to "Farbton",
            "orbit_metallic_background" to "Hintergrund",
            "watchface_color_one" to "Farbton 1",
            "watchface_color_two" to "Farbton 2",
            "watchface_color_three" to "Farbton 3",
        )
        val strings = Regex("""<string name="([^"]+)">([^<]+)</string>""")
        file.writeText(strings.replace(file.readText()) { match ->
            val key = match.groupValues[1]
            val label = labels[key] ?: return@replace match.value
            """<string name="$key">$label</string>"""
        })
    }

    fun useNestedPaletteLists(resources: File) {
        val file = resources.resolve("raw/watchface.xml")
        var xml = file.readText()
        val childIds = Regex("""childSettingIds="([^"]+)"""").findAll(xml)
            .flatMap { it.groupValues[1].split(' ') }.toSet()
        val references = StringBuilder()
        val swatches = mutableMapOf<List<String>, String>()
        val configurations = Regex("""<ColorConfiguration [^>]*id="([^"]+)"[^>]*>.*?</ColorConfiguration>""")
        for (config in configurations.findAll(xml).toList()) {
            val setting = config.groupValues[1]
            if (setting !in childIds) continue
            val palettes = linkedMapOf<String, List<String>>()
            val list = Regex("""<ColorOption ([^>]+?)/>""").replace(config.value) { option ->
                val attrs = option.groupValues[1]
                val id = Regex("""\bid="([^"]+)"""").find(attrs)!!.groupValues[1]
                val palette = Regex("""colors="([^"]+)"""").find(attrs)!!.groupValues[1].split(' ')
                check(palettes.put(id, palette) == null)
                val icon = swatches.getOrPut(palette.map { it.uppercase() }) {
                    val resource = "editor_swatch_${setting.lowercase()}_${id.lowercase()}"
                    writeSwatch(resources.resolve("drawable-nodpi/$resource.png"), palette)
                    resource
                }
                val label = attrs.replace(Regex("""colors="[^"]+"\s*"""), "")
                """<ListOption $label icon="$icon"/>"""
            }.replace("ColorConfiguration", "ListConfiguration")
            xml = xml.replace(config.value, list)
            val selection = "[CONFIGURATION.$setting]"
            val defaultId = Regex("""defaultValue="([^"]+)"""").find(config.value)!!.groupValues[1]
            for (index in 0 until palettes.values.maxOf { it.size }) {
                val source = "[CONFIGURATION.$setting.$index]"
                if (source !in xml) continue
                val byColor = palettes.entries.groupBy { it.value[index] }
                val comparisons = Regex(Regex.escape(source) + """ (==|!=) (#[0-9A-Fa-f]{8})""")
                xml = comparisons.replace(xml) { match ->
                    val ids = byColor.getValue(match.groupValues[2])
                    val op = match.groupValues[1]
                    val join = if (op == "==") " || " else " &amp;&amp; "
                    ids.joinToString(join, "(", ")") { """$selection $op &quot;${it.key}&quot;""" }
                }
                if (source !in xml) continue
                // Publish each dynamic color once, including palettes sharing a channel.
                // Reuse the same reference mechanism as the existing watchface artwork.
                val fallback = palettes.getValue(defaultId)[index]
                val expression = palettes.entries.filter { it.value[index] != fallback }.foldRight(fallback) { entry, rest ->
                    """($selection == &quot;${entry.key}&quot; ? ${entry.value[index]} : $rest)"""
                }
                val name = "editor${setting}Color$index"
                references.append("""<PartDraw height="1" width="1" x="0" y="0" tintColor="$fallback"><Transform target="tintColor" value="$expression"/><Reference name="$name" source="tintColor" defaultValue="$fallback"/><Rectangle height="1" width="1" x="0" y="0"><Fill color="#01000000"/></Rectangle></PartDraw>""")
                xml = xml.replace(source, "[REFERENCE.$name]")
            }
            check("[CONFIGURATION.$setting." !in xml)
        }
        val scene = Regex("""<Scene\b[^>]*>""").find(xml) ?: error("Missing scene")
        file.writeText(xml.replaceRange(scene.range, scene.value + references))
    }

}

tasks.withType<Sync>().matching { it.name.endsWith("Wff5Resources") }.configureEach {
    doLast {
        Wff5Editor.labelNestedColors(destinationDir)
        Wff5Editor.useNestedPaletteLists(destinationDir)
    }
}
