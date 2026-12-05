package app.sugarlicious.wear

import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.view.View
import android.view.Window
import android.view.WindowManager.LayoutParams
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.viewModels
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.util.lerp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.lifecycleScope
import app.sugarlicious.complications.ActiveProviderUpdates
import app.sugarlicious.complications.NativeApexGraphComplication
import app.sugarlicious.complications.NativeOrbitGraphComplication
import app.sugarlicious.complications.NativeOrbitLayeredGraphComplication
import app.sugarlicious.complications.WatchfaceGraphProfile
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import java.util.function.Consumer
import kotlin.math.abs
import kotlin.math.roundToInt

private const val GRAPH_POPUP_DURATION_MS = 260
private const val GRAPH_POPUP_FADE_END = 0.25f

internal fun Window.configureGraphPopupBackdrop(): (Float) -> Unit {
    addFlags(LayoutParams.FLAG_DIM_BEHIND or LayoutParams.FLAG_BLUR_BEHIND)
    val manager = context.getSystemService(android.view.WindowManager::class.java)
    val theme = context.obtainStyledAttributes(R.styleable.WatchfaceGraphBackdrop)
    val dimWithBlur = theme.getFloat(R.styleable.WatchfaceGraphBackdrop_android_backgroundDimAmount, 0f)
    val blurRadius = theme.getDimensionPixelSize(R.styleable.WatchfaceGraphBackdrop_android_windowBlurBehindRadius, 0)
    theme.recycle()
    val dimWithoutBlur = context.resources.getFraction(R.fraction.watchface_graph_dim_without_blur, 1, 1)
    var blurEnabled = manager.isCrossWindowBlurEnabled
    var strength = 0f

    fun applyBackdrop() {
        attributes =
            attributes.apply {
                dimAmount = strength * if (blurEnabled) dimWithBlur else dimWithoutBlur
                blurBehindRadius = if (blurEnabled) (strength * blurRadius).roundToInt() else 0
            }
    }
    val listener =
        Consumer<Boolean> { enabled ->
            blurEnabled = enabled
            applyBackdrop()
        }
    applyBackdrop()
    decorView.addOnAttachStateChangeListener(
        object : View.OnAttachStateChangeListener {
            override fun onViewAttachedToWindow(view: View) = manager.addCrossWindowBlurEnabledListener(listener)

            override fun onViewDetachedFromWindow(view: View) = manager.removeCrossWindowBlurEnabledListener(listener)
        },
    )
    return { amount ->
        strength = amount
        applyBackdrop()
    }
}

/** A read-only destination for the editor-colored WFF graph tap. Back returns to the watchface. */
@AndroidEntryPoint
class WatchfaceGraphActivity : ComponentActivity() {
    private val model by viewModels<WearOverviewViewModel>()
    private val requestedTarget = MutableStateFlow<GraphPopupTarget?>(null)
    private var closing by mutableStateOf(false)

    private fun closeGraph() {
        if (closing) return
        closing = true
        // Finish even if the watch stops scheduling animation frames during dismissal.
        lifecycleScope.launch {
            delay(GRAPH_POPUP_DURATION_MS + 40L)
            if (!isFinishing) finish()
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (!select(intent)) return
        val setBackdropStrength = window.configureGraphPopupBackdrop()
        WindowCompat.setDecorFitsSystemWindows(window, false)
        WindowInsetsControllerCompat(window, window.decorView).hide(WindowInsetsCompat.Type.systemBars())
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            overrideActivityTransition(OVERRIDE_TRANSITION_OPEN, 0, 0)
            overrideActivityTransition(OVERRIDE_TRANSITION_CLOSE, 0, 0)
        }
        setContent {
            val target by requestedTarget.collectAsStateWithLifecycle()
            val state by model.uiState.collectAsStateWithLifecycle()
            val configuration = LocalConfiguration.current
            val geometry = graphPopupGeometry(configuration.screenWidthDp, configuration.screenHeightDp)
            var viewport by remember { mutableStateOf(IntSize.Zero) }
            val timeline = remember { Animatable(0f) }
            val ready = viewport != IntSize.Zero && target != null
            BackHandler(onBack = ::closeGraph)
            LaunchedEffect(ready, closing) {
                if (!ready && !closing) return@LaunchedEffect
                val destination = if (closing) 0f else 1f
                val duration = (abs(destination - timeline.value) * GRAPH_POPUP_DURATION_MS).roundToInt()
                timeline.animateTo(destination, tween(durationMillis = duration, easing = LinearEasing)) {
                    setBackdropStrength(FastOutSlowInEasing.transform(value))
                }
                if (closing) finish()
            }
            Box(Modifier.fillMaxSize().onSizeChanged { viewport = it }, contentAlignment = Alignment.Center) {
                target?.let { selected ->
                    val bounds = graphPopupComplicationBounds(selected, viewport.width.toFloat(), viewport.height.toFloat())
                    key(selected) {
                        AndroidView(
                            factory = { context ->
                                WatchfaceGraphPopupView(context, selected).apply {
                                    setOnClickListener { closeGraph() }
                                }
                            },
                            update = { it.update(state) },
                            modifier =
                                Modifier
                                    .size(geometry.widthDp.dp, geometry.heightDp.dp)
                                    .graphicsLayer {
                                        val progress = FastOutSlowInEasing.transform(timeline.value)
                                        if (viewport != IntSize.Zero && size.width > 0f && size.height > 0f) {
                                            scaleX = lerp(bounds.width / size.width, 1f, progress)
                                            scaleY = lerp(bounds.height / size.height, 1f, progress)
                                            translationX = (bounds.center.x - viewport.width / 2f) * (1f - progress)
                                            translationY = (bounds.center.y - viewport.height / 2f) * (1f - progress)
                                        }
                                        alpha = (progress / GRAPH_POPUP_FADE_END).coerceAtMost(1f)
                                    }.clip(RoundedCornerShape(geometry.cornerRadiusDp.dp)),
                        )
                    }
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        select(intent)
    }

    override fun onStop() {
        super.onStop()
        if (!isFinishing) return
        // Samsung's watchface renderer can lose the graph bitmap when the overlay closes.
        // Re-publish just the face's graph when the overlay is no longer visible.
        val provider =
            when (requestedTarget.value?.profile) {
                WatchfaceGraphProfile.APEX -> NativeApexGraphComplication::class.java
                WatchfaceGraphProfile.ORBIT -> NativeOrbitGraphComplication::class.java
                else -> return
            }
        ActiveProviderUpdates.request(applicationContext, provider)
        if (requestedTarget.value?.profile == WatchfaceGraphProfile.ORBIT) {
            ActiveProviderUpdates.request(applicationContext, NativeOrbitLayeredGraphComplication::class.java)
        }
    }

    private fun select(intent: Intent): Boolean {
        val target = GraphPopupTarget.parse(intent.data)
        if (target == null) {
            finish()
            return false
        }
        requestedTarget.value = target
        return true
    }
}
