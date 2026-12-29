package app.sugarlicious.mobile

import android.content.Context
import android.graphics.BitmapFactory
import android.util.Base64
import androidx.compose.foundation.Image
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.PageSize
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Canvas
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.CanvasDrawScope
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.util.lerp
import app.sugarlicious.mobile.ui.theme.SugarliciousColors
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.util.Calendar
import java.util.TimeZone
import kotlin.math.abs

internal fun watchFaceIdForCarouselPage(page: Int): Int = sugarliciousWatchFaceIds[page % sugarliciousWatchFaceIds.size]

private const val carouselPages = 400

internal object OverviewWatchHeroLayout {
    const val FRAME_HEIGHT_DP = 272
    const val GAP_DP = 3
    const val MODEL_HEIGHT_DP = 24
    const val PILL_ICON_SIZE_DP = 14
    const val PILL_VERTICAL_PADDING_DP = 6
}

private val carouselPageSpacing = 8.dp

private object GalaxyWatchUltraFrameLoader {
    private val mutex = Mutex()

    @Volatile
    private var cached: androidx.compose.ui.graphics.ImageBitmap? = null

    fun cachedOrNull(): androidx.compose.ui.graphics.ImageBitmap? = cached

    suspend fun load(context: Context): androidx.compose.ui.graphics.ImageBitmap? {
        cached?.let { return it }
        return mutex.withLock {
            cached ?: withContext(Dispatchers.IO) {
                val svg =
                    context.resources
                        .openRawResource(R.raw.galaxy_watch_ultra_mockup_exact)
                        .bufferedReader()
                        .use { reader -> reader.readText() }
                val marker = "data:image/png;base64,"
                val start = svg.indexOf(marker)
                if (start < 0) return@withContext null
                val dataStart = start + marker.length
                val dataEnd = svg.indexOf('"', dataStart)
                if (dataEnd <= dataStart) return@withContext null
                val bytes = Base64.decode(svg.substring(dataStart, dataEnd), Base64.DEFAULT)
                if (
                    bytes.size < 8 ||
                    bytes[0] != 0x89.toByte() ||
                    bytes[1] != 0x50.toByte() ||
                    bytes[2] != 0x4e.toByte() ||
                    bytes[3] != 0x47.toByte()
                ) {
                    return@withContext null
                }
                val options =
                    BitmapFactory.Options().apply {
                        inSampleSize = 2
                        inPreferredConfig = android.graphics.Bitmap.Config.ARGB_8888
                    }
                BitmapFactory
                    .decodeByteArray(bytes, 0, bytes.size, options)
                    ?.also { bitmap -> bitmap.prepareToDraw() }
                    ?.asImageBitmap()
            }.also { decoded -> cached = decoded }
        }
    }
}

internal fun carouselTargetPage(
    currentPage: Int,
    dragDistance: Float,
    pageCount: Int = carouselPages,
): Int {
    if (abs(dragDistance) < 24f) return currentPage.coerceIn(0, pageCount - 1)
    val direction = if (dragDistance < 0f) 1 else -1
    return (currentPage + direction).coerceIn(0, pageCount - 1)
}

internal fun carouselPageVisibility(distanceFromCenter: Float): Float = if (distanceFromCenter <= 0.50f) 1f else 0f

internal data class WatchPreviewHandAngles(
    val hour: Float,
    val minute: Float,
    val second: Float,
)

internal fun watchPreviewHandAngles(
    epochMs: Long,
    timeZone: TimeZone = TimeZone.getDefault(),
): WatchPreviewHandAngles {
    val calendar =
        Calendar.getInstance(timeZone).apply {
            timeInMillis = epochMs
        }
    val seconds = calendar.get(Calendar.SECOND) + calendar.get(Calendar.MILLISECOND) / 1_000f
    val minutes = calendar.get(Calendar.MINUTE) + seconds / 60f
    val hours = calendar.get(Calendar.HOUR) + minutes / 60f
    return WatchPreviewHandAngles(
        hour = hours * 30f,
        minute = minutes * 6f,
        second = seconds * 6f,
    )
}

@Composable
internal fun OverviewWatchFaceTile(
    diagnostics: DiagnosticsSnapshot,
    selectedFaceIndex: Int,
    onSelectedFace: (Int) -> Unit,
    onEdit: () -> Unit,
    interactive: Boolean = true,
    highlightedSlot: NativeWatchSlot? = null,
    slotAssignments: Map<Int, Int> = emptyMap(),
    editableSlots: List<NativeWatchSlot> = emptyList(),
    constrainedLayout: Boolean = false,
    showConnection: Boolean = true,
) {
    val context = LocalContext.current
    val appContext = context.applicationContext
    LaunchedEffect(appContext) {
        runCatching { requestWatchRuntimeStatus(appContext) }
    }

    val selected = supportedSugarliciousFaceIndex(selectedFaceIndex)
    val selectedPageOffset = sugarliciousWatchFaceIds.indexOf(selected)
    val maximumHeight = if (constrainedLayout) 208.dp else OverviewWatchHeroLayout.FRAME_HEIGHT_DP.dp
    val host = androidx.compose.ui.platform.LocalView.current
    val model = diagnostics.connectedWatchModels.takeIf { isWatchConnected(diagnostics.reachableWatches) && it.isNotBlank() }
    val faceName = sugarliciousWatchFaceCards.getValue(selected).name
    val midpoint = carouselPages / 2
    val aligned = midpoint - midpoint % sugarliciousWatchFaceIds.size
    val pager =
        rememberPagerState(
            initialPage = aligned + selectedPageOffset,
            pageCount = { carouselPages },
        )
    val carouselScope = rememberCoroutineScope()

    LaunchedEffect(selected) {
        if (watchFaceIdForCarouselPage(pager.settledPage) != selected) pager.scrollToPage(aligned + selectedPageOffset)
    }

    LaunchedEffect(pager.settledPage) {
        val index = watchFaceIdForCarouselPage(pager.settledPage)
        if (index != selected) {
            onSelectedFace(index)
        }
    }

    Column(
        modifier = Modifier.fillMaxWidth(),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(OverviewWatchHeroLayout.GAP_DP.dp),
    ) {
        BoxWithConstraints(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .heightIn(max = maximumHeight)
                    .aspectRatio(1.5f)
                    .clipToBounds(),
            contentAlignment = Alignment.Center,
        ) {
            val oneStepSwipe =
                Modifier.pointerInput(pager.settledPage) {
                    var dragDistance = 0f
                    detectHorizontalDragGestures(
                        onDragStart = { dragDistance = 0f },
                        onHorizontalDrag = { change, amount ->
                            dragDistance += amount
                            change.consume()
                        },
                        onDragEnd = {
                            val target = carouselTargetPage(pager.settledPage, dragDistance)
                            if (target != pager.settledPage) {
                                carouselScope.launch { pager.animateScrollToPage(target) }
                            }
                        },
                        onDragCancel = { dragDistance = 0f },
                    )
                }
            val actualHeight = minOf(maxHeight, maxWidth / 1.5f)
            val faceSize = actualHeight * .603f
            val centeredPadding = ((maxWidth - faceSize) / 2).coerceAtLeast(0.dp)

            GalaxyWatchUltraFrame()

            HorizontalPager(
                state = pager,
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(horizontal = centeredPadding),
                pageSpacing = carouselPageSpacing,
                pageSize = PageSize.Fixed(faceSize),
                userScrollEnabled = false,
                verticalAlignment = Alignment.CenterVertically,
            ) { page ->
                val index = watchFaceIdForCarouselPage(page)
                Box(
                    modifier =
                        Modifier
                            .offset(y = actualHeight * -.031f)
                            .graphicsLayer {
                                val rawDistance = abs((pager.currentPage - page) + pager.currentPageOffsetFraction)
                                val distance = rawDistance.coerceIn(0f, 1f)
                                val scale = lerp(1f, 0.73f, distance)
                                scaleX = scale
                                scaleY = scale
                                alpha = carouselPageVisibility(rawDistance)
                            },
                    contentAlignment = Alignment.Center,
                ) {
                    FaceDial(index, editableSlots, if (index == selected) slotAssignments else emptyMap(), Modifier.size(faceSize))
                    if (index == selected && highlightedSlot != null) {
                        NativeWatchSlotHighlight(highlightedSlot, Modifier.size(faceSize))
                    }
                }
            }

            if (interactive) {
                Box(
                    modifier =
                        Modifier
                            .matchParentSize()
                            .pointerInput(host) {
                                awaitEachGesture {
                                    awaitFirstDown(requireUnconsumed = false)
                                    host.parent?.requestDisallowInterceptTouchEvent(true)
                                    try {
                                        waitForUpOrCancellation()
                                    } finally {
                                        host.parent?.requestDisallowInterceptTouchEvent(false)
                                    }
                                }
                            }.then(oneStepSwipe)
                            .oneUiPress(RoundedCornerShape(28.dp), onClick = onEdit),
                )
            }
        }

        Column(
            modifier = Modifier.fillMaxWidth().padding(bottom = 6.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(OverviewWatchHeroLayout.GAP_DP.dp),
        ) {
            Box(
                modifier = Modifier.fillMaxWidth().heightIn(min = OverviewWatchHeroLayout.MODEL_HEIGHT_DP.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = faceName,
                    color = OneUiWidgetStyle.primary,
                    fontSize = 26.sp,
                    fontWeight = FontWeight.Bold,
                )
            }

            model?.let {
                Text(it, color = OneUiWidgetStyle.secondary, fontSize = 14.sp, textAlign = androidx.compose.ui.text.style.TextAlign.Center)
            }
            if (showConnection) WatchConnectionPill(diagnostics)
        }
    }
}

@Composable
private fun GalaxyWatchUltraFrame() {
    val context = LocalContext.current.applicationContext
    val frame by produceState(
        initialValue = GalaxyWatchUltraFrameLoader.cachedOrNull(),
        key1 = context,
    ) {
        value = GalaxyWatchUltraFrameLoader.load(context)
    }
    frame?.let { bitmap ->
        Image(
            bitmap = bitmap,
            contentDescription = "Galaxy Watch Ultra",
            modifier = Modifier.fillMaxSize(),
            contentScale = ContentScale.Fit,
        )
    }
}

@Composable
internal fun FaceDial(
    index: Int,
    slots: List<NativeWatchSlot>,
    assignments: Map<Int, Int>,
    modifier: Modifier = Modifier,
) {
    Box(modifier.clip(CircleShape)) {
        if (assignments.isEmpty() || index !in setOf(0, 2)) {
            Image(
                painter = painterResource(sugarliciousWatchFaceCards.getValue(index).preview),
                contentDescription = "${sugarliciousWatchFaceCards.getValue(index).name} · Vorschau",
                modifier = Modifier.matchParentSize(),
                contentScale = ContentScale.Fit,
            )
        } else {
            val context = LocalContext.current
            val preview =
                remember(index, slots, assignments, context) {
                    val bitmap = ImageBitmap(512, 512)
                    CanvasDrawScope().draw(
                        Density(1f),
                        LayoutDirection.Ltr,
                        Canvas(bitmap),
                        Size(512f, 512f),
                    ) {
                        drawNativeFacePreview(index, slots, assignments, context)
                    }
                    bitmap
                }
            Image(
                preview,
                "${sugarliciousWatchFaceCards.getValue(index).name} · Vorschau",
                Modifier.matchParentSize(),
                contentScale = ContentScale.Fit,
            )
        }
    }
}

@Composable
internal fun WatchConnectionPill(diagnostics: DiagnosticsSnapshot, compact: Boolean = false) {
    val syncStatus = diagnostics.syncStatus
    val connected = isWatchConnected(diagnostics.reachableWatches)
    val pending = !connected && syncStatus == "pending"

    val statusColor =
        when {
            connected ->
                if (SugarliciousColors.palette.isLight) {
                    androidx.compose.ui.graphics
                        .Color(0xFF25684E)
                } else {
                    androidx.compose.ui.graphics
                        .Color(0xFFA8DFBF)
                }
            else -> OneUiWidgetStyle.secondary
        }
    val statusText =
        when {
            connected ->
                androidx.compose.ui.res
                    .stringResource(R.string.watch_connected)
            pending ->
                androidx.compose.ui.res
                    .stringResource(R.string.watch_pending)
            else ->
                androidx.compose.ui.res
                    .stringResource(R.string.watch_offline)
        }

    Surface(
        shape = RoundedCornerShape(999.dp),
        color = statusColor.copy(alpha = 0.14f),
        border =
            androidx.compose.foundation.BorderStroke(
                width = 1.dp,
                color = statusColor.copy(alpha = 0.72f),
            ),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = if (compact) 8.dp else 12.dp, vertical = if (compact) 4.dp else OverviewWatchHeroLayout.PILL_VERTICAL_PADDING_DP.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            SugarliciousIcon(
                drawableRes = R.drawable.ic_watch_status,
                contentDescription = null,
                modifier = Modifier.size(OverviewWatchHeroLayout.PILL_ICON_SIZE_DP.dp).offset(y = 1.dp).graphicsLayer { alpha = 1f },
                tint = statusColor,
            )
            Spacer(Modifier.width(6.dp))
            Text(
                text = statusText,
                color = statusColor,
                fontSize = 13.sp,
                fontWeight = FontWeight.Bold,
            )
        }
    }
}
