package app.sugarlicious.mobile.ui.theme

import android.content.Context
import android.content.SharedPreferences
import android.database.ContentObserver
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import app.sugarlicious.mobile.MobileSettingsStyle
import app.sugarlicious.mobile.R
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject

internal const val SYSTEM_ACCENT_KEY = "general_system_accent"
private const val THEME_CUSTOMIZATION = "theme_customization_overlay_packages"
private const val SAMSUNG_PALETTE_STATE = "wallpapertheme_state"
private const val SAMSUNG_PALETTE_COLORS = "wallpapertheme_color"
private const val SAMSUNG_ACCENT_300 = 5

private fun sageAccent(context: Context, dark: Boolean): Color =
    Color(context.getColor(if (dark) R.color.mobile_settings_sage_dark else R.color.mobile_settings_sage_light))

internal val LocalSystemAccentEnabled = compositionLocalOf { false }

internal data class MobileMenuAppearance(
    val scheme: ColorScheme,
    val systemAccent: Boolean,
)

internal fun Context.systemAccentEnabled(): Boolean =
    getSharedPreferences("dashboard_ui", Context.MODE_PRIVATE).getBoolean(SYSTEM_ACCENT_KEY, false)

internal fun mobileMenuScheme(context: Context, dark: Boolean): ColorScheme {
    val system = if (context.systemAccentEnabled()) systemAccent(context, dark) else null
    val accent = system ?: sageAccent(context, dark)
    val ink = if (accent.luminance() > .179f) Color.Black else Color.White
    val text = Color(MobileSettingsStyle.text(!dark))
    val neutral =
        if (dark) {
            darkColorScheme(
                background = Color(MobileSettingsStyle.page(!dark)),
                surface = Color(MobileSettingsStyle.card(!dark)),
                surfaceDim = Color(0xFF141414),
                surfaceBright = Color(0xFF393939),
                surfaceContainerLowest = Color(0xFF101010),
                surfaceContainerLow = Color(0xFF171717),
                surfaceContainer = Color(MobileSettingsStyle.card(false)),
                surfaceContainerHigh = Color(MobileSettingsStyle.action(false)),
                surfaceContainerHighest = Color(0xFF303030),
                surfaceVariant = Color(0xFF454545),
                inverseSurface = Color(0xFFE6E6E6),
                inverseOnSurface = Color.Black,
                outline = Color(0xFF929292),
                outlineVariant = Color(MobileSettingsStyle.divider(false)),
            )
        } else {
            lightColorScheme(
                background = Color(MobileSettingsStyle.page(!dark)),
                surface = Color(MobileSettingsStyle.card(!dark)),
                surfaceDim = Color(0xFFDDDDDD),
                surfaceBright = Color.White,
                surfaceContainerLowest = Color.White,
                surfaceContainerLow = Color(0xFFF7F7F7),
                surfaceContainer = Color(MobileSettingsStyle.card(true)),
                surfaceContainerHigh = Color(MobileSettingsStyle.action(true)),
                surfaceContainerHighest = Color(0xFFE2E2E2),
                surfaceVariant = Color(0xFFE8E8E8),
                inverseSurface = Color(0xFF303030),
                inverseOnSurface = Color.White,
                outline = Color(0xFF777777),
                outlineVariant = Color(MobileSettingsStyle.divider(true)),
            )
        }
    val container = lerp(neutral.surfaceContainer, accent, if (dark) .26f else .14f)
    return neutral.copy(
        primary = accent,
        onPrimary = ink,
        primaryContainer = container,
        onPrimaryContainer = text,
        inversePrimary = system ?: sageAccent(context, !dark),
        secondary = accent,
        onSecondary = ink,
        secondaryContainer = container,
        onSecondaryContainer = text,
        tertiary = accent,
        onTertiary = ink,
        tertiaryContainer = container,
        onTertiaryContainer = text,
        onBackground = text,
        onSurface = text,
        onSurfaceVariant = Color(MobileSettingsStyle.secondary(!dark)),
        surfaceTint = Color.Transparent,
    )
}

internal fun mobileMenuAccentArgb(context: Context, dark: Boolean): Int = mobileMenuScheme(context, dark).primary.toArgb()

internal fun mobileMenuOnAccentArgb(context: Context, dark: Boolean): Int = mobileMenuScheme(context, dark).onPrimary.toArgb()

private val isSamsung get() = Build.MANUFACTURER.equals("samsung", ignoreCase = true)

private fun systemAccent(context: Context, dark: Boolean): Color? {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return null
    if (isSamsung) {
        val resolver = context.contentResolver
        val state =
            try {
                Settings.System.getString(resolver, SAMSUNG_PALETTE_STATE)
            } catch (_: SecurityException) {
                null
            }
        if (state == "0") return null
        val seed =
            try {
                Settings.Secure.getString(resolver, THEME_CUSTOMIZATION)
            } catch (_: SecurityException) {
                null
            }
        val tones =
            if (state == "1") {
                try {
                    Settings.System.getString(resolver, SAMSUNG_PALETTE_COLORS)
                } catch (_: SecurityException) {
                    null
                }
            } else {
                null
            }
        samsungAccent(seed, tones)?.let { return it }
    }
    return if (dark) dynamicDarkColorScheme(context).primary else dynamicLightColorScheme(context).primary
}

internal fun samsungAccent(customization: String?, tones: String?): Color? {
    val settings =
        try {
            customization?.let(::JSONObject)
        } catch (_: JSONException) {
            null
        }
    val seed =
        listOf("android.theme.customization.accent_color", "android.theme.customization.system_palette").firstNotNullOfOrNull { key ->
            val hex = settings?.optString(key)?.removePrefix("#")
            hex?.takeIf { it.length == 6 || it.length == 8 }?.takeLast(6)?.toIntOrNull(16)
        }
    // The secure theme seed can still describe the previous wallpaper after a palette change.
    val color =
        try {
            tones?.let { JSONArray(it).optInt(SAMSUNG_ACCENT_300) }
        } catch (_: JSONException) {
            null
        }
    return color?.takeIf { it ushr 24 == 0xFF }?.let { Color(it) }
        ?: seed?.let { Color(it or 0xFF000000.toInt()) }
}

/** Follow palette changes while a menu is visible, including Samsung's wallpaper palette. */
internal class SystemAccentObserver(
    private val context: Context,
    private val changed: () -> Unit,
) : ContentObserver(Handler(Looper.getMainLooper())) {
    override fun onChange(selfChange: Boolean) = changed()

    fun register() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return
        val uris =
            buildList {
                add(Settings.Secure.getUriFor(THEME_CUSTOMIZATION))
                if (isSamsung) {
                    add(Settings.System.getUriFor(SAMSUNG_PALETTE_STATE))
                    add(Settings.System.getUriFor(SAMSUNG_PALETTE_COLORS))
                }
            }
        for (uri in uris) {
            try {
                context.contentResolver.registerContentObserver(uri, false, this)
            } catch (_: SecurityException) {
                // Some devices allow reads only. Refresh on resume in that case.
            }
        }
    }

    fun unregister() = context.contentResolver.unregisterContentObserver(this)
}

@Composable
internal fun rememberMobileMenuScheme(dark: Boolean): MobileMenuAppearance {
    val context = LocalContext.current
    val configuration = LocalConfiguration.current
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    var revision by remember(context) { mutableIntStateOf(0) }
    DisposableEffect(context, lifecycle) {
        val prefs = context.getSharedPreferences("dashboard_ui", Context.MODE_PRIVATE)
        val listener =
            SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
                if (key == SYSTEM_ACCENT_KEY || key == null) revision++
            }
        val observer = SystemAccentObserver(context) { revision++ }
        val resume =
            LifecycleEventObserver { _, event ->
                if (event == Lifecycle.Event.ON_RESUME) revision++
            }
        prefs.registerOnSharedPreferenceChangeListener(listener)
        observer.register()
        lifecycle.addObserver(resume)
        onDispose {
            prefs.unregisterOnSharedPreferenceChangeListener(listener)
            observer.unregister()
            lifecycle.removeObserver(resume)
        }
    }
    return remember(context, configuration, dark, revision) { MobileMenuAppearance(mobileMenuScheme(context, dark), context.systemAccentEnabled()) }
}
