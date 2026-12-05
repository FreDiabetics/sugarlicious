package app.sugarlicious.wear

import android.content.Context
import app.sugarlicious.model.DiagnosticBatch
import app.sugarlicious.model.DiagnosticEvent
import app.sugarlicious.model.DiagnosticSeverity
import app.sugarlicious.protocol.WearProtocol
import app.sugarlicious.storage.DiagnosticEventStore
import com.google.android.gms.wearable.Wearable
import kotlinx.coroutines.tasks.await

internal suspend fun Context.recordWatchDiagnostic(
    module: String,
    code: String,
    message: String,
    severity: DiagnosticSeverity = DiagnosticSeverity.INFO,
    metadata: Map<String, Any?> = emptyMap(),
) {
    DiagnosticEventStore(applicationContext).record(
        origin = "WATCH",
        module = module,
        code = code,
        severity = severity,
        message = message,
        metadata = metadata,
    )
}

internal suspend fun sendWatchDiagnostics(
    context: Context,
    nodeId: String,
) {
    val events =
        DiagnosticEventStore(context)
            .snapshot()
            .distinctBy(DiagnosticEvent::id)
            .sortedBy(DiagnosticEvent::occurredAtEpochMs)
            .takeLast(1_000)
    Wearable
        .getMessageClient(context)
        .sendMessage(
            nodeId,
            WearProtocol.DIAGNOSTICS_BATCH_PATH,
            WearProtocol.encodeDiagnostics(DiagnosticBatch(events, System.currentTimeMillis())),
        ).await()
}
