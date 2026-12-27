package app.sugarlicious.tools.maintenance.watchface

import org.w3c.dom.Element

internal fun restoreNativeHands(root: Element, family: String) {
    val scene = root.need("Scene")
    if (scene.one(".//Reference[@name='nativeHandsOpacity']") != null) return
    val identity = if (family == "orbit") "8" else "7"
    val slot = scene.one("ComplicationSlot[@slotId='$identity']") ?: return
    slot.one("Complication[@type='LONG_TEXT']")?.let { content ->
        content.one("Group[@name='center-tap-native-hands']")?.let { wrapper ->
            wrapper.children().filter { it.tagName == "Group" }.forEach(scene::appendChild)
            wrapper.remove()
        }
        content.set("type" to "SMALL_IMAGE")
    }
    slot.set("isCustomizable" to "FALSE", "supportedTypes" to "SMALL_IMAGE EMPTY")
    slot.need("DefaultProviderPolicy").set("primaryProviderType" to "SMALL_IMAGE")
    slot.need("BoundingBox").set("x" to "91", "y" to "91", "width" to "330", "height" to if (family == "apex") "97" else "165")
    val policies = root.all("UserConfigurations/Flavors/Flavor/ComplicationSlot[@slotId='$identity']/DefaultProviderPolicy")
    policies.forEach { it.set("primaryProviderType" to "SMALL_IMAGE") }
    scene.all("Group").filter { it.attr("name") in listOf("hands", "hands-and-indicators") }.forEach(scene::appendChild)
    if (family == "apex") {
        slot.remove()
        scene.insertBeforeOrAppend(slot, scene.one("ComplicationSlot"))
    }
    val content = slot.need("Complication[@type='SMALL_IMAGE']").set("type" to "LONG_TEXT")
    content.all(".//Image").filter { it.attr("resource") == "[COMPLICATION.SMALL_IMAGE]" }.forEach { it.set("resource" to "[COMPLICATION.MONOCHROMATIC_IMAGE]") }
    slot.set("supportedTypes" to "LONG_TEXT EMPTY")
    val provider = "app.sugarlicious/app.sugarlicious.complications.Native${if (family == "orbit") "Orbit" else "Apex"}GraphComplication"
    (policies + slot.need("DefaultProviderPolicy")).forEach { it.set("primaryProviderType" to "LONG_TEXT", "primaryProvider" to provider) }
    if (content.one("Group[@name='native-hands-opacity-state']") == null) {
        val state = content.add("Group", "name" to "native-hands-opacity-state", "x" to "91", "y" to "91", "width" to "1", "height" to "1")
        state.add("Transform", "target" to "alpha", "value" to "[COMPLICATION.TEXT] == \"dim\" ? 77 : 255")
        state.add("Reference", "name" to "nativeHandsOpacity", "source" to "alpha", "defaultValue" to "255")
        state.add("PartDraw", "x" to "0", "y" to "0", "width" to "1", "height" to "1").add("Rectangle", "x" to "0", "y" to "0", "width" to "1", "height" to "1").add("Fill", "color" to "#01000000")
    }
    scene.all("Group").filter { it.attr("name") in listOf("hands", "hands-and-indicators") }.forEach { hands ->
        val transform = hands.one("Transform[@target='alpha']") ?: hands.add("Transform", "target" to "alpha").also { hands.insertBefore(it, hands.firstChild) }
        transform.set("value" to "[REFERENCE.nativeHandsOpacity]")
    }
    val hotspot =
        scene.one("PartDraw[@name='native-hands-center-tap']") ?: scene.add("PartDraw", "name" to "native-hands-center-tap", "x" to "230", "y" to "230", "width" to "52", "height" to "52").apply {
            add("Launch", "target" to "app.sugarlicious/app.sugarlicious.complications.${if (family == "orbit") "Orbit" else "Apex"}HandsOpacityActivity")
            add("Ellipse", "x" to "0", "y" to "0", "width" to "52", "height" to "52").add("Fill", "color" to "#01000000")
            add("Variant", "mode" to "AMBIENT", "target" to "alpha", "value" to "0")
        }
    scene.appendChild(hotspot)
}

// Use the same hand selection in Ambient without the interactive shadows, seconds and complication opacity.
internal fun installAmbientNativeClock(root: Element, family: String) {
    val scene = root.need("Scene")
    // An authored AOD can include separate handsets, inlays and a different center hub.
    if (scene.one("Group[@name='ambient-native-clock']") != null) return
    val interactiveName = if (family == "apex") "inset-hands-and-indicators" else "hands"
    val interactive =
        (
            scene.one("Group[@name='$interactiveName']")
                ?: if (family == "apex") scene.one("Group[@name='hands-and-indicators']") else null
        ) ?: return
    if (interactive.one("Variant[@mode='AMBIENT'][@target='alpha']") == null) {
        val variant = interactive.add("Variant", "mode" to "AMBIENT", "target" to "alpha", "value" to "0")
        interactive.insertBefore(variant, interactive.firstChild)
    }
    val configuration = if (family == "apex") "handStyle" else "apexHands"
    val interactiveSelection =
        interactive.all(".//Condition").firstOrNull { condition ->
            condition.all("Expressions/Expression").any { it.textContent.contains("[CONFIGURATION.$configuration]") }
        }
    val width = root.attr("width")
    val height = root.attr("height")
    val ambient = scene.add("Group", "name" to "ambient-native-clock", "x" to "0", "y" to "0", "width" to width, "height" to height, "alpha" to "0")
    ambient.add("Variant", "mode" to "AMBIENT", "target" to "alpha", "value" to "255")
    scene.insertBefore(ambient, interactive.nextSibling)

    fun addStandardHub(parent: Element) {
        val hub = parent.add("PartDraw", "name" to "ambient-center-hub", "x" to "0", "y" to "0", "width" to width, "height" to height)
        for ((diameter, color) in listOf(24 to "#FFFFFFFF", 14 to "#FF000000")) {
            hub
                .add("Ellipse", "x" to ((width.toInt() - diameter) / 2).toString(), "y" to ((height.toInt() - diameter) / 2).toString(), "width" to diameter.toString(), "height" to diameter.toString())
                .add("Fill", "color" to color)
        }
    }
    if (interactiveSelection == null) {
        val clock = ambient.add("AnalogClock", "x" to "0", "y" to "0", "width" to width, "height" to height)
        for ((tag, resource) in listOf("HourHand" to "hour_hand", "MinuteHand" to "minute_hand")) {
            clock.add(tag, "x" to "0", "y" to "0", "width" to width, "height" to height, "pivotX" to "0.5", "pivotY" to "0.5", "resource" to resource, "tintColor" to "#FFFFFFFF")
        }
        addStandardHub(ambient)
        return
    }
    interactive
        .all("Transform")
        .filter { it.attr("target") in setOf("scaleX", "scaleY") }
        .forEach { ambient.appendChild(it.copy()) }
    val selection = ambient.add("Condition")
    selection.appendChild(interactiveSelection.need("Expressions").cloneNode(true))
    for (interactiveOption in interactiveSelection.all("Compare")) {
        val foregroundClock = interactiveOption.need(".//AnalogClock[@x='0'][@y='0'][HourHand and MinuteHand]")
        val option = selection.add("Compare", "expression" to interactiveOption.attr("expression"))
        val ambientClock = foregroundClock.cloneNode(true) as Element
        ambientClock.children().filterNot { it.tagName == "HourHand" || it.tagName == "MinuteHand" }.forEach { it.remove() }
        ambientClock.children().forEach { it.set("tintColor" to "#FFFFFFFF") }
        option.appendChild(ambientClock)
        val hubs =
            interactiveOption.all(".//PartImage").filter { image ->
                image.attr("name") in setOf("transparent-center-white", "transparent-center-black") ||
                    image.one("Image[@resource='orbit_custom_hub_4']") != null
            }
        if (hubs.isEmpty()) {
            addStandardHub(option)
        } else {
            for (source in hubs) {
                val hub = source.cloneNode(true) as Element
                hub.children().filterNot { it.tagName == "Image" }.forEach { it.remove() }
                option.appendChild(hub)
            }
        }
    }
}
