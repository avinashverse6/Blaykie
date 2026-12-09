package org.blaykie.nativeapp

import kotlinx.coroutines.runBlocking
import okhttp3.Call
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import org.blaykie.nativeapp.crossref.CrossrefClient
import org.blaykie.nativeapp.crossref.CrossrefResult
import org.blaykie.nativeapp.zotero.SchemaResult
import org.blaykie.nativeapp.zotero.ZoteroSchemaClient
import org.junit.Assert.*
import org.junit.Test

class RedirectRejectionTest {
    // Exercise the actual production transport while substituting only the server URL.
    private fun productionCalls(client: Any): Call.Factory {
        val field = client.javaClass.getDeclaredField("calls").apply { isAccessible = true }
        return (field.get(client) as OkHttpClient).also {
            assertFalse(it.followRedirects)
            assertFalse(it.followSslRedirects)
        }
    }

    @Test fun crossrefRedirectIsAnHttpErrorWithoutContactingTheDestination() {
        val server = MockWebServer(); val destination = MockWebServer()
        server.start(); destination.start()
        try {
            server.enqueue(MockResponse().setResponseCode(302).setHeader("Location", destination.url("/redirected")))
            destination.enqueue(MockResponse().setResponseCode(200).setBody("""{"message":{}}"""))
            val client = CrossrefClient.forTesting(productionCalls(CrossrefClient()), server.url("/works/").toString())
            val result = client.fetch("10.1000/example") as CrossrefResult.HttpError
            assertEquals(302, result.status)
            assertEquals(1, server.requestCount)
            assertEquals(0, destination.requestCount)
        } finally { server.shutdown(); destination.shutdown() }
    }

    @Test fun schemaRedirectUsesExistingFallbackAndFailureWithoutContactingDestination() {
        val server = MockWebServer(); val destination = MockWebServer()
        server.start(); destination.start()
        try {
            server.dispatcher = object : Dispatcher() {
                override fun dispatch(request: RecordedRequest) =
                    MockResponse().setResponseCode(302).setHeader("Location", destination.url("/redirected"))
            }
            destination.dispatcher = object : Dispatcher() {
                override fun dispatch(request: RecordedRequest) = MockResponse().setResponseCode(200).setBody("[]")
            }
            val client = ZoteroSchemaClient.forTesting(productionCalls(ZoteroSchemaClient()), server.url("/").toString())
            val types = runBlocking { client.itemTypes() } as SchemaResult.Success<*>
            assertTrue(types.basic)
            val schema = runBlocking { client.typeSchema("book") } as SchemaResult.Failed
            assertEquals("fields", schema.stage)
            assertEquals(302, schema.status)
            assertEquals(4, server.requestCount)
            assertEquals(0, destination.requestCount)
        } finally { server.shutdown(); destination.shutdown() }
    }
}
