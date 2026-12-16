package org.blaykie.nativeapp.render

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.os.Bundle
import android.os.CancellationSignal
import android.os.ParcelFileDescriptor
import android.print.PageRange
import android.print.PrintAttributes
import android.print.PrintDocumentAdapter
import android.print.PrintDocumentInfo
import android.print.PrintManager
import android.print.pdf.PrintedPdfDocument
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.rememberTextMeasurer
import java.io.File
import kotlinx.coroutines.*
import org.blaykie.nativeapp.docx.DocxProject

/** Print the finalized export so Zotero citations and the bibliography match the saved Word copy. */
@Composable
internal fun PdfAction(file: File, error: (String) -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val measurer = rememberTextMeasurer(cacheSize = 0)
    var preparing by remember(file) { mutableStateOf(false) }
    OutlinedButton(enabled = !preparing, modifier = Modifier.fillMaxWidth(), onClick = {
        scope.launch {
            preparing = true
            try {
                val activity = generateSequence(context) { (it as? ContextWrapper)?.baseContext }
                    .filterIsInstance<Activity>().first()
                val model = withContext(Dispatchers.IO) { DocxProject(file).renderInput().read() }
                val book = withContext(Dispatchers.Default) {
                    PdfPages(model, measurer) { ensureActive() }
                }
                val setup = model.pageSetup
                val media = PrintAttributes.MediaSize("docx", "Document",
                    setup.widthTwips * 1000 / 1440, setup.heightTwips * 1000 / 1440)
                val attrs = PrintAttributes.Builder().setMediaSize(media)
                    .setMinMargins(PrintAttributes.Margins.NO_MARGINS)
                    .setColorMode(PrintAttributes.COLOR_MODE_COLOR).build()
                val manager = activity.getSystemService(Context.PRINT_SERVICE) as PrintManager
                val name = file.nameWithoutExtension + ".pdf"
                checkNotNull(manager.print(name, PdfAdapter(context.applicationContext, name, book), attrs))
            } catch (e: CancellationException) { throw e }
            catch (_: OutOfMemoryError) { error("Not enough memory to prepare this PDF.") }
            catch (_: Exception) { error("Could not prepare this document for Android printing. Your Word copy is safe.") }
            finally { preparing = false }
        }
    }) { Text(if (preparing) "Preparing pages…" else "Print / Save as PDF") }
}

private class PdfAdapter(
    private val app: Context, private val name: String, private val book: PdfPages,
) : PrintDocumentAdapter() {
    private var attributes: PrintAttributes? = null
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    override fun onLayout(oldAttributes: PrintAttributes?, newAttributes: PrintAttributes,
                          cancellationSignal: CancellationSignal, callback: LayoutResultCallback, extras: Bundle?) {
        if (cancellationSignal.isCanceled) { callback.onLayoutCancelled(); return }
        attributes = newAttributes
        val info = PrintDocumentInfo.Builder(name).setContentType(PrintDocumentInfo.CONTENT_TYPE_DOCUMENT)
            .setPageCount(book.pages.size).build()
        callback.onLayoutFinished(info, newAttributes != oldAttributes)
    }

    override fun onWrite(pages: Array<out PageRange>, destination: ParcelFileDescriptor,
                         cancellationSignal: CancellationSignal, callback: WriteResultCallback) {
        val attrs = attributes
        if (attrs == null) { destination.close(); callback.onWriteFailed("Missing paper settings."); return }
        scope.launch {
            try {
                withContext(Dispatchers.IO) {
                    ParcelFileDescriptor.AutoCloseOutputStream(destination).use { stream ->
                        val pdf = PrintedPdfDocument(app, attrs)
                        try {
                            for ((index, page) in book.pages.withIndex()) {
                                ensureActive()
                                if (cancellationSignal.isCanceled) return@withContext
                                if (pages.none { index in it.start..it.end }) continue
                                val sheet = pdf.startPage(index)
                                try { book.draw(sheet.canvas, page) } finally { pdf.finishPage(sheet) }
                            }
                            if (!cancellationSignal.isCanceled) pdf.writeTo(stream)
                        } finally { pdf.close() }
                    }
                }
                if (cancellationSignal.isCanceled) callback.onWriteCancelled()
                else callback.onWriteFinished(pages.copyOf())
            } catch (e: CancellationException) { callback.onWriteCancelled(); throw e }
            catch (_: OutOfMemoryError) { callback.onWriteFailed("Not enough memory to print.") }
            catch (_: Exception) {
                if (cancellationSignal.isCanceled) callback.onWriteCancelled()
                else callback.onWriteFailed("Could not write all pages. Check the Word copy.")
            }
        }
    }

    override fun onFinish() { scope.cancel() }
}
