package app.sugarlicious.mobile

import android.content.Context
import androidx.core.content.edit

/**
 * Keeps the enabled Sugarlicious watch-face selections on the existing dashboard_ui key, so no
 * parallel persistence store or collector-driven selection state is introduced.
 */
internal object SugarliciousWatchFaceSelectionStore {
    private const val PREFS = "dashboard_ui"
    private const val KEY_FACE_INDEX = "watchFaceIndex"
    private const val KEY_FACE_CATALOG_VERSION = "watchFaceCatalogVersion"
    private const val FACE_CATALOG_VERSION = 3

    fun read(
        context: Context,
        fallback: Int = 0,
    ): Int {
        val preferences = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val stored = preferences.getInt(KEY_FACE_INDEX, fallback)
        if (preferences.getInt(KEY_FACE_CATALOG_VERSION, 1) < 2) return 0
        return supportedSugarliciousFaceIndex(stored)
    }

    /** Migration must happen before composition and preference listeners are installed. */
    fun migrate(context: Context) {
        val preferences = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        if (preferences.getInt(KEY_FACE_CATALOG_VERSION, 1) < FACE_CATALOG_VERSION) write(context, read(context))
    }

    fun write(
        context: Context,
        faceIndex: Int,
    ) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit {
            putInt(KEY_FACE_INDEX, supportedSugarliciousFaceIndex(faceIndex))
            putInt(KEY_FACE_CATALOG_VERSION, FACE_CATALOG_VERSION)
        }
    }
}
