package org.blaykie.nativeapp.session

import androidx.lifecycle.ViewModel
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/** Survives rotation without retaining the activity or any Compose callbacks. */
internal class SessionWriter : ViewModel() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val operations = Mutex()
    val failed = MutableStateFlow(false)
    val saver = DebouncedSaver<Pair<SessionStore, Session>>(
        scope,
        write = { (store, session) -> store.save(session) },
        onWriteFailed = { failed.value = true },
    )

    private suspend fun drain(): Boolean {
        val saved = saver.flushNow()
        failed.value = !saved
        return saved
    }

    suspend fun flush(): Boolean = operations.withLock { drain() }

    fun background() {
        scope.launch { flush() }
    }

    // Restoration must also wait for an undo already writing in a retiring activity.
    suspend fun undo(store: SessionStore, current: Session, block: Int?): UndoResult =
        operations.withLock {
            if (!drain()) UndoResult.Failed
            else withContext(Dispatchers.IO) { store.undo(current, block) }
        }

    override fun onCleared() {
        scope.launch {
            try { flush() } finally { scope.cancel() }
        }
    }
}
