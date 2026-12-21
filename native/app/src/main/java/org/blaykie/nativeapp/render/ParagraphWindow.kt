package org.blaykie.nativeapp.render

import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
import org.blaykie.nativeapp.docx.TextPatch
import org.blaykie.nativeapp.docx.WordEdit
import org.blaykie.nativeapp.docx.WordTool
import org.blaykie.nativeapp.docx.inputPatch

/** A selection's endpoints remain paragraph-relative when the surrounding window changes. */
internal data class BodyRange(val first: Int, val last: Int, val range: TextRange) {
    fun coordinates() = intArrayOf(first, last, range.start, range.end)

    fun endOffset(length: (Int) -> Int): Int =
        range.max - (first until last).sumOf { length(it) + 1 }

    companion object {
        fun restore(data: IntArray): BodyRange? {
            if (data.size != 4 || data[0] < 0 || data[1] - data[0] !in 1..499 ||
                data[2] < 0 || data[3] < 0 || data[2] == data[3]) return null
            return BodyRange(data[0], data[1], TextRange(data[2], data[3]))
        }
    }

    fun target(command: WordEdit) = command.copy(start = range.min, end = range.max, span = last - first)
}

/** Events from an input connection that was detached for the ribbon must not
 * overwrite the selection. The generation also protects a fast close/reopen. */
internal class RibbonInput {
    var generation = 0
        private set
    var pressing = false
    fun detach() { generation++ }
    fun accepts(token: Int, selectionOnly: Boolean) = token == generation && !(pressing && selectionOnly)
}

internal class ParagraphWindow(val firstItem: Int, val firstBlock: Int, val paragraphs: List<RenderParagraph>) {
    val lastItem = firstItem + paragraphs.lastIndex
    private val lines by lazy(LazyThreadSafetyMode.NONE) {
        paragraphs.map { p -> p.runs.joinToString("") { it.text } }
    }
    private val joined by lazy(LazyThreadSafetyMode.NONE) { lines.joinToString("\n") }
    val combined = paragraphs.first().copy(runs = buildList {
        paragraphs.forEachIndexed { i, p ->
            if (i > 0) add(RenderRun("\n", RunFormat()))
            addAll(p.runs)
        }
    })

    fun bind(active: Int, local: TextFieldValue, selection: BodyRange?): WindowValue {
        // A drag updates offsets far more often than it changes text.
        val index = active - firstBlock
        if (local.text == lines[index]) return WindowValue(firstBlock, lines, active, local, selection, joined)
        val rows = lines.toMutableList()
        rows[index] = local.text
        return WindowValue(firstBlock, rows, active, local, selection, rows.joinToString("\n"))
    }
}

internal class WindowValue(private val first: Int, private val rows: List<String>,
                           private val active: Int, local: TextFieldValue, selection: BodyRange?, text: String) {
    private val offsets = IntArray(rows.size).apply {
        for (i in 1 until size) this[i] = this[i - 1] + rows[i - 1].length + 1
    }
    private fun TextRange.shift(by: Int) = TextRange(start + by, end + by)
    private val base = offsets[active - first]
    private val selected = selection?.takeIf { it.first >= first && it.last < first + rows.size }
    val field = TextFieldValue(text,
        selected?.let { it.range.shift(offsets[it.first - first]) } ?: local.selection.shift(base),
        if (selected == null) local.composition?.shift(base) else null)

    fun patches(local: List<TextPatch>) = if (base == 0 || local.isEmpty()) local
        else local.map { it.copy(start = base + it.start, end = base + it.end) }

    fun locate(range: TextRange): BodyRange {
        val start = offsets.indexOfLast { it <= range.min }.coerceAtLeast(0)
        val end = offsets.indexOfLast { it <= range.max }.coerceAtLeast(start)
        return BodyRange(first + start, first + end, range.shift(-offsets[start]))
    }

    /** Keep Android's selection handles and clipboard in one field. Only committed block
     * boundaries are translated into structural DOCX edits. */
    fun dispatch(next: TextFieldValue, select: (BodyRange?) -> Unit, activate: (Int, Int) -> Unit,
                 update: (Int, TextFieldValue) -> Unit, replace: (Int, WordEdit) -> Unit) {
        val patch = if (field.text == next.text) null else
            inputPatch(field.text, next.text, field.selection.min, field.selection.max, next.selection.end)
        val target = locate(if (patch == null) next.selection else TextRange(patch.start, patch.end))
        if (target.first != target.last) {
            if (patch == null) select(target)
            else {
                val text = patch.text.replace("\r\n", "\n").replace('\r', '\n').replace('\t', ' ')
                replace(target.first, target.target(WordEdit(WordTool.Replace, 0, 0, text)))
            }
            return
        }
        val index = target.first - first
        val line = rows[index]
        val text = if (patch == null) line else line.replaceRange(target.range.min, target.range.max, patch.text)
        val offset = offsets[index]
        select(null)
        if (active != target.first) activate(target.first, target.range.min)
        update(target.first, TextFieldValue(text, next.selection.shift(-offset),
            next.composition?.takeIf { it.min >= offset && it.max <= offset + text.length }?.shift(-offset)))
    }
}

/** Keep long files virtualized and do not merge text across incompatible layout or object boundaries. */
internal fun MobilePage.editWindow(block: Int): ParagraphWindow? {
    val anchor = items.indexOfFirst { it.blockIndex == block }
    fun row(i: Int): RenderParagraph? {
        val item = items.getOrNull(i) as? MobilePageItem.Block ?: return null
        if (!item.editable || item.blockIndex != block + i - anchor ||
            items.getOrNull(i - 1)?.blockIndex == item.blockIndex ||
            items.getOrNull(i + 1)?.blockIndex == item.blockIndex) return null
        val p = item.content as? RenderParagraph ?: return null
        if (p.list != null || p.headingLevel != null || p.pageBreakBefore || p.pageBreaks.isNotEmpty() ||
            p.borders != RenderBorders() || p.runs.any { it.citationNumber != null || it.field != null ||
                '\n' in it.text || '\t' in it.text || '\uFFFC' in it.text }) return null
        return p
    }
    val sample = row(anchor) ?: return null
    val layout = sample.copy(runs = emptyList())
    var length = sample.runs.sumOf { it.text.length }
    var start = anchor
    var end = anchor
    fun include(i: Int): Boolean {
        if (end - start >= 499) return false
        val p = row(i) ?: return false
        // The editing field draws alignment and line height per paragraph.
        if (p.copy(runs = emptyList(), alignment = layout.alignment,
                lineSpacing = layout.lineSpacing, lineRule = layout.lineRule) != layout) return false
        val extra = p.runs.sumOf { it.text.length } + 1
        if (length + extra > 65536) return false
        length += extra
        return true
    }
    while (include(start - 1)) start--
    while (include(end + 1)) end++
    if (start == end) return null
    return ParagraphWindow(start, items[start].blockIndex, (start..end).map { row(it)!! })
}
