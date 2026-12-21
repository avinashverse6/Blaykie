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

/** Capture the Enter policy in the new operation. Existing journals keep their original splits. */
internal fun enterAction(xml: String, length: Int, change: WordEdit): WordEdit {
    if (change.tool != WordTool.Break || change.value != "\n" || change.start != length || change.end != length) return change
    if (length == 0 && "<w:numPr>" in xml && "<w:numId w:val=\"0\"/>" !in xml)
        return WordEdit(WordTool.ListStyle, 0, 0, "none")
    if ("<w:pStyle w:val=\"Heading" in xml) return change.copy(plainNext = true)
    return change
}

/** Apply to the same project as citations. Publish the draft and its journal entry together. */
internal fun changeWordDocument(
    project: DocxProject, current: Session, block: Int, change: WordEdit?,
    selection: TextRange, persist: (Session) -> Boolean,
): WordSelection {
    val action = if (change?.tool == WordTool.Break)
        enterAction(project.paragraphMarkup(block), project.blockText(block).length, change)
        else change
    val join = action?.tool == WordTool.Join
    val index = if (join) block - 1 else block
    if (index < 0) throw NotEditable("There is no previous paragraph.")
    val joinAt = if (join) project.blockText(index).length else 0
    val breaks = if (action != null && (action.tool == WordTool.Break || action.tool == WordTool.Replace)) action.value.count { it == '\n' } else 0
    val changed = action != null && project.applyWordEdit(index, action)
    val target = index + breaks
    val next = Draft(target, project.blockText(target))
    val actions = if (changed) current.edits + EditOperation(index, type = "word", word = action) else current.edits
    if (!persist(current.copy(edits = actions, draft = next))) {
        if (changed) project.undo()
        throw NotEditable("Could not record the change.")
    }
    val range = when (action?.tool) {
        WordTool.Break -> TextRange(action.value.substringAfterLast('\n').length)
        WordTool.Join -> TextRange(joinAt)
        WordTool.Replace -> TextRange(if (breaks == 0) action.start + action.value.length else action.value.substringAfterLast('\n').length)
        else -> selection
    }
    return WordSelection(target, range, (action?.span ?: 0) > 0 || breaks > 0 || join || change?.tool?.pageTool == true ||
        change?.tool == WordTool.Picture || change?.tool == WordTool.InsertTable || change?.tool == WordTool.EditTable ||
        action?.tool == WordTool.ListStyle || change?.tool == WordTool.Heading)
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

internal fun restoredCaret(previous: Session, restored: Session, draft: Draft, redo: Boolean, prior: Int): Int {
    val edit = (if (redo) restored else previous).edits.lastOrNull()
    val patch = if (redo) edit?.patches?.lastOrNull() else edit?.patches?.firstOrNull()
    val at = when {
        edit == null || edit.block != draft.block -> prior
        patch != null -> if (redo) patch.start + patch.text.length else patch.end
        edit.word != null -> edit.word.start
        edit.type == "citation" -> edit.position
        else -> prior
    }.coerceIn(0, draft.text.length)
    return if (at > 0 && draft.text.getOrNull(at)?.isLowSurrogate() == true) at - 1 else at
}
