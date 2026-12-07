package org.blaykie.nativeapp.docx

import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.util.zip.ZipFile

internal class UnsafeDocxException : IOException("This file is too large or unusual to open safely")

internal object DocxSafety {
    const val MAX_INPUT_BYTES = 128L * 1024 * 1024
    const val MAX_ENTRIES = 10_000
    const val MAX_ENTRY_BYTES = 64L * 1024 * 1024
    const val MAX_TOTAL_BYTES = 512L * 1024 * 1024
    const val MAX_DOCUMENT_XML_BYTES = 16L * 1024 * 1024
    const val MAX_COMPRESSION_RATIO = 1000L
    const val RATIO_MIN_BYTES = 1024L * 1024

    internal data class Limits(
        val entries: Int = MAX_ENTRIES,
        val entryBytes: Long = MAX_ENTRY_BYTES,
        val totalBytes: Long = MAX_TOTAL_BYTES,
        val documentBytes: Long = MAX_DOCUMENT_XML_BYTES,
        val ratio: Long = MAX_COMPRESSION_RATIO,
        val ratioMinBytes: Long = RATIO_MIN_BYTES,
    )

    fun copyInput(input: InputStream, output: OutputStream, limit: Long = MAX_INPUT_BYTES) {
        val buffer = ByteArray(8192)
        var total = 0L
        while (true) {
            val count = input.read(buffer)
            if (count < 0) break
            if (count == 0) continue
            if (count > limit - total) throw UnsafeDocxException()
            output.write(buffer, 0, count)
            total += count
        }
    }

    fun readDocument(zip: ZipFile, limits: Limits = Limits()): ByteArray {
        if (zip.size() > limits.entries) throw UnsafeDocxException()
        val buffer = ByteArray(8192)
        val entries = zip.entries()
        var total = 0L
        while (entries.hasMoreElements()) {
            val entry = entries.nextElement()
            val limit = if (entry.name == "word/document.xml") minOf(limits.documentBytes, limits.entryBytes) else limits.entryBytes
            if (entry.size < 0 || entry.compressedSize < 0 || entry.size > limit || entry.size > limits.totalBytes - total) throw UnsafeDocxException()
            fun checkRatio(size: Long) {
                if (size >= limits.ratioMinBytes && (entry.compressedSize == 0L || (size - 1) / limits.ratio >= entry.compressedSize)) throw UnsafeDocxException()
            }
            checkRatio(entry.size)
            var size = 0L
            zip.getInputStream(entry).use { stream ->
                while (true) {
                    val count = stream.read(buffer)
                    if (count < 0) break
                    if (count == 0) continue
                    if (count > limit - size || count > limits.totalBytes - total) throw UnsafeDocxException()
                    size += count
                    total += count
                    checkRatio(size)
                }
            }
            if (size != entry.size) throw UnsafeDocxException()
        }
        val document = zip.getEntry("word/document.xml") ?: throw IllegalArgumentException("Missing document.xml")
        val output = ByteArrayOutputStream()
        zip.getInputStream(document).use { stream -> copyInput(stream, output, minOf(limits.documentBytes, limits.entryBytes)) }
        return output.toByteArray()
    }
}
