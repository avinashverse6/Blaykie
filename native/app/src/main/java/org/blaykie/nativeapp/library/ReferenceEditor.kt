package org.blaykie.nativeapp.library

import android.text.Html
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import kotlinx.serialization.json.*
import org.blaykie.nativeapp.zotero.ZoteroCollection

@Composable
internal fun ReferenceEditor(tools: LibraryTools, task: ToolTask, user: Long, itemKey: String,
                             collections: List<ZoteroCollection>?, done: () -> Unit) {
    var original by remember { mutableStateOf<JsonObject?>(null) }
    val changes = remember { mutableStateMapOf<String, String>() }
    val names = remember { mutableStateMapOf<NameField, String>() }
    LaunchedEffect(itemKey) { task.launch { original = tools.run(user) { it.record("items", itemKey) } } }
    val record = original ?: return
    fun save(buildPatch: () -> JsonObject) = task.launch(write = true) {
        val patch = buildPatch()
        tools.run(user) { it.update("items", record, patch) }
        done()
    }
    Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        if (collections != null) {
            Text(record.field("title"), style = MaterialTheme.typography.titleMedium)
            if (collections.isEmpty()) Text("No collections available. Create a collection or refresh My Library.")
            val members = (record["collections"] as? JsonArray).orEmpty().map { it.jsonPrimitive.content }
            for (collection in collections) {
                val member = collection.key in members
                ToolAction((if (member) "Remove from " else "Add to ") + collection.name, !task.busy) {
                    save { membershipPatch(record, collection.key, !member) }
                }
            }
        } else {
            for ((field, label) in editableFields) {
                if (field !in record) continue
                OutlinedTextField(changes[field] ?: record.field(field), {
                    if (it == record.field(field)) changes.remove(field) else changes[field] = it
                }, modifier = Modifier.fillMaxWidth(), label = { Text(label) }, enabled = !task.busy)
            }
            val creators = (record["creators"] as? JsonArray).orEmpty()
            if (creators.isNotEmpty()) {
                var expanded by remember { mutableStateOf(false) }
                ToolAction("Creators (${creators.size})") { expanded = !expanded }
                if (expanded) creators.forEachIndexed { index, value ->
                    val creator = value.jsonObject
                    Text("${index + 1}. ${creator.field("creatorType")}", style = MaterialTheme.typography.titleSmall)
                    for ((key, label) in listOf("firstName" to "Given name", "lastName" to "Family name", "name" to "Name")) {
                        if (key !in creator) continue
                        val field = NameField(index, key)
                        OutlinedTextField(names[field] ?: creator.field(key), {
                            if (it == creator.field(key)) names.remove(field) else names[field] = it
                        }, modifier = Modifier.fillMaxWidth(), singleLine = true, enabled = !task.busy,
                            label = { Text(label) }, isError = key != "firstName" && names[field]?.isBlank() == true)
                    }
                }
            }
            Button(onClick = { save { metadataPatch(record, changes, names) } }, modifier = Modifier.fillMaxWidth(),
                enabled = !task.busy && (changes.isNotEmpty() || names.isNotEmpty()) && changes["title"]?.isBlank() != true &&
                    names.none { it.key.field != "firstName" && it.value.isBlank() }) { Text("Save to Zotero") }
        }
        Spacer(Modifier.height(18.dp))
    }
}

@Composable
internal fun ReferenceNotes(tools: LibraryTools, task: ToolTask, user: Long, itemKey: String, write: Boolean) {
    var notes by remember { mutableStateOf<List<String>>(emptyList()) }
    var draft by remember { mutableStateOf("") }
    val token = remember(draft) { lazy { newWriteToken() } }
    suspend fun load() {
        notes = tools.run(user) { library ->
            library.notes(itemKey).map { Html.fromHtml(it, Html.FROM_HTML_MODE_COMPACT).toString().trim() }
        }
    }
    LaunchedEffect(itemKey) { task.launch { load() } }
    Column(Modifier.verticalScroll(rememberScrollState()).fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        if (write) {
            OutlinedTextField(draft, { if (it.length <= 32000) draft = it }, enabled = !task.busy,
                label = { Text("New plain-text note") }, minLines = 3, modifier = Modifier.fillMaxWidth())
            Button(enabled = draft.isNotBlank() && !task.busy, onClick = {
                val body = noteBody(draft, itemKey)
                task.launch(write = true) {
                    tools.run(user) { it.create("items", body, token.value) }
                    draft = ""
                    load()
                }
            }) { Text("Save note to Zotero") }
        } else Text("Read-only. A key with write access is required to add notes.")
        if (!task.busy && notes.isEmpty() && task.error == null) Text("No notes on this reference.")
        if (notes.size == 100) Text("Showing the first 100 notes.")
        notes.forEach { HorizontalDivider(); Text(it) }
    }
}

@Composable
internal fun CollectionEditor(tools: LibraryTools, task: ToolTask, user: Long,
                              collections: List<ZoteroCollection>, currentKey: String?, done: () -> Unit) {
    var parent by remember { mutableStateOf(currentKey) }
    var target by remember { mutableStateOf<JsonObject?>(null) }
    var name by remember { mutableStateOf("") }
    var deleting by remember { mutableStateOf(false) }
    val token = remember(name, parent) { lazy { newWriteToken() } }
    val record = target
    val parentName = collections.find { it.key == parent }?.name
    Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(if (record != null) "Rename “${record.field("name")}”" else if (parent == null) "New collection in My Library"
            else "New subcollection in ${parentName ?: parent}")
        OutlinedTextField(name, { name = it }, modifier = Modifier.fillMaxWidth(), label = { Text("Collection name") },
            enabled = !task.busy, singleLine = true)
        Button(onClick = {
            val patch = buildJsonObject {
                put("name", name.trim())
                if (record == null) parent?.let { put("parentCollection", it) }
            }
            task.launch(write = true) {
                tools.run(user) {
                    if (record == null) it.create("collections", patch, token.value)
                    else it.update("collections", record, patch)
                }
                done()
            }
        }, enabled = !task.busy && name.isNotBlank()) { Text(if (record != null) "Rename" else "Create") }
        if (record != null) ToolAction("Delete collection…", !task.busy) { deleting = true }
        if (record != null || parent != null) ToolAction("New top-level collection", !task.busy) {
            parent = null; target = null; name = ""
        }
        collections.forEach { collection ->
            HorizontalDivider()
            Text(collection.name, style = MaterialTheme.typography.titleMedium)
            Row {
                TextButton(enabled = !task.busy, onClick = {
                    parent = collection.key; target = null; name = ""
                }) { Text("Add subcollection") }
                TextButton(enabled = !task.busy, onClick = {
                    task.launch {
                        val result = tools.run(user) { it.record("collections", collection.key) }
                        name = result.field("name")
                        target = result
                    }
                }) { Text("Manage") }
            }
        }
    }
    if (deleting && record != null) AlertDialog(onDismissRequest = { deleting = false },
        title = { Text("Delete “${record.field("name")}” from Zotero?") },
        text = { Text("This removes the collection and its subcollections on all synced devices. References stay in My Library.") },
        dismissButton = { TextButton(onClick = { deleting = false }) { Text("Cancel") } },
        confirmButton = { TextButton(onClick = {
            deleting = false
            task.launch(write = true) {
                tools.run(user) { it.update("collections", record, null) }
                done()
            }
        }) { Text("Delete collection") } })
}
