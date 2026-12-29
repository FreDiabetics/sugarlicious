package app.sugarlicious.mobile

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import app.sugarlicious.mobile.ui.theme.SugarliciousColorStore
import app.sugarlicious.mobile.ui.theme.SugarliciousColors
import app.sugarlicious.model.DiagnosticEvent
import app.sugarlicious.model.DiagnosticSeverity
import app.sugarlicious.storage.DiagnosticEventStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class DiagnosticActivity : ComponentActivity() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private val store by lazy { DiagnosticEventStore(applicationContext) }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        SugarliciousColors.apply(SugarliciousColorStore.load(getSharedPreferences("dashboard_ui", Context.MODE_PRIVATE)))
        configureOneUiWidgetSettingsWindow(window)
        setContent {
            OneUiWidgetSettingsTheme(dark = !SugarliciousColors.palette.isLight) {
                val events by store.events.collectAsState(initial = emptyList())
                if (intent.getBooleanExtra(WEAR_TRANSFER_ONLY, false)) {
                    val transfers = wearTransferEvents(events)
                    WearTransferLogScreen(transfers, ::finish, { copyEvents(transfers) }, { shareEvents(transfers) })
                    return@OneUiWidgetSettingsTheme
                }
                DiagnosticScreen(
                    events = events,
                    onBack = ::finish,
                    onRefreshWatch = ::refreshWatch,
                    onCopy = { copyEvents(events) },
                    onShare = { shareEvents(events) },
                    onExportBundle = { exportBundle(events) },
                    onClear = { scope.launch { store.clear() } },
                )
            }
        }
    }

    override fun onDestroy() {
        scope.cancel()
        super.onDestroy()
    }

    private fun refreshWatch() {
        scope.launch {
            val nodes = runCatching { requestWatchDiagnostics(applicationContext) }.getOrDefault(0)
            Toast
                .makeText(
                    this@DiagnosticActivity,
                    if (nodes >
                        0
                    ) {
                        "Watch-Diagnose angefordert"
                    } else {
                        "Keine Watch erreichbar"
                    },
                    Toast.LENGTH_SHORT,
                ).show()
        }
    }

    private fun copyEvents(events: List<DiagnosticEvent>) {
        getSystemService(ClipboardManager::class.java)
            .setPrimaryClip(ClipData.newPlainText("Sugarlicious Diagnose", formatDiagnosticEvents(events)))
        Toast.makeText(this, "Diagnose kopiert", Toast.LENGTH_SHORT).show()
    }

    private fun shareEvents(events: List<DiagnosticEvent>) {
        startActivity(
            Intent.createChooser(
                Intent(Intent.ACTION_SEND)
                    .setType("text/plain")
                    .putExtra(Intent.EXTRA_SUBJECT, "Sugarlicious Diagnose")
                    .putExtra(Intent.EXTRA_TEXT, formatDiagnosticEvents(events)),
                "Diagnose teilen",
            ),
        )
    }

    private fun exportBundle(events: List<DiagnosticEvent>) {
        scope.launch(Dispatchers.IO) {
            runCatching { DiagnosticBundleExporter.create(applicationContext, events) }
                .onSuccess { file ->
                    val uri = FileProvider.getUriForFile(applicationContext, "$packageName.files", file)
                    val share =
                        Intent(Intent.ACTION_SEND)
                            .setType("application/zip")
                            .putExtra(Intent.EXTRA_SUBJECT, "Sugarlicious Diagnosepaket")
                            .putExtra(Intent.EXTRA_STREAM, uri)
                            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                    runOnUiThread { startActivity(Intent.createChooser(share, "Diagnosepaket exportieren")) }
                }.onFailure { error ->
                    runOnUiThread {
                        Toast
                            .makeText(
                                this@DiagnosticActivity,
                                "Export fehlgeschlagen: ${error.message}",
                                Toast.LENGTH_LONG,
                            ).show()
                    }
                }
        }
    }
}

@Composable
private fun DiagnosticScreen(
    events: List<DiagnosticEvent>,
    onBack: () -> Unit,
    onRefreshWatch: () -> Unit,
    onCopy: () -> Unit,
    onShare: () -> Unit,
    onExportBundle: () -> Unit,
    onClear: () -> Unit,
) {
    var query by rememberSaveable { mutableStateOf("") }
    var severity by rememberSaveable { mutableStateOf<DiagnosticSeverity?>(null) }
    val filtered =
        events.filter { event ->
            (severity == null || event.severity == severity) &&
                (
                    query.isBlank() ||
                        listOf(event.code, event.module, event.message, event.origin).any { it.contains(query, ignoreCase = true) }
                )
        }

    val scroll = rememberLazyListState()
    val header = measuredSettingsCompactTitle("Diagnose", settingsWindowWidthDp()).heightDp + SETTINGS_SUBMENU_CARD_GAP_DP
    OneUiWidgetSettingsSurface(onBack = onBack, lazyScroll = scroll, title = "Diagnose") { _ ->
        MenuList(
            state = scroll,
            modifier =
                Modifier
                    .align(Alignment.TopCenter)
                    .widthIn(max = 720.dp)
                    .fillMaxSize()
                    .statusBarsPadding()
                    .navigationBarsPadding()
                    .imePadding()
                    .padding(horizontal = 16.dp),
            contentPadding =
                androidx.compose.foundation.layout
                    .PaddingValues(top = (header + LocalWidgetHeaderExpansionDp.current).dp, bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item {
                Text("SUGARLICIOUS", color = OneUiWidgetStyle.secondary, style = oneUiMenuTypography.bodyMedium)
                OutlinedTextField(
                    value = query,
                    onValueChange = { query = it },
                    label = { Text("Code, Modul oder Meldung suchen") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(24.dp),
                    colors =
                        OutlinedTextFieldDefaults.colors(
                            focusedContainerColor = OneUiWidgetStyle.card,
                            unfocusedContainerColor = OneUiWidgetStyle.card,
                        ),
                )
            }
            item {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    SeverityChip("Alle", severity == null) { severity = null }
                    SeverityChip("Warnungen", severity == DiagnosticSeverity.WARNING) { severity = DiagnosticSeverity.WARNING }
                    SeverityChip("Fehler", severity == DiagnosticSeverity.ERROR) { severity = DiagnosticSeverity.ERROR }
                }
            }
            item {
                Surface(color = OneUiWidgetStyle.card, shape = RoundedCornerShape(28.dp)) {
                    FlowRow(
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 16.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        DiagnosticAction("Watch abrufen", onRefreshWatch)
                        DiagnosticAction("Kopieren", onCopy)
                        DiagnosticAction("Teilen", onShare)
                        DiagnosticAction("Diagnosepaket exportieren", onExportBundle)
                        DiagnosticAction("Diagnose löschen", onClear, color = MaterialTheme.colorScheme.error)
                    }
                }
            }
            item {
                Text(
                    "${filtered.size} von ${events.size} Ereignissen · maximal 7 Tage / 1000 Einträge",
                    color = OneUiWidgetStyle.secondary,
                    style = oneUiMenuTypography.bodyMedium,
                )
            }
            items(filtered, key = DiagnosticEvent::id) { event -> DiagnosticEventCard(event) }
        }
    }
}

@Composable
private fun SeverityChip(label: String, selected: Boolean, onClick: () -> Unit) {
    Surface(
        color = if (selected) OneUiWidgetStyle.accent else OneUiWidgetStyle.card,
        shape = CircleShape,
        modifier =
            Modifier
                .semantics { this.selected = selected }
                .oneUiPress(CircleShape, role = Role.RadioButton, onClick = onClick),
    ) {
        Text(
            label,
            color = if (selected) MaterialTheme.colorScheme.onPrimary else OneUiWidgetStyle.primary,
            style = oneUiMenuTypography.bodyLarge,
            textAlign = TextAlign.Center,
            modifier = Modifier.heightIn(min = 48.dp).padding(horizontal = 16.dp, vertical = 13.dp),
        )
    }
}

@Composable
internal fun DiagnosticAction(label: String, onClick: () -> Unit, color: androidx.compose.ui.graphics.Color = OneUiWidgetStyle.primary) {
    Surface(
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        shape = CircleShape,
        modifier = Modifier.oneUiPress(CircleShape, role = Role.Button, onClick = onClick),
    ) {
        Text(
            label,
            color = color,
            style = oneUiMenuTypography.bodyLarge,
            textAlign = TextAlign.Center,
            modifier = Modifier.heightIn(min = 48.dp).padding(horizontal = 16.dp, vertical = 13.dp),
        )
    }
}

@Composable
private fun DiagnosticEventCard(event: DiagnosticEvent) {
    val accent =
        when (event.severity) {
            DiagnosticSeverity.ERROR -> SugarliciousColors.Red
            DiagnosticSeverity.WARNING -> SugarliciousColors.Yellow
            else -> OneUiWidgetStyle.accent
        }
    Surface(
        color = OneUiWidgetStyle.card,
        shape = RoundedCornerShape(24.dp),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(modifier = Modifier.padding(horizontal = 24.dp, vertical = 16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            FlowRow(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text(event.code, color = OneUiWidgetStyle.primary, fontWeight = FontWeight.Bold)
                Text(event.severity.name, color = accent, style = oneUiMenuTypography.bodyMedium, fontWeight = FontWeight.Bold)
            }
            Text(
                "${event.origin} · ${event.module} · ${diagnosticTime(event.occurredAtEpochMs)}",
                color = OneUiWidgetStyle.secondary,
                style = oneUiMenuTypography.bodyMedium,
            )
            Text(event.message, color = OneUiWidgetStyle.primary)
            if (event.metadata.isNotEmpty()) {
                Text(
                    event.metadata.entries.joinToString(" · ") { "${it.key}=${it.value}" },
                    color = OneUiWidgetStyle.secondary,
                    style = oneUiMenuTypography.bodyMedium,
                )
            }
        }
    }
}

internal fun formatDiagnosticEvents(events: List<DiagnosticEvent>): String =
    events.joinToString("\n") { event ->
        buildString {
            append(diagnosticTime(event.occurredAtEpochMs))
            append(" | ${event.origin} | ${event.severity} | ${event.module} | ${event.code} | ${event.message}")
            if (event.metadata.isNotEmpty()) append(" | ${event.metadata.entries.joinToString(",") { "${it.key}=${it.value}" }}")
        }
    }

private fun diagnosticTime(timestamp: Long): String = SimpleDateFormat("dd.MM.yyyy HH:mm:ss", Locale.getDefault()).format(Date(timestamp))
