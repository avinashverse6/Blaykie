package org.blaykie.nativeapp.account

import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.File
import java.util.UUID

/** One encrypted page at a time. A failed refresh never replaces a usable previous download. */
internal class MetadataArchive(private val root: File, private val cipher: SecretCipher) {
    private val file = File(root, "references.enc")
    private val pageLimit = 4 * 1024 * 1024
    fun exists() = file.isFile
    fun clear() = !file.exists() || file.delete()

    fun replace(user: Long, publish: (File, File) -> Unit, produce: ((String) -> Unit) -> Unit) {
        root.mkdirs()
        val next = File.createTempFile("references-", ".part", root)
        val batch = UUID.randomUUID()
        try {
            next.outputStream().use { stream ->
                val output = DataOutputStream(stream)
                var index = 0
                fun write(page: String) {
                    val bytes = cipher.encrypt("$user:$batch:${index++}:$page".toByteArray())
                    check(bytes.size in 1..pageLimit)
                    output.writeInt(bytes.size)
                    output.write(bytes)
                }
                produce { write(it) }
                write("end")
                stream.fd.sync()
            }
            publish(next, file)
        } finally { next.delete() }
    }

    private fun readPage(input: DataInputStream): List<String> {
        val size = input.readInt()
        check(size in 1..pageLimit)
        val encrypted = ByteArray(size)
        input.readFully(encrypted)
        return cipher.decrypt(encrypted).toString(Charsets.UTF_8).split(':', limit = 4)
            .also { check(it.size == 4) }
    }

    /** Only inspect the first authenticated page here. A search verifies the full archive. */
    fun belongsTo(user: Long): Boolean {
        if (!file.isFile) return false
        return try {
            DataInputStream(file.inputStream().buffered()).use { input ->
                val first = readPage(input)
                first[0] == user.toString() && first[2] == "0"
            }
        } catch (_: Exception) { false }
    }

    fun read(user: Long, consume: (String) -> Unit): Long? {
        if (!file.isFile) return null
        val timestamp = file.lastModified()
        DataInputStream(file.inputStream().buffered()).use { input ->
            var batch: String? = null
            var index = 0
            while (true) {
                val parts = readPage(input)
                if (parts[0] != user.toString()) return null
                if (batch == null) batch = parts[1]
                check(parts[1] == batch && parts[2] == index.toString())
                index++
                if (parts[3] == "end") {
                    check(input.read() == -1)
                    return timestamp
                }
                consume(parts[3])
            }
        }
    }
}
