package app.sugarlicious.mobile

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.res.imageResource
import androidx.compose.ui.unit.IntSize

/** Original watchface assets above edited complication demos, at the fixed selector time. */
internal fun DrawScope.drawNativePreviewHands(faceIndex: Int, resources: android.content.res.Resources) {
    val apex = faceIndex == 0
    val hour = ImageBitmap.imageResource(resources, if (apex) R.drawable.apex_preview_hour_hand else R.drawable.orbit_custom_hour_4)
    val minute = ImageBitmap.imageResource(resources, if (apex) R.drawable.apex_preview_minute_hand else R.drawable.orbit_custom_minute_4)
    val second = ImageBitmap.imageResource(resources, if (apex) R.drawable.apex_preview_second_hand else R.drawable.minimal_analog_seconds)
    val hub = if (apex) null else ImageBitmap.imageResource(resources, R.drawable.orbit_custom_hub_4)
    val target = IntSize(size.width.toInt(), size.height.toInt())
    val angles = watchPreviewHandAngles(36_424_000L, java.util.TimeZone.getTimeZone("UTC"))
    val hands =
        listOf(
            Triple(hour, angles.hour, Color.White),
            Triple(minute, angles.minute, Color.White),
            Triple(second, angles.second, if (apex) Color(0xFFFF935C) else Color.White),
        )
    hands.forEach { (image, angle, tint) ->
        rotate(angle, Offset(size.width / 2, size.height / 2)) {
            drawImage(image, dstSize = target, colorFilter = if (image == second) ColorFilter.tint(tint) else null)
        }
    }
    if (hub != null) drawImage(hub, dstSize = target)
}
