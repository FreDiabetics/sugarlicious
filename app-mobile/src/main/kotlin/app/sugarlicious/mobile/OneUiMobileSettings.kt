package app.sugarlicious.mobile

import android.content.Context
import android.content.res.ColorStateList
import android.content.res.Configuration
import android.graphics.Color
import android.graphics.Rect
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.LayerDrawable
import android.view.ContextThemeWrapper
import android.view.Gravity
import android.widget.Switch
import androidx.compose.ui.graphics.toArgb
import androidx.core.graphics.ColorUtils
import app.sugarlicious.mobile.ui.theme.SugarliciousColorRole
import app.sugarlicious.mobile.ui.theme.mobileMenuScheme
import app.sugarlicious.mobile.ui.theme.systemAccentEnabled
import kotlin.math.roundToInt

/** Public device widgets retain DeviceVendor's installed theme and accessibility. */
internal fun mobileSettingsSwitch(context: Context, checked: Boolean, onChanged: (Boolean) -> Unit): Switch =
    Switch(mobileSettingsControlContext(context)).apply {
        showText = false
        gravity = Gravity.CENTER_VERTICAL or Gravity.END
        styleMobileSettingsSwitch(this)
        isChecked = checked
        setOnCheckedChangeListener { button, selected ->
            if (android.os.Build.VERSION.SDK_INT >= 34 && button.isPressed) {
                button.performHapticFeedback(
                    if (selected) android.view.HapticFeedbackConstants.TOGGLE_ON else android.view.HapticFeedbackConstants.TOGGLE_OFF,
                )
            }
            onChanged(selected)
        }
    }

/** Native Switch keeps its drag, keyboard and accessibility behavior. Its layout thumb is
 * narrower than the painted disc so the center travels between the two track end caps. */
internal fun styleMobileSettingsSwitch(view: Switch) {
    val dark = view.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK == Configuration.UI_MODE_NIGHT_YES
    val scheme = mobileMenuScheme(view.context, dark)
    val density = view.resources.displayMetrics.density

    fun px(dp: Float) = (dp * density).roundToInt()
    val width = px(32f)
    val height = px(20f)
    val travel = width - height
    val inset = (height - travel) / 2
    val accent = scheme.primary.toArgb()
    val inactive = scheme.outline.toArgb()
    val track =
        ColorStateList(
            arrayOf(
                intArrayOf(-android.R.attr.state_enabled, android.R.attr.state_checked),
                intArrayOf(-android.R.attr.state_enabled),
                intArrayOf(android.R.attr.state_checked),
                intArrayOf(),
            ),
            intArrayOf(ColorUtils.setAlphaComponent(accent, 77), ColorUtils.setAlphaComponent(inactive, 77), accent, inactive),
        )
    val thumb =
        GradientDrawable().apply {
            shape = GradientDrawable.OVAL
            setColor(
                ColorStateList(
                    arrayOf(intArrayOf(-android.R.attr.state_enabled), intArrayOf()),
                    intArrayOf(MobileSettingsStyle.card(!dark), Color.WHITE),
                ),
            )
        }
    val outline =
        GradientDrawable().apply {
            shape = GradientDrawable.OVAL
            setColor(Color.TRANSPARENT)
            val neutral = scheme.onSurface.toArgb()
            setStroke(
                px(1.5f),
                ColorStateList(
                    arrayOf(intArrayOf(android.R.attr.state_checked), intArrayOf(-android.R.attr.state_enabled), intArrayOf()),
                    intArrayOf(Color.TRANSPARENT, ColorUtils.setAlphaComponent(neutral, 31), ColorUtils.setAlphaComponent(neutral, 56)),
                ),
            )
        }
    view.thumbTextPadding = 0
    view.switchPadding = 0
    view.switchMinWidth = width
    view.splitTrack = false
    view.thumbTintList = null
    view.thumbDrawable =
        object : LayerDrawable(arrayOf(thumb, outline)) {
            override fun getIntrinsicWidth() = travel
        }.apply {
            setLayerSize(0, px(16f), px(16f))
            setLayerSize(1, px(18f), px(18f))
            setLayerGravity(0, Gravity.CENTER)
            setLayerGravity(1, Gravity.CENTER)
            state = view.drawableState
        }
    view.trackDrawable =
        object : GradientDrawable() {
            override fun getPadding(padding: Rect): Boolean {
                padding.set(inset, 0, inset, 0)
                return true
            }
        }.apply {
            cornerRadius = height / 2f
            setSize(width, height)
            setColor(Color.WHITE)
        }
    view.trackTintList = track
}

internal fun mobileSettingsControlContext(context: Context, dark: Boolean = !app.sugarlicious.mobile.ui.theme.SugarliciousColors.palette.isLight): Context {
    val configuration =
        Configuration(context.resources.configuration).apply {
            uiMode = (uiMode and Configuration.UI_MODE_NIGHT_MASK.inv()) or
                if (dark) Configuration.UI_MODE_NIGHT_YES else Configuration.UI_MODE_NIGHT_NO
        }
    val themeRes =
        if (android.os.Build.VERSION.SDK_INT >= 29) {
            android.R.style.Theme_DeviceDefault_DayNight
        } else if (dark) {
            android.R.style.Theme_DeviceDefault
        } else {
            android.R.style.Theme_DeviceDefault_Light
        }
    return ContextThemeWrapper(context.createConfigurationContext(configuration), themeRes).apply {
        val useSystem = android.os.Build.VERSION.SDK_INT >= 31 && context.systemAccentEnabled()
        theme.applyStyle(if (useSystem) R.style.MobileSettingsSystemControls else R.style.MobileSettingsControls, true)
    }
}

/** Touch gestures batch writes; keyboard/accessibility changes have no touch-end callback. */
internal class SettingsSliderInteraction(
    private val onValue: (Int) -> Unit,
    private val onCommit: () -> Unit,
) {
    private var tracking = false

    fun started() {
        tracking = true
    }

    fun changed(value: Int, fromUser: Boolean) {
        if (!fromUser) return
        onValue(value)
        if (!tracking) onCommit()
    }

    fun stopped() {
        tracking = false
        onCommit()
    }
}

internal object MobileSettingsStyle {
    // Keep settings readable even when the user customizes the dashboard palette.
    private fun color(role: SugarliciousColorRole, light: Boolean): Int = if (light) role.lightArgb else role.defaultArgb

    fun page(light: Boolean): Int = color(SugarliciousColorRole.BACKGROUND, light)

    fun card(light: Boolean): Int = if (light) 0xFFFAFCFB.toInt() else 0xFF101213.toInt()

    fun navigationFill(light: Boolean): Int = if (light) 0xFFF9FBFA.toInt() else 0xFF2C322F.toInt()

    fun navigationOutline(light: Boolean): Int = if (light) 0xFFB7C4BD.toInt() else 0xFF59645E.toInt()

    fun action(light: Boolean): Int = color(SugarliciousColorRole.SURFACE_HIGH, light)

    fun text(light: Boolean): Int = color(SugarliciousColorRole.TEXT_PRIMARY, light)

    fun secondary(light: Boolean): Int = color(SugarliciousColorRole.TEXT_SECONDARY, light)

    fun divider(light: Boolean): Int = ColorUtils.compositeColors(ColorUtils.setAlphaComponent(secondary(light), 41), card(light))
}
