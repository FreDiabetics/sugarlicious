package app.sugarlicious.mobile

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.test.core.app.ApplicationProvider
import app.sugarlicious.mobile.ui.theme.SugarliciousColors
import app.sugarlicious.mobile.ui.theme.mobileMenuScheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class SettingsCategoryIconsTest {
    @Test
    fun `about entry renders supplied information glyph on circular background`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val drawable = checkNotNull(settingsCategoryIcon(context, "about", "Über Sugarlicious")).drawable
        val foreground = mobileMenuScheme(context, !SugarliciousColors.palette.isLight).onPrimary.toArgb()
        val image = Bitmap.createBitmap(66, 66, Bitmap.Config.ARGB_8888)
        drawable.setBounds(0, 0, 66, 66)
        drawable.draw(Canvas(image))
        assertEquals(foreground, image.getPixel(34, 19))
        assertEquals(foreground, image.getPixel(35, 40))
        assertEquals(0, Color.alpha(image.getPixel(0, 0)))
        image.recycle()
    }

    @Test
    fun `the system accent fills the circle with a contrasting glyph`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val prefs = context.getSharedPreferences("dashboard_ui", Context.MODE_PRIVATE)
        prefs.edit().putBoolean(app.sugarlicious.mobile.ui.theme.SYSTEM_ACCENT_KEY, true).apply()
        val drawable = checkNotNull(settingsCategoryIcon(context, "about", "Über Sugarlicious")).drawable
        val image = Bitmap.createBitmap(66, 66, Bitmap.Config.ARGB_8888)
        try {
            drawable.setBounds(0, 0, 66, 66)
            drawable.draw(Canvas(image))
            val scheme = mobileMenuScheme(context, !SugarliciousColors.palette.isLight)
            assertEquals(scheme.onPrimary.toArgb(), image.getPixel(34, 19))
            assertEquals(scheme.primary.toArgb(), image.getPixel(12, 33))
        } finally {
            image.recycle()
            prefs.edit().remove(app.sugarlicious.mobile.ui.theme.SYSTEM_ACCENT_KEY).apply()
        }
    }

    @Test
    fun `appearance entry renders its supplied icon instead of falling back to the settings gear`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val icon = settingsCategoryIcon(context, "appearance", "Farben & Darstellung")
        assertNotNull(icon)
        val image = Bitmap.createBitmap(66, 66, Bitmap.Config.ARGB_8888)
        val drawable = checkNotNull(icon).drawable
        drawable.setBounds(0, 0, 66, 66)
        drawable.draw(Canvas(image))
        assertEquals(mobileMenuScheme(context, !SugarliciousColors.palette.isLight).onPrimary.toArgb(), image.getPixel(33, 44))
        image.recycle()
    }

    @Test
    fun `all eight categories use the same accent in both modes`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val prefs = context.getSharedPreferences("dashboard_ui", Context.MODE_PRIVATE)
        val keys = listOf("general", "glucose_ranges", "overview_graphs", "appearance", "notifications", "data", "diagnostics", "about")
        try {
            for (enabled in listOf(false, true)) {
                prefs.edit().putBoolean(app.sugarlicious.mobile.ui.theme.SYSTEM_ACCENT_KEY, enabled).apply()
                val scheme = mobileMenuScheme(context, !SugarliciousColors.palette.isLight)
                for (key in keys) {
                    val icon = checkNotNull(settingsCategoryIcon(context, key, key))
                    val layers = icon.drawable as android.graphics.drawable.LayerDrawable
                    val circle = layers.getDrawable(0) as android.graphics.drawable.GradientDrawable
                    assertEquals(key, scheme.primary.toArgb(), circle.color?.defaultColor)
                }
            }
        } finally {
            prefs.edit().remove(app.sugarlicious.mobile.ui.theme.SYSTEM_ACCENT_KEY).apply()
        }
    }
}
