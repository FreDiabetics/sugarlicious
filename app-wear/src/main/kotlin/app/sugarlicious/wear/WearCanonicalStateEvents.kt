package app.sugarlicious.wear

import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.asSharedFlow

/** Refreshes local Sugarlicious surfaces when the phone-fed state changes. */
internal object WearCanonicalStateEvents {
    private val mutableUpdates = MutableSharedFlow<Unit>(extraBufferCapacity = 1)
    val updates = mutableUpdates.asSharedFlow()

    fun publishLocalReadingUpdate() {
        mutableUpdates.tryEmit(Unit)
    }
}
