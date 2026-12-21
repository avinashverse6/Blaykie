package org.blaykie.nativeapp.render

import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.blaykie.nativeapp.document.DocumentPosition
import org.blaykie.nativeapp.document.DocumentView
import org.blaykie.nativeapp.docx.DocxProject

internal data class MobilePage(val source: File, val items: List<MobilePageItem>, val setup: PageSetup,
                               val bibliographyBlocks: Set<Int> = emptySet(),
                               val sections: List<PrintSection> = emptyList(), val evenAndOddHeaders: Boolean = false)

/** Only offsets are saved. The draft and its text stay in the session store. */
internal class SavedEditorSelection {
    var range by mutableStateOf<BodyRange?>(null)
    var zoom by mutableIntStateOf(100)

    companion object {
        val saver = androidx.compose.runtime.saveable.Saver<SavedEditorSelection, IntArray>(
            save = { intArrayOf(it.zoom) + (it.range?.coordinates() ?: intArrayOf()) },
            restore = { data -> SavedEditorSelection().apply {
                zoom = data.firstOrNull()?.coerceIn(75, 200) ?: 100
                range = BodyRange.restore(data.drop(1).toIntArray())
            } },
        )
    }
}

/** The page survives trips into the editor. Only changed paragraphs are parsed on return. */
internal class MobileDocumentState(position: DocumentPosition = DocumentPosition(), initialView: DocumentView = DocumentView.Mobile, initialLightPrintPage: Boolean = false,
                                   val selection: SavedEditorSelection = SavedEditorSelection()) {
    val ribbonInput = RibbonInput()
    var bodyRange: BodyRange?
        get() = selection.range
        set(value) { selection.range = value }
    val scroll = LazyListState()
    var lightPrintPage by mutableStateOf(initialLightPrintPage)
    val printScroll = LazyListState()
    val printPan = ScrollState(0)
    var printZoom by mutableFloatStateOf(1f)
    private var printMeasurements = PrintMeasurements()
    private var measuredFonts = DocumentFonts.families.value
    fun measurementsFor(fonts: Map<String, androidx.compose.ui.text.font.FontFamily>): PrintMeasurements {
        if (measuredFonts != fonts) {
            measuredFonts = fonts
            printMeasurements = PrintMeasurements()
        }
        return printMeasurements
    }
    private var rawPage: MobilePage? = null
    var view by mutableStateOf(initialView)
        private set
    private var printPages: List<PrintPage> = emptyList()
    private var printPixelsPerPoint = 1f

    fun switchView(next: DocumentView) {
        if (next == view) return
        focus = DocumentPosition(position().paragraphIndex)
        view = next
    }

    fun printScale(pixelsPerPoint: Float) { printPixelsPerPoint = pixelsPerPoint }

    suspend fun showPrintPages(pages: List<PrintPage>, topMarginPoints: Float) {
        val target = focus ?: if (printPages.isNotEmpty() && printPages != pages) position() else null
        printPages = pages
        if (target == null || pages.isEmpty() || view != DocumentView.Print) return
        val index = pages.indexOfFirst { sheet -> sheet.rows.any { it.blockIndex >= target.paragraphIndex } }
            .takeIf { it >= 0 } ?: pages.lastIndex
        val row = pages[index].rows.firstOrNull { it.blockIndex >= target.paragraphIndex }
        val offset = if (row == null || row == pages[index].rows.firstOrNull()) 0 else
            row.printOffsetPx(topMarginPoints, printPixelsPerPoint)
        printScroll.scrollToItem(index, offset)
        focus = null
    }
    var page by mutableStateOf<MobilePage?>(null)
        private set
    var revision by mutableIntStateOf(0)
        private set
    var renderedRevision by mutableIntStateOf(-1)
        private set
    private var focus by mutableStateOf<DocumentPosition?>(position)
    private val dirty = linkedSetOf<Int>()
    private var reload = true

    fun changed(block: Int? = null) {
        if (block == null) reload = true else dirty.add(block)
        revision++
    }

    fun editableNear(anchor: Int): Int? = page?.items?.asSequence()
        ?.filterIsInstance<MobilePageItem.Block>()
        ?.filter { it.editable && it.content is RenderParagraph }
        ?.minByOrNull { kotlin.math.abs(it.blockIndex - anchor) }?.blockIndex

    fun focusParagraph(block: Int) {
        bodyRange = null
        focus = DocumentPosition(block)
    }

    fun position(): DocumentPosition {
        focus?.let { return it }
        if (view == DocumentView.Print) {
            val rows = printPages.getOrNull(printScroll.firstVisibleItemIndex)?.rows.orEmpty()
            return DocumentPosition(printRowAtOffset(rows, printScroll.firstVisibleItemScrollOffset,
                (page?.setup?.topTwips ?: 0) / 20f, printPixelsPerPoint)?.blockIndex ?: 0)
        }
        val items = page?.items.orEmpty()
        val index = scroll.firstVisibleItemIndex
        return DocumentPosition(items.getOrNull(index)?.blockIndex ?: items.lastOrNull()?.blockIndex ?: 0,
            if (index < items.size) scroll.firstVisibleItemScrollOffset else 0)
    }

    var hiddenBibliography = false
        private set

    suspend fun update(project: DocxProject, hideBibliography: Boolean) {
        val previous = rawPage
        val startRevision = revision
        val full = if (reload || previous == null) project.renderInput() else null
        val inputs = if (full == null) dirty.associateWith { project.renderInput(it) } else emptyMap()
        if (full == null && inputs.isEmpty() && hideBibliography == hiddenBibliography) return
        val next = withContext(Dispatchers.Default) {
            if (full != null) full.read().let { MobilePage(it.source, it.pageItems(), it.pageSetup, it.bibliographyBlocks, it.sections, it.evenAndOddHeaders) }
            else {
                checkNotNull(previous)
                if (inputs.isEmpty()) return@withContext previous
                val groups = inputs.mapValues { (block, input) ->
                    val parsed = input.read()
                    val old = previous.items.filterIsInstance<MobilePageItem.Block>()
                        .firstOrNull { it.blockIndex == block }?.content as? RenderParagraph
                    parsed.blocks.map { item ->
                        // Structural, heading and list edits request a full render. Inline edits keep their list position.
                        val updated = if (item is RenderParagraph && item.list != null && old?.list != null) item.copy(list = old.list) else item
                        MobilePageItem.Block(block, updated, updated is RenderParagraph && 0 in parsed.editableBlocks)
                    }
                }
                val replaced = mutableSetOf<Int>()
                val items = previous.items.flatMap { item ->
                    val updated = groups[item.blockIndex]
                    if (updated == null) listOf(item)
                    else if (replaced.add(item.blockIndex)) updated else emptyList()
                }
                previous.copy(items = items)
            }
        }
        if (revision != startRevision) return
        hiddenBibliography = hideBibliography
        renderedRevision = startRevision
        rawPage = next
        page = if (!hideBibliography || next.bibliographyBlocks.isEmpty()) next else
            next.copy(items = next.items.filterNot { it.blockIndex in next.bibliographyBlocks })
        reload = false
        dirty.clear()
    }

    suspend fun restoreMobileFocus(page: MobilePage, window: ParagraphWindow? = null) {
        if (view != DocumentView.Mobile) return
        val position = focus ?: return
        if (page.items.isNotEmpty()) {
            val index = page.items.indexOfFirst { it.blockIndex >= position.paragraphIndex }
                .takeIf { it >= 0 } ?: page.items.lastIndex
            val offset = if (page.items[index].blockIndex == position.paragraphIndex) position.scrollOffset else 0
            if (window != null && index in window.firstItem..window.lastItem) {
                if (scroll.layoutInfo.visibleItemsInfo.none { it.index == window.firstItem })
                    scroll.scrollToItem(window.firstItem)
            } else scroll.scrollToItem(index, offset)
        }
        focus = null
    }
}
