package org.blaykie.nativeapp.library

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import okhttp3.OkHttpClient
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.RecordedRequest
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.blaykie.nativeapp.account.AccountSecret
import org.blaykie.nativeapp.account.AccountStore
import org.blaykie.nativeapp.account.SecretCipher
import org.blaykie.nativeapp.crossref.ItemDraft
import org.blaykie.nativeapp.crossref.CrossrefClient
import org.blaykie.nativeapp.zotero.KeyPermissions
import org.blaykie.nativeapp.zotero.VerifiedKey
import org.blaykie.nativeapp.zotero.ZoteroClient
import org.blaykie.nativeapp.zotero.ZoteroGroupsCache
import org.blaykie.nativeapp.zotero.ZoteroSchemaClient
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.util.concurrent.TimeUnit

class LibraryAddTest {
    @get:Rule val temp = TemporaryFolder()
    private lateinit var server: MockWebServer
    private lateinit var controller: LibraryController

    private class TestCipher : SecretCipher {
        override fun encrypt(plaintext: ByteArray): ByteArray = plaintext.map { (it.toInt() xor 0x5A).toByte() }.toByteArray()
        override fun decrypt(ciphertext: ByteArray): ByteArray = encrypt(ciphertext)
        override fun removeKey() = Unit
    }

    private val created = """{"successful":{"0":{"key":"NEWKEY12","data":{"key":"NEWKEY12"}}},"failed":{},"unchanged":{}}"""
    private val draft = ItemDraft("journalArticle",
        linkedMapOf("title" to "Paper", "DOI" to "10.1000/xyz123"),
        mutableListOf())

    @Before fun setup() {
        ZoteroGroupsCache.clear()
        val store = AccountStore(temp.root, TestCipher())
        assertTrue(store.save(AccountSecret("test-key",
            VerifiedKey(42, KeyPermissions(true, false, false, false, false)), username = "ada")))
        server = MockWebServer(); server.start()
        val transport = OkHttpClient.Builder().connectTimeout(2, TimeUnit.SECONDS).readTimeout(2, TimeUnit.SECONDS)
            .addInterceptor { chain ->
                val request = chain.request()
                val target = server.url(request.url.encodedPath + (request.url.encodedQuery?.let { "?$it" } ?: ""))
                chain.proceed(request.newBuilder().url(target).build())
            }.build()
        controller = LibraryController(store, { ZoteroClient.forTesting(transport) }, CoroutineScope(Dispatchers.Unconfined))
    }
    @After fun teardown() { controller.close(); ZoteroGroupsCache.clear(); server.shutdown() }

    private fun await(description: String, condition: () -> Boolean) {
        val deadline = System.currentTimeMillis() + 5000
        while (!condition()) {
            if (System.currentTimeMillis() > deadline) fail("Timed out: $description")
            Thread.sleep(20)
        }
    }
    private fun ok(body: String) = MockResponse().setResponseCode(200).setBody(body)

    @Test fun doiJournalSwitchedToBookPostsOnlyFieldsInBookSchema() {
        val posts = java.util.Collections.synchronizedList(mutableListOf<String>())
        val failSchema = java.util.concurrent.atomic.AtomicBoolean(false)
        val schemaRequests = java.util.concurrent.atomic.AtomicInteger(0)
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                val path = request.path.orEmpty().substringBefore('?')
                if (path in setOf("/itemTypeFields", "/itemTypeCreatorTypes", "/items/new")) {
                    schemaRequests.incrementAndGet()
                    if (failSchema.get()) return MockResponse().setResponseCode(503)
                }
                return when {
                    path.startsWith("/works/") -> ok("""{"message":{"type":"journal-article","title":["Paper"],"container-title":["Journal"],"short-container-title":["J Test"],"volume":"12","issue":"3","page":"10-25","ISSN":["1234-5678"],"DOI":"10.1000/example","URL":"https://example.org/paper","publisher":"Press","issued":{"date-parts":[[2021]]},"author":[{"given":"Ada","family":"Lovelace"}]}}""")
                    path == "/itemTypeFields" -> ok("""[{"field":"title"},{"field":"date"},{"field":"DOI"},{"field":"url"},{"field":"volume"},{"field":"publisher"},{"field":"ISSN"}]""")
                    path == "/itemTypeCreatorTypes" -> ok("""[{"creatorType":"author"},{"creatorType":"editor"}]""")
                    path == "/items/new" -> ok("""{"itemType":"book","title":"","date":"","DOI":"","url":"","volume":"","publisher":"","ISSN":"","creators":[]}""")
                    request.method == "POST" && path == "/users/42/items" -> { posts.add(request.body.readUtf8()); ok(created) }
                    path.startsWith("/users/42/items") -> ok("[]")
                    else -> MockResponse().setResponseCode(404)
                }
            }
        }
        val store = AccountStore(temp.newFolder(), TestCipher())
        assertTrue(store.save(AccountSecret("test-key", VerifiedKey(42, KeyPermissions(true, false, false, true, false)), username = "ada")))
        val transport = OkHttpClient.Builder().connectTimeout(2, TimeUnit.SECONDS).readTimeout(2, TimeUnit.SECONDS)
            .addInterceptor { chain ->
                val request = chain.request()
                val target = server.url(request.url.encodedPath + (request.url.encodedQuery?.let { "?$it" } ?: ""))
                chain.proceed(request.newBuilder().url(target).build())
            }.build()
        val local = LibraryController(store, { ZoteroClient.forTesting(transport) }, CoroutineScope(Dispatchers.Unconfined),
            { CrossrefClient.forTesting(transport, server.url("/works/").toString()) },
            { ZoteroSchemaClient.forTesting(transport, server.url("/").toString()) })
        try {
            local.openAddByDoi(); local.setDoi("10.1000/example"); local.fetchDetails()
            await("Crossref draft") { local.state.value.add.draft != null }
            val journal = local.state.value.add.draft!!
            assertEquals("journalArticle", journal.itemType)
            local.saveDraft(journal.copy(itemType = "book"), inCollection = false)
            await("saved book") { local.state.value.add.savedKey == "NEWKEY12" }
            val item = (Json.parseToJsonElement(posts.single()) as JsonArray)[0].jsonObject
            assertEquals("book", item["itemType"]!!.jsonPrimitive.content)
            assertEquals("Paper", item["title"]!!.jsonPrimitive.content)
            assertEquals("2021", item["date"]!!.jsonPrimitive.content)
            assertEquals("10.1000/example", item["DOI"]!!.jsonPrimitive.content)
            assertEquals("https://example.org/paper", item["url"]!!.jsonPrimitive.content)
            assertEquals("12", item["volume"]!!.jsonPrimitive.content)
            assertEquals("Press", item["publisher"]!!.jsonPrimitive.content)
            assertEquals("1234-5678", item["ISSN"]!!.jsonPrimitive.content)
            assertEquals("Lovelace", (item["creators"] as JsonArray)[0].jsonObject["lastName"]!!.jsonPrimitive.content)
            assertNull(item["publicationTitle"]); assertNull(item["issue"])
            assertNull(item["pages"]); assertNull(item["journalAbbreviation"])
            assertNotNull(journal.fields["publicationTitle"])

            // Switching back to the original type preserves the original journal fields
            // and does not require a schema lookup.
            local.addAnother(); local.setDoi("10.1000/example"); local.fetchDetails()
            await("second Crossref draft") { local.state.value.add.draft != null }
            val secondJournal = local.state.value.add.draft!!
            val switchedBack = secondJournal.copy(itemType = "book").copy(itemType = "journalArticle")
            val schemaCount = schemaRequests.get()
            local.saveDraft(switchedBack, inCollection = false)
            await("saved journal") { local.state.value.add.savedKey == "NEWKEY12" }
            assertEquals(schemaCount, schemaRequests.get())
            val journalPost = (Json.parseToJsonElement(posts[1]) as JsonArray)[0].jsonObject
            assertEquals("Journal", journalPost["publicationTitle"]!!.jsonPrimitive.content)
            assertEquals("3", journalPost["issue"]!!.jsonPrimitive.content)
            assertEquals("10-25", journalPost["pages"]!!.jsonPrimitive.content)

            // A fresh client with an unavailable schema must not send unfiltered data
            // or silently drop fields using the older fallback schema.
            failSchema.set(true)
            val unavailable = LibraryController(store, { ZoteroClient.forTesting(transport) }, CoroutineScope(Dispatchers.Unconfined),
                { CrossrefClient.forTesting(transport, server.url("/works/").toString()) },
                { ZoteroSchemaClient.forTesting(transport, server.url("/").toString()) })
            try {
                unavailable.openAddByDoi(); unavailable.setDoi("10.1000/example"); unavailable.fetchDetails()
                await("third Crossref draft") { unavailable.state.value.add.draft != null }
                unavailable.saveDraft(unavailable.state.value.add.draft!!.copy(itemType = "book"), inCollection = false)
                await("schema failure") { unavailable.state.value.add.error != null }
                assertFalse(unavailable.state.value.add.saving)
                assertEquals(2, posts.size)
            } finally { unavailable.close() }
        } finally { local.close() }
    }

    @Test fun permissionDecisionFollowsKeyAccess() {
        assertEquals(AddPermission.Allowed, addPermission(signedIn = true, writeAccess = true, isOAuth = true))
        assertEquals(AddPermission.NeedsOAuth, addPermission(signedIn = true, writeAccess = false, isOAuth = true))
        assertEquals(AddPermission.NeedsManualKey, addPermission(signedIn = true, writeAccess = false, isOAuth = false))
        assertEquals(AddPermission.SignedOut, addPermission(signedIn = false, writeAccess = false, isOAuth = false))
    }

    @Test fun saveForbiddenShowsPermissionSheet() {
        server.enqueue(ok("[]")) // duplicate check
        server.enqueue(MockResponse().setResponseCode(403)) // create rejected
        controller.saveDraft(draft, inCollection = false)
        await("permission sheet") { controller.state.value.showPermissionSheet }
        assertFalse(controller.state.value.add.saving)
        assertNull(controller.state.value.add.savedKey)
    }

    @Test fun save412RetriesOnceWithSameTokenThenSucceeds() {
        server.enqueue(ok("[]")) // duplicate check
        server.enqueue(MockResponse().setResponseCode(412)) // first create
        server.enqueue(ok("[]")) // re-fetch after 412
        server.enqueue(ok(created)) // retried create
        controller.saveDraft(draft, inCollection = false)
        await("saved") { controller.state.value.add.savedKey == "NEWKEY12" }
        val tokens = generateSequence { server.takeRequest(200, TimeUnit.MILLISECONDS) }
            .filter { it.method == "POST" }.map { it.getHeader("Zotero-Write-Token") }.toList()
        assertEquals(2, tokens.size)
        assertNotNull(tokens[0]); assertEquals(tokens[0], tokens[1])
    }

    @Test fun duplicateFoundOn412StopsBeforeSecondPost() {
        server.enqueue(ok("[]"))
        server.enqueue(MockResponse().setResponseCode(412))
        server.enqueue(ok("""[{"key":"OLD1","data":{"itemType":"journalArticle","title":"Existing","DOI":"10.1000/XYZ123"}}]"""))
        server.enqueue(ok(created))
        controller.saveDraft(draft, inCollection = false)
        await("save finished") { !controller.state.value.add.saving }
        assertEquals("Existing", controller.state.value.add.duplicateTitle)
        assertEquals(3, server.requestCount)
        assertNull(controller.state.value.add.savedKey)
    }

    @Test fun failedRecheckPreventsBlindRetry() {
        server.enqueue(ok("[]"))
        server.enqueue(MockResponse().setResponseCode(412))
        server.enqueue(MockResponse().setResponseCode(500))
        server.enqueue(ok(created))
        controller.saveDraft(draft, inCollection = false)
        await("save finished") { !controller.state.value.add.saving }
        assertNotNull(controller.state.value.add.error)
        assertEquals(3, server.requestCount)
    }

    @Test fun duplicateIsReportedBeforeSaving() {
        server.enqueue(ok("""[{"key":"OLD1","data":{"itemType":"journalArticle","title":"The Existing Paper","DOI":"10.1000/XYZ123"}}]"""))
        controller.saveDraft(draft, inCollection = false)
        await("duplicate reported") { controller.state.value.add.duplicateTitle != null }
        assertEquals("The Existing Paper", controller.state.value.add.duplicateTitle)
        assertNull(controller.state.value.add.savedKey)
        assertEquals(1, server.requestCount) // no POST was sent
    }
}
