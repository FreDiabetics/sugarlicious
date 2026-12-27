package app.sugarlicious.mobile

import android.content.Context
import android.provider.Settings
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.core.content.edit
import androidx.core.graphics.ColorUtils
import androidx.test.core.app.ApplicationProvider
import app.sugarlicious.mobile.ui.theme.SYSTEM_ACCENT_KEY
import app.sugarlicious.mobile.ui.theme.mobileMenuAccentArgb
import app.sugarlicious.mobile.ui.theme.mobileMenuOnAccentArgb
import app.sugarlicious.mobile.ui.theme.mobileMenuScheme
import app.sugarlicious.mobile.ui.theme.samsungAccent
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowBuild

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class MobileMenuColorsTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val preferences = context.getSharedPreferences("dashboard_ui", Context.MODE_PRIVATE)

    @org.junit.Before
    fun enableSystemAccent() {
        preferences.edit { putBoolean(SYSTEM_ACCENT_KEY, true) }
    }

    @Test
    fun `Sugarlicious sage is the default and toggling restores the original colors`() {
        preferences.edit { remove(SYSTEM_ACCENT_KEY) }
        for (dark in listOf(false, true)) {
            val standard = mobileMenuScheme(context, dark)
            assertEquals(if (dark) Color(0xFFCCE4DF) else Color(0xFF729789), standard.primary)
            assertEquals(standard.primary, standard.secondary)
            assertEquals(standard.primary, standard.tertiary)
            assertEquals(standard.primaryContainer, standard.secondaryContainer)
            assertEquals(standard.primaryContainer, standard.tertiaryContainer)
            preferences.edit { putBoolean(SYSTEM_ACCENT_KEY, true) }
            val system = mobileMenuScheme(context, dark)
            assertEquals(system.primary, system.secondary)
            assertEquals(system.primary, system.tertiary)
            assertEquals(standard.surfaceContainer, system.surfaceContainer)
            assertEquals(standard.onSurface, system.onSurface)
            assertEquals(standard.outline, system.outline)
            preferences.edit { putBoolean(SYSTEM_ACCENT_KEY, false) }
            assertEquals(standard.primary, mobileMenuScheme(context, dark).primary)
        }
    }

    @Test
    fun `Samsung palette changes override a stale seed and disabling restores sage`() {
        ShadowBuild.setManufacturer("samsung")
        Settings.System.putString(context.contentResolver, "wallpapertheme_state", "1")
        Settings.Secure.putString(context.contentResolver, "theme_customization_overlay_packages", """{"android.theme.customization.accent_color":"#C0A5A1"}""")
        for (dark in listOf(false, true)) {
            assertEquals(Color(0xFFC0A5A1), mobileMenuScheme(context, dark).primary)
        }
        Settings.System.putString(context.contentResolver, "wallpapertheme_color", "[0,0,0,0,0,-16711936]")
        assertEquals(Color(0xFF00FF00), mobileMenuScheme(context, false).primary)
        assertEquals(Color(0xFF00FF00), mobileMenuScheme(context, true).primary)
        Settings.System.putString(context.contentResolver, "wallpapertheme_color", "[0,0,0,0,0,-65536]")
        assertEquals(Color(0xFFFF0000), mobileMenuScheme(context, true).primary)
        Settings.System.putString(context.contentResolver, "wallpapertheme_state", "0")
        assertEquals(Color(0xFF729789), mobileMenuScheme(context, false).primary)
        assertEquals(Color(0xFFCCE4DF), mobileMenuScheme(context, true).primary)
    }

    @Test
    fun `Samsung palette uses the active accent 300 tone then the seed and rejects malformed data`() {
        val tones = "[0,0,0,0,0,-16711936]"
        assertEquals(Color(0xFF00FF00), samsungAccent("""{"android.theme.customization.system_palette":"ff55aa66"}""", tones))
        assertEquals(Color(0xFF00FF00), samsungAccent("invalid", tones))
        assertEquals(null, samsungAccent("invalid", "[0,0,0,0,0,42]"))
    }

    @Test
    @Config(sdk = [26])
    fun `older Android falls back to sage even when enabled`() {
        assertEquals(Color(0xFF729789), mobileMenuScheme(context, false).primary)
        assertEquals(Color(0xFFCCE4DF), mobileMenuScheme(context, true).primary)
    }

    @Test
    fun `dark menu uses readable device palette tone`() {
        assertEquals(
            dynamicDarkColorScheme(context).primary.toArgb(),
            mobileMenuAccentArgb(context, dark = true),
        )
    }

    @Test
    fun `light menu uses contrasting device palette tone`() {
        assertEquals(
            dynamicLightColorScheme(context).primary.toArgb(),
            mobileMenuAccentArgb(context, dark = false),
        )
    }

    @Test
    fun `dark menu foreground uses matching readable device tone`() {
        val foreground = mobileMenuOnAccentArgb(context, dark = true)
        assertEquals(Color.Black.toArgb(), foreground)
        assertTrue(ColorUtils.calculateContrast(foreground, mobileMenuAccentArgb(context, dark = true)) >= 4.5)
    }

    @Test
    fun `light menu foreground uses matching readable device tone`() {
        val foreground = mobileMenuOnAccentArgb(context, dark = false)
        assertEquals(Color.White.toArgb(), foreground)
        assertTrue(ColorUtils.calculateContrast(foreground, mobileMenuAccentArgb(context, dark = false)) >= 4.5)
    }
}
