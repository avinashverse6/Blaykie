package org.blaykie.nativeapp

import android.content.ContentResolver
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.ui.platform.LocalContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import org.blaykie.nativeapp.docx.*

@Composable
internal fun InsertPanel(project: DocxProject, block: Int, cite: () -> Unit, set: (WordTool, String) -> Unit) {
    var table by rememberSaveable { mutableStateOf<String?>(null) }
    var editing by rememberSaveable { mutableStateOf(false) }
    RibbonRow("Citation", cite, icon = R.drawable.ic_insert_citation)
    PictureRow(project) { set(WordTool.Picture, it.value) }
    RibbonRow("Table", { editing = false; table = "\t\n\t" })
    val existing = project.followingTable(block)
    if (existing != null) RibbonRow("Edit table below", { editing = true; table = existing })
    Text("Tables are added below this paragraph. To edit one, place the cursor above it.",
        Modifier.padding(14.dp), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    table?.let { value ->
        TableDialog(value, editing, { table = null }) { grid ->
            table = null
            set(if (editing) WordTool.EditTable else WordTool.InsertTable, grid)
        }
    }
}

@Composable
private fun PictureRow(project: DocxProject, insert: (InsertedPicture) -> Unit) {
    val resolver = LocalContext.current.contentResolver
    val scope = rememberCoroutineScope()
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) scope.launch {
            busy = true
            error = null
            try {
                val picture = withContext(Dispatchers.IO) {
                    require(uri.scheme == ContentResolver.SCHEME_CONTENT)
                    requireNotNull(resolver.openInputStream(uri)).use { importPicture(project.pictureSource, it) }
                }
                insert(picture)
            } catch (e: CancellationException) { throw e }
            catch (_: OutOfMemoryError) { error = "Not enough memory. Choose a smaller picture." }
            catch (_: Exception) { error = "Choose a valid JPEG, PNG or WebP picture up to 16 MiB." }
            finally { busy = false }
        }
    }
    RibbonRow("Picture", {
        if (!busy) try { picker.launch(arrayOf("image/jpeg", "image/png", "image/webp")) }
        catch (_: Exception) { error = "Could not open the file picker." }
    })
    if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
    error?.let { Text(it, Modifier.padding(14.dp), color = MaterialTheme.colorScheme.error) }
}

@Composable
private fun TableDialog(initial: String, editing: Boolean, close: () -> Unit, apply: (String) -> Unit) {
    var value by rememberSaveable { mutableStateOf(initial) }
    val rows = remember(value) { value.split('\n').map { it.split('\t') } }
    val columns = rows.first().size
    fun update(grid: List<List<String>>) { value = grid.joinToString("\n") { it.joinToString("\t") } }
    AlertDialog(onDismissRequest = close, title = { Text(if (editing) "Edit table" else "Insert table") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                Dimension("Rows", rows.size, MAX_TABLE_ROWS, rows.last().all { it.isEmpty() }) { grow ->
                    update(if (grow) rows + listOf(List(columns) { "" }) else rows.dropLast(1))
                }
                Dimension("Columns", columns, MAX_TABLE_COLUMNS, rows.all { it.last().isEmpty() }) { grow ->
                    update(rows.map { if (grow) it + "" else it.dropLast(1) })
                }
                Column(Modifier.horizontalScroll(rememberScrollState())) {
                    rows.forEachIndexed { r, row ->
                        Row {
                            row.forEachIndexed { c, cell ->
                                OutlinedTextField(cell, { next ->
                                    if (next.length <= MAX_CELL_TEXT && next.none { it.isISOControl() }) {
                                        update(rows.mapIndexed { i, cells ->
                                            if (i != r) cells else cells.mapIndexed { j, old -> if (j == c) next else old }
                                        })
                                    }
                                }, Modifier.width(124.dp).padding(2.dp), singleLine = true,
                                    label = { Text("${'A' + c}${r + 1}") })
                            }
                        }
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = { apply(value) }) { Text(if (editing) "Save" else "Insert") } },
        dismissButton = { TextButton(onClick = close) { Text("Cancel") } })
}

@Composable
private fun Dimension(label: String, count: Int, max: Int, removable: Boolean, change: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(label, Modifier.weight(1f))
        TextButton(onClick = { change(false) }, enabled = count > 1 && removable) { Text("−") }
        Text(count.toString())
        TextButton(onClick = { change(true) }, enabled = count < max) { Text("+") }
    }
}
