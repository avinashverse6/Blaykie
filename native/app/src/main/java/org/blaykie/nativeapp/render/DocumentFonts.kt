package org.blaykie.nativeapp.render

import android.content.Context
import android.net.Uri
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.io.File
import java.util.UUID

internal class FontImportFailure(message: String) : Exception(message)

/** Process-wide, document-only faces. Disk operations and font construction run on IO. */
internal object DocumentFonts {
    private val catalog = MutableStateFlow<Map<String, FontFamily>>(emptyMap())
    val families = catalog.asStateFlow()
    private val files = linkedMapOf<FontFace, File>()
    private var loaded = false
    private fun directory(context: Context) = File(context.noBackupFilesDir, "document-fonts")

    private fun family(entries: Map<FontFace, File>, name: String) = FontFamily(
        entries.filterKeys { it.family == name }.map { (face, file) ->
            Font(file, FontWeight(face.weight), if (face.italic) FontStyle.Italic else FontStyle.Normal)
        }
    )

    @Synchronized fun load(context: Context) {
        if (loaded) return
        val dir = directory(context)
        dir.listFiles()?.forEach { file ->
            if (file.extension == "part") file.delete()
            if (file.extension == "font") {
                try {
                    val face = readFontFace(file)
                    val updated = family(files + (face to file), face.family)
                    files[face] = file
                    catalog.value = catalog.value + (face.family to updated)
                } catch (_: Exception) { /* A damaged face must not prevent opening documents. */ }
            }
        }
        loaded = true
    }

    @Synchronized fun install(context: Context, uri: Uri): String {
        require(uri.scheme == "content")
        load(context)
        val dir = directory(context)
        check(dir.isDirectory || dir.mkdirs())
        val temp = File.createTempFile("import-", ".part", dir)
        try {
            requireNotNull(context.contentResolver.openInputStream(uri)).use { copyFont(it, temp) }
            return commit(temp, readFontFace(temp))
        } finally { temp.delete() }
    }

    suspend fun download(context: Context, font: DownloadableFont) {
        require(fontCatalog.values.any { font in it })
        load(context)
        val dir = directory(context)
        check(dir.isDirectory || dir.mkdirs())
        checkSpace(font.face, font.bytes.toLong())
        fetchFont(font, dir) { temp, face -> commit(temp, face) }
    }

    @Synchronized private fun checkSpace(face: FontFace, bytes: Long) {
        if (face in files) throw FontImportFailure("This face of " + face.family + " is already installed.")
        if (files.size >= 48 || files.values.sumOf { it.length() } + bytes > 64L * 1024 * 1024)
            throw FontImportFailure("Font storage is full. Remove an unused family and try again.")
    }

    // Recheck under the lock because other imports can finish during a download.
    @Synchronized private fun commit(temp: File, face: FontFace): String {
        checkSpace(face, temp.length())
        val file = File(temp.parentFile, UUID.randomUUID().toString() + ".font")
        check(temp.renameTo(file))
        try {
            val updated = family(files + (face to file), face.family)
            files[face] = file
            catalog.value = catalog.value + (face.family to updated)
            return face.family
        } catch (e: Exception) {
            file.delete()
            throw e
        }
    }

    @Synchronized fun remove(name: String) {
        for ((face, file) in files.filterKeys { it.family == name }) {
            check(file.delete() || !file.exists())
            files.remove(face)
        }
        catalog.value = catalog.value - name
    }

    fun find(name: String): FontFamily? {
        val installed = catalog.value
        return installed[name] ?: installed.entries.firstOrNull { (family, _) ->
            family.equals(name, ignoreCase = true) || (isTimesNewRomanFamily(name) && isTimesNewRomanFamily(family))
        }?.value
    }
}
