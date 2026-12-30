package app.sugarlicious.mobile

import android.content.Context
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.LayerDrawable
import android.widget.ImageView
import androidx.compose.ui.graphics.toArgb
import androidx.core.content.ContextCompat
import app.sugarlicious.mobile.ui.theme.SugarliciousColors
import app.sugarlicious.mobile.ui.theme.mobileMenuScheme

/** All category icons share the current accent and its contrasting foreground. */
internal fun settingsCategoryIcon(context: Context, key: String, title: String): ImageView? {
    val asset =
        when (key) {
            "general" -> R.drawable.settings_ic_general
            "glucose_ranges" -> R.drawable.settings_ic_glucose_units
            "overview_graphs" -> R.drawable.settings_ic_graph
            "appearance" -> R.drawable.settings_ic_colors
            "notifications" -> R.drawable.settings_ic_notification
            "data" -> R.drawable.settings_ic_data
            "diagnostics" -> R.drawable.settings_ic_diagnosis
            "about" -> R.drawable.settings_ic_about
            else -> return null
        }
    val scheme = mobileMenuScheme(context, !SugarliciousColors.palette.isLight)
    val background =
        GradientDrawable().apply {
            shape = GradientDrawable.OVAL
            setColor(scheme.primary.toArgb())
        }
    val foreground = checkNotNull(ContextCompat.getDrawable(context, asset)).mutate()
    foreground.setTint(scheme.onPrimary.toArgb())
    return ImageView(context).apply {
        contentDescription = title
        setImageDrawable(LayerDrawable(arrayOf(background, foreground)))
    }
}
