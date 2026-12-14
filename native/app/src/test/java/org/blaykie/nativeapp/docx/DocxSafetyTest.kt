package org.blaykie.nativeapp.docx

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.Random
import java.util.zip.CRC32
import java.util.zip.ZipEntry
import java.util.zip.ZipFile
import java.util.zip.ZipOutputStream
import org.blaykie.nativeapp.document.DocumentRepository
import org.blaykie.nativeapp.document.importDocument
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class DocxSafetyTest {
    @get:Rule val temp = TemporaryFolder()
    private val document = """<w:document xmlns:w="http://schemas.openxmlformats.org/wordprocessingml/2006/main"><w:body><w:p><w:r><w:t>Hello</w:t></w:r></w:p></w:body></w:document>""".toByteArray()

    private fun archive(imageBytes: Long, compressed: Boolean): File {
        val file = temp.newFile()
        val block = ByteArray(8192)
        if (!compressed) Random(19).nextBytes(block)
        ZipOutputStream(file.outputStream().buffered()).use { zip ->
            zip.putNextEntry(ZipEntry("word/document.xml")); zip.write(document); zip.closeEntry()
            val image = ZipEntry("word/media/image.bin")
            if (!compressed) {
                val crc = CRC32()
                var left = imageBytes
                while (left > 0) { val count = minOf(left, block.size.toLong()).toInt(); crc.update(block, 0, count); left -= count }
                image.method = ZipEntry.STORED
                image.size = imageBytes
                image.compressedSize = imageBytes
                image.crc = crc.value
            }
            zip.putNextEntry(image)
            var left = imageBytes
            while (left > 0) { val count = minOf(left, block.size.toLong()).toInt(); zip.write(block, 0, count); left -= count }
            zip.closeEntry()
        }
        return file
    }

    private fun rejects(block: () -> Unit) {
        try { block(); fail("Expected a safety limit to reject the file") }
        catch (e: UnsafeDocxException) { assertEquals("This file is too large or unusual to open safely", e.message) }
    }

    @Test fun normalFiftyMebibyteDocumentStillImportsAndOpens() {
        val source = archive(50L * 1024 * 1024, compressed = false)
        val repository = DocumentRepository(temp.newFolder())
        val opened = source.inputStream().use { repository.importDocument("content://test/document", "Thesis.docx", it) }
        assertEquals("Hello", opened.ready.project.blockText(0))
        assertEquals(source.length(), repository.load(opened.id)!!.workingDocx.length())
    }

    @Test fun highlyCompressedBombIsRejectedAndImportIsCleanedUp() {
        val source = archive(4L * 1024 * 1024, compressed = true)
        val repository = DocumentRepository(temp.newFolder())
        rejects { source.inputStream().use { repository.importDocument("content://test/bomb", "Bomb.docx", it) } }
        assertTrue(repository.list().isEmpty())
        rejects { DocxProject(source) }
    }

    @Test fun excessiveCentralDirectoryIsRejectedEvenWithForgedCount() {
        val source = temp.newFile()
        ZipOutputStream(source.outputStream().buffered()).use { zip ->
            repeat(DocxSafety.MAX_ENTRIES + 1) { index ->
                zip.putNextEntry(ZipEntry("part$index")); zip.closeEntry()
            }
        }
        rejects { DocxSafety.checkArchive(source) }
        java.io.RandomAccessFile(source, "rw").use { file ->
            val end = file.length() - 22
            file.seek(end + 8); file.write(1); file.write(0); file.write(1); file.write(0)
        }
        rejects { DocxSafety.checkArchive(source) }
    }

    @Test fun corruptedStoredMediaCannotBeSilentlyRepacked() {
        val source = archive(256, compressed = false)
        // The stored entry ends immediately before the central directory.
        java.io.RandomAccessFile(source, "rw").use { file ->
            file.seek(file.length() - 6)
            val directory = Integer.reverseBytes(file.readInt()).toLong()
            file.seek(directory - 1)
            val last = file.read()
            file.seek(directory - 1)
            file.write(last xor 1)
        }
        assertThrows(java.io.IOException::class.java) {
            ZipFile(source).use { DocxSafety.readDocument(it) }
        }
    }

    @Test fun inputCopyStopsAtTheLimit() {
        val output = ByteArrayOutputStream()
        rejects { DocxSafety.copyInput(ByteArrayInputStream(ByteArray(33)), output, 32) }
        assertTrue(output.size() <= 32)
        val exact = ByteArrayOutputStream()
        DocxSafety.copyInput(ByteArrayInputStream(ByteArray(32)), exact, 32)
        assertEquals(32, exact.size())
    }

    @Test fun rejectsEntryCountIndividualTotalAndDocumentLimits() {
        val source = archive(256, compressed = false)
        ZipFile(source).use { zip ->
            rejects { DocxSafety.readDocument(zip, DocxSafety.Limits(entries = 1)) }
            rejects { DocxSafety.readDocument(zip, DocxSafety.Limits(entryBytes = 255)) }
            rejects { DocxSafety.readDocument(zip, DocxSafety.Limits(totalBytes = document.size.toLong() + 255)) }
            rejects { DocxSafety.readDocument(zip, DocxSafety.Limits(documentBytes = document.size.toLong() - 1)) }
            assertArrayEquals(document, DocxSafety.readDocument(zip, DocxSafety.Limits(totalBytes = document.size.toLong() + 256)))
        }
    }
}
