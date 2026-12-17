package org.blaykie.nativeapp.session

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import org.blaykie.nativeapp.docx.WordTool

/** Retained across rotation, never written to disk or shared between documents. */
internal class RedoHistory {
    private val undone = ArrayDeque<EditOperation>()
    private var source: String? = null
    private var expected by mutableStateOf<List<EditOperation>?>(null)

    fun clear() {
        undone.clear()
        source = null
        expected = null
    }

    fun next(current: Session?): EditOperation? {
        val edits = expected ?: return null
        if (current == null || current.sourceName != source || current.edits != edits) return null
        return undone.lastOrNull()
    }

    fun afterUndo(previous: Session, saved: Session) {
        if (next(previous) == null) clear()
        undone.addLast(previous.edits.last())
        source = saved.sourceName
        expected = saved.edits
    }

    fun afterRedo(saved: Session) {
        undone.removeLast()
        if (undone.isEmpty()) clear() else expected = saved.edits
    }
}

/** Apply one discarded operation to a private replay. A failed save must leave the live project alone. */
internal fun redoTransaction(
    session: Session, draftBlock: Int?, edit: EditOperation, load: () -> SessionRead, save: (Session) -> Unit,
): UndoResult {
    return try {
        val ready = load() as? SessionRead.Ready ?: return UndoResult.Failed
        if (ready.session.sourceName != session.sourceName || ready.session.edits != session.edits ||
            ready.session.draft != session.draft) return UndoResult.Failed
        replayEdit(ready.project, ready.session, edit)
        val draft = draftBlock?.let {
            val block = when (edit.word?.tool) {
                WordTool.Break, WordTool.Replace -> edit.block + edit.word.value.count { ch -> ch == '\n' }
                WordTool.Picture, WordTool.InsertTable, WordTool.Join -> edit.block
                else -> it
            }
            Draft(block, ready.project.blockText(block))
        }
        val updated = session.copy(edits = session.edits + edit, draft = draft)
        save(updated)
        UndoResult.Success(updated, ready.project)
    } catch (_: Exception) { UndoResult.Failed }
}
