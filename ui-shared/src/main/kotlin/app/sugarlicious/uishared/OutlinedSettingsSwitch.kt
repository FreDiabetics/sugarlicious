package app.sugarlicious.uishared

import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.Rect
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.LayerDrawable
import android.view.Gravity
import android.widget.Switch
import kotlin.math.roundToInt

private const val OUTLINE_WIDTH_DP = 2.25f

fun styleOutlinedSettingsSwitch(
    view: Switch,
    widthDp: Int,
    heightDp: Int,
    trackColors: ColorStateList,
    thumbColors: ColorStateList = ColorStateList.valueOf(Color.WHITE),
) {
    val density = view.resources.displayMetrics.density
    val trackWidth = (widthDp * density).roundToInt()
    val trackHeight = (heightDp * density).roundToInt()
    val thumbLayoutWidth = trackWidth - trackHeight
    val trackInset = (trackHeight - thumbLayoutWidth) / 2
    val outlineWidth = (OUTLINE_WIDTH_DP * density).roundToInt()
    val centerDiameter = trackHeight - 2 * outlineWidth

    fun disc(colors: ColorStateList) =
        GradientDrawable().apply {
            shape = GradientDrawable.OVAL
            setColor(colors)
        }

    view.splitTrack = false
    view.switchMinWidth = trackWidth
    view.thumbTintList = null
    // The native Switch reserves two intrinsic thumb widths. Draw the full-height circle
    // centered over its narrower layout bounds so it travels within the compact track.
    view.thumbDrawable =
        object : LayerDrawable(arrayOf(disc(trackColors), disc(thumbColors))) {
            override fun getIntrinsicWidth(): Int = thumbLayoutWidth
        }.apply {
            setLayerSize(0, trackHeight, trackHeight)
            setLayerGravity(0, Gravity.CENTER)
            setLayerSize(1, centerDiameter, centerDiameter)
            setLayerGravity(1, Gravity.CENTER)
            state = view.drawableState
        }
    view.trackDrawable =
        object : GradientDrawable() {
            override fun getPadding(padding: Rect): Boolean {
                padding.set(trackInset, 0, trackInset, 0)
                return true
            }
        }.apply {
            cornerRadius = trackHeight / 2f
            setColor(Color.WHITE)
            setSize(trackWidth, trackHeight)
        }
    view.trackTintList = trackColors
}
