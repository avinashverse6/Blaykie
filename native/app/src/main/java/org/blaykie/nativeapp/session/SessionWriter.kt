package org.blaykie.nativeapp.session

import androidx.lifecycle.ViewModel
import org.blaykie.nativeapp.document.DocumentPosition
import org.blaykie.nativeapp.document.DocumentRepository
import org.blaykie.nativeapp.document.DocumentView
import org.blaykie.nativeapp.document.recordSession
import org.blaykie.nativeapp.docx.Citation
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
    val redoHistory = RedoHistory()
    val saver = DebouncedSaver<Pair<SessionStore, Session>>(
        scope,
        write = { (store, session) -> store.save(session) },
        onWriteFailed = { failed.value = true },
    )

    // Capture plain values on main. Queue index updates in order so that navigation
    // waits for the last position without reading or syncing files on the UI thread.
    fun record(
        documents: DocumentRepository, id: String, session: Session, style: String?,
        language: String?, position: DocumentPosition, languageExplicit: Boolean? = null,
        activeCitations: List<Citation>?, view: DocumentView, lightPrintPage: Boolean,
        citationLibraryGroupId: Long,
    ) {
        scope.launch {
            operations.withLock {
                withContext(Dispatchers.IO) {
                    try {
                        documents.recordSession(id, session, style, language, position, languageExplicit,
                            activeCitations, view, lightPrintPage, citationLibraryGroupId)
                    } catch (_: Exception) {
                        // Secondary index failure must not roll back the edit journal.
                    }
                }
            }
        }
    }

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
            else withContext(Dispatchers.IO) { store.undo(current, block) }.also {
                if (it is UndoResult.Success) redoHistory.afterUndo(current, it.session)
            }
        }

    suspend fun redo(store: SessionStore, current: Session, block: Int?): UndoResult =
        operations.withLock {
            val edit = redoHistory.next(current) ?: return@withLock UndoResult.Empty
            if (!drain()) UndoResult.Failed
            else withContext(Dispatchers.IO) {
                redoTransaction(current, block, edit, store::read, store::save)
            }.also {
                if (it is UndoResult.Success) redoHistory.afterRedo(it.session)
            }
        }

    override fun onCleared() {
        scope.launch {
            try { flush() } finally { scope.cancel() }
        }
    }
}
