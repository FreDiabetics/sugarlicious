package app.sugarlicious.mobile

import android.widget.Toast
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.sugarlicious.model.TherapyDisplayState
import kotlinx.coroutines.launch

internal enum class WatchFaceSelectionEvent {
    USER_SELECTION,
    CGM_REFRESH,
    COLLECTOR_REFRESH,
    DATA_LAYER_REFRESH,
}

internal fun reduceWatchFaceSelection(
    currentFaceIndex: Int,
    requestedFaceIndex: Int?,
    event: WatchFaceSelectionEvent,
): Int =
    if (event == WatchFaceSelectionEvent.USER_SELECTION && requestedFaceIndex != null) {
        supportedSugarliciousFaceIndex(requestedFaceIndex)
    } else {
        supportedSugarliciousFaceIndex(currentFaceIndex)
    }

internal data class SugarliciousWatchFaceCard(
    val name: String,
    val style: String,
    val slots: Int,
    val features: List<String>,
    val preview: Int,
)

internal val sugarliciousWatchFaceCards =
    mapOf(
        0 to SugarliciousWatchFaceCard("ApeX Classic", "Analog", 8, listOf("Graph", "AOD"), R.drawable.apex_catalog_preview),
        2 to SugarliciousWatchFaceCard("Orbit Classic", "Analog", 7, listOf("Graph", "AOD"), R.drawable.orbit_catalog_preview),
        20 to SugarliciousWatchFaceCard("ApeX", "Analog", 8, listOf("Graph", "AOD"), R.drawable.face_apex2_preview),
        21 to SugarliciousWatchFaceCard("Orbit", "Analog", 7, listOf("Graph", "AOD"), R.drawable.face_orbit2_preview),
        22 to SugarliciousWatchFaceCard("Vigil", "Analog", 8, listOf("Graph", "AOD"), R.drawable.face_vigil_preview),
        23 to SugarliciousWatchFaceCard("Axis", "Analog", 4, listOf("Graph", "AOD"), R.drawable.face_axis_preview),
        24 to SugarliciousWatchFaceCard("Pulse", "Analog", 8, listOf("Graph", "AOD"), R.drawable.face_pulse_preview),
        25 to SugarliciousWatchFaceCard("Atlas", "Digital", 7, listOf("Graph", "AOD"), R.drawable.face_atlas_preview),
        26 to SugarliciousWatchFaceCard("Aktiv", "Digital", 8, listOf("AOD"), R.drawable.face_aktiv_preview),
        27 to SugarliciousWatchFaceCard("Tinte", "Digital", 4, listOf("AOD"), R.drawable.face_tinte_preview),
        28 to SugarliciousWatchFaceCard("Einfach Ultra", "Analog", 4, listOf("Graph", "AOD"), R.drawable.face_simpleultra_preview),
        29 to SugarliciousWatchFaceCard("AAPS V4", "Analog", 5, listOf("Graph", "AOD"), R.drawable.face_aapsv4_preview),
    )

internal val sugarliciousWatchFaceIds = sugarliciousWatchFaceCards.keys.toList()
internal val watchFaceMenuSections = listOf("Sugarlicious Ziffernblätter" to sugarliciousWatchFaceIds)

internal fun supportedSugarliciousFaceIndex(index: Int): Int = if (index in sugarliciousWatchFaceCards) index else 0

@Composable
internal fun SugarliciousWatchScreen(
    state: TherapyDisplayState?,
    preferences: DashboardUiPreferences,
    onSelectedFace: (Int) -> Unit,
    diagnostics: DiagnosticsSnapshot,
) {
    val context = LocalContext.current
    val appContext = context.applicationContext
    val savedFaceIndex = SugarliciousWatchFaceSelectionStore.read(appContext, preferences.watchFaceIndex)
    var activeFaceIndex by remember(savedFaceIndex) { mutableIntStateOf(savedFaceIndex) }
    val editingFaceIndex = activeFaceIndex
    val nativeSlotResources = androidx.compose.ui.platform.LocalResources.current
    val nativeSlots =
        remember(editingFaceIndex, nativeSlotResources) {
            when (editingFaceIndex) {
                0 -> nativeSlotResources.openRawResource(R.raw.native_apex_slots).use(::readNativeWatchSlots)
                2 -> nativeSlotResources.openRawResource(R.raw.native_orbit_slots).use(::readNativeWatchSlots)
                else -> emptyList()
            }
        }
    var selectedSlotId by rememberSaveable(editingFaceIndex) { mutableStateOf(nativeSlotPreviewEntries(nativeSlots).firstOrNull(::isNativeSlotEditable)?.id) }
    var slotAssignments by remember(editingFaceIndex) { mutableStateOf(WatchFacePresetStore.readSlots(appContext, editingFaceIndex)) }
    val selectedSlot = nativeSlots.firstOrNull { it.id == selectedSlotId && isNativeSlotEditable(it) }
    val listState = rememberLazyListState()

    fun selectFace(index: Int) {
        activeFaceIndex = reduceWatchFaceSelection(activeFaceIndex, index, WatchFaceSelectionEvent.USER_SELECTION)
        SugarliciousWatchFaceSelectionStore.write(appContext, index)
        WatchFacePresetStore.activate(appContext, index)
        onSelectedFace(index)
    }

    val scope = rememberCoroutineScope()
    val clearance = with(LocalDensity.current) { nativeSlotResources.dashboardNavigationClearance.toDp() }
    val catalogStart = 2
    val editorStart = catalogStart + watchFaceMenuSections.sumOf { 1 + (it.second.size + 1) / 2 }

    BoxWithConstraints(Modifier.fillMaxSize()) {
        val constrained = maxWidth < 360.dp || maxHeight < 600.dp || LocalDensity.current.fontScale > 1.2f
        MenuList(
            Modifier.fillMaxSize(),
            state = listState,
            bottomDepth = clearance + 24.dp,
            revealTopBackdrop = true,
            contentPadding = PaddingValues(bottom = clearance + 12.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item {
                OverviewWatchFaceTile(
                    diagnostics,
                    activeFaceIndex,
                    onSelectedFace = ::selectFace,
                    onEdit = { scope.launch { listState.animateScrollToItem(catalogStart) } },
                    highlightedSlot = selectedSlot,
                    slotAssignments = slotAssignments,
                    editableSlots = nativeSlots,
                    constrainedLayout = constrained,
                )
            }
            item {
                WatchActions(
                    faceIndex = activeFaceIndex,
                    hasSlots = nativeSlots.isNotEmpty(),
                    onCatalog = { scope.launch { listState.animateScrollToItem(catalogStart) } },
                    onEdit = { scope.launch { listState.animateScrollToItem(editorStart) } },
                )
            }
            watchFaceMenuSections.forEach { (sectionTitle, faceIndices) ->
                item {
                    Text(
                        text = sectionTitle,
                        modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp),
                        color = OneUiWidgetStyle.primary,
                        fontSize = 20.sp,
                        fontWeight = FontWeight.Bold,
                        textAlign = TextAlign.Start,
                    )
                }
                items(faceIndices.chunked(2)) { indices ->
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        indices.forEach { index ->
                            val enabled = true
                            WatchFaceTile(
                                modifier = Modifier.weight(1f),
                                face = sugarliciousWatchFaceCards.getValue(index),
                                index = index,
                                slotAssignments = if (index == editingFaceIndex) slotAssignments else WatchFacePresetStore.readSlots(appContext, index),
                                selected = activeFaceIndex == index,
                                enabled = enabled,
                                onSelected = { selectFace(index) },
                            )
                        }
                        if (indices.size == 1) Spacer(Modifier.weight(1f))
                    }
                }
            }

            item {
                if (nativeSlots.isNotEmpty()) {
                    Surface(shape = RoundedCornerShape(28.dp), color = OneUiWidgetStyle.card) {
                        NativeWatchSlotPanel(editingFaceIndex, nativeSlots, selectedSlotId, slotAssignments, constrained) { selectedSlotId = it }
                    }
                }
                Text(
                    text = "Komplikationen",
                    modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp),
                    color = OneUiWidgetStyle.primary,
                    fontSize = 20.sp,
                    fontWeight = FontWeight.Bold,
                    textAlign = TextAlign.Start,
                )
            }
            item {
                key(editingFaceIndex) {
                    CompositionLocalProvider(LocalSugarliciousTrendArrowMaxSize provides 32.dp) {
                        ComplicationStudio(
                            state = state,
                            selectedSlot = selectedSlot,
                            selectedVariantId = selectedSlot?.let { slotAssignments[it.id] ?: nativeDefaultVariant(it) },
                            onSlotVariantSelected = { variant ->
                                selectedSlot?.let { slot ->
                                    val updated = slotAssignments + (slot.id to variant)
                                    WatchFacePresetStore.saveSlots(appContext, editingFaceIndex, updated)
                                    slotAssignments = updated
                                }
                            },
                            showSendButton = false,
                            onPresetChanged = { updated -> WatchFacePresetStore.save(appContext, editingFaceIndex, updated) },
                        )
                    }
                }
            }
        }
    }
}

@Composable
internal fun watchSelectionColor() =
    lerp(OneUiWidgetStyle.card, OneUiWidgetStyle.accent, if (OneUiWidgetStyle.page.luminance() < .5f) .27f else .19f)

@Composable
private fun WatchFaceTile(
    modifier: Modifier,
    face: SugarliciousWatchFaceCard,
    index: Int,
    slotAssignments: Map<Int, Int>,
    selected: Boolean,
    enabled: Boolean,
    onSelected: () -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val resources = androidx.compose.ui.platform.LocalResources.current
    val nativeSlots =
        remember(index, resources) {
            when (index) {
                0 -> resources.openRawResource(R.raw.native_apex_slots).use(::readNativeWatchSlots)
                2 -> resources.openRawResource(R.raw.native_orbit_slots).use(::readNativeWatchSlots)
                else -> emptyList()
            }
        }
    val shape = RoundedCornerShape(28.dp)

    Surface(
        modifier =
            modifier
                .heightIn(min = 144.dp)
                .semantics { this.selected = selected }
                .oneUiPress(shape, enabled = enabled, role = Role.RadioButton) {
                    onSelected()
                    scope.launch {
                        val appContext = context.applicationContext
                        val preset = WatchFacePresetStore.activate(appContext, index)
                        runCatching { syncComplicationPreset(appContext, preset) }
                        val nodes = runCatching { requestWatchFaceApply(appContext, index) }.getOrDefault(0)
                        if (nodes == 0) {
                            Toast.makeText(context, R.string.watch_unavailable, Toast.LENGTH_SHORT).show()
                        }
                    }
                },
        shape = shape,
        color = if (selected) watchSelectionColor() else OneUiWidgetStyle.card,
    ) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 10.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
        ) {
            androidx.compose.foundation.layout.Box(Modifier.fillMaxWidth().aspectRatio(1f)) {
                FaceDial(index, nativeSlots, slotAssignments, Modifier.fillMaxSize())
            }

            Text(
                text = face.name,
                modifier = Modifier.fillMaxWidth().padding(top = 7.dp),
                color = if (enabled) OneUiWidgetStyle.primary else OneUiWidgetStyle.secondary,
                style = oneUiMenuTypography.bodyLarge,
                fontWeight = FontWeight.Bold,
                textAlign = TextAlign.Center,
            )
        }
    }
}

@Composable
private fun WatchActions(
    faceIndex: Int,
    hasSlots: Boolean,
    onCatalog: () -> Unit,
    onEdit: () -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var sending by remember { mutableStateOf(false) }
    val shape = RoundedCornerShape(28.dp)

    @Composable
    fun androidx.compose.foundation.layout.RowScope.action(label: Int, icon: Int, click: () -> Unit) {
        Column(
            modifier =
                Modifier
                    .weight(1f)
                    .oneUiPress(RoundedCornerShape(20.dp), role = Role.Button, onClick = click)
                    .padding(horizontal = 4.dp, vertical = 16.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            SugarliciousIcon(icon, null, Modifier.size(26.dp), OneUiWidgetStyle.accent)
            Text(
                text = stringResource(label),
                style = oneUiMenuTypography.bodyMedium,
                color = OneUiWidgetStyle.primary,
                textAlign = TextAlign.Center,
                fontSize = 13.sp,
                lineHeight = 18.sp,
            )
        }
    }
    Surface(shape = shape, color = OneUiWidgetStyle.card, modifier = Modifier.fillMaxWidth()) {
        Row(Modifier.padding(4.dp), verticalAlignment = Alignment.CenterVertically) {
            action(R.string.watch_faces, R.drawable.ic_galaxywatch_filled, onCatalog)
            action(R.string.watch_edit, R.drawable.ic_settings) {
                if (hasSlots) onEdit() else openWatchEditor(context)
            }
            action(R.string.watch_send_preset, R.drawable.ic_sendtowatch_filled) {
                if (!sending) {
                    sending = true
                    scope.launch {
                        try {
                            val app = context.applicationContext
                            val slots = WatchFacePresetStore.readSlots(app, faceIndex)
                            val ids = slots.values.distinct().ifEmpty { WatchFacePresetStore.read(app, faceIndex) }
                            syncComplicationPreset(app, ids)
                            val sent = requestWatchFaceApply(app, faceIndex)
                            Toast.makeText(context, if (sent > 0) R.string.watch_sent else R.string.watch_unavailable, Toast.LENGTH_SHORT).show()
                        } catch (cancelled: kotlinx.coroutines.CancellationException) {
                            throw cancelled
                        } catch (failure: Exception) {
                            context.recordMobileDiagnostic("SYNC", "WATCH-APPLY-503", "Watchface delivery failed", metadata = mapOf("error" to failure.javaClass.simpleName))
                            Toast.makeText(context, R.string.watch_unavailable, Toast.LENGTH_SHORT).show()
                        } finally {
                            sending = false
                        }
                    }
                }
            }
        }
    }
}

private fun openWatchEditor(context: android.content.Context) {
    val launch =
        listOf("com.samsung.android.app.watchmanager", "com.google.android.apps.wear.companion")
            .firstNotNullOfOrNull { context.packageManager.getLaunchIntentForPackage(it) }
    if (launch == null || runCatching { context.startActivity(launch) }.isFailure) {
        Toast.makeText(context, R.string.watch_editor_on_device, Toast.LENGTH_SHORT).show()
    }
}
