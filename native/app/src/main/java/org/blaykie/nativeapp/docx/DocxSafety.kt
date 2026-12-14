package org.blaykie.nativeapp.docx

import java.util.zip.CRC32
import java.io.IOException
import java.io.File
import java.io.RandomAccessFile
import java.io.InputStream
import java.io.OutputStream
import java.util.zip.ZipFile
import java.util.zip.ZipException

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

    // Inspect the central directory without letting ZipFile allocate for an unbounded entry count.
    fun checkArchive(file: File) {
        if (file.length() > MAX_INPUT_BYTES) throw UnsafeDocxException()
        RandomAccessFile(file, "r").use { input ->
            val length = input.length()
            val tail = ByteArray(minOf(length, 65_557L).toInt())
            input.seek(length - tail.size); input.readFully(tail)
            fun u16(bytes: ByteArray, offset: Int): Int =
                (bytes[offset].toInt() and 255) or ((bytes[offset + 1].toInt() and 255) shl 8)
            fun u32(bytes: ByteArray, offset: Int): Long =
                u16(bytes, offset).toLong() or (u16(bytes, offset + 2).toLong() shl 16)
            val end = (tail.size - 22 downTo 0).firstOrNull { i ->
                u32(tail, i) == 0x06054b50L && i + 22 + u16(tail, i + 20) == tail.size
            } ?: throw ZipException("Invalid ZIP directory")
            val declared = u16(tail, end + 10)
            if (declared > MAX_ENTRIES || u16(tail, end + 8) > MAX_ENTRIES) throw UnsafeDocxException()
            if (u16(tail, end + 4) != 0 || u16(tail, end + 6) != 0 || u16(tail, end + 8) != declared) throw ZipException("Invalid ZIP directory")
            val directorySize = u32(tail, end + 12)
            val directoryOffset = u32(tail, end + 16)
            val directoryEnd = directoryOffset + directorySize
            if (directoryEnd > length - tail.size + end) throw ZipException("Invalid ZIP directory")
            input.seek(directoryOffset)
            val header = ByteArray(46)
            var count = 0
            while (input.filePointer < directoryEnd) {
                if (++count > MAX_ENTRIES) throw UnsafeDocxException()
                if (directoryEnd - input.filePointer < header.size) throw ZipException("Invalid ZIP directory")
                input.readFully(header)
                if (u32(header, 0) != 0x02014b50L) throw ZipException("Invalid ZIP directory")
                val next = input.filePointer + u16(header, 28) + u16(header, 30) + u16(header, 32)
                if (next > directoryEnd) throw ZipException("Invalid ZIP directory")
                input.seek(next)
            }
            if (count != declared) throw ZipException("Invalid ZIP directory")
        }
    }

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
        val names = HashSet<String>()
        val crc = CRC32()
        var document: ByteArray? = null
        while (entries.hasMoreElements()) {
            val entry = entries.nextElement()
            if (!names.add(entry.name)) throw UnsafeDocxException()
            val limit = if (entry.name == "word/document.xml") minOf(limits.documentBytes, limits.entryBytes) else limits.entryBytes
            if (entry.size < 0 || entry.compressedSize < 0 || entry.size > limit || entry.size > limits.totalBytes - total) throw UnsafeDocxException()
            fun checkRatio(size: Long) {
                if (size >= limits.ratioMinBytes && (entry.compressedSize == 0L || (size - 1) / limits.ratio >= entry.compressedSize)) throw UnsafeDocxException()
            }
            checkRatio(entry.size)
            // Keep only the bounded document part while validating all entries once.
            val part = if (entry.name == "word/document.xml") ByteArray(entry.size.toInt()) else null
            crc.reset()
            var size = 0L
            zip.getInputStream(entry).use { stream ->
                while (true) {
                    val count = stream.read(buffer)
                    if (count < 0) break
                    if (count == 0) continue
                    if (count > entry.size - size || count > limits.totalBytes - total) throw UnsafeDocxException()
                    crc.update(buffer, 0, count)
                    part?.let { buffer.copyInto(it, size.toInt(), 0, count) }
                    size += count
                    total += count
                    checkRatio(size)
                }
            }
            if (size != entry.size || crc.value != entry.crc) throw UnsafeDocxException()
            if (part != null) document = part
        }
        return document ?: throw IllegalArgumentException("Missing document.xml")
    }
}
