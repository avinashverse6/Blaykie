package org.blaykie.nativeapp

import androidx.compose.ui.text.TextRange
import org.blaykie.nativeapp.docx.DocxProject
import org.blaykie.nativeapp.docx.NotEditable
import org.blaykie.nativeapp.docx.WordEdit
import org.blaykie.nativeapp.docx.WordTool
import org.blaykie.nativeapp.docx.pageTool
import org.blaykie.nativeapp.session.Draft
import org.blaykie.nativeapp.session.EditOperation
import org.blaykie.nativeapp.session.Session

internal data class WordSelection(val block: Int, val range: TextRange, val reload: Boolean)

/** Apply to the same project as citations. Publish the draft and its journal entry together. */
internal fun changeWordDocument(
    project: DocxProject, current: Session, block: Int, change: WordEdit?,
    selection: TextRange, persist: (Session) -> Boolean,
): WordSelection {
    val join = change?.tool == WordTool.Join
    val index = if (join) block - 1 else block
    if (index < 0) throw NotEditable("There is no previous paragraph.")
    val joinAt = if (join) project.blockText(index).length else 0
    val breaks = if (change?.tool == WordTool.Break) change.value.count { it == '\n' } else 0
    val changed = change != null && project.applyWordEdit(index, change)
    val target = index + breaks
    val next = Draft(target, project.blockText(target))
    val actions = if (changed) current.edits + EditOperation(index, type = "word", word = change) else current.edits
    if (!persist(current.copy(edits = actions, draft = next))) {
        if (changed) project.undo()
        throw NotEditable("Could not record the change.")
    }
    val range = when (change?.tool) {
        WordTool.Break -> TextRange(change.value.substringAfterLast('\n').length)
        WordTool.Join -> TextRange(joinAt)
        WordTool.Replace -> TextRange(change.start + change.value.length)
        else -> selection
    }
    return WordSelection(target, range, breaks > 0 || join || change?.tool?.pageTool == true ||
        change?.tool == WordTool.Picture || change?.tool == WordTool.InsertTable || change?.tool == WordTool.EditTable ||
        change?.tool == WordTool.ListStyle || change?.tool == WordTool.Heading)
}

/** Preserve repeated text on either side of the selected range when pasting lines. */
internal fun paragraphBreak(old: String, selection: TextRange, fresh: String): WordEdit? {
    val start = selection.min
    val end = selection.max
    val insertedEnd = fresh.length - (old.length - end)
    if (insertedEnd <= start || !fresh.regionMatches(0, old, 0, start) ||
        !fresh.regionMatches(insertedEnd, old, end, old.length - end)) return null
    val inserted = fresh.substring(start, insertedEnd)
    if ('\n' !in inserted && '\r' !in inserted) return null
    return WordEdit(WordTool.Break, start, end, inserted.replace("\r\n", "\n").replace('\r', '\n').replace('\t', ' '))
}
