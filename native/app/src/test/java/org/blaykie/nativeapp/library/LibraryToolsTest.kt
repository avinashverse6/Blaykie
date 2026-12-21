package org.blaykie.nativeapp.library

import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.*
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.blaykie.nativeapp.account.*
import org.blaykie.nativeapp.zotero.*
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class LibraryToolsTest {
    @get:Rule val temp = TemporaryFolder()
    private val cipher = object : SecretCipher {
        override fun encrypt(plaintext: ByteArray) = plaintext.map { (it.toInt() xor 90).toByte() }.toByteArray()
        override fun decrypt(ciphertext: ByteArray) = encrypt(ciphertext)
        override fun removeKey() = Unit
    }
    private fun account(id: Long) = AccountSecret("test", VerifiedKey(id, KeyPermissions(true,false,true,true,false)))
    private val record = Json.parseToJsonElement("""{"key":"ABC12345","version":12,"itemType":"book","title":"Rural studies","date":"2018","collections":["DEFG2345"],"tags":[{"tag":"keep"}]}""").jsonObject
    private fun transport(server: MockWebServer) = ZoteroClient.forTesting(OkHttpClient.Builder().addInterceptor { chain ->
        val url = chain.request().url
        chain.proceed(chain.request().newBuilder().url(server.url(url.encodedPath + (url.encodedQuery?.let { "?$it" } ?: ""))).build())
    }.build())

    @Test fun updatesPreserveUneditedMetadataAndStopOnConflicts() {
        val patch = metadataPatch(record, mapOf("title" to "New", "date" to "2018"))
        assertEquals(setOf("title"), patch.keys)
        assertThrows(IllegalArgumentException::class.java) { metadataPatch(record, mapOf("tags" to "")) }
        MockWebServer().use { server ->
            server.start()
            server.enqueue(MockResponse().setResponseCode(412))
            val lib = PersonalLibrary(account(42), transport(server))
            assertThrows(LibraryProblem::class.java) { lib.update("items", record, patch) }
            val request = server.takeRequest()
            assertEquals("PATCH", request.method)
            assertEquals("/users/42/items/ABC12345", request.path)
            assertEquals("12", request.getHeader("If-Unmodified-Since-Version"))
            assertEquals(patch.toString(), request.body.readUtf8())
            assertEquals(1, server.requestCount)
        }
    }

    @Test fun notesAreEscapedAndCollectionChangesPreserveOtherMemberships() {
        val note = noteBody("<b>& नमस्ते\nગુજરાત", "ABC12345")
        assertEquals("<p>&lt;b&gt;&amp; नमस्ते<br/>ગુજરાત</p>", note.field("note"))
        assertEquals("ABC12345", note.field("parentItem"))
        val add = membershipPatch(record, "BCDE2345", true)
        assertEquals(listOf("DEFG2345","BCDE2345"), add["collections"]!!.jsonArray.map { it.jsonPrimitive.content })
        assertEquals(0, membershipPatch(record, "DEFG2345", false)["collections"]!!.jsonArray.size)
        assertEquals(setOf("collections"), add.keys)
    }

    @Test fun creatorEditPreservesOrderRolesAndOrganisations() {
        val data = Json.parseToJsonElement("""{"creators":[
            {"creatorType":"author","firstName":"A","lastName":"Old"},
            {"creatorType":"editor","name":"ગુજરાત"}
        ]}""").jsonObject
        val patch = metadataPatch(data, emptyMap(), mapOf(NameField(0, "lastName") to "Patel"))
        val creators = patch.getValue("creators").jsonArray
        assertEquals("Patel", creators[0].jsonObject.field("lastName"))
        assertEquals("author", creators[0].jsonObject.field("creatorType"))
        assertEquals(data.getValue("creators").jsonArray[1], creators[1])
        assertThrows(IllegalArgumentException::class.java) {
            metadataPatch(data, emptyMap(), mapOf(NameField(1, "creatorType") to "author"))
        }
    }

    @Test fun standaloneBibliographyUsesExistingApaAndDeduplicates() {
        val item = ZoteroItem("ABC12345", record)
        val result = standaloneReferences(listOf(item, item))
        assertTrue(result.contains("Rural studies"))
        assertEquals(standaloneReferences(listOf(item)), result)
    }

    @Test fun personalLibraryWritesUseVersionChecksOrWriteTokensAndEnforcePermissions() {
        MockWebServer().use { server ->
            server.start()
            val client = transport(server)
            val readOnly = AccountSecret("read-only", VerifiedKey(42, KeyPermissions(true, false, false, false, false)))
            val limited = PersonalLibrary(readOnly, client)
            assertThrows(LibraryProblem::class.java) { limited.notes("ABC12345") }
            assertThrows(LibraryProblem::class.java) { limited.update("collections", record, null) }
            val noNotes = PersonalLibrary(AccountSecret("test", VerifiedKey(42,
                KeyPermissions(true, false, false, true, false))), client)
            assertThrows(LibraryProblem::class.java) {
                noNotes.create("items", noteBody("Note", "ABC12345"), newWriteToken())
            }
            assertEquals(0, server.requestCount)
            val lib = PersonalLibrary(account(42), client)
            val created = MockResponse().setBody("""{"successful":{"0":{"key":"NOTE1234"}}}""")
            server.enqueue(created)
            val token = newWriteToken()
            lib.create("items", noteBody("A < B", "ABC12345"), token)
            val note = server.takeRequest()
            assertEquals("POST", note.method)
            assertEquals("/users/42/items", note.path)
            assertEquals(token, note.getHeader("Zotero-Write-Token"))
            assertEquals("ABC12345", Json.parseToJsonElement(note.body.readUtf8()).jsonArray.single().jsonObject.field("parentItem"))
            server.enqueue(created)
            lib.create("collections", buildJsonObject { put("name", "Thesis") }, newWriteToken())
            assertEquals("/users/42/collections", server.takeRequest().path)
            server.enqueue(MockResponse().setResponseCode(204))
            lib.update("collections", record, null)
            val delete = server.takeRequest()
            assertEquals("DELETE", delete.method)
            assertEquals("12", delete.getHeader("If-Unmodified-Since-Version"))
            assertEquals("/users/42/collections/ABC12345", delete.path)
        }
    }

    @Test fun offlinePickerLimitsMatchesAndIgnoresUnrelatedFields() {
        val store = AccountStore(temp.root, cipher)
        assertTrue(store.save(account(42)))
        val tools = LibraryTools(store, ::ZoteroClient)
        store.metadata.replace(42, { next, file -> store.publishMetadata(42, next, file) }) { write ->
            write("""[{"key":"ABC12345","title":"Paper","creators":[{"lastName":"पटेल"}]}]""")
            write("""[{"key":"XYZ12345","title":"Another paper","creators":[{"lastName":"पटेल"}]}]""")
        }
        runBlocking {
            assertEquals("ABC12345", tools.offline(42, "पटेल", 1).items.single().key)
            assertEquals(2, tools.offline(42, "पटेल").items.size)
            assertTrue(tools.offline(42, "lastName").items.isEmpty())
            assertTrue(store.metadata.exists())
            assertTrue(store.metadata.belongsTo(42))
            assertFalse(store.metadata.belongsTo(43))
            tools.clear(42)
            assertFalse(store.metadata.exists())
            assertFalse(store.metadata.belongsTo(42))
        }
    }

    @Test fun downloadSurvivesFailedRefreshAndNeverCrossesAccounts() {
        MockWebServer().use { server ->
            server.start()
            val store = AccountStore(temp.root, cipher)
            assertTrue(store.save(account(42)))
            val tools = LibraryTools(store) { transport(server) }
            fun page(version: Int, total: Int) = MockResponse().addHeader("Last-Modified-Version", version)
                .addHeader("Total-Results", total).setBody("""[{"data":$record}]""")
            server.enqueue(page(12, 1))
            runBlocking { tools.download(42) }
            assertFalse(temp.root.resolve("references.enc").readText().contains("Rural studies"))
            server.enqueue(page(13, 2))
            server.enqueue(page(14, 2))
            assertThrows(LibraryProblem::class.java) { runBlocking { tools.download(42) } }
            assertEquals("ABC12345", runBlocking { tools.offline(42, "RURAL").items.single().key })
            assertTrue(runBlocking { tools.offline(42, "missing").items.isEmpty() })
            assertTrue(store.save(account(24)))
            assertNull(runBlocking { tools.offline(24, "").updated })
            assertTrue(store.remove())
            assertFalse(temp.root.resolve("references.enc").exists())
        }
    }
}
