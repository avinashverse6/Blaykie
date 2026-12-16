package org.blaykie.nativeapp.render

import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.CanvasDrawScope
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.drawText
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import kotlin.math.min

/** Paper coordinates are points. Use the same shaped lines, fonts and section pagination as Print view. */
internal class PdfPages(private val document: DocumentRenderModel, measurer: TextMeasurer, active: () -> Unit) {
    private val setup = document.pageSetup
    private val width = setup.contentWidthPoints
    private val ink = PrintInk(DarkPaper(Color.White, Color.Black), Color.White, Color.Black, Color.White, Color.Black)
    private val measure = PrintMeasure(measurer, 12f, 1f, PrintMeasurements(), ink)
    val pages: List<PrintPage>

    init {
        val spans = buildPrintSectionSpans(document.sections, document.evenAndOddHeaders) { blocks ->
            height(blocks.withPageFields("1", "1", "1"), width)
        }
        val body = paginatePrintBody(document.pageItems(), setup, 12f, 1f, ink = ink,
            measureLines = { measure.lines(it, width) }, measureBlock = { itemHeight(it, width) },
            checkActive = active, spans = spans)
        pages = assignPrintPageNumbers(body.pages.ifEmpty { listOf(PrintPage(emptyList())) }, spans, document.evenAndOddHeaders)
    }

    private fun blockHeight(block: RenderBlock, w: Float): Float = when (block) {
        is RenderParagraph -> measure.lines(block, w).let { block.printBefore(0) + it.height(0, it.count) + block.printAfter() }
        is RenderImage -> 8f + (block.inlineExtent?.displayHeightDp(w) ?: w * .7f).coerceAtMost(setup.contentHeightPoints - 8f)
        is RenderHorizontalRule -> block.thicknessPoints + 8f
        is RenderTable -> error("Nested tables cannot be printed safely.")
    }

    private fun height(blocks: List<RenderBlock>, w: Float) = blocks.sumOf { blockHeight(it, w).toDouble() }.toFloat()

    private fun itemHeight(item: MobilePageItem, w: Float) = when (item) {
        is MobilePageItem.Block -> blockHeight(item.content, w)
        is MobilePageItem.TableRows -> tableGeometry(item, w).second.last()
    }

    private fun tableGeometry(item: MobilePageItem.TableRows, w: Float): Pair<FloatArray, FloatArray> {
        val widths = item.widths.map { it.coerceAtLeast(1).toFloat() }
        val total = widths.sum()
        val x = FloatArray(widths.size + 1)
        for (i in widths.indices) x[i + 1] = x[i] + w * widths[i] / total
        val heights = FloatArray(item.band.rows) { 20f }
        for (cell in item.band.cells.sortedBy { it.rowSpan }) {
            val cellWidth = x[cell.column + cell.columnSpan] - x[cell.column] - 8f
            require(cellWidth >= 8f)
            val needed = 8f + height(cell.blocks, cellWidth)
            val end = cell.row + cell.rowSpan
            val available = (cell.row until end).sumOf { heights[it].toDouble() }.toFloat()
            if (needed > available) heights[end - 1] += needed - available
        }
        val y = FloatArray(heights.size + 1)
        for (i in heights.indices) y[i + 1] = y[i] + heights[i]
        return x to y
    }

    private fun lines(canvas: Canvas, text: PrintLines, first: Int, count: Int, w: Float) {
        val layout = checkNotNull(text.layout)
        canvas.save()
        try {
            canvas.clipRect(0f, 0f, w, text.height(first, first + count))
            canvas.translate(0f, -text.top(first))
            canvas.scale(1f / PRINT_LAYOUT_DENSITY, 1f / PRINT_LAYOUT_DENSITY)
            CanvasDrawScope().draw(Density(PRINT_LAYOUT_DENSITY), LayoutDirection.Ltr,
                androidx.compose.ui.graphics.Canvas(canvas), Size(layout.size.width.toFloat(), layout.size.height.toFloat())) {
                drawText(layout)
            }
        } finally { canvas.restore() }
    }

    private fun blocks(canvas: Canvas, content: List<RenderBlock>, x: Float, start: Float, w: Float) {
        var y = start
        for (block in content) {
            val h = blockHeight(block, w)
            canvas.save()
            try {
                canvas.translate(x, y)
                when (block) {
                    is RenderParagraph -> {
                        val text = measure.lines(block, w)
                        canvas.translate(borderInset(block.borders.left), block.printBefore(0))
                        lines(canvas, text, 0, text.count, w)
                    }
                    is RenderHorizontalRule -> canvas.drawRect(0f, 4f, w, h - 4f, Paint().apply {
                        color = (block.rgb ?: 0) or 0xff000000.toInt()
                    })
                    is RenderImage -> {
                        val bitmap = requireNotNull(block.entries().firstNotNullOfOrNull { decodeImage(document.source, it, 1400) })
                        try {
                            val scale = min(w / bitmap.width, (h - 8f) / bitmap.height)
                            val bounds = RectF(0f, 4f, bitmap.width * scale, 4f + bitmap.height * scale)
                            canvas.drawBitmap(bitmap, null, bounds, Paint(Paint.FILTER_BITMAP_FLAG))
                        } finally { bitmap.recycle() }
                    }
                    is RenderTable -> error("Nested table")
                }
            } finally { canvas.restore() }
            y += h
        }
    }

    fun draw(canvas: Canvas, page: PrintPage) {
        val paperWidth = setup.widthTwips / 20f
        val paperHeight = setup.heightTwips / 20f
        val bounds = canvas.clipBounds
        val scale = min(bounds.width() / paperWidth, bounds.height() / paperHeight)
        canvas.save()
        try {
            canvas.translate(bounds.exactCenterX() - paperWidth * scale / 2, bounds.exactCenterY() - paperHeight * scale / 2)
            canvas.scale(scale, scale)
            canvas.translate(setup.leftTwips / 20f, 0f)
            val head = page.headerBlocks.withPageFields(page.pageLabel, page.totalLabel, page.sectionTotalLabel)
            val foot = page.footerBlocks.withPageFields(page.pageLabel, page.totalLabel, page.sectionTotalLabel)
            blocks(canvas, head, 0f, page.headerDistancePoints, width)
            blocks(canvas, foot, 0f, paperHeight - page.footerDistancePoints - height(foot, width), width)
            val top = page.bodyTopPoints ?: (setup.topTwips / 20f)
            val bottom = paperHeight - (page.bodyBottomPoints ?: setup.bottomTwips / 20f)
            for (row in page.rows) {
                val item = row.item ?: continue
                val y = top + row.top
                canvas.save()
                try {
                    canvas.translate(0f, y)
                    if (row.lines != null) {
                        val p = (item as MobilePageItem.Block).content as RenderParagraph
                        val after = if (row.firstLine + row.lineCount == row.lines.count) p.printAfter() else 0f
                        val before = row.paragraphHeight - after - row.lines.height(row.firstLine, row.firstLine + row.lineCount)
                        canvas.translate(borderInset(p.borders.left), before)
                        lines(canvas, row.lines, row.firstLine, row.lineCount, width)
                    } else if (item is MobilePageItem.TableRows) {
                        val (xs, ys) = tableGeometry(item, width)
                        require(y + ys.last() <= bottom + .1f) { "Table row too tall" }
                        val border = Paint().apply { color = 0xff808080.toInt(); style = Paint.Style.STROKE; strokeWidth = .5f }
                        for (cell in item.band.cells) {
                            val x0 = xs[cell.column]
                            val x1 = xs[cell.column + cell.columnSpan]
                            canvas.drawRect(x0, ys[cell.row], x1, ys[cell.row + cell.rowSpan], border)
                            blocks(canvas, cell.blocks, x0 + 4, ys[cell.row] + 4, x1 - x0 - 8)
                        }
                    } else if (item is MobilePageItem.Block) {
                        blocks(canvas, listOf(item.content), 0f, 0f, width)
                    }
                } finally { canvas.restore() }
            }
        } finally { canvas.restore() }
    }
}
