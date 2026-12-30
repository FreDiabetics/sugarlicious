package app.sugarlicious.wear

import android.content.ContentProvider
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.database.Cursor
import android.database.MatrixCursor
import android.net.Uri
import androidx.core.net.toUri
import app.sugarlicious.model.DataSourceId
import app.sugarlicious.model.TherapyDisplayState
import app.sugarlicious.protocol.WearProtocol
import app.sugarlicious.storage.TherapyStateStore
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking

/** Read the committed phone snapshot on the Binder thread. No second database or background sync. */
class TherapyStateProvider : ContentProvider() {
    override fun onCreate() = true

    override fun query(
        uri: Uri,
        projection: Array<out String>?,
        selection: String?,
        selectionArgs: Array<out String>?,
        sortOrder: String?,
    ): Cursor {
        require(uri == STATE_URI)
        val app = requireNotNull(context).applicationContext
        val state = runBlocking { TherapyStateStore(app).state.first() }.aapsInput()
        return MatrixCursor(arrayOf("payload"), 1).apply {
            if (state != null) addRow(arrayOf(WearProtocol.encodeStateForTransport(state)))
            setNotificationUri(app.contentResolver, STATE_URI)
        }
    }

    override fun getType(uri: Uri) = "vnd.android.cursor.item/vnd.app.sugarlicious.therapy"

    override fun insert(uri: Uri, values: ContentValues?): Uri = throw UnsupportedOperationException()

    override fun update(uri: Uri, values: ContentValues?, selection: String?, selectionArgs: Array<out String>?): Int =
        throw UnsupportedOperationException()

    override fun delete(uri: Uri, selection: String?, selectionArgs: Array<out String>?): Int =
        throw UnsupportedOperationException()

    companion object {
        private val STATE_URI = "content://app.sugarlicious.therapy/state".toUri()
        private const val PERMISSION = "app.sugarlicious.permission.READ_THERAPY"

        internal fun notifyChange(context: Context, old: TherapyDisplayState?, current: TherapyDisplayState) {
            val before = old.aapsInput()
            val after = current.aapsInput()
            if (before?.copy(canonicalRevision = after?.canonicalRevision ?: 0L, receivedAtEpochMs = current.receivedAtEpochMs) == after) return
            context.contentResolver.notifyChange(STATE_URI, null, 0)
            context.sendBroadcast(
                Intent("app.sugarlicious.action.THERAPY_CHANGED")
                    .setClassName("app.sugarwear", "app.sugarwear.TherapyChangedReceiver"),
                PERMISSION,
            )
        }
    }
}

internal fun TherapyDisplayState?.aapsInput(): TherapyDisplayState? =
    this?.takeIf { it.source == DataSourceId.ANDROID_APS && it.glucose?.source == DataSourceId.ANDROID_APS }
