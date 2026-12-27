package app.sugarlicious.mobile

import org.w3c.dom.Element
import java.io.InputStream
import javax.xml.parsers.DocumentBuilderFactory
import kotlin.math.roundToInt

internal data class NativeSlotBounds(
    val kind: String,
    val x: Float,
    val y: Float,
    val width: Float,
    val height: Float,
    val startAngle: Float = 0f,
    val endAngle: Float = 360f,
    val thickness: Float = 0f,
)

internal data class NativeWatchSlot(
    val id: Int,
    val supportedTypes: Set<String>,
    val bounds: NativeSlotBounds,
    val provider: String = "",
    val providerType: String = "",
    val systemProvider: String = "",
    val displayName: String = "",
    val templates: Map<String, NativeSlotTemplate> = emptyMap(),
)

internal data class NativeSlotText(
    val bounds: NativeSlotBounds,
    val size: Float,
    val expression: String,
    val clockwise: Boolean = true,
    val align: String = "CENTER",
    val emptyTitleY: Float? = null,
    val therapyUnitFormatting: Boolean = false,
    val color: Int = 0xFFFFFFFF.toInt(),
    val letterSpacing: Float = 0f,
    val requiresIcon: Boolean? = null,
)

internal data class NativeSlotTemplate(
    val texts: List<NativeSlotText>,
    val icon: NativeSlotBounds?,
    val track: NativeSlotBounds?,
    val iconAngle: Float = 0f,
    val iconColor: Int = 0xFFFFFFFF.toInt(),
    val trackColor: Int = 0xFF454545.toInt(),
    val fillColor: Int = 0xFFFFFFFF.toInt(),
    val trackClockwise: Boolean = true,
    val fillStartAngle: Float? = null,
    val fillClockwise: Boolean = true,
    val trackGapDegrees: Float = 0f,
    val progressStyle: String = "",
    val ticks: List<NativeTick> = emptyList(),
    val cgmTicks: List<NativeTick> = emptyList(),
)

internal data class NativeTick(
    val x1: Float,
    val y1: Float,
    val x2: Float,
    val y2: Float,
    val thickness: Float,
)

internal fun nativeArcSweep(start: Float, end: Float, clockwise: Boolean): Float {
    val difference = if (clockwise) end - start else start - end
    val normalized = ((difference % 360f) + 360f) % 360f
    val sweep = if (normalized == 0f && difference != 0f) 360f else normalized
    return if (clockwise) sweep else -sweep
}

private fun Element.elements(tag: String): List<Element> = getElementsByTagName(tag).let { nodes -> (0 until nodes.length).mapNotNull { nodes.item(it) as? Element } }

private fun Element.num(name: String, default: Float = 0f): Float = getAttribute(name).toFloatOrNull() ?: default

private fun Element.iconRequirement(): Boolean? {
    val branches = generateSequence(parentNode as? Element) { it.parentNode as? Element }
    return branches
        .filter { it.tagName == "Compare" || it.tagName == "Default" }
        .firstNotNullOfOrNull { branch ->
            val condition = branch.parentNode as? Element ?: return@firstNotNullOfOrNull null
            val fallback = branch.tagName == "Default"
            val compare = if (fallback) condition.elements("Compare").singleOrNull { it.parentNode === condition } else branch
            val name = compare?.getAttribute("expression") ?: return@firstNotNullOfOrNull null
            val expression =
                condition
                    .elements("Expression")
                    .firstOrNull {
                        it.parentNode.parentNode === condition && it.getAttribute("name") == name
                    }?.textContent
                    ?.trim()
            when (expression) {
                "[COMPLICATION.MONOCHROMATIC_IMAGE] != null" -> !fallback
                "[COMPLICATION.MONOCHROMATIC_IMAGE] == null" -> fallback
                else -> null
            }
        }
}

private fun nativeLiteralColor(value: String): Int? =
    value
        .removePrefix("#")
        .takeIf { value.startsWith('#') && it.length in setOf(6, 8) }
        ?.toLongOrNull(16)
        ?.let { if (value.length == 7) (it or 0xFF000000L).toInt() else it.toInt() }

internal fun resolveNativeFontColor(value: String, palettes: Map<String, List<Int>>): Int {
    nativeLiteralColor(value)?.let { return it }
    val reference = Regex("\\[CONFIGURATION\\.([A-Za-z0-9_]+)\\.([0-9]+)]").matchEntire(value)
    if (reference != null) return palettes[reference.groupValues[1]]?.getOrNull(reference.groupValues[2].toInt()) ?: 0xFFFFFFFF.toInt()
    if (value == "[COMPLICATION.RANGED_VALUE_COLORS]") return (palettes["materialAccent"] ?: palettes["tertiary"] ?: palettes["secondary"])?.firstOrNull() ?: 0xFFFFFFFF.toInt()
    return 0xFFFFFFFF.toInt()
}

private val orbitModeColor = Regex("""\[CONFIGURATION\.orbitDisplayMode]\s*(==|!=)\s*"normal"\s*\?\s*(.+?)\s*:\s*(.+)""")

private fun selectedOrbitColor(value: String, metallic: Boolean): String {
    val result = orbitModeColor.matchEntire(value) ?: return value
    val takeFirst = (result.groupValues[1] == "==") == metallic
    return result.groupValues[if (takeFirst) 2 else 3]
}

private val orbitOpacity = Regex("""\[CONFIGURATION\.orbitDisplayMode]\s*==\s*"normal"\s*\?\s*(\d+)\s*:\s*(\d+)""")

private fun Element.directTransforms() = elements("Transform").filter { it.parentNode === this }

private fun Element.previewColor(attribute: String, metallic: Boolean): String {
    val transform = directTransforms().firstOrNull { it.getAttribute("target") == attribute }
    return transform?.getAttribute("value")?.let { value ->
        selectedOrbitColor(value, metallic).takeIf { it != value || nativeLiteralColor(it) != null }
    } ?: getAttribute(attribute)
}

private fun templateFor(
    element: Element,
    color: (String) -> Int,
    defaultApexPalette: String,
    orbitMetallic: Boolean,
    listDefaults: Map<String, String>,
): NativeSlotTemplate {
    val paletteNames = setOf("apex-normal-palette", "apex-user-palette", "apex-provider-palette")

    fun Element.inSelectedPalette(): Boolean =
        generateSequence(this) { it.parentNode as? Element }
            .takeWhile { it !== element }
            .none { it.getAttribute("name") in paletteNames && it.getAttribute("name") != defaultApexPalette }

    fun Element.parentOffset(axis: String): Float =
        generateSequence(parentNode as? Element) { it.parentNode as? Element }
            .takeWhile { it !== element }
            .sumOf { it.num(axis).toDouble() }
            .toFloat()

    fun NativeSlotBounds.inComplication(node: Element): NativeSlotBounds =
        copy(x = x + node.parentOffset("x"), y = y + node.parentOffset("y"))

    fun artworkColor(node: Element?, attribute: String): Int {
        var owner = node
        var expression = node?.previewColor(attribute, orbitMetallic).orEmpty()
        var alpha = 1f
        while (owner != null && owner !== element) {
            if (expression.isBlank()) expression = owner.previewColor("tintColor", orbitMetallic)
            val modeOpacity =
                owner
                    .directTransforms()
                    .firstOrNull { it.getAttribute("target") == "alpha" }
                    ?.getAttribute("value")
                    ?.let(orbitOpacity::find)
                    ?.groupValues
                    ?.get(if (orbitMetallic) 1 else 2)
                    ?.toFloatOrNull()
            alpha *= (modeOpacity ?: owner.getAttribute("alpha").toFloatOrNull())?.div(255f) ?: 1f
            owner = owner.parentNode as? Element
        }
        val argb = color(expression)
        return (argb and 0x00FFFFFF) or ((((argb ushr 24) * alpha).roundToInt().coerceIn(0, 255)) shl 24)
    }
    val texts =
        element
            .elements("PartText")
            .filter { it.inSelectedPalette() }
            .mapNotNull { part ->
                val circular = part.elements("TextCircular").firstOrNull()
                val font = part.elements("Font").firstOrNull() ?: return@mapNotNull null
                val expression = part.elements("Parameter").joinToString(" ") { it.getAttribute("expression") }
                if (!expression.contains("COMPLICATION.TEXT") && !expression.contains("COMPLICATION.TITLE")) return@mapNotNull null
                val bounds =
                    if (circular != null) {
                        NativeSlotBounds("BoundingArc", circular.num("centerX") - circular.num("width") / 2, circular.num("centerY") - circular.num("height") / 2, circular.num("width"), circular.num("height"), circular.num("startAngle"), circular.num("endAngle"), font.num("size"))
                    } else {
                        NativeSlotBounds("BoundingBox", part.num("x"), part.num("y"), part.num("width"), part.num("height"))
                    }
                val emptyTitleY =
                    part
                        .elements("Transform")
                        .firstOrNull { it.getAttribute("target") == "y" }
                        ?.getAttribute("value")
                        ?.let { value ->
                            Regex("""\[COMPLICATION\.TITLE]\s*==\s*""(?:\s*\|\|[^?]*)?\s*\)*\s*\?\s*(-?[0-9.]+)\s*:""")
                                .find(value)
                                ?.groupValues
                                ?.get(1)
                                ?.toFloatOrNull()
                        }
                val contentExpression =
                    when {
                        expression.contains("COMPLICATION.TITLE") && expression.contains("COMPLICATION.TEXT") ->
                            part.elements("Parameter").joinToString(" ") { parameter -> if (parameter.getAttribute("expression").contains("COMPLICATION.TITLE")) "[COMPLICATION.TITLE]" else "[COMPLICATION.TEXT]" }
                        expression.contains("COMPLICATION.TITLE") -> "[COMPLICATION.TITLE]"
                        else -> "[COMPLICATION.TEXT]"
                    }
                NativeSlotText(bounds.inComplication(part), font.num("size", 24f), contentExpression, circular?.getAttribute("direction") != "COUNTER_CLOCKWISE", circular?.getAttribute("align") ?: "CENTER", emptyTitleY?.plus(part.parentOffset("y")), expression.contains("numberFormat"), color(font.previewColor("color", orbitMetallic)), font.num("letterSpacing", 0f), part.iconRequirement())
            }.distinctBy { it.bounds to it.requiresIcon }
    val image = element.elements("PartImage").firstOrNull { it.inSelectedPalette() && it.elements("Image").any { image -> image.getAttribute("resource").contains("COMPLICATION") } }
    val maskFill = image?.takeIf { it.getAttribute("renderMode") == "MASK" }?.let { (it.parentNode as? Element)?.elements("Fill")?.firstOrNull() }
    val track = element.elements("Arc").firstOrNull { it.inSelectedPalette() && it.num("startAngle") != it.num("endAngle") }
    val progress = element.elements("Group").firstOrNull { it.inSelectedPalette() && it.getAttribute("name").startsWith("outer-") && it.getAttribute("name").endsWith("-gap") }
    val position = progress?.getAttribute("name")?.removePrefix("outer-")?.removeSuffix("-gap")
    val style = listDefaults["outer_progress_$position"].orEmpty()

    fun readTicks(name: String): List<NativeTick> {
        if (style != "ticks") return emptyList()
        return element
            .elements("Group")
            .firstOrNull { it.inSelectedPalette() && it.getAttribute("name") == name }
            ?.elements("Line")
            .orEmpty()
            .filter { it.elements("Stroke").firstOrNull()?.getAttribute("color") != "#FF000000" }
            .filterNot { (it.parentNode as? Element)?.getAttribute("name")?.startsWith("delta-zero-highlight") == true }
            .map { line ->
                NativeTick(line.num("startX"), line.num("startY"), line.num("endX"), line.num("endY"), line.elements("Stroke").firstOrNull()?.num("thickness") ?: 5f)
            }.distinctBy { listOf(it.x1, it.y1, it.x2, it.y2) }
    }

    val fill =
        element
            .elements("PartDraw")
            .firstOrNull { it.inSelectedPalette() && it.getAttribute("name") == "filled-progress" }
            ?.elements("Arc")
            ?.firstOrNull()
            ?: element.elements("Arc").firstOrNull { it.inSelectedPalette() && it.num("startAngle") == it.num("endAngle") }
    return NativeSlotTemplate(
        texts,
        image?.let { icon ->
            val artwork = generateSequence(icon) { it.parentNode as? Element }.takeWhile { it !== element }.toList()
            val x = artwork.sumOf { it.num("x").toDouble() }.toFloat()
            val y = artwork.sumOf { it.num("y").toDouble() }.toFloat()
            NativeSlotBounds("BoundingBox", x, y, icon.num("width"), icon.num("height"))
        },
        track?.let { NativeSlotBounds("BoundingArc", it.num("centerX") - it.num("width") / 2, it.num("centerY") - it.num("height") / 2, it.num("width"), it.num("height"), it.num("startAngle"), it.num("endAngle"), it.elements("Stroke").firstOrNull()?.num("thickness", 10f) ?: 10f).inComplication(it) },
        image?.num("angle") ?: 0f,
        iconColor = if (maskFill != null) artworkColor(maskFill, "color") else artworkColor(image, "tintColor"),
        trackColor = artworkColor(track?.elements("Stroke")?.firstOrNull(), "color"),
        fillColor = artworkColor(fill?.elements("Stroke")?.firstOrNull(), "color"),
        trackClockwise = track?.getAttribute("direction") != "COUNTER_CLOCKWISE",
        fillStartAngle = fill?.num("startAngle"),
        fillClockwise = fill?.getAttribute("direction") != "COUNTER_CLOCKWISE",
        progressStyle = style,
        ticks = readTicks("outer-$position-ticks"),
        cgmTicks = readTicks("outer-$position-cgm-ticks"),
        trackGapDegrees =
            track
                ?.elements("Transform")
                ?.firstOrNull { it.getAttribute("target") == "endAngle" }
                ?.getAttribute("value")
                ?.let {
                    Regex("clamp\\([0-9.]+\\s*\\+\\s*([0-9.]+)\\s*\\+")
                        .find(it)
                        ?.groupValues
                        ?.get(1)
                        ?.toFloatOrNull()
                } ?: 0f,
    )
}

internal fun nativeSlotPreviewBounds(bounds: NativeSlotBounds): NativeSlotBounds =
    if (bounds.kind == "BoundingArc" && bounds.width >= 400f) bounds.copy(thickness = maxOf(88f, bounds.thickness + 24f)) else bounds

/** Unwrap clockwise angles into this slot's revolution; Kotlin remainder may otherwise be negative. */
internal fun nativePreviewAngle(dx: Float, dy: Float, startAngle: Float): Float =
    ((Math.toDegrees(kotlin.math.atan2(dx, -dy).toDouble()).toFloat() - startAngle + 720f) % 360f) + startAngle

/** Ownership mask may grow into a free angular gap, never into another outer slot. */
internal fun nativeSlotPreviewContentBounds(bounds: NativeSlotBounds, siblings: List<NativeSlotBounds>): NativeSlotBounds {
    if (bounds.kind != "BoundingArc" || bounds.width < 400f) return bounds
    val neighbors = siblings.filter { it != bounds && it.kind == "BoundingArc" && it.width >= 400f }
    val before = neighbors.minOfOrNull { (bounds.startAngle - it.endAngle + 360f) % 360f } ?: 0f
    val after = neighbors.minOfOrNull { (it.startAngle - bounds.endAngle + 360f) % 360f } ?: 0f
    return bounds.copy(thickness = bounds.thickness + 24f, startAngle = bounds.startAngle - minOf(8f, before / 2f), endAngle = bounds.endAngle + minOf(8f, after / 2f))
}

internal fun nativeSlotPreviewEntries(slots: List<NativeWatchSlot>): List<NativeWatchSlot> = slots.filterNot { it.providerType in setOf("SMALL_IMAGE", "LARGE_IMAGE") }

private const val OUTER_DELTA_SLOT = 10
private const val OUTER_VALUE_AGE_SLOT = 11

internal fun currentNativeSlotId(legacyId: Int): Int =
    when (legacyId) {
        0 -> OUTER_DELTA_SLOT
        2 -> OUTER_VALUE_AGE_SLOT
        else -> legacyId
    }

/** Display order only; IDs and their provider assignments remain unchanged. */
internal fun nativeSlotEditorOrder(faceIndex: Int, slots: List<NativeWatchSlot>): List<NativeWatchSlot> {
    val order =
        if (faceIndex == 0) {
            listOf(OUTER_DELTA_SLOT, 1, 4, 5, 3, OUTER_VALUE_AGE_SLOT, 6)
        } else {
            listOf(OUTER_DELTA_SLOT, 7, 4, 5, 3, OUTER_VALUE_AGE_SLOT)
        }
    val entries = nativeSlotPreviewEntries(slots)
    return order.mapNotNull { id -> entries.firstOrNull { it.id == id } } + entries.filter { it.id !in order }
}

internal fun isNativeSlotEditable(slot: NativeWatchSlot): Boolean =
    slot.provider.substringBefore('/') == "app.sugarlicious" &&
        slot.provider.substringAfter('/', "").startsWith("app.sugarlicious.complications.")

internal fun eligibleNativeVariants(slot: NativeWatchSlot): List<ComplicationVariant> =
    if (!isNativeSlotEditable(slot)) {
        emptyList()
    } else {
        SugarliciousComplicationCatalog.flatMap { it.variants }.filter { variant ->
            (if (variant.type == ComplicationVariantType.PHOTO_IMAGE) "LARGE_IMAGE" else variant.type.name) in slot.supportedTypes
        }
    }

internal fun readNativeWatchSlots(input: InputStream): List<NativeWatchSlot> {
    val document = DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(input)
    val root = document.documentElement
    val listDefaults = root.elements("ListConfiguration").associate { it.getAttribute("id") to it.getAttribute("defaultValue") }
    val defaultApexMode = listDefaults["complicationColorStyle"]
    val orbitMetallic = listDefaults["orbitDisplayMode"] == "normal"
    val defaultApexPalette = if (defaultApexMode == "normal") "apex-normal-palette" else "apex-user-palette"
    val palettes =
        document.documentElement.elements("ColorConfiguration").associate { configuration ->
            val option = configuration.elements("ColorOption").firstOrNull { it.getAttribute("id") == configuration.getAttribute("defaultValue") }
            configuration.getAttribute("id") to
                option
                    ?.getAttribute("colors")
                    .orEmpty()
                    .split(Regex("\\s+"))
                    .mapNotNull(::nativeLiteralColor)
        }
    val references =
        root.elements("Reference").associate { reference ->
            val owner = reference.parentNode as Element
            val name = reference.getAttribute("name")
            val defaultInk =
                when {
                    name.startsWith("apexComplicationInk") -> "[CONFIGURATION.materialAccent.${name.last()}]"
                    name.startsWith("apexAmoledDetailInk") -> "[CONFIGURATION.materialSubTheme.${name.last()}]"
                    name == "apexEditorAccent" -> "[CONFIGURATION.materialAccent.0]"
                    name == "apexInnerReferenceIcon" || name == "apexReferenceIndex" -> "#FFFAFAFA"
                    else -> owner.previewColor(reference.getAttribute("source"), orbitMetallic)
                }
            "[REFERENCE.$name]" to defaultInk
        }

    fun color(value: String): Int {
        var expression = value.removeSurrounding("(", ")")
        repeat(references.size) {
            expression = references[expression] ?: return resolveNativeFontColor(expression, palettes)
        }
        return resolveNativeFontColor(expression, palettes)
    }

    val scene = document.getElementsByTagName("Scene").item(0) ?: root
    return (0 until scene.childNodes.length).mapNotNull { index ->
        val slot = scene.childNodes.item(index) as? Element ?: return@mapNotNull null
        if (slot.tagName != "ComplicationSlot" || slot.getAttribute("isCustomizable") != "TRUE") return@mapNotNull null
        val shape = (0 until slot.childNodes.length).mapNotNull { slot.childNodes.item(it) as? Element }.firstOrNull { it.tagName.startsWith("Bounding") } ?: return@mapNotNull null

        fun Element.number(name: String, fallback: Float = 0f) = getAttribute(name).toFloatOrNull() ?: fallback
        val width = shape.number("width")
        val height = shape.number("height")
        val arc = shape.tagName == "BoundingArc"
        val policy = slot.getElementsByTagName("DefaultProviderPolicy").item(0) as? Element
        val type = policy?.getAttribute("primaryProviderType").orEmpty().ifEmpty { policy?.getAttribute("defaultSystemProviderType").orEmpty() }
        NativeWatchSlot(
            id = slot.getAttribute("slotId").toInt(),
            supportedTypes = slot.getAttribute("supportedTypes").split(' ').toSet(),
            provider = policy?.getAttribute("primaryProvider").orEmpty(),
            providerType = type,
            systemProvider = policy?.getAttribute("defaultSystemProvider").orEmpty(),
            displayName = slot.getAttribute("displayName").ifBlank { "Slot ${slot.getAttribute("slotId")}" },
            templates =
                slot.elements("Complication").associate { element ->
                    fun NativeSlotBounds.global() = copy(x = x + slot.number("x"), y = y + slot.number("y"))
                    val template = templateFor(element, ::color, defaultApexPalette, orbitMetallic, listDefaults)
                    element.getAttribute("type") to template.copy(texts = template.texts.map { it.copy(bounds = it.bounds.global(), emptyTitleY = it.emptyTitleY?.plus(slot.number("y"))) }, icon = template.icon?.global(), track = template.track?.global())
                },
            bounds =
                NativeSlotBounds(
                    shape.tagName,
                    slot.number("x") + if (arc) shape.number("centerX") - width / 2f else shape.number("x"),
                    slot.number("y") + if (arc) shape.number("centerY") - height / 2f else shape.number("y"),
                    width,
                    height,
                    shape.number("startAngle"),
                    shape.number("endAngle", 360f),
                    shape.number("thickness"),
                ),
        )
    }
}
