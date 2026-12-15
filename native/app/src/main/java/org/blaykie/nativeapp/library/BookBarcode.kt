package org.blaykie.nativeapp.library

import android.graphics.BitmapFactory
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Column
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.FileProvider
import com.google.zxing.*
import com.google.zxing.common.HybridBinarizer
import com.google.zxing.oned.EAN13Reader
import kotlinx.coroutines.*
import java.io.File

internal fun decodeBookPixels(pixels: IntArray, width: Int, height: Int): String? {
    val source = RGBLuminanceSource(width, height, pixels)
    val rotated = lazy {
        val copy = IntArray(pixels.size) { pixels[(it % height) * width + it / height] }
        RGBLuminanceSource(height, width, copy)
    }
    for (axis in 0..1) {
        val view = if (axis == 0) source else rotated.value
        try {
            val value = EAN13Reader().decode(BinaryBitmap(HybridBinarizer(view)), mapOf(DecodeHintType.TRY_HARDER to true)).text
            if (validIsbn(value)) return value
        } catch (_: ReaderException) { /* Try the other axis. */ }
    }
    return null
}

private fun scanBook(file: File): String? {
    val opts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeFile(file.path, opts)
    if (opts.outWidth !in 1..32000 || opts.outHeight !in 1..32000) return null
    opts.inJustDecodeBounds = false
    opts.inSampleSize = 1
    while (maxOf(opts.outHeight, opts.outWidth) / opts.inSampleSize > 1600) opts.inSampleSize *= 2
    val bitmap = BitmapFactory.decodeFile(file.path, opts) ?: return null
    return try {
        val w = bitmap.width
        val h = bitmap.height
        val pixels = IntArray(w * h)
        bitmap.getPixels(pixels, 0, w, 0, 0, w, h)
        decodeBookPixels(pixels, w, h)
    } finally { bitmap.recycle() }
}

@Composable
internal fun BookBarcodeButton(onIsbn: (String) -> Unit) {
    val context = LocalContext.current
    val dir = File(context.cacheDir, "book-scan")
    val scope = rememberCoroutineScope()
    var fileName by rememberSaveable { mutableStateOf("") }
    var error by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    val camera = rememberLauncherForActivityResult(ActivityResultContracts.TakePicture()) { ok ->
        val file = File(dir, fileName)
        fileName = ""
        busy = true
        scope.launch {
            try {
                val isbn = withContext(Dispatchers.IO) {
                    try { if (ok) scanBook(file) else null } finally { file.delete() }
                }
                error = ok && isbn == null
                if (isbn != null) onIsbn(isbn)
            } catch (e: CancellationException) { throw e }
            catch (_: Exception) { error = true }
            finally { busy = false }
        }
    }
    Column {
        TextButton(enabled = !busy && fileName.isEmpty(), onClick = {
            busy = true
            error = false
            scope.launch {
                try {
                    val file = withContext(Dispatchers.IO) {
                        dir.mkdirs()
                        dir.listFiles()?.filter { it.lastModified() < System.currentTimeMillis() - 86400000L }?.forEach { it.delete() }
                        File.createTempFile("scan", ".jpg", dir)
                    }
                    fileName = file.name
                    camera.launch(FileProvider.getUriForFile(context, context.packageName + ".exports", file))
                } catch (e: CancellationException) { throw e }
                catch (_: Exception) {
                    if (fileName.isNotBlank()) withContext(Dispatchers.IO) { File(dir, fileName).delete() }
                    fileName = ""
                    error = true
                } finally { busy = false }
            }
        }) { Text(if (busy) "Scanning…" else "Scan book barcode") }
        if (error) Text("Couldn't scan. Try a clear photo of the ISBN barcode or type the number.",
            color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
    }
}
