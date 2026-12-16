package org.blaykie.nativeapp.render

import java.io.File
import java.io.IOException
import java.security.DigestInputStream
import java.security.MessageDigest
import java.util.concurrent.TimeUnit
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlinx.coroutines.suspendCancellableCoroutine
import okhttp3.Call
import okhttp3.Callback
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response

private val fontClient by lazy {
    OkHttpClient.Builder()
        .followRedirects(false)
        .followSslRedirects(false)
        .retryOnConnectionFailure(false)
        .callTimeout(45, TimeUnit.SECONDS)
        .build()
}

// Only the selected public file is requested. No authenticated client, cookies or document data.
internal suspend fun fetchFont(
    font: DownloadableFont,
    directory: File,
    client: Call.Factory = fontClient,
    install: (File, FontFace) -> Unit,
) = suspendCancellableCoroutine<Unit> { continuation ->
    val call = client.newCall(Request.Builder().url(font.url).build())
    continuation.invokeOnCancellation { call.cancel() }
    call.enqueue(object : Callback {
        override fun onFailure(call: Call, e: IOException) {
            continuation.resumeWithException(e)
        }

        override fun onResponse(call: Call, response: Response) {
            try {
                response.use {
                    if (it.code != 200) throw IOException("Font unavailable")
                    val body = it.body ?: throw IOException("Missing font")
                    if (body.contentLength() !in listOf(-1L, font.bytes.toLong())) invalidFont()
                    val temp = File.createTempFile("download-", ".part", directory)
                    try {
                        val digest = MessageDigest.getInstance("SHA-256")
                        DigestInputStream(body.byteStream(), digest).use { stream ->
                            try {
                                copyFont(stream, temp, font.bytes)
                            } catch (_: IllegalArgumentException) { invalidFont() }
                        }
                        val hash = digest.digest().joinToString("") { byte -> "%02x".format(byte) }
                        if (temp.length() != font.bytes.toLong() || hash != font.sha256) invalidFont()
                        val face = readFontFace(temp)
                        if (face != font.face) invalidFont()
                        if (continuation.isActive) install(temp, face)
                    } finally { temp.delete() }
                }
            } catch (e: Exception) {
                continuation.resumeWithException(e)
                return
            }
            continuation.resume(Unit)
        }
    })
}

private fun invalidFont(): Nothing =
    throw FontImportFailure("Font verification failed. Nothing was installed.")
