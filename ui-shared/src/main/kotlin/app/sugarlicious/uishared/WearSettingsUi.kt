package app.sugarlicious.uishared

import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.drawable.ClipDrawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.LayerDrawable
import android.graphics.drawable.RippleDrawable
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.View
import android.view.ViewGroup
import android.view.accessibility.AccessibilityNodeInfo
import android.widget.LinearLayout
import android.widget.SeekBar
import android.widget.Switch
import android.widget.TextView
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import kotlin.math.roundToInt

/** Shared round-screen settings vocabulary. Uses public Android widgets, not private DeviceVendor APIs. */
object WearSettingsUi {
    const val MENU_BACKGROUND: Int = 0xFF000000.toInt()
    const val MENU_SURFACE: Int = 0xFF1C1C1C.toInt()
    const val MENU_RAISED_SURFACE: Int = 0xFF2A2A2A.toInt()
    const val MENU_TEXT: Int = 0xFFFFFFFF.toInt()
    const val MENU_SECONDARY: Int = 0xFFC9C9C9.toInt()

    fun pageHeader(context: Context, title: String, textColor: Int, back: () -> Unit = {}): LinearLayout =
        header(context, title, textColor, back).apply {
            val inset = dp(context, 11)
            setPadding(inset, dp(context, 4), inset, dp(context, 8))
        }

    /** Flat One UI Watch action surface, with no platform button inset or elevation shadow. */
    fun actionButton(view: android.widget.Button, cardSurface: Int, foreground: Int) {
        view.apply {
            backgroundTintList = null
            background = pressSurface(context, cardSurface)
            layoutParams =
                (layoutParams as? ViewGroup.MarginLayoutParams ?: LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)).apply {
                    topMargin = dp(context, 6)
                }
            stateListAnimator = null
            elevation = 0f
            translationZ = 0f
            minimumHeight = dp(context, 48)
            minWidth = 0
            minimumWidth = 0
            isAllCaps = false
            textSize = 15f
            gravity = Gravity.CENTER
            setPadding(dp(context, 12), dp(context, 6), dp(context, 12), dp(context, 6))
            setTextColor(foreground)
            SystemTypography.apply(this, true)
        }
    }

    /** Wear uses the dark fixed primary role independently of the appearance being edited. */
    fun accent(context: Context): Int =
        if (android.os.Build.VERSION.SDK_INT >= 35) {
            context.getColor(android.R.color.system_primary_fixed)
        } else {
            SugarliciousAccentPalette.primary(dark = true)
        }

    fun pressSurface(context: Context, color: Int, radiusDp: Float = 26f): RippleDrawable =
        RippleDrawable(
            ColorStateList.valueOf(if (Color.luminance(color) > .45f) 0x22000000 else 0x22FFFFFF),
            background(context, color, radiusDp),
            background(context, Color.WHITE, radiusDp),
        )

    internal fun editorSurface(context: Context): GradientDrawable =
        background(context, MENU_SURFACE).apply {
            setColor(
                ColorStateList(
                    arrayOf(intArrayOf(android.R.attr.state_focused), intArrayOf()),
                    intArrayOf(MENU_RAISED_SURFACE, MENU_SURFACE),
                ),
            )
        }

    internal fun applyEditorInsets(scroll: WearSettingsScrollView) {
        ViewCompat.setOnApplyWindowInsetsListener(scroll) { view, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            val keyboard = insets.getInsets(WindowInsetsCompat.Type.ime())
            view.setPadding(bars.left, bars.top, bars.right, maxOf(bars.bottom, keyboard.bottom))
            insets
        }
    }

    fun selectionFeedback(view: View) {
        val effect = if (android.os.Build.VERSION.SDK_INT >= 34) HapticFeedbackConstants.SEGMENT_TICK else HapticFeedbackConstants.CLOCK_TICK
        view.performHapticFeedback(effect)
    }

    fun dp(context: Context, value: Int): Int = (value * context.resources.displayMetrics.density).roundToInt()

    fun textSize(legacySp: Float): Float =
        when {
            legacySp >= 16f -> 18f
            legacySp >= 10f -> 15f
            else -> 12f
        }

    fun background(context: Context, color: Int, radiusDp: Float = 26f): GradientDrawable =
        GradientDrawable().apply {
            setColor(color)
            cornerRadius = radiusDp * context.resources.displayMetrics.density
        }

    fun swatch(context: Context, color: Int): GradientDrawable =
        GradientDrawable().apply {
            shape = GradientDrawable.OVAL
            setColor(color)
            setStroke(dp(context, 1), Color.GRAY)
        }

    fun slider(view: SeekBar, accent: Int, muted: Int, label: String? = null) {
        val context = view.context
        val inactive = if (Color.alpha(muted) < 128 || Color.luminance(muted) < .025f) Color.rgb(70, 70, 73) else muted

        view.progressTintList = null
        view.progressBackgroundTintList = null
        view.secondaryProgressTintList = null

        fun track(color: Int) = background(context, color, 5f).apply { setSize(dp(context, 120), dp(context, 10)) }
        view.progressDrawable =
            LayerDrawable(arrayOf(track(inactive), ClipDrawable(track(accent), Gravity.START, ClipDrawable.HORIZONTAL))).apply {
                setId(0, android.R.id.background)
                setId(1, android.R.id.progress)
                for (index in 0..1) {
                    setLayerHeight(index, dp(context, 10))
                    setLayerGravity(index, Gravity.CENTER_VERTICAL or Gravity.FILL_HORIZONTAL)
                }
            }
        view.thumb =
            swatch(context, Color.WHITE).apply {
                setSize(dp(context, 20), dp(context, 20))
                setStroke(0, Color.TRANSPARENT)
            }
        view.thumbTintList = ColorStateList.valueOf(Color.WHITE)
        view.minimumHeight = dp(context, 48)
        view.setPadding(dp(context, 10), dp(context, 8), dp(context, 10), dp(context, 8))
        if (label != null) view.contentDescription = label
        view.isFocusable = true
        view.isFocusableInTouchMode = false
        view.splitTrack = false
    }

    @Suppress("DEPRECATION")
    fun toggle(view: Switch, accent: Int, textColor: Int) {
        val context = view.context
        view.showText = false
        view.switchPadding = dp(context, 12)
        view.minimumHeight = dp(context, 48)
        view.textSize = 15f
        view.includeFontPadding = false
        view.setTextColor(textColor)
        view.minimumWidth = dp(context, 54)
        view.background = pressSurface(context, MENU_SURFACE)
        styleOutlinedSettingsSwitch(
            view,
            widthDp = 40,
            heightDp = 24,
            trackColors = ColorStateList(arrayOf(intArrayOf(android.R.attr.state_checked), intArrayOf()), intArrayOf(accent, Color.DKGRAY)),
        )
        SystemTypography.apply(view, false)
    }

    /** A single visual element owns all of its controls, in one neutral settings surface. */
    fun elementCard(context: Context, title: String, surface: Int, textColor: Int): LinearLayout =
        LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            background = background(context, surface)
            setPadding(dp(context, 8), dp(context, 10), dp(context, 8), dp(context, 10))
            addView(
                TextView(context).apply {
                    text = title
                    textSize = 15f
                    setTextColor(textColor)
                    setPadding(dp(context, 8), dp(context, 4), dp(context, 8), dp(context, 8))
                    SystemTypography.apply(this, true)
                    if (android.os.Build.VERSION.SDK_INT >= 28) isAccessibilityHeading = true
                },
            )
        }

    /** Circular page arcs need more vertical clearance than rectangular screens. */
    fun pagePadding(root: LinearLayout) {
        val config = root.resources.configuration
        val round = config.isScreenRound
        val horizontal = if (round) ((config.screenWidthDp.takeIf { it > 0 } ?: 192) * .085f).roundToInt().coerceIn(16, 28) else 12
        root.setPadding(dp(root.context, horizontal), dp(root.context, if (round) 32 else 16), dp(root.context, horizontal), dp(root.context, if (round) 56 else 24))
    }

    fun navigationRow(context: Context, title: String, summary: String?, textColor: Int, secondaryColor: Int, onClick: () -> Unit): LinearLayout =
        LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            minimumHeight = dp(context, 48)
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(context, 14), dp(context, 12), dp(context, 14), dp(context, 12))

            fun label(value: String, size: Float, color: Int) =
                TextView(context).apply {
                    text = value
                    textSize = size
                    includeFontPadding = false
                    setTextColor(color)
                    SystemTypography.apply(this, false)
                }
            addView(label(title, 15f, textColor))
            if (!summary.isNullOrBlank()) addView(label(summary, 12f, secondaryColor), LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(context, 4) })
            background = android.graphics.drawable.RippleDrawable(ColorStateList.valueOf(0x22FFFFFF), null, background(context, Color.WHITE))
            isFocusable = true
            setOnClickListener { onClick() }
        }

    fun navigationGroup(context: Context, rows: List<View>, surface: Int): LinearLayout =
        LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            background = background(context, surface)
            clipToOutline = true
            rows.forEachIndexed { index, row ->
                if (index > 0) {
                    addView(
                        View(context).apply { setBackgroundColor(0x225F6368) },
                        LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(context, 1)).apply {
                            marginStart = dp(context, 14)
                            marginEnd = dp(context, 14)
                        },
                    )
                }
                addView(row, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
            }
        }

    fun choice(context: Context, label: String, selected: Boolean, accent: Int, surface: Int, onClick: () -> Unit): TextView =
        TextView(context).apply {
            text = label
            textSize = 15f
            includeFontPadding = false
            setTextColor(Color.WHITE)
            SystemTypography.apply(this, false)
            gravity = Gravity.CENTER_VERTICAL
            minimumHeight = dp(context, 48)
            setPadding(dp(context, 14), dp(context, 12), dp(context, 14), dp(context, 12))
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
            background = pressSurface(context, if (selected) MENU_RAISED_SURFACE else surface)
            val ring =
                swatch(context, Color.TRANSPARENT).apply {
                    setStroke(dp(context, 2), if (selected) accent else Color.GRAY)
                }
            val indicator =
                LayerDrawable(arrayOf(ring, swatch(context, if (selected) accent else Color.TRANSPARENT).apply { setStroke(0, Color.TRANSPARENT) })).apply {
                    setLayerSize(1, dp(context, 10), dp(context, 10))
                    setLayerGravity(1, Gravity.CENTER)
                    setBounds(0, 0, dp(context, 20), dp(context, 20))
                }
            setCompoundDrawablesRelative(null, null, indicator, null)
            compoundDrawablePadding = dp(context, 10)
            isSelected = selected
            isFocusable = true
            accessibilityDelegate =
                object : View.AccessibilityDelegate() {
                    @Suppress("DEPRECATION") // Wear OS API 33-35 still requires the Boolean checked setter.
                    override fun onInitializeAccessibilityNodeInfo(host: View, info: AccessibilityNodeInfo) {
                        super.onInitializeAccessibilityNodeInfo(host, info)
                        info.className = android.widget.RadioButton::class.java.name
                        info.isCheckable = true
                        if (android.os.Build.VERSION.SDK_INT >= 36) {
                            info.setChecked(if (selected) AccessibilityNodeInfo.CHECKED_STATE_TRUE else AccessibilityNodeInfo.CHECKED_STATE_FALSE)
                        } else {
                            info.isChecked = selected
                        }
                    }
                }
            setOnClickListener {
                if (!selected) selectionFeedback(this)
                onClick()
            }
        }

    /** Only button steps persist here; native gesture callbacks remain owned by the caller. */
    fun inlineSlider(slider: SeekBar, onStep: (Int) -> Unit): LinearLayout =
        LinearLayout(slider.context).apply {
            orientation = LinearLayout.VERTICAL

            fun stepButton(label: String, description: String, delta: Int) =
                android.widget.Button(context).apply {
                    text = label
                    contentDescription = listOfNotNull(slider.contentDescription?.toString(), description).joinToString(": ")
                    actionButton(this, MENU_RAISED_SURFACE, Color.WHITE)
                    textSize = 20f
                    SystemTypography.apply(this, false)
                    setPadding(0, 0, 0, 0)
                    setOnClickListener {
                        if (!slider.isEnabled) return@setOnClickListener
                        val value = (slider.progress + delta).coerceIn(slider.min, slider.max)
                        if (value != slider.progress) {
                            selectionFeedback(this)
                            slider.progress = value
                            onStep(value)
                        }
                    }
                }
            // Preserve the full gesture track even inside narrow, nested round-screen cards.
            addView(slider, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
            addView(
                LinearLayout(context).apply {
                    gravity = Gravity.CENTER_VERTICAL
                    addView(stepButton("−", "Verringern", -1), LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { marginEnd = dp(context, 3) })
                    addView(stepButton("+", "Erhöhen", 1), LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { marginStart = dp(context, 3) })
                },
                LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT),
            )
        }

    fun header(context: Context, title: String, textColor: Int, back: () -> Unit = {}): LinearLayout =
        LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            minimumHeight = dp(context, 48)
            setPadding(0, dp(context, 6), 0, dp(context, 6))
            addView(
                TextView(context).apply {
                    text = title
                    textSize = 21f
                    includeFontPadding = false
                    setTextColor(textColor)
                    gravity = Gravity.CENTER
                    textAlignment = View.TEXT_ALIGNMENT_CENTER
                    SystemTypography.apply(this, true)
                    if (android.os.Build.VERSION.SDK_INT >= 28) isAccessibilityHeading = true
                },
                LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT),
            )
        }
}

/** Navigation is an icon, so increasing the system font never clips a text glyph. */
