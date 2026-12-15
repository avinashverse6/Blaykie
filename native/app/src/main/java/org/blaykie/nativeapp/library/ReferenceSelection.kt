package org.blaykie.nativeapp.library

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.blaykie.nativeapp.zotero.ZoteroItem
import java.text.DateFormat
import java.util.Date

@Composable
internal fun OfflineReferences(tools: LibraryTools, task: ToolTask, user: Long) {
    var query by remember { mutableStateOf("") }
    var offline by remember { mutableStateOf(OfflineList(null, emptyList())) }
    var remove by remember { mutableStateOf(false) }
    LaunchedEffect(user) { task.launch { offline = tools.offline(user, "") } }
    val last = offline.updated
    Column(Modifier.fillMaxWidth().fillMaxHeight()) {
        Text(if (last == null) "Save personal reference metadata encrypted on this device. No files, abstracts or notes. Refresh manually after changes."
            else "Downloaded " + DateFormat.getDateTimeInstance().format(Date(last)), style = MaterialTheme.typography.bodySmall)
        Row {
            TextButton(enabled = !task.busy, onClick = {
                task.launch {
                    tools.download(user)
                    offline = tools.offline(user, query)
                }
            }) { Text(if (last == null) "Download My Library" else "Refresh download") }
            if (last != null) TextButton(enabled = !task.busy, onClick = { remove = true }) { Text("Remove download") }
        }
        if (last != null) {
            Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                OutlinedTextField(query, { query = it }, enabled = !task.busy, label = { Text("Search offline") },
                    singleLine = true, modifier = Modifier.weight(1f))
                TextButton(enabled = !task.busy, onClick = { task.launch { offline = tools.offline(user, query) } }) { Text("Search") }
            }
            ReferenceSelection(offline.items, "${offline.items.size} offline references")
        }
    }
    if (remove) AlertDialog(onDismissRequest = { remove = false },
        title = { Text("Remove offline references?") },
        text = { Text("Nothing will be removed from Zotero.") },
        dismissButton = { TextButton(onClick = { remove = false }) { Text("Cancel") } },
        confirmButton = { TextButton(onClick = {
            remove = false
            task.launch { tools.clear(user); offline = OfflineList(null, emptyList()); query = "" }
        }) { Text("Remove") } })
}

@Composable
internal fun ReferenceSelection(entries: List<ZoteroItem>, hint: String) {
    val selected = remember(entries) { mutableStateMapOf<String, Boolean>() }
    val distinct = remember(entries) { entries.distinctBy { it.key } }
    var output by remember(entries) { mutableStateOf<List<ZoteroItem>?>(null) }
    val show = output
    if (show != null) {
        ReferenceOutput(show) { output = null }
        return
    }
    Column(Modifier.fillMaxSize()) {
        Text(hint, style = MaterialTheme.typography.bodySmall)
        Row {
            TextButton(onClick = { selected.clear(); distinct.take(500).forEach { selected[it.key] = true } }) {
                Text(if (distinct.size > 500) "Select first 500" else "Select all")
            }
            TextButton(onClick = { selected.clear() }) { Text("Clear") }
        }
        if (selected.size == 500) Text("Up to 500 references per list.", style = MaterialTheme.typography.bodySmall)
        LazyColumn(Modifier.weight(1f)) {
            items(distinct, key = { it.key }) { item ->
                val checked = selected[item.key] == true
                val data = remember(item) { item.citationItem() }
                Row(Modifier.fillMaxWidth().toggleable(checked, enabled = checked || selected.size < 500, role = Role.Checkbox, onValueChange = {
                    if (it) selected[item.key] = true else selected.remove(item.key)
                }).padding(vertical = 12.dp)) {
                    Checkbox(checked, onCheckedChange = null)
                    Column(Modifier.padding(start = 12.dp)) {
                        Text(item.data.field("title").ifBlank { "Untitled" }, style = MaterialTheme.typography.titleSmall)
                        Text(listOf(data.authors.joinToString { it.last }, item.data.field("date"), item.data.field("DOI"))
                            .filter(String::isNotBlank).joinToString(" · "), style = MaterialTheme.typography.bodySmall)
                    }
                }
                HorizontalDivider()
            }
        }
        Button(onClick = { output = distinct.filter { selected[it.key] == true } },
            enabled = selected.isNotEmpty(), modifier = Modifier.fillMaxWidth()) {
            Text("APA 7 bibliography (${selected.size})")
        }
    }
}

@Composable
private fun ReferenceOutput(list: List<ZoteroItem>, back: () -> Unit) {
    var text by remember(list) { mutableStateOf<String?>(null) }
    var failed by remember(list) { mutableStateOf(false) }
    val clipboard = LocalClipboardManager.current
    LaunchedEffect(list) {
        try { text = withContext(Dispatchers.Default) { standaloneReferences(list) } }
        catch (e: kotlinx.coroutines.CancellationException) { throw e }
        catch (_: Exception) { failed = true }
    }
    Column(Modifier.fillMaxSize()) {
        Text("Built-in APA 7 · Plain text", style = MaterialTheme.typography.titleMedium)
        Row {
            TextButton(onClick = back) { Text("Edit selection") }
            TextButton(onClick = { clipboard.setText(AnnotatedString(text.orEmpty())) }, enabled = text != null) { Text("Copy bibliography") }
        }
        if (failed) Text("Could not format these references.", color = MaterialTheme.colorScheme.error)
        else if (text == null) LinearProgressIndicator()
        else SelectionContainer(Modifier.fillMaxWidth().weight(1f).verticalScroll(rememberScrollState())) { Text(text.orEmpty()) }
    }
}
