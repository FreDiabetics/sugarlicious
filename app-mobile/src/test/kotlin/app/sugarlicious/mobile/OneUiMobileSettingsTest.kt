package app.sugarlicious.mobile

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.LayerDrawable
import android.view.View
import android.widget.Switch
import androidx.compose.ui.graphics.toArgb
import androidx.test.core.app.ApplicationProvider
import app.sugarlicious.uishared.WearSettingsUi
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class OneUiMobileSettingsTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()

    @Test
    @Config(qualifiers = "xhdpi")
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    fun `mobile switch uses compact geometry and the system accent in both themes`() {
        for (dark in listOf(false, true)) {
            val toggle = Switch(mobileSettingsControlContext(context, dark))
            styleMobileSettingsSwitch(toggle)
            assertCompactSwitch(toggle, dark)
        }
    }

    private fun assertCompactSwitch(toggle: Switch, dark: Boolean) {
        val width = WearSettingsUi.dp(context, 64)
        val height = WearSettingsUi.dp(context, 48)
        toggle.measure(
            View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(height, View.MeasureSpec.EXACTLY),
        )
        toggle.layout(0, 0, width, height)
        val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        try {
            for (checked in listOf(false, true)) {
                toggle.isChecked = checked
                toggle.jumpDrawablesToCurrentState()
                bitmap.eraseColor(Color.TRANSPARENT)
                toggle.draw(Canvas(bitmap))
                val track = toggle.trackDrawable.bounds
                val layers = toggle.thumbDrawable as LayerDrawable
                val thumb = layers.getDrawable(0).bounds
                val outline = layers.getDrawable(1) as GradientDrawable
                assertEquals(WearSettingsUi.dp(context, 32), track.width())
                assertEquals(WearSettingsUi.dp(context, 20), track.height())
                assertEquals(WearSettingsUi.dp(context, 16), thumb.width())
                assertEquals(WearSettingsUi.dp(context, 18), outline.bounds.width())
                assertEquals(track.centerY(), thumb.centerY())
                val scheme =
                    app.sugarlicious.mobile.ui.theme
                        .mobileMenuScheme(toggle.context, dark)
                val trackColor = checkNotNull(toggle.trackTintList).getColorForState(toggle.drawableState, Color.TRANSPARENT)
                assertEquals((if (checked) scheme.primary else scheme.outline).toArgb(), trackColor)
                assertEquals(if (checked) track.right - track.height() / 2 else track.left + track.height() / 2, thumb.centerX())
                assertEquals(Color.WHITE, bitmap.getPixel(thumb.centerX(), thumb.centerY()))
            }
        } finally {
            bitmap.recycle()
        }
    }

    @Test
    @Config(sdk = [26])
    fun `native controls and app theme remain available at the minimum supported API`() {
        val themed = android.view.ContextThemeWrapper(context, R.style.AppTheme)
        assertEquals(26, android.os.Build.VERSION.SDK_INT)
        mobileSettingsControlContext(themed, dark = true)
        mobileSettingsControlContext(themed, dark = false)
        val toggle = mobileSettingsSwitch(themed, false) {}
        toggle.toggle()
        assertTrue(toggle.isChecked)
    }

    @Test
    @Config(sdk = [26])
    fun `older Android retains the default menu accent when no system palette exists`() {
        listOf(true, false).forEach { dark ->
            val themed = mobileSettingsControlContext(context, dark)
            val attributes = themed.obtainStyledAttributes(intArrayOf(android.R.attr.colorControlActivated))
            try {
                assertEquals(
                    if (dark) 0xFFCCE4DF.toInt() else 0xFF729789.toInt(),
                    attributes.getColor(0, 0),
                )
            } finally {
                attributes.recycle()
            }
        }
    }

    @Test
    @Config(sdk = [26], qualifiers = "mdpi")
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    fun `edge fades on legacy devices follow the available scroll distance`() {
        val backdrop = MenuEdgeBackdrop(1f)
        val bitmap = Bitmap.createBitmap(40, 160, Bitmap.Config.ARGB_8888)
        try {
            fun render(scroll: Int, remaining: Int) {
                val canvas = Canvas(bitmap)
                canvas.drawColor(Color.rgb(33, 54, 42))
                canvas.translate(0f, -scroll.toFloat())
                backdrop.draw(canvas, 40, 160, scroll, remaining, 0, Color.BLACK) { it.drawColor(Color.WHITE) }
            }
            render(0, 0)
            assertEquals(Color.WHITE, bitmap.getPixel(20, 0))
            assertEquals(Color.WHITE, bitmap.getPixel(20, 159))
            render(40, 12)
            // The first pixel is sampled at its center, half a pixel into the gradient.
            assertTrue(Color.green(bitmap.getPixel(20, 0)) in 54..57)
            assertTrue(Color.red(bitmap.getPixel(20, 0)) in 33..36)
            assertEquals(Color.WHITE, bitmap.getPixel(20, 80))
            assertEquals(Color.WHITE, bitmap.getPixel(20, 147))
            assertTrue(Color.red(bitmap.getPixel(20, 159)) in 90..120)
            render(80, 0)
            assertEquals(Color.WHITE, bitmap.getPixel(20, 159))
        } finally {
            bitmap.recycle()
        }
    }

    @Test
    @Config(qualifiers = "xhdpi")
    fun `slider track thickens on press and returns to twelve dp on release`() {
        val theme = mobileSettingsControlContext(context, false)
        val slider =
            OneUiSeekBar(theme).apply {
                max = 10
                progress = 5
                palette(
                    app.sugarlicious.mobile.ui.theme
                        .mobileMenuAccentArgb(theme, false),
                    Color.WHITE,
                )
            }
        val track = slider.progressDrawable as LayerDrawable
        val density = slider.resources.displayMetrics.density
        assertEquals((20 * density).toInt(), slider.thumb.intrinsicWidth)
        assertEquals((12 * density).toInt(), track.getLayerHeight(0))
        slider.isPressed = true
        org.robolectric.shadows.ShadowLooper
            .idleMainLooper(200, java.util.concurrent.TimeUnit.MILLISECONDS)
        assertEquals((16 * density).toInt(), track.getLayerHeight(1))
        slider.isPressed = false
        org.robolectric.shadows.ShadowLooper
            .idleMainLooper(200, java.util.concurrent.TimeUnit.MILLISECONDS)
        assertEquals((12 * density).toInt(), track.getLayerHeight(0))
    }

    @Test
    fun `non touch user adjustments persist immediately but touch dragging commits once at the end`() {
        var draft = 0
        val saved = mutableListOf<Int>()
        val interaction = SettingsSliderInteraction({ draft = it }, { saved.add(draft) })
        interaction.changed(20, fromUser = false)
        assertTrue(saved.isEmpty())
        interaction.changed(30, fromUser = true)
        assertEquals(listOf(30), saved)
        interaction.started()
        interaction.changed(40, fromUser = true)
        interaction.changed(50, fromUser = true)
        assertEquals(listOf(30), saved)
        interaction.stopped()
        assertEquals(listOf(30, 50), saved)
    }

    @Test
    fun `native controls follow the selected app mode without changing device configuration`() {
        val originalMode = context.resources.configuration.uiMode
        val dark = mobileSettingsControlContext(context, dark = true)
        val light = mobileSettingsControlContext(context, dark = false)
        val mask = android.content.res.Configuration.UI_MODE_NIGHT_MASK
        assertEquals(android.content.res.Configuration.UI_MODE_NIGHT_YES, dark.resources.configuration.uiMode and mask)
        assertEquals(android.content.res.Configuration.UI_MODE_NIGHT_NO, light.resources.configuration.uiMode and mask)
        assertEquals(originalMode, context.resources.configuration.uiMode)
    }

    @Test
    fun `binding a native switch does not write settings and toggling sends the selected value`() {
        val changes = mutableListOf<Boolean>()
        val toggle = mobileSettingsSwitch(context, true, changes::add)
        assertTrue(toggle.isChecked)
        assertTrue(changes.isEmpty())
        toggle.toggle()
        assertEquals(listOf(false), changes)
        assertEquals(1f, toggle.scaleX)
        assertEquals(1f, toggle.scaleY)
    }

    @Test
    fun `settings page navigation returns from a category before leaving settings`() {
        val navigation =
            MobileSettingsViewModel(
                object : MobileSettingsStore {
                    override fun write(key: String, value: Any) = Unit

                    override fun saveThresholds(value: app.sugarlicious.model.CgmThresholds) = Unit

                    override suspend fun syncHealth(schedule: Boolean): HealthConnectSyncResult? = null

                    override suspend fun sync(therapy: app.sugarlicious.model.TherapyDisplayState) = Unit

                    override suspend fun export(uri: android.net.Uri) = Unit

                    override suspend fun restore(uri: android.net.Uri) = SettingsRestoreResult(0, 0)
                },
            )
        assertEquals(null, navigation.uiState.value.category)
        navigation.open("general", "Allgemein")
        assertEquals("Allgemein", navigation.uiState.value.title)
        assertTrue(navigation.back())
        assertEquals(null, navigation.uiState.value.category)
        assertEquals(false, navigation.back())
    }
}
