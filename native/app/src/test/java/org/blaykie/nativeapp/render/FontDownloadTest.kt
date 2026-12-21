package org.blaykie.nativeapp.render

import java.io.File
import java.io.IOException
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class FontDownloadTest {
    @get:Rule val temp = TemporaryFolder()
    private val resources = File("src/main/res").takeIf { it.isDirectory } ?: File("native/app/src/main/res")
    private val fixture = DownloadableFont("Tinos", "tinos/Tinos-Regular.ttf", 508752,
        "924ef269e73da94c1803ff68877f5d998dd16605c5ffad82ee181034f8a1fffe")

    @Test fun catalogIsPinnedAndHasOfflineNotices() {
        val fonts = fontCatalog.values.flatten()
        val credits = File(resources, "raw/download_font_credits.txt").readLines()
        assertEquals(24, fonts.size)
        assertEquals(fonts.size, fonts.distinctBy { it.name }.size)
        for (font in fonts) {
            assertTrue(font.name in credits)
            assertTrue(font.bytes in 1..MAX_FONT_BYTES)
            assertTrue(font.sha256.matches(Regex("[0-9a-f]{64}")))
            assertTrue(font.url.matches(Regex("https://raw[.]githubusercontent[.]com/google/fonts/[a-f0-9]{40}/ofl/[a-z0-9]+/[A-Za-z0-9%,_-]+[.]ttf")))
        }
    }

    private fun client(bytes: ByteArray, code: Int = 200) = OkHttpClient.Builder().addInterceptor { chain ->
        val request = chain.request()
        check(request.url.toString() == fixture.url && request.method == "GET")
        check(request.header("Authorization") == null && request.header("Cookie") == null)
        Response.Builder().request(request).protocol(Protocol.HTTP_1_1)
            .code(code).message("fixture").body(bytes.toResponseBody()).build()
    }.build()

    @Test fun verifiedFileReachesInstallerAndStagingFileIsRemoved() = runBlocking {
        val bytes = File(resources, "font/tinos_regular.ttf").readBytes()
        var installed: FontFace? = null
        fetchFont(fixture, temp.root, client(bytes)) { file, face ->
            check(file.readBytes().contentEquals(bytes))
            installed = face
        }
        assertEquals(fixture.face, installed)
        assertTrue(temp.root.listFiles()!!.isEmpty())
    }

    @Test fun wrongSizeHashFamilyAndRedirectNeverInstall() {
        val bytes = File(resources, "font/tinos_regular.ttf").readBytes()
        val wrong = bytes.clone()
        wrong[100] = (bytes[100].toInt() xor 1).toByte()
        fun attempt(font: DownloadableFont, payload: ByteArray, code: Int = 200) = runBlocking {
            fetchFont(font, temp.root, client(payload, code)) { _, _ -> fail("Unexpected install") }
        }
        assertThrows(FontImportFailure::class.java) { attempt(fixture, bytes.copyOf(100)) }
        assertThrows(FontImportFailure::class.java) { attempt(fixture, wrong) }
        assertThrows(FontImportFailure::class.java) { attempt(fixture.copy(name = "Other"), bytes) }
        assertThrows(IOException::class.java) { attempt(fixture, bytes, 302) }
        assertTrue(temp.root.listFiles()!!.isEmpty())
    }

    @Test fun closingCancelsNetworkCall() = runBlocking {
        val started = CountDownLatch(1)
        val release = CountDownLatch(1)
        val cancelled = CountDownLatch(1)
        val client = OkHttpClient.Builder().addInterceptor { chain ->
            started.countDown()
            release.await(5, TimeUnit.SECONDS)
            if (chain.call().isCanceled()) cancelled.countDown()
            throw IOException("Cancelled")
        }.build()
        val job = launch(start = CoroutineStart.UNDISPATCHED) {
            fetchFont(fixture, temp.root, client) { _, _ -> fail("Unexpected install") }
        }
        try {
            assertTrue(started.await(5, TimeUnit.SECONDS))
            job.cancelAndJoin()
        } finally { release.countDown() }
        assertTrue(cancelled.await(5, TimeUnit.SECONDS))
        assertTrue(temp.root.listFiles()!!.isEmpty())
    }
}
