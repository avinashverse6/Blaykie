package org.blaykie.nativeapp.library

import kotlinx.coroutines.*
import kotlinx.serialization.json.*
import org.blaykie.nativeapp.account.AccountStore
import org.blaykie.nativeapp.docx.CitationFormatting
import org.blaykie.nativeapp.zotero.ZoteroClient
import org.blaykie.nativeapp.zotero.ZoteroItem

internal fun standaloneReferences(items: List<ZoteroItem>): String =
    CitationFormatting.referenceList(items.distinctBy { it.key }.map { it.citationItem() })

internal class OfflineList(val updated: Long?, val items: List<ZoteroItem>)

internal class LibraryTools(private val accounts: AccountStore, private val factory: () -> ZoteroClient) {
    suspend fun <T> run(user: Long? = null, action: (PersonalLibrary) -> T): T = withContext(Dispatchers.IO) {
        val client = factory()
        try { action(accounts.personal(client, user)) }
        finally { client.cancel() }
    }

    suspend fun download(user: Long) {
        val job = currentCoroutineContext()
        run(user) { library ->
            accounts.metadata.replace(user, { next, file ->
                job.ensureActive()
                accounts.publishMetadata(user, next, file)
            }) { append ->
                var start = 0
                var version: Long? = null
                var expectedTotal: Int? = null
                var size = 0L
                val keys = hashSetOf<String>()
                do {
                    job.ensureActive()
                    val page = library.read(listOf("items", "top"), mapOf("start" to start.toString(), "limit" to "100",
                        "sort" to "dateAdded", "direction" to "asc", "format" to "json"))
                    val total = page.totalResults ?: throw LibraryProblem("Zotero did not report a library size.")
                    if (page.version == null || (version != null && page.version != version) ||
                        (expectedTotal != null && total != expectedTotal))
                        throw LibraryProblem("The library changed during download. Try again.")
                    version = page.version
                    expectedTotal = total
                    val rows = Json.parseToJsonElement(page.body).jsonArray
                    if (start + rows.size > total || (rows.isEmpty() && start < total)) throw LibraryProblem("Incomplete download. Try again.")
                    val records = rows.mapNotNull { entry ->
                        val raw = entry.jsonObject.getValue("data").jsonObject
                        if (raw.field("itemType") in setOf("attachment", "annotation", "note")) return@mapNotNull null
                        val key = raw.field("key")
                        if (key.isBlank() || !keys.add(key)) throw LibraryProblem("Zotero returned overlapping pages. Refresh again.")
                        JsonObject(raw.filterKeys { it !in setOf("relations", "collections", "tags", "abstractNote") })
                    }
                    val encoded = JsonArray(records).toString()
                    size += encoded.toByteArray().size
                    if (size > 12 * 1024 * 1024 || keys.size > 10000)
                        throw LibraryProblem("This library exceeds the offline limit of 10,000 items or 12 MiB.")
                    append(encoded)
                    start += rows.size
                } while (start < total)
            }
        }
    }

    /** Check encrypted storage locally. Opening a download does not need a network client. */
    suspend fun offline(user: Long, query: String, limit: Int = 10000): OfflineList = withContext(Dispatchers.IO) {
        val owner = (accounts.read() as? org.blaykie.nativeapp.account.AccountRead.Present)?.account?.verified?.userId
        if (owner != user) throw LibraryProblem("Account changed. Please reopen My Library.")
        val job = currentCoroutineContext()
        val items = mutableListOf<ZoteroItem>()
        val term = query.trim()
        val updated = accounts.metadata.read(user) { page ->
            job.ensureActive()
            if (items.size >= limit) return@read
            for (entry in Json.parseToJsonElement(page).jsonArray) {
                if (items.size >= limit) break
                val data = entry.jsonObject
                if (term.isEmpty() || data.values.any { value ->
                        when (value) {
                            is JsonPrimitive -> value.content.contains(term, ignoreCase = true)
                            is JsonArray -> value.any { creator -> (creator as? JsonObject)?.values?.any {
                                (it as? JsonPrimitive)?.contentOrNull?.contains(term, ignoreCase = true) == true
                            } == true }
                            else -> false
                        }
                    })
                    items.add(ZoteroItem(data.field("key"), data))
            }
        }
        OfflineList(updated, if (updated == null) emptyList() else items)
    }

    suspend fun clear(user: Long) = run(user) { check(accounts.metadata.clear()) }
}
