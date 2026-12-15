package org.blaykie.nativeapp.library

import kotlinx.serialization.json.*
import org.blaykie.nativeapp.account.AccountRead
import org.blaykie.nativeapp.account.AccountSecret
import org.blaykie.nativeapp.account.AccountStore
import org.blaykie.nativeapp.zotero.ZoteroClient
import org.blaykie.nativeapp.zotero.ZoteroClient.WriteResult
import org.blaykie.nativeapp.zotero.ZoteroResult

internal class LibraryProblem(val description: String) : Exception()
internal fun JsonObject.field(name: String) = (get(name) as? JsonPrimitive)?.contentOrNull.orEmpty()
internal fun JsonObject.versionNumber() = field("version").toLongOrNull()
    ?: throw LibraryProblem("Missing version. Refresh the library and try again.")

internal fun membershipPatch(data: JsonObject, collection: String, add: Boolean): JsonObject {
    val current = data["collections"] as? JsonArray ?: throw LibraryProblem("Refresh the item before editing collections.")
    val keys = current.map { it.jsonPrimitive.content }.toMutableSet()
    if (add) keys.add(collection) else keys.remove(collection)
    return buildJsonObject { put("collections", buildJsonArray { keys.forEach { this.add(JsonPrimitive(it)) } }) }
}

internal fun noteBody(text: String, parent: String): JsonObject {
    require(text.isNotBlank() && text.length <= 32_000)
    val escaped = text.trim().replace("&","&amp;").replace("<","&lt;").replace(">","&gt;")
        .replace("\r\n", "\n").replace("\n", "<br/>")
    return buildJsonObject {
        put("itemType", "note")
        put("parentItem", parent)
        put("note", "<p>$escaped</p>")
    }
}

internal val editableFields = linkedMapOf(
    "title" to "Title", "date" to "Date", "publicationTitle" to "Publication", "publisher" to "Publisher",
    "ISBN" to "ISBN", "DOI" to "DOI", "url" to "URL", "volume" to "Volume", "issue" to "Issue",
    "pages" to "Pages", "language" to "Language", "abstractNote" to "Abstract", "extra" to "Extra"
)

internal data class NameField(val index: Int, val field: String)

internal fun metadataPatch(data: JsonObject, edits: Map<String, String>,
                           names: Map<NameField, String> = emptyMap()): JsonObject = buildJsonObject {
    if (names.isNotEmpty()) {
        // Zotero replaces the entire creator array. Keep every other role, name and position.
        val creators = data.getValue("creators").jsonArray.toMutableList()
        for ((key, value) in names) {
            val creator = creators[key.index].jsonObject
            require(key.field in listOf("firstName", "lastName", "name") && key.field in creator)
            require(key.field == "firstName" || value.isNotBlank())
            creators[key.index] = JsonObject(creator + (key.field to JsonPrimitive(value)))
        }
        put("creators", JsonArray(creators))
    }
    for ((name, value) in edits) {
        require(name in editableFields && name in data)
        if (value != data.field(name)) {
            require(name != "title" || value.isNotBlank())
            put(name, value)
        }
    }
}

internal fun WriteResult.requireSaved(): String = when (this) {
    is WriteResult.Success -> itemKey
    WriteResult.PreconditionFailed -> throw LibraryProblem("Zotero has a newer version. Close and reopen before editing. Nothing was overwritten.")
    WriteResult.Forbidden -> throw LibraryProblem("Check write access for this library.")
    is WriteResult.RateLimited -> throw LibraryProblem("Zotero is busy. Try again later.")
    is WriteResult.HttpError -> throw LibraryProblem("Zotero returned HTTP $status. Check the library before retrying.")
    else -> throw LibraryProblem("Save not confirmed. Check Zotero before retrying.")
}

/** Personal library only. One instance per operation, always called on IO. */
internal class PersonalLibrary(private val account: AccountSecret, val client: ZoteroClient) {
    val userId = account.verified.userId
    private val apiKey = account.key
    val permissions = account.verified.permissions
    private fun checkWrite() {
        if (!permissions.personalWrite) throw LibraryProblem("Allow editing to make changes in My Library.")
    }
    fun read(path: List<String>, params: Map<String, String> = emptyMap()): ZoteroClient.PagedBody {
        val result = client.requestPaged(listOf("users", userId.toString()) + path, params, apiKey, maxBytes = 4L * 1024 * 1024)
        if (result is ZoteroResult.HttpError && result.status == 413)
            throw LibraryProblem("This page exceeds the 4 MiB download limit.")
        if (result !is ZoteroResult.Success) throw LibraryProblem(libraryError("Couldn't load from Zotero", result))
        return result.value
    }
    fun record(resource: String, key: String): JsonObject {
        val data = Json.parseToJsonElement(read(listOf(resource, key)).body).jsonObject.getValue("data").jsonObject
        check(data.field("key") == key)
        return data
    }
    fun update(resource: String, original: JsonObject, patch: JsonObject?) {
        checkWrite()
        client.changeRecord(userId, apiKey, resource, original.field("key"), original.versionNumber(), patch).requireSaved()
    }
    fun create(resource: String, body: JsonObject, token: String) {
        checkWrite()
        if (body.field("itemType") == "note" && !permissions.personalNotes)
            throw LibraryProblem("Allow access to notes first.")
        client.createRecord(userId, apiKey, resource, JsonArray(listOf(body)).toString(), token).requireSaved()
    }
    fun notes(key: String): List<String> {
        if (!permissions.personalNotes) throw LibraryProblem("Allow access to notes first.")
        val response = read(listOf("items", key, "children"), mapOf("itemType" to "note", "limit" to "100"))
        return Json.parseToJsonElement(response.body).jsonArray.mapNotNull {
            val data = it.jsonObject.getValue("data").jsonObject
            data.field("note").takeIf { data.field("itemType") == "note" && it.isNotBlank() }
        }
    }
}

internal fun AccountStore.personal(client: ZoteroClient, expectedUser: Long? = null): PersonalLibrary {
    val account = (read() as? AccountRead.Present)?.account ?: throw LibraryProblem("Sign in to Zotero first.")
    if (expectedUser != null && expectedUser != account.verified.userId)
        throw LibraryProblem("Account changed. Please reopen My Library.")
    return PersonalLibrary(account, client)
}
