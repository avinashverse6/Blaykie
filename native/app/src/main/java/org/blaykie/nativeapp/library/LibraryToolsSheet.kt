package org.blaykie.nativeapp.library

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.*
import org.blaykie.nativeapp.zotero.*

internal enum class Tool(val title: String) {
    Menu("Library tools"), Offline("Offline references"), References("Create bibliography"),
    Collections("Manage collections"), Edit("Edit reference"), File("Change collections"), Notes("Reference notes")
}

internal class ToolTask(private val scope: CoroutineScope) {
    var busy by mutableStateOf(false)
    var error by mutableStateOf<String?>(null)
    var saving by mutableStateOf(false)
    var job: Job? = null
    fun launch(write: Boolean = false, block: suspend () -> Unit) {
        if (busy) return
        busy = true
        saving = write
        error = null
        job = scope.launch {
            try { block() }
            catch (e: CancellationException) { throw e }
            catch (e: LibraryProblem) { error = e.description }
            catch (_: Exception) { error = if (write) "Save not confirmed. Check Zotero before retrying."
                else "Could not load references. Check access or refresh the download." }
            finally { busy = false; saving = false }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun LibraryToolsSheet(state: LibraryState, controller: LibraryController, dismiss: () -> Unit,
                               useKey: () -> Unit, allowEditing: () -> Unit, allowNotes: () -> Unit) {
    val tools = controller.tools
    val scope = rememberCoroutineScope()
    var page by remember { mutableStateOf(Tool.Menu) }
    val task = remember(page) { ToolTask(scope) }
    var user by remember { mutableStateOf<Long?>(null) }
    var permissions by remember { mutableStateOf<KeyPermissions?>(null) }
    val detail = state.route as? LibraryRoute.Detail
    val personal = state.library == ZoteroLibrary.Personal
    val collection = state.node as? BrowseNode.Collection
    LaunchedEffect(Unit) {
        task.launch {
            val identity = tools.run { it.userId to it.permissions }
            user = identity.first
            permissions = identity.second
        }
    }
    fun close() {
        if (task.saving) return
        task.job?.cancel()
        if (page == Tool.Menu) dismiss() else page = Tool.Menu
    }
    val saving = rememberUpdatedState(task.saving)
    val sheet = rememberModalBottomSheetState(skipPartiallyExpanded = true,
        confirmValueChange = { it != SheetValue.Hidden || !saving.value })
    ModalBottomSheet(onDismissRequest = { if (!task.saving) dismiss() }, sheetState = sheet) {
        BackHandler { close() }
        Column(Modifier.fillMaxWidth().fillMaxHeight(.92f).imePadding().padding(horizontal = 18.dp)) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                Text(page.title, Modifier.weight(1f), style = MaterialTheme.typography.titleLarge)
                TextButton(onClick = ::close, enabled = !task.saving) { Text(if (page == Tool.Menu) "Close" else "Back") }
            }
            if (task.busy) LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
            task.error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
            val oauth = remember { org.blaykie.nativeapp.BuildConfig.ZOTERO_OAUTH_CLIENT_KEY.isNotBlank() &&
                org.blaykie.nativeapp.BuildConfig.ZOTERO_OAUTH_CLIENT_SECRET.isNotBlank() }
            val id = user
            val grant = permissions
            if (id != null && grant != null) key(page) {
                val done: () -> Unit = {
                    dismiss()
                    if (page == Tool.Collections) controller.openLibrary(ZoteroLibrary.Personal)
                    controller.refreshAfterWrite()
                }
                when (page) {
                    Tool.Menu -> Column(Modifier.verticalScroll(rememberScrollState())) {
                        fun choose(target: Tool) { page = target }
                        if (state.library == null || personal) ToolAction("Offline references · My Library") { choose(Tool.Offline) }
                        if (state.items.isNotEmpty()) ToolAction(Tool.References.title) { choose(Tool.References) }
                        if (personal) {
                            if (grant.personalWrite) {
                                ToolAction(Tool.Collections.title) { choose(Tool.Collections) }
                                if (detail != null) {
                                    ToolAction(Tool.Edit.title) { choose(Tool.Edit) }
                                    ToolAction(Tool.File.title) { choose(Tool.File) }
                                }
                            } else {
                                Text("Editing references and collections requires write access.")
                                if (oauth) ToolAction("Allow editing with Zotero") { dismiss(); allowEditing() }
                                ToolAction("Use a write-enabled API key") { dismiss(); useKey() }
                            }
                            if (detail != null) {
                                if (grant.personalNotes) ToolAction(Tool.Notes.title) { choose(Tool.Notes) }
                                else {
                                    Text("To read and add notes, grant notes and write access in Zotero.")
                                    if (oauth) ToolAction("Allow notes and editing") { dismiss(); allowNotes() }
                                    ToolAction("Use an API key with notes access") { dismiss(); useKey() }
                                }
                            }
                        } else if (state.library != null) Text("Group libraries are read-only. Open a list to create a bibliography.")
                    }
                    Tool.Offline -> OfflineReferences(tools, task, id)
                    Tool.References -> ReferenceSelection(state.items, "Loaded references only. Load more in the library first to include them.")
                    Tool.Collections -> CollectionEditor(tools, task, id, state.collections, collection?.key, done)
                    Tool.Notes -> if (detail != null) ReferenceNotes(tools, task, id, detail.item.key, grant.personalWrite)
                    Tool.Edit, Tool.File -> if (detail != null) ReferenceEditor(tools, task, id, detail.item.key,
                        if (page == Tool.File) state.collections else null, done)
                }
            }
        }
    }
}

@Composable
internal fun ToolAction(title: String, enabled: Boolean = true, onClick: () -> Unit) {
    TextButton(enabled = enabled, onClick = onClick, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) {
        Text(title, Modifier.weight(1f))
    }
}
